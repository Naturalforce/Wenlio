package com.xxxxlol.music.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** WebDavSettings 指向整个账号根时，文件路径包含音乐根，不能被重复拼接 */
class DavDuplicateRootTest {

    private fun absolute(account: String, rel: String): String =
        "/" + ((account.split('/') + rel.split('/')).filter { it.isNotBlank() }.joinToString("/"))

    @Test
    fun `track path under music root is not duplicated`() {
        // rootPath 为空（播放时用账号根），rel 已包含 Music/...
        assertEquals(
            "/remote.php/dav/files/naturalforce/Music/Classic/a.flac",
            absolute("/remote.php/dav/files/naturalforce", "Music/Classic/a.flac"),
        )
    }

    @Test
    fun `relativeToMusicRoot with empty music root keeps Music`() {
        assertEquals(
            "Music/Classic/a.flac",
            DavPaths.relativeToMusicRoot("/remote.php/dav/files/naturalforce/Music/Classic/a.flac", "/remote.php/dav/files/naturalforce", ""),
        )
    }
}
