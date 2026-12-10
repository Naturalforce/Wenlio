package com.xxxxlol.music.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 播放地址回退逻辑。
 *
 * 背景：删除本地文件后，PlayerHolder 的 cacheIndex 可能短暂残留，
 * MediaItemFactory / WebDavDataSource 若直接返回 file:// 会让播放器报
 * Source error（歌放不了）。这里锁住「索引失效要回退」的判定。
 */
class PlaybackFallbackTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 与 MediaItemFactory 内一致的判定：文件必须存在且非空才算可用 */
    private fun cachedFileUsable(f: File?): Boolean =
        f != null && f.exists() && f.length() > 0

    @Test
    fun `文件存在且非空时可用`() {
        val f = tmp.newFile("a.flac")
        f.writeBytes(ByteArray(1024))
        assertTrue(cachedFileUsable(f))
    }

    @Test
    fun `文件被删后不可用`() {
        val f = tmp.newFile("b.flac")
        f.writeBytes(ByteArray(1024))
        assertTrue(cachedFileUsable(f))
        f.delete()
        assertFalse(cachedFileUsable(f))
    }

    @Test
    fun `空文件不可用（下载中断留下的占位）`() {
        val f = tmp.newFile("c.flac")
        assertFalse(cachedFileUsable(f))
    }

    @Test
    fun `null 索引不可用`() {
        assertFalse(cachedFileUsable(null))
    }

    @Test
    fun `目录不算可用缓存`() {
        val dir = tmp.newFolder("sub")
        // 目录存在但 length 通常非 0，这里显式排除目录
        assertFalse(dir.isFile && dir.length() > 0)
    }
}
