package com.xxxxlol.music.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xxxxlol.music.data.ParsedLyrics
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlin.math.abs

/**
 * 同步歌词。
 *
 * 布局：左对齐、固定锚点在可视区偏上位置（约 32%），当前行突出显示。
 *
 * 跟随策略：
 * 1. 用「当前行到锚点的像素距离」驱动 animateScrollBy，而不是 animateScrollToItem：
 *    后者每次换句都会重启整段动画，句子多时顿挫明显。
 * 2. 滚动用近临界阻尼的弹簧（dampingRatio = 1.0），有弹性加速度但**不回弹**；
 *    之前用 0.78 会过冲，看起来像歌词在晃。
 * 3. 用户手动拖动后暂停自动跟随，**1 秒**后自动滚回当前播放位置。
 * 4. 字号差异拉大：当前行 28sp / 其他行 19sp，一眼能看出主次。
 */
@Composable
fun SyncedLyrics(
    lyrics: ParsedLyrics,
    positionMs: Long,
    accent: Color,
    modifier: Modifier = Modifier,
    // 是否正在播放：只有播放中才做“拖动后 1 秒自动回位”
    isPlaying: Boolean = true,
    // 左右内缩：调用方传入与底部进度条对齐所需的内边距
    horizontalInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val listState = rememberLazyListState()
    val lines = lyrics.lines
    val highlight = remember(accent) { readableHighlight(accent) }

    // 当前行索引
    val currentIndex = remember(positionMs, lyrics) {
        if (!lyrics.isSynced) -1
        else {
            val p = positionMs + lyrics.offsetMs
            var idx = -1
            for (i in lines.indices) {
                val t = lines[i].timeMs
                if (t >= 0 && t <= p) idx = i else if (t > p) break
            }
            idx
        }
    }

    // 用户手动拖动的状态：
    // dragging = 手指正在拖；lastManualAt = 最后一次手动操作的时间戳
    // 拖动过但还没回位：暂停时拖动也会置 true，恢复播放时由下面的效果补回位
    var dragging by remember { mutableStateOf(false) }
    var lastManualAt by remember { mutableStateOf(0L) }
    var needsSnapBack by remember { mutableStateOf(false) }

    // 自动回位：只在**播放中**生效。
    // - 播放中拖动：松手 1 秒后回位
    // - 暂停时拖动：不立即回，记下需要回位；一旦恢复播放立即回位
    // 回位动画与跟随滚动用同一个 scrollToCurrentAnchor（同一套弹簧），体感一致。
    LaunchedEffect(dragging, lastManualAt, currentIndex, isPlaying) {
        if (currentIndex < 0 || !lyrics.isSynced) return@LaunchedEffect
        if (dragging) return@LaunchedEffect
        if (!needsSnapBack) return@LaunchedEffect
        // 暂停中：不回位，等恢复播放
        if (!isPlaying) return@LaunchedEffect

        // 播放中：距上次手动操作不足 1 秒则先等够
        val remain = 1000L - (System.currentTimeMillis() - lastManualAt)
        if (remain > 0) kotlinx.coroutines.delay(remain)
        // 等待期间又开始拖 → 放弃本次
        if (dragging) return@LaunchedEffect

        scrollToCurrentAnchor(listState, currentIndex)
        needsSnapBack = false
    }

    // 自动跟随：仅在播放中且用户没有手动操作时执行
    LaunchedEffect(currentIndex, isPlaying) {
        if (currentIndex < 0 || !lyrics.isSynced) return@LaunchedEffect
        if (!isPlaying) return@LaunchedEffect
        if (dragging || needsSnapBack) return@LaunchedEffect
        // 手动拖动后的 1 秒内不抢控制权（交给上面的回位逻辑）
        if (System.currentTimeMillis() - lastManualAt < 1000L) return@LaunchedEffect
        scrollToCurrentAnchor(listState, currentIndex)
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            // 与进度条左边缘对齐：外层 Pager 已经外扩，这里补回来
            .padding(horizontal = horizontalInset)
            // 上下边缘渐隐：歌词进出可视区时自然淡出，不硬切
            .lyricsEdgeFade(topFade = 56.dp, bottomFade = 72.dp)
            // 监听用户拖拽：开始拖就暂停自动跟随，松手后 1 秒再回位
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            androidx.compose.ui.input.pointer.PointerEventType.Press -> {
                                dragging = true
                            }
                            androidx.compose.ui.input.pointer.PointerEventType.Release,
                            androidx.compose.ui.input.pointer.PointerEventType.Exit -> {
                                if (dragging) {
                                    dragging = false
                                    lastManualAt = System.currentTimeMillis()
                                    // 标记需要回位：播放中 1 秒后回，暂停中等恢复播放
                                    needsSnapBack = true
                                }
                            }
                        }
                    }
                }
            },
        // 上下留白不等：上方少、下方多，让当前行自然偏上。
        // bottom 加大：歌词区底部与下方音乐信息拉开距离。
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            top = 96.dp,
            bottom = 320.dp,
        ),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
    ) {
        items(lines.size) { i ->
            val line = lines[i]
            val active = i == currentIndex
            val distance = if (currentIndex < 0) 3 else abs(i - currentIndex)

            // 越近越亮
            val targetAlpha = when {
                !lyrics.isSynced -> 0.85f
                active -> 1f
                distance == 1 -> 0.55f
                distance == 2 -> 0.36f
                else -> 0.22f
            }
            val alpha by animateFloatAsState(
                targetValue = targetAlpha,
                animationSpec = spring(dampingRatio = 1f, stiffness = 400f),
                label = "lyricAlpha$i",
            )
            val color by animateColorAsState(
                targetValue = if (active) highlight else Color.White,
                animationSpec = spring(dampingRatio = 1f, stiffness = 400f),
                label = "lyricColor$i",
            )
            // 缩放差异也拉大一点，配合字号形成层次
            val scale by animateFloatAsState(
                targetValue = if (active) 1f else 0.94f,
                animationSpec = spring(dampingRatio = 1f, stiffness = 380f),
                label = "lyricScale$i",
            )
            // 字号也要动画：直接切 28sp↔19sp 会硬跳，
            // 这里用与滚动同系数的弹簧做插值
            val fontSizeSp by animateFloatAsState(
                targetValue = if (active) 28f else 19f,
                animationSpec = spring(dampingRatio = 1f, stiffness = 380f),
                label = "lyricFont$i",
            )
            val lineHeightSp by animateFloatAsState(
                targetValue = if (active) 40f else 28f,
                animationSpec = spring(dampingRatio = 1f, stiffness = 380f),
                label = "lyricLineHeight$i",
            )

            Text(
                // 空白歌词行用纯音乐符号占位，不用问号
                // （问号在中日文字体里可能缺字重或字形，看起来像出错）
                text = line.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = fontSizeSp.sp,
                    lineHeight = lineHeightSp.sp,
                ),
                // 加粗用 Bold：中日文部分系统字体没有 ExtraBold 字重，
                // 缺失字重时可能回退成方框。
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = color.copy(alpha = alpha),
                // 左对齐
                textAlign = TextAlign.Start,
                modifier = Modifier
                    // 宽度不抢占屏幕边缘：对齐所需的边距已经由外层 padding 提供
                    .fillMaxWidth(0.92f)
                    .padding(vertical = 14.dp)
                    .graphicsLayer {
                        // 以左边缘中点为缩放锚点
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

/**
 * 上下边缘渐隐：让歌词滚出可视区时自然淡出，而不是被硬切一条边。
 *
 * 关键：必须建离屏图层（compositingStrategy = Offscreen），
 * DstIn 才会只作用于**本层内容**的 alpha；
 * 没有离屏图层时 DstIn 会对着整个画布合成，结果就是一块黑璧。
 */
private fun Modifier.lyricsEdgeFade(
    topFade: androidx.compose.ui.unit.Dp,
    bottomFade: androidx.compose.ui.unit.Dp,
): Modifier = this
    .graphicsLayer {
        // 先离屏，后面 drawWithContent 里的 DstIn 才有正确的合成目标
        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
    }
    .drawWithContent {
        drawContent()
        val topPx = topFade.toPx()
        val bottomPx = bottomFade.toPx()
        val h = size.height

        // 顶部：从全透明过渡到不透明（DstIn 会按 alpha 削去下层）
        if (topPx > 0f && h > topPx) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to androidx.compose.ui.graphics.Color.Transparent,
                    1f to androidx.compose.ui.graphics.Color.Black,
                ),
                size = androidx.compose.ui.geometry.Size(size.width, topPx),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
        // 底部：反向
        if (bottomPx > 0f && h > bottomPx) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to androidx.compose.ui.graphics.Color.Black,
                    1f to androidx.compose.ui.graphics.Color.Transparent,
                ),
                topLeft = androidx.compose.ui.geometry.Offset(0f, h - bottomPx),
                size = androidx.compose.ui.geometry.Size(size.width, bottomPx),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
    }

/** 把当前行滚到锚点（可视区 32% 高度处）。不回弹的临界阻尼弹簧。 */
private suspend fun scrollToCurrentAnchor(
    listState: androidx.compose.foundation.lazy.LazyListState,
    target: Int,
) {
    val info = listState.layoutInfo
    val anchorY = info.viewportStartOffset +
        (info.viewportEndOffset - info.viewportStartOffset) * 0.32f

    val targetItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
    if (targetItem == null) {
        // 不在可视区：先粗定位，再精调
        listState.scrollToItem((target - 1).coerceAtLeast(0))
        val after = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            ?: return
        listState.animateScrollBy(
            (after.offset + after.size / 2f) - anchorY,
            animationSpec = spring(
                // dampingRatio = 1.0：有加速和收尾的弹性感，但不过冲、不回弹
                dampingRatio = 1f,
                stiffness = 320f,
                visibilityThreshold = 0.5f,
            ),
        )
        return
    }

    val delta = (targetItem.offset + targetItem.size / 2f) - anchorY
    if (abs(delta) > 1f) {
        listState.animateScrollBy(
            delta,
            animationSpec = spring(
                dampingRatio = 1f,
                stiffness = 320f,
                visibilityThreshold = 0.5f,
            ),
        )
    }
}

/**
 * 高亮色：在深色背景上必须够亮。
 * 做法是把主色往白色方向提，并抬高明度，避免深棕/暗红看不清。
 */
private fun readableHighlight(accent: Color): Color {
    val r = accent.red
    val g = accent.green
    val b = accent.blue
    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
    // 太暗就大幅提亮，已经够亮就轻微提一点
    val mix = if (luma < 0.55f) 0.62f else 0.25f
    return Color(
        red = r + (1f - r) * mix,
        green = g + (1f - g) * mix,
        blue = b + (1f - b) * mix,
        alpha = 1f,
    )
}

// ───────────────────────── Preview ─────────────────────────

private fun previewLyrics(): ParsedLyrics = ParsedLyrics(
    lines = listOf(
        com.xxxxlol.music.data.LyricLine(0, "沈むように溶けてゆくように"),
        com.xxxxlol.music.data.LyricLine(6000, "二人だけの空が広がる夜に"),
        com.xxxxlol.music.data.LyricLine(12000, "「さよなら」だけだった"),
        com.xxxxlol.music.data.LyricLine(18000, "その一言で全てが分かった"),
        com.xxxxlol.music.data.LyricLine(24000, "日が沈み出した空と君の姿"),
        com.xxxxlol.music.data.LyricLine(30000, "フェンス越しに重なっていた"),
    ),
)

@Preview(name = "SyncedLyrics", showBackground = true, heightDp = 500)
@Composable
private fun PreviewSyncedLyrics() {
    WenlioTheme {
        Surface {
            SyncedLyrics(
                lyrics = previewLyrics(),
                positionMs = 12_500,
                accent = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
