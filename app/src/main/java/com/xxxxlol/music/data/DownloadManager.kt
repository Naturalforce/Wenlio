package com.xxxxlol.music.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * 下载到本机音乐库。
 *
 * 目标位置：公共 Music 目录下的子文件夹，名字取「源文件夹路径的最后一段」。
 *   例：源文件夹 = Music/Default  ->  Music/Default/<歌>.flac
 *      源文件夹 = Music            ->  Music/Music/<歌>.flac
 *
 * Android 10+ 用 MediaStore 写入（不需要存储权限，也不会被扫成隐藏文件）；
 * Android 9 及以下直接写公共目录文件。
 */
object DownloadManager {

    data class Result(
        val trackId: String,
        val ok: Boolean,
        val message: String = "",
        val uri: String? = null,
    )

    /**
     * 下载根目录：公共 Music 下先建一个应用专属文件夹，
     * 再按源文件夹末级名分子目录。
     * 例：Music/wenlio/Default/xxx.flac
     */
    const val APP_FOLDER = "wenlio"

    /** 由源文件夹推出本地子目录：wenlio/<末级文件夹> */
    fun folderNameFor(folder: String, sourceName: String): String {
        val last = folder.trim().trim('/').substringAfterLast('/').trim()
        if (last.isNotEmpty()) return sanitize(last)
        val fallback = sourceName.trim().takeIf { it.isNotEmpty() } ?: "WebDAV"
        return sanitize(fallback)
    }

    /** 完整的相对路径（MediaStore 用）：Music/wenlio/Default/ */
    private fun relativePathFor(subFolder: String): String =
        "${Environment.DIRECTORY_MUSIC}/$APP_FOLDER/$subFolder/"

    private fun sanitize(name: String): String {
        val cleaned = name
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_")
            .trim().trim('.')
            .ifEmpty { "Music" }
        return if (cleaned.length > 60) cleaned.take(60) else cleaned
    }

