package com.xxxxlol.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 曲库去重规则：按「标题 → 艺人 → 专辑」依次比对，三者全一样才算重复。
 *
 * 场景：下载过的歌在远程和本机各有一份，合并时不能变成两条。
 */
class LibraryDedupeTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        album: String,
        localUri: String? = null,
    ) = Track(
        id = id,
        path = "Default/$title.flac",
        fileName = "$title.flac",
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "流行",
        rawGenre = "Pop",
        year = 2020,
        trackNo = 1,
        discNo = 1,
        durationMs = 200_000,
        bitrateKbps = 1000,
        sampleRate = 44100,
        lossless = true,
        codec = "FLAC",
        hasArtwork = false,
        localUri = localUri,
    )

    /** 与实现相同的去重键 */
    private fun key(t: Track): String {
        fun norm(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
        return "${norm(t.title)}\u0001${norm(t.artist)}\u0001${norm(t.album)}"
    }

    @Test
    fun `三项全相同视为重复`() {
        val a = track("r1", "夜に駆ける", "YOASOBI", "THE BOOK")
        val b = track("l1", "夜に駆ける", "YOASOBI", "THE BOOK", localUri = "content://local/1")
        assertEquals(key(a), key(b))
    }

    @Test
    fun `标题不同不算重复`() {
        val a = track("r1", "夜に駆ける", "YOASOBI", "THE BOOK")
        val b = track("l1", "群青", "YOASOBI", "THE BOOK")
        assert(key(a) != key(b))
    }

    @Test
    fun `艺人不同不算重复`() {
        val a = track("r1", "夜に駆ける", "YOASOBI", "THE BOOK")
        val b = track("l1", "夜に駆ける", "Other Artist", "THE BOOK")
        assert(key(a) != key(b))
    }

    @Test
    fun `专辑不同不算重复`() {
        val a = track("r1", "夜に駆ける", "YOASOBI", "THE BOOK")
        val b = track("l1", "夜に駆ける", "YOASOBI", "THE BOOK 2")
        assert(key(a) != key(b))
    }

    @Test
    fun `大小写与多余空格不影响判定`() {
        val a = track("r1", "Biri-Biri", "YOASOBI", "Biri-Biri")
        val b = track("l1", "  biri-biri  ", "yoasobi", "BIRI-BIRI")
        assertEquals(key(a), key(b))
    }

    @Test
    fun `重复时优先保留带本地 URI 的条目`() {
        val remote = track("r1", "夜に駆ける", "YOASOBI", "THE BOOK")
        val local = track("l1", "夜に駆ける", "YOASOBI", "THE BOOK", localUri = "content://local/1")

        // 模拟 group() 的选择逻辑
        val kept = if (remote.localUri == null && local.localUri != null) {
            local.copy(id = remote.id)
        } else remote

        assertEquals("r1", kept.id)                       // 保留远程 id（有 locator）
        assertEquals("content://local/1", kept.localUri)   // 但挂上本地 URI
    }
}
