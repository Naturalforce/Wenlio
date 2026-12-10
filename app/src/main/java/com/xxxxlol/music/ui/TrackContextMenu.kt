package com.xxxxlol.music.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.xxxxlol.music.data.LibraryRepository
import com.xxxxlol.music.data.Track
import java.io.File

/**
 * 长按歌曲弹出的菜单。
 *
 * 顶部是完整曲目信息：封面 + 歌名 / 作者 / 专辑 / 格式 / 时长 / 流派 / 年份 / 文件。
 * 布局紧凑但所有字段都给全，长文本折行而不是省略。
 */
@Composable
fun TrackContextMenu(
    track: Track,
    isDownloaded: Boolean,
    /** 仅缓存（未下载）到本机：打橙色勾，且仍允许下载 */
    isCached: Boolean = false,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onDownload: () -> Unit,
    onMultiSelect: () -> Unit,
    /** 删除本地文件（下载目录 + 缓存），不影响服务器 */
    onDeleteLocal: () -> Unit = {},
    /** 删除服务器上的源文件，同时移除本地副本 */
    onDeleteRemote: () -> Unit = {},
    /** 本地是否有可删的东西 */
    hasLocalCopy: Boolean = isDownloaded || isCached,
) {
    val context = LocalContext.current
    val artwork: File? = androidx.compose.runtime.remember(track.id) {
        LibraryRepository.artworkFile(context, track.id)
    }
    // 删除服务器前先弹确认；确认框与菜单不能嵌套（Dialog 嵌套层级会错）
    var confirmRemoteDelete by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.padding(vertical = 8.dp),
            ) {
                TrackInfoHeader(
                    track = track,
                    artwork = artwork,
                    isDownloaded = isDownloaded,
                    isCached = isCached,
                )

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )

                MenuItem(Icons.AutoMirrored.Rounded.PlaylistPlay, "下一首播放", onDismiss, onPlayNext)
                // 已下载（真正存到音乐目录）才禁用下载；
                // 仅缓存的歌仍然可以下载
                MenuItem(
                    Icons.Rounded.Download,
                    when {
                        isDownloaded -> "已下载到本机"
                        isCached -> "下载（当前仅缓存）"
                        else -> "下载"
                    },
                    onDismiss,
                    enabled = !isDownloaded,
                    action = onDownload,
                )
                MenuItem(Icons.Rounded.DoneAll, "多选", onDismiss, onMultiSelect)

                // 删除：本地副本与服务器源文件分开，避免误删
                if (hasLocalCopy) {
                    MenuItem(
                        Icons.Rounded.DeleteSweep,
                        "删除本地歌曲",
                        onDismiss,
                        onDeleteLocal,
                        destructive = true,
                    )
                }
                MenuItem(
                    Icons.Rounded.DeleteForever,
                    "删除歌曲（服务器）",
                    onDismiss,
                    { confirmRemoteDelete = true },
                    destructive = true,
                    // 先弹确认框，不能把菜单关掉：菜单一销毁，确认框的状态也没了
                    dismissOnAction = false,
                )
            }
        }
    }

    // 删除服务器文件不可恢复：先确认再执行。
    // 放在菜单 Dialog 之外，避免嵌套 Dialog 的层级问题。
    if (confirmRemoteDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmRemoteDelete = false },
            title = { Text("从服务器删除？") },
            text = {
                Column {
                    Text("将永久删除服务器上的源文件，无法恢复：")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (track.fileName.isNotBlank()) {
                        Text(
                            track.fileName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    confirmRemoteDelete = false
                    onDismiss()
                    onDeleteRemote()
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { confirmRemoteDelete = false }) {
                    Text("取消")
                }
            },
        )
    }
}

