package com.xxxxlol.music.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionToken
import com.xxxxlol.music.data.AudioCache
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.data.WebDavSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 播放器单例桥：UI 通过 MediaController 控制后台服务里的 ExoPlayer，
 * 服务负责解码、通知栏、锁屏、耳机线控；UI 只订阅状态。
 */
@UnstableApi
object PlayerHolder {

    data class NowPlaying(
        val track: Track? = null,
        val isPlaying: Boolean = false,
        val playbackState: Int = Player.STATE_IDLE,
        val hasNext: Boolean = false,
        val hasPrevious: Boolean = false,
    )

    @Volatile var library: MusicLibrary? = null
    @Volatile var settings: WebDavSettings = WebDavSettings()
    @Volatile var appContext: Context? = null

    /** 曲库后台加载完成的信号：UI 订阅后重新同步一次，不用轮询 */
    private val _libraryLoaded = MutableStateFlow(0L)
    val libraryLoaded: StateFlow<Long> = _libraryLoaded

    fun notifyLibraryLoaded() {
        _libraryLoaded.value = System.currentTimeMillis()
    }

    /** 解析任意曲目的连接信息（多音源下每条曲目可能来自不同服务器/账号） */
    fun locator(trackId: String): com.xxxxlol.music.data.TrackLocator? = library?.locator(trackId)

    /** 已校验可用的播放缓存（同步读取内存缓存，不阻塞） */
    fun usableCached(trackId: String): java.io.File? = cacheIndex[trackId]

    /** 由后台提前算好并写入的缓存索引 */
    private val cacheIndex = java.util.concurrent.ConcurrentHashMap<String, java.io.File>()

    /** 已下载到本机的曲目 id（内存镜像，避免点播路径同步查 MediaStore） */
    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds

    /**
     * 仅缓存的曲目 id（不包含已真正下载的）。
     * 列表对勾用橙色表示它，与已下载区分。
     */
    private val _cachedOnlyIds = MutableStateFlow<Set<String>>(emptySet())
    val cachedOnlyIds: StateFlow<Set<String>> = _cachedOnlyIds

    fun setCachedOnlyIds(ids: Set<String>) { _cachedOnlyIds.value = ids }

    /** 播放器侧后台作用域（建索引、扫目录等 IO，不阻塞主线程） */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** trackId → 本地 content:// URI。后台扫描填充，点播时 O(1) 读取，避免主线程 IPC */
    private val localUriIndex = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun downloadedLocalUri(trackId: String): String? = localUriIndex[trackId]

    /** 后台填好本地 URI 索引（由 DownloadViewModel 在曲库变化/下载完成时调用） */
    fun putLocalUri(trackId: String, uri: String?) {
        if (uri == null) localUriIndex.remove(trackId) else localUriIndex[trackId] = uri
    }

    fun setDownloadedIds(ids: Set<String>) { _downloadedIds.value = ids }
    fun putCacheIndex(trackId: String, file: java.io.File?) {
        if (file == null) cacheIndex.remove(trackId) else cacheIndex[trackId] = file
    }

    /** 清空播放缓存时调用：让后续点播不再误用已删文件；可保留一首 */
    fun clearCacheIndex() {
        cacheIndex.clear()
    }

    fun clearCacheIndexKeeping(file: java.io.File?, trackId: String?) {
        cacheIndex.clear()
        if (file != null && trackId != null) cacheIndex[trackId] = file
    }

    private var controller: MediaController? = null
    private var uiScope: CoroutineScope? = null
    private var tickJob: Job? = null

    /**
     * UI 是否处于前台可见状态（由 MainActivity 喂）。
     *
     * 省电关键：以前 connect() 一接上就无限 250ms 刷 tick + 服务端 500ms 刷 tick，
     * 哪怕停播后把应用切到后台也一直跑 —— CPU 常驻唤醒、屏幕外不停重组，
     * 电就这么漏掉了。现在两处 tick 都只在前台且确实需要（播放中 / 有可见进度）时才跑。
     */
    @Volatile private var uiForeground: Boolean = false

    /** 服务侧订阅前后台切换：回到前台要恢复服务端 ticker，进后台要停掉 */
    @Volatile var onForegroundChanged: ((Boolean) -> Unit)? = null

    /** 停播后进度条没必要逐帧更新，只需要极少量的兜底刷新 */
    private fun tickIntervalMs(): Long = if (_nowPlaying.value.isPlaying) 250L else 1000L

    private val _nowPlaying = MutableStateFlow(NowPlaying())
    val nowPlaying: StateFlow<NowPlaying> = _nowPlaying

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue

    private val _queueName = MutableStateFlow("")
    val queueName: StateFlow<String> = _queueName

    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick

    private val _seekEvents = MutableSharedFlow<Long>(extraBufferCapacity = 8)
    val seekEvents: SharedFlow<Long> = _seekEvents

    /** 随机 / 循环等开关状态：单独用一个可观察流，保证 UI 同步 */
    data class PlayerModes(val shuffle: Boolean = false, val repeat: Int = Player.REPEAT_MODE_OFF)

    private val _modes = MutableStateFlow(PlayerModes())
    val modes: StateFlow<PlayerModes> = _modes

    // ───────── 服务侧回调 ─────────

