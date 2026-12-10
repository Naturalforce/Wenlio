package com.xxxxlol.music

import com.xxxxlol.music.data.MetadataParser
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 实际看看服务器文件里到底写了什么流派标签 */
class DavGenreProbeLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `print genres found in files`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        for (folder in listOf("Default", "Classic")) {
            val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/$folder"))
            val files = dav.list("").filter { !it.isDirectory }.take(30)
            println("== $folder ==")
            var hasGenre = 0
            files.forEach { entry ->
                val req = dav.authRequest(dav.urlFor(entry.path))
                    .header("Range", "bytes=0-1572864")
                    .build()
                val bytes = runCatching {
                    dav.http.newCall(req).execute().use { resp ->
                        val buf = ByteArray(1_572_864)
                        var total = 0
                        resp.body?.byteStream()?.use { input ->
                            while (total < buf.size) {
                                val n = input.read(buf, total, buf.size - total)
                                if (n <= 0) break
                                total += n
                            }
                        }
                        if (total == 0) null else buf.copyOf(total)
                    }
                }.getOrNull() ?: return@forEach

                val ext = entry.name.substringAfterLast('.', "").lowercase()
                val meta = MetadataParser.parse(bytes, ext)
                if (meta.genre != null) hasGenre++
                println("  ${entry.name.take(60)} | ext=$ext | genre=${meta.genre} | album=${meta.album}")
            }
            println("== $folder: ${files.size} 个文件，${hasGenre} 个读到流派 ==")
        }
    }
}
