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
    val hairline: Color,
    val hairlineStrong: Color,
    val accentSoft: Color,
    val positive: Color,
    val positiveBg: Color,
    val warning: Color,
    val warningBg: Color,
)

private val LightPalette = AppPalette(
    isDark = false,
    canvas = Color(0xFFF3F5F4),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceRecessed = Color(0xFFEAEEED),
    hairline = Color(0x1411181C),
    hairlineStrong = Color(0x2611181C),
    accentSoft = Color(0xFFDDF0ED),
    positive = Color(0xFF0E7C5D),
    positiveBg = Color(0x1A0E7C5D),
    warning = Color(0xFF9A5400),
    warningBg = Color(0x1CF59E0B),
)

private val DarkPalette = AppPalette(
    isDark = true,
    canvas = Color(0xFF0A0D10),
    surfaceElevated = Color(0xFF12171D),
    surfaceRecessed = Color(0xFF181F27),
    hairline = Color(0x1AE8F0F4),
    hairlineStrong = Color(0x2CE8F0F4),
    accentSoft = Color(0xFF132D30),
    positive = Color(0xFF4CD995),
    positiveBg = Color(0x1F4CD995),
    warning = Color(0xFFFFB547),
    warningBg = Color(0x1FFFB547),
)

val LocalAppPalette = staticCompositionLocalOf { DarkPalette }

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDF0ED),
    onPrimaryContainer = Color(0xFF063B36),
    secondary = Color(0xFF3E6373),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF3F5F4),
    onBackground = Color(0xFF11181C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11181C),
    surfaceVariant = Color(0xFFEAEEED),
    onSurfaceVariant = Color(0xFF5A6872),
    outline = Color(0xFFD0D8D6),
    error = Color(0xFFC62828),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF56D4C8),
    onPrimary = Color(0xFF052422),
    primaryContainer = Color(0xFF132D30),
    onPrimaryContainer = Color(0xFFBDF5EE),
    secondary = Color(0xFF8FB8C9),
    onSecondary = Color(0xFF0B1C24),
    background = Color(0xFF0A0D10),
    onBackground = Color(0xFFEDF2F4),
    surface = Color(0xFF12171D),
    onSurface = Color(0xFFEDF2F4),
    surfaceVariant = Color(0xFF181F27),
    onSurfaceVariant = Color(0xFF8B99A6),
    outline = Color(0xFF27323D),
    error = Color(0xFFFF6B6B),
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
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
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.25.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.9.sp,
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
