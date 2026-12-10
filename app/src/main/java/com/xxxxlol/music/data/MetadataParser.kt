package com.xxxxlol.music.data

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/**
 * 音频元数据解析：
 * - MP3：先定位 ID3v2 帧，读取标题/艺人/专辑/流派/年份/曲号 + 内嵌封面类型
 * - FLAC：读头部 Vorbis Comment + 图片�? * - MP4/M4A：读 moov/udta/meta/ilst 中的 ©nam 等原�? * - OGG Vorbis/Opus：读 Vorbis Comment
 *
 * 只依赖文件头部字节，避免整首下载�? */
object MetadataParser {

    data class Result(
        val title: String?,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val genre: String?,
        val year: Int?,
        val trackNo: Int?,
        val discNo: Int?,
        val durationMs: Long,
        val bitrateKbps: Int?,
        val sampleRate: Int?,
        val lossless: Boolean,
        val codec: String,
        val hasArtwork: Boolean,
        val hasLyrics: Boolean = false,
    )

    fun parse(head: ByteArray, ext: String): Result {
        return try {
            when (ext.lowercase()) {
                "mp3" -> parseId3(head)
                "flac" -> parseFlac(head)
                "m4a", "mp4", "aac", "alac" -> parseMp4(head)
                "ogg", "oga", "opus" -> parseOgg(head)
                "wav", "wave" -> parseWav(head)
                else -> parseId3(head)
            }
        } catch (e: Exception) {
            // 无法解析时先返回空结果（保留文件本身），再进行格式特定的回退
            val fallback = try {
                when (ext.lowercase()) {
                    "wav", "wave" -> parseWav(head)
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
            fallback ?: Result(null, null, null, null, null, null, null, null, 0, null, null, false, ext.uppercase(), false)
        }
    }

    // ───────────────────────── ID3v2 (MP3) ─────────────────────────

    private class Frame(
        val id: String,
        val size: Int,
        val encoding: Int,
        val bodyOffset: Int,
        val bodyEnd: Int,
    )

    private fun parseId3(b: ByteArray): Result {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) {
            return Result(null, null, null, null, null, null, null, null, 0, null, null, false, "MP3", false)
        }
        val verMajor = b[3].toInt() and 0xFF
        val flags = b[5].toInt() and 0xFF
        val tagSize = synchsafe(b, 6)
        val tagEnd = minOf(10 + tagSize, b.size)
        var pos = 10
        if (flags and 0x40 != 0 && pos + 4 <= tagEnd) {
            val extSize = if (verMajor == 4) synchsafe(b, pos) else be32(b, pos) and 0x7FFFFFFF
            pos += if (verMajor == 4) extSize else extSize + 4
        }
        if (pos < 10) pos = 10

        val frames = mutableListOf<Frame>()
        while (pos + 10 <= tagEnd) {
            val id = String(b, pos, 4, Charsets.ISO_8859_1)
            if (!id.all { it.isLetterOrDigit() }) break
            val size = if (verMajor == 4) synchsafe(b, pos + 4) else be32(b, pos + 4)
            if (size <= 0 || pos + 10 + size > tagEnd) break
            val enc = b[pos + 10].toInt() and 0xFF
            frames += Frame(id, size, enc, pos + 10, pos + 10 + size)
            pos += 10 + size
        }

        fun text(id: String): String? {
            val f = frames.firstOrNull { it.id == id } ?: return null
            val raw = b.copyOfRange(f.bodyOffset, f.bodyEnd)
            return decodeFrameText(raw, f.encoding).trim().takeIf { it.isNotBlank() }
        }

        val title = text("TIT2")
        val artist = text("TPE1")
        val album = text("TALB")
        val albumArtist = text("TPE2")
        val genreRaw = text("TCON")
        val genre = genreRaw?.let { normalizeGenreTag(it) }
        val year = text("TDRC")?.take(4)?.toIntOrNull() ?: text("TYER")?.take(4)?.toIntOrNull()
        val track = text("TRCK")?.substringBefore('/')?.toIntOrNull()
        val disc = text("TPOS")?.substringBefore('/')?.toIntOrNull()
        val hasArt = frames.any { it.id == "APIC" }

        return Result(
            title, artist, album, albumArtist, genre, year, track, disc,
            0L, null, null, false, "MP3", hasArt, EmbeddedLyrics.hasLyrics(b, "mp3"),
        )
    }

    private fun normalizeGenreTag(raw: String): String {
        val trimmed = raw.trim().trim('(', ')')
        // ID3 数字流派代号
        val num = trimmed.takeWhile { it.isDigit() }.toIntOrNull()
        if (num != null && trimmed.all { it.isDigit() || it == '(' || it == ')' }) {
            return id3GenreName(num) ?: raw
        }
        return raw
    }

    private fun id3GenreName(n: Int): String? {
        val names = listOf(
            "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
            "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
            "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
            "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
            "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
            "Alternative Rock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
            "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
            "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta", "Top 40",
            "Christian Rap", "Pop/Funk", "Jungle", "Native US", "Cabaret", "New Wave", "Psychedelic",
            "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal", "Acid Punk", "Acid Jazz", "Polka",
            "Retro", "Musical", "Rock & Roll", "Hard Rock",
        )
        return names.getOrNull(n) ?: if (n in 80..147) swingAndLater(n) else null
    }

    private fun swingAndLater(n: Int): String? = when (n) {
        in 80..125 -> listOf(
            "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebop", "Latin",
            "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock",
            "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus", "Easy Listening",
            "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music", "Sonata",
            "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam", "Club",
            "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul", "Freestyle",
            "Duet", "Punk Rock", "Drum Solo", "A Cappella", "Euro-House", "Dance Hall",
        )[n - 80]
        126 -> "Goa"
        127 -> "Drum & Bass"
        128 -> "Club-House"
        129 -> "Hardcore"
        130 -> "Terror"
        131 -> "Indie"
        132 -> "BritPop"
        133 -> "Afro-Punk"
        134 -> "Polsk Punk"
        135 -> "Beat"
        136 -> "Christian Gangsta Rap"
        137 -> "Heavy Metal"
        138 -> "Black Metal"
        139 -> "Crossover"
        140 -> "Contemporary Christian"
        141 -> "Christian Rock"
        142 -> "Merengue"
        143 -> "Salsa"
        144 -> "Thrash Metal"
        145 -> "Anime"
        146 -> "JPop"
        147 -> "Synthpop"
        else -> null
    }

    private fun decodeFrameText(raw: ByteArray, encoding: Int): String {
        if (raw.size <= 1) return ""
        // raw[0] 是文本编码标记，正文从 1 开始
        return when (encoding) {
            0 -> String(raw, 1, raw.size - 1, Charsets.ISO_8859_1)
            1 -> decodeUtf16(raw, 1)
            2 -> decodeUtf16(raw, 1)
            3 -> String(raw, 1, raw.size - 1, Charsets.UTF_8)
            else -> String(raw, 1, raw.size - 1, Charsets.UTF_8)
        }
    }

    private fun decodeUtf16(raw: ByteArray, start: Int): String {
        if (raw.size <= start) return ""
        var e = raw.size
        // 去掉结尾�?0 终止�?        while (e - 2 >= start && raw[e - 1] == 0.toByte() && raw[e - 2] == 0.toByte()) e -= 2
        var off = start
        if (off >= e) return ""
        val le = if (e - off >= 2) {
            (raw[off] == 0xFF.toByte() && raw[off + 1] == 0xFE.toByte()).let { bom ->
                if (bom) off += 2
                bom
            } || (raw[off] != 0xFE.toByte() && raw.size > start + 1 && raw[start + 1] == 0.toByte())
        } else true
        val cs = if (le) Charsets.UTF_16LE else Charsets.UTF_16BE
        return String(raw, off, e - off, cs).trimEnd('\u0000')
    }

    /** 粗略估计 MP3 时长：读第一帧头得到码率，用文件大小推时�?*/
    private fun estimateMp3(b: ByteArray, startAt: Int): Triple<Long, Int?, Int?> {
        var i = startAt.coerceAtLeast(0)
        while (i + 4 < b.size) {
            if ((b[i].toInt() and 0xFF) == 0xFF && (b[i + 1].toInt() and 0xE0) == 0xE0) {
                val h = i
                val version = (b[h + 1].toInt() shr 3) and 0x03
                val layer = (b[h + 1].toInt() shr 1) and 0x03
                val brIndex = (b[h + 2].toInt() and 0xFF) shr 4
                val srIndex = (b[h + 2].toInt() shr 2) and 0x03
                if (brIndex != 0 && brIndex != 15 && srIndex != 3 && layer != 0) {
                    val bitrates = when {
                        version == 3 && layer == 1 -> intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
                        version == 3 && layer == 2 -> intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
                        version == 3 && layer == 3 -> intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
                        layer == 1 -> intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256)
                        layer == 2 -> intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
                        else -> intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)
                    }
                    val sr = when (version) {
                        3 -> intArrayOf(44100, 48000, 32000)
                        2 -> intArrayOf(22050, 24000, 16000)
                        else -> intArrayOf(11025, 12000, 8000)
                    }[srIndex]
                    val kbps = bitrates[brIndex]
                    if (kbps > 0) {
                        val durationMs = ((b.size - startAt).toLong() * 8 / kbps)
                        return Triple(durationMs, kbps, sr)
                    }
                }
            }
            i++
        }
        return Triple(0L, null, null)
    }

    // ───────────────────────── FLAC ─────────────────────────

    private fun parseFlac(b: ByteArray): Result {
        if (b.size < 8 || String(b, 0, 4) != "fLaC") {
            return Result(null, null, null, null, null, null, null, null, 0, null, null, true, "FLAC", false)
        }
        var pos = 4
        var sampleRate: Int? = null
        var durationMs = 0L
        var bitrate: Int? = null
        val comments = mutableMapOf<String, String>()
        var hasArt = false

        while (pos + 4 <= b.size) {
            val header = b[pos].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val len = be24(b, pos + 1)
            val dataStart = pos + 4
            if (dataStart + len > b.size) break
            when (type) {
                0 -> {
                    if (len >= 18) {
                        val d = dataStart
                        sampleRate = ((b[d + 10].toInt() and 0xFF) shl 12) or
                            ((b[d + 11].toInt() and 0xFF) shl 4) or
                            ((b[d + 12].toInt() and 0xF0) shr 4)
                        val totalSamples = ((b[d + 13].toLong() and 0x0F) shl 32) or
                            ((b[d + 14].toLong() and 0xFF) shl 24) or
                            ((b[d + 15].toLong() and 0xFF) shl 16) or
                            ((b[d + 16].toLong() and 0xFF) shl 8) or
                            (b[d + 17].toLong() and 0xFF)
                        if (sampleRate > 0) {
                            durationMs = totalSamples * 1000 / sampleRate
                        }
                        bitrate = if (durationMs > 0) ((b.size.toLong() * 8) / durationMs).toInt() else null
                    }
                }
                4 -> {
                    val (k, v) = parseVorbisComment(b, dataStart, dataStart + len)
                    k.zip(v).forEach { (key, value) -> comments[key.lowercase()] = value }
                }
                6 -> {
                    // PICTURE 块存在即有封面
                    hasArt = true
                }
            }
            pos = dataStart + len
            if (last) break
        }

        return Result(
            title = comments["title"],
            artist = comments["artist"],
            album = comments["album"],
            albumArtist = comments["albumartist"],
            genre = comments["genre"],
            year = (comments["date"] ?: comments["year"])?.take(4)?.toIntOrNull(),
            trackNo = comments["tracknumber"]?.substringBefore('/')?.toIntOrNull(),
            discNo = comments["discnumber"]?.substringBefore('/')?.toIntOrNull(),
            durationMs = durationMs,
            bitrateKbps = bitrate,
            sampleRate = sampleRate,
            lossless = true,
            codec = "FLAC",
            hasArtwork = hasArt,
            hasLyrics = EmbeddedLyrics.hasLyrics(b, "flac"),
        )
    }

    private fun parseVorbisComment(b: ByteArray, start: Int, end: Int): Pair<List<String>, List<String>> {
        var p = start
        if (p + 4 > end) return emptyList<String>() to emptyList()
        val vendorLen = le32(b, p)
        p += 4 + vendorLen
        if (p + 4 > end) return emptyList<String>() to emptyList()
        val count = le32(b, p)
        p += 4
        val keys = mutableListOf<String>()
        val values = mutableListOf<String>()
        var i = 0
        while (i < count && i < 200 && p + 4 <= end) {
            val len = le32(b, p)
            p += 4
            if (len <= 0 || p + len > end) break
            val entry = String(b, p, len, Charsets.UTF_8)
            p += len
            val eq = entry.indexOf('=')
            if (eq > 0) {
                keys += entry.substring(0, eq)
                values += entry.substring(eq + 1)
            }
            i++
        }
        return keys to values
    }

    // ───────────────────────── MP4 / M4A ─────────────────────────

    private fun parseMp4(b: ByteArray): Result {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var genre: String? = null
        var year: Int? = null
        var trackNo: Int? = null
        var discNo: Int? = null
        var hasArt = false
        var durationMs = 0L

        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                var size = be32(b, p).toLong()
                val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
                var header = 8
                if (size == 1L && p + 16 <= end) {
                    size = be64(b, p + 8)
                    header = 16
                }
                if (size < header || p + size > end) return
                val dataStart = p + header
                val dataEnd = (p + size).toInt()
                when (type) {
                    "moov", "udta", "ilst", "trak", "mdia" -> walk(dataStart, dataEnd)
                    "meta" -> walk(dataStart + 4, dataEnd)
                    "mvhd" -> {
                        val version = b[dataStart].toInt() and 0xFF
                        durationMs = if (version == 1) {
                            val timescale = be32(b, dataStart + 20).toLong()
                            val duration = be64(b, dataStart + 24)
                            if (timescale > 0) duration * 1000 / timescale else 0
                        } else {
                            val timescale = be32(b, dataStart + 12).toLong()
                            val duration = be32(b, dataStart + 16).toLong()
                            if (timescale > 0) duration * 1000 / timescale else 0
                        }
                    }
                    "©nam", "©ART", "©alb", "aART", "©gen", "gnre", "©day", "trkn", "disk", "covr" -> {
                        val value = readIlstValue(b, dataStart, dataEnd)
                        when (type) {
                            "©nam" -> title = value
                            "©ART" -> artist = value
                            "©alb" -> album = value
                            "aART" -> albumArtist = value
                            "©gen" -> genre = value
                            "gnre" -> genre = value?.let { id3GenreName(it.toIntOrNull() ?: -1) }
                            "©day" -> year = value?.take(4)?.toIntOrNull()
                            "trkn" -> trackNo = readIlstNumber(b, dataStart, dataEnd)
                            "disk" -> discNo = readIlstNumber(b, dataStart, dataEnd)
                            "covr" -> hasArt = true
                        }
                    }
                }
                p = (p + size).toInt()
            }
        }
        walk(0, b.size)

        return Result(
            title, artist, album, albumArtist, genre, year, trackNo, discNo,
            durationMs, null, null, false, "AAC", hasArt,
            hasLyrics = EmbeddedLyrics.hasLyrics(b, "m4a"),
        )
    }

    private fun readIlstValue(b: ByteArray, start: Int, end: Int): String? {
        var p = start
        while (p + 8 <= end) {
            val size = be32(b, p)
            val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
            if (size < 8 || p + size > end) return null
            if (type == "data" && size >= 16) {
                return String(b, p + 16, p + size - (p + 16), Charsets.UTF_8).trim()
            }
            p += size
        }
        return null
    }

    private fun readIlstNumber(b: ByteArray, start: Int, end: Int): Int? {
        var p = start
        while (p + 8 <= end) {
            val size = be32(b, p)
            val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
            if (size < 8 || p + size > end) return null
            if (type == "data" && size >= 18) {
                return ((b[p + 16].toInt() and 0xFF) shl 8) or (b[p + 17].toInt() and 0xFF)
            }
            p += size
        }
        return null
    }

    // ───────────────────────── WAV (RIFF) ─────────────────────────

    private fun parseWav(b: ByteArray): Result {
        if (b.size < 12 || String(b, 0, 4) != "RIFF" || String(b, 8, 4) != "WAVE") {
            return Result(null, null, null, null, null, null, null, null, 0, null, null, true, "WAV", false)
        }
        val info = mutableMapOf<String, String>()
        var embeddedId3: Result? = null
        var hasArt = false
        var sampleRate: Int? = null
        var byteRate = 0L
        var dataSize = 0L
        var pos = 12
        while (pos + 8 <= b.size) {
            val id = String(b, pos, 4, Charsets.ISO_8859_1)
            val len = le32(b, pos + 4).toLong() and 0xFFFFFFFFL
            val start = pos + 8
            val end = minOf(start + len, b.size.toLong()).toInt()
            when (id) {
                "fmt " -> {
                    if (end - start >= 16) {
                        byteRate = le32(b, start + 8).toLong() and 0xFFFFFFFFL
                        sampleRate = le32(b, start + 4)
                    }
                }
                "data" -> dataSize = len
                "LIST" -> {
                    if (end - start > 4 && String(b, start, 4) == "INFO") {
                        var q = start + 4
                        while (q + 8 <= end) {
                            val tag = String(b, q, 4, Charsets.ISO_8859_1)
                            val tlen = le32(b, q + 4)
                            if (tlen < 0 || q + 8 + tlen > end) break
                            val value = String(b, q + 8, tlen, Charsets.UTF_8).trimEnd('\u0000').trim()
                            info[tag] = value
                            q += 8 + tlen + (tlen and 1)
                        }
                    }
                }
                "id3 ", "ID3 " -> {
                    embeddedId3 = parseId3(b.copyOfRange(start, end))
                    hasArt = embeddedId3.hasArtwork
                }
            }
            pos = start + len.toInt() + (len.toInt() and 1)
        }
        val durationMs = if (byteRate > 0 && dataSize > 0) dataSize * 1000 / byteRate else 0L
        val e = embeddedId3
        return Result(
            title = e?.title ?: info["INAM"],
            artist = e?.artist ?: info["IART"],
            album = e?.album ?: info["IPRD"],
            albumArtist = e?.albumArtist ?: info["IAAR"],
            genre = e?.genre ?: info["IGNR"],
            year = e?.year ?: info["ICRD"]?.take(4)?.toIntOrNull(),
            trackNo = e?.trackNo ?: info["ITRK"]?.substringBefore('/')?.toIntOrNull(),
            discNo = e?.discNo,
            durationMs = if (durationMs > 0) durationMs else (e?.durationMs ?: 0),
            bitrateKbps = if (durationMs > 0) ((dataSize * 8) / durationMs).toInt() else null,
            sampleRate = sampleRate,
            lossless = true,
            codec = "WAV",
            hasArtwork = hasArt,
            hasLyrics = EmbeddedLyrics.hasLyrics(b, "wav"),
        )
    }

    // ───────────────────────── OGG ─────────────────────────

    private fun parseOgg(b: ByteArray): Result {
        val comments = mutableMapOf<String, String>()
        var isOpus = false
        var p = 0
        var pages = 0
        while (p + 27 <= b.size && pages < 8) {
            if (String(b, p, 4) != "OggS") break
            val segCount = b[p + 26].toInt() and 0xFF
            if (p + 27 + segCount > b.size) break
            var dataSize = 0
            for (i in 0 until segCount) dataSize += b[p + 27 + i].toInt() and 0xFF
            val dataStart = p + 27 + segCount
            val dataEnd = minOf(dataStart + dataSize, b.size)
            pages++
            if (dataStart + 8 <= b.size) {
                val packetHead = String(b, dataStart, minOf(8, b.size - dataStart), Charsets.ISO_8859_1)
                if (packetHead.startsWith("OpusHead")) isOpus = true
                if (packetHead.startsWith("OpusTags") || packetHead.startsWith("\u0003vorbis")) {
                    val offset = if (packetHead.startsWith("OpusTags")) 8 else 7
                    val (k, v) = parseVorbisComment(b, dataStart + offset, dataEnd)
                    k.zip(v).forEach { (key, value) -> comments[key.lowercase()] = value }
                }
            }
            p = dataEnd
            if (comments.isNotEmpty() && pages > 2) break
        }
        return Result(
            title = comments["title"],
            artist = comments["artist"],
            album = comments["album"],
            albumArtist = comments["albumartist"],
            genre = comments["genre"],
            year = (comments["date"] ?: comments["year"])?.take(4)?.toIntOrNull(),
            trackNo = comments["tracknumber"]?.substringBefore('/')?.toIntOrNull(),
            discNo = comments["discnumber"]?.substringBefore('/')?.toIntOrNull(),
            durationMs = 0,
            bitrateKbps = null,
            sampleRate = null,
            lossless = false,
            codec = if (isOpus) "OPUS" else "OGG",
            hasArtwork = comments["metadata_block_picture"] != null,
            hasLyrics = comments["lyrics"] != null || comments["unsyncedlyrics"] != null,
        )
    }

    // ───────────────────────── 工具 ─────────────────────────

    private fun synchsafe(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or (b[off + 3].toInt() and 0x7F)

    private fun be32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or (b[off + 3].toInt() and 0xFF)

    private fun be24(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 16) or ((b[off + 1].toInt() and 0xFF) shl 8) or (b[off + 2].toInt() and 0xFF)

    private fun be64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    @Suppress("unused")
    private fun ByteArrayOutputStream.text(cs: Charset) = toString(cs.name())
}
