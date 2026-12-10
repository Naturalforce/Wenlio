package com.xxxxlol.music.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 迷你播放栏显隐判定。
 *
 * 之前这里写反过一次（`!sheetsClosed`），导致列表态播放栏彻底消失。
 * 把判定抽成纯函数并锁定行为，避免再犯。
 */
class MiniPlayerVisibilityTest {

    /** 与 WenlioApp 中 showMiniPlayerBar 完全一致的判定 */
    private fun shouldShowMiniPlayer(playerSheet: Float, subPageSheet: Float): Boolean =
        maxOf(playerSheet, subPageSheet) < 0.35f

    @Test
    fun `列表态（无弹层）显示播放栏`() {
        assertTrue(shouldShowMiniPlayer(0f, 0f))
    }

    @Test
    fun `播放页完全展开时隐藏播放栏`() {
        assertFalse(shouldShowMiniPlayer(1f, 0f))
    }

    @Test
    fun `子页面完全展开时隐藏播放栏`() {
        assertFalse(shouldShowMiniPlayer(0f, 1f))
    }

    @Test
    fun `弹层刚开始展开时仍然显示（过渡区）`() {
        assertTrue(shouldShowMiniPlayer(0.2f, 0f))
    }

    @Test
    fun `弹层过半时隐藏`() {
        assertFalse(shouldShowMiniPlayer(0.6f, 0f))
    }

    @Test
    fun `只有一首歌在播、无弹层时显示`() {
        assertTrue(shouldShowMiniPlayer(0.001f, 0.001f))
    }
}
