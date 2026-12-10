package com.xxxxlol.music.data

/** 曲目、专辑、歌手、流派等数据模型 */

data class Track(
    val id: String,
    val path: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,           // 已归一为中文
    val rawGenre: String,
    val year: Int?,
    val trackNo: Int?,
    val discNo: Int?,
    val durationMs: Long,
    val bitrateKbps: Int?,
    val sampleRate: Int?,
    val lossless: Boolean,
    val codec: String,
    val hasArtwork: Boolean,
    val hasEmbeddedLyrics: Boolean = false,
    val lyricsPath: String? = null,
    val sourceId: String = "",
    val sourceName: String = "",
    val sourceKey: String = "",
    val folder: String = "",
    /** 本机音乐：MediaStore 的 content:// 地址；远程曲目为 null */
    val localUri: String? = null,
    /** 远程文件大小，用于缓存校验 */
    val remoteSize: Long = 0L,
    /** 远程文件修改时间（服务器原样字符串），用于缓存校验 */
    val remoteModified: String = "",
    /** 已缓存到本地的文件路径（cacheDir/audio），null 表示未缓存 */
    val cachedPath: String? = null,
) {
    val albumKey: String get() = "${album.lowercase()}\u0001${albumArtistOrArtist.lowercase()}"
    val albumArtistOrArtist: String get() = albumArtist.ifBlank { artist }
    val hasLyrics: Boolean get() = lyricsPath != null || hasEmbeddedLyrics
    val isLocal: Boolean get() = localUri != null
    val qualityLabel: String
        get() = buildString {
            append(codec)
            bitrateKbps?.let { if (!lossless) append(" · $it kbps") }
            if (lossless && sampleRate != null) append(" · ${"%.1f".format(sampleRate / 1000f)} kHz")
        }
}

data class Album(
    val id: String,
    val name: String,
    val artist: String,
    val year: Int?,
    val genre: String,
    val trackIds: List<String>,
    val hasArtwork: Boolean,
    val durationMs: Long,
)

data class Artist(
    val id: String,
    val name: String,
    val albumCount: Int,
    val trackCount: Int,
)

data class GenreGroup(
    val id: String,
    val name: String,
    val trackCount: Int,
)

data class MusicLibrary(
    val sources: List<WebDavSource> = emptyList(),
    val generatedAt: Long = 0L,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val genres: List<GenreGroup> = emptyList(),
    val locators: Map<String, TrackLocator> = emptyMap(),
) {
    private val trackIndex: Map<String, Track> by lazy { tracks.associateBy { it.id } }
    private val albumIndex: Map<String, Album> by lazy { albums.associateBy { it.id } }

    fun track(id: String): Track? = trackIndex[id]
    fun album(id: String): Album? = albumIndex[id]
    fun locator(id: String): TrackLocator? = locators[id]

    fun tracksOf(album: Album): List<Track> =
        album.trackIds.mapNotNull { trackIndex[it] }
            .sortedWith(
                compareBy<Track> { it.discNo ?: 0 }
                    .thenBy { it.trackNo ?: 0 }
                    .thenBy(com.xxxxlol.music.util.ChineseTextOrder.comparator()) { it.title },
            )

    fun tracksOfArtist(name: String): List<Track> =
        tracks.filter { it.artist == name }
            .sortedWith(
                com.xxxxlol.music.util.ChineseTextOrder.by<Track>({ it.album })
                    .thenBy { it.discNo ?: 0 }
                    .thenBy { it.trackNo ?: 0 },
            )

    fun albumsOfArtist(name: String): List<Album> = albums.filter { it.artist == name }

    fun tracksOfGenre(name: String): List<Track> =
        tracks.filter { it.genre == name }
            .sortedWith(
                com.xxxxlol.music.util.ChineseTextOrder.by<Track>({ it.artist }, { it.album })
                    .thenBy { it.trackNo ?: 0 },
            )

    fun search(query: String): List<Track> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return tracks.filter {
            it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q) ||
                it.genre.lowercase().contains(q)
        }.take(200)
    }

    val isEmpty: Boolean get() = tracks.isEmpty()

    companion object {
        val EMPTY = MusicLibrary()
    }
}

/** 扫描进度回调 */
data class ScanProgress(
    val phase: Phase,
    val current: Int = 0,
    val total: Int = 0,
    val message: String = "",
    val currentTitle: String? = null,
) {
    enum class Phase { LISTING, METADATA, GROUPING, DONE }
}
