package com.xxxxlol.music.player

import android.graphics.Bitmap
import androidx.palette.graphics.Palette

/** 从封面提取主色，驱动播放页背景光晕（无封面时使用品牌色） */
object ArtworkPalette {
    data class Colors(val primary: Int, val secondary: Int, val accent: Int)

    private val cache = android.util.LruCache<String, Colors>(48)

    fun forTrack(trackId: String, bitmap: Bitmap?): Colors {
        cache.get(trackId)?.let { return it }
        if (bitmap == null) return fallback(trackId)
        val p = runCatching { Palette.from(bitmap).clearFilters().maximumColorCount(24).generate() }.getOrNull()
            ?: return fallback(trackId)
        val primary = p.getVibrantColor(p.getMutedColor(p.getDominantColor(0xFFE8613C.toInt())))
        val secondary = p.getDarkMutedColor(p.getMutedColor(0xFF6B4DE6.toInt()))
        val accent = p.getLightVibrantColor(p.getLightMutedColor(primary))
        val colors = Colors(primary, secondary, accent)
        cache.put(trackId, colors)
        return colors
    }

    /** 只查缓存，未命中则回退品牌色（不触盘、不解码，可在主线程调） */
    fun forTrackCached(trackId: String): Colors = cache.get(trackId) ?: fallback(trackId)

    /**
     * 后台线程专用：从封面文件解码小图并提取主色，结果写入缓存。
     * 采样解码到 128px，避免大图撑爆内存。
     */
    fun forTrackAndCache(trackId: String, artworkPath: String): Colors {
        cache.get(trackId)?.let { return it }
        val colors = runCatching {
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(artworkPath, opts)
            var sample = 1
            while (opts.outWidth / (sample * 2) >= 128) sample *= 2
            val real = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
            }
            val bmp = android.graphics.BitmapFactory.decodeFile(artworkPath, real)
            if (bmp == null) fallback(trackId) else forTrack(trackId, bmp).also { bmp.recycle() }
        }.getOrDefault(fallback(trackId))
        return colors
    }

    fun fallback(seed: String): Colors {        val h = ((seed.hashCode() % 360) + 360) % 360
        return Colors(hsl(hue = h.toFloat(), s = 0.55f, l = 0.45f), hsl(((h + 40) % 360).toFloat(), 0.6f, 0.30f), hsl(((h + 90) % 360).toFloat(), 0.5f, 0.60f))
    }

    private fun hsl(hue: Float, s: Float, l: Float): Int {
        val c = (1 - kotlin.math.abs(2 * l - 1)) * s
        val x = c * (1 - kotlin.math.abs((hue / 60f) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            hue < 60 -> Triple(c, x, 0f)
            hue < 120 -> Triple(x, c, 0f)
            hue < 180 -> Triple(0f, c, x)
            hue < 240 -> Triple(0f, x, c)
            hue < 300 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun f(v: Float) = ((v + m) * 255).toInt().coerceIn(0, 255)
        return android.graphics.Color.rgb(f(r), f(g), f(b))
    }
}
