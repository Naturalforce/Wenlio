package com.xxxxlol.music.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.xxxxlol.music.ui.theme.WenlioTheme

/**
 * 准星图标：两个同心圆 + 外侧圆在 0/90/180/270 度各一段短线。
 * 自绘，避免依赖图标库（之前 MyLocation / GpsFixed 都解析不到）。
 */
@Composable
fun CrosshairIcon(
    color: Color,
    modifier: Modifier = Modifier,
    size: Int = 20,
) {
    Canvas(modifier = modifier.size(size.dp)) {
        val w = this.size.width
        val center = Offset(w / 2f, w / 2f)
        val stroke = w * 0.085f
        val outerR = w * 0.30f
        val innerR = w * 0.105f

        // 外圈
        drawCircle(
            color = color,
            radius = outerR,
            center = center,
            style = Stroke(width = stroke),
        )
        // 内圈（更小的同心圆）
        drawCircle(
            color = color,
            radius = innerR,
            center = center,
            style = Stroke(width = stroke),
        )
        // 四向短线：从外侧圆外侧到边缘
        val tickInner = outerR + stroke * 0.6f
        val tickOuter = w * 0.47f
        listOf(
            0f to Offset(1f, 0f),
            90f to Offset(0f, 1f),
            180f to Offset(-1f, 0f),
            270f to Offset(0f, -1f),
        ).forEach { (_, dir) ->
            drawLine(
                color = color,
                start = Offset(center.x + dir.x * tickInner, center.y + dir.y * tickInner),
                end = Offset(center.x + dir.x * tickOuter, center.y + dir.y * tickOuter),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "CrosshairIcon", showBackground = true)
@Composable
private fun PreviewCrosshairIcon() {
    WenlioTheme {
        Surface {
            CrosshairIcon(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(16.dp),
                size = 32,
            )
        }
    }
}
