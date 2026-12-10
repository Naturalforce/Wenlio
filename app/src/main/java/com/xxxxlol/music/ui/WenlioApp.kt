package com.xxxxlol.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.Network
import com.xxxxlol.music.data.ParsedLyrics
import com.xxxxlol.music.data.Prefs
import com.xxxxlol.music.player.ArtworkPalette
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.screens.AlbumDetailScreen
import com.xxxxlol.music.ui.screens.ArtistDetailScreen
import com.xxxxlol.music.ui.screens.GenreDetailScreen
import com.xxxxlol.music.ui.screens.HomeScreen
import com.xxxxlol.music.ui.screens.NowPlayingScreen
import com.xxxxlol.music.ui.screens.QueueScreen
import com.xxxxlol.music.ui.screens.SearchScreen
import com.xxxxlol.music.ui.screens.SourcesScreen
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 主界面骨架：底部导航 + 悬浮迷你播放条 + 展开的播放页 */
@Composable
fun WenlioApp(vm: MusicViewModel = viewModel(), downloadVm: DownloadViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val downloadState by downloadVm.state.collectAsStateWithLifecycle()
    val playing by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    var tab by remember { mutableStateOf(0) }
    var showPlayer by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var lyricsEnabled by remember { mutableStateOf(false) }
    var openAlbum by remember { mutableStateOf<String?>(null) }
    var openArtist by remember { mutableStateOf<String?>(null) }
    var openGenre by remember { mutableStateOf<String?>(null) }
    var showQueue by remember { mutableStateOf(false) }

    // 资料库页的 section 与三个列表的滚动位置：
    // 进入二级页时 AnimatedContent 会重建 LibraryTab，状态放里面会被清空。
    var librarySection by rememberSaveable { mutableStateOf(0) }
    val libraryAlbumsGridState = rememberSavedGridState("app_albumsGrid")
    val libraryArtistsListState = rememberSavedListState("app_artistsList")
    val libraryGenresListState = rememberSavedListState("app_genresList")
    // 定位请求：trackId + 时间戳，保证连续点击也能重复触发
    var locateRequest by remember { mutableStateOf<Pair<String, Long>?>(null) }
    // 长按曲目菜单
    var contextTrack by remember { mutableStateOf<com.xxxxlol.music.data.Track?>(null) }

    // 统一下载入口
    val doDownload: (List<com.xxxxlol.music.data.Track>) -> Unit = { tracks ->
        downloadVm.enqueue(context, state.library, tracks) { n ->
            vm.toast(if (n > 0) "已下载 $n 首到 Music/wenlio/" else "这些歌都已在本地")
            // 下载完刷新对勾
            downloadVm.refreshDownloaded(context, state.library.tracks)
        }
    }

    // 从菜单进入多选时，把目标曲目 id 传给资料库列表
    var multiSelectSeed by remember { mutableStateOf<String?>(null) }

    // 刷新「本地已有」集合（下载目录 + 缓存），主页/详情页的对勾依赖它
    LaunchedEffect(state.library.tracks.size, downloadState.items.size) {
        if (state.library.tracks.isNotEmpty()) {
            downloadVm.refreshDownloaded(context, state.library.tracks)
        }
    }

    // 缓存完成时立即刷新对勾（不用等下次切页面）
    LaunchedEffect(Unit) {
        com.xxxxlol.music.player.PlaybackCacheManager.cacheEvents.collect {
            if (state.library.tracks.isNotEmpty()) {
                downloadVm.refreshDownloaded(context, state.library.tracks)
            }
        }
    }

    /**
     * 当前多选范围：
     * 专辑详情 → 该专辑曲目；歌手详情 → 该歌手曲目；流派详情 → 该流派曲目；
     * 其他 → 全部歌曲。
     */
    fun currentSelectionScope(lib: com.xxxxlol.music.data.MusicLibrary): Pair<List<com.xxxxlol.music.data.Track>, String> {
        val album = openAlbum
        val artist = openArtist
        val genre = openGenre
        return when {
            album != null -> {
                val a = lib.album(album)
                if (a != null) lib.tracksOf(a) to a.name else lib.tracks to "全部歌曲"
            }
            artist != null -> lib.tracksOfArtist(artist) to artist
            genre != null -> lib.tracksOfGenre(genre) to genre
            else -> lib.tracks to "全部歌曲"
        }
    }

    // 播放缓存占用（每次进入设置页或清理后刷新）
    var cacheTick by remember { mutableStateOf(0) }

    // 把首页「全部歌曲」的排序规则交给播放器：随机/列表循环要按它重建队列
    LaunchedEffect(state.library.tracks) {
        val tracks = state.library.tracks
        PlayerHolder.homeSortProvider = {
            val saved = Prefs.readSort(context, com.xxxxlol.music.ui.screens.AllSongsSort.TITLE_ASC.name)
            val mode = runCatching { com.xxxxlol.music.ui.screens.AllSongsSort.valueOf(saved) }
                .getOrDefault(com.xxxxlol.music.ui.screens.AllSongsSort.TITLE_ASC)
            mode.apply(tracks)
        }
    }
    var cacheSizeLabel by remember { mutableStateOf("计算中…") }
    LaunchedEffect(tab, cacheTick) {
        if (tab == 3) {
            cacheSizeLabel = withContext(Dispatchers.IO) {
                val bytes = com.xxxxlol.music.data.AudioCache.cachedSize(context)
                if (bytes <= 0L) "未使用" else formatBytes(bytes)
            }
        }
    }

    // 启动时仅按需连接：不主动拉起前台服务（省电），只同步已有曲库
    LaunchedEffect(Unit) {
        PlayerHolder.connect(context, startService = false)
        vm.refreshFromHolder()
    }

    // 恢复上次播放状态：队列 + 播到哪一首 + 播到第几秒（不自动出声）
    LaunchedEffect(Unit) {
        // 曲库在 Application 里异步加载，等它到位再恢复，否则还原不出曲目
        PlayerHolder.libraryLoaded.first { it > 0L }
        runCatching { PlayerHolder.restoreState(context) }
    }

    // 从首页跳到资料库时，通知资料库子页面切开
    var librarySectionRequest by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(state.toast) {
        val msg = state.toast ?: return@LaunchedEffect
        snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
        vm.clearToast()
    }
    LaunchedEffect(state.error) {
        val msg = state.error ?: return@LaunchedEffect
        snackbar.showSnackbar(msg, duration = SnackbarDuration.Long)
        vm.clearError()
    }
    /**
     * 首次启动向导：只有「确认没有任何音源」时才自动弹出音源管理。
     *
     * 之前只看 sources.isEmpty()，而音源是异步从 SharedPreferences 读的，
     * 首帧一定是空列表 → 每次冷启动都可能闪一下音源页（有时它会抢到焦点留下来）。
     * 现在必须等 [UiState.sourcesLoaded] 为真，并且整个启动过程只判断一次，
     * 避免后续刷新把用户已经关掉的页面又弹回来。
     */
    var autoPromptDone by remember { mutableStateOf(false) }
    LaunchedEffect(state.sourcesLoaded, state.sources.size, state.library.tracks.size) {
        if (autoPromptDone) return@LaunchedEffect
        if (!state.sourcesLoaded) return@LaunchedEffect
        if (state.sources.isEmpty() && state.library.isEmpty) showSources = true
        autoPromptDone = true
    }

    val artworkResolver: (String) -> File? = remember(context) { { id -> LibraryRepository.artworkFile(context, id) } }

    var accentState by remember { mutableStateOf(ArtworkPalette.fallback(playing.track?.id ?: "")) }
    LaunchedEffect(playing.track?.id) {
        val id = playing.track?.id
        accentState = if (id == null) ArtworkPalette.fallback("") else ArtworkPalette.forTrackCached(id)
        if (id != null) {
            val file = LibraryRepository.artworkFile(context, id)
            if (file != null) {
                val computed = withContext(Dispatchers.IO) {
                    ArtworkPalette.forTrackAndCache(id, file.absolutePath)
                }
                accentState = computed
            }
        }
    }
    val accent = accentState

    // 歌词：切歌时加载（外挂 .lrc 优先，其次内嵌歌词）
    var lyrics by remember { mutableStateOf<ParsedLyrics?>(null) }
    var loadingLyrics by remember { mutableStateOf(false) }
    LaunchedEffect(playing.track?.id) {
        val track = playing.track
        lyrics = null
        if (track == null) return@LaunchedEffect
        loadingLyrics = true
        val locator = state.library.locator(track.id)
        lyrics = withContext(Dispatchers.IO) {
            LibraryRepository.loadLyrics(track, locator, Network.httpClient)
        }
        loadingLyrics = false
    }

    // 播放时补下载封面，顺带刷新通知栏封面
    LaunchedEffect(playing.track?.id) {
        val track = playing.track ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            if (LibraryRepository.artworkFile(context, track.id) == null) {
                LibraryRepository.ensureArtwork(context, track, state.library.locator(track.id), Network.httpClient)
                withContext(Dispatchers.Main) { PlayerHolder.refreshArtwork(track.id) }
            }
        }
    }

    BackHandler(enabled = showPlayer) { showPlayer = false }
    BackHandler(enabled = showSources) { showSources = false }
    BackHandler(enabled = showQueue) { showQueue = false }
    BackHandler(enabled = openAlbum != null || openArtist != null || openGenre != null) {
        when {
            openAlbum != null -> openAlbum = null
            openArtist != null -> openArtist = null
            else -> openGenre = null
        }
    }

    // 头部（品牌栏）只属于四个主页面：首页/资料库/搜索/设置。
    val onMainTab = openAlbum == null && openArtist == null && openGenre == null && !showQueue

    // ── 转场总进度 ──
    // 播放页与三个子页面共用一套「底部弹出」样式。
    // 这里算的是「弹出层当前顶边离屏幕顶端还有多远」：
    //   1 = 完全收起（贴底，看不到）  0 = 完全展开（顶到屏幕顶部）
    // 头部与迷你播放栏的显隐直接由它反向计算，
    // 所以动画是跟着弹出层的实际位置走的，不是定时各跑各的。
    // 播放队列和播放页可以同时开着（队列盖在播放页上），
    // 所以队列的收起只跟随 album/artist/genre，不跟着播放页的进度走
    // 播放页同理：它是覆盖层，不得影响下层弹层的展开状态
    val subPageSheet = rememberSheetProgress(openAlbum != null || openArtist != null || openGenre != null)

    // 队列自己的展开进度：打开队列时不再收起播放页
    val queueSheet = rememberSheetProgress(showQueue)

    // 播放页一旦展开过就保持「已挂载」，收起时只做位移动画，
    // 这样从播放页打开队列再回来，页面状态（歌词页、滚动位置）不会丢
    var playerMounted by remember { mutableStateOf(false) }
    if (showPlayer) playerMounted = true

    // 供手势直接驱动播放页进度用
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // 播放页进度：用 Animatable 逐个值控制，
    // 因为下滑手势要直接接管进度（跟手），普通的 animateFloatAsState 做不到。
    val playerSheetAnim = remember { androidx.compose.animation.core.Animatable(if (showPlayer) 1f else 0f) }
    // Animatable 本身实现了 State<Float>，直接传即可（不再包一层匿名对象，
    // 否则会在组合期间新建 state，lint 报警且每次重组都产生垃圾）
    val playerSheet: androidx.compose.runtime.State<Float> = playerSheetAnim.asState()

    // 手势拖拽时直接压进度；松手后根据阈值继续关闭或回弹。
    // 全屏高度，用于把像素位移换算成进度
    val screenHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx()
    }

    // 打开/关闭的动画驱动（只在状态真正翻转时跑，拖拽期间不插手）
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(showPlayer) {
        if (!dragging) {
            playerSheetAnim.animateTo(
                targetValue = if (showPlayer) 1f else 0f,
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
        // 真正收完了才卸载，避免收起过程中内容被抽走
        if (!showPlayer && playerSheetAnim.value <= 0.001f) playerMounted = false
    }

    // 头部与播放栏读的进度：两层取最大，拖拽时用播放页的真实进度。
    // 用 derivedStateOf 包一层：只有值真的变了才通知，
    // 且下面的消费者都在 graphicsLayer/draw 里读，不会引起整页重组。
    val sheetProgress by remember {
        derivedStateOf {
            maxOf(playerSheetAnim.value, subPageSheet.value).coerceIn(0f, 1f)
        }
    }
    // 播放栏是否参与布局：弹层基本收起时才显示。
    // 这里不追求逐帧精确（位移和透明度另有 graphicsLayer 处理），
    // 只用布尔量避免拖拽时每帧重组底部栏。
    val showMiniPlayerBar by remember {
        derivedStateOf {
            // 队列展开时也要让出底部：min吧播放页和队列两者取大
            maxOf(playerSheetAnim.value, subPageSheet.value, queueSheet.value) < 0.35f
        }
    }
    val showBrandBar = onMainTab && !showPlayer

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbar) },
            // 内容区不吃系统栏 inset：状态栏高度由 topBar 自己处理
            // （品牌栏有 statusBarsPadding，二级页有 TopBarRow）。
            // 若交给 Scaffold 自动下发，topBar 隐藏时仍会预留状态栏高度，
            // 造成二级页顶部多出一块空白（下沉）。
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
            // 品牌栏只在主页面（四个 tab）显示。
            // 二级页面（专辑/歌手/流派/队列）自带 Back + 标题的 TopBarRow，
            // 再叠一行品牌栏就是双重标题，所以这里一并隐藏。
            // 用 AnimatedVisibility 而不是 if：让高度、透明度、位移一起变，
            // 避免瞬间消失导致内容区 “硬跳” 一下。
            topBar = {
                // 头部：位置和透明度全在 graphicsLayer 里算，
                // 只重绘不重组，拖拽时不会拖慢整个界面
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            val k = (1f - sheetProgress).coerceIn(0f, 1f)
                            translationY = -size.height * (1f - k)
                            alpha = k
                        }
                        .shrinkHeightByState { (1f - sheetProgress).coerceIn(0f, 1f) },
                ) {
                    androidx.compose.foundation.layout.Box(Modifier.statusBarsPadding()) {
                        AppBrandBar()
                    }
                }
            },
            bottomBar = {
                Column {
                    // 播放栏：弹层收起后出现。显隐用布尔量控制布局，
                    // 进出场的位置和透明度仍由 graphicsLayer 读进度驱动。
                    if (playing.track != null && showMiniPlayerBar) {
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    val k = (1f - sheetProgress).coerceIn(0f, 1f)
                                    translationY = size.height * (1f - k)
                                    alpha = k
                                }
                                .shrinkHeightByState { (1f - sheetProgress).coerceIn(0f, 1f) },
                        ) {
                        MiniPlayerBar(
                            track = playing.track,
                            isPlaying = playing.isPlaying,
                            buffering = playing.playbackState == androidx.media3.common.Player.STATE_BUFFERING,
                            artworkUri = playing.track?.let { artworkResolver(it.id)?.absolutePath },
                            accent = accent,
                            onExpand = { showPlayer = true },
                            onTogglePlay = { PlayerHolder.toggle() },
                            onNext = { PlayerHolder.next() },
                            onPrevious = { PlayerHolder.previous() },
                            onDragUp = { showPlayer = true },
                            onLocate = {
                                playing.track?.let { t ->
                                    // 其他页面先回到首页，再定位
                                    tab = 0
                                    openAlbum = null
                                    openArtist = null
                                    openGenre = null
                                    locateRequest = t.id to System.currentTimeMillis()
                                }
                            },
                        )
                        }
                    }
                    BottomNavBar(
                        current = tab,
                        onSelect = { newTab ->
                            // 点底部导航时清掉当前打开的详情页，
                            // 否则会一直停在专辑/歌手/流派详情上
                            openAlbum = null
                            openArtist = null
                            openGenre = null
                            tab = newTab
                        },
                        modifier = Modifier.navigationBarsPadding(),
                    )
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding)) {
                // AnimatedContent 只管四个主 tab 的切换。
                // 专辑/歌手/流派/队列 已改为底部弹出层，不参与 tab 转场。
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        // 轻量交叉淡入 + 极小位移：比整页滑动更稳，也不抢注意力
                        (fadeIn(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) +
                            slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { it / 20 })
                            .togetherWith(fadeOut(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)))
                    },
                    label = "tabs",
                ) { currentTab ->
                    when (currentTab) {
                            0 -> HomeScreen(
                                library = state.library,
                                scanning = state.scanning,
                                progress = state.scanProgress,
                                newTrackIds = state.newTrackIds,
                                artworkResolver = artworkResolver,
                                locateRequest = locateRequest,
                                onLocateConsumed = { locateRequest = null },
                                onPlay = { tracks, i, name -> vm.play(context, tracks, i, name) },
                                onPlayAll = { tracks, name -> vm.playAll(context, tracks, name) },
                                onShuffleAll = { vm.shuffleAll(context) },
                                onOpenAlbum = { openAlbum = it },
                                onOpenArtist = { openArtist = it },
                                onOpenTrack = { track ->
                                    val idx = state.library.tracks.indexOfFirst { it.id == track.id }
                                    vm.play(context, state.library.tracks, idx.coerceAtLeast(0), "全部歌曲")
                                },
                                onOpenSetup = { showSources = true },
                                downloadedIds = downloadState.downloadedIds,
                                onLongPress = { contextTrack = it },
                                onDownloadAll = { doDownload(state.library.tracks) },
                            )

                            1 -> LibraryTab(
                                library = state.library,
                                artworkResolver = artworkResolver,
                                downloadedIds = downloadState.downloadedIds,
                                downloadItems = downloadState.items,
                                currentTrackId = playing.track?.id,
                                isPlaying = playing.isPlaying,
                                onOpenAlbum = { openAlbum = it },
                                onOpenArtist = { openArtist = it },
                                onOpenGenre = { openGenre = it },
                                onOpenTrack = { track ->
                                    val list = state.library.tracks
                                    val idx = list.indexOfFirst { it.id == track.id }
                                    vm.play(context, list, idx.coerceAtLeast(0), "本机音乐")
                                },
                                onDownload = doDownload,
                                onLongPress = { contextTrack = it },
                                multiSelectSeed = multiSelectSeed,
                                onSeedConsumed = { multiSelectSeed = null },
                                section = librarySection,
                                onSectionChange = { librarySection = it },
                                albumsGridState = libraryAlbumsGridState,
                                artistsListState = libraryArtistsListState,
                                genresListState = libraryGenresListState,
                            )
                            2 -> SearchScreen(
                                library = state.library,
                                onPlay = { tracks, i, name -> vm.play(context, tracks, i, name) },
                                onOpenAlbum = { openAlbum = it },
                            )
                            else -> SettingsTab(
                                sources = state.sources,
                                library = state.library,
                                scanning = state.scanning,
                                cacheSizeLabel = cacheSizeLabel,
                                onClearPlaybackCache = {
                                    // 遍历删除文件放后台，主线程只负责发通知
                                    com.xxxxlol.music.WenlioApp.appScope.launch {
                                        com.xxxxlol.music.data.AudioCache.clear(context)
                                        withContext(Dispatchers.Main) {
                                            // 只抹掉「仅缓存」的勾，已下载到音乐目录的保留
                                            downloadVm.onPlaybackCacheCleared()
                                            cacheTick += 1
                                            vm.toast("播放缓存已清理")
                                        }
                                    }
                                },
                                downloadItems = downloadState.items,
                                onClearDownloads = { downloadVm.clearFinished() },
                                onOpenDownloads = {
                                    context.startActivity(
                                        android.content.Intent(
                                            context,
                                            com.xxxxlol.music.DownloadsActivity::class.java,
                                        )
                                    )
                                },
                                onRescanLocal = {
                                    downloadVm.rescanLocal(context) { n -> vm.toast("本机音乐：$n 首") }
                                },
                                onManageSources = { showSources = true },
                                onRefresh = {
                                    vm.clearNewBadges()
                                    vm.scan(context)
                                },
                            )
                        }
                    }
                }
            }

        // ── 子页弹出层：专辑 / 歌手 / 流派 ──
        // 与播放页同一套「底部弹出」样式，共用 subPageSheet 进度。
        BottomSheetLayer(
            progress = subPageSheet,
            visible = openAlbum != null || openArtist != null || openGenre != null || subPageSheet.value > 0.001f,
            topCornerRadius = 30.dp,
        ) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                when {
                    openArtist != null -> ArtistDetailScreen(
                        artistName = openArtist.orEmpty(),
                        library = state.library,
                        artworkResolver = artworkResolver,
                        onBack = { openArtist = null },
                        onPlay = { tracks, i, name -> vm.play(context, tracks, i, name) },
                        onPlayAll = { tracks, name -> vm.playAll(context, tracks, name) },
                        onShuffle = { tracks, name -> vm.shuffle(context, tracks, name) },
                        onOpenAlbum = { openAlbum = it },
                        downloadedIds = downloadState.downloadedIds,
                        onLongPress = { contextTrack = it },
                    )

                    openAlbum != null -> {
                        val a = state.library.album(openAlbum.orEmpty())
                        if (a != null) {
                            AlbumDetailScreen(
                                album = a,
                                library = state.library,
                                artworkResolver = artworkResolver,
                                onBack = { openAlbum = null },
                                onPlay = { tracks, i, name -> vm.play(context, tracks, i, name) },
                                onPlayAll = { tracks, name -> vm.playAll(context, tracks, name) },
                                onShuffle = { tracks, name -> vm.shuffle(context, tracks, name) },
                                downloadedIds = downloadState.downloadedIds,
                                onLongPress = { contextTrack = it },
                            )
                        }
                    }

                    openGenre != null -> GenreDetailScreen(
                        genreName = openGenre.orEmpty(),
                        library = state.library,
                        onBack = { openGenre = null },
                        onPlay = { tracks, i, name -> vm.play(context, tracks, i, name) },
                        onPlayAll = { tracks, name -> vm.playAll(context, tracks, name) },
                        onShuffle = { tracks, name -> vm.shuffle(context, tracks, name) },
                        downloadedIds = downloadState.downloadedIds,
                        onLongPress = { contextTrack = it },
                    )
                }
            }
        }

        // 长按曲目菜单
        // 长按曲目菜单
        val cachedOnlyIds by downloadVm.cachedOnlyIds.collectAsStateWithLifecycle()
        contextTrack?.let { track ->
            // 区分「已下载」与「仅缓存」：
            // downloadedIds = 下载 + 缓存；缓存集合单独拿来判断颜色
            val onlyCached = track.id in cachedOnlyIds
            val isDownloadedReal = track.id in downloadState.downloadedIds && !onlyCached
            TrackContextMenu(
                track = track,
                isDownloaded = isDownloadedReal || track.localUri != null,
                isCached = onlyCached,
                onDismiss = { contextTrack = null },
                onPlayNext = {
                    PlayerHolder.insertNext(track)
                    vm.toast("已加入下一首播放")
                },
                onDownload = { doDownload(listOf(track)) },
                onDeleteLocal = {
                    downloadVm.deleteLocal(context, track) { ok ->
                        vm.toast(if (ok) "已删除本地文件" else "本地没有可删的文件")
                        if (ok) vm.refreshFromHolder()
                    }
                },
                onDeleteRemote = {
                    downloadVm.deleteRemote(context, state.library, track) { ok, msg ->
                        vm.toast(msg)
                        if (ok) vm.refreshFromHolder()
                    }
                },
                onMultiSelect = {
                    // 打开独立的多选 Activity，带上当前上下文（首页=全部歌曲；详情页=该专辑/歌手/流派）
                    val (list, name) = currentSelectionScope(state.library)
                    com.xxxxlol.music.player.SelectionPayload.put(
                        com.xxxxlol.music.player.SelectionPayload.Payload(
                            title = name,
                            tracks = list,
                            preSelected = setOf(track.id),
                        )
                    )
                    context.startActivity(
                        android.content.Intent(context, com.xxxxlol.music.SelectionActivity::class.java)
                    )
                },
            )
        }

        // 播放页：底部弹出层。
        // 位移直接由 playerSheet 进度算，和头部收缩、播放栏收起是同一个数字。
        BottomSheetLayer(
            progress = playerSheet,
            // 挂载期间即使 progress 归零也保留组合，返回时页面状态还在
            visible = playerMounted || showPlayer || playerSheet.value > 0.001f,
            topCornerRadius = 30.dp,
            // 播放页自带深色渐变背景，这里不铺底色
            backgroundColor = androidx.compose.ui.graphics.Color.Transparent,
        ) {
            NowPlayingScreen(
                accent = accent,
                artworkFile = playing.track?.let { artworkResolver(it.id) },
                lyrics = lyrics,
                loadingLyrics = loadingLyrics,
                lyricsEnabled = lyricsEnabled,
                onBack = {
                    showPlayer = false
                },
                onToggleLyrics = { lyricsEnabled = !lyricsEnabled },
                onSeek = { PlayerHolder.seekTo(it) },
                onDragProgress = { dx ->
                    // 拖动时直接改进度：进度 → 弹层位移，一次映射，跟手
                    if (screenHeightPx > 0f) {
                        val next = (1f - (dx / screenHeightPx)).coerceIn(0f, 1f)
                        scope.launch { playerSheetAnim.snapTo(next) }
                    }
                },
                onDragStart = {
                    dragging = true
                    scope.launch { playerSheetAnim.stop() }
                },
                onDragEnd = {
                    // 松手：超过 18% 屏高就关，否则回弹
                    val p = playerSheetAnim.value
                    scope.launch {
                        dragging = false
                        if (p < 0.82f) {
                            showPlayer = false
                        }
                        playerSheetAnim.animateTo(
                            targetValue = if (showPlayer) 1f else 0f,
                            animationSpec = androidx.compose.animation.core.spring(
                                dampingRatio = 0.86f,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    }
                },
                onShowQueue = {
                    // 不收起播放页：队列盖在它上面，返回时播放页还在原地，
                    // 不会出现「点一下播放列表，播放页就被收回」的突兀感
                    showQueue = true
                },
            )
        }

        // 播放队列：同样的底部弹出样式
        BottomSheetLayer(
            progress = queueSheet,
            visible = showQueue || queueSheet.value > 0.001f,
            topCornerRadius = 30.dp,
        ) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                QueueScreen(onBack = { showQueue = false })
            }
        }

        // 音源管理
        AnimatedVisibility(
            visible = showSources,
            enter = slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)),
            exit = slideOutVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it } + fadeOut(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)),
        ) {
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                SourcesScreen(
                    sources = state.sources,
                    scanning = state.scanning,
                    librarySize = state.library.tracks.size,
                    lastScanAt = state.library.generatedAt,
                    onBack = { showSources = false },
                    onSave = { vm.setSources(context, it) },
                    onScan = {
                        showSources = false
                        vm.scan(context)
                    },
                    onTest = { s, cb -> vm.testConnection(s, cb) },
                    onBrowse = { s, path, cb -> vm.browseFolders(s, path, cb) },
                    onUpload = { src, folder, uri -> vm.uploadFile(context, src, folder, uri) },
                )
            }
        }
    }
}

