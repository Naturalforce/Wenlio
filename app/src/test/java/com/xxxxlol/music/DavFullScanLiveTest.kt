package com.xxxxlol.music

import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.WebDavSource
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 用真实服务器跑一次完整扫描流程（用临时目录代替 Android Context）。
 * 验证：Default + Classic 两个文件夹能合并成一个曲库。
 */
class DavFullScanLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `full scan with two folders`() = kotlinx.coroutines.runBlocking {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val source = WebDavSource(
            name = "nextcloud",
            serverUrl = url,
            username = user,
            password = pass,
            folders = listOf("Music/Default", "Music/Classic"),
        )
        // 用一个假的 Context：只用到 filesDir / cacheDir
        val tmp = File(System.getProperty("java.io.tmpdir"), "wenlio-scan-test").apply { mkdirs() }

        val logs = mutableListOf<String>()
        val library = LibraryRepository.scanForTest(
            filesDir = tmp,
            artworkDir = File(tmp, "artwork"),
            sources = listOf(source),
            client = com.xxxxlol.music.data.Network.httpClient,
        ) { logs.add("${it.phase} ${it.current}/${it.total} ${it.message}") }

        println("== 扫描日志 ==")
        logs.take(6).forEach { println("  $it") }
        println("  ... 共 ${logs.size} 条进度")
        println("== 结果 == tracks=${library.tracks.size} albums=${library.albums.size} artists=${library.artists.size}")
        println("   源分布=" + library.tracks.groupingBy { it.sourceName + ":" + it.folder }.eachCount())
        library.tracks.take(3).forEach { println("   ${it.title} | ${it.artist} | ${it.album} | ${it.genre}") }

        assertTrue("应解析出 179 首左右，实际 ${library.tracks.size}", library.tracks.size > 170)
        assertTrue("专辑不应为空", library.albums.isNotEmpty())
        assertTrue("流派不应为空", library.genres.isNotEmpty())
    }
}
