package com.xxxxlol.music.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xxxxlol.music.data.DownloadManager
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.LocalLibrary
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Network
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.player.PlayerHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 下载队列：串行到 3 并发，UI 只订阅状态。
 */
class DownloadViewModel : ViewModel() {

    data class Item(
        val trackId: String,
        val title: String,
        val folder: String,
        val state: State,
        val progress: Float,       // 0..1，未知时长时为 -1
        val message: String = "",
        /** 入队序号：列表永远按它排序，暂停/恢复都不会改变位置 */
        val seq: Long = 0L,
    ) {
        /** PAUSED：用户暂停，保留进度记录，恢复时重新排队 */
        enum class State { QUEUED, RUNNING, DONE, FAILED, PAUSED }
    }

    data class UiState(
        val items: Map<String, Item> = emptyMap(),
        val running: Boolean = false,
        val downloadedIds: Set<String> = emptySet(),
    ) {
        val pendingCount: Int get() = items.values.count { it.state == Item.State.QUEUED || it.state == Item.State.RUNNING }
        val doneCount: Int get() = items.values.count { it.state == Item.State.DONE }
        val failedCount: Int get() = items.values.count { it.state == Item.State.FAILED }
    }

    private val _state = sharedState
    val state: StateFlow<UiState> = _state.asStateFlow()

    /**
     * 每个任务对应的协程 Job，用于暂停/取消。
     * 放伴生对象是因为状态也是共享的，控制必须作用于同一批任务。
     */
    private val jobFor: java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>
        get() = sharedJobs

    /** 被用户暂停的任务 id：取消协程后保留记录 */
    private val pausedIds: MutableSet<String> get() = sharedPaused

    /** 把本地状态写成共享状态，供其它 Activity 的实例读取 */
    private fun publish() {
        // 状态已经是共享的，无需额外同步
    }

    /**
     * 下载任务专用作用域：**不**绑定 Activity。
     *
     * 之前用 viewModelScope，而每个 Activity 各有一个 ViewModel 实例：
     * 多选页发起下载 → 点完退出 Activity → 作用域取消 → 下载全部中断，
     * 同时设置页看到的又是另一个空实例，所以「任务里看不到正在下载」。
     * 这里用进程级作用域，退出页面后继续跑。
     */
    private val downloadScope = sharedScope

    /** 刷新「已下载」标记，用于列表打勾 */
    fun refreshDownloaded(context: Context, tracks: List<Track>) {
        viewModelScope.launch {
            // 分别算：下载目录 vs 播放缓存。
            // 清缓存后只应抹掉「仅缓存」的勾，下载过的不受影响。
            val (downloaded, cached) = withContext(Dispatchers.IO) {
                // 已下载判定有两条路：
                // 1) 文件名/URI 命中（本应用按约定路径下载的）
                // 2) 标题 + 艺人 + 专辑完全一致（本机有同一首歌，格式/文件名可以不同）
                // 第 2 条对「线上源里的歌，本机已有同名片」同样算已下载
                val d = DownloadManager.downloadedIdsByIdentity(
                    context = context,
                    tracks = tracks,
                    base = DownloadManager.downloadedIds(context, tracks),
                )
                val c = tracks.filter { com.xxxxlol.music.data.AudioCache.find(context, it.id) != null }
                    .map { it.id }.toSet()
                // 顺便把本地 URI 填进内存索引，点播时就不必再走 ContentResolver
                for (t in tracks) {
                    if (t.localUri != null) continue
                    val uri = if (t.id in d) DownloadManager.localUriFor(context, t)?.toString() else null
                    com.xxxxlol.music.player.PlayerHolder.putLocalUri(t.id, uri)
                }
                d to c
            }
            _downloadedOnly = downloaded
            // 仅缓存 = 有缓存文件但不在下载目录。
            // 下载过的歌缓存文件通常也还在，必须剔除，
            // 否则会把已下载的误判成「仅缓存」，菜单里还提示可以下载。
            val onlyCached = cached - downloaded
            _cachedOnly = onlyCached
            _cachedOnlyFlow.value = onlyCached
            val ids = downloaded + cached
            _state.value = _state.value.copy(downloadedIds = ids)
            // 同步给播放器，点播时就不必再同步查 MediaStore
            com.xxxxlol.music.player.PlayerHolder.setDownloadedIds(ids)
            // 仅缓存集合也要同步：列表对勾用它区分橙色/默认色
            com.xxxxlol.music.player.PlayerHolder.setCachedOnlyIds(onlyCached)
        }
    }

