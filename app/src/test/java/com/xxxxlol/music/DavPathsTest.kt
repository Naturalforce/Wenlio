package com.xxxxlol.music

import com.xxxxlol.music.util.DavPaths
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 路径回归测试（曾导致「进入子目录提示目录不存在」）。
 *
 * 约定：DavEntry.path 是「相对音乐根目录」的路径。
 * 浏览时 settings.rootPath 为空 -> 看到的是账号根下的 Music；
 * 选定 Music 后 rootPath=Music，list("") 里的子目录就是 "Classic"（不带 Music 前缀）。
 */
class DavPathsTest {

    private val account = "/remote.php/dav/files/naturalforce"

    @Test
    fun `root listing keeps first level names`() {
        assertEquals(
            "Music",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/", account, ""),
        )
        assertEquals(
            "Talk",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Talk/", account, ""),
        )
    }

    @Test
    fun `account root maps to empty path`() {
        assertEquals(
            "",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/", account, ""),
        )
    }

    @Test
    fun `inside music root strips the music segment`() {
        assertEquals(
            "Classic",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/Classic/", account, "Music"),
        )
        assertEquals(
            "Default",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/Default/", account, "Music"),
        )
        assertEquals(
            "",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/", account, "Music"),
        )
    }

    @Test
    fun `deeper entries inside music root`() {
        assertEquals(
            "Classic/巴赫/哥德堡变奏曲",
            DavPaths.relativeToMusicRoot(
                "/remote.php/dav/files/naturalforce/Music/Classic/%E5%B7%B4%E8%B5%AB/%E5%93%A5%E5%BE%B7%E5%A0%A1%E5%8F%98%E5%A5%8F%E6%9B%B2/",
                account,
                "Music",
            ),
        )
    }

    @Test
    fun `chinese folder names are decoded`() {
        assertEquals(
            "课程",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/%e8%af%be%e7%a8%8b/", account, ""),
        )
    }

    @Test
    fun `href without account prefix still works`() {
        assertEquals("Classic", DavPaths.relativeToMusicRoot("/Music/Classic/", account, "Music"))
    }

    @Test
    fun `nested music root`() {
        assertEquals(
            "Album",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/2024/Album/", account, "Music/2024"),
        )
    }

    @Test
    fun `encode keeps slash and escapes spaces and hash`() {
        assertEquals("a%20b/c%23d", DavPaths.encodePath("a b/c#d"))
    }

    @Test
    fun `absolute path joins account and track path`() {
        assertEquals(
            "/remote.php/dav/files/naturalforce/Music/a.flac",
            DavPaths.absolutePath(account, "Music/a.flac"),
        )
    }
}
