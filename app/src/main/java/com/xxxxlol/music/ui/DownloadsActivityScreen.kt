package com.xxxxlol.music.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Pending
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xxxxlol.music.player.PlayerHolder

/**
 * 下载管理页：逐条展示下载任务的实时进度，支持单个/全部暂停与取消。
 */
@Composable
fun DownloadsActivityScreen(
    onBack: () -> Unit,
    vm: DownloadViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val library = PlayerHolder.library ?: com.xxxxlol.music.data.MusicLibrary.EMPTY

    // 按入队序号排序：暂停/恢复/完成都不会改变位置，
    // 只有取消或清除已完成后才真的从列表里消失。
    val items = state.items.values.sortedBy { it.seq }

    val activeCount = items.count {
        it.state == DownloadViewModel.Item.State.RUNNING || it.state == DownloadViewModel.Item.State.QUEUED
    }
    val pausedCount = items.count { it.state == DownloadViewModel.Item.State.PAUSED }

    Column(Modifier.fillMaxSize()) {
        TopBarRow(
            title = "下载管理",
            subtitle = when {
                activeCount > 0 -> "$activeCount 个进行中" +
                    if (pausedCount > 0) " · $pausedCount 个已暂停" else ""

                pausedCount > 0 -> "$pausedCount 个已暂停"
                items.isEmpty() -> "暂无下载任务"
                else -> "${state.doneCount} 完成 · ${state.failedCount} 失败"
            },
            onBack = onBack,
        )

        // 全局操作
        if (items.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeCount > 0) {
                    ActionChip(
                        text = "全部暂停",
                        icon = Icons.Rounded.Pause,
                        onClick = { vm.pauseAll() },
                    )
                }
                if (pausedCount > 0) {
                    ActionChip(
                        text = "全部继续",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = { vm.resumeAll(context, library) },
                    )
                }
                if (activeCount > 0 || pausedCount > 0) {
                    ActionChip(
                        text = "全部取消",
                        icon = Icons.Rounded.Close,
                        onClick = { vm.cancelAll(context) },
                    )
                }
                Spacer(Modifier.weight(1f))
                if (!state.running && (state.doneCount > 0 || state.failedCount > 0)) {
                    ActionChip(
                        text = "清除已完成",
                        icon = null,
                        onClick = { vm.clearFinished() },
                    )
                }
            }
        }

        if (items.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Download,
                title = "没有下载任务",
                message = "长按歌曲选择下载，任务会实时显示在这里。",
            )
            return@Column
        }

        // 总体进度
        val total = items.count { it.state != DownloadViewModel.Item.State.FAILED }
        val done = items.count { it.state == DownloadViewModel.Item.State.DONE }
        if (total > 0) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                LinearProgressIndicator(
                    progress = { done.toFloat() / total },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "$done / $total",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items, key = { it.trackId }) { item ->
                DownloadRow(
                    item = item,
                    onPause = { vm.pause(item.trackId) },
                    onResume = { vm.resume(context, library, item.trackId) },
                    onCancel = { vm.cancel(context, item.trackId) },
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ActionChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun DownloadViewModel.Item.State.rank(): Int = when (this) {
    DownloadViewModel.Item.State.RUNNING -> 0
    DownloadViewModel.Item.State.QUEUED -> 1
    DownloadViewModel.Item.State.PAUSED -> 2
    DownloadViewModel.Item.State.DONE -> 3
    DownloadViewModel.Item.State.FAILED -> 4
}

@Composable
private fun DownloadRow(
    item: DownloadViewModel.Item,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    when (item.state) {
                        DownloadViewModel.Item.State.RUNNING -> CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )

                        DownloadViewModel.Item.State.QUEUED -> Icon(
                            Icons.Rounded.Pending, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )

                        DownloadViewModel.Item.State.PAUSED -> Icon(
                            Icons.Rounded.Pause, null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )

                        DownloadViewModel.Item.State.DONE -> Icon(
                            Icons.Rounded.CheckCircle, null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp),
                        )

                        DownloadViewModel.Item.State.FAILED -> Icon(
                            Icons.Rounded.ErrorOutline, null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append(statusLabel(item.state))
                            if (item.folder.isNotBlank()) append(" · ${item.folder}")
                            if (item.state == DownloadViewModel.Item.State.RUNNING && item.progress >= 0f) {
                                append(" · ${(item.progress * 100).toInt()}%")
                            }
                            if (item.state == DownloadViewModel.Item.State.RUNNING && item.message.isNotBlank()) {
                                append(" · ${item.message}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 每个任务的暂停/继续 + 取消
                when (item.state) {
                    DownloadViewModel.Item.State.RUNNING,
                    DownloadViewModel.Item.State.QUEUED,
                    -> {
                        IconButton(onClick = onPause, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Pause, "暂停",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Close, "取消",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    DownloadViewModel.Item.State.PAUSED -> {
                        IconButton(onClick = onResume, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.PlayArrow, "继续",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Close, "取消",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    else -> {
                        IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Close, "移除记录",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // 进度条：下载中实时；暂停时显示已完成的百分比
            if (item.state == DownloadViewModel.Item.State.RUNNING) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.padding(end = 10.dp)) {
                    if (item.progress >= 0f) {
                        val animated by animateFloatAsState(
                            targetValue = item.progress.coerceIn(0f, 1f),
                            animationSpec = tween(220, easing = LinearEasing),
                            label = "dlProgress",
                        )
                        LinearProgressIndicator(
                            progress = { animated },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }
            } else if (item.state == DownloadViewModel.Item.State.PAUSED) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.padding(end = 10.dp)) {
                    LinearProgressIndicator(
                        progress = { item.progress.coerceIn(0f, 1f).takeIf { it >= 0f } ?: 0f },
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                    )
                }
            }

            if (item.state == DownloadViewModel.Item.State.FAILED && item.message.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    item.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun statusLabel(state: DownloadViewModel.Item.State): String = when (state) {
    DownloadViewModel.Item.State.QUEUED -> "排队中"
    DownloadViewModel.Item.State.RUNNING -> "下载中"
    DownloadViewModel.Item.State.PAUSED -> "已暂停"
    DownloadViewModel.Item.State.DONE -> "已完成"
    DownloadViewModel.Item.State.FAILED -> "失败"
}