    /**
     * 下载单首。已存在同名同大小则跳过。
     * 进度回调 (已下载字节, 总字节)，总字节为 0 表示未知。
     * [onStatus] 用于提示当前阶段（如「正在写入音乐库…」），
     * 否则大文件导入 MediaStore 时界面会一直停在 99% 像是卡死。
     */
    suspend fun download(
        context: Context,
        track: Track,
        locator: TrackLocator,
        client: OkHttpClient,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        /** 返回 true 时立即中断：让暂停/取消真正生效（阻塞 IO 不响应协程取消） */
        isCancelled: () -> Boolean = { false },
        onStatus: (String) -> Unit = {},
    ): Result = withContext(Dispatchers.IO) {
        try {
            val subFolder = folderNameFor(track.folder, track.sourceName)
            val displayName = uniqueName(track.fileName)

            // 优先级：已在下载目录 → 直接用；在播放缓存 → 直接复制过去（省流量）
            // 缓存必须校验完整度：正在缓存的那首只有 .part 文件，
            // 旧代码把它当成完整缓存直接复制，得到的下载文件必然是残缺的。
            val cached = AudioCache.find(context, track.id)
            val cacheComplete = cached != null && cached.length() > 0 &&
                (track.remoteSize <= 0 || cached.length() == track.remoteSize)
            if (!cacheComplete && cached != null) {
                // 大小对不上说明缓存被截断，留着只会再次复制出坏文件
                runCatching { cached.delete() }
            }
            if (cacheComplete) {
                onStatus("正在从播放缓存导入…")
                cached.inputStream().use { input ->
                    val total = cached.length()
                    val target = if (Build.VERSION.SDK_INT >= 29) {
                        writeViaMediaStoreResumable(
                            context, subFolder, displayName, input,
                            total, 0L, false, onProgress, isCancelled, onStatus,
                        )
                    } else {
                        writeViaFile(context, subFolder, displayName, input, total, onProgress, isCancelled)
                    }
                    // 写入失败必须如实报错，不能拿 null 当成功
                    if (target == null) {
                        return@withContext Result(track.id, false, "写入音乐目录失败")
                    }
                    return@withContext Result(
                        track.id, true,
                        "已从缓存复制到 Music/$APP_FOLDER/$subFolder",
                        target.toString(),
                    )
                }
            }

            val dav = WebDavClient(locator.toSettings().copy(rootPath = ""), client)
            // locator.path 是「相对音乐根」的路径，
            // 而上面把 rootPath 清空了，所以必须手动拼回音乐根，
            // 否则 URL 会缺一段目录 → 服务器返回 404。
            // （与 AudioCache / WebDavDataSource 里的拼法一致）
            val fullPath = listOf(
                locator.rootPath.trim().trim('/'),
                locator.path.trim().trim('/'),
            ).filter { it.isNotEmpty() }.joinToString("/")
            val url = dav.urlFor(fullPath)

            // ── 断点续传 ──
            // 上次暂停留下的 .part 文件大小就是已下载的字节数。
            //
            // 用**开放式** Range（`bytes=N-`）：闭合式（`bytes=N-(total-1)`）依赖
            // 事先拿到的总长度，扫描记录缺失/过期、或服务器内容变了就会要错区间，
            // 表现正是「偶发下载失败」。开放式由服务器自己决定边界，206 的
            // Content-Range 里会回报真实总长度，更稳。
            // 少数不认开放式 Range 的服务器会回 400/416/500，这时自动退回闭合式，
            // 还不行就从头下 —— 任何一步都不让下载直接挂掉。
            val already = partialSize(context, track)
            var knownTotal = track.remoteSize
            if (already > 0L && knownTotal <= already) {
                knownTotal = runCatching { headSize(dav, fullPath) }.getOrDefault(0L)
            }
            // 已经完整下到 .part（上次写入音乐库失败 / 进程被杀）：不必再走网络，直接导入
            if (Build.VERSION.SDK_INT >= 29 && knownTotal > 0 && already == knownTotal) {
                val part = partialFile(context, track)
                if (part.exists() && part.length() == knownTotal) {
                    onStatus("正在写入音乐库…")
                    val uri = importFileToMediaStore(context, subFolder, displayName, part) { f ->
                        reportProgress(onProgress, importDone(f, knownTotal), knownTotal)
                    }
                    if (uri != null) {
                        runCatching { part.delete() }
                        onProgress(1L, 1L)
                        return@withContext Result(
                            track.id, true,
                            "已保存到 Music/$APP_FOLDER/$subFolder",
                            uri.toString(),
                        )
                    }
                    return@withContext Result(track.id, false, "写入音乐目录失败")
                }
            }
            // 已下载量 >= 已知大小：旧数据不可信，从头开始
            var beginAt = if (knownTotal > 0 && already >= knownTotal) 0L else already

            var request = dav.authRequest(url).build()
            if (beginAt > 0L) {
                request = request.newBuilder().header("Range", "bytes=$beginAt-").build()
            }

            var response = openWithRetry(client, request, isCancelled)
                ?: return@withContext Result(track.id, false, "网络错误：连接服务器失败")

            // 服务器不认开放式 Range：退到闭合式再试一次
            if (beginAt > 0L && (response.code == 400 || response.code == 416 || response.code == 500)) {
                val end = runCatching { headSize(dav, fullPath) }.getOrDefault(0L)
                response.close()
                if (end > beginAt) {
                    request = dav.authRequest(url)
                        .header("Range", "bytes=$beginAt-${end - 1}")
                        .build()
                } else {
                    beginAt = 0L
                    request = dav.authRequest(url).build()
                }
                response = openWithRetry(client, request, isCancelled)
                    ?: return@withContext Result(track.id, false, "网络错误：连接服务器失败")
            }

            response.use { resp ->
                // 206 = 部分内容（续传成功）；200 = 服务器忽略 Range，从头给
                val resuming = resp.code == 206 && beginAt > 0L
                if (!resp.isSuccessful) {
                    return@withContext Result(track.id, false, "下载失败（HTTP ${resp.code}）")
                }
                val body = resp.body ?: return@withContext Result(track.id, false, "响应为空")
                // 总大小：206 的 Content-Range 最可信；200 用本次响应长度；
                // 都拿不到再退回扫描记录（仍为 0 就显示不确定进度）。
                val contentLength = body.contentLength()
                val total = when {
                    resuming -> contentRangeTotal(resp.header("Content-Range")).takeIf { it > 0 } ?: knownTotal
                    contentLength > 0 -> contentLength
                    knownTotal > 0 -> knownTotal
                    else -> 0L
                }
                val startAt = if (resuming) beginAt else 0L
                // 服务器忽略了 Range（200 从头给）：旧 .part 必须作废，
                // 否则会把「开头的数据」追加到「中间的数据」后面，文件直接损坏。
                if (!resuming && already > 0L) deletePartial(context, track)

                // SDK 29+ 必须走 MediaStore：直接写 /storage/emulated/0 会 EPERM。
                // MediaStore 不支持追加写，所以续传用「先下到 app 私有目录的 .part，
                // 完成后导入 MediaStore」的方式。
                val writesTo = if (Build.VERSION.SDK_INT >= 29) {
                    writeViaMediaStoreResumable(
                        context, subFolder, displayName, body.byteStream(),
                        total, startAt, resuming, onProgress, isCancelled, onStatus,
                    )
                } else {
                    writeViaFile(
                        context, subFolder, displayName, body.byteStream(), total,
                        onProgress, isCancelled, append = resuming, startAt = startAt,
                    )
                }
                // 写完了但导出 MediaStore 失败：这是真失败，不能报成功
                if (writesTo == null) {
                    val msg = if (freeSpaceBytes() < 64L * 1024 * 1024) {
                        "存储空间不足，写入音乐目录失败"
                    } else {
                        "写入音乐目录失败"
                    }
                    return@withContext Result(track.id, false, msg)
                }
                val from = if (resuming) "（从 ${formatBytes(startAt)} 续传）" else ""
                Result(track.id, true, "已保存到 Music/$APP_FOLDER/$subFolder$from", writesTo.toString())
            }
        } catch (e: Exception) {
            Result(track.id, false, e.message ?: "下载出错")
        }
    }