    fun attach(context: Context, player: ExoPlayer, session: MediaSession) {
        appContext = context.applicationContext
    }

    fun detach() {
        _nowPlaying.value = NowPlaying()
    }

    fun onMediaItemChanged(item: androidx.media3.common.MediaItem?) {
        val id = item?.mediaId ?: return
        _nowPlaying.value = _nowPlaying.value.copy(track = library?.track(id))

        // 「播一首删一首」：切到新曲目后，把已播过的条目都从队列里摘掉。
        // 顺序播放和随机播放都要这样做 —— 播放列表只留「当前 + 未播」。
        // 用 reason 区分自然播放完成（AUTO）和用户点某一行（SEEK / INDEX），
        // 后者是明确指定，不删。
        if (lastTransitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            dropEverythingBeforeCurrent()
        }
        // 切歌后随机顺序已经消耗了一首，立刻落盘（顺序本身就是状态）
        persistState(force = true)
        // 切歌会换唤醒锁状态/进度刷新节奏，确保后台时不空转
        if (!uiForeground) onPausedForBackground()
    }

    // ───────── 自管随机队列（不依赖 ExoPlayer 的 shuffle） ─────────

    /**
     * 随机播放由我们自己维护顺序：
     * 1. 点「随机播放」时把曲目列表整个打乱，作为播放器的真实队列；
     * 2. 播完一首就从队列里删掉（[drainMode]），所以「上一首/下一首」永远可用，
     *    不会出现 ExoPlayer shuffle 里 hasNextMediaItem 判定和实际不符的情况；
     * 3. 顺序和当前位置一起存盘，下次启动原样恢复。
     *
     * 注意：顺序播放同样会在自然播完后把已播条目移出队列，
     * 这里保留字段只为了「追加歌曲时清掉历史」和落盘兼容。
     */
    @Volatile private var drainMode = false
    @Volatile private var lastTransitionReason = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED

    /** 播放页的随机开关。首页「随机播放全部」是一次性洗牌，不改这个开关 */
    @Volatile private var _shuffleOn = false

    /** 首页「全部歌曲」的排序规则（和 HomeScreen 一致），用于关闭随机/列表循环时还原队列 */
    @Volatile var homeSortProvider: (() -> List<Track>)? = null

    /**
     * 当前播放列表的完整来源（全部歌曲 / 某个专辑 / 某位艺人 / 某个流派…）。
     *
     * 随机、列表循环、切换随机开关都只在「这一个来源」里取歌：
     * 从专辑点歌就只在这个专辑里随机/循环，不会把整库塞进来。
     */
    @Volatile private var queueSource: List<Track> = emptyList()

    /** 当前来源列表；尚未记录时退回首页顺序/整库 */
    private fun sourceTracks(): List<Track> =
        queueSource.ifEmpty { homeSortProvider?.invoke() ?: library?.tracks?.toList() ?: emptyList() }

    /** 服务回调：记下切歌原因，供 onMediaItemChanged 判断要不要删上一首 */
    fun onTransition(reason: Int) {
        lastTransitionReason = reason
    }

    /**
     * 把当前曲目之前的所有条目全部删掉。
     *
     * 用户要的是「播放队列第一条就是正在播的这首」，之前的不要显示。
     * removeMediaItem 删掉当前索引之前的条目时，ExoPlayer 会同步把
     * currentMediaItemIndex 往前挪，当前曲目不会被打断。
     */
    private fun dropEverythingBeforeCurrent() {
        val ctrl = controller ?: return
        val current = ctrl.currentMediaItemIndex
        if (current <= 0) return
        runCatching { ctrl.removeMediaItems(0, current) }
        syncNow(ctrl)
    }

    /**
     * 让「正在播的那首」成为队列第一条。
     *
     * 不只是删历史，还要兜住播放器自身的行为：个别情况下（最近任务恢复、
     * 时间线重排）当前索引未必落在 0，这里显式把它挪到队首，
     * 保证用户打开播放队列看到的第一条就是当前播放曲目。
     */
    private fun makeCurrentFirst() {
        val ctrl = controller ?: return
        val current = ctrl.currentMediaItemIndex
        if (current < 0 || ctrl.mediaItemCount == 0) return
        if (current > 0) runCatching { ctrl.removeMediaItems(0, current) }
        // 理论上删完索引已归零；再移一次兜底，代价可忽略
        if (ctrl.currentMediaItemIndex != 0) {
            runCatching { ctrl.moveMediaItem(ctrl.currentMediaItemIndex, 0) }
        }
        syncNow(ctrl)
    }

    /** 当前曲目播完后如何处理队列（随机/循环的各种组合都收在这里） */
    fun onTrackAutoFinished() {
        val ctrl = controller ?: return
        val repeat = ctrl.repeatMode
        val shuffle = _shuffleOn

        // 循环方式：单曲循环由播放器自己处理（REPEAT_MODE_ONE 会重播，不切歌）
        when {
            // ④ 随机 + 列表循环：下一首/上一首完全随机（不能是当前这首）
            shuffle && repeat == Player.REPEAT_MODE_ALL -> {
                playRandomOtherFromLibrary()
                return
            }
            // ① 随机（不循环）：播一首从队列删一首，队列空了就停
            shuffle -> {
                // 队列第一条永远是「正在播的这首」：它前面的（含刚播完的）全删
                makeCurrentFirst()
                return
            }
            // ③ 不随机 + 列表循环：放完最后一首后，把当前来源（整库/专辑/艺人/流派）
            //    按原顺序接回队列继续播
            repeat == Player.REPEAT_MODE_ALL -> {
                if (ctrl.currentMediaItemIndex >= ctrl.mediaItemCount - 1) {
                    appendSourceAndContinue()
                    makeCurrentFirst()
                }
            }
            // 默认：顺序播放，播完停
        }
    }

