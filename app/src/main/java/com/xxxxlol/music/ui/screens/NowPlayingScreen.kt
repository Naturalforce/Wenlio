package com.xxxxlol.music.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.xxxxlol.music.data.ParsedLyrics
import com.xxxxlol.music.data.Track
import com.xxxxlol.music.player.ArtworkPalette
import com.xxxxlol.music.player.PlayerHolder
import com.xxxxlol.music.ui.MarqueeText
import com.xxxxlol.music.ui.formatDuration
import com.xxxxlol.music.ui.theme.WenlioTheme
import kotlinx.coroutines.launch
import java.io.File

/**
 * 播放页动画是否应运行：只有「在播放」且「页面真正可见」时才跑。
 *
 * 以前这些无限循环动画（背景漂移、封面呼吸、歌词滚动）只在 isPlaying 上判断，
 * 一旦开始播放就永远循环 —— 锁屏/切后台后仍在逐帧请求渲染，
 * 每帧都要过一遍 110dp 的大模糊封面，帧率降下来也不断电，是后台耗电大头。
 */
@Composable
private fun rememberAnimActive(isPlaying: Boolean): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by produceState(isPlaying, lifecycle) {
        val compute = { isPlaying && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        value = compute()
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> value = compute() }
        lifecycle.addObserver(observer)
        awaitDispose { lifecycle.removeObserver(observer) }
    }
    return state
}

/**
 * 完整播放页：
 * 左侧为封面，右侧（向右滑动）为歌词；也可用歌词按钮切换。
 * 背景使用封面主色做柔和光晕，搭配随播放起伏的动画。
 */
