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

private val LightExtended = JarvisExtendedColors(
    canvas = Color(0xFFF7F8FA),
    card = Color(0xFFFFFFFF),
    cardMuted = Color(0xFFF0F2F7),
    hairline = Color(0xFFE6E8EE),
    textPrimary = Color(0xFF14171F),
    textSecondary = Color(0xFF5D6475),
    textMuted = Color(0xFF8D95A5),
    accent = Color(0xFF4F5BD5),
    accentSoft = Color(0x144F5BD5),
    toneExcellent = Color(0xFF16A34A),
    toneGood = Color(0xFF2563EB),
    toneNeutral = Color(0xFFD97706),
    toneLow = Color(0xFFDC2626),
    flagBg = Color(0x14D97706),
    flagText = Color(0xFFB45309)
)

private val DarkExtended = JarvisExtendedColors(
    canvas = Color(0xFF0E1117),
    card = Color(0xFF161B24),
    cardMuted = Color(0xFF1E2532),
    hairline = Color(0xFF262E3D),
    textPrimary = Color(0xFFECEFF5),
    textSecondary = Color(0xFF9BA4B5),
    textMuted = Color(0xFF6B7487),
    accent = Color(0xFF7C8BFF),
    accentSoft = Color(0x247C8BFF),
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
    onPrimary = Color(0xFF0E1117),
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

private val JarvisTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 25.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium
    )
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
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
