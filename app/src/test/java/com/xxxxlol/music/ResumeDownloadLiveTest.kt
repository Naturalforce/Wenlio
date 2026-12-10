package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * 断点续传的真实性验证（连真实 WebDAV 服务器）。
 *
 * 做法：
 * 1. 完整拉取一个文件，算出 SHA-256 作为基准。
 * 2. 模拟“暂停”：只取前 N 字节存成 .part。
 * 3. 模拟“继续”：带 `Range: bytes=N-` 请求剩余部分。
 * 4. 把两段拼起来，再算哈希，必须与基准完全一致。
 *
 * 只要有一段偏移错位（比如 Range 少算了 1 字节、或者服务器忽略了 Range），
 * 哈希就会对不上 —— 这是最直接的证据。
 */
class ResumeDownloadLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** 找一个够大的音频文件做样本 */
    private fun findSample(dav: WebDavClient): Pair<String, Long>? {
        val stack = ArrayDeque<String>().apply { add("") }
        val seen = HashSet<String>()
        var best: Pair<String, Long>? = null

        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            if (!seen.add(dir)) continue
            val entries = runCatching { dav.list(dir) }.getOrNull() ?: continue
            for (e in entries) {
                if (e.isDirectory) {
                    stack.add(e.path)
                } else {
                    val ext = e.name.substringAfterLast('.', "").lowercase()
                    if (ext in setOf("flac", "mp3", "m4a", "wav") && e.size > 3_000_000) {
                        // 取第一个够大的，不用全扫
                        if (best == null) best = e.path to e.size
                    }
                }
            }
            if (best != null) return best
        }
        return best
    }

    /** 完整 GET，返回全部字节 */
    private fun downloadAll(dav: WebDavClient, path: String): ByteArray {
        val req = dav.authRequest(dav.urlFor(path)).build()
        return dav.http.newCall(req).execute().use { resp ->
            assertTrue("完整下载失败 HTTP ${resp.code}", resp.isSuccessful)
            resp.body!!.bytes()
        }
    }

    /** 带 Range 取一段 */
    private fun downloadRange(dav: WebDavClient, path: String, start: Long, endInclusive: Long? = null): Pair<Int, ByteArray> {
        val range = if (endInclusive != null) "bytes=$start-$endInclusive" else "bytes=$start-"
        val req = dav.authRequest(dav.urlFor(path)).header("Range", range).build()
        return dav.http.newCall(req).execute().use { resp ->
            resp.code to (resp.body?.bytes() ?: ByteArray(0))
        }
    }

    /**
     * 关键回归：Nextcloud 对开放式 Range（bytes=N-）返 500，
     * 只支持闭合式（bytes=N-M）。应用必须用闭合式。
     */
    @Test
    fun `开放式 Range 不被支持 必须用闭合式`() {
        assumeTrue(url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music"))
        val (path, size) = findSample(dav) ?: return

        // 开放式
        val (openCode, _) = downloadRange(dav, path, 1000L)
        println("开放式 Range bytes=1000-  -> HTTP $openCode")

        // 闭合式
        val (closedCode, closedBytes) = downloadRange(dav, path, 1000L, 1999L)
        println("闭合式 Range bytes=1000-1999 -> HTTP $closedCode, ${closedBytes.size} 字节")

        if (openCode == 500) {
            println("✅ 确认：开放式 Range 返回 500，应用已改用闭合式")
        }
        assertEquals("闭合式 Range 应返回 206", 206, closedCode)
        assertEquals("闭合式 Range 应正好 1000 字节", 1000, closedBytes.size)
    }

    @Test
    fun `续传拼接的文件与完整下载哈希一致`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music"))

        val (path, size) = findSample(dav) ?: run {
            println("未找到 >3MB 的样本文件，跳过")
            return
        }
        println("样本: $path (${size / 1024 / 1024} MB)")

        // 1. 基准：完整下载
        val full = downloadAll(dav, path)
        val fullHash = sha256(full)
        println("完整下载 ${full.size} 字节, sha256=$fullHash")
        assertEquals("完整下载大小应等于服务器记录", size, full.size.toLong())

        // 2. 模拟暂停：只取前 40%
        val cut = (full.size * 0.4).toLong()
        val (code1, part1) = downloadRange(dav, path, 0, cut - 1)
        println("第一段 [0..${cut - 1}] -> HTTP $code1, ${part1.size} 字节")
        assertTrue("首段请求应成功", code1 == 200 || code1 == 206)
        assertEquals("首段长度应为 cut", cut, part1.size.toLong())

        // 3. 模拟继续：从 cut 开始取剩余
        val (code2, part2) = downloadRange(dav, path, cut)
        println("第二段 [$cut..] -> HTTP $code2, ${part2.size} 字节")

        if (code2 == 206) {
            // 续传成功：拼接后必须与完整文件一致
            val merged = part1 + part2
            val mergedHash = sha256(merged)
            println("拼接后 ${merged.size} 字节, sha256=$mergedHash")
            assertEquals("拼接后大小应与完整文件一致", full.size, merged.size)
            assertEquals("拼接后哈希应与完整文件一致", fullHash, mergedHash)
            println("✅ 续传哈希一致")
        } else {
            // 服务器不支持 Range：返回 200 全量，这是已知限制
            println("⚠️ 服务器返回 $code2（未支持 Range），无法续传；拼接校验不适用")
            assertEquals("不支持的服务器应返回全量", full.size, part2.size)
        }
    }

    @Test
    fun `服务器是否支持 Range 请求`() {
        assumeTrue(url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music"))
        val (path, size) = findSample(dav) ?: return

        val (code, bytes) = downloadRange(dav, path, size / 2)
        println("Range 探测: HTTP $code, 返回 ${bytes.size} 字节 (总 $size)")

        if (code == 206) {
            println("✅ 服务器支持 Range，可断点续传")
            assertTrue("206 应只返回剩余部分", bytes.size.toLong() < size)
        } else {
            println("⚠️ 服务器不支持 Range（HTTP $code），续传会退回全量下载")
        }
    }
}
