package com.spongycode.jamwave.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BgDark = Color(0xFF090A0F)
val CardDark = Color(0xFF131620)
val CardElevated = Color(0xFF1B1F2E)
val BorderSubtle = Color(0xFF252A3D)
val AccentViolet = Color(0xFF7C5CFF)
val AccentSoft = Color(0xFFA78BFA)
val SyncMint = Color(0xFF2DD4BF)
val WarnAmber = Color(0xFFFBBF24)
val DangerRose = Color(0xFFF43F5E)
val TextPrimary = Color(0xFFF5F7FA)
val TextMuted = Color(0xFF8B93A7)

private val JamWaveColors = darkColorScheme(
    primary = AccentViolet,
    secondary = SyncMint,
    background = BgDark,
    surface = CardDark,
    surfaceVariant = CardElevated,
    onPrimary = Color.White,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    onSurfaceVariant = TextMuted,
    error = DangerRose,
)

private val JamWaveTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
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
fun JamWaveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JamWaveColors,
        typography = JamWaveTypography,
        content = content,
    )
}
