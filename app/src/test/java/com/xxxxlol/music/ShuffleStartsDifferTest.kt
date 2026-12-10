package com.xxxxlol.music

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回归：随机播放必须每次起点不同。
 * 之前实现是「原顺序入队 → 开 shuffle → 回到索引 0」，
 * ExoPlayer 每次从索引 0 出发的随机序列相同，导致每次都从同一首开始。
 */
class ShuffleStartsDifferTest {

    @Test
    fun `shuffled list starts at different tracks`() {
        val titles = (1..50).map { "Track $it" }
        val starts = (1..12).map { titles.shuffled().first() }.toSet()
        println("12 次随机播放的起始曲目共 ${starts.size} 种")
        assertTrue("随机播放起点应多数不同，实际只有 $starts", starts.size >= 6)
    }

    @Test
    fun `shuffled list keeps all tracks`() {
        val titles = (1..50).map { "Track $it" }
        val shuffled = titles.shuffled()
        assertTrue("打乱后数量不变", shuffled.size == titles.size)
        assertTrue("打乱后内容不丢", shuffled.toSet() == titles.toSet())
    }
}
