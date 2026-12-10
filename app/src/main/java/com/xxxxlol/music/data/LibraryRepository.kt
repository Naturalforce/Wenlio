package com.xxxxlol.music.data

import com.xxxxlol.music.util.ChineseTextOrder

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Collections

/**
 * 曲库扫描（支持多音源、多文件夹）、缓存与封面/歌词缓存。
 */
object LibraryRepository {

    val AUDIO_EXTENSIONS = setOf(
        "mp3", "flac", "m4a", "aac", "wav", "alac", "ogg", "oga", "opus", "aiff", "aif", "mp4",
    )
    private val LYRIC_EXTENSIONS = setOf("lrc", "txt")
    private const val HEAD_BYTES = 1536 * 1024L

    // 首次探测只读 256KB：元数据通常在这里就结束
    private const val META_PROBE_BYTES = 256L * 1024

    // 元数据补读上限（32MB）：覆盖到 13~20MB 的高清/原始封面
    // 超过这个尺寸的内嵌图一般已是未压缩原图，实用性不高
    private const val MAX_METADATA_BYTES = 32L * 1024 * 1024

    /** 音源唯一键 = 源ID + 文件夹 */
    fun sourceKey(source: WebDavSource, folder: String): String =
        "${source.id}:${folder.trim().trim('/')}"

