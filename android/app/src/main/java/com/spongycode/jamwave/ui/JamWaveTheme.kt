package com.spongycode.jamwave.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
    ;

    fun next(): ThemePreference = when (this) {
        SYSTEM -> LIGHT
        LIGHT -> DARK
        DARK -> SYSTEM
    }
}

@Immutable
data class JamWavePalette(
    val bg: Color,
    val card: Color,
    val cardElevated: Color,
    val borderSubtle: Color,
    val accent: Color,
    val accentSoft: Color,
    val syncMint: Color,
    val warnAmber: Color,
    val dangerRose: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val isDark: Boolean,
)

private val JamWaveDarkPalette = JamWavePalette(
    bg = Color(0xFF111113),
    card = Color(0xFF1A1A1F),
    cardElevated = Color(0xFF222228),
    borderSubtle = Color(0xFF2C2C35),
    accent = Color(0xFFF43F5E),
    accentSoft = Color(0xFFFB7185),
    syncMint = Color(0xFF10B981),
    warnAmber = Color(0xFFFBBF24),
    dangerRose = Color(0xFFFB7185),
    textPrimary = Color(0xFFF4F4F5),
    textMuted = Color(0xFFA1A1AA),
    glowPrimary = Color(0xFFF43F5E).copy(alpha = 0.15f),
    glowSecondary = Color(0xFF10B981).copy(alpha = 0.07f),
    isDark = true,
)

private val JamWaveLightPalette = JamWavePalette(
    bg = Color(0xFFFAF8F5),
    card = Color(0xFFFFFFFF),
    cardElevated = Color(0xFFF2EFE9),
    borderSubtle = Color(0xFFE6E2DA),
    accent = Color(0xFFE11D48),
    accentSoft = Color(0xFFBE123C),
    syncMint = Color(0xFF059669),
    warnAmber = Color(0xFFD97706),
    dangerRose = Color(0xFFDC2626),
    textPrimary = Color(0xFF18181B),
    textMuted = Color(0xFF63636E),
    glowPrimary = Color(0xFFE11D48).copy(alpha = 0.09f),
    glowSecondary = Color(0xFF059669).copy(alpha = 0.06f),
    isDark = false,
)

val LocalJamWaveColors = staticCompositionLocalOf { JamWaveDarkPalette }

val BgDark: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.bg
val CardDark: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.card
val CardElevated: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.cardElevated
val BorderSubtle: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.borderSubtle
val AccentViolet: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.accent
val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.accentSoft
val SyncMint: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.syncMint
val WarnAmber: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.warnAmber
val DangerRose: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.dangerRose
val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.textPrimary
val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.textMuted
val GlowViolet: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.glowPrimary
val GlowMint: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.glowSecondary

private val JamWaveTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 19.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun resolveIsDarkTheme(preference: ThemePreference): Boolean = when (preference) {
    ThemePreference.SYSTEM -> isSystemInDarkTheme()
    ThemePreference.LIGHT -> false
    ThemePreference.DARK -> true
}

@Composable
fun JamWaveTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit,
) {
    val isDark = resolveIsDarkTheme(themePreference)
    val palette = if (isDark) JamWaveDarkPalette else JamWaveLightPalette
    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            secondary = palette.syncMint,
            background = palette.bg,
            surface = palette.card,
            surfaceVariant = palette.cardElevated,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textMuted,
            error = palette.dangerRose,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            secondary = palette.syncMint,
            background = palette.bg,
            surface = palette.card,
            surfaceVariant = palette.cardElevated,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textMuted,
            error = palette.dangerRose,
        )
    }

    CompositionLocalProvider(LocalJamWaveColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = JamWaveTypography,
            content = content,
        )
    }
}

/** Shared Warm Vinyl radial aura backdrop used across Join and Room screens. */
@Composable
fun AtmosphericOledBackdrop(modifier: Modifier = Modifier) {
    val bg = BgDark
    val glow1 = GlowViolet
    val glow2 = GlowMint
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = bg)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glow1, Color.Transparent),
                center = Offset(size.width * 0.35f, size.height * 0.04f),
                radius = size.maxDimension * 0.55f,
            ),
            radius = size.maxDimension * 0.55f,
            center = Offset(size.width * 0.35f, size.height * 0.04f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(glow2, Color.Transparent),
                center = Offset(size.width * 0.88f, size.height * 0.14f),
                radius = size.maxDimension * 0.36f,
            ),
            radius = size.maxDimension * 0.36f,
            center = Offset(size.width * 0.88f, size.height * 0.14f),
        )
    }
}