@Composable
fun NowPlayingScreen(
    accent: ArtworkPalette.Colors,
    artworkFile: File?,
    lyrics: ParsedLyrics?,
    loadingLyrics: Boolean,
    lyricsEnabled: Boolean,
    onBack: () -> Unit,
    onToggleLyrics: () -> Unit,
    onSeek: (Long) -> Unit,
    // 下滑关闭时把位移上报给上层（单位 px），由上层换算成弹出层进度，
    // 保证头部、播放栏、弹出层三者完全同步
    onDragProgress: ((Float) -> Unit)? = null,
    onDragStart: (() -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    /** 打开播放队列（歌曲列表） */
    onShowQueue: (() -> Unit)? = null,
) {
    val playing by PlayerHolder.nowPlaying.collectAsStateWithLifecycle()
    // 歌词/进度这类随播放推进的界面只在「前台 + 正在播放」时刷新；
    // onStop 时这个组合项已经不可见，配合 ticker 停止即可省掉全部无谓重组。
    // 订阅随机/循环开关，切换后按钮立即高亮，不再需要退出重进
    val modes by PlayerHolder.modes.collectAsStateWithLifecycle()
    val tick by PlayerHolder.tick.collectAsStateWithLifecycle()
    val track = playing.track
    // 跑马灯节奏完全复用播放栏那一套：两行共用一个 MarqueeSchedule，
    // 等 1 秒 → 两行同时开滚 → 都滚完再等 1 秒，循环往复
    val marqueeText = listOfNotNull(track?.title, track?.artist, track?.album).joinToString("|")
    val marqueeSchedule = remember(marqueeText) { com.xxxxlol.music.ui.MarqueeSchedule() }
    val primary = Color(accent.primary)
    val secondary = Color(accent.secondary)

    // 封面/歌词两页；滑动即切换
    val pagerState = rememberPagerState(initialPage = if (lyricsEnabled) 1 else 0) { 2 }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lyricsEnabled) {
        pagerState.animateScrollToPage(if (lyricsEnabled) 1 else 0)
    }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 1 && !lyricsEnabled) onToggleLyrics()
        if (pagerState.currentPage == 0 && lyricsEnabled) onToggleLyrics()
    }

    // 下滑关闭：从顶部往下拖超过阈值就收起播放页
    // 下滑关闭：把手指位移上报给上层，由 playerSheet 进度统一驱动
    // 弹层位置、头部、播放栏。本页自己不再做位移和透明度，
    // 否则会和上层的变换叠加，出现“弹层不动、只有透明度在变”的错乱。
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var accumulated = 0f
                detectVerticalDragGestures(
                    onDragStart = {
                        accumulated = 0f
                        onDragStart?.invoke()
                    },
                    onDragEnd = { onDragEnd?.invoke() },
                    onDragCancel = { onDragEnd?.invoke() },
                ) { _, dragAmount ->
                    accumulated += dragAmount
                    // 只认下拖，上拖不做响应
                    if (accumulated > 0f) onDragProgress?.invoke(accumulated)
                }
            }
    ) {
        // 背景：封面模糊 + 主色渐变
        NowPlayingBackground(artworkFile, primary, secondary, playing.isPlaying)

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp),
        ) {
            // 顶部栏
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", modifier = Modifier.size(30.dp), tint = onAccentText())
                }
                // 顶部只留返回按钮 + 右侧图标：中间文字去掉（之前居中不齐，且信息重复）
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onToggleLyrics) {
                    Icon(
                        Icons.Rounded.Lyrics,
                        "歌词",
                        tint = if (lyricsEnabled) primary else onAccentText().copy(alpha = 0.7f),
                    )
                }
                if (onShowQueue != null) {
                    IconButton(onClick = onShowQueue) {
                        Icon(
                            Icons.AutoMirrored.Rounded.QueueMusic,
                            "播放列表",
                            tint = onAccentText().copy(alpha = 0.7f),
                        )
                    }
                }
            }

            // 主体：封面页 / 歌词页
            // 用 layout 修饰符把宽度向外扩展 40dp（左右各 20dp），
            // 抵消父级 Column 的水平 padding，让渐变铺满整宽
            val expandPx = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.roundToPx() }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(
                            constraints.copy(
                                minWidth = constraints.maxWidth + expandPx * 2,
                                maxWidth = constraints.maxWidth + expandPx * 2,
                            )
                        )
                        layout(constraints.maxWidth, placeable.height) {
                            placeable.place(-expandPx, 0)
                        }
                    },
                beyondViewportPageCount = 1,
            ) { page ->
                if (page == 0) {
                    CoverPage(track, artworkFile, playing.isPlaying, primary, secondary)
                } else {
                    LyricsPage(
                        lyrics = lyrics,
                        loading = loadingLyrics,
                        accent = primary,
                        hasLyrics = track?.hasLyrics == true,
                        isPlaying = playing.isPlaying,
                        // Pager 为了让封面渐变铺满整宽，左右各外扩了 20dp；
                        // 这里原样补回来，就能回到与底部进度条同一条竖线上
                        horizontalInset = 20.dp,
                    )
                }
            }

            // 标题 + 进度
            Spacer(Modifier.height(6.dp))
            // 超长标题用跑马灯（和播放栏一致），起始位置贴左，不因渐隐偏移
            MarqueeText(
                text = track?.title ?: "未在播放",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = onAccentText(),
                fadeWidth = 16.dp,
                schedule = marqueeSchedule,
                slot = 0,
            )
            Spacer(Modifier.height(2.dp))
            // 艺人 · 专辑 占满左侧，歌曲质量贴在右端（与播放进度条同一条竖线内）
            // 第二行：艺人·专辑占满剩余宽度（超长滚动），音质贴在行尾右对齐
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarqueeText(
                    text = listOfNotNull(track?.artist, track?.album).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = onAccentText().copy(alpha = 0.65f),
                    modifier = Modifier.weight(1f),
                    schedule = marqueeSchedule,
                    slot = 1,
                )
                Text(
                    qualityLabel(track),
                    style = MaterialTheme.typography.labelSmall,
                    color = onAccentText().copy(alpha = 0.5f),
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }

            Spacer(Modifier.height(14.dp))
            SeekBar(primary, tick)
            Spacer(Modifier.height(8.dp))

            // 控制区
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shuffle = modes.shuffle
                // 开启态用强调色 + 底色光晕，关掉时纯灰，一眼能看出状态
                ModeIconButton(
                    active = shuffle,
                    primary = primary,
                    contentDescription = if (shuffle) "随机播放（已开启）" else "随机播放",
                    icon = Icons.Rounded.Shuffle,
                    onClick = { PlayerHolder.setShuffle(!shuffle) },
                )
                IconButton(onClick = { PlayerHolder.previous() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, "上一曲", tint = onAccentText(), modifier = Modifier.size(38.dp))
                }
                Surface(
                    onClick = { PlayerHolder.toggle() },
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(72.dp).shadow(24.dp, CircleShape, spotColor = primary),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        // 缓冲中显示旋转的加载圈，而不是播放/暂停图标
                        if (playing.playbackState == androidx.media3.common.Player.STATE_BUFFERING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(34.dp),
                                color = primary,
                                strokeWidth = 3.dp,
                            )
                        } else {
                            Icon(
                                if (playing.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (playing.isPlaying) "暂停" else "播放",
                                tint = primary,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }
                }
                IconButton(onClick = { PlayerHolder.next() }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, "下一曲", tint = onAccentText(), modifier = Modifier.size(38.dp))
                }
                val repeat = modes.repeat
                ModeIconButton(
                    active = repeat != androidx.media3.common.Player.REPEAT_MODE_OFF,
                    primary = primary,
                    contentDescription = when (repeat) {
                        androidx.media3.common.Player.REPEAT_MODE_ONE -> "单曲循环（已开启）"
                        androidx.media3.common.Player.REPEAT_MODE_ALL -> "列表循环（已开启）"
                        else -> "循环（已关闭）"
                    },
                    icon = if (repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    onClick = {
                        PlayerHolder.setRepeatMode(
                            when (repeat) {
                                androidx.media3.common.Player.REPEAT_MODE_OFF -> androidx.media3.common.Player.REPEAT_MODE_ALL
                                androidx.media3.common.Player.REPEAT_MODE_ALL -> androidx.media3.common.Player.REPEAT_MODE_ONE
                                else -> androidx.media3.common.Player.REPEAT_MODE_OFF
                            }
                        )
                    },
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = track?.sourceName.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = onAccentText().copy(alpha = 0.35f),
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun onAccentText(): Color = Color.White

/** 音质标签：只显示格式本身，不写「无损/有损」；采样率展示完整 Hz */
private fun qualityLabel(track: Track?): String {
    if (track == null) return ""
    val codec = track.codec.uppercase().ifBlank { track.fileName.substringAfterLast('.', "").uppercase() }
    val rate = track.sampleRate?.takeIf { it > 0 }?.let { formatSampleRate(it) }
    if (track.lossless) {
        return listOfNotNull(
            codec.ifBlank { null },
            rate,
        ).joinToString(" · ")
    }
    return listOfNotNull(
        codec.ifBlank { null },
        track.bitrateKbps?.takeIf { it > 0 }?.let { "$it kbps" },
        rate,
    ).joinToString(" · ")
}

/**
 * 采样率完整展示：44100 → 「44.1 kHz」，48000 → 「48 kHz」，22050 → 「22.05 kHz」。
 * 整数 kHz 不带小数，非整数保留到小数点后（最多两位），不丢信息也不显示 44.0。
 */
private fun formatSampleRate(hz: Int): String {
    val khz = hz / 1000.0
    val text = if (hz % 1000 == 0) {
        "${hz / 1000}"
    } else {
        // 去掉结尾多余的 0：22.050 → 22.05
        String.format("%.2f", khz).trimEnd('0').trimEnd('.')
    }
    return "$text kHz"
}

/**
 * 播放页底部功能键（随机 / 循环）。
 *
 * 开启时：强调色图标 + 半透明强调色圆底，明显区别于关闭态；
 * 关闭时：低透明度白色。之前两种状态都用 primary，看起来毫无变化，
 * 用户根本分不清有没有开。
 */
@Composable
private fun ModeIconButton(
    active: Boolean,
    primary: Color,
    contentDescription: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (active) primary.copy(alpha = 0.20f) else Color.Transparent),
    ) {
        Icon(
            icon,
            contentDescription,
            tint = if (active) primary else onAccentText().copy(alpha = 0.45f),
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun NowPlayingBackground(art: File?, primary: Color, secondary: Color, isPlaying: Boolean) {
    val drift = remember { androidx.compose.animation.core.Animatable(0f) }
    val animActive = rememberAnimActive(isPlaying)
    LaunchedEffect(animActive) {
        while (animActive) {
            drift.animateTo(1f, tween(9000, easing = androidx.compose.animation.core.LinearEasing))
            drift.snapTo(0f)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF120C16),
                        Color(0xFF1A1020),
                        Color(0xFF0C0A10),
                    )
                )
            )
    ) {
        // 大幅模糊封面做氛围
        if (art != null) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 0.55f }
                    // 110dp 的实时高斯模糊在全屏尺寸下非常贵（每帧都要重算半径 100+px 的卷积）。
                    // 这是纯氛围图，降到 40dp 视觉几乎一样，GPU 开销降到原来的 ~1/7。
                    .blur(40.dp)
                    .scale(1.3f, 1.3f),
            )
        }
        // 主色光晕
        // drift 动画逐帧变化，必须放在 drawBehind 里读：
        // 写在 background(Brush…) 会每帧重组并重建 Brush 对象，拖慢整页
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                primary.copy(alpha = 0.55f),
                                secondary.copy(alpha = 0.28f),
                                Color.Transparent,
                            ),
                            center = androidx.compose.ui.geometry.Offset(
                                size.width * 0.5f,
                                size.height * 0.42f + drift.value * 120f,
                            ),
                            radius = size.maxDimension * 0.85f,
                        ),
                    )
                },
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.25f),
                            Color.Black.copy(alpha = 0.55f),
                        )
                    )
                )
        )
    }
}

