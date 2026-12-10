package com.xxxxlol.music.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/**
 * 播放缓存：把播放过的远程音频留一份在本地，下次直接播本地文件。
 *
 * 校验策略（轻量）：
 * 1. 扫描时已记录 size + lastModified，播放前对远程发一次 HEAD 比对；
 * 2. 一致 → 直接播缓存；不一致或 HEAD 失败 → 播远程，同时后台重新缓存；
 * 3. 缓存目录设总大小上限（默认 2GB），超出按最久未播放淘汰。
 *
 * 只缓存音频本体，封面早就单独缓存在 cacheDir/artwork。
 */
object AudioCache {

    private const val DIR = "audio"
    /** 缓存上限，2GB */
    private const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    /** 单文件上限，超过不缓存（避免把内存/存储爆掉） */
    private const val MAX_FILE_BYTES = 300L * 1024 * 1024

    fun dir(context: Context): File = File(context.cacheDir, DIR).apply { mkdirs() }

    fun fileFor(context: Context, trackId: String, ext: String): File =
        File(dir(context), "$trackId.$ext")

    /** 查找已缓存的音频文件（不校验）
     *
     * 必须先排除 `.part`：缓存正在下载时写的就是 `<trackId>.<ext>.part`，
     * 名字同样以 "<trackId>." 开头。之前把它当成完整缓存，
     * 下载时直接复制过去，得到的就是一首未下载完的半成品。
     */
    fun find(context: Context, trackId: String): File? {
        val d = dir(context)
        return d.listFiles()?.firstOrNull {
            it.name.startsWith("$trackId.") &&
                !it.name.endsWith(".part") &&
                it.length() > 0
        }
    }

    /**
     * 决定播放地址：只要本地有缓存文件就直接用，不再向服务器发 HEAD 校对。
     *
     * 远程文件变化由下载流程负责（真正重新下载时才比对 size/Last-Modified），
     * 播放路径上避免任何网络往返，点击即出声。
     */
    suspend fun usableCachedFile(
        context: Context,
        track: Track,
        locator: TrackLocator?,
        client: OkHttpClient,
    ): File? = withContext(Dispatchers.IO) {
        val file = find(context, track.id) ?: return@withContext null
        // 只做一次本地完整性检查：大小与扫描记录不符说明文件被截断，删掉重下
        if (locator != null && track.remoteSize > 0 && file.length() != track.remoteSize) {
            file.delete()
            return@withContext null
        }
        file
    }

    /**
     * 播放后缓存文件。调用方传已下载完的内容或流。
     */
    suspend fun save(
        context: Context,
        track: Track,
        locator: TrackLocator?,
        client: OkHttpClient,
    ): File? = withContext(Dispatchers.IO) {
        if (track.localUri != null) return@withContext null // 本机音乐不用缓存
        val loc = locator ?: return@withContext null
        if (track.remoteSize > MAX_FILE_BYTES) return@withContext null
        // 已有缓存：大小与扫描记录一致才算数；不一致说明上次下到一半/被截断，删掉重下。
        // 注意 find 已排除 .part，这里主要防「rename 后仍不完整」的残党。
        val existing = find(context, track.id)
        if (existing != null) {
            if (track.remoteSize <= 0 || existing.length() == track.remoteSize) {
                return@withContext existing
            }
            runCatching { existing.delete() }
        }

        val ext = track.fileName.substringAfterLast('.', "").lowercase().ifEmpty { "bin" }
        val target = fileFor(context, track.id, ext)
        val tmp = File(target.parentFile, "${target.name}.part")

        var expected = track.remoteSize
        val ok = runCatching {
            val dav = WebDavClient(loc.toSettings().copy(rootPath = ""), client)
            val fullPath = listOf(locator.rootPath.trim().trim('/'), locator.path.trim().trim('/'))
                .filter { it.isNotEmpty() }.joinToString("/")
            val request = dav.authRequest(dav.urlFor(fullPath)).build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val body = resp.body ?: return@runCatching false
                if (body.contentLength() > MAX_FILE_BYTES) return@runCatching false
                if (body.contentLength() > 0) expected = body.contentLength()
                tmp.outputStream().use { out -> body.byteStream().copyTo(out, 64 * 1024) }
                true
            }
        }.getOrDefault(false)

        // 完整性校验：明确知道大小却不一致 → 文件是残缺的，绝不能留下冒充缓存
        if (ok && expected > 0 && tmp.length() != expected) {
            android.util.Log.w(
                "WenlioPlayer",
                "缓存不完整 id=${track.id} got=${tmp.length()} expected=$expected",
            )
            tmp.delete()
            return@withContext null
        }
        if (!ok || tmp.length() <= 0) {
            tmp.delete()
            return@withContext null
        }
        if (target.exists()) target.delete()
        // renameTo 在跨卷/文件被占用时会静默返回 false，留下只有 .part 没有正品的状态：
        // 下次 find() 找不到 → 判定没缓存 → 又下一遍。这里先重试，失败再退化为复制。
        val renamed = tmp.renameTo(target) || runCatching {
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            target.exists() && target.length() > 0
        }.getOrDefault(false)
        if (!renamed) {
            tmp.delete()
            return@withContext null
        }
        evictIfNeeded(context)
        target
    }

    /** 超出总量时，按最后修改时间从旧到新删 */
    private fun evictIfNeeded(context: Context) {
        val files = dir(context).listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_BYTES) return
        files.sortedBy { it.lastModified() }.forEach { f ->
            if (total <= MAX_BYTES) return@forEach
            total -= f.length()
            f.delete()
        }
    }

    fun clear(context: Context) {
        // 保留当前正在播放的曲目缓存：直接删文件会让播放中断 / 报错
        val playingId = com.xxxxlol.music.player.PlayerHolder.nowPlaying.value.track?.id
        val d = dir(context)
        d.listFiles()?.forEach { f ->
            if (playingId != null && f.name.startsWith("$playingId.")) return@forEach
            runCatching { f.delete() }
        }
        // 清掉播放器里的缓存索引，但保留正在播放那一首
        val keep = playingId?.let { id ->
            d.listFiles()?.firstOrNull { it.name.startsWith("$id.") }
        }
        com.xxxxlol.music.player.PlayerHolder.clearCacheIndexKeeping(keep, playingId)
    }

    fun cachedSize(context: Context): Long =
        dir(context).listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
}
