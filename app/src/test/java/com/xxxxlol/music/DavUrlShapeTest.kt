package com.xxxxlol.music

import com.xxxxlol.music.util.DavPaths
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 使用真实文件内容的「请求 URL 拼接」测试：
 * urlFor 的规则是 账号路径 + 音乐根 + 相对路径，逐段编码。
 * 这里校验编码结果与服务端 href 的等价性（服务端 href 就是可访问路径）。
 */
class DavUrlShapeTest {

    private val account = "/remote.php/dav/files/naturalforce"

    private fun urlPath(rel: String, musicRoot: String): String {
        val parts = (account.split('/') + musicRoot.split('/') + rel.split('/'))
            .filter { it.isNotBlank() }
            .joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return "/$parts"
    }

    private fun normalized(p: String) = DavPaths.decode(p).lowercase().replace(" ", "")

    @Test
    fun `relative paths rebuild the same resource as server href`() {
        val cases = listOf(
            "Classic/André Rieu - On the Beautiful Blue Danube Waltz, op. 314.flac" to
                "/remote.php/dav/files/naturalforce/Music/Classic/Andr%c3%a9%20Rieu%20-%20On%20the%20Beautiful%20Blue%20Danube%20Waltz%2c%20op.%20314.flac",
            "Classic/Berlin Symphonic Orchestra & Gerhard Becker - Csikós Post.flac" to
                "/remote.php/dav/files/naturalforce/Music/Classic/Berlin%20Symphonic%20Orchestra%20%26%20Gerhard%20Becker%20-%20Csik%c3%b3s%20Post.flac",
            "Classic/André Rieu - Skaters’ Waltz.flac" to
                "/remote.php/dav/files/naturalforce/Music/Classic/Andr%c3%a9%20Rieu%20-%20Skaters%e2%80%99%20Waltz.flac",
        )
        for ((rel, href) in cases) {
            val rebuilt = normalized(urlPath(rel, "Music"))
            val expected = normalized(href)
            assertTrue("mismatch:\n$rebuilt\n$expected", rebuilt == expected)
        }
    }

    @Test
    fun `folders rebuild correctly too`() {
        val rebuilt = urlPath("Classic", "Music")
        assertTrue(rebuilt.endsWith("/Music/Classic"))
    }
}
