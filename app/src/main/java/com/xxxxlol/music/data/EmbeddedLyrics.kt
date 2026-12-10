package com.xxxxlol.music.data

import java.io.ByteArrayOutputStream

/**
 * 内嵌歌词提取（不需要外挂 .lrc 时也能显示歌词）：
 * - MP3/ID3：USLT（非同步歌词）、SYLT（同步歌词）
 * - FLAC/OGG：Vorbis Comment 的 LYRICS / UNSYNCEDLYRICS 字段
 * - MP4/M4A：©lyr 原子
 * - WAV：内嵌 id3 块
 */
object EmbeddedLyrics {

    fun extract(bytes: ByteArray, ext: String): String? {
        val raw = when (ext) {
            "mp3" -> id3Lyrics(bytes)
            "flac" -> vorbisLyrics(bytes)
            "ogg", "oga", "opus" -> vorbisLyrics(bytes)
            "m4a", "mp4", "aac", "alac" -> mp4Lyrics(bytes)
            "wav", "wave" -> wavLyrics(bytes)
            else -> id3Lyrics(bytes)
        } ?: return null
        val text = raw.trim().trim('\u0000', '\uFEFF')
        return text.takeIf { it.length > 3 }
    }

    /** 快速判断文件头是否含内嵌歌词（扫描阶段使用） */
    fun hasLyrics(bytes: ByteArray, ext: String): Boolean {
        return try {
            when (ext) {
                "flac", "ogg", "oga", "opus" -> vorbisLyrics(bytes) != null
                "m4a", "mp4", "aac", "alac" -> mp4Lyrics(bytes) != null
                else -> id3Lyrics(bytes) != null
            }
        } catch (_: Exception) {
            false
        }
    }

    // ───────────── ID3 ─────────────

