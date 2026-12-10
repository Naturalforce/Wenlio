package com.xxxxlol.music.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 封面加载器：
 * - 磁盘缓存（JPEG，小尺寸）
 * - 内存 LruCache
 * - 失败时按路径做负缓存，避免重复请求拖慢列表
 */
object ArtworkLoader {

    private val memory = object : android.util.LruCache<String, Bitmap>(64) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failed = ConcurrentHashMap.newKeySet<String>()

    fun cached(trackId: String): Bitmap? = memory.get(trackId)

    fun artFile(context: android.content.Context, trackId: String) = LibraryRepository.artworkFile(context, trackId)

    /** 同步加载（务必在 IO 线程调用） */
    fun load(
        context: android.content.Context,
        track: Track,
        client: OkHttpClient,
        targetSize: Int = 512,
    ): Bitmap? {
        memory.get(track.id)?.let { return it }
        // 1. 已有封面文件
        LibraryRepository.artworkFile(context, track.id)?.let { file ->
            decodeBounded(file.readBytes(), targetSize)?.let { bmp ->
                memory.put(track.id, bmp)
                return bmp
            }
        }
        if (!track.hasArtwork || track.id in failed) return null
        // 2. 从 WebDAV 头部拉取内嵌封面
        val settings = WebDavSettings.load(context)
        if (!settings.isConfigured) return null
        val dav = try { WebDavClient(settings, client) } catch (_: Exception) { failed.add(track.id); return null }
        val bytes = try {
            val req = dav.authRequest(dav.urlFor(track.path)).header("Range", "bytes=0-1572864").build()
            client.newCall(req).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
        } catch (_: Exception) {
            null
        }
        if (bytes == null) { failed.add(track.id); return null }
        val pic = ArtworkExtractor.extract(bytes, track.fileName.substringAfterLast('.', ""))
        if (pic == null) { failed.add(track.id); return null }
        // 3. 缩放后写入磁盘
        val bmp = decodeBounded(pic.bytes, targetSize) ?: run { failed.add(track.id); return null }
        runCatching {
            val dir = context.cacheDir.resolve("artwork").apply { mkdirs() }
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            dir.resolve("${track.id}.jpg").writeBytes(out.toByteArray())
        }
        memory.put(track.id, bmp)
        return bmp
    }

    fun put(trackId: String, bmp: Bitmap) { memory.put(trackId, bmp) }

    private fun decodeBounded(bytes: ByteArray, max: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeStream(ByteArrayInputStream(bytes), null, opts)
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (opts.outWidth / (sample * 2) >= max) sample *= 2
        val real = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeStream(ByteArrayInputStream(bytes), null, real)
    }

    fun idHash(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun clearMemory() { memory.evictAll(); failed.clear() }
}

/** 根据曲目信息推测封面主色，用于沉浸式背景（无封面时也要好看） */
object PaletteHint {
    fun colorsFor(seed: String): List<Int> {
        val h = seed.hashCode()
        val hue = ((h % 360) + 360) % 360
        fun hsl(h: Float, s: Float, l: Float): Int {
            val c = (1 - kotlin.math.abs(2 * l - 1)) * s
            val x = c * (1 - kotlin.math.abs((h / 60f) % 2 - 1))
            val m = l - c / 2
            val (r, g, b) = when {
                h < 60 -> Triple(c, x, 0f)
                h < 120 -> Triple(x, c, 0f)
                h < 180 -> Triple(0f, c, x)
                h < 240 -> Triple(0f, x, c)
                h < 300 -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            return android.graphics.Color.rgb(((r + m) * 255).toInt(), ((g + m) * 255).toInt(), ((b + m) * 255).toInt())
        }
        return listOf(hsl(hue.toFloat(), 0.55f, 0.42f), hsl(((hue + 48) % 360).toFloat(), 0.5f, 0.28f))
    }
}