    /** 仅来自播放缓存的曲目（清缓存时需从对勾里剔除）。共享：多 Activity 一致 */
    private var _cachedOnly: Set<String>
        get() = sharedCachedOnly
        set(value) { sharedCachedOnly = value }

    /**
     * 仅缓存的曲目 id（可观察）：UI 用它区分「缓存」与「已下载」，
     * 两者打不同颜色的勾。
     */
    private val _cachedOnlyFlow = sharedCachedOnlyFlow
    val cachedOnlyIds: StateFlow<Set<String>> = _cachedOnlyFlow.asStateFlow()

    /** 仅来自下载目录的曲目（清缓存时保留）。共享：多 Activity 一致 */
    private var _downloadedOnly: Set<String>
        get() = sharedDownloadedOnly
        set(value) { sharedDownloadedOnly = value }

    /** 清空播放缓存后调用：只剔除「仅缓存」的勾，下载过的不动 */
    fun onPlaybackCacheCleared() {
        // 正在播放的那首缓存文件被保留了，它的勾也要保留
        val playingId = com.xxxxlol.music.player.PlayerHolder.nowPlaying.value.track?.id
        val kept = if (playingId != null && playingId in _cachedOnly) setOf(playingId) else emptySet()
        val remaining = _downloadedOnly + kept
        _cachedOnly = kept
        _cachedOnlyFlow.value = kept
        _state.value = _state.value.copy(downloadedIds = remaining)
        com.xxxxlol.music.player.PlayerHolder.setDownloadedIds(remaining)
        com.xxxxlol.music.player.PlayerHolder.setCachedOnlyIds(kept)
        // 缓存索引同步：保留下来的那首重新入索引，其余清掉。
        // AudioCache.clear 已经删了文件，索引不清会残留 file:// → 播放失败。
        val ctx = com.xxxxlol.music.player.PlayerHolder.appContext
        val keepFile = if (ctx != null && playingId != null) {
            com.xxxxlol.music.data.AudioCache.find(ctx, playingId)
        } else null
        com.xxxxlol.music.player.PlayerHolder.clearCacheIndexKeeping(keepFile, playingId)
    }

    /**
     * 批量下载。已在本机的会跳过。
     */
    fun enqueue(
        context: Context,
        library: MusicLibrary,
        tracks: List<Track>,
        onFinished: (Int) -> Unit = {},
    ) {
        // 记住 context：后续暂停/继续时内部调度需要它
        appContext = context.applicationContext
        // 同步去重：只跳过已真正下载到本机（音乐目录）的。
        // 有播放缓存的不能跳：缓存不等于下载，DownloadManager 会把缓存文件
        // 直接复制到 Music 目录（省流量），这正是用户点「下载」时想要的。
        // 用 downloadScope：这一句本身就绑定了 Activity 生命周期的话，
        // 用户点完下载立即退出页面 → launch 被取消 → 任务从未开始。
        downloadScope.launch {
            val toDownload = withContext(Dispatchers.IO) {
                // 本机已有的判定同上：文件名命中 **或** 标题/艺人/专辑完全一致
                val existingKeys = DownloadManager.localIdentityKeys(context)
                tracks.filter { t ->
                    if (t.localUri != null) return@filter false
                    if (DownloadManager.localUriFor(context, t) != null) return@filter false
                    // 本机（Music/wenlio）已有同名片：视为已下载，不重复拉取
                    DownloadManager.identityKey(t) !in existingKeys
                }
            }
            if (toDownload.isEmpty()) {
                // 全部已在本机：由调用方处理提示
                withContext(Dispatchers.Main) { onFinished(0) }
                return@launch
            }
            startDownload(context, library, toDownload, onFinished)
        }
    }

