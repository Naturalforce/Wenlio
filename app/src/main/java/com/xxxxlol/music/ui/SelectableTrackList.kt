package com.xxxxlol.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.screens.FillButton
import com.xxxxlol.music.ui.screens.TextButtonChip
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 可多选的曲目列表：长按进入选择模式，支持全选与批量下载。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SelectableTrackList(
    tracks: List<Track>,
    currentTrackId: String?,
    isPlaying: Boolean,
    downloadedIds: Set<String>,
    downloadItems: Map<String, DownloadViewModel.Item>,
    onPlay: (index: Int) -> Unit,
    onDownload: (List<Track>) -> Unit,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    seedTrackId: String? = null,
    onSeedConsumed: () -> Unit = {},
) {
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }

    // 从长按菜单进来时：自动进入多选，并预选目标曲目
    LaunchedEffect(seedTrackId) {
        seedTrackId?.let { id ->
            selecting = true
            selected = setOf(id)
            onSeedConsumed()
        }
    }

    BackHandler(enabled = selecting) { selecting = false; selected = emptySet() }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(bottom = if (selecting) 96.dp else 96.dp),
        ) {
            header?.let { item { it() } }

            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                val isSelected = track.id in selected
                val dl = downloadItems[track.id]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else Color.Transparent
                        )
                        .combinedClickable(
                            onClick = {
                                if (selecting) {
                                    selected = if (isSelected) selected - track.id else selected + track.id
                                } else {
                                    onPlay(index)
                                }
                            },
                            onLongClick = {
                                selecting = true
                                selected = selected + track.id
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selecting) {
                        SelectionCircle(checked = isSelected)
                        Spacer(Modifier.width(10.dp))
                    } else {
                        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                            if (track.id == currentTrackId) {
                                EqualizerBars(playing = isPlaying, color = MaterialTheme.colorScheme.primary)
                            } else {
                                Text(
                                    (track.trackNo ?: (index + 1)).toString().padStart(2, '0'),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                    }

                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (track.id == currentTrackId) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${track.artist} · ${track.album}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 下载状态
                    when {
                        track.localUri != null -> LocalBadge()
                        dl?.state == DownloadViewModel.Item.State.RUNNING -> CircularProgressIndicator(
                            progress = { if (dl.progress < 0f) 0f else dl.progress },
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        dl?.state == DownloadViewModel.Item.State.QUEUED -> Icon(
                            Icons.Rounded.Download, "排队中",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(18.dp),
                        )
                        dl?.state == DownloadViewModel.Item.State.FAILED -> Icon(
                            Icons.Rounded.ErrorOutline, "下载失败",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                        track.id in downloadedIds || dl?.state == DownloadViewModel.Item.State.DONE -> Icon(
                            Icons.Rounded.DownloadDone, "已下载",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )
                        else -> {}
                    }

                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDuration(track.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = selecting,
            enter = slideInVertically(androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)) { it } + fadeIn(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium)),
            exit = slideOutVertically(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium)) { it } + fadeOut(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 12.dp,
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selecting = false; selected = emptySet() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "退出多选")
                        }
                        Text(
                            "已选 ${selected.size} 首",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButtonChip("全选", Icons.Rounded.SelectAll) {
                            selected = tracks.map { it.id }.toSet()
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    FillButton("下载到本机", Icons.Rounded.Download) {
                        val picked = tracks.filter { it.id in selected }
                        onDownload(picked)
                        selecting = false
                        selected = emptySet()
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalBadge() {
    Surface(
        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f),
        shape = RoundedCornerShape(6.dp),
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(3.dp))
            Text("本地", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, fontSize = 9.sp)
        }
    }
}

/** 下载任务总览卡片（设置页/首页用） */
@Composable
fun DownloadSummaryCard(
    items: Map<String, DownloadViewModel.Item>,
    onClear: () -> Unit,
) {
    if (items.isEmpty()) return
    val running = items.values.count { it.state == DownloadViewModel.Item.State.RUNNING || it.state == DownloadViewModel.Item.State.QUEUED }
    val done = items.values.count { it.state == DownloadViewModel.Item.State.DONE }
    val failed = items.values.count { it.state == DownloadViewModel.Item.State.FAILED }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Download, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        running > 0 -> "正在下载 $running 首"
                        failed > 0 -> "完成 $done 首 · 失败 $failed 首"
                        else -> "已下载 $done 首"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (running == 0) {
                    Text("清除", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(8.dp))
                            .combinedClickable(onClick = onClear, onLongClick = onClear)
                            .padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
            if (running > 0) {
                val current = items.values.firstOrNull { it.state == DownloadViewModel.Item.State.RUNNING }
                Spacer(Modifier.height(8.dp))
                if (current != null) {
                    Text(
                        current.title,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { if (current.progress < 0f) 0f else current.progress },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "SelectableTrackList", showBackground = true, heightDp = 500)
@Composable
private fun PreviewSelectableTrackList() {
    WenlioTheme {
        SelectableTrackList(
            tracks = PreviewData.tracks,
            currentTrackId = "t1",
            isPlaying = true,
            downloadedIds = setOf("t2"),
            downloadItems = emptyMap(),
            onPlay = {},
            onDownload = {},
        )
    }
}

@Preview(name = "DownloadSummaryCard", showBackground = true)
@Composable
private fun PreviewDownloadSummaryCard() {
    WenlioTheme {
        DownloadSummaryCard(
            items = mapOf(
                "t1" to com.xxxxlol.music.ui.DownloadViewModel.Item(
                    trackId = "t1",
                    title = "夜に駆ける",
                    folder = "Default",
                    state = com.xxxxlol.music.ui.DownloadViewModel.Item.State.RUNNING,
                    progress = 0.42f,
                ),
                "t2" to com.xxxxlol.music.ui.DownloadViewModel.Item(
                    trackId = "t2",
                    title = "Biri-Biri",
                    folder = "Default",
                    state = com.xxxxlol.music.ui.DownloadViewModel.Item.State.QUEUED,
                    progress = 0f,
                ),
            ),
            onClear = {},
        )
    }
}