@Composable
private fun BottomNavBar(current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val items = listOf(
        Triple("首页", Icons.Rounded.Home, 0),
        Triple("资料库", Icons.Rounded.Album, 1),
        Triple("搜索", Icons.Rounded.Search, 2),
        Triple("设置", Icons.Rounded.Settings, 3),
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (label, icon, index) ->
                val selected = current == index
                val tint by androidx.compose.animation.animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    label = "navTint",
                )
                val scale by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (selected) 1f else 0.95f,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = 320f),
                    label = "navScale",
                )
                // 选中指示器：宽度/透明度都做动画，避免切换时硬跳
                val pillWidth by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (selected) 42.dp else 0.dp,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                    label = "navPillWidth",
                )
                val pillAlpha by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = if (selected) 1f else 0f,
                    animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
                    label = "navPillAlpha",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.scale(scale),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                Modifier
                                    .size(pillWidth, 28.dp)
                                    .background(
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f * pillAlpha),
                                        RoundedCornerShape(14.dp),
                                    ),
                            )
                            Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                            else androidx.compose.ui.text.font.FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "BottomNavBar", showBackground = true, widthDp = 400)
@Composable
private fun PreviewBottomNavBar() {
    WenlioTheme {
        BottomNavBar(current = 0, onSelect = {})
    }
}

/**
 * 按比例压缩自身高度（1f = 原高度，0f = 完全不占位）。
 *
 * 在测量阶段读状态，不经过重组：拖拽时只重新测量 + 重绘，
 * 不会带着整个 Scaffold / 页面内容一起重组。
 */
private fun Modifier.shrinkHeightByState(fraction: () -> Float): Modifier =
    this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0))
        val target = (placeable.height * fraction().coerceIn(0f, 1f)).toInt().coerceAtLeast(0)
        layout(placeable.width, target) {
            placeable.place(0, 0)
        }
    }


