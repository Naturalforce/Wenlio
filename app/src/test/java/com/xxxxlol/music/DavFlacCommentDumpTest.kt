package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 直接打印 FLAC 的 Vorbis Comment 原始条目，确认文件里到底有没有 GENRE */
class DavFlacCommentDumpTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `dump flac vorbis comments`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory && it.name.endsWith(".flac") }
        val req = dav.authRequest(dav.urlFor(entry.path)).header("Range", "bytes=0-524288").build()
        val bytes = dav.http.newCall(req).execute().use { it.body?.bytes() } ?: return

        var pos = 4 // 跳过 fLaC
        var blocks = 0
        while (pos + 4 <= bytes.size && blocks < 20) {
            val header = bytes[pos].toInt() and 0xFF
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val len = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or (bytes[pos + 3].toInt() and 0xFF)
            val start = pos + 4
            val end = minOf(start + len, bytes.size)
            println("block type=$type len=$len total=${bytes.size}")

            if (type == 4) {
                var p = start
                fun le32(off: Int): Int = (bytes[off].toInt() and 0xFF) or
                    ((bytes[off + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[off + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[off + 3].toInt() and 0xFF) shl 24)
                val vendorLen = le32(p); p += 4
                val vendor = String(bytes, p, minOf(vendorLen, end - p), Charsets.UTF_8)
                println("  vendor=$vendor")
                p += vendorLen
                val count = le32(p); p += 4
                println("  entry count=$count")
                var i = 0
                while (i < count && i < 40 && p + 4 <= end) {
                    val l = le32(p); p += 4
                    if (l <= 0 || p + l > end) { println("  !! 条目越界 l=$l p=$p end=$end"); break }
                    println("  [${i}] " + String(bytes, p, l, Charsets.UTF_8))
                    p += l
                    i++
                }
            }
            pos = end
            if (last) break
            blocks++
        }
    }
}