    private fun startDownload(
        context: Context,
        library: MusicLibrary,
        toDownload: List<Track>,
        onFinished: (Int) -> Unit,
    ) {
        val queued = _state.value.items.toMutableMap()
        toDownload.forEach { t ->
            if (queued[t.id]?.state != Item.State.DONE) {
                queued[t.id] = Item(
                    trackId = t.id,
                    title = t.title,
                    folder = DownloadManager.folderNameFor(t.folder, t.sourceName),
                    state = Item.State.QUEUED,
                    progress = 0f,
                    // 新入队的排在末尾；已存在的保留原序号，位置不会跳
                    seq = queued[t.id]?.seq ?: nextSeq(),
                )
            }
        }
        _state.value = _state.value.copy(items = queued, running = true)

        // 统一交给调度器：它负责并发上限、排队与后续补位
        scheduleQueued(context, library)
    }

    /**
     * 暂停单个任务。
     *
     * 保留 .part 文件 → 继续时从断点续传，进度不会归零。
     */
    fun pause(trackId: String) {
        val item = _state.value.items[trackId] ?: return
        if (item.state != Item.State.RUNNING && item.state != Item.State.QUEUED) return
        pausedIds.add(trackId)
        jobFor[trackId]?.cancel()
        jobFor.remove(trackId)
        updateItem(trackId) {
            it.copy(state = Item.State.PAUSED, message = "已暂停 · ${(it.progress * 100).toInt()}%")
        }
        refreshRunningFlag()
        // 暂停腾出名额：下一个排队任务自动开跑
        val ctx = appContext
        val lib = PlayerHolder.library
        if (ctx != null && lib != null) scheduleQueued(ctx, lib)
    }

    /** 取消单个任务：删除记录与半成品文件 */
    fun cancel(context: Context, trackId: String) {
        pausedIds.remove(trackId)
        jobFor[trackId]?.cancel()
        jobFor.remove(trackId)
        // 主动取消：删除已下载的部分，不能续传
        PlayerHolder.library?.track(trackId)?.let { t ->
            downloadScope.launch(Dispatchers.IO) {
                runCatching { DownloadManager.deletePartial(context, t) }
            }
        }
        _state.value = _state.value.copy(
            items = _state.value.items - trackId,
        )
        // 清理半成品：只删本曲目的，不能扫全局。
        // 之前调 cleanupPartFiles 会把其他任务等待续传的 .part 一起删掉，
        // 导致续传静默失效（重新从头下）。
        refreshRunningFlag()
        // 腾出名额：拉下一个排队任务
        val lib = PlayerHolder.library
        if (lib != null) scheduleQueued(context, lib)
    }

    /**
     * 继续单个任务。
     *
     * 不立即开跑：先转回 QUEUED，占住原位置，
     * 等**任意一个任务完成**让出并发名额后，由调度器自动接着跑。
     * （之前是调用 startDownload 立即开新队，会突破并发上限）
     */
    fun resume(context: Context, library: MusicLibrary, trackId: String) {
        val item = _state.value.items[trackId] ?: return
        if (item.state != Item.State.PAUSED) return

        pausedIds.remove(trackId)
        updateItem(trackId) { it.copy(state = Item.State.QUEUED, message = "排队中") }
        refreshRunningFlag()
        scheduleQueued(context, library)
    }

    /**
     * 调度器：把 QUEUED 的任务补到并发上限。
     * 每当有任务完成/失败/取消，都会调一次。
     */
    private fun scheduleQueued(context: Context, library: MusicLibrary) {
        // 串行化：多个 resume 并发调用时，
        // 两个线程可能都看到有空位，各自推一批 → 突破并发上限。
        synchronized(scheduleLock) {
            scheduleQueuedLocked(context, library)
        }
    }