/** 顶部曲目信息：封面 + 各字段。字段值不省略，过长自动折行。 */
@Composable
private fun TrackInfoHeader(
    track: Track,
    artwork: File?,
    isDownloaded: Boolean,
    isCached: Boolean,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 封面
        Box(
            Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                        )
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (artwork != null) {
                AsyncImage(
                    model = artwork,
                    contentDescription = track.album,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Rounded.MusicNote,
                    null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(34.dp),
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // 歌名：允许折两行，不省略
            Text(
                track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            InfoLine("作者", track.artist)
            InfoLine("专辑", track.album)

            // 格式行：编解码 + 码率/采样率 + 声道信息
            InfoLine("格式", buildFormatLabel(track))

            InfoLine(
                "时长",
                if (track.durationMs > 0) formatDuration(track.durationMs) else "未知",
            )

            // 文件大小：远程记录才有，本机音乐没有就跳过
            if (track.remoteSize > 0) {
                InfoLine("大小", if (track.remoteSize > 0) formatBytes(track.remoteSize) else "大小未知")
            }

            // 流派 / 年份：有值才显示
            val genre = track.genre.takeIf { it.isNotBlank() && it != "未分类" }
            val year = track.year?.takeIf { it > 0 }
            if (genre != null || year != null) {
                InfoLine(
                    "分类",
                    listOfNotNull(genre, year?.toString()?.plus(" 年")).joinToString(" · "),
                )
            }

            // 来源：本地 / 缓存 / 远程
            InfoLine("来源", buildSourceLabel(track))

            // 文件名：定位重复曲目、排查封面/歌词问题时有用
            InfoLine("文件", track.fileName)

            if (isDownloaded || isCached) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 已下载：主题第三色；仅缓存：橙黄，两者一眼区分
                    val tint = if (isDownloaded) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        Color(0xFFFFA726)
                    }
                    Icon(
                        Icons.Rounded.CheckCircle,
                        null,
                        tint = tint,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isDownloaded) "已下载到本机" else "已缓存（未下载）",
                        style = MaterialTheme.typography.labelSmall,
                        color = tint,
                    )
                }
            }
        }
    }
}

/** 一行信息：标签 + 值。值不省略，过长换行。 */
@Composable
private fun InfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.width(34.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 格式描述：FLAC · 1411 kbps · 44.1 kHz */
private fun buildFormatLabel(track: Track): String = buildString {
    append(track.codec.ifBlank { "未知" })
    track.bitrateKbps?.let { if (!track.lossless) append(" · $it kbps") }
    track.sampleRate?.let { append(" · ${"%.1f".format(it / 1000f)} kHz") }
    if (track.lossless) append(" · 无损")
}

/** 来源：本机音乐 / 已缓存 / 远程音源名 */
private fun buildSourceLabel(track: Track): String = when {
    track.localUri != null -> "本机音乐"
    !track.cachedPath.isNullOrBlank() -> "播放缓存 · ${track.sourceName.ifBlank { "远程" }}"
    track.sourceName.isNotBlank() -> track.sourceName
    else -> "远程"
}

/** 已下载对勾（放在曲目名右侧）。[cachedOnly] 为 true 时用橙黄色，表示仅缓存。 */
@Composable
fun DownloadedCheck(size: Int = 15, cachedOnly: Boolean = false) {
    Icon(
        Icons.Rounded.CheckCircle,
        if (cachedOnly) "已缓存" else "已下载",
        tint = if (cachedOnly) Color(0xFFFFA726) else MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.size(size.dp),
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onDismiss: () -> Unit,
    action: () -> Unit,
    enabled: Boolean = true,
    /** 删除等危险操作用红色，视觉上与普通项区分 */
    destructive: Boolean = false,
    /** false：点击后保留菜单（用于需要再弹确认框的项） */
    dismissOnAction: Boolean = true,
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                enabled = enabled,
                onClick = {
                    action()
                    if (dismissOnAction) onDismiss()
                },
                onLongClick = {},
            )
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                destructive -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "TrackContextMenu", showBackground = true, widthDp = 380, heightDp = 640)
@Composable
private fun PreviewTrackContextMenu() {
    com.xxxxlol.music.ui.theme.WenlioTheme {
        TrackContextMenu(
            track = com.xxxxlol.music.ui.preview.PreviewData.track(),
            isDownloaded = false,
            isCached = true,
            onDismiss = {},
            onPlayNext = {},
            onDownload = {},
            onMultiSelect = {},
        )
    }
}
