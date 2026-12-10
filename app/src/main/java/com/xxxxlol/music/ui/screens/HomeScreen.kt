package com.xxxxlol.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.ScanProgress
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.AlbumTile
import com.xxxxlol.music.ui.EmptyState
import com.xxxxlol.music.ui.EqualizerBars
import com.xxxxlol.music.ui.ScanProgressCard
import com.xxxxlol.music.ui.ScrollToTopButton
import com.xxxxlol.music.ui.SectionHeader
import com.xxxxlol.music.ui.TrackRow
import com.xxxxlol.music.ui.formatTotalDuration
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme
import com.xxxxlol.music.util.AlphabetIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** 首页「全部歌曲」排序：点一下循环切换 */
enum class AllSongsSort(val label: String, val ascending: Boolean) {
    TITLE_ASC("歌名", true),
    TITLE_DESC("歌名", false),
    ARTIST_ASC("歌手", true),
    ARTIST_DESC("歌手", false);

    fun next(): AllSongsSort = entries[(ordinal + 1) % entries.size]

    /** 排序时同字母内英文在上、中文在下，组内再按另一维做次级排序 */
    fun apply(tracks: List<Track>): List<Track> {
        val order = com.xxxxlol.music.util.ChineseTextOrder.comparator()
        val byTitle = this == TITLE_ASC || this == TITLE_DESC
        val keyOf: (Track) -> String = if (byTitle) { t -> t.title } else { t -> t.artist }
        val initials = HashMap<String, Char>()
        fun initialOf(s: String): Char =
            initials.getOrPut(s) { com.xxxxlol.music.util.AlphabetIndex.initial(s) }
        val letterOrder = "ABCDEFGHIJKLMNOPQRSTUVWXYZ#"
        fun rank(c: Char): Int = letterOrder.indexOf(c).let { if (it < 0) 26 else it }

        val base = Comparator<Track> { a, b ->
            val ka = keyOf(a)
            val kb = keyOf(b)
            // 1) 首字母分组（没有歌曲的字母不会出现在滚动条里）
            val ra = rank(initialOf(ka))
            val rb = rank(initialOf(kb))
            if (ra != rb) return@Comparator ra.compareTo(rb)
            // 2) 同一首字母：英文在前，中文在后，其它字符最后
            val ta = com.xxxxlol.music.util.ChineseTextOrder.tier(ka)
            val tb = com.xxxxlol.music.util.ChineseTextOrder.tier(kb)
            if (ta != tb) return@Comparator ta.compareTo(tb)
            // 3) 同组内按拼音/字母序，再以标题兑底
            val c = order.compare(ka, kb)
            if (c != 0) return@Comparator c
            order.compare(a.title, b.title)
        }
        return if (ascending) tracks.sortedWith(base) else tracks.sortedWith(base.reversed())
    }
}

