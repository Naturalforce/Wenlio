package com.xxxxlol.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * 单行跑马灯。
 *
 * 关键实现（多次踩坑后的结论）：
 *
 * 1. **文字用「固定宽度」的独立盒子承载**。
 *    每个副本都是一个精确宽度的 Box，内部 Text 在该宽度内排版。
 *    宽度来自不限宽测量（`Constraints()`），所以不会截断；
 *    每个 Box 自带 `clipToBounds`，所以内容不会溢出到邻居身上 —— 这是不重叠的根本。
 *
 * 2. **副本之间留固定间隔**，靠外层 Row 的间距排列，互不干涉。
 *
 * 3. **周期 = 单份宽度 + 间隔**，偏移取模后循环，视觉上无缝。
 *
 * 4. **固定像素速度**，与文本长短无关。
 */
private const val SCROLL_PX_PER_SECOND = 52f
private val LOOP_GAP = 48.dp

@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    fadeWidth: Dp = 12.dp,
    schedule: MarqueeSchedule? = null,
    slot: Int = 0,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    val resolvedStyle = style.copy(
        fontWeight = fontWeight ?: style.fontWeight,
        letterSpacing = if (letterSpacing != TextUnit.Unspecified) letterSpacing else style.letterSpacing,
        color = if (color == Color.Unspecified) style.color else color,
    )

    // 不限宽测量：拿到完整排版宽度（这是“不截断”的前提）
    val measuredWidth = remember(text, resolvedStyle) {
        if (text.isEmpty()) 0f
        else runCatching {
            measurer.measure(
                text = AnnotatedString(text),
                style = resolvedStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                constraints = Constraints(),
            ).size.width.toFloat()
        }.getOrDefault(0f)
    }

    // 多留 2px：避免浮点舍入让最后一个字形被裁掉一像素
    val copyWidthDp = with(density) { (ceil(measuredWidth).toInt() + 2).toDp() }
    val gapPx = with(density) { LOOP_GAP.toPx() }
    val copyWidthPx = with(density) { copyWidthDp.toPx() }
    val periodPx = copyWidthPx + gapPx
    val fadePx = with(density) { fadeWidth.toPx() }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val availPx = with(density) { maxWidth.toPx() }
        val needsScroll = measuredWidth - availPx > 1f

        if (!needsScroll || text.isEmpty()) {
            // 静态文字同样内缩一个渐隐宽度，
            // 让所有行（滚动/不滚动）的左边缘保持一致，开头也不被遮住。
            Text(
                text = text,
                style = resolvedStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = fadeWidth * 0.5f),
            )
            return@BoxWithConstraints
        }

        val offsetHolder = remember { mutableFloatStateOf(0f) }

        // 跑马灯只在界面可见时跑：MarqueeText 用在列表头部/迷你播放栏，
        // 以前即使锁屏、切后台也逐帧推进（永不停止），纯属白烧 CPU。
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        val isVisible by androidx.compose.runtime.produceState(
            initialValue = true,
            key1 = lifecycleOwner,
        ) {
            val owner = lifecycleOwner
            val compute = { owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
            value = compute()
            val obs = androidx.lifecycle.LifecycleEventObserver { _, _ -> value = compute() }
            owner.lifecycle.addObserver(obs)
            awaitDispose { owner.lifecycle.removeObserver(obs) }
        }

        if (schedule == null) {
            LaunchedEffect(periodPx, isVisible) {
                offsetHolder.floatValue = 0f
                if (!isVisible) return@LaunchedEffect
                var last = withFrameNanos { it }
                while (true) {
                    val now = withFrameNanos { it }
                    val dt = (now - last) / 1_000_000_000f
                    last = now
                    val next = offsetHolder.floatValue + SCROLL_PX_PER_SECOND * dt
                    offsetHolder.floatValue = if (periodPx > 0f) next % periodPx else 0f
                }
            }
        } else {
            LaunchedEffect(schedule, slot, periodPx, isVisible) {
                schedule.register(slot, periodPx, offsetHolder)
                if (isVisible) schedule.startLoop()
            }
        }

        val shift = offsetHolder.floatValue
        // 内容内缩：只要让开头文字避开渐隐最淡的那一小段即可，
        // 取渐隐宽度的一半（之前等于整个 fadeWidth，留白太长）。
        val contentInsetPx = fadePx * 0.5f

        Box(
            Modifier
                .fillMaxWidth()
                // 可视区裁剪 + 离屏图层（渐隐需要）
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    if (fadePx > 0f && size.width > fadePx * 2) {
                        val stop = (fadePx / size.width).coerceIn(0f, 0.5f)
                        fun stopAt(px: Float) = (px / size.width).coerceIn(0f, 1f)

                        // 左侧：从内容起点（fadePx）向左淡出
                        drawRect(
                            brush = Brush.horizontalGradient(
                                0f to Color.Transparent,
                                stopAt(fadePx) to Color.Black,
                            ),
                            topLeft = Offset(0f, 0f),
                            size = Size(fadePx, size.height),
                            blendMode = BlendMode.DstIn,
                        )
                        // 右侧：到内容终点（width - fadePx）为止保持实心，之后淡出
                        drawRect(
                            brush = Brush.horizontalGradient(
                                stopAt(size.width - fadePx) to Color.Black,
                                1f to Color.Transparent,
                            ),
                            topLeft = Offset(size.width - fadePx, 0f),
                            size = Size(fadePx, size.height),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        ) {
            // 副本层：用 Layout 自己排布，绕开 Row 的约束传播。
            // 每个副本的 x 直接由周期公式算出，且各自裁剪 —— 不会互相覆盖。
            CopyRow(
                text = text,
                style = resolvedStyle,
                copyWidthDp = copyWidthDp,
                gapDp = LOOP_GAP,
                gapPx = gapPx,
                shiftPx = shift,
                viewportPx = availPx - contentInsetPx * 2,
                startInsetPx = contentInsetPx,
            )
        }
    }
}

/**
 * 按周期把所有可见副本摆在同一行。
 *
 * 每个副本是独立的定宽 Box，且带 `clipToBounds`：
 * 即便文字排版比盒子宽一丁点，也只会被自己裁掉，
 * 不会画到邻居的区域上（这是之前“重叠”的真凶）。
 */
@Composable
private fun CopyRow(
    text: String,
    style: TextStyle,
    copyWidthDp: Dp,
    gapDp: Dp,
    gapPx: Float,
    shiftPx: Float,
    viewportPx: Float,
    /** 内容起点内缩（px）：与两端渐隐宽度对齐，避免开头文字被遮住 */
    startInsetPx: Float,
) {
    Layout(
        content = {
            // 副本数量：够覆盖可视区即可。多摆两个保证任何时候都铺满。
            repeat(4) {
                Box(
                    Modifier
                        .width(copyWidthDp)
                        .clipToBounds(),
                ) {
                    Text(
                        text = text,
                        style = style,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(Constraints()) }
        val h = placeables.firstOrNull()?.height ?: 0

        layout(constraints.maxWidth, h) {
            if (placeables.isEmpty()) return@layout

            // 用实测副本宽度 + 间隔作为周期，保证与真实排版宽度一致。
            // 之前用外部传入的 periodPx（基于测量值推算），
            // 与 Layout 内实测值可能差几像素，累积后副本就会贴在一起。
            val realCopyW = placeables.first().width.toFloat()
            val realPeriod = realCopyW + gapPx
            if (realPeriod <= 0f) return@layout

            val shiftMod = if (realPeriod > 0f) shiftPx % realPeriod else 0f

            var i = 0
            while (i < placeables.size) {
                // 所有副本整体右移 startInsetPx：
                // 左侧渐隐区（宽 = startInset）内不放有效内容，
                // 文字从渐隐结束处开始，保证开头清晰可见。
                val x = startInsetPx + i * realPeriod - shiftMod
                if (x >= viewportPx + startInsetPx) break
                if (x + realCopyW > startInsetPx) {
                    placeables[i].place(x.toInt(), 0)
                }
                i++
            }
        }
    }
}