@Composable
private fun CoverPage(track: Track?, art: File?, isPlaying: Boolean, primary: Color, secondary: Color) {
    val breathe = remember { androidx.compose.animation.core.Animatable(1f) }
    val animActive = rememberAnimActive(isPlaying)
    LaunchedEffect(track?.id, animActive) {
        if (animActive) {
            while (true) {
                breathe.animateTo(1.035f, tween(2600, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                breathe.animateTo(1f, tween(2600, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            }
        } else {
            breathe.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow))
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 父级已经是扩展后的全屏宽度；这里按屏幕宽度重新算封面边长，
            // 扣除原本的 20dp 边距，保证封面大小和之前一致
            val side = (maxWidth - 40.dp) * 0.86f
            // 始终保持轻微倾斜：之前播放时会回正到 0°，看起来就像没有倾斜。
            // 现在固定 -1.5°，播放中只叠加呼吸缩放，姿态不再变。
            val rot by animateFloatAsState(-1.5f, androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow))
            // 光晕层：铺满整宽，让渐变背景一直延伸到屏幕两边
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val a = 0.28f * breathe.value
                        drawRect(
                            brush = androidx.compose.ui.graphics.Brush.radialGradient(
                                colors = listOf(primary.copy(alpha = a), secondary.copy(alpha = a * 0.45f), Color.Transparent),
                                center = androidx.compose.ui.geometry.Offset(size.width / 2f, size.height / 2f),
                                radius = size.maxDimension * 0.62f,
                            ),
                        )
                    },
            )
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(side)
                    .graphicsLayer {
                        scaleX = breathe.value
                        scaleY = breathe.value
                        rotationZ = rot
                    }
                    .shadow(40.dp, RoundedCornerShape(28.dp), spotColor = primary, ambientColor = primary)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(primary.copy(alpha = 0.7f), secondary.copy(alpha = 0.7f)))),
                contentAlignment = Alignment.Center,
            ) {
                if (art != null) {
                    AsyncImage(
                        model = art,
                        contentDescription = track?.album,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.QueueMusic,
                        null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(96.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SeekBar(accent: Color, tick: Long) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val position = remember(tick) { PlayerHolder.currentPosition() }
    val duration = remember(tick) { PlayerHolder.duration() }
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val shown = if (dragging) dragValue else fraction
    Column {
        Slider(
            value = shown,
            onValueChange = { dragging = true; dragValue = it },
            onValueChangeFinished = {
                dragging = false
                PlayerHolder.seekTo((dragValue * duration).toLong())
            },
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            ),
            modifier = Modifier.fillMaxWidth().height(28.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(if (dragging) (dragValue * duration).toLong() else position), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
            Text(formatDuration(duration), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

/** 歌词页：逐行高亮（非逐字），支持拖动浏览 */
@Composable
private fun LyricsPage(
    lyrics: ParsedLyrics?,
    loading: Boolean,
    accent: Color,
    hasLyrics: Boolean,
    isPlaying: Boolean,
    horizontalInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val tick by PlayerHolder.tick.collectAsStateWithLifecycle()
    // 后台不取值；暂停也要按真实位置高亮歌词（不能归零），
    // 进入前台由 PlayerHolder.refreshProgressNow() 推一次 tick 立即补齐
    val position = remember(tick, PlayerHolder.isForeground()) {
        if (PlayerHolder.isForeground()) PlayerHolder.currentPosition() else 0L
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when {
            loading -> Text("歌词加载中…", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodyMedium)
            lyrics == null || lyrics.lines.isEmpty() -> {
                if (!hasLyrics) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.Lyrics, null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.size(52.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "这首歌没有歌词\n在音乐文件夹里放一个同名 .lrc 文件即可显示",
                            color = Color.White.copy(alpha = 0.5f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 24.sp,
                        )
                    }
                } else {
                    Text(
                        "没有找到可解析的歌词",
                        color = Color.White.copy(alpha = 0.5f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            else -> SyncedLyrics(
                lyrics = lyrics,
                positionMs = position,
                accent = accent,
                isPlaying = isPlaying,
                horizontalInset = horizontalInset,
            )
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "NowPlayingScreen", showBackground = true, heightDp = 780)
@Composable
private fun PreviewNowPlayingScreen() {
    WenlioTheme {
        NowPlayingScreen(
            accent = com.xxxxlol.music.player.ArtworkPalette.Colors(
                primary = 0xFF7C4DFF.toInt(),
                secondary = 0xFFFF6EC7.toInt(),
                accent = 0xFFFFB74D.toInt(),
            ),
            artworkFile = null,
            lyrics = null,
            loadingLyrics = false,
            lyricsEnabled = false,
            onBack = {},
            onToggleLyrics = {},
            onSeek = {},
        )
    }
}
