package com.xxxxlol.music

import com.xxxxlol.music.util.DavPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 使用真实 Nextcloud 返回的 href 片段验证解码与剥离（含 %2c、全角符号、中文） */
class DavRealHrefTest {

    private val account = "/remote.php/dav/files/naturalforce"

    private val sampleHrefs = listOf(
        "/remote.php/dav/files/naturalforce/Music/Classic/",
        "/remote.php/dav/files/naturalforce/Music/Classic/Andr%c3%a9%20Rieu%20-%20On%20the%20Beautiful%20Blue%20Danube%20Waltz%2c%20op.%20314.flac",
        "/remote.php/dav/files/naturalforce/Music/Classic/Berlin%20Symphonic%20Orchestra%20%26%20Gerhard%20Becker%20-%20Csik%c3%b3s%20Post.flac",
        "/remote.php/dav/files/naturalforce/Music/Classic/Andr%c3%a9%20Rieu%20-%20Skaters%e2%80%99%20Waltz.flac",
        "/remote.php/dav/files/naturalforce/Music/%e9%9f%b3%e4%b9%90%e5%85%83%e6%95%b0%e6%8d%ae%e6%8a%a5%e5%91%8a.html",
    )

    @Test
    fun `real hrefs decode into usable paths`() {
        val file = DavPaths.relativeToMusicRoot(sampleHrefs[1], account, "Music")
        assertEquals(
            "Classic/André Rieu - On the Beautiful Blue Danube Waltz, op. 314.flac",
            file,
        )

        val ampersand = DavPaths.relativeToMusicRoot(sampleHrefs[2], account, "Music")
        assertEquals("Classic/Berlin Symphonic Orchestra & Gerhard Becker - Csikós Post.flac", ampersand)

        val curly = DavPaths.relativeToMusicRoot(sampleHrefs[3], account, "Music")
        assertEquals("Classic/André Rieu - Skaters’ Waltz.flac", curly)

        val chinese = DavPaths.relativeToMusicRoot(sampleHrefs[4], account, "Music")
        assertEquals("音乐元数据报告.html", chinese)
    }

    @Test
    fun `encoded path round trip is stable`() {
        // 列表得出的相对路径 -> 重新编码成请求路径 -> 应能还原
        val rel = "Classic/André Rieu - On the Beautiful Blue Danube Waltz, op. 314.flac"
        val encoded = DavPaths.encodePath(rel)
        assertTrue(encoded.startsWith("Classic/Andr%C3%A9"))
        assertEquals(rel, DavPaths.decode(encoded))
    }
}