    private fun scheduleQueuedLocked(context: Context, library: MusicLibrary) {
        // 记录 context，供后续无需传参的补位调用
        appContext = context.applicationContext
        val running = _state.value.items.values.count { it.state == Item.State.RUNNING }
        val slots = MAX_CONCURRENT - running
        if (slots <= 0) return

        // 按入队顺序取最前面的待下载
        val next = _state.value.items.values
            .filter { it.state == Item.State.QUEUED && it.trackId !in pausedIds }
            .sortedBy { it.seq }
            .take(slots)
        if (next.isEmpty()) return

        val tracks = next.mapNotNull { library.track(it.trackId) }
        if (tracks.isEmpty()) return

        // 标记为 RUNNING 占住名额，避免重入推出多个。
        // 保留已有进度：续传时从断点开始，不算归零。
        next.forEach { item ->
            updateItem(item.trackId) { it.copy(state = Item.State.RUNNING) }
        }
        refreshRunningFlag()

        tracks.forEach { track ->
            val locator = library.locator(track.id) ?: run {
                updateItem(track.id) { it.copy(state = Item.State.FAILED, message = "缺少连接信息") }
                return@forEach
            }
            val job = downloadScope.launch {
                val result = try {
                    DownloadManager.download(
                        context = context,
                        track = track,
                        locator = locator,
                        // 用下载专用 client：带读超时，服务器不吐字节时不会永久挂住
                        client = Network.downloadClient,
                        onProgress = { done, total ->
                            // 压到 0.99 以下：1.0 只属于「已完成」。
                            // 之前进度按字节算出 1.0 时收尾还没做完，
                            // 界面就卡在「100% 但一直在下载」。
                            val p = if (total > 0) {
                                (done.toFloat() / total).coerceIn(0f, 0.99f)
                            } else -1f
                            updateItem(track.id) { it.copy(progress = p) }
                        },
                        // 暂停/取消会置入 pausedIds 或从 jobFor 移除，
                        // 这里每读一块就检查一次，阻塞 IO 才能真的停下来。
                        isCancelled = {
                            track.id in pausedIds || !isActive
                        },
                        // 阶段提示（如「正在写入音乐库…」）：大文件收尾时进度几乎不动，
                        // 有文字用户才知道没卡死
                        onStatus = { msg -> updateItem(track.id) { it.copy(message = msg) } },
                    )
                } catch (e: java.io.InterruptedIOException) {
                    // 用户主动暂停/取消：保留状态，不标失败。
                    // 但必须走完下面的清理（释放名额、触发下一次调度），
                    // 否则 RUNNING 计数不减，恢复时永远没有空位 → 卡住。
                    jobFor.remove(track.id)
                    refreshRunningFlag()
                    scheduleQueued(context, library)
                    return@launch
                }

                if (result.ok) {
                    updateItem(track.id) {
                        it.copy(state = Item.State.DONE, progress = 1f, message = result.message)
                    }
                    _state.value = _state.value.copy(
                        downloadedIds = _state.value.downloadedIds + track.id,
                    )
                    // 已经真下载到音乐目录，就不再是「仅缓存」：
                    // 从缓存集合里剔除，否则对勾一直是橙黄色，不会变回已下载色。
                    sharedCachedOnlyFlow.value = sharedCachedOnlyFlow.value - track.id
                    sharedCachedOnly = sharedCachedOnly - track.id
                    sharedDownloadedOnly = sharedDownloadedOnly + track.id
                    com.xxxxlol.music.player.PlayerHolder.setCachedOnlyIds(
                        com.xxxxlol.music.player.PlayerHolder.cachedOnlyIds.value - track.id,
                    )
                    // 本地 URI 入索引：下载后播放应该直接走本地文件
                    runCatching {
                        DownloadManager.localUriFor(context, track)?.let {
                            com.xxxxlol.music.player.PlayerHolder.putLocalUri(track.id, it.toString())
                        }
                    }
                } else {
                    updateItem(track.id) {
                        it.copy(state = Item.State.FAILED, message = result.message)
                    }
                }
                jobFor.remove(track.id)
                // 离开一个名额：立刻拉下一个排队任务
                scheduleQueued(context, library)
            }
            jobFor[track.id] = job
        }
    }

    /** 全部暂停 */
    fun pauseAll() {
        // 先快照：pause() 会修改 _state
        val targets = _state.value.items.values
            .filter { it.state == Item.State.RUNNING || it.state == Item.State.QUEUED }
            .map { it.trackId }
        targets.forEach { pause(it) }
    }

    /** 全部取消（保留已完成） */
    fun cancelAll(context: Context) {
        // 先快照：cancel() 会修改 _state
        val targets = _state.value.items.values
            .filter {
                it.state == Item.State.RUNNING ||
                    it.state == Item.State.QUEUED ||
                    it.state == Item.State.PAUSED
            }
            .map { it.trackId }
        targets.forEach { cancel(context, it) }
    }