/** 首页：最近加入 + 专辑横向滚动 + 全部歌曲 */
@Composable
fun HomeScreen(
    library: MusicLibrary,
    scanning: Boolean,
    progress: ScanProgress?,
    newTrackIds: Set<String>,
    artworkResolver: (String) -> File?,
    locateRequest: Pair<String, Long>? = null,
    onLocateConsumed: () -> Unit = {},
    onPlay: (List<Track>, Int, String) -> Unit,
    onPlayAll: (List<Track>, String) -> Unit,
    onShuffleAll: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenTrack: (Track) -> Unit,
    onOpenSetup: () -> Unit,
    downloadedIds: Set<String> = emptySet(),
    onLongPress: (Track) -> Unit = {},
    onDownloadAll: () -> Unit = {},
) {
    val player by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    val currentId = player.track?.id
    val context = androidx.compose.ui.platform.LocalContext.current

    // 全部歌曲排序：歌名升/降 → 歌手升/降 循环
    var sortMode by remember {
        val saved = com.xxxxlol.music.data.Prefs.readSort(
            context,
            AllSongsSort.TITLE_ASC.name,
        )
        mutableStateOf(
            runCatching { AllSongsSort.valueOf(saved) }.getOrDefault(AllSongsSort.TITLE_ASC)
        )
    }
    val sortedTracks = remember(library.tracks, sortMode) { sortMode.apply(library.tracks) }

    if (library.isEmpty) {
        Column(Modifier.fillMaxSize()) {
            if (scanning) {
                Spacer(Modifier.height(80.dp))
                ScanProgressCard(progress)
            } else {
                EmptyState(
                    icon = Icons.Rounded.MusicNote,
                    title = "还没有音乐",
                    message = "连接你的 WebDAV 服务器，选择一个音乐文件夹，我会为你整理专辑、歌手和流派。",
                    actionLabel = "配置 WebDAV",
                    onAction = onOpenSetup,
                )
            }
        }
        return
    }

    val recent = library.tracks
        .sortedByDescending { it.id }
        .take(6)
    val albums = library.albums

    // 「全部歌曲」的滚动状态：供定位到当前播放用
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    var highlightId by remember { mutableStateOf<String?>(null) }

    // A-Z 分组：与 sortedTracks 完全一致，只保留有歌曲的首字母
    val sections = remember(sortedTracks, sortMode) {
        val keyOf: (Track) -> String =
            if (sortMode == AllSongsSort.TITLE_ASC || sortMode == AllSongsSort.TITLE_DESC) {
                { it.title }
            } else {
                { it.artist }
            }
        val result = ArrayList<Pair<Char, Int>>()
        var last: Char? = null
        sortedTracks.forEachIndexed { i, t ->
            val letter = AlphabetIndex.initial(keyOf(t))
            if (letter != last) {
                result.add(letter to i)
                last = letter
            }
        }
        result
    }
    // 全部歌曲列表在 LazyColumn 里的起始下标：hero + 可选扫描/新加入 + 6 个固定区块 + 标题
    val extrasBeforeSongs =
        (if (scanning) 1 else 0) + (if (newTrackIds.isNotEmpty()) 1 else 0)
    val songsStart = 8 + extrasBeforeSongs

    // 收到定位请求：把目标行滚到靠上的位置并闪一下背景
    LaunchedEffect(locateRequest, songsStart) {
        val targetId = locateRequest?.first ?: return@LaunchedEffect
        val idx = sortedTracks.indexOfFirst { it.id == targetId }
        if (idx < 0) return@LaunchedEffect
        // 「全部歌曲」标题之后的第 idx 行；前面的 hero/新加入/专辑/歌手都要计入
        val targetItem = (songsStart + idx).coerceAtLeast(0)
        // 从当前位置连续滚过去（带动画），不要先 scrollToItem 瞬移，
        // 否则看起来像「从顶部定位过去」
        listState.animateScrollToItem(targetItem, scrollOffset = 8)
        highlightId = targetId
        kotlinx.coroutines.delay(1800)
        if (highlightId == targetId) highlightId = null
        onLocateConsumed()
    }

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 96.dp),
    ) {
        item {
            HeroHeader(
                library = library,
                onShuffleAll = onShuffleAll,
                scanning = scanning,
            )
        }
        if (scanning) {
            item { ScanProgressCard(progress) }
        }
        if (newTrackIds.isNotEmpty()) {
            item {
                SectionHeader("新加入", "${newTrackIds.size} 首新歌")
                Column(Modifier.padding(horizontal = 8.dp)) {
                    library.tracks.filter { it.id in newTrackIds }.take(5).forEachIndexed { i, t ->
                        TrackRow(
                            index = i,
                            track = t,
                            isCurrent = t.id == currentId,
                            isPlaying = player.isPlaying,
                            isNew = true,
                            modifier = Modifier.padding(end = 6.dp),
                            onClick = { onOpenTrack(t) },
                        )
                    }
                }
            }
        }
        item {
            SectionHeader("专辑", "${library.albums.size} 张")
        }
        item {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(albums, key = { it.id }) { album ->
                    AlbumTile(
                        album = album,
                        artworkUri = artworkResolver(album.trackIds.firstOrNull().orEmpty())?.absolutePath,
                        onClick = { onOpenAlbum(album.id) },
                    )
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
        item { SectionHeader("歌手", "${library.artists.size} 位") }
        item {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 26.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(library.artists.take(20), key = { it.id }) { artist ->
                    ArtistChip(name = artist.name, count = artist.trackCount, onClick = { onOpenArtist(artist.name) })
                }
            }
        }
        item { Spacer(Modifier.height(10.dp)) }
        item {
            SectionHeader(
                title = "全部歌曲",
                subtitle = "${library.tracks.size} 首 · ${formatTotalDuration(library.tracks.sumOf { it.durationMs })}",
                action = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // 点一下换一种排序：歌名↑ → 歌名↓ → 歌手↑ → 歌手↓
                        Surface(
                            onClick = {
                                sortMode = sortMode.next()
                                // 排序方式写入偏好，下次启动恢复
                                com.xxxxlol.music.data.Prefs.writeSort(context, sortMode.name)
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (sortMode.ascending) Icons.Rounded.ArrowUpward
                                    else Icons.Rounded.ArrowDownward,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    sortMode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }, 
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        itemsIndexed(sortedTracks, key = { _, t -> t.id }) { index, track ->
            val flash = highlightId == track.id
            androidx.compose.foundation.layout.Box(
                Modifier.background(
                    if (flash) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                    else Color.Transparent
                )
            ) {
                TrackRow(
                    index = index,
                    track = track,
                    isCurrent = track.id == currentId,
                    isPlaying = player.isPlaying,
                    isNew = track.id in newTrackIds,
                    isDownloaded = track.id in downloadedIds,
                    modifier = Modifier.padding(end = 14.dp),
                    onClick = { onPlay(sortedTracks, index, "全部歌曲 · ${sortMode.label}") },
                    onLongClick = { onLongPress(track) },
                )
            }
        }
    }
    ScrollToTopButton(
        listState = listState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    AlphabetBar(
        letters = sections.map { it.first },
        backgroundColor = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .systemGestureExclusion()
            .width(22.dp)
            .fillMaxHeight(),
        onSelect = { index ->
            sections.getOrNull(index)?.let { (_, first) ->
                scrollScope.launch { listState.scrollToItem(songsStart + first) }
            }
        },
    )
    }
}

/**
 * 首页右侧 A-Z 索引条：纯色背景、垂直居中、只显示有歌曲的字母。
 * 拖动/点击定位到对应首字母的第一首，并在左侧气泡显示当前字母。
 */
@Composable
private fun AlphabetBar(
    letters: List<Char>,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    if (letters.isEmpty()) return
    var lettersHeightPx by remember { mutableIntStateOf(0) }
    var activeIndex by remember { mutableIntStateOf(-1) }
    var tapToken by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    fun indexAt(y: Float): Int {
        if (lettersHeightPx <= 0) return -1
        return ((y / lettersHeightPx) * letters.size).toInt().coerceIn(0, letters.size - 1)
    }

    fun select(y: Float) {
        val i = indexAt(y)
        if (i < 0) return
        if (i != activeIndex) {
            activeIndex = i
            onSelect(i)
        }
    }

    Box(
        modifier = modifier.background(backgroundColor),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .onSizeChanged { lettersHeightPx = it.height }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        select(down.position.y)
                        down.consume()
                        val token = ++tapToken
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            select(change.position.y)
                            change.consume()
                        }
                        // 松手后稍微停留，点击也能看清气泡
                        scope.launch {
                            delay(650)
                            if (token == tapToken) activeIndex = -1
                        }
                    }
                }
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            letters.forEachIndexed { i, c ->
                Text(
                    c.toString(),
                    modifier = Modifier.height(18.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 13.sp,
                    color = if (i == activeIndex) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    fontWeight = if (i == activeIndex) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        if (activeIndex in letters.indices) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = (-72).dp)
                    .size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        letters[activeIndex].toString(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroHeader(
    library: MusicLibrary,
    onShuffleAll: () -> Unit,
    scanning: Boolean,
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 26.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        primary.copy(alpha = 0.92f),
                        secondary.copy(alpha = 0.86f),
                    )
                )
            )
            .padding(22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // 不再重复标题（顶部已有品牌栏），这里只放曲库概况
                Text(
                    "${library.tracks.size} 首歌曲",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${library.albums.size} 张专辑 · ${library.artists.size} 位歌手",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
            // 扫描中才显示进度指示；刷新入口只在设置页，避免误触
            if (scanning) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.18f),
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        EqualizerBars(playing = true, color = Color.White)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                onClick = onShuffleAll,
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                contentColor = primary,
                modifier = Modifier.height(44.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("随机播放", fontWeight = FontWeight.SemiBold)
                }
            }
            Surface(
                onClick = { },
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.16f),
                contentColor = Color.White,
                modifier = Modifier.height(44.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("共 ${library.genres.size} 种流派", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun ArtistChip(name: String, count: Int, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        )
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.take(1).uppercase(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count 首", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "HomeScreen", showBackground = true, heightDp = 700)
@Composable
private fun PreviewHomeScreen() {
    WenlioTheme {
        HomeScreen(
            library = PreviewData.library,
            scanning = false,
            progress = null,
            newTrackIds = setOf("t1"),
            artworkResolver = { null },
            onPlay = { _, _, _ -> },
            onPlayAll = { _, _ -> },
            onShuffleAll = {},
            onOpenAlbum = {},
            onOpenArtist = {},
            onOpenTrack = {},
            onOpenSetup = {},
        )
    }
}

@Preview(name = "ArtistChip", showBackground = true)
@Composable
private fun PreviewArtistChip() {
    WenlioTheme {
        Surface {
            ArtistChip(name = "YOASOBI", count = 12, onClick = {})
        }
    }
}
