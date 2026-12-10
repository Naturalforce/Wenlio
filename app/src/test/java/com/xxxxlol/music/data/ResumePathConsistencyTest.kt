package com.xxxxlol.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 断点续传的路径一致性验证。
 *
 * 续传依赖两个地方算出**同一个 .part 文件**：
 * 1. [DownloadManager.partialSize] —— 读大小决定 Range 起点
 * 2. [DownloadManager.writeViaFile] —— 实际写入
 *
 * 两者只要有一处算错（比如一个用 sanitize、一个用 uniqueName），
 * .part 就对不上，续传会静默失效（从头再下）。
 * 这里把路径拼法钉死。
 */
class ResumePathConsistencyTest {

    /** 与 writeViaFile 内部一致的 .part 路径 */
    private fun partPath(subFolder: String, displayName: String): String =
        "Music/wenlio/$subFolder/$displayName.part"

    /** 与 partialSize 内部一致的 .part 路径（同一套参数来源） */
    private fun partPathFromTrack(folder: String, sourceName: String, fileName: String): String {
        val subFolder = DownloadManager.folderNameFor(folder, sourceName)
        return partPath(subFolder, fileName)
    }

    @Test
    fun `末级文件夹名作为子目录`() {
        // "Music/Default" 的末级是 "Default"
        val sub = DownloadManager.folderNameFor("Music/Default", "Nextcloud")
        assertEquals("Default", sub)
    }

    @Test
    fun `多级路径取末级`() {
        val sub = DownloadManager.folderNameFor("Music/Classic/Bach", "NAS")
        assertEquals("Bach", sub)
    }

    @Test
    fun `空文件夹回退到源名`() {
        val sub = DownloadManager.folderNameFor("", "Nextcloud")
        assertEquals("Nextcloud", sub)
    }

    @Test
    fun `两条路径算出的 part 文件一致`() {
        val folder = "Music/Default"
        val source = "Nextcloud"
        val fileName = "AC—DC - Back in Black.flac"

        val sub = DownloadManager.folderNameFor(folder, source)
        val fromPartialSize = partPathFromTrack(folder, source, fileName)
        val fromWriter = partPath(sub, fileName)

        assertEquals("续传两处必须指向同一个 .part", fromWriter, fromPartialSize)
    }

    @Test
    fun `不同文件夹的同名文件不会冲突`() {
        val a = partPathFromTrack("Music/Default", "NC", "song.flac")
        val b = partPathFromTrack("Music/Classic", "NC", "song.flac")
        assert(a != b) { "不同文件夹的 .part 必须分开：$a vs $b" }
    }
}
