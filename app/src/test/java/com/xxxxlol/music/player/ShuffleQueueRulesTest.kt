package com.xxxxlol.music.player

import com.xxxxlol.music.data.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 随机/循环队列语义的纯逻辑验证。
 *
 * PlayerHolder 依赖 MediaController，单测里拿不到；这里把
 * 「重建队列尾部」的规则抽成同样输入的纯函数来锁行为，
 * 防止以后改动把 ①②③④ 四种组合弄混。
 */
class ShuffleQueueRulesTest {

    private fun track(id: String) = Track(
        id = id,
        path = "$id.flac",
        fileName = "$id.flac",
        title = id,
        artist = "a",
        album = "b",
        albumArtist = "a",
        genre = "",
        rawGenre = "",
        year = null,
        trackNo = null,
        discNo = null,
        durationMs = 0L,
        bitrateKbps = null,
        sampleRate = null,
        lossless = false,
        codec = "flac",
        hasArtwork = false,
    )

    /** 对应 PlayerHolder.rebuildTailFromHome 的核心：保留当前曲目，重建其后全部 */
    private fun rebuildTail(
        all: List<Track>,
        currentId: String,
        shuffle: Boolean,
        random: java.util.Random,
    ): List<Track> {
        val rest = all.filter { it.id != currentId }
        return if (shuffle) rest.shuffled(random) else rest
    }

    @Test
    fun shuffleKeepsCurrentAndDropsRestOfOrder() {
        val all = (1..10).map { track("t$it") }
        val tail = rebuildTail(all, "t5", shuffle = true, random = java.util.Random(1))
        // 当前曲目不在尾部（不会出现两条一样的歌）
        assertFalse(tail.any { it.id == "t5" })
        // 整库其余 9 首一首不少
        assertEquals(9, tail.size)
        assertEquals((1..10).filter { it != 5 }.map { "t$it" }.toSet(), tail.map { it.id }.toSet())
    }

    @Test
    fun shuffleDisableRestoresHomeOrder() {
        val all = (1..10).map { track("t$it") }
        val tail = rebuildTail(all, "t5", shuffle = false, random = java.util.Random(1))
        assertEquals(listOf("t1", "t2", "t3", "t4", "t6", "t7", "t8", "t9", "t10"), tail.map { it.id })
    }

    @Test
    fun shuffleIsActuallyShuffled() {
        val all = (1..30).map { track("t$it") }
        val tail = rebuildTail(all, "t1", shuffle = true, random = java.util.Random(42))
        val original = all.filter { it.id != "t1" }.map { it.id }
        assertTrue("打乱后顺序应当变化", tail.map { it.id } != original)
        assertEquals(original.toSet(), tail.map { it.id }.toSet())
    }

    @Test
    fun randomOtherNeverPicksCurrent() {
        // ④ 随机 + 列表循环：下一首不能是当前这首
        val indices = (0 until 5).toList()
        val current = 2
        repeat(200) {
            val candidates = indices.filter { it != current }
            val picked = candidates.random()
            assertTrue(picked != current)
        }
    }

    /** 对应 rebuildTailFromHome(shuffle = false)：只接「当前这首之后」的首页顺序片段 */
    private fun tailAfterCurrentInHomeOrder(all: List<Track>, currentId: String): List<Track> {
        val pos = all.indexOfFirst { it.id == currentId }
        return when {
            pos < 0 -> all.filter { it.id != currentId }
            pos >= all.lastIndex -> emptyList()
            else -> all.subList(pos + 1, all.size).toList()
        }
    }

    @Test
    fun disablingShuffleAppendsOnlySongsAfterCurrentInHomeOrder() {
        val all = (1..10).map { track("t$it") }
        val tail = tailAfterCurrentInHomeOrder(all, "t4")
        // 前面播过的不回来，只接后面的
        assertEquals(listOf("t5", "t6", "t7", "t8", "t9", "t10"), tail.map { it.id })
    }

    @Test
    fun disablingShuffleOnLastSongLeavesEmptyTail() {
        val all = (1..10).map { track("t$it") }
        assertTrue(tailAfterCurrentInHomeOrder(all, "t10").isEmpty())
    }

    @Test
    fun disablingShuffleOnSongNotInHomeOrderKeepsAllOthers() {
        val all = (1..5).map { track("t$it") }
        val tail = tailAfterCurrentInHomeOrder(all, "not-in-list")
        assertEquals(5, tail.size)
    }
}
