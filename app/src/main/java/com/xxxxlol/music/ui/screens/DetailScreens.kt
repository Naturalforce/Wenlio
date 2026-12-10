package com.xxxxlol.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xxxxlol.music.data.Album
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.AsyncArtwork
import com.xxxxlol.music.ui.EmptyState
import com.xxxxlol.music.ui.ScrollToTopButton
import com.xxxxlol.music.ui.SectionHeader
import com.xxxxlol.music.ui.TopBarRow
import com.xxxxlol.music.ui.TrackRow
import com.xxxxlol.music.ui.formatTotalDuration
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme
import java.io.File

// ───────────────────────── 专辑详情 ─────────────────────────

@Composable
fun AlbumDetailScreen(
    album: Album,
    library: MusicLibrary,
    artworkResolver: (String) -> File?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onPlayAll: (List<Track>, String) -> Unit,
    onShuffle: (List<Track>, String) -> Unit,
    downloadedIds: Set<String> = emptySet(),
    onLongPress: (Track) -> Unit = {},
) {
    val tracks = library.tracksOf(album)
    val player by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    val art = artworkResolver(tracks.firstOrNull()?.id.orEmpty())

    Column(Modifier.fillMaxSize()) {
        TopBarRow(
            title = album.name,
            subtitle = listOfNotNull(album.artist, album.year?.toString(), "${tracks.size} 首").joinToString(" · "),
            onBack = onBack,
            actions = {
                IconButton(onClick = { onShuffle(tracks, album.name) }) { Icon(Icons.Rounded.Shuffle, "随机播放") }
            },
        )
        // 回到顶部按钮叠在列表右下角（二级页不记录滚动位置）
        Box(Modifier.fillMaxSize()) {
        val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()
        androidx.compose.foundation.lazy.LazyColumn(
            state = pageListState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
        ) {
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(140.dp).clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                                    )
                                )
                            )
                    ) {
                        if (art != null) AsyncArtwork(art.absolutePath, Modifier.fillMaxSize())
                        else Icon(Icons.Rounded.Album, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(56.dp).align(Alignment.Center))
                    }
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        Text(album.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(4.dp))
                        Text(album.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${tracks.size} 首 · ${formatTotalDuration(tracks.sumOf { it.durationMs })}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        )
                    }
                }
            }
            item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FillButton("播放", Icons.Rounded.PlayArrow) { onPlayAll(tracks, album.name) }
                    TextButtonChip("随机", Icons.Rounded.Shuffle) { onShuffle(tracks, album.name) }
                }
            }
            itemsIndexed(tracks) { i, t ->
                TrackRow(
                    index = i,
                    track = t,
                    isCurrent = player.track?.id == t.id,
                    isPlaying = player.isPlaying,
                    showAlbum = false,
                    isDownloaded = t.id in downloadedIds,
                    onClick = { onPlay(tracks, i, album.name) },
                    onLongClick = { onLongPress(t) },
                )
            }
        }
        ScrollToTopButton(
            listState = pageListState,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
        )
        }
    }
}

// ───────────────────────── 歌手详情 ─────────────────────────

@Composable
fun ArtistDetailScreen(
    artistName: String,
    library: MusicLibrary,
    artworkResolver: (String) -> File?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onPlayAll: (List<Track>, String) -> Unit,
    onShuffle: (List<Track>, String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    downloadedIds: Set<String> = emptySet(),
    onLongPress: (Track) -> Unit = {},
) {
    val tracks = library.tracksOfArtist(artistName)
    val albums = library.albumsOfArtist(artistName)
    val player by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
    val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        state = pageListState,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
    ) {
        item {
            TopBarRow(
                title = artistName,
                subtitle = "${albums.size} 张专辑 · ${tracks.size} 首歌曲",
                onBack = onBack,
            )
        }
        item {
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(92.dp).clip(CircleShape)
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        artistName.take(1).uppercase(),
                        style = MaterialTheme.typography.displayLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(18.dp))
                FillButton("播放全部", Icons.Rounded.PlayArrow) { onPlayAll(tracks, artistName) }
                Spacer(Modifier.width(10.dp))
                TextButtonChip("随机", Icons.Rounded.Shuffle) { onShuffle(tracks, artistName) }
            }
        }
        if (albums.isNotEmpty()) {
            item { SectionHeader("专辑") }
            item {
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp)) {
                    items(albums.size) { i ->
                        val album = albums[i]
                        com.xxxxlol.music.ui.AlbumTile(
                            album = album,
                            artworkUri = artworkResolver(album.trackIds.firstOrNull().orEmpty())?.absolutePath,
                            onClick = { onOpenAlbum(album.id) },
                            width = 130,
                        )
                    }
                }
            }
        }
        item { SectionHeader("歌曲", "${tracks.size} 首") }
        itemsIndexed(tracks) { i, t ->
            TrackRow(
                index = i,
                track = t,
                isCurrent = player.track?.id == t.id,
                isPlaying = player.isPlaying,
                isDownloaded = t.id in downloadedIds,
                onClick = { onPlay(tracks, i, artistName) },
                onLongClick = { onLongPress(t) },
            )
        }
    }
    ScrollToTopButton(
        listState = pageListState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    }
}

// ───────────────────────── 流派详情 ─────────────────────────

