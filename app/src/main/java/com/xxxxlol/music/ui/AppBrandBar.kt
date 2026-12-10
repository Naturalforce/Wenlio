package com.xxxxlol.music.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 应用标题栏（四个 tab 通用，位于状态栏下方）。
 *
 * 左：渐变「叙乐」
 * 右：播放状态（圆点 + 文案），播放中圆点做柔和的呼吸
 */
@Composable
fun AppBrandBar(modifier: Modifier = Modifier) {
    val playing by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    val accent = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary

    val dotColor by animateColorAsState(
        targetValue = when {
            playing.track == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
            playing.isPlaying -> accent
            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        },
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "brandDot",
    )

    // 播放中呼吸
    val breath = rememberBreath(playing.isPlaying)

    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 18.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "叙乐",
            style = TextStyle(
                fontSize = 26.sp,
                letterSpacing = 5.sp,
                lineHeight = 32.sp,
                fontWeight = FontWeight.Black,
                brush = Brush.linearGradient(
                    listOf(accent, secondary.copy(alpha = 0.95f), tertiary.copy(alpha = 0.9f)),
                ),
            ),
        )

        Spacer(Modifier.weight(1f))

        // 右侧播放状态：小圆点 + 文案，放在一枚浅色胶囊里
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .scale(if (playing.isPlaying) breath else 1f)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = when {
                    playing.track == null -> "待播放"
                    playing.isPlaying -> "正在播放"
                    else -> "已暂停"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(2.dp))
    }
}

/** 播放中 1 → 1.35 的缓慢呼吸，停播回到 1 */
@Composable
private fun rememberBreath(active: Boolean): Float {
    val transition = rememberInfiniteTransition(label = "breath")
    val value by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (active) 1.35f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = 1600,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "breathScale",
    )
    return if (active) value else 1f
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "AppBrandBar", showBackground = true, widthDp = 400)
@Composable
private fun PreviewAppBrandBar() {
    WenlioTheme {
        Surface {
            AppBrandBar(Modifier.padding(8.dp))
        }
    }
}