    /**
     * 发请求并处理「偶发失败」：连接超时/被重置这类瞬时错误重试两次。
     * HTTP 错误码不重试（交回调用方按状态码决定退路）。
     */
    private fun openWithRetry(
        client: OkHttpClient,
        request: Request,
        isCancelled: () -> Boolean,
    ): okhttp3.Response? {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            if (isCancelled()) return null
            try {
                return client.newCall(request).execute()
            } catch (e: java.io.IOException) {
                lastError = e
                if (isCancelled()) return null
                if (attempt < 2) runCatching { Thread.sleep(600L * (attempt + 1)) }
            }
        }
        android.util.Log.w("WenlioDownload", "connect failed: ${lastError?.message}")
        return null
    }

    /** 从 `bytes 0-99/1234` 取总长度；未知（*）返回 0 */
    private fun contentRangeTotal(header: String?): Long {
        val h = header ?: return 0L
        return h.substringAfterLast('/', "0").trim().toLongOrNull() ?: 0L
    }

    private fun uniqueName(fileName: String): String {
        val base = fileName.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim()
        val safe = if (base.isEmpty()) "track.mp3" else base
        // 文件名过长会让 MediaStore.insert 直接失败（部分机型/文件系统 255 字节上限），
        // 保留扩展名、截短主体。
        if (safe.length <= 100) return safe
        val dot = safe.lastIndexOf('.')
        val ext = if (dot > 0 && safe.length - dot <= 8) safe.substring(dot) else ""
        val stem = if (dot > 0) safe.substring(0, dot) else safe
        return stem.take((100 - ext.length).coerceAtLeast(1)).trimEnd('.', ' ') + ext
    }

    private fun mimeFor(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "m4a", "alac" -> "audio/mp4"
            "aac" -> "audio/aac"
            "wav" -> "audio/wav"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "aiff", "aif" -> "audio/aiff"
            "ape" -> "audio/ape"
            else -> "audio/*"
        }
    }

    private fun writeViaFile(
        context: Context,
        subFolder: String,
        displayName: String,
        input: java.io.InputStream,
        total: Long,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean = { false },
        /** true = 追加到已有 .part（断点续传）；false = 重头写 */
        append: Boolean = false,
        /** 本次数据在整首歌里的起始偏移（续传时为已下载字节数） */
        startAt: Long = 0L,
    ): Uri? {
        val dir = File(
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), APP_FOLDER),
            subFolder,
        )
        if (!dir.exists()) dir.mkdirs()
        val target = File(dir, displayName)
        if (target.exists() && total > 0 && target.length() == total) return Uri.fromFile(target)

        val tmp = File(dir, "$displayName.part")
        val already = if (append && tmp.exists()) tmp.length() else 0L
        try {
            // append 模式：保留已下载部分，从末尾继续写
            val stream = if (append && already > 0) {
                java.io.FileOutputStream(tmp, true)
            } else {
                java.io.FileOutputStream(tmp, false)
            }
            stream.use { out ->
                copyWithProgress(input, out, already, total, onProgress, isCancelled)
            }
        } catch (e: java.io.InterruptedIOException) {
            // 暂停：保留 .part 供下次续传。只有主动取消才删除。
            throw e
        }
        if (target.exists()) target.delete()
        // renameTo 偶发返回 false（文件被扫描/占用）：退化为复制，别把成品丢掉
        if (!tmp.renameTo(target)) {
            if (!runCatching {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                    target.exists() && target.length() > 0
                }.getOrDefault(false)
            ) {
                return null
            }
        }
        // 完整性校验：长度对不上就是残文件，绝不能留在音乐目录冒充成品
        if (total > 0 && target.length() != total) {
            android.util.Log.w(
                "WenlioDownload",
                "file size mismatch ${target.length()} != $total: ${target.name}",
            )
            runCatching { target.delete() }
            return null
        }
        // 真正写完才报 100%：之前是数据流没读完就显示满格，看起来「100% 但不结束」
        onProgress(1L, 1L)
        // 文件模式下写完不会自动进 MediaStore，
        // 主动通知扫描，否则 localUriFor 查不到、对勾不显示。
        runCatching { scanFile(context, target) }
        return Uri.fromFile(target)
    }

    /**
     * 边读边写，带取消与进度回调（两套下载路径共用）。
     *
     * @param startAt 已写入字节数（断点续传的起点）
     * @param mapProgress 写入量 → 对外进度（导入阶段需要压到 95% 以内）
     */
    private fun copyWithProgress(
        input: java.io.InputStream,
        out: java.io.OutputStream,
        startAt: Long,
        total: Long,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean,
        bufferSize: Int = 64 * 1024,
        mapProgress: (Long) -> Long = { it },
    ) {
        val buffer = ByteArray(bufferSize)
        var written = startAt
        reportProgress(onProgress, mapProgress(written), total)
        while (true) {
            if (isCancelled()) throw java.io.InterruptedIOException("cancelled")
            val n = input.read(buffer)
            if (n <= 0) break
            out.write(buffer, 0, n)
            written += n
            reportProgress(onProgress, mapProgress(written), total)
        }
        out.flush()
    }

    /**
     * 进度上报：永远不超过 (total - 1)。
     *
     * 「下载进度到达 100% 但没结束」的根因之一：进度按「已写入/总长」算，
     * 服务器 Content-Length 偏大（或续传偏移算错）时，进度先顶到 1.0，
     * 而收尾（导入 MediaStore / 改名 / 扫描）还没做。这里把 1.0 留给完成态，
     * 完成时再单独推一次满格。
     */
    private fun reportProgress(onProgress: (Long, Long) -> Unit, written: Long, total: Long) {
        if (total <= 0L) {
            onProgress(written, total)
        } else {
            onProgress(written.coerceAtMost(total - 1L).coerceAtLeast(0L), total)
        }
    }

    /**
     * 进度分段：网络下载最多占 95%，剩下的留给「写入音乐库」。
     * 大文件导入 MediaStore 是一次完整复制，以前这段时间进度一直停在 99%，
     * 看起来像卡死。分段后能看到进度在 95%→ 99% 之间继续走，
     * 配合 [onStatus] 的文字提示就不像卡住了。
     */
    private const val NETWORK_PROGRESS = 0.95f
    private const val IMPORT_PROGRESS = 0.04f

    private fun networkDone(done: Long, total: Long): Long =
        if (total <= 0L) done else (done * NETWORK_PROGRESS).toLong().coerceAtMost(total - 1L)

    private fun importDone(fraction: Float, total: Long): Long =
        if (total <= 0L) {
            0L
        } else {
            ((NETWORK_PROGRESS + IMPORT_PROGRESS * fraction.coerceIn(0f, 1f)) * total)
                .toLong().coerceAtMost(total - 1L)
        }

    /** 公共存储剩余空间（拿不到就当无限，不影响主流程） */
    private fun freeSpaceBytes(): Long = runCatching {
        val stat = android.os.StatFs(Environment.getExternalStorageDirectory().absolutePath)
        stat.availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    /** 通知媒体库扫捎刚写入的文件 */
    private fun scanFile(context: Context, file: File) {
        runCatching {
            android.media.MediaScannerConnection.scanFile(
                context,
                arrayOf(file.absolutePath),
                null,
                null,
            )
        }
    }

    /** HEAD 取文件总大小（用于断点续传计算 Range 终点） */
    private fun headSize(dav: WebDavClient, fullPath: String): Long {
        val req = dav.authRequest(dav.urlFor(fullPath)).head().build()
        return dav.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) 0L
            else resp.header("Content-Length")?.toLongOrNull() ?: 0L
        }
    }

    /**
     * 查询某首曲目已下载的字节数（临时 .part 文件大小）。
     * 供断点续传时决定 Range 起点。
     *
     * 注意：.part 放在 app 私有 cacheDir/downloads ——
     * SDK 29+ 直接写 /storage/emulated/0 会 EPERM。
     */
    fun partialSize(context: Context, track: Track): Long {
        val tmp = partialFile(context, track)
        return if (tmp.exists()) tmp.length() else 0L
    }

    /** 临时 .part 文件位置（与 writeViaMediaStoreResumable 一致） */
    private fun partialFile(context: Context, track: Track): File {
        val subFolder = folderNameFor(track.folder, track.sourceName)
        val name = uniqueName(track.fileName)
        val tmpDir = File(context.cacheDir, "downloads")
        return File(tmpDir, "${subFolder.replace('/', '_')}_$name.part")
    }

    /** 删除某首曲目的 .part 半成品（取消时用） */
    fun deletePartial(context: Context, track: Track) {
        runCatching { partialFile(context, track).delete() }
    }

    /**
     * MediaStore 写入 + 断点续传。
     *
     * 矛盾：
     * - SDK 29+ 直接写 /storage/emulated/0 会 EPERM，必须走 MediaStore
     * - MediaStore 的 OutputStream 不支持追加写
     *
     * 解法：
     * 1. 先下载到 app 私有目录（cacheDir/downloads）的 .part 文件（可追加）
     * 2. 下载完成后，把整个文件复制进 MediaStore
     * 3. 删除临时文件
     *
     * 这样既绕开权限，又能断点续传。
     */
    private suspend fun writeViaMediaStoreResumable(
        context: Context,
        subFolder: String,
        displayName: String,
        input: java.io.InputStream,
        total: Long,
        already: Long,
        resuming: Boolean,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean,
        onStatus: (String) -> Unit,
        /** 本次数据在整首歌里的起始偏移（决定是否追加） */
        startAt: Long = if (resuming) already else 0L,
    ): Uri? {
        // 1. 先写到私有目录的 .part
        val tmpDir = File(context.cacheDir, "downloads").apply { mkdirs() }
        val tmp = File(tmpDir, "${subFolder.replace('/', '_')}_$displayName.part")
        // 续传且旧 .part 确实在才追加；否则一律从头写（避免把新开头的字节接在旧尾巴上）
        val canAppend = resuming && startAt > 0L && tmp.exists() && tmp.length() == startAt
        val base = if (canAppend) startAt else 0L

        try {
            java.io.FileOutputStream(tmp, canAppend).use { out ->
                copyWithProgress(
                    input = input,
                    out = out,
                    startAt = base,
                    total = total,
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                    bufferSize = 256 * 1024,
                    mapProgress = { networkDone(it, total) },
                )
            }
        } catch (e: java.io.InterruptedIOException) {
            // 暂停：保留 .part 供下次续传
            throw e
        }

        // 网络读完先校验长度：服务器提前断流时 copyTo 不一定抛异常，
        // 不校验就会把残文件导进音乐目录。
        if (total > 0 && tmp.length() != total) {
            android.util.Log.w(
                "WenlioDownload",
                "part size mismatch ${tmp.length()} != $total: ${tmp.name}",
            )
            // 比预期小：保留给下次续传；比预期大：数据不可信，丢掉
            if (tmp.length() > total) runCatching { tmp.delete() }
            return null
        }

        // 2. 导入 MediaStore（进度从 95% 到 99%，并给文字提示）
        onStatus("正在写入音乐库…")
        val uri = importFileToMediaStore(context, subFolder, displayName, tmp) { fraction ->
            reportProgress(onProgress, importDone(fraction, total), total)
        }
        // 3. 成功才删临时文件；失败保留 .part，重试时可直接导入不用重新下载
        if (uri != null) {
            runCatching { tmp.delete() }
            // 导入成功才算真正完成：进度满格只落在「已完成」这一刻
            onProgress(1L, 1L)
        }
        return uri
    }

    /** 导入串行化：3 个下载任务同时收尾时，MediaStore 并发 insert/写入在部分机型上会失败 */
    private val importMutex = Mutex()

    /** 把已下载完的临时文件导入 MediaStore（失败最多重试 3 次，间隔 0.5s） */
    private suspend fun importFileToMediaStore(
        context: Context,
        subFolder: String,
        displayName: String,
        src: File,
        onCopyProgress: (Float) -> Unit = {},
    ): Uri? = importMutex.withLock {
        repeat(3) { attempt ->
            val uri = runCatching {
                importOnceToMediaStore(context, subFolder, displayName, src, onCopyProgress)
            }.onFailure {
                android.util.Log.w(
                    "WenlioDownload",
                    "import attempt ${attempt + 1} failed (${displayName}): ${it.message}",
                    it,
                )
            }.getOrNull()
            if (uri != null) return@withLock uri
            if (attempt < 2) kotlinx.coroutines.delay(500L)
        }
        null
    }

    private fun importOnceToMediaStore(
        context: Context,
        subFolder: String,
        displayName: String,
        src: File,
        onCopyProgress: (Float) -> Unit,
    ): Uri? {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relative = relativePathFor(subFolder)

        // 删掉同位置旧记录，避免重复（删不掉别的 App 的文件也无妨）
        resolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.RELATIVE_PATH}=? AND ${MediaStore.Audio.Media.DISPLAY_NAME}=?",
            arrayOf(relative, displayName),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                runCatching {
                    resolver.delete(ContentUris.withAppendedId(collection, c.getLong(0)), null, null)
                }
            }
        }

        val len = src.length()
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, mimeFor(displayName))
            put(MediaStore.Audio.Media.RELATIVE_PATH, relative)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.SIZE, len)
            // 写入期间标记 pending：媒体扫描器不会去动半成品，写完再发布。
            // 部分机型不做这一步会在扫描时占用文件/失败。
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
        }
        val itemUri = resolver.insert(collection, values) ?: return null
        try {
            var written = 0L
            val pfd = resolver.openFileDescriptor(itemUri, "w")
                ?: throw java.io.IOException("openFileDescriptor returned null")
            val out = java.io.FileOutputStream(pfd.fileDescriptor)
            // 写入卡住（FUSE/媒体扫描占住文件）超过 1 秒算本次失败，交给上层重试
            val lastProgress = java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtime())
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            val stalled = java.util.concurrent.atomic.AtomicBoolean(false)
            val watcher = Thread {
                while (!finished.get()) {
                    if (android.os.SystemClock.elapsedRealtime() - lastProgress.get() > 1000L) {
                        stalled.set(true)
                        runCatching { pfd.close() }
                        return@Thread
                    }
                    runCatching { Thread.sleep(100L) }
                }
            }.apply {
                isDaemon = true
                start()
            }
            try {
                src.inputStream().use { input ->
                    val buffer = ByteArray(512 * 1024)
                    while (true) {
                        if (stalled.get()) throw java.io.IOException("write stalled >1s")
                        val n = input.read(buffer)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                        written += n
                        lastProgress.set(android.os.SystemClock.elapsedRealtime())
                        onCopyProgress(written.toFloat() / len.coerceAtLeast(1L))
                    }
                }
                out.flush()
            } finally {
                finished.set(true)
                watcher.interrupt()
                runCatching { out.close() }
                runCatching { pfd.close() }
            }
            if (stalled.get()) throw java.io.IOException("write stalled >1s")
            // 拷完再校验一次：写入被截断时长度会对不上
            if (written != len) throw java.io.IOException("copied $written / $len")
            if (Build.VERSION.SDK_INT >= 29) {
                resolver.update(
                    itemUri,
                    ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            return itemUri
        } catch (e: Exception) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw e
        }
    }

    /**
     * 清理孤立的 .part 临时文件。
     *
     * 只删「文件修改时间超过 24 小时」的，避免误删正在等待续传的任务。
     * 注意：不要用它做单次取消后的清理 —— 那里应调 [deletePartial]。
     */
    fun cleanupPartFiles(context: Context) {
        // .part 现在放在 app 私有 cacheDir/downloads（SDK 29+ 无法直接写公共目录）
        val root = File(context.cacheDir, "downloads")
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        root.listFiles()?.forEach { f ->
            if (f.isFile && f.name.endsWith(".part") && f.lastModified() < cutoff) {
                runCatching { f.delete() }
            }
        }
    }

    /**
     * 删除本地副本（下载目录里的文件 + 播放缓存）。
     * 不碰服务器。
     * @return true 表示至少删掉了一份
     */
    suspend fun deleteLocal(context: Context, track: Track): Boolean = withContext(Dispatchers.IO) {
        var removed = false

        // 1. 下载目录（MediaStore）
        val uri = localUriFor(context, track)
        if (uri != null) {
            runCatching {
                removed = context.contentResolver.delete(uri, null, null) > 0 || removed
            }
        }
        // 2. 旧版直接文件路径
        runCatching {
            val dir = File(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), APP_FOLDER),
                folderNameFor(track.folder, track.sourceName),
            )
            val f = File(dir, uniqueName(track.fileName))
            if (f.exists()) {
                removed = f.delete() || removed
            }
        }
        // 3. 播放缓存
        runCatching {
            val cached = com.xxxxlol.music.data.AudioCache.find(context, track.id)
            if (cached != null) removed = cached.delete() || removed
        }
        removed
    }

    /** 文件大小格式化，供 UI 复用 */
    fun formatBytes(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024 -> "${bytes / 1024} KB"
        else -> "${String.format("%.1f", bytes / 1024.0 / 1024.0)} MB"
    }

    /**
     * 查本地是否已有这首的副本。
     * 走「Music/<末级文件夹>/<文件名>」约定，找不到就按 DISPLAY_NAME 全局找一次。
     */
    fun localUriFor(context: Context, track: Track): Uri? {
        val resolver = context.contentResolver
        val subFolder = folderNameFor(track.folder, track.sourceName)
        val name = uniqueName(track.fileName)
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(MediaStore.Audio.Media._ID)
        val exact = resolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.RELATIVE_PATH}=? AND ${MediaStore.Audio.Media.DISPLAY_NAME}=?",
            arrayOf(relativePathFor(subFolder), name),
            null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        if (exact != null) return ContentUris.withAppendedId(collection, exact)

        val byName = resolver.query(
            collection, projection,
            "${MediaStore.Audio.Media.DISPLAY_NAME}=?",
            arrayOf(name),
            null,
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        return byName?.let { ContentUris.withAppendedId(collection, it) }
    }

    /** 本地是否已下载（不打开文件，仅查库） */
    fun isDownloaded(context: Context, track: Track): Boolean = localUriFor(context, track) != null

    /** 同一首曲目的判定键：标题 + 艺人 + 专辑（规范化后逐项比较） */
    fun identityKey(title: String, artist: String, album: String): String =
        TrackKey.of(title, artist, album)

    fun identityKey(track: Track): String = TrackKey.of(track)

    /**
     * 本机（Music/wenlio 下）已存在的曲目，按「标题+艺人+专辑」建索引。
     *
     * 用途：线上源里的歌，只要本机有一首歌这三项完全一致，就算已下载 ——
     * 文件名/格式可以不同（flac vs mp3），只要唱片信息一致就是同一首。
     */
    fun localIdentityKeys(context: Context): Set<String> {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val root = "${Environment.DIRECTORY_MUSIC}/$APP_FOLDER/"
        val keys = HashSet<String>()
        resolver.query(
            collection,
            arrayOf(
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.RELATIVE_PATH,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(3) ?: continue
                // 只认本应用下载目录里的文件，避免别的 App 的歌也算进来
                if (!path.startsWith(root)) continue
                val title = TrackKey.fixMojibake(c.getString(0) ?: continue)
                val artist = TrackKey.fixMojibake(c.getString(1).orEmpty())
                val album = TrackKey.fixMojibake(c.getString(2).orEmpty())
                if (title.isBlank()) continue
                keys.add(identityKey(title, artist, album))
            }
        }
        return keys
    }

    /**
     * 按「标题+艺人+专辑」把线上曲目标成已下载。
     *
     * [base] 是原有判定结果（文件名/URI 命中），这里再补上「同名同唱片」的那部分。
     */
    fun downloadedIdsByIdentity(
        context: Context,
        tracks: List<Track>,
        base: Set<String> = emptySet(),
    ): Set<String> {
        val keys = localIdentityKeys(context)
        if (keys.isEmpty()) return base
        val out = base.toMutableSet()
        for (t in tracks) {
            if (t.id in out) continue
            if (identityKey(t) in keys) out.add(t.id)
        }
        return out
    }

    /** 已下载曲目 id 集合，用于列表打勾 */
    fun downloadedIds(context: Context, tracks: List<Track>): Set<String> {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val names = tracks.mapNotNull { it.fileName.takeIf { n -> n.isNotBlank() } }.toSet()
        if (names.isEmpty()) return emptySet()

        val found = mutableSetOf<String>()
        resolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media.DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0) ?: continue
                if (n in names) found.add(n)
            }
        }
        return tracks.filter { it.fileName in found }.map { it.id }.toSet()
    }

    /**
     * 「本地可用」曲目 id：下载目录 + 播放缓存。
     * 列表打勾用这个（缓存也算，用户看到的是「本地有」）。
     */
    fun localAvailableIds(context: Context, tracks: List<Track>): Set<String> {
        val downloaded = downloadedIds(context, tracks)
        val cached = tracks.filter { AudioCache.find(context, it.id) != null }.map { it.id }.toSet()
        return downloaded + cached
    }

    /** 本机 Music 目录下已下载的子文件夹列表 */
    fun downloadedFolders(context: Context): List<String> {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }
        val out = linkedSetOf<String>()
        resolver.query(
            collection,
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0) ?: continue
                if (p.startsWith("${Environment.DIRECTORY_MUSIC}/$APP_FOLDER/")) {
                    out.add(p.removePrefix("${Environment.DIRECTORY_MUSIC}/$APP_FOLDER/").trimEnd('/'))
                }
            }
        }
        return out.filter { it.isNotEmpty() }.sorted()
    }
}
