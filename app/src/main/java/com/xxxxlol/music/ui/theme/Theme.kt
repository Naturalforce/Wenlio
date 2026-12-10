package com.xxxxlol.music.ui.theme

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// 品牌色：珊瑚橙 → 紫罗兰 → 青，浅色背景偏暖白
private val LightColors = lightColorScheme(
    primary = Color(0xFFE8613C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE4DA),
    onPrimaryContainer = Color(0xFF3D0E00),
    secondary = Color(0xFF6B4DE6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE9E2FF),
    onSecondaryContainer = Color(0xFF1B0B59),
    tertiary = Color(0xFF0E9AA7),
    onTertiary = Color.White,
    background = Color(0xFFFBF7F4),
    onBackground = Color(0xFF1B1614),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1614),
    surfaceVariant = Color(0xFFF2EAE4),
    onSurfaceVariant = Color(0xFF6B5E58),
    surfaceContainer = Color(0xFFF7F0EB),
    surfaceContainerHigh = Color(0xFFFBF4EF),
    surfaceContainerHighest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFDF9F6),
    outline = Color(0xFFD9CCC4),
    outlineVariant = Color(0xFFEDE2DB),
    error = Color(0xFFC0392B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF8C63),
    onPrimary = Color(0xFF431200),
    primaryContainer = Color(0xFF6B2205),
    onPrimaryContainer = Color(0xFFFFE4DA),
    secondary = Color(0xFFB9A6FF),
    onSecondary = Color(0xFF25145C),
    secondaryContainer = Color(0xFF3D2B7A),
    onSecondaryContainer = Color(0xFFE9E2FF),
    tertiary = Color(0xFF5ED8E3),
    onTertiary = Color(0xFF00363B),
    background = Color(0xFF0F0C12),
    onBackground = Color(0xFFF2E9E5),
    surface = Color(0xFF151019),
    onSurface = Color(0xFFF2E9E5),
    surfaceVariant = Color(0xFF2A2129),
    onSurfaceVariant = Color(0xFFB7A8A2),
    surfaceContainer = Color(0xFF1A141E),
    surfaceContainerHigh = Color(0xFF221A26),
    surfaceContainerHighest = Color(0xFF2B212F),
    surfaceContainerLow = Color(0xFF16111A),
    outline = Color(0xFF4A3B44),
    outlineVariant = Color(0xFF33272F),
    error = Color(0xFFFF897D),
)

val AppShapes = androidx.compose.material3.Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

/**
 * 自适应配色：播放页基于当前封面取色，其余页面用主题色。
 */
@Immutable
data class AccentPalette(
    val primary: Color,
    val secondary: Color,
    val glow: Color,
)

val LocalAccent = staticCompositionLocalOf { AccentPalette(Color(0xFFE8613C), Color(0xFF6B4DE6), Color(0x221A1614)) }

private val AppTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 48.sp, letterSpacing = (-1).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, letterSpacing = (-0.25).sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 0.3.sp),
)

@Composable
fun WenlioTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

// ───────────────────────── Preview ─────────────────────────

@Preview(name = "WenlioTheme-light", showBackground = true)
@Composable
private fun PreviewWenlioThemeLight() {
    WenlioTheme(darkTheme = false) {
        MaterialTheme {
            Surface {
                Text("浅色主题", modifier = Modifier.padding(16.dp))
            }
        }
    }
}

@Preview(name = "WenlioTheme-dark", showBackground = true)
@Composable
private fun PreviewWenlioThemeDark() {
    WenlioTheme(darkTheme = true) {
        MaterialTheme {
            Surface {
                Text("深色主题", modifier = Modifier.padding(16.dp))
            }
        }
    }
}
