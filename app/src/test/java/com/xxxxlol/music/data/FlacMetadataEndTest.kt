package com.xxxxlol.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * flacMetadataEnd 逻辑验证：用真实 FLAC 头结构构造字节流。
 *
 * 关键场景：YOASOBI《Biri-Biri》的 PICTURE 块长 4,945,432 字节，
 * 位于偏移 3,299 起，远超原先 1.5MB 的固定读取窗口。
 */
class FlacMetadataEndTest {

    private fun be24(v: Int) = byteArrayOf(
        ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    /** 构造一个 FLAC 头：STREAMINFO(34) + VORBIS_COMMENT(n) + PICTURE(len) */
    private fun buildFlac(
        pictureLen: Int,
        vorbisLen: Int = 3253,
        lastPicture: Boolean = true,
        truncateAt: Int? = null,
    ): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        // STREAMINFO，非最后一块：type=0, last=0
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x22))
        out.write(ByteArray(34))
        // VORBIS_COMMENT，非最后一块：type=4, last=0
        out.write(byteArrayOf(0x04))
        out.write(be24(vorbisLen))
        out.write(ByteArray(vorbisLen))
        // PICTURE：type=6，last 由参数控制
        out.write(if (lastPicture) 0x86 else 0x06)
        out.write(be24(pictureLen))
        out.write(ByteArray(pictureLen))
        val full = out.toByteArray()
        return if (truncateAt != null && truncateAt < full.size) full.copyOf(truncateAt) else full
    }

    private fun end(b: ByteArray): Long? {
        // 反射调用私有方法
        val m = LibraryRepository::class.java.getDeclaredMethod("flacMetadataEnd", ByteArray::class.java)
        m.isAccessible = true
        return m.invoke(LibraryRepository, b) as Long?
    }

    @Test
    fun `完整元数据返回真实结束位置`() {
        val b = buildFlac(pictureLen = 4945432)
        assertEquals(b.size.toLong(), end(b))
    }

    @Test
    fun `封面被截断时返回需要的总长度`() {
        // 只读前 1.5MB，此时 PICTURE 块远超范围
        val full = buildFlac(pictureLen = 4945432)
        val truncated = full.copyOf(1536 * 1024)
        val need = end(truncated)
        assertEquals(full.size.toLong(), need)
    }

    @Test
    fun `封面很小且完整则无需补读`() {
        val b = buildFlac(pictureLen = 40_000)
        assertEquals(b.size.toLong(), end(b))
    }

    @Test
    fun `非 FLAC 返回 null`() {
        val b = ByteArray(64) { 0x49 }
        assertNull(end(b))
    }

    @Test
    fun `头部不足返回 null`() {
        assertNull(end(ByteArray(3)))
    }
}
