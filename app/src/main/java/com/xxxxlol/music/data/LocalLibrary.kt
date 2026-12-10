package com.xxxxlol.music.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.xxxxlol.music.data.LocalLibrary.LOCAL_SOURCE_ID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 本机音乐扫描：只扫公共 Music 目录（含子文件夹），通过 MediaStore 读取。
 * 生成的 Track 与远程曲目同一个模型，sourceId 固定为 [LOCAL_SOURCE_ID]。
 */
object LocalLibrary {

    const val LOCAL_SOURCE_ID = "__local__"
    const val LOCAL_SOURCE_NAME = "本机音乐"

    private val audioExts = setOf(
        "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "oga", "aiff", "aif", "alac",
    )

    suspend fun scan(
        context: Context,
        /** true 时直接读音频文件标签；MediaStore 的专辑列常被目录名填充，不能当准 */
        readTags: Boolean = false,
        onProgress: (done: Int, total: Int, title: String?) -> Unit = { _, _, _ -> },
    ): List<Track> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        data class Row(
            val id: Long,
            val name: String,
            val relativePath: String,
            val artist: String,
            val album: String,
            val title: String,
            val duration: Long,
            val year: Int,
            val track: Int,
        )

        val rows = mutableListOf<Row>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.TRACK,
        )
        resolver.query(collection, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val relative = c.getString(2) ?: continue
                // 只收 Music 目录下的文件
                if (!relative.startsWith("${Environment.DIRECTORY_MUSIC}/") &&
                    !relative.startsWith("${Environment.DIRECTORY_MUSIC}") 
                ) continue
                val name = c.getString(1) ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext !in audioExts) continue
                rows.add(
                    Row(
                        id = c.getLong(0),
                        name = name,
                        relativePath = relative,
                        artist = c.getString(3) ?: "",
                        album = c.getString(4) ?: "",
                        title = c.getString(5) ?: "",
                        duration = c.getLong(6),
                        year = c.getInt(7),
                        track = c.getInt(8),
                    )
                )
            }
        }

        val total = rows.size
        val out = mutableListOf<Track>()
        // 本机内部也去重：同一首歌可能被 MediaStore 登记多次
        // （重复扫描、文件夹改名、云同步产生副本等）
        val seen = HashMap<String, Track>()
        rows.forEachIndexed { index, row ->
            val relDir = row.relativePath.removePrefix("${Environment.DIRECTORY_MUSIC}/").trimEnd('/')
            val ext = row.name.substringAfterLast('.', "").lowercase()

            var title = com.xxxxlol.music.util.TextSanitizer.cleanOr(
                TrackKey.fixMojibake(
                    row.title.takeIf { it.isNotBlank() } ?: row.name.substringBeforeLast('.'),
                ),
                row.name.substringBeforeLast('.'),
            )
            var artist = com.xxxxlol.music.util.TextSanitizer.cleanOr(
                TrackKey.fixMojibake(
                    row.artist.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "",
                ),
                "未知歌手",
            )
            // MediaStore 的 ALBUM 列会被下载目录名（Classic/Default）填充，
            // 这里不再信任它；以文件标签为准，没有标签就是未知专辑。
            var album = "未知专辑"
            var genre = "未分类"
            var year = row.year.takeIf { it > 0 }
            var trackNo = (row.track / 1000).takeIf { it > 0 }
            var discNo = (row.track % 1000).takeIf { it > 0 }
            var durationMs = row.duration
            var bitrateKbps: Int? = null
            var sampleRate: Int? = null

            if (readTags) {
                val uri = ContentUris.withAppendedId(collection, row.id)
                val meta = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        // 与线上扫描一致：读 1.5MB 头部，FLAC/MP3/OGG 的标签都在这里
                        val buffer = ByteArray(1_536_000)
                        var len = 0
                        while (len < buffer.size) {
                            val n = input.read(buffer, len, buffer.size - len)
                            if (n <= 0) break
                            len += n
                        }
                        if (len == 0) null else MetadataParser.parse(buffer.copyOf(len), ext)
                    }
                }.getOrNull()
                if (meta != null) {
                    meta.title?.let {
                        com.xxxxlol.music.util.TextSanitizer.clean(TrackKey.fixMojibake(it))?.let { v -> title = v }
                    }
                    meta.artist?.let {
                        com.xxxxlol.music.util.TextSanitizer.clean(TrackKey.fixMojibake(it))?.let { v -> artist = v }
                    }
                    meta.album?.let {
                        com.xxxxlol.music.util.TextSanitizer.clean(TrackKey.fixMojibake(it))?.let { v -> album = v }
                    }
                    meta.genre?.let {
                        com.xxxxlol.music.util.TextSanitizer.clean(it)?.let { v -> genre = GenreMapper.normalize(v) }
                    }
                    meta.year?.takeIf { it in 1800..2100 }?.let { year = it }
                    meta.trackNo?.let { trackNo = it }
                    meta.discNo?.let { discNo = it }
                    if (meta.durationMs > 0) durationMs = meta.durationMs
                    bitrateKbps = meta.bitrateKbps
                    sampleRate = meta.sampleRate
                }
            }

            onProgress(index + 1, total, title)

            val id = "local:" + row.id
            val track = Track(
                id = id,
                    path = row.relativePath + row.name,
                    fileName = row.name,
                    title = title,
                    artist = artist,
                    album = album,
                    albumArtist = "",
                    genre = genre,
                    rawGenre = "",
                    year = year,
                    trackNo = trackNo,
                    discNo = discNo,
                    durationMs = durationMs,
                    bitrateKbps = bitrateKbps,
                    sampleRate = sampleRate,
                    lossless = ext in setOf("flac", "wav", "aiff", "aif", "alac"),
                    codec = ext.uppercase(),
                    hasArtwork = true,
                    hasEmbeddedLyrics = false,
                    lyricsPath = null,
                    sourceId = LOCAL_SOURCE_ID,
                    sourceName = LOCAL_SOURCE_NAME,
                    sourceKey = LOCAL_SOURCE_ID,
                    folder = relDir,
                    localUri = ContentUris.withAppendedId(collection, row.id).toString(),
                )

            // 去重键：标题 + 艺人 + 专辑（与合并逻辑一致）
            val key = TrackKey.of(track)
            if (seen.putIfAbsent(key, track) == null) {
                out.add(track)
            }
        }
        out
    }

    /** 从 MediaStore 取专辑封面 */
    fun albumArtUri(context: Context, albumId: Long): Uri? =
        ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

    /** 读取封面嵌入图（本地文件兜底，用于没有专辑封面的情况） */
    fun embeddedArtwork(context: Context, uriString: String): ByteArray? {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriString))
                retriever.embeddedPicture
            } finally {
                retriever.release()
            }
        }.getOrNull()
    }
}
