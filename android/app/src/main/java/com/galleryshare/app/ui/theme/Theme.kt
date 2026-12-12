package com.galleryshare.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.galleryshare.app.model.ThemePreference

data class AppPalette(
    val isDark: Boolean,
    val canvas: Color,
    val surfaceElevated: Color,
    val surfaceRecessed: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val ctaStart: Color,
    val ctaEnd: Color,
    val specular: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val accentSoft: Color,
    val accentText: Color,
    val positive: Color,
    val positiveBg: Color,
    val warning: Color,
    val warningBg: Color,
)

private val LightPalette = AppPalette(
    isDark = false,
    canvas = Color(0xFFF5F7FB),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceRecessed = Color(0xFFECEFF6),
    heroStart = Color(0xFFFFFFFF),
    heroEnd = Color(0xFFEDF2FF),
    ctaStart = Color(0xFF2563EB),
    ctaEnd = Color(0xFF4338CA),
    specular = Color(0xFFFFFFFF),
    hairline = Color(0x140F172A),
    hairlineStrong = Color(0x280F172A),
    accentSoft = Color(0x1C2563EB),
    accentText = Color(0xFF1D4ED8),
    positive = Color(0xFF059669),
    positiveBg = Color(0x1A059669),
    warning = Color(0xFFD97706),
    warningBg = Color(0x1AD97706),
)

private val DarkPalette = AppPalette(
    isDark = true,
    canvas = Color(0xFF080A0F),
    surfaceElevated = Color(0xFF111520),
    surfaceRecessed = Color(0xFF181E2D),
    heroStart = Color(0xFF17223B),
    heroEnd = Color(0xFF111520),
    ctaStart = Color(0xFF3B82F6),
    ctaEnd = Color(0xFF4F46E5),
    specular = Color(0x2E93C5FD),
    hairline = Color(0x1CE2E8F0),
    hairlineStrong = Color(0x30E2E8F0),
    accentSoft = Color(0x283B82F6),
    accentText = Color(0xFF60A5FA),
    positive = Color(0xFF10B981),
    positiveBg = Color(0x2410B981),
    warning = Color(0xFFF59E0B),
    warningBg = Color(0x24F59E0B),
)

val LocalAppPalette = staticCompositionLocalOf { DarkPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = Color(0xFF4338CA),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F7FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFECEFF6),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF6366F1),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF080A0F),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF111520),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF181E2D),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF283247),
    error = Color(0xFFF87171),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.6).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.35).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.2).sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp,
    ),
)

@Composable
fun GalleryShareTheme(
    preference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (preference) {
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    CompositionLocalProvider(LocalAppPalette provides palette) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
