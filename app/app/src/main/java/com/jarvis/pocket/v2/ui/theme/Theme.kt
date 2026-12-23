package com.jarvis.pocket.v2.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

@Immutable
data class JarvisExtendedColors(
    val canvas: Color,
    val card: Color,
    val cardMuted: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val toneExcellent: Color,
    val toneGood: Color,
    val toneNeutral: Color,
    val toneLow: Color,
    val flagBg: Color,
    val flagText: Color
)

/**
 * 极简画廊编辑风（Gallery Editorial）：
 * 浅色使用纯粹画廊白底 + 柔和雪花石膏分组面；深色使用深邃画廊墨底；
 * 棱镜蓝紫 #4F5BD5 保持低频克制点缀，文字层级 meet WCAG AA 4.5:1。
 */
private val LightExtended = JarvisExtendedColors(
    canvas = Color(0xFFFFFFFF),
    card = Color(0xFFF6F7F9),
    cardMuted = Color(0xFFECEEF3),
    hairline = Color(0xFFE5E7EB),
    textPrimary = Color(0xFF111318),
    textSecondary = Color(0xFF4B5563),
    textMuted = Color(0xFF737C8C),
    accent = Color(0xFF4F5BD5),
    accentSoft = Color(0x144F5BD5),
    toneExcellent = Color(0xFF15803D),
    toneGood = Color(0xFF1D4ED8),
    toneNeutral = Color(0xFFB45309),
    toneLow = Color(0xFFB91C1C),
    flagBg = Color(0x14B45309),
    flagText = Color(0xFFB45309)
)

private val DarkExtended = JarvisExtendedColors(
    canvas = Color(0xFF0C0E13),
    card = Color(0xFF141821),
    cardMuted = Color(0xFF1D2330),
    hairline = Color(0xFF232A38),
    textPrimary = Color(0xFFF3F4F6),
    textSecondary = Color(0xFFA0A9B8),
    textMuted = Color(0xFF7A8396),
    accent = Color(0xFF818CF8),
    accentSoft = Color(0x22818CF8),
    toneExcellent = Color(0xFF34D399),
    toneGood = Color(0xFF60A5FA),
    toneNeutral = Color(0xFFFBBF24),
    toneLow = Color(0xFFF87171),
    flagBg = Color(0x22FBBF24),
    flagText = Color(0xFFFCD34D)
)

val LocalJarvisColors = staticCompositionLocalOf { LightExtended }

private val LightColorScheme = lightColorScheme(
    primary = LightExtended.accent,
    onPrimary = Color.White,
    primaryContainer = LightExtended.accentSoft,
    onPrimaryContainer = LightExtended.accent,
    background = LightExtended.canvas,
    onBackground = LightExtended.textPrimary,
    surface = LightExtended.card,
    onSurface = LightExtended.textPrimary,
    surfaceVariant = LightExtended.cardMuted,
    onSurfaceVariant = LightExtended.textSecondary,
    outline = LightExtended.hairline,
    outlineVariant = LightExtended.hairline,
    error = LightExtended.toneLow
)

private val DarkColorScheme = darkColorScheme(
    primary = DarkExtended.accent,
    onPrimary = Color(0xFF0C0E13),
    primaryContainer = DarkExtended.accentSoft,
    onPrimaryContainer = DarkExtended.accent,
    background = DarkExtended.canvas,
    onBackground = DarkExtended.textPrimary,
    surface = DarkExtended.card,
    onSurface = DarkExtended.textPrimary,
    surfaceVariant = DarkExtended.cardMuted,
    onSurfaceVariant = DarkExtended.textSecondary,
    outline = DarkExtended.hairline,
    outlineVariant = DarkExtended.hairline,
    error = DarkExtended.toneLow
)

/**
 * 严格三阶正文排版 + 建筑感主标题（headlineMedium）+ 等宽数字 tabular-nums：
 * - Tier 1 (titleLarge / titleMedium): 16.5sp SemiBold
 * - Tier 2 (bodyLarge / bodyMedium): 15sp Normal (舒适行距 24sp)
 * - Tier 3 (labelMedium / labelSmall): 13sp Medium (tnum)
 */
private val JarvisTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.5.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 14.5.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = "tnum"
    )
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

object JarvisTheme {
    val colors: JarvisExtendedColors
        @Composable
        get() = LocalJarvisColors.current
}

@Composable
fun JarvisV2Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val ext = if (darkTheme) DarkExtended else LightExtended
    val scheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !darkTheme
            insets.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    CompositionLocalProvider(LocalJarvisColors provides ext) {
        MaterialTheme(
            colorScheme = scheme,
            typography = JarvisTypography,
            shapes = JarvisShapes,
            content = content
        )
    }
}
