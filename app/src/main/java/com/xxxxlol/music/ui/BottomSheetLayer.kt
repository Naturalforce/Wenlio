package com.xxxxlol.music.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 底部弹出层的开合进度。
 *
 * 这是整个转场的**唯一真源**：弹出层的位移、头部（品牌栏）的收缩、
 * 迷你播放栏的收起，全部从这一个 0→1 的进度派生。
 *
 * 语义：0 = 完全收起（列表态），1 = 完全展开（覆盖全屏）。
 */
@Composable
fun rememberSheetProgress(open: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (open) 1f else 0f,
    animationSpec = spring(
        dampingRatio = 0.86f,
        stiffness = Spring.StiffnessMediumLow,
    ),
    label = "sheetProgress",
)

/**
 * 通用「底部弹出层」。
 *
 * 位移**只**由 [progress] 决定：`translationY = (1 - p) * 高度`。
 * 手势拖拽请直接把 progress 往下压（见 WenlioApp），
 * 不要另外再传一个像素偏移，否则两套位移会互相打架
 * ——表现为弹层不动、只有透明度在变。
 *
 * 性能要点（每帧都跑的热路径）：
 * - 位移、遮罩透明度都写在 [graphicsLayer]/[drawWithContent] 的 lambda 里，
 *   只重绘不算新布局，也不触发重组
 * - 拦截触摸用 [pointerInput] 而不是 clickable：
 *   clickable 会引入水波纹/按压态/可点语义，弹层每次开合都重算一遍
 */
@Composable
fun BottomSheetLayer(
    progress: State<Float>,
    visible: Boolean,
    modifier: Modifier = Modifier,
    topCornerRadius: Dp = 30.dp,
    backgroundColor: Color = MaterialTheme.colorScheme.background,
    content: @Composable () -> Unit,
) {
    if (!visible) return

    val p = progress.value
    // 完全收起：不参与布局，也不做命中测试。
    // 加一层 zIndex 负值前边先判空——真正卸载由调用方的 visible 控制，
    // 这里只对「已挂载但收起」的情况直接退出绘制。
    if (p <= 0.001f) return

    val scrimInteraction = remember { MutableInteractionSource() }

    Box(
        Modifier
            .fillMaxSize()
            // 遮罩和吞点击都在 draw/pointer 层完成，不经过重组
            .drawWithContent {
                drawContent()
                drawRect(Color.Black, alpha = 0.22f * p)
            }
            .pointerInput(Unit) {
                // 吃掉所有触摸：弹层展开时不能点穿到底层。
                // 不用 clickable 是为了避开水波纹、按压态和额外语义开销。
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            },
    ) {
        Box(
            modifier
                .fillMaxSize()
                .graphicsLayer {
                    // 唯一位移来源：进度。p=0 时整块在屏幕下方，p=1 时归位
                    translationY = (1f - p) * size.height
                }
                .clip(
                    RoundedCornerShape(
                        topStart = topCornerRadius,
                        topEnd = topCornerRadius,
                    )
                )
                .background(backgroundColor),
        ) {
            content()
        }
    }
}
