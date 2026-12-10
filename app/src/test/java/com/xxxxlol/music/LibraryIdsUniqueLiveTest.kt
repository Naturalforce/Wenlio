package com.xxxxlol.music

import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.WebDavSource
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 回归：曲库聚合结果的 id 必须唯一，否则 SQLite 主键冲突会整库写入失败。
 */
class LibraryIdsUniqueLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `artist album genre ids are unique`() = kotlinx.coroutines.runBlocking {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val source = WebDavSource(
            name = "nextcloud",
            serverUrl = url,
            username = user,
            password = pass,
            folders = listOf("Music/Default", "Music/Classic"),
        )
        val tmp = File(System.getProperty("java.io.tmpdir"), "wenlio-ids-test").apply { mkdirs() }
        val library = LibraryRepository.scanForTest(
            filesDir = tmp,
            artworkDir = File(tmp, "artwork"),
            sources = listOf(source),
            client = com.xxxxlol.music.data.Network.httpClient,
        ) {}

        println("tracks=${library.tracks.size} albums=${library.albums.size} artists=${library.artists.size} genres=${library.genres.size}")

        val dupArtists = library.artists.groupBy { it.id }.filterValues { it.size > 1 }
        val dupAlbums = library.albums.groupBy { it.id }.filterValues { it.size > 1 }
        val dupGenres = library.genres.groupBy { it.id }.filterValues { it.size > 1 }
        val dupTracks = library.tracks.groupBy { it.id }.filterValues { it.size > 1 }

        if (dupArtists.isNotEmpty()) println("重复歌手 id: " + dupArtists.mapValues { it.value.map { a -> a.name } })
        if (dupAlbums.isNotEmpty()) println("重复专辑 id: " + dupAlbums.size)
        if (dupGenres.isNotEmpty()) println("重复流派 id: " + dupGenres.mapValues { it.value.map { g -> g.name } })

        assertEquals("歌手 id 必须唯一", 0, dupArtists.size)
        assertEquals("专辑 id 必须唯一", 0, dupAlbums.size)
        assertEquals("流派 id 必须唯一", 0, dupGenres.size)
        assertEquals("曲目 id 必须唯一", 0, dupTracks.size)
    }
}
