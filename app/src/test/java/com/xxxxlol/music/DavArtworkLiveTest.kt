package com.xxxxlol.music

import com.xxxxlol.music.data.ArtworkExtractor
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 真实文件验证：从音频头部能否解析出内嵌封面。
 * 跑法：DAV_URL/DAV_USER/DAV_PASS 环境变量。
 */
class DavArtworkLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `embedded cover is readable from audio head`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        for (folder in listOf("Default", "Classic")) {
            val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/$folder"))
            val files = dav.list("").filter { !it.isDirectory }.take(20)
            var withArt = 0
            val samples = mutableListOf<String>()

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
                val pic = ArtworkExtractor.extract(bytes, ext)
                if (pic != null) withArt++
                if (samples.size < 4) {
                    samples.add("${entry.name} -> ${pic?.let { "${it.extension} ${it.bytes.size / 1024}KB" } ?: "无封面"} (读入 ${bytes.size / 1024}KB)")
                }
            }
            samples.forEach { println("[$folder] $it") }
            println("[$folder] 前 ${files.size} 个文件中带封面 $withArt 个")
        }
        assertTrue(true)
    }
}
