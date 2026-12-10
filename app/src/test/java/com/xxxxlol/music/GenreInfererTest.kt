package com.xxxxlol.music

import com.xxxxlol.music.data.GenreInferer
import org.junit.Assert.assertEquals
import org.junit.Test

class GenreInfererTest {

    @Test
    fun `soundtrack albums are detected`() {
        assertEquals("原声带", GenreInferer.infer("THE FINALS (Original Soundtrack)", "Embark Studios", null))
        assertEquals("游戏音乐", GenreInferer.infer("Minecraft – Volume Alpha", "C418", null))
        assertEquals("游戏音乐", GenreInferer.infer("原神-佚落迁忘之岛", "HOYO-MiX", null))
    }

    @Test
    fun `classical albums are detected`() {
        assertEquals("古典", GenreInferer.infer("Strauss Gala", "André Rieu", "The Second Waltz.flac"))
        assertEquals("古典", GenreInferer.infer("Fun Classical Music for Kids! (Vol. 1)", "Berlin Symphonic Orchestra", null))
    }

    @Test
    fun `unknown stays null instead of guessing`() {
        assertEquals(null, GenreInferer.infer("?,", "未知歌手", "a.flac"))
        assertEquals(null, GenreInferer.infer("Unknown Album", "Unknown Artist", null))
    }

    @Test
    fun `artist name wins when album is ambiguous`() {
        assertEquals("嘻哈", GenreInferer.infer("Greatest Hits", "Black Eyed Peas", null))
    }

    @Test
    fun `title keywords in filename`() {
        assertEquals("电子", GenreInferer.infer("inhuman", "ISOxo", "ISOxo - inhuman (remix).flac"))
    }
}