    /** 全部恢复 */
    fun resumeAll(context: Context, library: MusicLibrary) {
        // 先快照要恢复的 id 列表：
        // resume() 会修改 _state，直接遍历 items 会在迭代中被替换，导致部分任务被跳过。
        val targets = _state.value.items.values
            .filter { it.state == Item.State.PAUSED }
            .map { it.trackId }

        targets.forEach { id ->
            pausedIds.remove(id)
            updateItem(id) { it.copy(state = Item.State.QUEUED, message = "排队中") }
        }
        refreshRunningFlag()
        // 一次性调度：避免每个 resume 都调一次，重复占名额
        scheduleQueued(context, library)
    }

    /**
     * 删除本地副本（下载目录文件 + 播放缓存）。不碰服务器。
     * 完成后自动刷新曲库里的本地标记。
     */
    fun deleteLocal(context: Context, track: Track, onDone: (Boolean) -> Unit = {}) {
        downloadScope.launch {
            val ok = runCatching { DownloadManager.deleteLocal(context, track) }.getOrDefault(false)
            if (ok) {
                // 三处本地标记都要清：
                // 1) PlayerHolder（点播路径用的内存镜像）
                // 2) 本 ViewModel 的 state（列表对勾直接读它）
                // 3) 缓存索引
                com.xxxxlol.music.player.PlayerHolder.setDownloadedIds(
                    com.xxxxlol.music.player.PlayerHolder.downloadedIds.value - track.id,
                )
                com.xxxxlol.music.player.PlayerHolder.setCachedOnlyIds(
                    com.xxxxlol.music.player.PlayerHolder.cachedOnlyIds.value - track.id,
                )
                com.xxxxlol.music.player.PlayerHolder.putLocalUri(track.id, null)
                // 关键：cacheIndex 也要清。
                // 播放入口优先读 cacheIndex（usableCached），
                // 不清就会返回已被删的 file:// → 播放器报 Source error，歌放不了。
                com.xxxxlol.music.player.PlayerHolder.putCacheIndex(track.id, null)

                // 曲库里存的 localUri 也要清掉，否则切页重算“已下载”时
                // 会从这个字段把勾又加回来（文件已经删了）。
                com.xxxxlol.music.player.PlayerHolder.library?.let { lib ->
                    val updated = lib.copy(
                        tracks = lib.tracks.map {
                            if (it.id == track.id) it.copy(localUri = null) else it
                        },
                    )
                    com.xxxxlol.music.player.PlayerHolder.library = updated
                    runCatching { LibraryRepository.saveLibrary(context, updated) }
                }

                // 列表对勾读的是 _state.downloadedIds，不清就还是显示勾
                _state.value = _state.value.copy(
                    downloadedIds = _state.value.downloadedIds - track.id,
                )
                _downloadedOnly = _downloadedOnly - track.id
                _cachedOnly = _cachedOnly - track.id
                _cachedOnlyFlow.value = _cachedOnlyFlow.value - track.id
            }
            withContext(Dispatchers.Main) { onDone(ok) }
        }
    }

    /**
     * 删除服务器上的源文件（WebDAV DELETE），并从曲库里移除该曲目。
     * 本地副本一并发掉，避免留下孤立的文件。
     */
    fun deleteRemote(
        context: Context,
        library: MusicLibrary,
        track: Track,
        onDone: (Boolean, String) -> Unit = { _, _ -> },
    ) {
        val locator = library.locator(track.id)
        if (locator == null) {
            onDone(false, "缺少连接信息")
            return
        }
        downloadScope.launch {
            val result = runCatching {
                val dav = com.xxxxlol.music.data.WebDavClient(
                    locator.toSettings().copy(rootPath = ""),
                    Network.httpClient,
                )
                // 与下载一致：path 是相对音乐根，必须手动拼上 rootPath
                val fullPath = listOf(
                    locator.rootPath.trim().trim('/'),
                    locator.path.trim().trim('/'),
                ).filter { it.isNotEmpty() }.joinToString("/")
                dav.delete(fullPath)
            }.getOrDefault(false)

            if (result) {
                // 本地副本一并删掉（服务器已删，本地留着没意义、且会成为孤儿文件）
                runCatching { DownloadManager.deleteLocal(context, track) }
                // 同步清掉所有本地标记，列表对勾立即消失
                com.xxxxlol.music.player.PlayerHolder.setDownloadedIds(
                    com.xxxxlol.music.player.PlayerHolder.downloadedIds.value - track.id,
                )
                com.xxxxlol.music.player.PlayerHolder.setCachedOnlyIds(
                    com.xxxxlol.music.player.PlayerHolder.cachedOnlyIds.value - track.id,
                )
                com.xxxxlol.music.player.PlayerHolder.putLocalUri(track.id, null)
                com.xxxxlol.music.player.PlayerHolder.putCacheIndex(track.id, null)
                _state.value = _state.value.copy(
                    downloadedIds = _state.value.downloadedIds - track.id,
                )
                _downloadedOnly = _downloadedOnly - track.id
                _cachedOnly = _cachedOnly - track.id
                _cachedOnlyFlow.value = _cachedOnlyFlow.value - track.id

                // 从曲库移除
                val newLibrary = LibraryRepository.withoutTrack(library, track.id)
                com.xxxxlol.music.player.PlayerHolder.library = newLibrary
                runCatching { LibraryRepository.saveLibrary(context, newLibrary) }
            }
            withContext(Dispatchers.Main) {
                onDone(result, if (result) "已从服务器删除" else "删除失败")
            }
        }
    }

