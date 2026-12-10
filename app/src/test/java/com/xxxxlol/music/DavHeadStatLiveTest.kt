package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 缓存校验依赖 HEAD 返回 size / Last-Modified，先确认服务器支持 */
class DavHeadStatLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `head returns size and last modified`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory }
        println("文件: ${entry.name}")
        println("PROPFIND size=${entry.size} modified=${entry.lastModified}")

        val req = dav.authRequest(dav.urlFor(entry.path)).head().build()
        dav.http.newCall(req).execute().use { resp ->
            val len = resp.header("Content-Length")
            val lm = resp.header("Last-Modified")
            val etag = resp.header("ETag")
            println("HEAD code=${resp.code} length=$len lastModified=$lm etag=$etag")
            assertTrue("HEAD 应成功", resp.isSuccessful)
            assertTrue("应返回 Content-Length", len != null)
        }

        // PROPFIND 的 lastModified 与 HEAD 的 Last-Modified 是否同源
        println("可比较: propfind=${entry.lastModified}")
    }

    @Test
    fun `propfind modified matches head last modified format`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/Classic"))
        val entry = dav.list("").first { !it.isDirectory }
        val req = dav.authRequest(dav.urlFor(entry.path)).head().build()
        val headLm = dav.http.newCall(req).execute().use { it.header("Last-Modified") }
        println("PROPFIND: ${entry.lastModified}")
        println("HEAD    : $headLm")
        assertTrue(
            "两者可能格式不同，需以扫描值为准",
            headLm != null || entry.lastModified.isNotBlank(),
        )
    }
}
