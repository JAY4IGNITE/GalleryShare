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

/**
 * Tokito Studio Design Tokens: Mist-Jade & Sumi-Obsidian aesthetic.
 * Uses restrained atmospheric neutrals, a single desaturated teal/jade accent,
 * and hairline bezel contours for hardware-like depth.
 */
data class TokitoExtendedColors(
    val isDark: Boolean,
    val shell: Color,
    val shellBorder: Color,
    val coreSurface: Color,
    val insetWell: Color,
    val accentSoft: Color,
    val verifiedGreen: Color,
    val verifiedBg: Color,
    val amberText: Color,
    val amberBg: Color,
)

private val LightExtended = TokitoExtendedColors(
    isDark = false,
    shell = Color(0xFFE7ECEB),
    shellBorder = Color(0x14111C24),
    coreSurface = Color(0xFFFFFFFF),
    insetWell = Color(0xFFF3F6F5),
    accentSoft = Color(0xFFDCF0ED),
    verifiedGreen = Color(0xFF0E7C5D),
    verifiedBg = Color(0x1F0E7C5D),
    amberText = Color(0xFF9A5400),
    amberBg = Color(0x1FF59E0B),
)

private val DarkExtended = TokitoExtendedColors(
    isDark = true,
    shell = Color(0xFF151C22),
    shellBorder = Color(0x1CE8F1F5),
    coreSurface = Color(0xFF10151A),
    insetWell = Color(0xFF1A2229),
    accentSoft = Color(0xFF123033),
    verifiedGreen = Color(0xFF4CD995),
    verifiedBg = Color(0x224CD995),
    amberText = Color(0xFFFFB547),
    amberBg = Color(0x22FFB547),
)

val LocalTokitoColors = staticCompositionLocalOf { DarkExtended }

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCF0ED),
    onPrimaryContainer = Color(0xFF063B36),
    secondary = Color(0xFF3E6373),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF2F5F4),
    onBackground = Color(0xFF11181C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11181C),
    surfaceVariant = Color(0xFFE5EAE9),
    onSurfaceVariant = Color(0xFF5A6872),
    outline = Color(0xFFCFD8D7),
    error = Color(0xFFC62828),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF56D4C8),
    onPrimary = Color(0xFF052422),
    primaryContainer = Color(0xFF123033),
    onPrimaryContainer = Color(0xFFBDF5EE),
    secondary = Color(0xFF8FB8C9),
    onSecondary = Color(0xFF0B1C24),
    background = Color(0xFF090C0F),
    onBackground = Color(0xFFEDF2F4),
    surface = Color(0xFF10151A),
    onSurface = Color(0xFFEDF2F4),
    surfaceVariant = Color(0xFF1A2229),
    onSurfaceVariant = Color(0xFF8C9AA6),
    outline = Color(0xFF28343F),
    error = Color(0xFFFF6B6B),
)

private val TokitoTypography = Typography(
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
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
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
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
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
    val ext = if (dark) DarkExtended else LightExtended
    CompositionLocalProvider(LocalTokitoColors provides ext) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = TokitoTypography,
            content = content,
        )
    }
}
