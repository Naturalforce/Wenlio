package com.xxxxlol.music.data

import com.xxxxlol.music.util.TextSanitizer

/**
 * 同一首歌的判定：**只看标题**（清洗后比较）。
 *
 * 艺人/专辑/流派这类标签会随来源、下载器、MediaStore 解析而变化，
 * 标题相对稳定，所以用它做重复判定；元数据异常只影响显示，不再产生新条目。
 */
object TrackKey {

    /** 与扫描侧保持同一套清洗：去控制字符、NBSP 归空格、压缩空白、trim */
    fun norm(s: String): String = (TextSanitizer.clean(s) ?: "").lowercase()

    fun of(title: String, artist: String, album: String): String {
        val t = norm(title)
        // 标题为空的极端情况退回艺人+专辑，避免把所有空标题曲目并成一首
        return if (t.isNotEmpty()) t else "\u0001${norm(artist)}\u0001${norm(album)}"
    }

    fun of(track: Track): String = of(track.title, track.artist, track.album)

    /**
     * 修复 MediaStore 常见乱码：UTF-8 字节被按 ISO-8859-1 解出来的字符串。
     * 典型特征：出现 C1 控制字符（0x80-0x9F）或「ï½」这类 UTF-8 前缀。
     */
    fun fixMojibake(s: String): String {
        if (s.isEmpty()) return s
        val suspicious = s.any { it.code in 0x80..0x9F } || s.contains("\u00EF\u00BD")
        if (!suspicious) return s
        val decoded = runCatching {
            String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
        }.getOrNull()
        return if (decoded != null && decoded.isNotEmpty() && !decoded.contains('\uFFFD')) decoded else s
    }
}
