package com.xxxxlol.music

import com.xxxxlol.music.data.GenreMapper
import com.xxxxlol.music.data.MetadataParser
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 统计现有文件里流派标签的覆盖率，以及 GenreMapper 对常见写法的识别情况 */
class GenreCoverageLiveTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `report genre coverage`() {
        assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        val samples = listOf(
            "Pop", "Rock", "Classical", "Jazz", "Hip-Hop", "Electronic", "Soundtrack",
            "Folk", "R&B", "Rap", "Dance", "Country", "Blues", "Metal", "Reggae",
            "流行", "古典", "摇滚", "爵士", "说唱", "电子", "原声", "民谣",
            "(17)Rock", "Genre: Pop", "Pop/Rock", "Pop;Rock", "Pop, Rock",
        )
        println("== GenreMapper 识别 ==")
        samples.forEach { println("  $it -> ${GenreMapper.normalize(it)}") }

        var total = 0
        var withGenre = 0
        for (folder in listOf("Default", "Classic")) {
            val dav = WebDavClient(WebDavSettings(url, user, pass, "Music/$folder"))
            dav.list("").filter { !it.isDirectory }.take(40).forEach { entry ->
                val req = dav.authRequest(dav.urlFor(entry.path)).header("Range", "bytes=0-1048576").build()
                val bytes = runCatching {
                    dav.http.newCall(req).execute().use { it.body?.bytes() }
                }.getOrNull() ?: return@forEach
                val meta = MetadataParser.parse(bytes, entry.name.substringAfterLast('.', "").lowercase())
                total++
                if (meta.genre != null) withGenre++
            }
        }
        println("== 文件流派覆盖率：$withGenre / $total ==")
    }
}
