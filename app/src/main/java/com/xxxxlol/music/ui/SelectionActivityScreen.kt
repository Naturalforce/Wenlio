package com.xxxxlol.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.xxxxlol.music.data.DownloadManager
import com.xxxxlol.music.player.SelectionPayload
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 多选下载页（独立 Activity）。
 *
 * 顶部：返回 + 标题「选择歌曲」+ 全选 + 「下载」
 * 列表：每项左侧勾选框；已在本地（下载目录或缓存）的显示已下载标记且默认勾选。
 */
@Composable
fun SelectionActivityScreen(
    onFinish: () -> Unit,
    vm: DownloadViewModel = viewModel(),
) {
    val context = LocalContext.current
    val payload = remember { SelectionPayload.take() }
    val tracks = payload?.tracks ?: emptyList()
    val title = payload?.title ?: "选择歌曲"

    val downloadState by vm.state.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }

    // 本地已有（下载目录 + 缓存）的曲目
    var localIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(tracks) {
        val ids = withContext(Dispatchers.IO) {
            DownloadManager.localAvailableIds(context, tracks)
        }
        localIds = ids
        // 默认把「本地已有」的全部选上，方便直接「下载」补齐其余
        vm.refreshDownloaded(context, tracks)
    }

    val listState = rememberLazyListState()
    val allSelected = tracks.isNotEmpty() && selected.size == tracks.size

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        // 顶栏
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onFinish) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
            }
            Column(Modifier.weight(1f)) {
                Text("选择歌曲", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    if (selected.isEmpty()) title else "已选 ${selected.size} / ${tracks.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 删除本地（不影响服务器）
            val localIdsInSelection = tracks.filter { it.id in selected }.count {
                it.localUri != null || it.id in localIds
            }
            IconButton(
                onClick = {
                    val picked = tracks.filter { it.id in selected && (it.localUri != null || it.id in localIds) }
                    if (picked.isNotEmpty()) {
                        picked.forEach { t ->
                            vm.deleteLocal(context, t) {
                                localIds = localIds - t.id
                            }
                        }
                        selected = selected - picked.map { it.id }.toSet()
                    }
                },
                enabled = localIdsInSelection > 0,
            ) {
                Icon(
                    Icons.Rounded.DeleteSweep,
                    "删除本地",
                    tint = if (localIdsInSelection > 0) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                )
            }

            // 删除服务器（危险，弹确认）
            var confirmDelete by remember { mutableStateOf(false) }
            IconButton(
                onClick = { confirmDelete = true },
                enabled = selected.isNotEmpty(),
            ) {
                Icon(
                    Icons.Rounded.DeleteForever,
                    "从服务器删除",
                    tint = if (selected.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                )
            }
            if (confirmDelete) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { confirmDelete = false },
                    title = { Text("从服务器删除？") },
                    text = {
                        Text("将永久删除选中的 ${selected.size} 首歌曲的源文件，无法恢复。")
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            confirmDelete = false
                            val picked = tracks.filter { it.id in selected }
                            val lib = com.xxxxlol.music.player.PlayerHolder.library
                                ?: com.xxxxlol.music.data.MusicLibrary.EMPTY
                            picked.forEach { t -> vm.deleteRemote(context, lib, t) { _, _ -> } }
                            onFinish()
                        }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { confirmDelete = false }) {
                            Text("取消")
                        }
                    },
                )
            }

            Button(
                onClick = {
                    val picked = tracks.filter { it.id in selected }
                    if (picked.isNotEmpty()) {
                        vm.enqueue(
                            context,
                            com.xxxxlol.music.player.PlayerHolder.library
                                ?: com.xxxxlol.music.data.MusicLibrary.EMPTY,
                            picked,
                        ) { /* 完成回调：不需要，任务在下载管理里看 */ }
                        // 立即返回：下载在后台继续，用户可到设置→下载进度查看
                        onFinish()
                    }
                },
                enabled = selected.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("下载")
            }
        }

        // 全选栏
        Row(
            Modifier.fillMaxWidth().clickable {
                selected = if (allSelected) emptySet() else tracks.map { it.id }.toSet()
            }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionCircle(checked = allSelected)
            Spacer(Modifier.width(12.dp))
            Text("全选", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            Text(
                "共 ${tracks.size} 首",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                val checked = track.id in selected
                val isLocal = track.id in localIds
                val item = downloadState.items[track.id]
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                            else androidx.compose.ui.graphics.Color.Transparent
                        )
                        .clickable {
                            selected = if (checked) selected - track.id else selected + track.id
                        }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectionCircle(checked = checked)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                track.title,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (isLocal) {
                                Spacer(Modifier.width(6.dp))
                                Icon(
                                    Icons.Rounded.DownloadDone,
                                    "已在本地",
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            "${track.artist} · ${track.album}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    when (item?.state) {
                        DownloadViewModel.Item.State.RUNNING -> CircularProgressIndicator(
                            progress = { if (item.progress < 0f) 0f else item.progress },
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        DownloadViewModel.Item.State.DONE -> Icon(
                            Icons.Rounded.Check,
                            "已完成",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "SelectionActivityScreen", showBackground = true, widthDp = 400, heightDp = 300)
@Composable
private fun PreviewSelectionActivityScreen() {
    WenlioTheme {
        Surface {
            SelectionActivityScreen(onFinish = {})
        }
    }
}

@Preview(name = "SelectionBox", showBackground = true)
@Composable
private fun PreviewSelectionBox() {
    WenlioTheme {
        Surface {
            androidx.compose.foundation.layout.Row(
                Modifier.padding(12.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
            ) {
                SelectionCircle(checked = true)
                SelectionCircle(checked = false)
            }
        }
    }
}
