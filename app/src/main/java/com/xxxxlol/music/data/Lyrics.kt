package com.xxxxlol.music.data

/**
 * LRC 歌词解析（支持逐行时间，不要求逐字）。
 * 同一时间点的多行会合并到下一行显示，兼容 [00:12.34]、[00:12.345]、[1:02] 等写法。
 */
data class LyricLine(val timeMs: Long, val text: String)

class ParsedLyrics(
    val lines: List<LyricLine>,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val offsetMs: Long = 0,
) {
    val isSynced: Boolean get() = lines.any { it.timeMs > 0 }

    val plainText: String
        get() = lines.joinToString("\n") { it.text }

    companion object {
        private val TIME_TAG = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        private val META_TAG = Regex("^\\[(ar|ti|al|by|offset|length):(.*)]$", RegexOption.IGNORE_CASE)

        fun parse(raw: String): ParsedLyrics {
            var title: String? = null
            var artist: String? = null
            var album: String? = null
            var offset = 0L
            val entries = mutableListOf<LyricLine>()

            raw.lineSequence().forEach { rawLine ->
                val line = rawLine.trim('\uFEFF', ' ', '\t', '\u3000', '\r')
                if (line.isEmpty()) return@forEach

                // 元信息标签
                META_TAG.find(line)?.let { m ->
                    val key = m.groupValues[1].lowercase()
                    val value = m.groupValues[2].trim()
                    when (key) {
                        "ti" -> title = value
                        "ar" -> artist = value
                        "al" -> album = value
                        "offset" -> offset = value.toLongOrNull() ?: 0L
                    }
                    return@forEach
                }

                val tags = TIME_TAG.findAll(line).toList()
                if (tags.isEmpty()) {
                    // 无时间轴的纯文本歌词
                    entries += LyricLine(-1L, line)
                    return@forEach
                }
                val text = TIME_TAG.replace(line, "").trim()
                tags.forEach { m ->
                    val min = m.groupValues[1].toLongOrNull() ?: 0L
                    val sec = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracRaw = m.groupValues[3]
                    val frac = when (fracRaw.length) {
                        0 -> 0L
                        1 -> fracRaw.toLongOrNull()!! * 100
                        2 -> fracRaw.toLongOrNull()!! * 10
                        else -> fracRaw.take(3).toLongOrNull() ?: 0L
                    }
                    entries += LyricLine(min * 60_000 + sec * 1000 + frac, text)
                }
            }

            val sorted = entries
                .sortedBy { it.timeMs }
                .fold(mutableListOf<LyricLine>()) { acc, item ->
                    val last = acc.lastOrNull()
                    if (last != null && last.timeMs == item.timeMs && item.timeMs >= 0) {
                        val merged = if (last.text.isBlank()) item.text else "${last.text}  ${item.text}"
                        acc[acc.lastIndex] = last.copy(text = merged)
                    } else {
                        acc.add(item)
                    }
                    acc
                }

            return ParsedLyrics(sorted, title, artist, album, offset)
        }

        /** 歌词是否基本是纯文本（没有时间轴） */
        fun looksPlain(raw: String): Boolean = !TIME_TAG.containsMatchIn(raw)
    }
}
