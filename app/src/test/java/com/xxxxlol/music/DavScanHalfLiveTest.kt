package com.xxxxlol.music

import com.xxxxlol.music.data.MetadataParser
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 只跑「列目录 + 解析元数据」这一半（不碰 Android Context），
 * 用来定位「扫描后提示没有音乐」发生在哪一步。
 */
class DavScanHalfLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    private val audioExts = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opa", "alac", "opus")

    @Test
    fun `listing plus metadata parse yields tracks`() {
        org.junit.Assume.assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        for (folder in listOf("Default", "Classic")) {
            val rootPath = "Music/$folder"
            val dav = WebDavClient(WebDavSettings(url, user, pass, rootPath))
            val entries = dav.list("")
            val audio = entries.filter {
                !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in audioExts
            }
            println("[$rootPath] entries=${entries.size} audio=${audio.size}")

            var parsedOk = 0
            val samples = mutableListOf<String>()
            audio.take(5).forEach { entry ->
                val request = dav.authRequest(dav.urlFor(entry.path))
                    .header("Range", "bytes=0-524287")
                    .build()
                val bytes = runCatching {
                    dav.http.newCall(request).execute().use { it.body?.bytes() }
                }.getOrNull()
                if (bytes != null) {
                    val meta = MetadataParser.parse(bytes, entry.name.substringAfterLast('.', ""))
                    if (meta.title != null) parsedOk++
                    samples.add("${entry.name} -> title=${meta.title} artist=${meta.artist} album=${meta.album} codec=${meta.codec}")
                } else {
                    samples.add("${entry.name} -> 下载失败")
                }
            }
            samples.forEach { println("  $it") }
            assertTrue("[$rootPath] 应至少解析出 1 个标题，实际 audio=${audio.size} parsedOk=$parsedOk",
                audio.isNotEmpty() && parsedOk > 0)
        }
    }
}
