package com.xxxxlol.music.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.xxxxlol.music.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 后台播放服务：MediaSessionService 保证切后台 / 锁屏 / 息屏后继续播放，
 * 接管通知栏媒体卡片、耳机线控、蓝牙、车机。
 *
 * 注意：Activity 用 startForegroundService 拉起本服务后，系统要求 5 秒内
 * 调用 startForeground()，否则直接报 ANR（"did not then call
 * Service.startForeground"）。所以 onCreate 里先挂一个「准备中」的低优先级通知。
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var ticker: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()

        // 通知渠道始终建好（Media3 的媒体通知会用这个渠道）
        createNotificationChannel()
        // 用 startForegroundService 拉起后，系统要求 5 秒内 startForeground。
        // 先挂一条安静的占位通知（无声音无横幅）；真正播放时 Media3 会替换成媒体卡片。
        runCatching {
            val placeholder = buildPlaceholderNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(IDLE_NOTIFICATION_ID, placeholder, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(IDLE_NOTIFICATION_ID, placeholder)
            }
        }

        // 2) 播放器与媒体会话
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    WebDavDataSourceFactory(
                        context = this,
                        settingsProvider = { PlayerHolder.settings },
                        pathResolver = { id -> PlayerHolder.locator(id)?.path },
                        httpClient = { com.xxxxlol.music.data.Network.httpClient },
                    )
                )
            )
            // 网络流式播放：给足够的缓冲与重试，避免网络卡顿被当成错误
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        /* minBufferMs = */ 30_000,
                        /* maxBufferMs = */ 120_000,
                        /* bufferForPlaybackMs = */ 2_500,
                        /* bufferForPlaybackAfterRebufferMs = */ 5_000,
                    )
                    .setBackBuffer(30_000, true)
                    .build()
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(30_000)
            .build()

        val session = MediaSession.Builder(this, player)
            .setSessionActivity(
                android.app.PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            .build()

        mediaSession = session
        PlayerHolder.attach(this, player, session)
        // 前后台切换：回前台恢复 ticker，进后台停掉
        PlayerHolder.onForegroundChanged = { foreground ->
            if (foreground && player.isPlaying) startTickerIfPlaying() else stopTicker()
        }

        // 用 Media3 默认的媒体通知（不能用空通知/不给通知：
        // 前台服务没有可见通知会被系统判定为异常而回收，后台播放就会中断）。
        // 做成「安静但合规」：低优先级渠道、无声无震、不弹横幅；
        // 用户可在系统设置里把这个渠道静音，但不要「关闭类别」。

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                PlaybackCacheManager.resetPlaythrough()
                // 先记切歌原因：PlayerHolder 要靠它判断「是不是自然播完 → 删上一首」
                PlayerHolder.onTransition(reason)
                // 播完一首后的队列处理（删已播 / 随机循环补位）一次性交给 PlayerHolder
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) PlayerHolder.onTrackAutoFinished()
                PlayerHolder.onMediaItemChanged(mediaItem)
                // 切歌后把这首存进播放缓存（后台进行，不影响当前播放）
                mediaItem?.mediaId?.let { id ->
                    PlayerHolder.library?.track(id)?.let { track ->
                        PlaybackCacheManager.cacheAfterPlay(applicationContext, track)
                    }
                }
                // 不要在这里 stopForeground：那会让服务丢失前台身份，
                // 后台播放随时可能被系统回收。
                // Media3 自己会把通知从占位换成当前曲目媒体卡片。
                scheduleIdleCheck()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                PlayerHolder.onPlaybackStateChanged(playbackState)
                scheduleIdleCheck()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                PlayerHolder.onIsPlayingChanged(isPlaying)
                if (isPlaying) {
                    idleGeneration++
                    startTickerIfPlaying()
                } else {
                    stopTicker()
                    scheduleIdleCheck()
                }
                // 播放/暂停是明确的用户意图，立刻落盘
                PlayerHolder.persistState(force = true)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    PlayerHolder.onSeek(newPosition.positionMs)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.e(
                    "WenlioPlayer",
                    "播放失败 code=${error.errorCodeName} uri=${player.currentMediaItem?.localConfiguration?.uri} " +
                        "msg=${error.message}",
                    error,
                )
                // 单曲失败时跳到下一首，避免整个队列卡死；但不要一直自动跳
                if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.pause()
            }
        })

        // 不再无脑 500ms 一直 tick：停播后没人看进度，空转只是在烧电。
        // 只在「播放中」才跑，暂停/停止立刻退出。
        // 按实际播放状态决定 ticker 要不要跑（不播就彻底不跑）
        if (player.isPlaying) startTickerIfPlaying() else scheduleIdleCheck()
    }

    // ───────── 停播自动收尾 ─────────
    // 以前服务一旦被 Activity 拉起就一直常驻前台：没在播也挂着通知、占着 CPU。
    // 现在停播超过 [IDLE_GRACE_MS] 就主动收起前台通知；再没人用它就结束服务。

    @Volatile private var idleGeneration = 0
    @Volatile private var frontEndGone = false

    private fun scheduleIdleCheck() {
        val gen = ++idleGeneration
        scope.launch {
            delay(IDLE_GRACE_MS)
            if (gen != idleGeneration) return@launch
            val p = mediaSession?.player ?: return@launch
            if (p.playWhenReady || p.isPlaying || p.playbackState == Player.STATE_BUFFERING) return@launch
            goIdle()
        }
    }

    /**
     * 停播收尾：停掉 ticker、交还唤醒锁、去掉前台通知。
     * 有队列时保留服务（控制器随时能发播放指令）；
     * 没队列且界面已经离开时直接结束服务。
     */
    private fun goIdle() {
        stopTicker()
        val p = mediaSession?.player
        // ExoPlayer 才能在运行时摘掉唤醒锁（Player 接口上没这个方法）
        runCatching { (p as? ExoPlayer)?.setWakeMode(C.WAKE_MODE_NONE) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        if ((p == null || p.mediaItemCount == 0) && (frontEndGone || p == null)) {
            stopSelf()
        }
    }

    /** 播放状态变化时同步给 PlayerHolder（ticker 开关、节流间隔都依赖它） */
    private fun startTickerIfPlaying() {
        stopTicker()
        val p = mediaSession?.player ?: return
        if (!p.isPlaying) return
        // 后台且没人在看进度：不跑服务端 ticker（切前台时 UI 会主动开起来）
        if (!PlayerHolder.isForeground()) return
        ticker = scope.launch {
            while (true) {
                PlayerHolder.onPeek()
                delay(500)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        frontEndGone = true
        // 从最近任务划掉 = 「应用彻底被杀」的常见路径：先把进度写死
        PlayerHolder.persistStateBlocking()
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            PlayerHolder.onPlaybackStateChanged(Player.STATE_IDLE)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        ticker?.cancel()
        PlayerHolder.onForegroundChanged = null
        // 服务要走了：异步写可能来不及，同步落盘
        PlayerHolder.persistStateBlocking()
        scope.cancel()
        PlayerHolder.detach()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "播放",
            // LOW：不弹横幅、不发声，但确实存在；
            // 不能用 NONE（等于禁掉渠道，前台服务没有通知会被系统回收）
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持音乐在后台播放"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            // 锁屏上不展示详细信息
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildPlaceholderNotification(): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("叙乐")
            .setContentText("准备中")
            .setOngoing(true)
            .setShowWhen(false)
            // API 26+ 优先级由 NotificationChannel 决定（见 buildChannel），这里不再重复设置
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()

    companion object {
        private const val CHANNEL_ID = "wenlio_playback"
        private const val IDLE_NOTIFICATION_ID = 41
        /** 停播后多久算「真的闲置了」；暂停一下就重建 session 太浪费，给 30 秒 */
        private const val IDLE_GRACE_MS = 30_000L
    }
}
