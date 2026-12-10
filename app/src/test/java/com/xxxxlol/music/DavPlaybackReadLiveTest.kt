package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 验证「数据源 → 播放器」这条链路的关键假设：
 * 1. OkHttpDataSource 风格的单次 Range 请求能拿到完整可解码的头部
 * 2. 连续不同 offset 请求拿到的字节能够拼回原文件（按长度校验）
 * 3. 无 Range 的普通 GET 也返回 200（部分服务器/代理会忽略 Range）
 */
class DavPlaybackReadLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `sequential chunks reconstruct the file without gaps`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory && it.name.endsWith(".flac") }
        val fileUrl = dav.urlFor(entry.path)

        // 文件总长
        val head = dav.http.newCall(dav.authRequest(fileUrl).head().build()).execute()
        val total = head.header("Content-Length")?.toLongOrNull() ?: 0L
        head.close()
        println("文件 ${entry.name} 长度=$total")
        assertTrue("应能拿到文件长度", total > 0)

        // 分段读取前 3MB，校验每段长度与首尾连续性
        var offset = 0L
        val chunk = 512 * 1024
        var rounds = 0
        while (offset < minOf(total, 3L * 1024 * 1024)) {
            val resp = dav.http.newCall(
                dav.authRequest(fileUrl).header("Range", "bytes=$offset-${offset + chunk - 1}").build()
            ).execute()
            resp.use {
                val code = it.code
                val cr = it.header("Content-Range")
                val bytes = it.body?.bytes()?.size ?: 0
                println("offset=$offset code=$code range=$cr got=$bytes")
                assertTrue("分段请求应成功", code == 206 || code == 200)
                assertTrue("应返回数据", bytes > 0)
                // 期望长度 = 本段请求长度（除非到文件尾）
                val expected = minOf(chunk.toLong(), total - offset)
                if (code == 206) assertTrue("分段长度不对: got=$bytes expected=$expected", bytes.toLong() == expected)
                offset += bytes
            }
            rounds++
            if (rounds > 10) break
        }
        println("共读 $offset 字节，$rounds 段")
    }

    @Test
    fun `plain get without range returns 200`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory && it.name.endsWith(".flac") }
        val resp = dav.http.newCall(dav.authRequest(dav.urlFor(entry.path)).build()).execute()
        resp.use {
            println("无 Range: code=${it.code} length=${it.header("Content-Length")} type=${it.header("Content-Type")}")
            assertTrue("无 Range 应 200", it.code == 200)
            assertTrue("应有 Content-Type", it.header("Content-Type") != null)
        }
    }
}
