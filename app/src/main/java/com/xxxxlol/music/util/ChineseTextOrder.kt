package com.xxxxlol.music.util

/**
 * 中文优先的排序比较器。
 *
 * 规则（用户指定）：
 * 1. 英文/数字排**最前面**，按字母数字顺序；
 * 2. 中文按**拼音**排序（多音字取系统词典默认读音），排在英文之后；
 * 3. 非罗马字符（日文假名、韩文、符号、emoji 等）排在**中文之后**，彼此按字符码点顺序。
 *
 * 实现要点：
 * - 用 [java.text.Collator] 的 PINYIN 排序键，不为每个汉字单独调转拼音库，
 *   避免长列表排序时反复分配字符串；
 * - 一次比较里为两侧各算一次分组等级（0 = 中文/拉丁可比较，1 = 其它），
 *   等级不同直接定序，等级相同再交给 Collator 比拼音。
 */
object ChineseTextOrder {

    private val collator: java.text.Collator = java.text.Collator.getInstance(java.util.Locale.CHINA).apply {
        strength = java.text.Collator.SECONDARY
        decomposition = java.text.Collator.CANONICAL_DECOMPOSITION
    }

    /**
     * 分组等级：0 = 拉丁字母/数字，1 = 中文，2 = 其它非罗马字符。
     *
     * 判定方式：首字符决定归属 —— 拉丁字母/数字最前，CJK 表意文字其次，
     * 其余（假名、谚文、emoji 等）最后。
     */
    fun tier(text: String): Int {
        for (ch in text) {
            val code = ch.code
            when {
                // 空白与前导符号不参与分组判定
                ch.isWhitespace() -> continue
                // 拉丁字母 / 数字 → 最前
                code in 0x30..0x39 || code in 0x41..0x5A || code in 0x61..0x7A -> return 0
                // 全角字母数字 → 同属拉丁组
                code in 0xFF10..0xFF19 || code in 0xFF21..0xFF3A || code in 0xFF41..0xFF5A -> return 0
                // 拉丁扩展（带音标字母）
                code in 0x00C0..0x024F -> return 0
                // CJK 基本区与扩展区 → 中文组
                code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF ||
                    code in 0x20000..0x2A6DF || code in 0x2A700..0x2EBEF -> return 1
                else -> return 2
            }
        }
        return 1
    }

    /** 基础比较：先比分组等级，同组再比拼音 */
    fun compare(a: String, b: String): Int {
        if (a == b) return 0
        val tierA = tier(a)
        val tierB = tier(b)
        if (tierA != tierB) return tierA.compareTo(tierB)
        // 非罗马字符组：按码点顺序，符合「用字符顺序排序」
        if (tierA == 2) return a.compareTo(b)
        val c = collator.compare(a, b)
        // Collator 认为相等时用码点兜底，保证排序稳定、结果可复现
        return if (c != 0) c else a.compareTo(b)
    }

    /** 生成有序列表用的 Comparator */
    fun comparator(): Comparator<String> = Comparator { a, b -> compare(a, b) }

    /** 多级排序：先按若干字符串键，再按可选数值键 —— 全部复用同一套规则 */
    fun <T> by(vararg selectors: (T) -> String): Comparator<T> {
        return Comparator { a, b ->
            for (sel in selectors) {
                val c = compare(sel(a), sel(b))
                if (c != 0) return@Comparator c
            }
            0
        }
    }
}
