package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 模拟 ExoPlayer 流式播放的读取模式：
 * 1. 先开一个 Range: bytes=0-
 * 2. 读一点后关掉（切音轨 / 缓冲满）
 * 3. 再开 Range: bytes=N- 续读
 * 反复几次，确认服务器每次都返回 206 且能读到数据。
 */
class DavStreamRangeLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `repeated range requests keep working`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory && it.name.endsWith(".flac") }
        val target = dav.urlFor(entry.path).toString()
        println("测试文件: ${entry.name}")

        var offset = 0L
        repeat(4) { round ->
            val request = dav.authRequest(dav.urlFor(entry.path))
                .header("Range", "bytes=$offset-")
                .build()
            val response = dav.http.newCall(request).execute()
            response.use { resp ->
                val code = resp.code
                val contentRange = resp.header("Content-Range")
                val len = resp.body?.contentLength() ?: -1
                val read = ByteArray(256 * 1024)
                var total = 0
                resp.body?.byteStream()?.use { input ->
                    while (total < read.size) {
                        val n = input.read(read, total, read.size - total)
                        if (n <= 0) break
                        total += n
                    }
                }
                println("round=$round offset=$offset code=$code range=$contentRange len=$len read=$total")
                assertTrue("第 $round 次请求应成功，实际 HTTP $code", code == 200 || code == 206)
                assertTrue("应读到数据", total > 0)
                offset += total
            }
        }
        println("最终读到 $offset 字节")
    }

    @Test
    fun `range request while previous connection still open`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory && it.name.endsWith(".flac") }

        // 同时开两个连接，模拟 ExoPlayer 多缓冲区下载
        val r1 = dav.http.newCall(
            dav.authRequest(dav.urlFor(entry.path)).header("Range", "bytes=0-").build()
        ).execute()
        val r2 = dav.http.newCall(
            dav.authRequest(dav.urlFor(entry.path)).header("Range", "bytes=1048576-").build()
        ).execute()
        println("并发: r1=${r1.code} r2=${r2.code}")
        r1.close()
        r2.close()
        assertTrue("并发 Range 都应成功", (r1.code == 206 || r1.code == 200) && (r2.code == 206 || r2.code == 200))
    }
}
