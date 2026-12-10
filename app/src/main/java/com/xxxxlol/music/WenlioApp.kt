package com.xxxxlol.music

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WenlioApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // 图片内存缓存默认按进程堆的百分比分配，`largeHeap=true` 时上限会跟着变大。
        // 封面图每张 54~300dp 就够用，没必要把几十 MB 常驻在堆里：
        // 固定一个上限，超出的靠磁盘缓存重新解码，内存更稳。
        initImageCache()

        // 只做主线程必须做的事：初始化数据库句柄、读偏好设置。
        // 曲库加载（SQLite 全表 + 建对象）放到后台，主线程不阻塞：
        // 之前这里 runBlocking 加载曲库，冷启动会被拖住几百毫秒到数秒。
        com.xxxxlol.music.data.SQLiteSessionHolder.init(this)

        val settings = com.xxxxlol.music.data.WebDavSettings.load(this)
        com.xxxxlol.music.player.PlayerHolder.settings = settings
        com.xxxxlol.music.player.PlayerHolder.appContext = this

        appScope.launch {
            val lib = runCatching {
                com.xxxxlol.music.data.LibraryRepository.loadCacheAsync(this@WenlioApp)
            }.getOrNull()
            if (lib != null) {
                com.xxxxlol.music.player.PlayerHolder.library = lib
                // 曲库就绪后立刻建本地文件索引（缓存目录 + 已下载），
                // 这样用户第一次点歌时就能直接命中本地文件，不用等主线程扫目录
                runCatching {
                    com.xxxxlol.music.player.PlayerHolder.fillCacheIndexFromDisk(this@WenlioApp, lib.tracks)
                }
                // 通知已经起来的 UI 重新同步一次（启动过程与 UI 组装是并行的）
                com.xxxxlol.music.player.PlayerHolder.notifyLibraryLoaded()
            }
        }
    }

    companion object {
        /** 应用级后台作用域：不随 Activity 销毁而取消 */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)


        fun initImageCache() {
            runCatching {
                coil3.SingletonImageLoader.setSafe { app ->
                    coil3.ImageLoader.Builder(app)
                        .memoryCache {
                            coil3.memory.MemoryCache.Builder()
                                .maxSizeBytes(64L * 1024 * 1024)
                                .build()
                        }
                        .build()
                }
            }
        }
    }
}
