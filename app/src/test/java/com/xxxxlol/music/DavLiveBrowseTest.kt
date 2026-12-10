package com.xxxxlol.music

import com.xxxxlol.music.data.WebDavClient
import com.xxxxlol.music.data.WebDavSettings
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真机同款的「列目录 → 拼子目录 → 再列目录」回路测试。
 * 可通过 -Ddav.url=... -Ddav.user=... -Ddav.pass=... 指定服务器；
 * 默认跳过（不把凭据写进仓库）。
 */
class DavLiveBrowseTest {

    private val url = System.getProperty("dav.url") ?: ""
    private val user = System.getProperty("dav.user") ?: ""
    private val pass = System.getProperty("dav.pass") ?: ""

    private fun client(root: String) = WebDavClient(WebDavSettings(url, user, pass, root))

    @Test
    fun `browse root then descend into selected folders`() {
        org.junit.Assume.assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())

        // 1) 以账号根浏览（与 App 的「浏览文件夹」一致）
        val browsing = client("")
        val rootDirs = browsing.list("").filter { it.isDirectory }
        val music = rootDirs.firstOrNull { it.name.equals("Music", true) }
        assertTrue("根目录应包含 Music，实际=${rootDirs.map { it.name }}", music != null)

        val musicChildren = browsing.list(music!!.path).filter { it.isDirectory }
        val names = musicChildren.map { it.name }
        assertTrue("Music 下应包含 Default，实际=$names", names.any { it.equals("Default", true) })
        assertTrue("Music 下应包含 Classic，实际=$names", names.any { it.equals("Classic", true) })

        // 2) 选定 Default / Classic 作为音乐根后，直接列根应能看到音频
        for (folder in listOf("Default", "Classic")) {
            val rootPath = "Music/$folder"
            val dav = client(rootPath)
            val entries = dav.list("")
            val audio = entries.filter { !it.isDirectory && it.name.substringAfterLast('.').lowercase() in setOf("flac", "mp3", "wav", "m4a", "aac") }
            assertTrue("$rootPath 应至少有 1 首音频，实际 entries=${entries.size}", audio.isNotEmpty())

            // 3) 相对路径 + list 再拼一级必须还能成功（子目录）
            entries.firstOrNull { it.isDirectory }?.let { sub ->
                val deeper = dav.list(sub.path)
                assertTrue("$rootPath/${sub.path} 应该可列", deeper.isNotEmpty())
            }
        }
    }

    @Test
    fun `browse with root path set behaves like selection`() {
        org.junit.Assume.assumeTrue("未提供 dav.url，跳过联网测试", url.isNotBlank())
        val dav = client("Music")
        val children = dav.list("").filter { it.isDirectory }.map { it.name }
        assertTrue("rootPath=Music 时 list(\"\") 应返回 Default/Classic，实际=$children",
            children.any { it.equals("Default", true) })
    }
}
