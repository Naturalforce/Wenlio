package com.xxxxlol.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xxxxlol.music.data.MusicLibrary
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.data.WebDavSource
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.screens.AlbumsScreen
import com.xxxxlol.music.ui.screens.ArtistsScreen
import com.xxxxlol.music.ui.screens.GenresScreen
import com.xxxxlol.music.ui.theme.WenlioTheme
import java.io.File

/** 资料库：内部再分专辑 / 歌手 / 流派 */
@Composable
fun LibraryTab(
    library: MusicLibrary,
    artworkResolver: (String) -> File?,
    downloadedIds: Set<String>,
    downloadItems: Map<String, DownloadViewModel.Item>,
    currentTrackId: String?,
    isPlaying: Boolean,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenGenre: (String) -> Unit,
    onOpenTrack: (Track) -> Unit,
    onDownload: (List<Track>) -> Unit,
    onLongPress: (Track) -> Unit = {},
    multiSelectSeed: String? = null,
    onSeedConsumed: () -> Unit = {},
    // section 与三个列表的滚动状态由上层（WenlioApp）持有：
    // 进入专辑/歌手详情时 AnimatedContent 会重建整个 LibraryTab，
    // 状态存在这里会被重置。
    section: Int = 0,
    onSectionChange: (Int) -> Unit = {},
    albumsGridState: androidx.compose.foundation.lazy.grid.LazyGridState? = null,
    artistsListState: androidx.compose.foundation.lazy.LazyListState? = null,
    genresListState: androidx.compose.foundation.lazy.LazyListState? = null,
) {
    val sections = listOf("专辑", "歌手", "流派", "本机音乐")

    // 歌手头像：取该艺人第一张有封面的专辑
    val artistArtwork: (String) -> String? = remember(library) {
        val map = HashMap<String, String>()
        for (album in library.albums) {
            if (!album.hasArtwork) continue
            val id = album.trackIds.firstOrNull() ?: continue
            artworkResolver(id)?.let { map.putIfAbsent(album.artist, it.absolutePath) }
        }
        { name -> map[name] }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEachIndexed { index, label ->
                val selected = section == index
                Surface(
                    onClick = { onSectionChange(index) },
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.height(38.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        AnimatedContent(
            targetState = section,
            transitionSpec = { fadeIn(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium)).togetherWith(fadeOut(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium))) },
            label = "librarySection",
        ) { current ->
            when (current) {
                0 -> AlbumsScreen(library, artworkResolver, onOpenAlbum, state = albumsGridState)
                1 -> ArtistsScreen(library, onOpenArtist, artistArtwork, state = artistsListState)
                2 -> GenresScreen(library, onOpenGenre, state = genresListState)
                else -> {
                    val localTracks = remember(library) {
                        library.tracks.filter { it.sourceId == com.xxxxlol.music.data.LocalLibrary.LOCAL_SOURCE_ID }
                    }
                    if (localTracks.isEmpty()) {
                        EmptyState(
                            icon = Icons.Rounded.Folder,
                            title = "本机还没有音乐",
                            message = "扫到的本机曲目会出现在这里。也可以长按在线曲目多选下载到 Music/wenlio/<文件夹>。",
                        )
                    } else {
                        SelectableTrackList(
                            tracks = localTracks,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            downloadedIds = downloadedIds,
                            downloadItems = downloadItems,
                            onPlay = { index -> onOpenTrack(localTracks[index]) },
                            onDownload = onDownload,
                            seedTrackId = multiSelectSeed,
                            onSeedConsumed = onSeedConsumed,
                            header = {
                                SectionHeader("本机音乐", "${localTracks.size} 首 · 位于 Music/wenlio/")
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 设置：音源管理入口 + 曲库信息 */
@Composable
fun SettingsTab(
    sources: List<WebDavSource>,
    library: MusicLibrary,
    scanning: Boolean,
    cacheSizeLabel: String,
    onClearPlaybackCache: () -> Unit,
    downloadItems: Map<String, DownloadViewModel.Item>,
    onClearDownloads: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    onRescanLocal: () -> Unit,
    onManageSources: () -> Unit,
    onRefresh: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(4.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                SettingRow(
                    icon = { Icon(Icons.Rounded.Router, null, tint = MaterialTheme.colorScheme.primary) },
                    title = "音源管理",
                    subtitle = if (sources.isEmpty()) "还没有配置 WebDAV"
                    else "${sources.size} 个源 · ${sources.sumOf { it.folders.size }} 个文件夹",
                    onClick = onManageSources,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingRow(
                    icon = {
                        Icon(
                            if (scanning) Icons.Rounded.Sync else Icons.Rounded.Refresh,
                            null,
                            tint = MaterialTheme.colorScheme.tertiary,
                        )
                    },
                    title = if (scanning) "正在扫描…" else "刷新曲库",
                    subtitle = "重新扫描 WebDAV，发现新增的音乐",
                    onClick = onRefresh,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingRow(
                    icon = {
                        Icon(Icons.Rounded.PhoneAndroid, null, tint = MaterialTheme.colorScheme.secondary)
                    },
                    title = "扫描本机音乐",
                    subtitle = "扫描公共 Music 目录，包括 Music/wenlio 下已下载的曲目",
                    onClick = onRescanLocal,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                SettingRow(
                    icon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)) },
                    title = "清理播放缓存",
                    subtitle = "当前占用 $cacheSizeLabel，清理后下次播放重新下载",
                    onClick = onClearPlaybackCache,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                // 下载进度：点进独立的下载管理页
                val running = downloadItems.values.count {
                    it.state == DownloadViewModel.Item.State.RUNNING ||
                        it.state == DownloadViewModel.Item.State.QUEUED
                }
                SettingRow(
                    icon = {
                        Icon(
                            Icons.Rounded.Download,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    title = "下载进度",
                    subtitle = when {
                        running > 0 -> "$running 个任务进行中"
                        downloadItems.isNotEmpty() -> "${downloadItems.size} 个任务记录"
                        else -> "暂无下载任务"
                    },
                    onClick = onOpenDownloads,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        DownloadSummaryCard(downloadItems, onClear = onClearDownloads)

        Spacer(Modifier.height(20.dp))
        Text("曲库", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column {
                InfoRow("歌曲", "${library.tracks.size} 首")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                InfoRow("专辑", "${library.albums.size} 张")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                InfoRow("歌手", "${library.artists.size} 位")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                InfoRow("流派", "${library.genres.size} 类")
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                InfoRow("播放缓存", cacheSizeLabel)
            }
        }

    }
}

@Composable
private fun SettingRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) { icon() }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "LibraryTab", showBackground = true, heightDp = 600)
@Composable
private fun PreviewLibraryTab() {
    WenlioTheme {
        LibraryTab(
            library = PreviewData.library,
            artworkResolver = { null },
            downloadedIds = setOf("t1"),
            downloadItems = emptyMap(),
            currentTrackId = "t1",
            isPlaying = true,
            onOpenAlbum = {},
            onOpenArtist = {},
            onOpenGenre = {},
            onOpenTrack = {},
            onDownload = {},
        )
    }
}

@Preview(name = "SettingsTab", showBackground = true, heightDp = 800)
@Composable
private fun PreviewSettingsTab() {
    WenlioTheme {
        SettingsTab(
            sources = PreviewData.sources,
            library = PreviewData.library,
            scanning = false,
            cacheSizeLabel = "128 MB",
            onClearPlaybackCache = {},
            downloadItems = emptyMap(),
            onClearDownloads = {},
            onRescanLocal = {},
            onManageSources = {},
            onRefresh = {},
        )
    }
}
