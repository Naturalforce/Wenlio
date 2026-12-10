package com.xxxxlol.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.player.ArtworkPalette
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.preview.PreviewData
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 悬浮播放状态栏：封面 + 标题 + 艺人 + 专辑 + 上一曲/下一曲/播放暂停，
 * 点击展开为完整播放页；整体可上滑展开。
 */
@Composable
fun MiniPlayerBar(
    track: Track?,
    isPlaying: Boolean,
    buffering: Boolean = false,
    artworkUri: String?,
    accent: ArtworkPalette.Colors,
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDragUp: () -> Unit,
    onLocate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val primary = Color(accent.primary)
    val secondary = Color(accent.secondary)
    val visible = track != null
    val appear = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        appear.animateTo(if (visible) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
    }
    if (!visible && appear.value < 0.01f) return

    val dragOffset = remember { Animatable(0f) }
    val pressed = remember { mutableStateOf(false) }

    Surface(
        onClick = onExpand,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(72.dp)
            .scale(1f - (1f - appear.value) * 0.15f)
            .alpha(appear.value)
            .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = primary.copy(alpha = 0.45f), spotColor = primary.copy(alpha = 0.35f))
            .clip(RoundedCornerShape(22.dp)),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
        shape = RoundedCornerShape(22.dp),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            primary.copy(alpha = 0.16f),
                            secondary.copy(alpha = 0.08f),
                            Color.Transparent,
                        )
                    )
                )
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 封面
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(primary.copy(alpha = 0.65f), secondary.copy(alpha = 0.65f))))
                ) {
                    if (artworkUri != null) {
                        AsyncImage(
                            model = artworkUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center))
                    }
                    if (isPlaying) {
                        // 播放中的细微呼吸光圈
                        val glow by animateFloatAsState(if (isPlaying) 1f else 0f, androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(primary.copy(alpha = 0.9f * glow))
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    // 两行错峰滚动：同一时刻只有一行在滚，视线不左右跳
                    val titleText = track?.title ?: ""
                    val subText = listOfNotNull(
                        track?.artist,
                        track?.album?.takeIf { it != "未知专辑" },
                    ).joinToString(" · ")

                    val schedule = remember(titleText, subText) { MarqueeSchedule() }

                    MarqueeText(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        schedule = schedule,
                        slot = 0,
                    )
                    Spacer(Modifier.height(2.dp))
                    MarqueeText(
                        text = subText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 0.2.sp,
                        schedule = schedule,
                        slot = 1,
                    )
                }

                // 定位到当前播放歌曲所在位置（首页列表）
                if (onLocate != null) {
                    IconButton(onClick = onLocate, modifier = Modifier.size(36.dp)) {
                        CrosshairIcon(color = primary, size = 20)
                    }
                }

                IconButton(onClick = onPrevious, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "上一曲", modifier = Modifier.size(26.dp))
                }
                PlayPauseButton(isPlaying = isPlaying, accent = primary, buffering = buffering, onClick = onTogglePlay)
                IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.SkipNext, "下一曲", modifier = Modifier.size(26.dp))
                }
            }

            // 底部细进度线
            TrackProgressLine(modifier = Modifier.align(Alignment.BottomCenter), accent = primary)
        }
    }
}

@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    accent: Color,
    size: Int = 44,
    buffering: Boolean = false,
    onClick: () -> Unit,
) {
    val scale by animateFloatAsState(if (isPlaying) 1f else 0.96f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(size.dp).scale(scale).background(accent.copy(alpha = 0.14f), CircleShape),
    ) {
        if (buffering) {
            CircularProgressIndicator(
                modifier = Modifier.size((size * 0.55f).dp),
                color = accent,
                strokeWidth = 2.5.dp,
            )
        } else {
            Icon(
                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                tint = accent,
                modifier = Modifier.size((size * 0.62f).dp),
            )
        }
    }
}

@Composable
fun TrackProgressLine(modifier: Modifier = Modifier, accent: Color) {
    // 订阅 tick 让进度平滑前进
    val tick by PlayerHolder.tick.collectAsStateWithLifecycle()
    // 后台不取值；暂停时位置不动但也要按真实位置显示（不能归零），
    // 进入前台由 PlayerHolder.refreshProgressNow() 推一次 tick 立即补齐
    val position = remember(tick, PlayerHolder.isForeground()) {
        if (PlayerHolder.isForeground()) PlayerHolder.currentPosition() else 0L
    }
    val duration = remember(tick) { PlayerHolder.duration() }
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val animated by animateFloatAsState(progress, androidx.compose.animation.core.spring(dampingRatio = 0.95f, stiffness = Spring.StiffnessMediumLow))
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(accent.copy(alpha = 0.12f))
    ) {
        Box(
            Modifier
                .fillMaxWidth(animated)
                .height(2.dp)
                .background(Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.6f))))
        )
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "MiniPlayerBar", showBackground = true, widthDp = 400)
@Composable
private fun PreviewMiniPlayerBar() {
    WenlioTheme {
        Surface {
            MiniPlayerBar(
                track = PreviewData.track(),
                isPlaying = true,
                artworkUri = null,
                accent = com.xxxxlol.music.player.ArtworkPalette.Colors(
                    primary = 0xFF7C4DFF.toInt(),
                    secondary = 0xFFFF6EC7.toInt(),
                    accent = 0xFFFFB74D.toInt(),
                ),
                onExpand = {},
                onTogglePlay = {},
                onNext = {},
                onPrevious = {},
                onDragUp = {},
            )
        }
    }
}

@Preview(name = "MiniPlayerBar-long-title", showBackground = true, widthDp = 340)
@Composable
private fun PreviewMiniPlayerBarLongTitle() {
    WenlioTheme {
        Surface {
            MiniPlayerBar(
                track = PreviewData.track(
                    title = "André Rieu - The Blue Danube Waltz, op. 314 (Live in Vienna)",
                    artist = "André Rieu & His Johann Strauss Orchestra",
                ),
                isPlaying = false,
                artworkUri = null,
                accent = com.xxxxlol.music.player.ArtworkPalette.Colors(
                    primary = 0xFF7C4DFF.toInt(),
                    secondary = 0xFFFF6EC7.toInt(),
                    accent = 0xFFFFB74D.toInt(),
                ),
                onExpand = {},
                onTogglePlay = {},
                onNext = {},
                onPrevious = {},
                onDragUp = {},
            )
        }
    }
}

@Preview(name = "PlayPauseButton", showBackground = true)
@Composable
private fun PreviewPlayPauseButton() {
    WenlioTheme {
        Surface {
            Row(Modifier.padding(12.dp)) {
                PlayPauseButton(
                    isPlaying = true,
                    accent = MaterialTheme.colorScheme.primary,
                    onClick = {},
                )
                PlayPauseButton(
                    isPlaying = false,
                    accent = MaterialTheme.colorScheme.primary,
                    buffering = true,
                    onClick = {},
                )
            }
        }
    }
}

@Preview(name = "MarqueeText", showBackground = true, widthDp = 200)
@Composable
private fun PreviewMarqueeText() {
    WenlioTheme {
        Surface {
            MarqueeText(
                text = "André Rieu - The Blue Danube Waltz, op. 314 (Live in Vienna)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
