package com.xxxxlol.music.util

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * 首页 A-Z 索引用的首字母判定。
 *
 * - 拉丁字母/数字：拉丁（扩展）字母取基字母，数字归到 "#"；
 * - 中文：用 PINYIN Collator 与首字母锚点比较，得到拼音首字母；
 * - 日文假名、符号等：归到 "#"。
 */
object AlphabetIndex {

    private val collator: Collator = Collator.getInstance(Locale.CHINA).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }

    /** 拼音首字母锚点（按拼音顺序；中文没有 I/U/V 开头的音节） */
    private val anchors = listOf(
        'A' to "阿", 'B' to "八", 'C' to "擦", 'D' to "搭", 'E' to "蛾",
        'F' to "发", 'G' to "噶", 'H' to "哈", 'J' to "击", 'K' to "喀",
        'L' to "拉", 'M' to "妈", 'N' to "拿", 'O' to "哦", 'P' to "啪",
        'Q' to "七", 'R' to "然", 'S' to "撒", 'T' to "他", 'W' to "挖",
        'X' to "夕", 'Y' to "压", 'Z' to "匝",
    )

    fun initial(text: String): Char {
        val cleaned = TextSanitizer.clean(text) ?: return '#'
        for (ch in cleaned) {
            val code = ch.code
            when {
                ch.isWhitespace() -> continue
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF ||
                    code in 0x20000..0x2A6DF || code in 0x2A700..0x2EBEF ->
                    return pinyinInitial(ch.toString())
                ch in '0'..'9' -> return '#'
                else -> {
                    val normalized = Normalizer.normalize(ch.toString(), Normalizer.Form.NFKD)
                    val letter = normalized.firstOrNull {
                        it in 'a'..'z' || it in 'A'..'Z'
                    }
                    if (letter != null) return letter.uppercaseChar()
                    if (normalized.any { it in '0'..'9' }) return '#'
                    // 符号、假名等继续往后找；找不到有意义的首字符就用 #
                }
            }
        }
        return '#'
    }

    private fun pinyinInitial(ch: String): Char {
        var result = 'A'
        for ((letter, anchor) in anchors) {
            if (collator.compare(ch, anchor) >= 0) result = letter else break
        }
        return result
    }
}
