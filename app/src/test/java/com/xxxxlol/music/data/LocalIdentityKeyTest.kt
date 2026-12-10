package com.xxxxlol.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 同一首歌的判定：只看标题（清洗后比较）。
 *
 * 艺人/专辑/流派会随来源和解析变化，标题相对稳定；
 * 元数据异常只影响显示，不应该让同一首歌在扫描后重复出现。
 */
class LocalIdentityKeyTest {

    private fun track(
        id: String = "id",
        title: String,
        artist: String,
        album: String,
        fileName: String = "$title.flac",
    ) = Track(
        id = id,
        path = fileName,
        fileName = fileName,
        title = title,
        artist = artist,
        album = album,
        albumArtist = artist,
        genre = "",
        rawGenre = "",
        year = null,
        trackNo = null,
        discNo = null,
        durationMs = 0L,
        bitrateKbps = null,
        sampleRate = null,
        lossless = true,
        codec = "flac",
        hasArtwork = false,
    )

    @Test
    fun sameTitleIsSameSongEvenWithDifferentFileName() {
        val remote = track(title = "稻香", artist = "周杰伦", album = "魔杰座", fileName = "01 稻香.flac")
        val local = track(title = "稻香", artist = "周杰伦", album = "魔杰座", fileName = "稻香.mp3")
        assertEquals(
            DownloadManager.identityKey(remote),
            DownloadManager.identityKey(local),
        )
    }

    @Test
    fun differentTitleIsNotSameSong() {
        val a = track(title = "稻香", artist = "周杰伦", album = "魔杰座")
        val b = track(title = "晴天", artist = "周杰伦", album = "魔杰座")
        assertNotEquals(DownloadManager.identityKey(a), DownloadManager.identityKey(b))
    }

    @Test
    fun sameTitleIsSameSongEvenWithDifferentArtist() {
        val a = track(title = "稻香", artist = "周杰伦", album = "魔杰座")
        val b = track(title = "稻香", artist = "翻唱歌手", album = "魔杰座")
        assertEquals(DownloadManager.identityKey(a), DownloadManager.identityKey(b))
    }

    @Test
    fun sameTitleIsSameSongEvenWithDifferentAlbum() {
        // 下载目录名被 MediaStore 当专辑（Classic/Default）时也不能多出一条
        val a = track(title = "稻香", artist = "周杰伦", album = "魔杰座")
        val b = track(title = "稻香", artist = "周杰伦", album = "Classic")
        assertEquals(DownloadManager.identityKey(a), DownloadManager.identityKey(b))
    }

    @Test
    fun caseAndWhitespaceAreNormalized() {
        val a = track(title = "Diamonds", artist = "Rihanna", album = "Unapologetic")
        val b = track(title = "  diamonds ", artist = "RIHANNA", album = "unapologetic ")
        assertEquals(DownloadManager.identityKey(a), DownloadManager.identityKey(b))
    }

    @Test
    fun mojibakeIsRepairedBeforeComparing() {
        val correct = "ミツキヨ"
        val mojibake = String(correct.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(correct, TrackKey.fixMojibake(mojibake))
    }

    @Test
    fun repairMergesLocalCopyIntoRemoteAndKeepsRemoteInfo() {
        val remote = track(
            id = "remote:1",
            title = "稻香",
            artist = "周杰伦",
            album = "魔杰座",
            fileName = "01 - 稻香.flac",
        )
        // 本机标签异常：艺人/专辑都不一样，但标题一致
        val local = track(
            id = "local:9",
            title = "稻香",
            artist = "未知歌手",
            album = "Classic",
            fileName = "稻香.mp3",
        ).copy(localUri = "content://media/audio/9", sourceId = LocalLibrary.LOCAL_SOURCE_ID)

        val repaired = LibraryRepository.repairLibrary(
            MusicLibrary(tracks = listOf(remote, local)),
        )

        assertEquals(1, repaired.tracks.size)
        val only = repaired.tracks.first()
        assertEquals("remote:1", only.id)
        assertEquals("01 - 稻香.flac", only.fileName)
        assertEquals("content://media/audio/9", only.localUri)
    }

    /**
     * 刷新线上源 / 重扫本机时都要做同一个比对，
     * 且命中后保留线上源的信息（id、文件名都用远端的），只把本地 URI 挂上去。
     */
    @Test
    fun mergeKeepsRemoteInfoWhenLocalMatches() {
        val remote = track(
            id = "remote:1",
            title = "稻香",
            artist = "周杰伦",
            album = "魔杰座",
            fileName = "01 - 稻香.flac",
        )
        val local = track(
            id = "local:9",
            title = "稻香",
            artist = "周杰伦",
            album = "魔杰座",
            fileName = "稻香.mp3",
        ).copy(localUri = "content://media/audio/9", sourceId = LocalLibrary.LOCAL_SOURCE_ID)

        val base = MusicLibrary(tracks = listOf(remote))
        val merged = LibraryRepository.mergeLocal(base, listOf(local))

        assertEquals(1, merged.tracks.size)
        val only = merged.tracks.first()
        assertEquals("remote:1", only.id)
        assertEquals("01 - 稻香.flac", only.fileName)
        assertEquals("content://media/audio/9", only.localUri)
    }
}
