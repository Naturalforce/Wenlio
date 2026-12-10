package com.xxxxlol.music.data

import com.xxxxlol.music.data.ArtworkExtractor.MAX_EDGE


/**
 * 从音频头部提取内嵌封面（APIC / FLAC PICTURE / MP4 covr）与内嵌歌词（USLT）。
 * 只解析二进制结构，不加载整首文件。
 */
object ArtworkExtractor {

    data class Picture(val bytes: ByteArray, val extension: String, val mime: String)

    /** 超过这个尺寸的封面会被缩到 [MAX_EDGE] 再落盘（原始图可能是 10MB+ 的未压缩扫描件） */
    private const val SHRINK_THRESHOLD = 1_200_000
    private const val MAX_EDGE = 1024

    fun extract(head: ByteArray, ext: String): Picture? {
        val raw = when (ext.lowercase()) {
            "flac" -> flacPicture(head)
            "m4a", "mp4", "aac", "alac" -> mp4Cover(head)
            else -> id3Picture(head)
        } ?: return null
        return shrinkIfHuge(raw)
    }

    /**
     * 列表和播放页都只需要千像素级别的封面，超大原图只会拖慢解码和占用磁盘。
     * 只在超出阈值时才解码，正常尺寸的封面原样保留（无额外开销）。
     */
    private fun shrinkIfHuge(pic: Picture): Picture {
        if (pic.bytes.size <= SHRINK_THRESHOLD) return pic
        return try {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(pic.bytes, 0, pic.bytes.size, opts)
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return pic

            var sample = 1
            while (opts.outWidth / (sample * 2) >= MAX_EDGE || opts.outHeight / (sample * 2) >= MAX_EDGE) sample *= 2

            val bmp = android.graphics.BitmapFactory.decodeByteArray(
                pic.bytes, 0, pic.bytes.size,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return pic

            // 二次缩放到精确边长
            val scale = MAX_EDGE.toFloat() / maxOf(bmp.width, bmp.height)
            val finalBmp = if (scale < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else bmp

            val out = java.io.ByteArrayOutputStream()
            finalBmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 86, out)
            val shrunk = out.toByteArray()
            if (finalBmp !== bmp) finalBmp.recycle()
            bmp.recycle()

            if (shrunk.size < pic.bytes.size) Picture(shrunk, "jpg", "image/jpeg") else pic
        } catch (e: Throwable) {
            pic // 解码失败就保留原图，不影响显示
        }
    }

    // ───────────── ID3v2 APIC ─────────────

    private fun id3Picture(b: ByteArray): Picture? {
        for (frame in id3Frames(b, "APIC").take(3)) {
            val body = frame
            if (body.size < 4) continue
            val encoding = body[0].toInt() and 0xFF
            var p = 1
            // MIME（以 0 结尾的 ISO-8859-1）
            val mimeEnd = indexOfZero(body, p)
            if (mimeEnd < 0) continue
            val mime = String(body, p, mimeEnd - p, Charsets.ISO_8859_1)
            p = mimeEnd + 1
            if (p >= body.size) continue
            p += 1 // picture type
            // description（按编码以 0 结尾）
            val descEnd = when (encoding) {
                1, 2 -> indexOfDoubleZero(body, p).let { if (it < 0) -1 else it + 2 }
                else -> indexOfZero(body, p).let { if (it < 0) -1 else it + 1 }
            }
            if (descEnd < 0 || descEnd > body.size) continue
            p = descEnd
            if (p >= body.size) continue
            val data = body.copyOfRange(p, body.size)
            val imageExt = when {
                data.size > 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "jpg"
                data.size > 8 && String(data, 0, 8, Charsets.ISO_8859_1) == "\u0089PNG\r\n\u001A\n" -> "png"
                data.size > 8 && String(data, 0, 4) == "RIFF" -> "webp"
                data.size > 6 && String(data, 0, 6) == "GIF89a" -> "gif"
                mime.contains("png", true) -> "png"
                mime.contains("webp", true) -> "webp"
                else -> "jpg"
            }
            if (data.size > 2048) return Picture(data, imageExt, mime)
        }
        return null
    }

    private fun id3Frames(b: ByteArray, wanted: String): List<ByteArray> {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return emptyList()
        val ver = b[3].toInt() and 0xFF
        val size = ((b[6].toInt() and 0x7F) shl 21) or ((b[7].toInt() and 0x7F) shl 14) or
            ((b[8].toInt() and 0x7F) shl 7) or (b[9].toInt() and 0x7F)
        val end = minOf(10 + size, b.size)
        var p = 10
        val out = mutableListOf<ByteArray>()
        while (p + 10 <= end) {
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            if (!id.all { it.isLetterOrDigit() }) break
            val frameSize = if (ver == 4) {
                ((b[p + 4].toInt() and 0x7F) shl 21) or ((b[p + 5].toInt() and 0x7F) shl 14) or
                    ((b[p + 6].toInt() and 0x7F) shl 7) or (b[p + 7].toInt() and 0x7F)
            } else {
                ((b[p + 4].toInt() and 0xFF) shl 24) or ((b[p + 5].toInt() and 0xFF) shl 16) or
                    ((b[p + 6].toInt() and 0xFF) shl 8) or (b[p + 7].toInt() and 0xFF)
            }
            if (frameSize <= 0 || p + 10 + frameSize > end) break
            if (id == wanted) out += b.copyOfRange(p + 10, p + 10 + frameSize)
            p += 10 + frameSize
        }
        return out
    }

    fun extractLyrics(b: ByteArray): String? {
        val frames = id3Frames(b, "USLT") + id3Frames(b, "SYLT")
        for (body in frames) {
            if (body.size < 4) continue
            val encoding = body[0].toInt() and 0xFF
            var p = 4
            val end = when (encoding) {
                1, 2 -> indexOfDoubleZero(body, p).let { if (it < 0) -1 else it + 2 }
                else -> indexOfZero(body, p).let { if (it < 0) -1 else it + 1 }
            }
            if (end < 0 || end >= body.size) continue
            val text = when (encoding) {
                1 -> String(body, end, body.size - end, Charsets.UTF_16LE)
                2 -> String(body, end, body.size - end, Charsets.UTF_16BE)
                else -> String(body, end, body.size - end, Charsets.UTF_8)
            }.trimEnd('\u0000')
            if (text.isNotBlank() && text.length > 5) return text
        }
        return null
    }

    // ───────────── FLAC PICTURE ─────────────

    private fun flacPicture(b: ByteArray): Picture? {
        if (b.size < 8 || String(b, 0, 4) != "fLaC") return null
        var pos = 4
        while (pos + 4 <= b.size) {
            val header = b[pos].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val len = ((b[pos + 1].toInt() and 0xFF) shl 16) or ((b[pos + 2].toInt() and 0xFF) shl 8) or (b[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            if (start + len > b.size) break
            if (type == 6) {
                var p = start
                p += 4 // picture type
                val mimeLen = be32(b, p); p += 4
                val mime = String(b, p, mimeLen, Charsets.ISO_8859_1); p += mimeLen
                val descLen = be32(b, p); p += 4 + descLen
                p += 16 // width, height, depth, colors
                val dataLen = be32(b, p); p += 4
                val data = b.copyOfRange(p, minOf(p + dataLen, b.size))
                val imageExt = when {
                    data.size > 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "jpg"
                    data.size > 8 && String(data, 0, 4) == "RIFF" -> "webp"
                    else -> "png"
                }
                if (data.size > 1024) return Picture(data, imageExt, mime)
            }
            pos = start + len
            if (last) break
        }
        return null
    }

    // ───────────── MP4 covr ─────────────

    private fun mp4Cover(b: ByteArray): Picture? {
        var found: ByteArray? = null
        var foundEnd = 0
        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end && found == null) {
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
                    "covr" -> {
                        var q = ds
                        while (q + 8 <= de) {
                            val s2 = be32(b, q)
                            val t2 = String(b, q + 4, 4, Charsets.ISO_8859_1)
                            if (s2 < 8 || q + s2 > de) break
                            if (t2 == "data" && s2 > 16) {
                                val data = b.copyOfRange(q + 16, q + s2)
                                found = data
                                foundEnd = data.size
                            }
                            q += s2
                        }
                    }
                }
                p = (p + size).toInt()
            }
        }
        walk(0, b.size)
        val data = found ?: return null
        val ext = when {
            data.size > 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "jpg"
            data.size > 8 && String(data, 0, 4) == "RIFF" -> "webp"
            else -> "png"
        }
        return if (foundEnd > 1024) Picture(data, ext, "image/$ext") else null
    }

    // ───────────── 工具 ─────────────

    private fun indexOfZero(b: ByteArray, from: Int): Int {
        for (i in from until b.size) if (b[i] == 0.toByte()) return i
        return -1
    }

    private fun indexOfDoubleZero(b: ByteArray, from: Int): Int {
        var i = from
        while (i + 1 < b.size) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte()) {
                // 对齐检查：UTF-16 终止符在偶数偏移处
                if ((i - from) % 2 == 0) return i
            }
            i++
        }
        return -1
    }

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun be64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }
}