    /** 把「当前来源」按原顺序追加到队列尾部，并播下一首（仅顺序+列表循环） */
    private fun appendSourceAndContinue() {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        val all = sourceTracks()
        if (all.isEmpty()) return
        val items = all.map { MediaItemFactory.build(ctx, it) }
        runCatching { ctrl.addMediaItems(items) }
        runCatching { ctrl.seekToNextMediaItem() }
        runCatching { ctrl.play() }
        syncNow(ctrl)
    }

    /**
     * ④ 随机 + 列表循环：从**当前来源**（整库/专辑/艺人/流派）随机挑一首（且不是当前这首）来播。
     *
     * 这里不能依赖队列：队列可能已经被删得只剩当前这一首，
     * 只能在队列内部挑的话就永远挑不出下一首，播放直接卡住。
     * 做法是显式 setMediaItems（只有这一首），播放器层面也永远不会「没得播」。
     */
    private fun playRandomOtherFromLibrary() {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        val currentId = ctrl.currentMediaItem?.mediaId
        val all = sourceTracks()
        val pool = all.filter { it.id != currentId }
        val next = pool.randomOrNull() ?: return

        // 队列变成只有这一首：界面看到的「播放队列」= 正在播的这首
        runCatching { ctrl.setMediaItems(listOf(MediaItemFactory.build(ctx, next)), 0, 0L) }
        runCatching { ctrl.prepare() }
        runCatching { ctrl.play() }
        // 队列由程序独占：只有当前这首
        _queueOwnedByApp = true
        _queue.value = listOf(next)
        syncNow(ctrl)
    }

    /**
     * 进入后台时的收尾：停 ticker、停「停播 1s 兜底刷新」。
     * 播放继续，但界面看不到进度，刷新 t 值只会唤醒主线程。
     */
    private fun onPausedForBackground() {
        tickJob?.cancel()
        tickJob = null
    }

    fun onPlaybackStateChanged(state: Int) {
        _nowPlaying.value = _nowPlaying.value.copy(playbackState = state)
    }

    fun onIsPlayingChanged(playing: Boolean) {
        _nowPlaying.value = _nowPlaying.value.copy(isPlaying = playing)
    }

    fun onSeek(positionMs: Long) {
        _seekEvents.tryEmit(positionMs)
        onPeek()
    }

    /** 服务定时调用：驱动 UI 进度条 */
    fun onPeek() {
        // 后台不推：没人看进度，唤醒主线程纯属浪费电
        if (!uiForeground) return
        _tick.value = System.nanoTime()
    }

    // ───────── UI 侧 ─────────

    suspend fun connect(context: Context): MediaController? {
        return connect(context, startService = true)
    }

