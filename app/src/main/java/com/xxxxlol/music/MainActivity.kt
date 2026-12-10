package com.xxxxlol.music

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.xxxxlol.music.player.PlaybackService
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.WenlioApp
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * 调试入口：adb shell am broadcast -a com.xxxxlol.music.DEBUG_PLAY --es index 0
     * 用于无人值守验证播放链路（模拟器上 uiautomator 不可靠）。
     */
    private val debugReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val index = intent.getStringExtra("index")?.toIntOrNull() ?: 0
            val trackId = intent.getStringExtra("id")
            val titlePart = intent.getStringExtra("title")
            // --es longest 1：直接播标题最长的那首（用于验证跑马灯）
            val playLongest = intent.getStringExtra("longest") == "1"
            lifecycleScope.launch {
                val lib = PlayerHolder.library ?: return@launch
                val list = when {
                    titlePart != null -> lib.tracks.filter { it.title.contains(titlePart, ignoreCase = true) }
                    trackId != null -> lib.track(trackId)?.let { listOf(it) } ?: emptyList()
                    playLongest -> listOfNotNull(lib.tracks.maxByOrNull { it.title.length })
                    else -> lib.tracks
                }
                if (list.isEmpty()) return@launch
                PlayerHolder.connect(this@MainActivity)
                PlayerHolder.playQueue(list, index.coerceIn(0, list.lastIndex), "debug")
                android.util.Log.i(
                    "WenlioPlayer",
                    "debug play index=$index track=${list.getOrNull(index)?.title} uri=${list.getOrNull(index)?.localUri ?: "wdav"}",
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermission()
        // 不在这里拉起前台服务：以前一开 App 就把播放服务挂成常驻前台，
        // 即使一首歌都没播也占着前台通知 + CPU。现在等服务真正被连上
        // （点播放/打开播放页时才 connect）再由 MediaSessionService 自己转前台。
        registerDebugReceiver()

        // 前后台切换：决定 ticker 跑不跑、播放器要不要继续持唤醒锁
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                PlayerHolder.setForeground(true)
                // 前台才允许整首补缓存：后台只留一条播放流，省流量也省电
                com.xxxxlol.music.player.PlaybackCacheManager.backgroundDownloadsAllowed = true
            }

            override fun onStop(owner: LifecycleOwner) {
                PlayerHolder.setForeground(false)
                com.xxxxlol.music.player.PlaybackCacheManager.backgroundDownloadsAllowed = false
                // 进后台就落一次盘：之后随时可能被系统杀掉，来不及再保存
                PlayerHolder.persistState(force = true)
            }
        })

        setContent {
            WenlioTheme {
                Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
                    WenlioApp()
                }
            }
        }
    }

    private fun registerDebugReceiver() {
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(debugReceiver, IntentFilter("com.xxxxlol.music.DEBUG_PLAY"), Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(debugReceiver, IntentFilter("com.xxxxlol.music.DEBUG_PLAY"))
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(debugReceiver) }
        super.onDestroy()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    /** 由 UI 侧按需调用：只有真的要放歌时才拉前台服务 */
    private fun startPlaybackService() {
        runCatching {
            // 用 startForegroundService：Media3 会在 onCreate 里立即转前台（带安静通知），
            // 这是保证后台播放不被系统回收的标准做法。
            startForegroundService(Intent(this, PlaybackService::class.java))
        }
    }
}
