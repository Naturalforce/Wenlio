package com.xxxxlol.music.ui.preview

import com.xxxxlol.music.data.Album
import com.xxxxlol.music.data.Artist
import com.xxxxlol.music.data.GenreGroup
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Track

/**
 * Compose Preview 专用假数据。
 *
 * 只在 IDE 预览和 debug 构建里用；不含真实网络/磁盘访问，
 * 所以每个 composable 都能独立预览，不用先把 App 跑起来。
 */
object PreviewData {

    fun track(
        id: String = "t1",
        title: String = "夜に駆ける",
        artist: String = "YOASOBI",
        album: String = "THE BOOK",
        genre: String = "流行",
        durationMs: Long = 261_000L,
        trackNo: Int = 1,
        hasArtwork: Boolean = true,
        hasEmbeddedLyrics: Boolean = false,
        lyricsPath: String? = null,
    ) = Track(
        id = id,
        path = "Default/$title.flac",
        fileName = "$title.flac",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = genre,
        rawGenre = genre,
        year = 2019,
        trackNo = trackNo,
        discNo = 1,
        durationMs = durationMs,
        bitrateKbps = 1411,
        sampleRate = 44100,
        lossless = true,
        codec = "FLAC",
        hasArtwork = hasArtwork,
        hasEmbeddedLyrics = hasEmbeddedLyrics,
        lyricsPath = lyricsPath,
        sourceId = "src1",
        sourceName = "Nextcloud",
        sourceKey = "src1",
        folder = "Default",
        remoteSize = 40_000_000L,
    )

    val tracks: List<Track> = listOf(
        track(id = "t1", title = "夜に駆ける", trackNo = 1),
        track(id = "t2", title = "Biri-Biri", album = "Biri-Biri", trackNo = 2),
        track(id = "t3", title = "アドベンチャー", album = "THE BOOK 2", trackNo = 3),
        track(id = "t4", title = "群青", album = "THE BOOK", trackNo = 4, hasEmbeddedLyrics = true),
        track(id = "t5", title = "怪物", album = "THE BOOK 2", trackNo = 5, artist = "YOASOBI"),
    )

    val albums: List<Album> = listOf(
        Album("a1", "THE BOOK", "YOASOBI", 2019, "流行", listOf("t1", "t4"), true, 12_000_000L),
        Album("a2", "Biri-Biri", "YOASOBI", 2023, "流行", listOf("t2"), true, 261_000L),
        Album("a3", "THE BOOK 2", "YOASOBI", 2021, "流行", listOf("t3", "t5"), true, 900_000L),
    )

    val artists: List<Artist> = listOf(
        Artist("ar1", "YOASOBI", 3, 5),
        Artist("ar2", "Creepy Nuts", 1, 2),
        Artist("ar3", "Michael Jackson", 2, 3),
    )

    val genres: List<GenreGroup> = listOf(
        GenreGroup("g1", "流行", 12),
        GenreGroup("g2", "摇滚", 5),
        GenreGroup("g3", "古典", 25),
    )

    val library: MusicLibrary = MusicLibrary(
        tracks = tracks,
        albums = albums,
        artists = artists,
        genres = genres,
    )

    val sources: List<com.xxxxlol.music.data.WebDavSource> = listOf(
        com.xxxxlol.music.data.WebDavSource(
            name = "Nextcloud",
            serverUrl = "https://nc.example.com",
            username = "user",
            folders = listOf("Music/Default", "Music/Classic"),
        ),
        com.xxxxlol.music.data.WebDavSource(
            name = "NAS",
            serverUrl = "http://192.168.1.10:5005",
            username = "admin",
            folders = listOf(""),
        ),
    )
}
