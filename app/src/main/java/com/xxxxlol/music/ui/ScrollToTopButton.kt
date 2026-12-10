package com.xxxxlol.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlinx.coroutines.launch

/**
 * 回到顶部悬浮按钮。
 *
 * - 只有真正离开顶部才显示（所有页面统一行为）
 * - 出现/消失用 Animatable 做弹性缩放 + 淡入淡出；
 *   不用 AnimatedVisibility 是因为它的 scaleIn 在外部 Box 定位下会被布局裁剪，表现为"没有动画"
 * - 点击平滑滚回顶部（animateScrollToItem）
 * - 颜色低调：半透明表面色 + 小阴影
 * - 多选页不使用
 */
@Composable
fun ScrollToTopButton(listState: LazyListState, modifier: Modifier = Modifier) {
    val visible by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 24
        }
    }
    ScrollButtonSurface(visible = visible, modifier = modifier) { scope ->
        scope.launch { listState.animateScrollToItem(0) }
    }
}

/** 网格版 */
@Composable
fun ScrollToTopButton(gridState: LazyGridState, modifier: Modifier = Modifier) {
    val visible by remember {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 24
        }
    }
    ScrollButtonSurface(visible = visible, modifier = modifier) { scope ->
        scope.launch { gridState.animateScrollToItem(0) }
    }
}

@Composable
private fun ScrollButtonSurface(
    visible: Boolean,
    modifier: Modifier,
    onClick: (kotlinx.coroutines.CoroutineScope) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        progress.animateTo(
            targetValue = if (visible) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
        )
    }

    val p = progress.value
    if (p < 0.01f) return // 完全隐藏时不占位、不拦截点击

    Surface(
        modifier = modifier
            .scale(0.55f + 0.45f * p)
            .alpha(p)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onClick(scope) },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shadowElevation = 3.dp,
    ) {
        Box(Modifier.padding(12.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.KeyboardArrowUp, "回到顶部", modifier = Modifier.size(22.dp))
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "ScrollButtonSurface", showBackground = true)
@Composable
private fun PreviewScrollButtonSurface() {
    WenlioTheme {
        Surface {
            ScrollButtonSurface(
                visible = true,
                modifier = Modifier.padding(24.dp),
                onClick = {},
            )
        }
    }
}
