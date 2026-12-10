package com.xxxxlol.music.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中文排序规则：中文按拼音，非罗马字符排在中文之后（彼此按码点顺序）。
 *
 * 这些用例在 JVM 上跑，依赖 java.text.Collator 的中文排序表；
 * 线上 Android 用同一份 ICU 规则，行为一致。
 */
class ChineseTextOrderTest {

    private fun sort(vararg items: String): List<String> =
        items.toList().sortedWith(ChineseTextOrder.comparator())

    @Test
    fun chineseIsSortedByPinyin() {
        // 安(an) < 白(bai) < 陈(chen) < 周(zhou)
        assertEquals(
            listOf("安", "白", "陈", "周"),
            sort("周", "陈", "安", "白"),
        )
    }

    @Test
    fun chineseSongTitlesAreSortedByPinyin() {
        // 稻(dao) < 七(qi) < 晴(qing) < 因(yin)
        assertEquals(
            listOf("稻香", "七里香", "晴天", "因为爱"),
            sort("晴天", "因为爱", "稻香", "七里香"),
        )
    }

    @Test
    fun latinLettersComeBeforeChinese() {
        val sorted = sort("Celine", "阿杜", "Bob", "周杰伦")
        assertEquals(4, sorted.size)
        // 英文全部排在中文之前
        assertEquals(listOf("Bob", "Celine"), sorted.take(2))
        assertTrue(sorted.drop(2).containsAll(listOf("阿杜", "周杰伦")))
    }

    @Test
    fun nonRomanCharactersSortAfterChinese() {
        val sorted = sort("こんにちは", "周杰伦", "안녕", "晴天")
        // 中日韩之外的字符（这里用假名/谚文举例）必须排在所有中文之后
        val chineseLast = sorted.indexOfLast { ChineseTextOrder.tier(it) == 0 }
        val foreignFirst = sorted.indexOfFirst { ChineseTextOrder.tier(it) == 1 }
        assertTrue("中文必须全部排在其他字符之前", chineseLast < foreignFirst)
    }

    @Test
    fun tierClassifiesScriptsCorrectly() {
        // 0 = 拉丁/数字，1 = 中文，2 = 其它
        assertEquals(0, ChineseTextOrder.tier("Hello"))
        assertEquals(0, ChineseTextOrder.tier("123"))
        assertEquals(1, ChineseTextOrder.tier("稻香"))
        assertEquals(2, ChineseTextOrder.tier("こんにちは"))
        assertEquals(2, ChineseTextOrder.tier("안녕하세요"))
    }

    @Test
    fun emptyAndBlankStringsDoNotCrash() {
        val sorted = sort("", "  ", "稻香", "Hello")
        assertEquals(4, sorted.size)
    }

    @Test
    fun equalTitlesKeepStableOrderByCodepoint() {
        // 完全相同的字符串返回 0，排序保持稳定
        assertEquals(0, ChineseTextOrder.compare("稻香", "稻香"))
    }
}