    private fun id3Lyrics(b: ByteArray): String? {
        if (b.size < 10) return null
        if (!(b[0] == 'I'.code.toByte() && b[1] == 'D'.code.toByte() && b[2] == '3'.code.toByte())) {
            // WAV 内嵌 id3 等情况在 v3 版本里处理
            return null
        }
        val ver = b[3].toInt() and 0xFF
        val flags = b[5].toInt() and 0xFF
        val size = syncsafe(b, 6)
        val end = minOf(10 + size, b.size)
        var p = 10
        if (flags and 0x40 != 0 && ver == 4 && p + 4 <= end) {
            val ext = syncsafe(b, p)
            p += ext
        }
        var found: String? = null
        while (p + 10 <= end) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            if (!id.all { it.isLetterOrDigit() }) break
            val fsize = if (ver == 4) syncsafe(b, p + 4) else be32(b, p + 4)
            if (fsize <= 0 || p + 10 + fsize > end) break
            if (id == "USLT") {
                val body = b.copyOfRange(p + 10, p + 10 + fsize)
                decodeUslt(body)?.let { return it }
            } else if (id == "SYLT") {
                val body = b.copyOfRange(p + 10, p + 10 + fsize)
                decodeSylt(body)?.let { found = it }
            }
            p += 10 + fsize
        }
        return found
    }

    private fun decodeUslt(body: ByteArray): String? {
        if (body.size < 4) return null
        val enc = body[0].toInt() and 0xFF
        var p = 1 + 3 // encoding + language
        if (p >= body.size) return null
        // content descriptor 以 0 结尾
        p = if (enc == 1 || enc == 2) {
            val z = findDoubleZero(body, p)
            if (z < 0) return null else z + 2
        } else {
            val z = findZero(body, p)
            if (z < 0) return null else z + 1
        }
        if (p >= body.size) return null
        val text = when (enc) {
            1 -> String(body, p, body.size - p, Charsets.UTF_16LE)
            2 -> String(body, p, body.size - p, Charsets.UTF_16BE)
            else -> String(body, p, body.size - p, Charsets.UTF_8)
        }
        return text.trimEnd('\u0000').takeIf { it.isNotBlank() }
    }

    /** SYLT → 转成 LRC 时间轴文本 */
    private fun decodeSylt(body: ByteArray): String? {
        if (body.size < 10) return null
        val enc = body[0].toInt() and 0xFF
        var p = 6 // enc + lang + format + contentType + descriptorLen
        val descLen = if (enc == 1 || enc == 2) {
            // descriptor 长度按字符数近似：跳过描述
            var count = 0
            while (p + 1 < body.size && !(body[p] == 0.toByte() && body[p + 1] == 0.toByte()) && count < 200) {
                p += 2; count++
            }
            p + 2
        } else {
            val z = findZero(body, p)
            if (z < 0) return null else z + 1
        }
        p = descLen
        val sb = StringBuilder()
        while (p + 5 <= body.size) {
            val step = if (enc == 1 || enc == 2) {
                var q = p
                while (q + 1 < body.size && !(body[q] == 0.toByte() && body[q + 1] == 0.toByte())) q += 2
                val text = String(body, p, q - p, if (enc == 1) Charsets.UTF_16LE else Charsets.UTF_16BE)
                p = q + 2 + 4
                text
            } else {
                val q = findZero(body, p).let { if (it < 0) body.size else it }
                val text = String(body, p, q - p, Charsets.UTF_8)
                p = q + 1 + 4
                text
            }
            // 时间戳在文本之后：前 4 字节
            val ts = ((body[p - 4].toInt() and 0xFF).toLong() shl 24) or
                ((body[p - 3].toInt() and 0xFF).toLong() shl 16) or
                ((body[p - 2].toInt() and 0xFF).toLong() shl 8) or (body[p - 1].toInt() and 0xFF).toLong()
            if (step.isNotBlank()) {
                val min = ts / 60000
                val sec = (ts % 60000) / 1000
                val cs = (ts % 1000) / 10
                sb.append("[%02d:%02d.%02d]%s\n".format(min, sec, cs, step))
            }
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    // ───────────── FLAC / OGG Vorbis Comment ─────────────

    private fun vorbisLyrics(b: ByteArray): String? {
        var pos = 0
        if (b.size > 4 && String(b, 0, 4) == "fLaC") pos = 4 else return oggLyrics(b)
        while (pos + 4 <= b.size) {
            val header = b[pos].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val len = ((b[pos + 1].toInt() and 0xFF) shl 16) or ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            if (start + len > b.size) break
            if (type == 4) {
                val found = findInVorbisComment(b, start, start + len)
                if (found != null) return found
            }
            pos = start + len
            if (last) break
        }
        return null
    }

    private fun oggLyrics(b: ByteArray): String? {
        var p = 0
        var pages = 0
        while (p + 27 <= b.size && pages < 10) {
            if (String(b, p, 4) != "OggS") break
            val segs = b[p + 26].toInt() and 0xFF
            if (p + 27 + segs > b.size) break
            var dataSize = 0
            for (i in 0 until segs) dataSize += b[p + 27 + i].toInt() and 0xFF
            val start = p + 27 + segs
            val end = minOf(start + dataSize, b.size)
            if (end - start > 8) {
                val head = String(b, start, 8, Charsets.ISO_8859_1)
                when {
                    head.startsWith("OpusTags") -> findInVorbisComment(b, start + 8, end)?.let { return it }
                    head.startsWith("\u0003vorbis") -> findInVorbisComment(b, start + 7, end)?.let { return it }
                }
            }
            p = end
            pages++
        }
        return null
    }

    private fun findInVorbisComment(b: ByteArray, start: Int, end: Int): String? {
        var p = start
        if (p + 4 > end) return null
        val vendorLen = le32(b, p)
        p += 4 + vendorLen
        if (p + 4 > end) return null
        val count = le32(b, p)
        p += 4
        var i = 0
        while (i < count && i < 300 && p + 4 <= end) {
            val len = le32(b, p)
            p += 4
            if (len <= 0 || p + len > end) break
            val entry = String(b, p, len, Charsets.UTF_8)
            p += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).lowercase()
                if (key == "lyrics" || key == "unsyncedlyrics" || key == "syncedlyrics" || key == "unsynced lyrics") {
                    val v = entry.substring(eq + 1).trim()
                    if (v.isNotBlank()) return v
                }
            }
            i++
        }
        return null
    }

    // ───────────── MP4 ©lyr ─────────────

    private fun mp4Lyrics(b: ByteArray): String? {
        var result: String? = null
        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end && result == null) {
                var size = be32(b, p).toLong()
                val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
                var header = 8
                if (size == 1L && p + 16 <= end) { size = be64(b, p + 8); header = 16 }
                if (size < header || p + size > end) return
                val ds = p + header
                val de = (p + size).toInt()
                when (type) {
                    "moov", "udta", "ilst", "trak" -> walk(ds, de)
                    "meta" -> walk(ds + 4, de)
                    "©lyr", "lyr" -> {
                        var q = ds
                        while (q + 8 <= de) {
                            val s2 = be32(b, q)
                            val t2 = String(b, q + 4, 4, Charsets.ISO_8859_1)
                            if (s2 < 8 || q + s2 > de) break
                            if (t2 == "data" && s2 > 16) {
                                val text = String(b, q + 16, s2 - 16, Charsets.UTF_8).trim()
                                if (text.isNotBlank()) result = text
                            }
                            q += s2
                        }
                    }
                }
                p = (p + size).toInt()
            }
        }
        walk(0, b.size)
        return result
    }

    // ───────────── WAV 内嵌 id3 ─────────────

    private fun wavLyrics(b: ByteArray): String? {
        if (b.size < 12) return null
        var pos = 12
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.ISO_8859_1)
            val len = le32(b, pos + 4)
            val start = pos + 8
            if (len < 0 || start + len > b.size) break
            if (id == "id3 " || id == "ID3 ") {
                return id3Lyrics(b.copyOfRange(start, start + len))
            }
            pos = start + len + (len and 1)
        }
        return null
    }

    // ───────────── 工具 ─────────────

    private fun syncsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun be64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun findZero(b: ByteArray, from: Int): Int {
        for (i in from until b.size) if (b[i] == 0.toByte()) return i
        return -1
    }

    private fun findDoubleZero(b: ByteArray, from: Int): Int {
        var i = from
        while (i + 1 < b.size) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() && (i - from) % 2 == 0) return i
            i++
        }
        return -1
    }

    @Suppress("unused")
    private fun ByteArrayOutputStream.asString() = toString("UTF-8")
}