@Composable
fun GenreDetailScreen(
    genreName: String,
    library: MusicLibrary,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int, String) -> Unit,
    onPlayAll: (List<Track>, String) -> Unit,
    onShuffle: (List<Track>, String) -> Unit,
    downloadedIds: Set<String> = emptySet(),
    onLongPress: (Track) -> Unit = {},
) {
    val tracks = library.tracksOfGenre(genreName)
    val player by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
    val pageListState = androidx.compose.foundation.lazy.rememberLazyListState()
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        state = pageListState,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp),
    ) {
        item {
            TopBarRow(
                title = genreName,
                subtitle = "${tracks.size} 首 · ${formatTotalDuration(tracks.sumOf { it.durationMs })}",
                onBack = onBack,
            )
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FillButton("播放", Icons.Rounded.PlayArrow) { onPlayAll(tracks, genreName) }
                TextButtonChip("随机", Icons.Rounded.Shuffle) { onShuffle(tracks, genreName) }
            }
        }
        itemsIndexed(tracks) { i, t ->
            TrackRow(
                index = i,
                track = t,
                isCurrent = player.track?.id == t.id,
                isPlaying = player.isPlaying,
                isDownloaded = t.id in downloadedIds,
                onClick = { onPlay(tracks, i, genreName) },
                onLongClick = { onLongPress(t) },
            )
        }
    }
    ScrollToTopButton(
        listState = pageListState,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 108.dp),
    )
    }
}

// ───────────────────────── 搜索 ─────────────────────────

@Composable
fun SearchScreen(
    library: MusicLibrary,
    onPlay: (List<Track>, Int, String) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val results = remember(query, library.generatedAt) { library.search(query) }
    val player by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索歌曲、歌手、专辑") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (query.isBlank()) {
            EmptyState(Icons.Rounded.Search, "搜索你的音乐库", "输入歌名、歌手或专辑名开始查找，支持中文与英文。")
        } else if (results.isEmpty()) {
            EmptyState(Icons.Rounded.Search, "没有结果", "试试其他关键词，或刷新曲库同步新添加的音乐。")
        } else {
            androidx.compose.foundation.lazy.LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp)) {
                itemsIndexed(results) { i, t ->
                    TrackRow(
                        index = i,
                        track = t,
                        isCurrent = player.track?.id == t.id,
                        isPlaying = player.isPlaying,
                        onClick = { onPlay(results, i, "搜索结果") },
                    )
                }
            }
        }
    }
}

// ───────────────────────── 播放队列 ─────────────────────────

@Composable
fun QueueScreen(onBack: () -> Unit) {
    val queue by PlayerHolder.queue.collectAsStateWithLifecycle()
    val playing by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopBarRow(title = "播放队列", subtitle = "${queue.size} 首", onBack = onBack)
        if (queue.isEmpty()) {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "队列是空的", "从专辑或流派里挑一首歌开始播放吧。")
        } else {
            androidx.compose.foundation.lazy.LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 100.dp)) {
                itemsIndexed(queue) { i, t ->
                    TrackRow(
                        index = i,
                        track = t,
                        isCurrent = playing.track?.id == t.id,
                        isPlaying = playing.isPlaying,
                        onClick = { PlayerHolder.playQueue(queue, i, "播放队列") },
                    )
                }
            }
        }
    }
}

// ───────────────────────── 小组件 ─────────────────────────

@Composable
fun FillButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.height(42.dp),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun TextButtonChip(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        modifier = Modifier.height(42.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "AlbumDetailScreen", showBackground = true, heightDp = 600)
@Composable
private fun PreviewAlbumDetailScreen() {
    WenlioTheme {
        AlbumDetailScreen(
            album = PreviewData.albums.first(),
            library = PreviewData.library,
            artworkResolver = { null },
            onBack = {},
            onPlay = { _, _, _ -> },
            onPlayAll = { _, _ -> },
            onShuffle = { _, _ -> },
        )
    }
}

@Preview(name = "ArtistDetailScreen", showBackground = true, heightDp = 600)
@Composable
private fun PreviewArtistDetailScreen() {
    WenlioTheme {
        ArtistDetailScreen(
            artistName = "YOASOBI",
            library = PreviewData.library,
            artworkResolver = { null },
            onBack = {},
            onPlay = { _, _, _ -> },
            onPlayAll = { _, _ -> },
            onShuffle = { _, _ -> },
            onOpenAlbum = {},
        )
    }
}

@Preview(name = "GenreDetailScreen", showBackground = true, heightDp = 600)
@Composable
private fun PreviewGenreDetailScreen() {
    WenlioTheme {
        GenreDetailScreen(
            genreName = "流行",
            library = PreviewData.library,
            onBack = {},
            onPlay = { _, _, _ -> },
            onPlayAll = { _, _ -> },
            onShuffle = { _, _ -> },
        )
    }
}

@Preview(name = "SearchScreen", showBackground = true, heightDp = 500)
@Composable
private fun PreviewSearchScreen() {
    WenlioTheme {
        SearchScreen(
            library = PreviewData.library,
            onPlay = { _, _, _ -> },
            onOpenAlbum = {},
        )
    }
}

@Preview(name = "FillButton", showBackground = true)
@Composable
private fun PreviewFillButton() {
    WenlioTheme {
        Surface {
            FillButton(
                label = "全部播放",
                icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                onClick = {},
            )
        }
    }
}

@Preview(name = "TextButtonChip", showBackground = true)
@Composable
private fun PreviewTextButtonChip() {
    WenlioTheme {
        Surface {
            TextButtonChip(
                label = "随机播放",
                icon = androidx.compose.material.icons.Icons.Rounded.Shuffle,
                onClick = {},
            )
        }
    }
}
