package com.xxxxlol.music.util

/**
 * 文本清洗：标签里偶尔会带非法控制字符（\u0000 之类），
 * 直接塞进 Compose 会让无障碍服务/自动化工具崩掉，也影响渲染。
 */
object TextSanitizer {

    private val illegal = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    /** 去掉控制字符并压缩空白；null/空串返回 null */
    fun clean(value: String?): String? {
        if (value == null) return null
        val cleaned = illegal.replace(value, "")
            .replace('\u00A0', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned.ifEmpty { null }
    }

    /** 带兜底值 */
    fun cleanOr(value: String?, fallback: String): String = clean(value) ?: fallback
}
