package com.xxxxlol.music.player

import android.content.Context
import com.xxxxlol.music.data.AudioCache
import com.xxxxlol.music.data.Network
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 播放缓存的调度：在播放队列构建前把「哪些歌可以直接用缓存」算好，
 * 写入 [PlayerHolder] 的内存索引；数据源在解析 URI 时同步读取即可。
 */
object PlaybackCacheManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /**
     * 「现在能不能在后台整首下载缓存」的闸门。
     *
     * 为什么需要：播一首歌会同时开两条网络流 —— 一条 ExoPlayer 边下边播（Range），
     * 一条 [cacheAfterPlay] 从头发起完整 GET 把整首再拉一遍存本地。
     * 前者已经拿到了全部字节，第二条纯属重复下载：Wi-Fi/4G 射频持续满载、
     * 解码 CPU 之外又加一路 64KB 缓冲区写入 —— 后台播歌时耗电的大头就在这。
     */
    @Volatile var backgroundDownloadsAllowed: Boolean = true

    /** 播放过程中已经拿到过的字节数（由数据源在播放时上报） */
    @Volatile var playthroughBytes: Long = 0L

    /** 切换曲目时重置读数 */
    fun resetPlaythrough() { playthroughBytes = 0L }

    fun addPlaythrough(n: Int) { if (n > 0) playthroughBytes += n }

    /**
     * 批量预热：对即将播放的曲目并发校验缓存。
     * 只做校验（HEAD），不下载，所以很快。
     */
    fun warmUp(context: Context, tracks: List<com.xxxxlol.music.data.Track>, limit: Int = 30) {
        val candidates = tracks.filter { it.localUri == null }.take(limit)
        if (candidates.isEmpty()) return
        candidates.forEach { track ->
            if (inFlight.putIfAbsent(track.id, true) != null) return@forEach
            scope.launch {
                try {
                    val locator = PlayerHolder.locator(track.id)
                    val file = AudioCache.usableCachedFile(context, track, locator, Network.downloadClient)
                    PlayerHolder.putCacheIndex(track.id, file)
                } finally {
                    inFlight.remove(track.id)
                }
            }
        }
    }

    /**
     * 播放开始后，把还没有缓存的曲目存一份到本地（后台，不阻塞播放）。
     */
    fun cacheAfterPlay(context: Context, track: com.xxxxlol.music.data.Track) {
        if (track.localUri != null) return
        // 已经下载到 Music/wenlio 的歌直接播本地文件，没必要再缓存一份：
        // 之前只挡了 localUri / 播放缓存，下载过的线上曲目 localUri 仍为 null，
        // 于是每播一首已下载的歌都会把整首发重新下到 cacheDir，白耗流量和存储。
        if (PlayerHolder.downloadedLocalUri(track.id) != null) return
        if (AudioCache.find(context, track.id) != null) return
        // 后台播歌时不允许整首补拉：重复流量 + 持续射频唤醒，非常费电。
        // 前台时 ExoPlayer 已在下行，补缓存也只是一条额外连接；两种都只在
        // 用户可见（或明确允许）时才做。
        if (!backgroundDownloadsAllowed) {
            android.util.Log.i(
                "WenlioPlayer",
                "skip background cache id=${track.id} (playthrough=${playthroughBytes / 1024}KB)",
            )
            return
        }
        if (inFlight.putIfAbsent("save:${track.id}", true) != null) return
        scope.launch {
            try {
                // 索引可能尚未建立：再用 MediaStore 确认一次，已下载就不重复缓存
                if (PlayerHolder.downloadedLocalUri(track.id) == null &&
                    com.xxxxlol.music.data.DownloadManager.isDownloaded(context, track)
                ) {
                    com.xxxxlol.music.data.DownloadManager.localUriFor(context, track)?.let {
                        PlayerHolder.putLocalUri(track.id, it.toString())
                    }
                    return@launch
                }
                val locator = PlayerHolder.locator(track.id)
                val file = AudioCache.save(context, track, locator, Network.downloadClient)
                if (file != null) {
                    PlayerHolder.putCacheIndex(track.id, file)
                    android.util.Log.i("WenlioPlayer", "cached id=${track.id} size=${file.length() / 1024}KB")
                    // 通知 UI 刷新对勾（缓存也算本地已有）
                    _cacheEvents.emit(track.id)
                }
            } catch (e: Exception) {
                android.util.Log.w("WenlioPlayer", "缓存失败 id=${track.id}: ${e.message}")
            } finally {
                inFlight.remove("save:${track.id}")
            }
        }
    }

    /** 缓存完成事件（曲目 id）：UI 订阅后刷新对勾 */
    private val _cacheEvents = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 64)
    val cacheEvents: kotlinx.coroutines.flow.SharedFlow<String> = _cacheEvents

}
