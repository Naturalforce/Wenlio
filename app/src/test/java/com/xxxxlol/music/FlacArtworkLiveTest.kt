package com.xxxxlol.music

import com.xxxxlol.music.data.ArtworkExtractor
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.MetadataParser
import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 端到端验证：所有 FLAC 都能正确识别内嵌封面 */
class FlacArtworkLiveTest {
    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    @Test
    fun `all flac report artwork as expected`() {
        assumeTrue(url.isNotBlank())
        val dav = WebDavClient(WebDavSettings(url, user, pass, "Music"))

        val all = mutableListOf<Pair<String, String>>()
        val stack = ArrayDeque<String>().apply { add("") }
        val seen = HashSet<String>()
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            if (!seen.add(dir)) continue
            val entries = runCatching { dav.list(dir) }.getOrNull() ?: continue
            for (e in entries) {
                if (e.isDirectory) stack.add(e.path)
                else if (e.name.endsWith(".flac", true)) all.add(e.path to e.name)
            }
        }

        var ok = 0
        val bad = mutableListOf<String>()
        for ((path, name) in all) {
            val head = LibraryRepository.fetchHead(dav, path)
            val meta = MetadataParser.parse(head, "flac")
            val pic = ArtworkExtractor.extract(head, "flac")
            if (meta.hasArtwork && pic != null && pic.bytes.size > 1024) {
                ok++
                if (name.contains("Biri", true)) {
                    println(">>> $name OK: read=${head.size / 1024}KB pic=${pic.bytes.size / 1024}KB ${pic.extension}")
                }
            } else {
                bad.add("$name read=${head.size / 1024}KB hasArt=${meta.hasArtwork} pic=${pic?.bytes?.size ?: 0}")
            }
        }
        println("== flac total=${all.size} ok=$ok bad=${bad.size} ==")
        bad.take(10).forEach { println("  BAD: $it") }
        assertTrue("有 ${bad.size} 个 FLAC 封面仍缺失", bad.isEmpty())
    }
}