    /**
     * 连接后台播放服务。
     *
     * [startService] = true 时会先 startForegroundService —— 只有真的要播放时才该这么做；
     * App 启动时仅仅为了读「上次播到哪」而 connect，应当传 false，
     * 否则一开 App 就常驻一个前台服务（这正是后台耗电的主要来源之一）。
     */
    suspend fun connect(context: Context, startService: Boolean): MediaController? {
        appContext = context.applicationContext
        val existing = controller
        if (existing != null) {
            syncNow(existing)
            return existing
        }
        if (startService) startServiceIfNeeded(context)
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        val ctrl = suspendCancellableCoroutine<MediaController?> { cont ->
            future.addListener({
                val result = runCatching { future.get() }.getOrNull()
                cont.resumeWith(Result.success(result))
            }, { runnable -> android.os.Handler(android.os.Looper.getMainLooper()).post(runnable) })
        } ?: return null

        controller = ctrl
        ctrl.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = syncNow(ctrl)
            override fun onIsPlayingChanged(isPlaying: Boolean) = syncNow(ctrl)
            override fun onPlaybackStateChanged(playbackState: Int) = syncNow(ctrl)
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = syncNow(ctrl)
            override fun onRepeatModeChanged(repeatMode: Int) = syncNow(ctrl)
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = syncNow(ctrl)
        })

        uiScope?.cancel()
        uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        syncNow(ctrl)
        restartUiTicker()
        startAutoSave()

        // 恢复上次的随机 / 循环设置
        runCatching {
            val ctx = context.applicationContext
            val shuffle = com.xxxxlol.music.data.Prefs.readShuffle(ctx)
            val repeat = com.xxxxlol.music.data.Prefs.readRepeat(ctx)
            // 关键：随机由我们自己排队列（[_shuffleOn] + playShuffled），
            // 绝不能再打开 ExoPlayer 的 shuffleModeEnabled —— 那会把我们排好的
            // 顺序再打乱一遍，上一首/下一首和删除逻辑全乱套。
            ctrl.shuffleModeEnabled = false
            _shuffleOn = shuffle
            if (repeat != Player.REPEAT_MODE_OFF) ctrl.repeatMode = repeat
            _modes.value = PlayerModes(shuffle = shuffle, repeat = repeat)
        }

        return ctrl
    }

    /**
     * 只在第一次连控制器时把服务拉起来（前台服务，Media3 会转前台带安静通知）。
     * 之前是 MainActivity.onCreate 无条件 startForegroundService —— 打开 App 就常驻一个
     * 前台服务，一首歌没播也在耗电。现在改成「谁要播放谁拉起」。
     */
    private fun startServiceIfNeeded(context: Context) {
        // 没有连过控制器 = 服务还没起：先走前台启动，满足 5 秒 startForeground 要求
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                android.content.Intent(context, PlaybackService::class.java),
            )
        }
    }

    /** 前台状态变化时调用（MainActivity 的 ON_START / ON_STOP） */
    fun setForeground(foreground: Boolean) {
        if (uiForeground == foreground) return
        uiForeground = foreground
        restartUiTicker()
        // 进入前台立刻按真实位置刷一次：暂停时 ticker 不推进，界面会停在旧值
        if (foreground) refreshProgressNow()
        onForegroundChanged?.invoke(foreground)
        // 回到后台后不再刷 tick；唤醒锁交给服务侧的 ExoPlayer 自己管，
        // MediaController 是远程代理，接口上没有 setWakeMode，这里不碰。
    }

    private fun restartUiTicker() {
        tickJob?.cancel()
        tickJob = null
        val scope = uiScope ?: return
        // 后台时完全不 tick：没有 UI 在观察这个值，刷新纯属白烧 CPU
        if (!uiForeground) return
        tickJob = scope.launch {
            while (true) {
                // 暂停期间不推进 tick：进度条和歌词都停着，刷了只是白白唤醒主线程
                if (_nowPlaying.value.isPlaying) _tick.value = System.nanoTime()
                delay(if (_nowPlaying.value.isPlaying) 250L else 1000L)
            }
        }
    }

    fun isForeground(): Boolean = uiForeground

    /**
     * 强制刷新一次播放进度（进入 App / 恢复播放状态后调用）。
     *
     * ticker 在暂停时不会推进 [_tick]，界面就一直停在旧位置（冷启动后甚至是 0）。
     * 这里推一次 tick，让进度条 / 歌词按当前真实位置重新取一次值。
     */
    fun refreshProgressNow() {
        _tick.value = System.nanoTime()
    }

    private fun syncNow(ctrl: MediaController) {
        val id = ctrl.currentMediaItem?.mediaId
        val ctrlTrack = id?.let { library?.track(it) }
        // 刚点播时播放器还没完成切歌（currentMediaItem 仍为空），
        // 这时保留已写好的目标曲目，避免播放栏闪一下空白
        val track = ctrlTrack ?: _nowPlaying.value.track
        _nowPlaying.value = NowPlaying(
            track = track,
            isPlaying = ctrl.isPlaying,
            playbackState = ctrl.playbackState,
            hasNext = ctrl.hasNextMediaItem(),
            hasPrevious = ctrl.hasPreviousMediaItem(),
        )
        // 播放/暂停切换后刷新节流间隔（停播时 1s 一次，别空转）
        if (uiForeground) restartUiTicker()
        // 播放队列由程序自己维护（[_queue]），不从 ExoPlayer 的时间线反推：
        // 「随机 + 列表循环」时播放器里只有当前一首，但界面该显示什么由我们的规则决定。
        if (!_queueOwnedByApp) refreshQueueFromPlayer(ctrl)
        // 随机状态读我们自己的开关：ctrl.shuffleModeEnabled 永远是 false
        _modes.value = PlayerModes(shuffle = _shuffleOn, repeat = ctrl.repeatMode)
    }

    /**
     * 队列是否由程序独占。
     *
     * 「随机 + 列表循环」时：播放队列只显示当前播放这一首，
     * 下一首从整库随机 —— 这时候队列完全由我们定，不看播放器。
     * 其它状态（普通 / 仅随机 / 仅列表循环）队列就是播放器时间线的镜像。
     */
    private fun isQueueOwnedByApp(): Boolean = _shuffleOn && repeatNow() == Player.REPEAT_MODE_ALL

    /**
     * 重新决定「队列归谁管」，并把界面队列调整到位。
     *
     * - 随机 + 列表循环 → 界面队列只有当前这首（播放器里也只放这一首，
     *   这样 seekToNext 之类的误用不会从旧队列里翻出歌）
     * - 其它组合 → 队列是播放器时间线的镜像
     */
    private fun applyQueueOwnership() {
        val ctrl = controller ?: return
        val owned = isQueueOwnedByApp()
        _queueOwnedByApp = owned
        if (owned) {
            // 只保留当前这首：后续由整库随机供给
            val current = ctrl.currentMediaItemIndex
            if (current > 0) runCatching { ctrl.removeMediaItems(0, current) }
            if (ctrl.mediaItemCount > 1) runCatching { ctrl.removeMediaItems(1, ctrl.mediaItemCount) }
            val track = _nowPlaying.value.track
            _queue.value = listOfNotNull(track)
        } else {
            refreshQueueFromPlayer(ctrl)
        }
    }

    @Volatile private var _queueOwnedByApp = false

    /** 重启恢复出来、还没有真正开播的位置（控制器未 prepare 时用它给 UI 兜底） */
    @Volatile private var restoredPositionMs = -1L
    @Volatile private var restoredTrackId: String? = null

    private fun repeatNow(): Int = controller?.repeatMode ?: _modes.value.repeat

    /** 把播放器的真实时间线同步成界面队列（默认行为） */
    private fun refreshQueueFromPlayer(ctrl: MediaController) {
        val list = (0 until ctrl.mediaItemCount).mapNotNull { i ->
            library?.track(ctrl.getMediaItemAt(i).mediaId)
        }
        if (list != _queue.value) _queue.value = list
    }

    fun currentPosition(): Long {
        val ctrl = controller ?: return 0L
        val pos = ctrl.currentPosition
        // 刚恢复还没 prepare 时控制器可能报 0：同一首曲目按存盘位置显示，
        // 一旦开播或切歌就以控制器为准
        if (pos <= 0L && !ctrl.isPlaying &&
            restoredPositionMs > 0L && ctrl.currentMediaItem?.mediaId == restoredTrackId
        ) {
            return restoredPositionMs
        }
        return pos
    }
    fun duration(): Long {
        val fromPlayer = controller?.duration ?: 0L
        return if (fromPlayer > 0) fromPlayer else _nowPlaying.value.track?.durationMs ?: 0L
    }
    fun bufferedPosition(): Long = controller?.bufferedPosition ?: 0L
    fun isPlaying(): Boolean = controller?.isPlaying ?: false

    /**
     * 同步扫描本地已有文件，填好缓存索引。
     *
     * 只读目录，不发网络请求、不比对服务器，毫秒级完成。
     * 这样点歌时 MediaItemFactory 能立即知道该不该走本地文件，
     * 有文件就直接播放，不用等异步校验。
     */
    fun fillCacheIndexFromDisk(context: android.content.Context, tracks: List<Track>) {
        val dir = AudioCache.dir(context)
        // 排除 .part：正在下载的缓存只是半成品，索引到它会让播放/下载拿到残文件
        val files = dir.listFiles()
            ?.filter { it.isFile && it.length() > 0 && !it.name.endsWith(".part") }
            ?.associateBy { it.name.substringBefore('.') } ?: return
        for (t in tracks) {
            if (t.localUri != null) continue
            if (cacheIndex.containsKey(t.id)) continue
            val f = files[t.id] ?: continue
            if (f.length() > 0) cacheIndex[t.id] = f
        }
    }

    fun playQueue(tracks: List<Track>, index: Int, name: String) {
        // 随机是全局状态，点歌不清它：
        // 开着随机时点某一首 → 这首照常播，当前来源其余歌曲打乱后接在后面
        // （见 playQueueInternal）；不开随机则按来源原顺序继续
        drainMode = true
        playQueueInternal(tracks, index, name, shuffle = null)
        // 随机 + 列表循环下点歌：队列仍然只显示当前这首
        applyQueueOwnership()
    }

    /**
     * 随机播放：把整个列表打乱后作为真实队列，并开启「播一首删一首」。
     *
     * 不用 ExoPlayer 的 shuffleModeEnabled —— 那套顺序藏在播放器内部，
     * 队列一变（删歌/加速排序）hasNext 就和界面不一致，下一首直接不可用。
     * 自己洗牌后队列顺序就是真实顺序，点第几首就播第几首，上一首/下一首永远有效。
     */
    fun playShuffled(tracks: List<Track>, name: String) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        // 「随机播放」= 打开全局随机 + 从这个列表（全部歌曲/专辑/艺人/流派）
        // 乱序的第一首开始播，队列不会混进列表之外的歌
        _shuffleOn = true
        drainMode = true
        _modes.value = _modes.value.copy(shuffle = true)
        appContext?.let { com.xxxxlol.music.data.Prefs.writeShuffle(it, true) }
        // 打乱后的顺序已经决定了起点，播放器层面不再开 shuffle
        playQueueInternal(shuffled, 0, name, shuffle = false)
        // 来源仍是用户点的那个列表（未打乱的顺序），便于关闭随机时还原
        queueSource = tracks
        // 随机 + 列表循环：队列只留当前这首
        applyQueueOwnership()
    }

    /**
     * 入队并播放。shuffle 不为 null 时，在 setMediaItems 之前就把随机模式设好，
     * 避免「先入队再开随机」导致当前曲目被重排、每次都从同一首开始。
     */
    fun playQueueInternal(tracks: List<Track>, index: Int, name: String, shuffle: Boolean?) {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        if (tracks.isEmpty()) return
        _queueName.value = name
        // 记下这次播放的来源列表：随机 / 列表循环都只在这个范围里取歌
        queueSource = tracks

        val start = index.coerceIn(0, tracks.lastIndex)
        val first = tracks[start]

        // 1) 先把当前曲目写进 UI 状态：播放栏立即出现，不等播放器
        _nowPlaying.value = _nowPlaying.value.copy(track = first, playbackState = Player.STATE_BUFFERING)
        _queue.value = tracks

        // 2) 本地文件索引：启动时已在后台建好，这里只补新曲目（同样放后台，不阻塞点歌）
        appScope.launch { fillCacheIndexFromDisk(ctx, tracks) }

        // 关键顺序：先设随机开关，再入队，最后播
        shuffle?.let { ctrl.shuffleModeEnabled = it }

        val items = tracks.map { MediaItemFactory.build(ctx, it) }
        ctrl.setMediaItems(items, start, 0L)
        shuffle?.let { ctrl.shuffleModeEnabled = it }
        // 从列表中间点播时，入队只保留「这首 + 它后面的」：
        // 前面那些在用户听来已经"过去了"，不该出现在播放队列里
        if (start > 0) runCatching { ctrl.removeMediaItems(0, start) }
        // 删完前序条目后，当前曲目理应落到索引 0；再兜一层，保证队列第一条就是它
        if (ctrl.currentMediaItemIndex != 0) {
            runCatching { ctrl.moveMediaItem(ctrl.currentMediaItemIndex, 0) }
        }
        // 全局开启随机时：点中的这首放在队首，当前来源（专辑/艺人/流派/整库）
        // 其余歌曲打乱后接在后面。这样随机不会跑出当前列表。
        if (_shuffleOn) appendShuffledRestAfterCurrent(first.id)
        ctrl.prepare()
        ctrl.play()
        syncNow(ctrl)

        // 只缓存当前这一首。
        // 之前把后面 30 首都排进缓存队列，点一首歌会触发大量下载。
        PlaybackCacheManager.cacheAfterPlay(ctx, first)
    }

    /**
     * 随机模式下的「接续」：把**当前来源**（整库/专辑/艺人/流派）其余歌曲打乱后接到当前队尾。
     * 当前这首与其同专辑/同列表的重复项会被剔除，避免队列里出现两条一样的歌。
     */
    private fun appendShuffledRestAfterCurrent(currentId: String) {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        val all = sourceTracks()
        if (all.isEmpty()) return
        // 先清掉当前曲目之后的所有条目。
        // 点播时队列里放的是「用户点的那个列表的原始顺序」，如果只在
        // 「列表之外的歌」里洗牌，点上来的这一段仍然按原顺序播 ——
        // 表现就是「明明开着随机，点歌后还是顺序播放」。
        val current = ctrl.currentMediaItemIndex
        if (current >= 0 && ctrl.mediaItemCount > current + 1) {
            runCatching { ctrl.removeMediaItems(current + 1, ctrl.mediaItemCount) }
        }
        // 当前这首原地不动，整库其余歌曲打乱后接在后面
        val tail = all.filter { it.id != currentId }.distinctBy { it.id }.shuffled()
        if (tail.isEmpty()) return
        runCatching { ctrl.addMediaItems(tail.map { MediaItemFactory.build(ctx, it) }) }
    }
    fun appendToQueue(tracks: List<Track>) {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        // 追加的歌也属于当前播放来源，列表循环/随机时不会丢
        if (tracks.isNotEmpty()) {
            val known = queueSource.map { it.id }.toSet()
            queueSource = queueSource + tracks.filter { it.id !in known }
        }
        if (_queueOwnedByApp) {
            // 随机 + 列表循环：队列只显示当前这首，追加的歌只进播放器不影响界面
            ctrl.addMediaItems(tracks.map { MediaItemFactory.build(ctx, it) })
            syncNow(ctrl)
            return
        }
        ctrl.addMediaItems(tracks.map { MediaItemFactory.build(ctx, it) })
        // 新加入的歌排在队尾，当前曲目之前的历史条目清掉，保证第一条就是正在播的
        if (drainMode || _shuffleOn) dropEverythingBeforeCurrent()
        syncNow(ctrl)
    }

    fun insertNext(track: Track) {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        ctrl.addMediaItem(ctrl.currentMediaItemIndex + 1, MediaItemFactory.build(ctx, track))
        syncNow(ctrl)
    }

    /** 封面异步下载完成后刷新通知栏封面 */
    fun refreshArtwork(trackId: String) {
        val ctrl = controller ?: return
        val ctx = appContext ?: return
        val file = LibraryRepository.artworkFile(ctx, trackId) ?: return
        for (i in 0 until ctrl.mediaItemCount) {
            val item = ctrl.getMediaItemAt(i)
            if (item.mediaId == trackId) {
                val updated = item.buildUpon()
                    .setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(Uri.fromFile(file)).build())
                    .build()
                ctrl.replaceMediaItem(i, updated)
                break
            }
        }
    }

    fun toggle() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) ctrl.pause() else {
            if (ctrl.playbackState == Player.STATE_IDLE) ctrl.prepare()
            ctrl.play()
        }
    }

    fun next() {
        val ctrl = controller ?: return
        // ④ 随机 + 列表循环：下一首从整库随机挑，不走队列（队列只有当前这首）
        if (_shuffleOn && ctrl.repeatMode == Player.REPEAT_MODE_ALL) {
            playRandomOtherFromLibrary()
            return
        }
        ctrl.seekToNextMediaItem()
    }

    fun previous() {
        val ctrl = controller ?: return
        // ④ 随机 + 列表循环：上一首同样整库随机（不是当前这首）
        if (_shuffleOn && ctrl.repeatMode == Player.REPEAT_MODE_ALL) {
            playRandomOtherFromLibrary()
            return
        }
        if (ctrl.currentPosition > 3000) ctrl.seekTo(0) else ctrl.seekToPreviousMediaItem()
    }

    fun seekTo(positionMs: Long) {
        restoredPositionMs = -1L
        controller?.seekTo(positionMs)
    }

    // ───────── 播放状态持久化 ─────────

    private var saveJob: kotlinx.coroutines.Job? = null

    /** 定时保存：播放中每 10 秒写一次，暂停时位置不变就不重复写 */
    fun startAutoSave() {
        saveJob?.cancel()
        val scope = uiScope ?: return
        saveJob = scope.launch {
            while (true) {
                delay(PlaybackStateStore.AUTO_SAVE_MS)
                persistState(force = false)
            }
        }
    }

    /** 立刻保存（切歌 / 暂停 / 进后台 / 服务销毁） */
    fun persistState(force: Boolean = true) {
        val ctx = appContext ?: return
        val ctrl = controller
        val tracks = if (ctrl != null) (0 until ctrl.mediaItemCount).mapNotNull {
            library?.track(ctrl.getMediaItemAt(it).mediaId)
        } else _queue.value
        if (tracks.isEmpty()) {
            // 队列空了：把上次残留的状态一起清掉，避免下次启动恢复出一个空壳
            PlaybackStateStore.clear(ctx)
            return
        }
        val index = ctrl?.currentMediaItemIndex ?: 0
        val position = ctrl?.currentPosition ?: 0L
        val running = ctrl?.isPlaying == true
        PlaybackStateStore.save(
            ctx,
            PlaybackStateStore.Snapshot(
                trackIds = tracks.map { it.id },
                index = index.coerceIn(0, tracks.lastIndex),
                positionMs = position,
                queueName = _queueName.value,
                shuffle = _modes.value.shuffle,
                repeat = ctrl?.repeatMode ?: _modes.value.repeat,
                wasPlaying = running,
                drainMode = drainMode,
                sourceIds = queueSource.map { it.id },
            ),
            force = force,
        )
    }

    /** 服务销毁前同步落盘（异步写可能来不及） */
    fun persistStateBlocking() {
        val ctx = appContext ?: return
        val ctrl = controller
        val tracks = if (ctrl != null) (0 until ctrl.mediaItemCount).mapNotNull {
            library?.track(ctrl.getMediaItemAt(it).mediaId)
        } else _queue.value
        if (tracks.isEmpty()) return
        PlaybackStateStore.saveBlocking(
            ctx,
            PlaybackStateStore.Snapshot(
                trackIds = tracks.map { it.id },
                index = (ctrl?.currentMediaItemIndex ?: 0).coerceIn(0, tracks.lastIndex),
                positionMs = ctrl?.currentPosition ?: 0L,
                queueName = _queueName.value,
                shuffle = _modes.value.shuffle,
                repeat = ctrl?.repeatMode ?: _modes.value.repeat,
                // 被杀前不该自动接着播：恢复时保持暂停，由用户点播放
                wasPlaying = false,
                drainMode = drainMode,
                sourceIds = queueSource.map { it.id },
            ),
        )
    }

    /**
     * 启动时恢复上次的队列与进度。
     *
     * 只恢复「队列 + 位置 + 开关」，不自动播放 —— 用户没点播放就不该出声。
     * 队列里的曲目按 id 重新解析，曲库变了的直接剔除。
     */
    suspend fun restoreState(context: Context): Boolean {
        val snap = PlaybackStateStore.load(context) ?: return false
        val lib = library ?: return false
        val tracks = PlaybackStateStore.restoreTracks(snap) { id -> lib.track(id) }
        if (tracks.isEmpty()) return false
        val ctrl = connect(context, startService = false) ?: return false

        val idx = snap.index.coerceIn(0, tracks.lastIndex)
        // 随机是全局状态：启动时按上次保存的值恢复开关（不自动出声，但开关要一致）
        _shuffleOn = snap.shuffle
        // 队列无论随机还是顺序，都只保留「当前 + 未播」
        drainMode = true
        _queueName.value = snap.queueName.ifBlank { "播放队列" }
        _queue.value = tracks
        // 播放来源：优先用落盘的完整来源，旧版本没存就用恢复出来的队列兼容
        queueSource = snap.sourceIds
            .mapNotNull { lib.track(it) }
            .ifEmpty { tracks }
        _nowPlaying.value = _nowPlaying.value.copy(track = tracks[idx], isPlaying = false)

        ctrl.setMediaItems(
            tracks.map { MediaItemFactory.build(context, it) },
            idx,
            snap.positionMs.coerceAtLeast(0L),
        )
        // 再显式 seek 一次：部分版本 setMediaItems 的起始位置要等 prepare 才生效
        runCatching { ctrl.seekTo(snap.positionMs.coerceAtLeast(0L)) }
        // 不 prepare：只是把队列和位置摆好，等用户点播放再出声
        if (snap.repeat != Player.REPEAT_MODE_OFF) ctrl.repeatMode = snap.repeat
        ctrl.shuffleModeEnabled = false
        _modes.value = PlayerModes(shuffle = snap.shuffle, repeat = snap.repeat)
        syncNow(ctrl)
        // 控制器此时可能还没准备好：记住恢复位置，界面先按它显示
        restoredTrackId = tracks[idx].id
        restoredPositionMs = snap.positionMs.coerceAtLeast(0L)
        // 恢复完成后立刻按恢复出来的位置刷一次进度，界面不用等用户点播放才对齐
        refreshProgressNow()
        return true
    }

    fun repeatMode(): Int = controller?.repeatMode ?: Player.REPEAT_MODE_OFF
    fun setRepeatMode(mode: Int) {
        val ctrl = controller
        // 从「非列表循环」切到「列表循环」：把当前来源铺到当前曲目之后，
        // 这样当前队列放完后能自然接回去（③）
        val wasListRepeat = (ctrl?.repeatMode ?: _modes.value.repeat) == Player.REPEAT_MODE_ALL
        val nowListRepeat = mode == Player.REPEAT_MODE_ALL
        ctrl?.repeatMode = mode
        _modes.value = _modes.value.copy(repeat = mode)
        appContext?.let { com.xxxxlol.music.data.Prefs.writeRepeat(it, mode) }
        // 开了列表循环：若同时开着随机，队列收成「只有当前这首」；
        // 否则（仅列表循环）把当前来源的后续补上
        if (_shuffleOn && nowListRepeat) {
            applyQueueOwnership()
        } else if (!wasListRepeat && nowListRepeat) {
            rebuildTailFromSource(ctrl, shuffle = false)
        }
        if (!nowListRepeat && _queueOwnedByApp) {
            // 退出列表循环：恢复「随机不循环」的队列语义
            _queueOwnedByApp = false
            rebuildTailFromSource(ctrl, shuffle = _shuffleOn)
        }
        persistState(force = true)
    }
    /** 随机开关以我们自己维护的 [_shuffleOn] 为准（播放器的 shuffle 永远关着） */
    fun shuffleEnabled(): Boolean = _shuffleOn
    fun setShuffle(on: Boolean) {
        val ctrl = controller
        val ctx = appContext
        // 开关是全局状态：无论有没有活着的控制器，都要记下来并持久化
        _shuffleOn = on
        drainMode = true
        _modes.value = _modes.value.copy(shuffle = on)
        ctx?.let { com.xxxxlol.music.data.Prefs.writeShuffle(it, on) }
        if (ctrl == null) {
            persistState(force = true)
            return
        }
        // 绝不动 ExoPlayer 的 shuffle：顺序完全由我们自己维护
        ctrl.shuffleModeEnabled = false
        // ① 开启随机：清掉当前曲目之后的所有歌，当前来源乱序接在后面
        // ② 关闭随机：清掉后面的歌，按来源原顺序把后续接在后面
        rebuildTailFromSource(ctrl, shuffle = on)
        // 随机 + 列表循环：队列只留当前这首，后续从当前来源随机取
        applyQueueOwnership()
        persistState(force = true)
    }

    /**
     * 重建队列尾部：保留当前正在播的那首及其之前的部分，
     * 后面按「整库（乱序或首页顺序）」重新铺。
     *
     * 用 removeMediaItems 一次性删掉尾部，再 addMediaItems 一次性补上，
     * 避免逐条删除时播放器索引反复变动。
     */
    /**
     * 切换随机开关时重建队列尾部：**当前这首原地不动，继续播**，
     * 只把「它后面的」整体换掉。
     *
     * - 开启随机：当前来源（整库/专辑/艺人/流派）其余歌曲打乱 → 接在后面
     * - 关闭随机：来源按原顺序，取当前这首**之后**的那些 → 接在后面
     *
     * 实现要点：
     * 1. 只动 current+1 之后，绝不碰正在播的条目，播放不会被中断；
     * 2. 先删除当前之后、再追加新的尾部，删除范围限定在「当前之后」，
     *    ExoPlayer 不会因为删除当前之后的条目而重新 prepare 当前曲目。
     */
    private fun rebuildTailFromSource(ctrl: MediaController?, shuffle: Boolean) {
        val c = ctrl ?: return
        val ctx = appContext ?: return
        if (c.mediaItemCount == 0) return
        val current = c.currentMediaItemIndex
        if (current < 0) return
        val currentId = c.getMediaItemAt(current).mediaId

        val all = sourceTracks()
        if (all.isEmpty()) return

        val tail = if (shuffle) {
            // 随机：来源内其余全部打乱
            all.filter { it.id != currentId }.shuffled()
        } else {
            // 关闭随机：按来源原顺序，只取当前这首之后的那一段
            val pos = all.indexOfFirst { it.id == currentId }
            when {
                pos < 0 -> all.filter { it.id != currentId }
                pos >= all.lastIndex -> emptyList()
                else -> all.subList(pos + 1, all.size).toList()
            }
        }

        // 先清空当前之后的旧队列，再补新的尾部
        if (c.mediaItemCount > current + 1) {
            runCatching { c.removeMediaItems(current + 1, c.mediaItemCount) }
        }
        if (tail.isNotEmpty()) {
            runCatching { c.addMediaItems(tail.map { MediaItemFactory.build(ctx, it) }) }
        }
        syncNow(c)
    }

    fun release() {
        tickJob?.cancel()
        tickJob = null
        uiScope?.cancel()
        uiScope = null
        controller?.release()
        controller = null
    }

    /** 停播/退出后彻底断开控制器：服务里的 ExoPlayer 随之释放，不再占内存和网络 */
    fun disconnect() {
        release()
    }

    fun isConnected(): Boolean = controller != null
}