    fun trackId(sourceKey: String, path: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest("$sourceKey\u0001$path".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(filesDir: File) = File(filesDir, "library_v2.json")

    fun artworkDir(context: Context): File = File(context.cacheDir, "artwork").apply { mkdirs() }

    // ───────────────────────── 扫描 ─────────────────────────

    /** 单元测试入口：用普通目录代替 Android Context，跑完整扫描流程 */
    suspend fun scanForTest(
        filesDir: File,
        artworkDir: File,
        sources: List<WebDavSource>,
        client: OkHttpClient,
        onProgress: (ScanProgress) -> Unit,
    ): MusicLibrary = scanImpl(
        context = null,
        filesDir = filesDir,
        artworkDir = artworkDir,
        sources = sources,
        client = client,
        onProgress = onProgress,
    )

    suspend fun scan(
        context: Context,
        sources: List<WebDavSource>,
        client: OkHttpClient,
        onProgress: (ScanProgress) -> Unit,
    ): MusicLibrary = scanImpl(
        context = context,
        filesDir = context.filesDir,
        artworkDir = artworkDir(context),
        sources = sources,
        client = client,
        onProgress = onProgress,
    )

    private suspend fun scanImpl(
        context: Context?,
        filesDir: File,
        artworkDir: File,
        sources: List<WebDavSource>,
        client: OkHttpClient,
        onProgress: (ScanProgress) -> Unit,
    ): MusicLibrary = withContext(Dispatchers.IO) {
        if (sources.isEmpty()) throw WebDavException("还没有配置任何 WebDAV 音源")

        // 1. 一次执行一个 (源, 文件夹) 任务；全部完成后统一并发解析
        val jobs = sources.flatMap { s -> s.folders.ifEmpty { listOf("") }.map { s to it } }
        val audioGroups = Collections.synchronizedList(mutableListOf<AudioGroup>())
        // 扫描过程中收集到的封面，写完曲库后统一存进 SQLite
        val pendingArtwork = Collections.synchronizedList(mutableListOf<Triple<String, ByteArray, String>>())
        val scanned = java.util.concurrent.atomic.AtomicInteger(0)

        for ((source, folder) in jobs) {
            onProgress(
                ScanProgress(
                    ScanProgress.Phase.LISTING,
                    0, jobs.size,
                    message = "正在读取 ${source.displayName} ${source.folderLabel(folder)}…",
                )
            )
            val dav = try {
                WebDavClient(source.toSettings().copy(rootPath = folder), client)
            } catch (e: Exception) {
                continue
            }
            runCatching {
                val (audio, lyrics) = walk(dav, folder)
                audioGroups.add(AudioGroup(source, folder, dav, audio, lyrics))
            }
            val n = scanned.incrementAndGet()
            onProgress(ScanProgress(ScanProgress.Phase.LISTING, n, jobs.size, "已读取 $n/${jobs.size} 个位置"))
        }

        val total = audioGroups.sumOf { it.audio.size }
        onProgress(ScanProgress(ScanProgress.Phase.METADATA, 0, total, "共 $total 首，开始解析元数据…"))

        if (audioGroups.isEmpty()) {
            onProgress(ScanProgress(ScanProgress.Phase.DONE, 0, 0, "完成"))
            return@withContext group(sources, emptyList(), emptyMap<String, TrackLocator>())
        }

        // 2. 全量并发解析（并发限制 10）
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val parsed = Collections.synchronizedList(mutableListOf<TrackSourcePair>())
        val sem = Semaphore(10)

        coroutineScope {
            audioGroups.flatMap { g ->
                g.audio.map { entry ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val lyricEntry = g.lyrics[lyricKey(entry.path)]
                            val pair = parseTrack(g, entry, lyricEntry?.path, artworkDir, pendingArtwork)
                            parsed.add(pair)
                            val n = done.incrementAndGet()
                            if (n % 3 == 0 || n == total) {
                                onProgress(
                                    ScanProgress(
                                        ScanProgress.Phase.METADATA, n, total,
                                        currentTitle = pair.track.title,
                                    )
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        onProgress(ScanProgress(ScanProgress.Phase.GROUPING, total, total, "正在整理专辑与歌手…"))
        val library = group(sources, parsed.map { it.track }, parsed.associate { it.track.id to it.locator })
        // 刷新线上源后同样要和本机音乐比对去重（mergeLocal 保留远程条目、回填本地 URI）。
        // 不比对就会出现「本机明明有这首，列表里还显示没下载」。
        val merged = runCatching {
            val ctx = context ?: error("no context")
            val local = LocalLibrary.scan(ctx, readTags = true)
            if (local.isEmpty()) library else mergeLocal(library, local)
        }.getOrDefault(library).let { repairLibrary(it) }
        runCatching { saveCache(context, filesDir, merged) }
            .onFailure { android.util.Log.e("WenlioDb", "保存曲库失败", it) }

        // 封面存一份到数据库（系统清缓存后可从库里恢复）
        SQLiteSessionHolder.db?.let { db ->
            pendingArtwork.forEach { (id, bytes, ext) ->
                runCatching { db.saveArtwork(id, bytes, if (ext == "png") "image/png" else "image/jpeg") }
            }
            android.util.Log.i("WenlioDb", "已存 ${pendingArtwork.size} 张封面到数据库")
        }
        onProgress(ScanProgress(ScanProgress.Phase.DONE, total, total, "完成")
        )
        merged
    }

    private class AudioGroup(
        val source: WebDavSource,
        val folder: String,
        val dav: WebDavClient,
        val audio: List<DavEntry>,
        val lyrics: Map<String, DavEntry>,
    )

    data class TrackSourcePair(val track: Track, val locator: TrackLocator)

    private suspend fun walk(dav: WebDavClient, folder: String): Pair<List<DavEntry>, Map<String, DavEntry>> {
        val audio = mutableListOf<DavEntry>()
        val lyrics = mutableMapOf<String, DavEntry>()
        val visited = HashSet<String>()
        // dav 的 rootPath 已经是 folder，所以从这里开始遍历的是「相对 folder」的路径
        val stack = ArrayDeque<String>().apply { add("") }
        var dirs = 0
        // 防御：限制总量，避免异常服务器造成死循环
        val maxDirs = 3000
        val maxFiles = 20000
        while (stack.isNotEmpty() && dirs < maxDirs && audio.size < maxFiles) {
            val dir = stack.removeLast()
            if (!visited.add(dir)) continue
            dirs++
            val entries = try {
                dav.list(dir)
            } catch (e: Exception) {
                if (dirs == 1) throw e else continue
            }
            entries.forEach { entry ->
                val ext = entry.name.substringAfterLast('.', "").lowercase()
                when {
                    entry.isDirectory -> if (entry.path.isNotBlank()) stack.add(entry.path)
                    ext in AUDIO_EXTENSIONS -> audio.add(entry)
                    ext in LYRIC_EXTENSIONS -> lyrics[lyricKey(entry.path)] = entry
                }
            }
        }
        return audio to lyrics
    }

    private fun lyricKey(path: String): String {
        val dir = path.substringBeforeLast('/', "")
        val stem = path.substringAfterLast('/').substringBeforeLast('.').lowercase()
        return "$dir/$stem"
    }

    private fun parseTrack(
        group: AudioGroup,
        entry: DavEntry,
        lyricPath: String?,
        artworkDir: java.io.File?,
        pendingArtwork: MutableList<Triple<String, ByteArray, String>>,
    ): TrackSourcePair {
        val ext = entry.name.substringAfterLast('.', "").lowercase()
        // 读 1.5MB 头部：元数据 + 封面都在这个范围内（512KB 常常读不到 FLAC 的 PICTURE 块）
        val head = try {
            fetchHead(group.dav, entry.path)
        } catch (e: Exception) {
            ByteArray(0)
        }
        val meta = try {
            if (head.isEmpty()) {
                MetadataParser.Result(null, null, null, null, null, null, null, null, 0, null, null, false, ext.uppercase(), false)
            } else {
                MetadataParser.parse(head, ext)
            }
        } catch (e: Exception) {
            MetadataParser.Result(null, null, null, null, null, null, null, null, 0, null, null, false, ext.uppercase(), false)
        }
        val folderName = entry.path.substringBeforeLast('/', "").substringAfterLast('/')
        val key = sourceKey(group.source, group.folder)
        val trackIdValue = trackId(key, entry.path)
        // 扫描时顺便把内嵌封面写到磁盘，避免之后再为每首歌重复拉取头部
        if (artworkDir != null && head.isNotEmpty() && meta.hasArtwork) {
            runCatching {
                val pic = com.xxxxlol.music.data.ArtworkExtractor.extract(head, ext)
                if (pic != null) {
                    artworkDir.mkdirs()
                    java.io.File(artworkDir, "$trackIdValue.${pic.extension}").writeBytes(pic.bytes)
                    // 同时存一份到 SQLite，系统清缓存后仍可恢复
                    pendingArtwork.add(Triple(trackIdValue, pic.bytes, pic.extension))
                }
            }
        }        
        val folderAlbum = folderName.takeIf { it.isNotBlank() } ?: "未知专辑"
        val finalAlbum = com.xxxxlol.music.util.TextSanitizer.cleanOr(meta.album, folderAlbum)
        val finalArtist = com.xxxxlol.music.util.TextSanitizer.cleanOr(meta.artist, "未知歌手")
        // 标签里有流派就用标签；没有就按专辑/歌手/文件名保守推断，都不命中则「未分类」
        val genreValue = if (!meta.genre.isNullOrBlank()) {
            GenreMapper.normalize(meta.genre)
        } else {
            GenreInferer.infer(finalAlbum, finalArtist, entry.name) ?: "未分类"
        }
        val track = Track(
            id = trackIdValue,
            path = entry.path,
            fileName = entry.name,
            title = com.xxxxlol.music.util.TextSanitizer.cleanOr(meta.title, entry.name.substringBeforeLast('.')),
            artist = finalArtist,
            album = finalAlbum,
            albumArtist = meta.albumArtist?.takeIf { it.isNotBlank() } ?: "",
            genre = genreValue,
            rawGenre = meta.genre.orEmpty(),
            year = meta.year?.takeIf { it in 1800..2100 },
            trackNo = meta.trackNo,
            discNo = meta.discNo,
            durationMs = meta.durationMs,
            bitrateKbps = meta.bitrateKbps,
            sampleRate = meta.sampleRate,
            lossless = meta.lossless,
            codec = meta.codec,
            hasArtwork = meta.hasArtwork,
            lyricsPath = lyricPath,
            sourceId = group.source.id,
            sourceName = group.source.displayName,
            sourceKey = key,
            folder = group.folder,
            hasEmbeddedLyrics = meta.hasLyrics,
            remoteSize = entry.size,
            remoteModified = entry.lastModified,
        )
        return TrackSourcePair(
            track,
            TrackLocator(
                trackId = track.id,
                serverUrl = group.source.serverUrl,
                username = group.source.username,
                password = group.source.password,
                rootPath = group.folder,
                path = entry.path,
            ),
        )
    }

    fun fetchHead(dav: WebDavClient, path: String): ByteArray {
        // 第一段：只读 256KB。绝大多数文件的元数据（含封面）都在这个范围。
        val first = fetchRange(dav, path, 0, META_PROBE_BYTES)
        if (first.isEmpty()) return first

        // 检查元数据块链是否完整。如果是 FLAC 且最后一个已读块不是 last，
        // 说明后面还有块（常见：几 MB 的高清封面），需要补读到元数据结束。
        val need = flacMetadataEnd(first)
        if (need == null || need <= first.size) return first

        // need 是元数据区结束位置：补读 (0, need-1)，上限避免失控
        val end = minOf(need, MAX_METADATA_BYTES)
        return fetchRange(dav, path, 0, end)
    }

    /**
     * 返回 FLAC 元数据区结束偏移（含），无法判断时返回 null。
     * 非 FLAC / 头部信息不完整返回 null（调用方视为无需补读）。
     */
    private fun flacMetadataEnd(b: ByteArray): Long? {
        if (b.size < 8) return null
        if (b[0] != 'f'.code.toByte() || b[1] != 'L'.code.toByte() ||
            b[2] != 'a'.code.toByte() || b[3] != 'C'.code.toByte()
        ) return null
        var pos = 4
        while (pos + 4 <= b.size) {
            val header = b[pos].toInt() and 0xFF
            val last = header and 0x80 != 0
            val len = ((b[pos + 1].toInt() and 0xFF) shl 16) or
                ((b[pos + 2].toInt() and 0xFF) shl 8) or
                (b[pos + 3].toInt() and 0xFF)
            val next = pos + 4L + len
            if (last) return next          // last 标志优先：元数据区确实到这里结束
            if (next > b.size) return next // 下一个块超出已读范围，需要补读到这里
            pos = next.toInt()
        }
        // 已读字节停在块头中间（头部本身都不完整）：补读到 b.size + 1 让调用方继续拉
        return if (pos >= b.size) null else pos.toLong()
    }

    /** 读取 [0, endExclusive) 区间，严格遵守上限，服务器忽略 Range 时也不会拉全文件 */
    private fun fetchRange(dav: WebDavClient, path: String, start: Long, endExclusive: Long): ByteArray {
        val length = (endExclusive - start).toInt()
        if (length <= 0) return ByteArray(0)
        val request: Request = dav.authRequest(dav.urlFor(path))
            .header("Range", "bytes=$start-${endExclusive - 1}")
            .build()
        dav.http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw WebDavException("读取失败（HTTP ${response.code}）", response.code)
            val body = response.body ?: return ByteArray(0)
            val buffer = ByteArray(length)
            var total = 0
            body.byteStream().use { input ->
                while (total < buffer.size) {
                    val n = input.read(buffer, total, buffer.size - total)
                    if (n <= 0) break
                    total += n
                }
            }
            return if (total == buffer.size) buffer else buffer.copyOf(total)
        }
    }

    // ───────────────────────── 本机音乐 ─────────────────────────

    /**
     * 把本机曲目合并进已有曲库（替换旧的 local 条目，保留远程曲目）。
     *
     * 去重：下载过的歌在远程和本地各有一份，必须按
     * 「标题 → 艺人 → 专辑」依次比对（全一样才算重复）。
     * 重复时保留远程条目（它有 locator、能流式播放与续传），
     * 但把本地 URI 挂上去，这样播放能直接命中本地文件。
     */
    fun mergeLocal(base: MusicLibrary, local: List<Track>): MusicLibrary {
        val remote = base.tracks.filter { it.sourceId != LocalLibrary.LOCAL_SOURCE_ID }
        // 没有线上源时（纯本地模式）直接按本机曲目重建，避免把旧 local 条目重复带进来
        if (remote.isEmpty()) {
            return group(
                sources = base.sources,
                tracksIn = local,
                locatorMap = emptyMap(),
            )
        }

        // 远程侧建索引：key = 标题|艺人|专辑（已归一化）
        val remoteByKey = HashMap<String, Track>()
        remote.forEach { t -> remoteByKey.putIfAbsent(dedupeKey(t), t) }

        // 能对上远程的本机曲目：id → 挂了本地 URI 的远程条目
        val localUriById = HashMap<String, String>()
        val standaloneLocal = ArrayList<Track>()
        for (l in local) {
            val hit = remoteByKey[dedupeKey(l)]
            if (hit != null) {
                // 同一首歌只保留一份，且回填本地 URI
                if (l.localUri != null) localUriById[hit.id] = l.localUri
            } else {
                standaloneLocal += l
            }
        }

        // 回填本地 URI：播放时可直接命中本地文件，不再走网络
        val mergedRemote = remote.map { t ->
            val uri = localUriById[t.id]
            if (uri != null && t.localUri != uri) t.copy(localUri = uri) else t
        }

        val remoteLocators = base.locators.filterKeys { id -> mergedRemote.any { it.id == id } }
        return group(
            sources = base.sources,
            tracksIn = mergedRemote + standaloneLocal,
            locatorMap = remoteLocators,
        )
    }

    /** 去重键：标题 + 艺人 + 专辑（与线上源保持同一套严格判定） */
    private fun dedupeKey(t: Track): String = TrackKey.of(t)

    /**
     * 修复历史曲库：本地字段乱码还原 + 严格去重。
     *
     * 重复项优先保留线上源条目（标签更可靠），再把本地 URI 回填给它。
     * 注意：本机专辑字段的文件夹回填已在扫描侧改掉，旧数据由启动时的
     * LocalLibrary.scan + mergeLocal 重建，不靠模糊匹配。
     */
    fun repairLibrary(library: MusicLibrary): MusicLibrary {
        val fixed = LinkedHashMap<String, Track>()
        library.tracks.forEach { original ->
            val t = if (original.sourceId == LocalLibrary.LOCAL_SOURCE_ID) {
                val title = TrackKey.fixMojibake(original.title)
                val artist = TrackKey.fixMojibake(original.artist)
                val album = TrackKey.fixMojibake(original.album)
                if (title != original.title || artist != original.artist || album != original.album) {
                    original.copy(title = title, artist = artist, album = album)
                } else original
            } else original

            val key = dedupeKey(t)
            val current = fixed[key]
            fixed[key] = if (current == null) t else preferDuplicate(current, t)
        }
        val tracks = fixed.values.toList()
        val byId = library.tracks.associateBy { it.id }
        val changed = tracks.size != library.tracks.size || tracks.any { byId[it.id] != it }
        if (!changed) return library
        return group(library.sources, tracks, library.locators)
    }

    /** 同标题重复项：远程优先，两边都有本地 URI 时保留一个 */
    private fun preferDuplicate(a: Track, b: Track): Track {
        val aLocal = a.sourceId == LocalLibrary.LOCAL_SOURCE_ID
        val bLocal = b.sourceId == LocalLibrary.LOCAL_SOURCE_ID
        val winner = if (aLocal != bLocal) (if (aLocal) b else a) else a
        val loser = if (winner === a) b else a
        val uri = winner.localUri ?: loser.localUri
        return if (uri != null && winner.localUri != uri) winner.copy(localUri = uri) else winner
    }

    /**
     * 启动加载时修复并回写数据库（只在真有变化时写，避免每次开 App 全表重写）。
     * 先重扫本机曲库：旧版本把文件夹名当专辑、标签乱码存进了 DB，
     * 用修正后的 LocalLibrary 重新生成本机条目，再和线上源按三字段严格匹配。
     */
    private suspend fun repairAndPersist(
        context: Context,
        db: LibraryDb,
        library: MusicLibrary,
    ): MusicLibrary {
        // 只做一次：旧版本把目录名当专辑、乱码标签存进了 DB。
        // 去重只看标题，所以这里不读文件标签（启动要快）；
        // 人工扫描/重扫本机时才读标签拿准确元数据。
        if (Prefs.isScanRepairDone(context)) return repairLibrary(library)

        val localResult = runCatching { LocalLibrary.scan(context) }
        val local = localResult.getOrNull()
        val refreshed = if (local.isNullOrEmpty()) library else mergeLocal(library, local)
        val repaired = repairLibrary(refreshed)
        val byId = library.tracks.associateBy { it.id }
        val changed = repaired.tracks.size != library.tracks.size ||
            repaired.tracks.any { byId[it.id] != it }
        if (changed) runCatching { db.replaceLibrary(repaired) }
        if (localResult.isSuccess) Prefs.setScanRepairDone(context, true)
        return repaired
    }

    /**
     * 上传一个本地文件（SAF Uri）到指定源的指定文件夹。
     * 文件名从 ContentResolver 取，路径拼成 folder/文件名。
     */
    suspend fun uploadFile(
        context: Context,
        source: WebDavSource,
        folder: String,
        uri: android.net.Uri,
        client: OkHttpClient,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            // 文件名
            val name = resolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            } ?: "upload-${System.currentTimeMillis()}"

            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val dav = WebDavClient(source.toSettings(), client)

            // 目标路径：文件夹 + 文件名（相对音乐根，urlFor 会拼上 rootPath）
            val targetPath = listOf(folder.trim().trim('/'), name.trim())
                .filter { it.isNotEmpty() }.joinToString("/")

            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取文件" }
                val length = resolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (idx >= 0 && c.moveToFirst()) c.getLong(idx) else -1L
                } ?: -1L

                val ok = if (length > 0) {
                    dav.uploadStream(targetPath, input, length, mime)
                } else {
                    // 拿不到长度时也别一次性读进内存：大文件（无损/整轨）会把 heap 顶爆，
                    // 流式上传由 OkHttp 分块（chunked）发送即可
                    dav.uploadStream(targetPath, input, -1L, mime)
                }
                check(ok) { "服务器拒绝了上传（请检查文件夹权限）" }
            }
            Unit
        }
    }

    /** 保存已有曲库（不重新扫描） */
    suspend fun saveLibrary(context: Context, library: MusicLibrary) {
        withContext(Dispatchers.IO) { saveCache(context, context.filesDir, library) }
    }

    /**
     * 移除一首曲目并重建专辑/歌手/流派分组。
     * 删除歌曲后立即更新 UI，不用等重新扫描。
     */
    fun withoutTrack(base: MusicLibrary, trackId: String): MusicLibrary {
        val remaining = base.tracks.filter { it.id != trackId }
        if (remaining.size == base.tracks.size) return base
        return group(
            sources = base.sources,
            tracksIn = remaining,
            locatorMap = base.locators - trackId,
        ).copy(generatedAt = base.generatedAt)
    }

    /** 本机音乐的头像/封面：从 MediaStore 内嵌图提取并写缓存 */
    suspend fun ensureLocalArtwork(context: Context, tracks: List<Track>, client: OkHttpClient) {
        withContext(Dispatchers.IO) {
            tracks.take(400).forEach { track ->
                if (artworkFile(context, track.id) != null) return@forEach
                val uri = track.localUri ?: return@forEach
                val bytes = LocalLibrary.embeddedArtwork(context, uri) ?: return@forEach
                val ext = when {
                    bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
                    else -> "png"
                }
                runCatching {
                    artworkDir(context).mkdirs()
                    java.io.File(artworkDir(context), "${track.id}.$ext").writeBytes(bytes)
                }
            }
        }
    }

    private fun group(
        sources: List<WebDavSource>,
        tracksIn: List<Track>,
        locatorMap: Map<String, TrackLocator>,
    ): MusicLibrary {
        // 全局去重：标题 → 艺人 → 专辑 全一样才算重复。
        // 放在 group() 里，扫描 / 缓存加载 / 合并本机三条路径都能受益；
        // 旧版本存下的重复条目也会在加载时被清掉（升级即修复）。
        val deduped = LinkedHashMap<String, Track>()
        tracksIn.forEach { t ->
            val key = dedupeKey(t)
            val existing = deduped[key]
            if (existing == null) {
                deduped[key] = t
            } else {
                // 重复：优先保留带本地 URI 的（能直接播放，省流量）
                if (existing.localUri == null && t.localUri != null) {
                    deduped[key] = t.copy(id = existing.id)
                }
            }
        }
        val distinct = deduped.values.toList()

        val tracks = distinct.sortedWith(
            ChineseTextOrder.by<Track>({ it.album })
                .thenBy { it.discNo ?: 0 }
                .thenBy { it.trackNo ?: 0 }
                .thenBy(ChineseTextOrder.comparator()) { it.title },
        )

        val albums = tracks.groupBy { it.albumKey }.map { (key, list) ->
            val first = list.first()
            Album(
                id = hash(key),
                name = first.album,
                artist = first.albumArtistOrArtist,
                year = list.mapNotNull { it.year }.minOrNull(),
                genre = list.groupingBy { it.genre }.eachCount().maxByOrNull { it.value }?.key ?: "未分类",
                trackIds = list.map { it.id },
                hasArtwork = list.any { it.hasArtwork },
                durationMs = list.sumOf { it.durationMs },
            )
        }.sortedWith(compareBy(ChineseTextOrder.comparator()) { it.name })

        val artistAlbums = HashMap<String, MutableSet<String>>()
        val artistCounts = HashMap<String, Int>()
        tracks.forEach { t ->
            artistCounts.merge(t.artist, 1, Int::plus)
            artistAlbums.getOrPut(t.artist) { HashSet() }.add(t.albumKey)
        }
        val artists = artistCounts.map { (name, count) ->
            Artist(hash(name.lowercase()), name, artistAlbums[name]?.size ?: 0, count)
        }.sortedWith(compareBy(ChineseTextOrder.comparator()) { it.name })
        // id 基于小写名字可能撞车（大小写不同的同名艺人），按 id 去重保留人最多的那个
        .groupBy { it.id }.map { (_, list) -> list.maxByOrNull { it.trackCount } ?: list.first() }
            .sortedWith(compareBy(ChineseTextOrder.comparator()) { it.name })

        val genres = tracks.groupBy { it.genre }.map { (name, list) ->
            GenreGroup(hash(name), name, list.size)
        }.groupBy { it.id }.map { (_, list) ->
            val first = list.first()
            first.copy(trackCount = list.sumOf { it.trackCount })
        }.sortedWith(
            compareByDescending<GenreGroup> { it.trackCount }
                .thenBy(ChineseTextOrder.comparator()) { it.name },
        )

        return MusicLibrary(
            sources = sources,
            generatedAt = System.currentTimeMillis(),
            tracks = tracks,
            albums = albums,
            artists = artists,
            genres = genres,
            // 去重后只保留存活的 track id 对应的 locator
            locators = locatorMap.filterKeys { id -> tracks.any { it.id == id } },
        )
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    // ───────────────────────── 持久化 ─────────────────────────

    /**
     * 保存曲库：写入 SQLite（同步事务，运行在 IO 线程）。
     * 之前是 JSON 整文件覆盖，曲目越多越慢。
     */
    private suspend fun saveCache(context: Context?, filesDir: File, library: MusicLibrary) {
        val db = SQLiteSessionHolder.db
        if (db != null) {
            try {
                db.replaceLibrary(library)
            } catch (e: Exception) {
                android.util.Log.e("WenlioDb", "写入曲库失败，回退到 JSON", e)
                cacheFile(filesDir).writeText(buildJson(library))
                throw e
            }
            return
        }
        // 单元测试环境（无 Android Context）退化为 JSON
        cacheFile(filesDir).writeText(buildJson(library))
    }

    /**
     * 读取曲库：优先 SQLite；库里为空时尝试迁移旧版 JSON 缓存。
     */
    suspend fun loadLibrary(context: Context): MusicLibrary? = withContext(Dispatchers.IO) {
        val db = SQLiteSessionHolder.db
        val sources = WebDavSource.loadAll(context)
        if (db != null) {
            val fromDb = db.loadLibrary(sources)
            if (fromDb != null && fromDb.tracks.isNotEmpty()) {
                return@withContext repairAndPersist(context, db, fromDb)
            }
        }

        // 一次性迁移旧 JSON
        val legacyFile = cacheFile(context.filesDir)
        if (legacyFile.exists()) {
            val legacy = runCatching { parseJsonLibrary(legacyFile.readText()) }.getOrNull()
            if (legacy != null && db != null) {
                val repaired = repairLibrary(legacy.copy(sources = sources))
                db.replaceLibrary(repaired)
                runCatching { legacyFile.delete() }
                return@withContext repaired
            }
            if (legacy != null) return@withContext repairLibrary(legacy.copy(sources = sources))
        }
        null
    }

    /**
     * 异步加载本地缓存的曲库（只读 SQLite，不访问网络）。
     * 必须在后台线程调用：全表读取 + 构建对象，主线程会卡。
     */
    suspend fun loadCacheAsync(context: Context): MusicLibrary? = withContext(Dispatchers.IO) {
        val db = SQLiteSessionHolder.db ?: return@withContext null
        if (db.isEmpty()) return@withContext null
        val lib = db.loadLibrary(WebDavSource.loadAll(context)) ?: return@withContext null
        repairAndPersist(context, db, lib)
    }

    private fun buildJson(library: MusicLibrary): String = JSONObject().apply {
        put("generatedAt", library.generatedAt)
        put("tracks", JSONArray().apply {
            library.tracks.forEach { t ->
                put(JSONObject().apply {
                    put("id", t.id); put("path", t.path); put("fileName", t.fileName)
                    put("title", t.title); put("artist", t.artist); put("album", t.album)
                    put("albumArtist", t.albumArtist); put("genre", t.genre); put("rawGenre", t.rawGenre)
                    t.year?.let { put("year", it) }; t.trackNo?.let { put("trackNo", it) }
                    t.discNo?.let { put("discNo", it) }; put("durationMs", t.durationMs)
                    t.bitrateKbps?.let { put("bitrateKbps", it) }; t.sampleRate?.let { put("sampleRate", it) }
                    put("lossless", t.lossless); put("codec", t.codec); put("hasArtwork", t.hasArtwork)
                    put("hasEmbeddedLyrics", t.hasEmbeddedLyrics)
                    t.lyricsPath?.let { put("lyricsPath", it) }
                    put("sourceId", t.sourceId); put("sourceName", t.sourceName)
                    put("sourceKey", t.sourceKey); put("folder", t.folder)
                })
            }
        })
        put("albums", JSONArray().apply {
            library.albums.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id); put("name", a.name); put("artist", a.artist)
                    a.year?.let { put("year", it) }; put("genre", a.genre)
                    put("trackIds", JSONArray(a.trackIds)); put("hasArtwork", a.hasArtwork)
                    put("durationMs", a.durationMs)
                })
            }
        })
        put("artists", JSONArray().apply {
            library.artists.forEach { a ->
                put(JSONObject().apply {
                    put("id", a.id); put("name", a.name)
                    put("albumCount", a.albumCount); put("trackCount", a.trackCount)
                })
            }
        })
        put("genres", JSONArray().apply {
            library.genres.forEach { g ->
                put(JSONObject().apply {
                    put("id", g.id); put("name", g.name); put("trackCount", g.trackCount)
                })
            }
        })
        put("locators", JSONArray().apply {
            library.locators.values.forEach { l ->
                put(JSONObject().apply {
                    put("trackId", l.trackId); put("serverUrl", l.serverUrl)
                    put("username", l.username); put("password", l.password)
                    put("rootPath", l.rootPath); put("path", l.path)
                })
            }
        })
    }.toString()

    /** 解析旧版 JSON 曲库（仅迁移用） */
    private fun parseJsonLibrary(text: String): MusicLibrary? {
        val root = JSONObject(text)
        val tracks = root.getJSONArray("tracks").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Track(
                    id = o.getString("id"), path = o.getString("path"), fileName = o.getString("fileName"),
                    title = o.getString("title"), artist = o.getString("artist"), album = o.getString("album"),
                    albumArtist = o.optString("albumArtist"), genre = o.getString("genre"),
                    rawGenre = o.optString("rawGenre"),
                    year = o.optInt("year", 0).takeIf { it > 0 },
                    trackNo = o.optInt("trackNo", 0).takeIf { it > 0 },
                    discNo = o.optInt("discNo", 0).takeIf { it > 0 },
                    durationMs = o.optLong("durationMs"),
                    bitrateKbps = o.optInt("bitrateKbps", 0).takeIf { it > 0 },
                    sampleRate = o.optInt("sampleRate", 0).takeIf { it > 0 },
                    lossless = o.optBoolean("lossless"), codec = o.optString("codec"),
                    hasArtwork = o.optBoolean("hasArtwork"),
                    hasEmbeddedLyrics = o.optBoolean("hasEmbeddedLyrics"),
                    lyricsPath = o.optString("lyricsPath").takeIf { it.isNotBlank() },
                    sourceId = o.optString("sourceId"),
                    sourceName = o.optString("sourceName"),
                    sourceKey = o.optString("sourceKey"),
                    folder = o.optString("folder"),
                )
            }
        }
        val albums = root.getJSONArray("albums").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Album(
                    id = o.getString("id"), name = o.getString("name"), artist = o.getString("artist"),
                    year = o.optInt("year", 0).takeIf { it > 0 }, genre = o.optString("genre"),
                    trackIds = o.getJSONArray("trackIds").let { ids ->
                        (0 until ids.length()).map { ids.getString(it) }
                    },
                    hasArtwork = o.optBoolean("hasArtwork"), durationMs = o.optLong("durationMs"),
                )
            }
        }
        val artists = root.getJSONArray("artists").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Artist(o.getString("id"), o.getString("name"), o.optInt("albumCount"), o.optInt("trackCount"))
            }
        }
        val genres = root.getJSONArray("genres").let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                GenreGroup(o.getString("id"), o.getString("name"), o.optInt("trackCount"))
            }
        }
        val locators = root.optJSONArray("locators")?.let { arr ->
            (0 until arr.length()).associate { i ->
                val o = arr.getJSONObject(i)
                o.getString("trackId") to TrackLocator(
                    trackId = o.getString("trackId"),
                    serverUrl = o.getString("serverUrl"),
                    username = o.optString("username"),
                    password = o.optString("password"),
                    rootPath = o.optString("rootPath"),
                    path = o.getString("path"),
                )
            }
        } ?: emptyMap()
        return MusicLibrary(
            sources = emptyList(),
            generatedAt = root.optLong("generatedAt"),
            tracks = tracks, albums = albums, artists = artists, genres = genres,
            locators = locators,
        )
    }

    fun clearCache(context: Context) {
        cacheFile(context.filesDir).delete()
        artworkDir(context).deleteRecursively()
    }

    /** 只清封面缓存，不动曲库（本机音乐重扫后调用） */
    fun deleteArtworkCache(context: Context) {
        runCatching { artworkDir(context).deleteRecursively() }
    }

    /**
     * 删除指定曲目的封面文件（重扫本机音乐时只清本机部分，
     * 不能动远程曲目的封面）。
     */
    fun deleteArtworkFor(context: Context, trackIds: Set<String>) {
        if (trackIds.isEmpty()) return
        val dir = artworkDir(context)
        trackIds.forEach { id ->
            listOf("jpg", "png", "webp", "gif", "bmp").forEach { ext ->
                runCatching { java.io.File(dir, "$id.$ext").delete() }
            }
        }
    }

    // ───────────────────────── 封面 ─────────────────────────

    /**
     * 封面优先从内存/文件取。
     * 系统「清除缓存」会删掉 cacheDir，所以封面同时存在 SQLite 的 artwork 表里，
     * 文件没了就从库里重新解出来写到文件，UI 调用方无感。
     */
    fun artworkFile(context: Context, trackId: String): File? {
        for (ext in listOf("jpg", "png", "webp", "gif", "bmp")) {
            val f = File(artworkDir(context), "$trackId.$ext")
            if (f.exists() && f.length() > 0) return f
        }
        // 文件被清了：尝试从数据库恢复（后台异步，自后下次取到）
        restoreArtworkFromDb(context, trackId)
        return null
    }

    private val restoring = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 从 SQLite 恢复封面文件（同一曲目不重复触发） */
    private fun restoreArtworkFromDb(context: Context, trackId: String) {
        val db = SQLiteSessionHolder.db ?: return
        if (!restoring.add(trackId)) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            try {
                val bytes = db.loadArtwork(trackId) ?: return@launch
                val ext = when {
                    bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
                    bytes.size > 8 && bytes[2] == 'P'.code.toByte() && bytes[3] == 'N'.code.toByte() -> "png"
                    bytes.size > 11 && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() -> "webp"
                    else -> "jpg"
                }
                val dir = artworkDir(context)
                dir.mkdirs()
                File(dir, "$trackId.$ext").writeBytes(bytes)
            } catch (_: Exception) {
            } finally {
                restoring.remove(trackId)
            }
        }
    }

    /** 写封面：同时落文件（渲染快）和 SQLite（不被清缓存清掉） */
    suspend fun storeArtwork(context: Context, trackId: String, bytes: ByteArray, ext: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = artworkDir(context)
                dir.mkdirs()
                File(dir, "$trackId.$ext").writeBytes(bytes)
            }
            SQLiteSessionHolder.db?.saveArtwork(trackId, bytes, mimeForExt(ext))
        }
    }

    private fun mimeForExt(ext: String): String = when (ext.lowercase()) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }

    suspend fun ensureArtwork(
        context: Context,
        track: Track,
        locator: TrackLocator?,
        client: OkHttpClient,
        targetSize: Int = 512,
    ): File? = withContext(Dispatchers.IO) {
        artworkFile(context, track.id)?.let { return@withContext it }
        if (!track.hasArtwork) return@withContext null

        // 先试数据库（之前播过的话封面已经存里面了）
        SQLiteSessionHolder.db?.loadArtwork(track.id)?.let { bytes ->
            val ext = when {
                bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
                bytes.size > 8 && bytes[2] == 'P'.code.toByte() && bytes[3] == 'N'.code.toByte() -> "png"
                else -> "jpg"
            }
            val dir = artworkDir(context)
            dir.mkdirs()
            val f = File(dir, "${track.id}.$ext")
            runCatching { f.writeBytes(bytes) }
            return@withContext f
        }

        val loc = locator ?: return@withContext null
        val dav = try { WebDavClient(loc.toSettings(), client) } catch (_: Exception) { return@withContext null }
        val bytes = fetchBytes(dav, client, loc.path, "bytes=0-1572864", 1_572_864)
            ?: return@withContext null

        val picture = ArtworkExtractor.extract(bytes, track.fileName.substringAfterLast('.', ""))
            ?: return@withContext null
        storeArtwork(context, track.id, picture.bytes, picture.extension)
        File(artworkDir(context), "${track.id}.${picture.extension}")
    }

    // ───────────────────────── 歌词 ─────────────────────────

    /**
     * 加载歌词：优先同名 .lrc/.txt，其次音频内嵌歌词（ID3 USLT / FLAC LYRICS / MP4 ©lyr）。
     *
     * 最后一道兜底：扫描时没记到 lyricsPath（歌词是后加的 / 旧曲库 / 本地下载的歌）
     * 也不要直接判死刑 —— 按「音频同目录、同文件名、.lrc/.txt」猜线上路径再拉一次。
     */
    suspend fun loadLyrics(
        track: Track,
        locator: TrackLocator?,
        client: OkHttpClient,
    ): ParsedLyrics? = withContext(Dispatchers.IO) {
        val loc = locator ?: return@withContext null
        val dav = runCatching { WebDavClient(loc.toSettings(), client) }.getOrNull() ?: return@withContext null
        val ext = track.fileName.substringAfterLast('.', "").lowercase()

        // 1. 外挂歌词：扫描时记录的同名 .lrc/.txt，其次按同名规则猜线上路径
        //    （歌词是后加的 / 旧曲库没记 lyricsPath 时靠这一步救回来）
        val candidates = listOfNotNull(track.lyricsPath) + lyricCandidates(loc.path)
        for (path in candidates.distinct()) {
            fetchLyrics(dav, client, path)?.let { return@withContext it }
        }

        // 2. 内嵌歌词：ID3 通常在头部，少数在尾部（FLAC 的 LYRICS 也可能靠后）
        for (range in listOf("bytes=0-2097152", "bytes=-2097152")) {
            val embedded = fetchBytes(dav, client, loc.path, range)?.let { EmbeddedLyrics.extract(it, ext) }
            if (embedded != null) return@withContext ParsedLyrics.parse(embedded)
        }

        null
    }

    /** 同名歌词候选路径：目录不变，只换扩展名（服务器大小写敏感，常见写法都试） */
    private fun lyricCandidates(audioPath: String): List<String> {
        val dir = audioPath.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val name = audioPath.substringAfterLast('/')
        val stem = name.substringBeforeLast('.', name)
        return listOf("lrc", "LRC", "txt", "TXT").map { "$dir$stem.$it" }
    }

    /** 线上歌词文件；不存在 / 空内容 / 返回网页都算失败，让调用方继续试下一个候选 */
    private fun fetchLyrics(dav: WebDavClient, client: OkHttpClient, path: String): ParsedLyrics? {
        val text = fetchBytes(dav, client, path)?.let(::decodeText)?.takeIf { it.isNotBlank() } ?: return null
        // 有些服务器对不存在的路径返回 200 + 网页，别把 HTML 当歌词
        if (text.trimStart().let { it.startsWith("<") || it.contains("<html", ignoreCase = true) }) return null
        return ParsedLyrics.parse(text).takeIf { it.lines.isNotEmpty() }
    }

    /** 取一段远程字节（可带 Range）；用于歌词、封面这类只需要文件头部/尾部的场景 */
    private fun fetchBytes(
        dav: WebDavClient,
        client: OkHttpClient,
        path: String,
        range: String? = null,
        max: Int = 2_097_152,
    ): ByteArray? = runCatching {
        val req = dav.authRequest(dav.urlFor(path))
            .apply { if (range != null) header("Range", range) }
            .build()
        client.newCall(req).execute().use { if (it.isSuccessful) readLimited(it.body, max) else null }
    }.getOrNull()

    /** 限量读取响应体：服务器忽略 Range 返回整文件时也不会把内存/流量打爆 */
    private fun readLimited(body: okhttp3.ResponseBody?, max: Int): ByteArray? {
        if (body == null) return null
        val buffer = ByteArray(max)
        var total = 0
        body.byteStream().use { input ->
            while (total < max) {
                val n = input.read(buffer, total, max - total)
                if (n <= 0) break
                total += n
            }
        }
        return if (total == max) buffer else buffer.copyOf(total)
    }

    private fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        return if (utf8.contains('\uFFFD')) {
            runCatching { String(bytes, charset("GBK")) }.getOrDefault(utf8)
        } else utf8
    }
}
