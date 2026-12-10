package com.xxxxlol.music.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.xxxxlol.music.data.Album
import com.xxxxlol.music.data.ScanProgress
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme

// ───────────────────────── 曲目行 ─────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    index: Int,
    track: Track,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isNew: Boolean = false,
    showAlbum: Boolean = true,
    isDownloaded: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                EqualizerBars(playing = isPlaying, color = accent)
            } else {
                Text(
                    text = (track.trackNo ?: (index + 1)).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isNew) {
                    Spacer(Modifier.width(6.dp))
                    NewBadge()
                }
            }
            Text(
                text = if (showAlbum) "${track.artist} · ${track.album}" else track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 顺序：对勾 → 格式标签 → 时长
        if (isDownloaded) {
            // 已下载与缓存打不同颜色的勾：
            // 橙色 = 仅缓存（清除缓存后会消失）；默认色 = 真正下载到音乐目录。
            // 用 collectAsState 订阅：缓存新增/清空后对勾颜色立即跟着变。
            val cachedOnlyIds by com.xxxxlol.music.player.PlayerHolder.cachedOnlyIds
                .collectAsStateWithLifecycle()
            Spacer(Modifier.width(6.dp))
            DownloadedCheck(cachedOnly = track.id in cachedOnlyIds)
        }
        Spacer(Modifier.width(8.dp))
        // 定长格式标签（FLAC / MP3 / AAC / M4A …）：固定 4 字符宽，保证各行列对齐
        Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                text = track.codec.take(4).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                maxLines = 1,
            )
        }
        // 定长时长（右对齐，等宽数字）：3:41 / 12:05 / 1:02:33 都占同一块宽度
        Box(Modifier.width(44.dp), contentAlignment = Alignment.CenterEnd) {
            Text(
                text = formatDuration(track.durationMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
fun EqualizerBars(playing: Boolean, color: Color, bars: Int = 3) {
    // 播放中的跳动：周期 3200ms（之前 2000ms 仍偏快；
    // 叠加 abs(sin) 后每个周期会抖两次，体感还得再慢一档）
    val phase by animateInfiniteMs(if (playing) 3200 else 0)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until bars) {
            val heights = floatArrayOf(0.4f, 0.85f, 0.55f)
            val wave = if (playing) {
                // 用平滑正弦而非 abs(sin)：
                // abs 会让每周期上下两次，节奏显急；
                // 这里 0.5±0.35 缓慢起伏，静态感更安静
                val p = phase % 1f
                val offset = i * 0.18f
                val s = kotlin.math.sin((p + offset) * Math.PI * 2).toFloat()
                0.5f + s * 0.35f
            } else heights[i] * 0.5f
            Box(
                Modifier
                    .width(3.dp)
                    .height((13 * wave).dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}

@Composable
fun NewBadge() {
    Surface(color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f), shape = RoundedCornerShape(6.dp)) {
        Text(
            "NEW",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

// ───────────────────────── 专辑卡片 ─────────────────────────

@Composable
fun AlbumTile(
    album: Album,
    artworkUri: String?,
    onClick: () -> Unit,
    width: Int = 148,
    subtitle: String? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .width(width.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(6.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(width.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.55f),
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
                        )
                    )
                )
        ) {
            AsyncArtwork(artworkUri, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(8.dp))
        Text(album.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            subtitle ?: listOfNotNull(album.artist, album.year?.toString()).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ───────────────────────── 标题 / 顶栏 ─────────────────────────

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        action?.invoke()
    }
}

@Composable
fun TopBarRow(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        // 内容区不再从 Scaffold 获得状态栏 inset，二级页看不到品牌栏，
        // 所以这里必须自己补，否则标题会顶到状态栏下面
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                // 显式指色：不依赖 LocalContentColor。
                // 独立 Activity 里内容层没有背景色的 Surface 时，
                // LocalContentColor 会是黑色，暗色模式看不清。
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

// ───────────────────────── 扫描进度 ─────────────────────────

@Composable
fun ScanProgressCard(progress: ScanProgress?, modifier: Modifier = Modifier) {
    val p = progress ?: return
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    when (p.phase) {
                        ScanProgress.Phase.LISTING -> p.message.ifBlank { "正在读取目录…" }
                        ScanProgress.Phase.METADATA -> "正在解析元数据 ${p.current}/${p.total}"
                        ScanProgress.Phase.GROUPING -> "正在整理专辑与歌手…"
                        ScanProgress.Phase.DONE -> "完成"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
            }
            if (p.phase == ScanProgress.Phase.METADATA && p.total > 0) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { p.current.toFloat() / p.total },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
                p.currentTitle?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ───────────────────────── 空状态 ─────────────────────────

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(38.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            Button(onClick = onAction, shape = RoundedCornerShape(14.dp)) { Text(actionLabel) }
        }
    }
}

// ───────────────────────── 工具 ─────────────────────────

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun formatTotalDuration(ms: Long): String {
    val minutes = ms / 60000
    return if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分钟" else "$minutes 分钟"
}

/** 字节数 → 可读体积：KB / MB / GB（MB/GB 保留一位小数） */
fun formatBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024)
    else -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1024.0 / 1024 / 1024)
}

/** 选择圈：勾选态实心 + 对勾，未选态半透明底（列表多选、下载选择页共用） */
@Composable
fun SelectionCircle(checked: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(
                if (checked) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
        }
    }
}

// ───────────────────────── 动画小工具 ─────────────────────────

/** 返回 0..1 循环变化的相位；intervalMs<=0 时固定为 0 */
@Composable
fun animateInfiniteMs(intervalMs: Int): State<Float> {
    val transition = rememberInfiniteTransition(label = "phase")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(intervalMs.coerceAtLeast(400), easing = LinearEasing),
        ),
        label = "wave",
    )
}