    private fun refreshRunningFlag() {
        _state.value = _state.value.copy(
            running = _state.value.items.values.any {
                it.state == Item.State.QUEUED || it.state == Item.State.RUNNING
            },
        )
    }

    private fun updateItem(id: String, transform: (Item) -> Item) {
        val current = _state.value.items[id] ?: return
        _state.value = _state.value.copy(items = _state.value.items + (id to transform(current)))
    }

    fun clearFinished() {
        _state.value = _state.value.copy(
            items = _state.value.items.filterValues { it.state != Item.State.DONE && it.state != Item.State.FAILED }
        )
    }
    /** 重扫本机音乐并合并进曲库 */
    fun rescanLocal(context: Context, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val local = LocalLibrary.scan(context, readTags = true)
            val base = PlayerHolder.library ?: MusicLibrary.EMPTY
            val merged = LibraryRepository.mergeLocal(base, local)
            PlayerHolder.library = merged
            LibraryRepository.saveLibrary(context, merged)

            // 只清「本机曲目」的封面文件；远程曲目的封面必须保留，
            // 之前这里清了整个封面目录，重扫后远程封面就全没了。
            val localIds = local.map { it.id }.toSet()
            withContext(Dispatchers.IO) {
                LibraryRepository.deleteArtworkFor(context, localIds)
                LibraryRepository.ensureLocalArtwork(context, local, Network.httpClient)
            }
            // 本机音乐变了，已下载标记要按「标题+艺人+专辑」重新比对一次线上曲目：
            // 新加入的本机歌曲若与某个线上曲目同名同片，那首应当立刻显示成已下载。
            refreshDownloaded(context, merged.tracks)
            onDone(local.size)
        }
    }

    companion object {
        /** 同时下载的最大文件数 */
        const val MAX_CONCURRENT = 3

        /**
         * 进程级共享的下载状态。
         *
         * 为什么放伴生对象：`viewModel()` 每个 Activity 各给一个实例，
         * 而下载队列必须全局唯一 —— 多选页发起、设置页查看、主界面打勾。
         * 状态、作用域都放这里，就不随 Activity 销毁而丢失。
         */
        private val sharedState = MutableStateFlow(UiState())

        /** 进程级作用域：退出页面后下载继续 */
        private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 每个任务对应的 Job，供暂停/取消 */
        private val sharedJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

        /** 被用户暂停的任务 id */
        private val sharedPaused = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        /** 自增序号：保证列表顺序恒定 */
        private val seqCounter = java.util.concurrent.atomic.AtomicLong(0L)

        /** 调度器锁：防止并发调用突破并发上限 */
        val scheduleLock = Any()

        /** 最近一次使用的 ApplicationContext，供内部调度补位用 */
        @Volatile
        var appContext: Context? = null

        /** 仅缓存的 id（可观察）与两个内部账目：必须全进程共享 */
        val sharedCachedOnlyFlow = MutableStateFlow<Set<String>>(emptySet())

        @Volatile
        var sharedCachedOnly: Set<String> = emptySet()

        @Volatile
        var sharedDownloadedOnly: Set<String> = emptySet()
    }

    private fun nextSeq(): Long = seqCounter.incrementAndGet()
}
