package com.xxxxlol.music.player

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.Track

/**
 * Track → MediaItem 转换（统一入口，保证 UI、通知栏、后台服务看到的信息一致）。
 *
 * 播放源优先级：
 * 1. 本机音乐曲目 → 直接用 MediaStore 的 content://
 * 2. 远程曲目但已下载到 Music/wenlio/<末级目录>/ → 播本地，省流量
 * 3. 其余 → wdav:// 流式
 */
@UnstableApi
object MediaItemFactory {

    fun build(context: Context, track: Track, artOverride: Uri? = null): MediaItem {
        val art = artOverride ?: LibraryRepository.artworkFile(context, track.id)?.let(Uri::fromFile)
        val playbackUri = resolvePlaybackUri(context, track)
        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(playbackUri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setGenre(track.genre)
                    .apply {
                        track.year?.let { setReleaseYear(it) }
                        track.trackNo?.let { setTrackNumber(it) }
                        art?.let { setArtworkUri(it) }
                    }
                    .build()
            )
            .build()
    }

    /**
     * 决定实际播放地址。
     *
     * 原则：本地有文件就直接播本地，不间服务器、不做异步校验。
     * 全程只读内存索引：点在播放路径上的 ContentResolver 查询会把主线程拖慢
     * （队列 N 首 = 2N 次 IPC），所以本地文件索引由后台提前填好。
     */
    fun resolvePlaybackUri(context: Context, track: Track): Uri {
        track.localUri?.let { return Uri.parse(it) }
        // 1) 播放缓存（内存索引，O(1)）。
        // 先确认文件真的在：删除本地后索引可能短暂残留，
        // 直接返回 file:// 会让播放器报 Source error。
        PlayerHolder.usableCached(track.id)?.let { f ->
            if (f.exists() && f.length() > 0) return Uri.fromFile(f)
            // 索引失效：清掉，回退到远程 / 下载目录
            PlayerHolder.putCacheIndex(track.id, null)
        }
        // 2) 已下载到本机（内存索引，由 DownloadViewModel 后台刷新）
        PlayerHolder.downloadedLocalUri(track.id)?.let { return Uri.parse(it) }
        return Uri.parse("wdav://${track.id}")
    }

    fun isLocal(context: Context, track: Track): Boolean =
        track.localUri != null || PlayerHolder.downloadedLocalUri(track.id) != null
}