@Composable
fun AsyncArtwork(model: Any?, modifier: Modifier = Modifier) {
    if (model == null) return
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}

@Composable
fun Modifier.shimmerBackground(): Modifier {
    val phase by animateInfiniteMs(1600)
    val brush = Brush.linearGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f),
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ),
        start = Offset(phase * 600f, 0f),
        end = Offset(phase * 600f + 400f, 400f),
    )
    return this.background(brush)
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "TrackRow", showBackground = true)
@Composable
private fun PreviewTrackRow() {
    WenlioTheme {
        Surface {
            TrackRow(
                index = 0,
                track = PreviewData.track(),
                isCurrent = true,
                isPlaying = true,
                isNew = true,
                onClick = {},
            )
        }
    }
}

@Preview(name = "AlbumTile", showBackground = true)
@Composable
private fun PreviewAlbumTile() {
    WenlioTheme {
        Surface {
            AlbumTile(
                album = PreviewData.albums.first(),
                artworkUri = null,
                onClick = {},
            )
        }
    }
}

@Preview(name = "SectionHeader", showBackground = true)
@Composable
private fun PreviewSectionHeader() {
    WenlioTheme {
        SectionHeader(title = "最近添加", subtitle = "12 首")
    }
}

@Preview(name = "TopBarRow", showBackground = true)
@Composable
private fun PreviewTopBarRow() {
    WenlioTheme {
        TopBarRow(title = "THE BOOK", subtitle = "YOASOBI · 2019", onBack = {})
    }
}

@Preview(name = "EmptyState", showBackground = true)
@Composable
private fun PreviewEmptyState() {
    WenlioTheme {
        EmptyState(
            icon = Icons.Rounded.Album,
            title = "没有专辑",
            message = "刷新曲库后，专辑会按元数据自动归档。",
        )
    }
}

@Preview(name = "EqualizerBars", showBackground = true)
@Composable
private fun PreviewEqualizerBars() {
    WenlioTheme {
        Surface {
            EqualizerBars(playing = true, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Preview(name = "NewBadge", showBackground = true)
@Composable
private fun PreviewNewBadge() {
    WenlioTheme { NewBadge() }
}

@Preview(name = "ScanProgressCard", showBackground = true)
@Composable
private fun PreviewScanProgressCard() {
    WenlioTheme {
        ScanProgressCard(
            progress = ScanProgress(
                phase = ScanProgress.Phase.METADATA,
                current = 42,
                total = 154,
                message = "正在读取元数据",
                currentTitle = "夜に駆ける",
            ),
        )
    }
}

@Preview(name = "AsyncArtwork-placeholder", showBackground = true)
@Composable
private fun PreviewAsyncArtwork() {
    WenlioTheme {
        Surface(Modifier.fillMaxWidth()) {
            AsyncArtwork(null, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}
