package com.spongycode.jamwave.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemePreference(val label: String) {
    SYSTEM("Auto"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class ThemeStyle(
    val label: String,
    val light: JamWavePalette,
    val dark: JamWavePalette,
) {
    ROSE(
        label = "Rose",
        light = JamWavePalette(
            bg = Color(0xFFFAF8F5), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFF2EFE9), borderSubtle = Color(0xFFE6E2DA),
            accent = Color(0xFFE11D48), accentSoft = Color(0xFFBE123C), onAccent = Color.White, syncMint = Color(0xFF059669),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF18181B), textMuted = Color(0xFF63636E),
            glowPrimary = Color(0xFFE11D48).copy(alpha = 0.09f), glowSecondary = Color(0xFF059669).copy(alpha = 0.06f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF111113), card = Color(0xFF1A1A1F), cardElevated = Color(0xFF222228), borderSubtle = Color(0xFF2C2C35),
            accent = Color(0xFFF43F5E), accentSoft = Color(0xFFFB7185), onAccent = Color.White, syncMint = Color(0xFF10B981),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFFB7185), textPrimary = Color(0xFFF4F4F5), textMuted = Color(0xFFA1A1AA),
            glowPrimary = Color(0xFFF43F5E).copy(alpha = 0.15f), glowSecondary = Color(0xFF10B981).copy(alpha = 0.07f), isDark = true,
        ),
    ),
    VIOLET(
        label = "Violet",
        light = JamWavePalette(
            bg = Color(0xFFF7F7FC), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFEEECF8), borderSubtle = Color(0xFFDFDCEB),
            accent = Color(0xFF6D28D9), accentSoft = Color(0xFF5B21B6), onAccent = Color.White, syncMint = Color(0xFF059669),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF14141F), textMuted = Color(0xFF64647A),
            glowPrimary = Color(0xFF6D28D9).copy(alpha = 0.09f), glowSecondary = Color(0xFF059669).copy(alpha = 0.06f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF090A0F), card = Color(0xFF131620), cardElevated = Color(0xFF1B1F2E), borderSubtle = Color(0xFF252A3D),
            accent = Color(0xFF7C5CFF), accentSoft = Color(0xFFA78BFA), onAccent = Color.White, syncMint = Color(0xFF2DD4BF),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFF43F5E), textPrimary = Color(0xFFF5F7FA), textMuted = Color(0xFF8B93A7),
            glowPrimary = Color(0xFF7C5CFF).copy(alpha = 0.16f), glowSecondary = Color(0xFF2DD4BF).copy(alpha = 0.07f), isDark = true,
        ),
    ),
    BLUE(
        label = "Blue",
        light = JamWavePalette(
            bg = Color(0xFFF6F8FC), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFEBF0F8), borderSubtle = Color(0xFFDCE3EE),
            accent = Color(0xFF2563EB), accentSoft = Color(0xFF1D4ED8), onAccent = Color.White, syncMint = Color(0xFF059669),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF0F172A), textMuted = Color(0xFF64748B),
            glowPrimary = Color(0xFF2563EB).copy(alpha = 0.09f), glowSecondary = Color(0xFF059669).copy(alpha = 0.06f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF0D1117), card = Color(0xFF151B23), cardElevated = Color(0xFF1E2631), borderSubtle = Color(0xFF2A3342),
            accent = Color(0xFF3B82F6), accentSoft = Color(0xFF60A5FA), onAccent = Color.White, syncMint = Color(0xFF10B981),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFFB7185), textPrimary = Color(0xFFF0F6FC), textMuted = Color(0xFF8B949E),
            glowPrimary = Color(0xFF3B82F6).copy(alpha = 0.16f), glowSecondary = Color(0xFF10B981).copy(alpha = 0.07f), isDark = true,
        ),
    ),
    GREEN(
        label = "Green",
        light = JamWavePalette(
            bg = Color(0xFFF5FAF7), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFE8F3EC), borderSubtle = Color(0xFFD7E6DC),
            accent = Color(0xFF059669), accentSoft = Color(0xFF047857), onAccent = Color.White, syncMint = Color(0xFF0D9488),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF111815), textMuted = Color(0xFF5A6B62),
            glowPrimary = Color(0xFF059669).copy(alpha = 0.09f), glowSecondary = Color(0xFF0D9488).copy(alpha = 0.06f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF0B100D), card = Color(0xFF131B16), cardElevated = Color(0xFF1B2620), borderSubtle = Color(0xFF26352C),
            accent = Color(0xFF10B981), accentSoft = Color(0xFF34D399), onAccent = Color(0xFF09140E), syncMint = Color(0xFF2DD4BF),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFFB7185), textPrimary = Color(0xFFF0F7F3), textMuted = Color(0xFF8FA89B),
            glowPrimary = Color(0xFF10B981).copy(alpha = 0.16f), glowSecondary = Color(0xFF2DD4BF).copy(alpha = 0.07f), isDark = true,
        ),
    ),
    AMBER(
        label = "Amber",
        light = JamWavePalette(
            bg = Color(0xFFFBF9F4), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFF3EDE1), borderSubtle = Color(0xFFE5DDD0),
            accent = Color(0xFFD97706), accentSoft = Color(0xFFB45309), onAccent = Color.White, syncMint = Color(0xFF059669),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF1C1917), textMuted = Color(0xFF6B655E),
            glowPrimary = Color(0xFFD97706).copy(alpha = 0.09f), glowSecondary = Color(0xFF059669).copy(alpha = 0.06f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF12100E), card = Color(0xFF1B1815), cardElevated = Color(0xFF24201C), borderSubtle = Color(0xFF332D27),
            accent = Color(0xFFF59E0B), accentSoft = Color(0xFFFBBF24), onAccent = Color(0xFF1A1204), syncMint = Color(0xFF10B981),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFFB7185), textPrimary = Color(0xFFF5F3EF), textMuted = Color(0xFFA8A095),
            glowPrimary = Color(0xFFF59E0B).copy(alpha = 0.16f), glowSecondary = Color(0xFF10B981).copy(alpha = 0.07f), isDark = true,
        ),
    ),
    MONO(
        label = "Mono",
        light = JamWavePalette(
            bg = Color(0xFFFAFAFA), card = Color(0xFFFFFFFF), cardElevated = Color(0xFFF0F0F2), borderSubtle = Color(0xFFE4E4E7),
            accent = Color(0xFF18181B), accentSoft = Color(0xFF27272A), onAccent = Color.White, syncMint = Color(0xFF059669),
            warnAmber = Color(0xFFD97706), dangerRose = Color(0xFFDC2626), textPrimary = Color(0xFF09090B), textMuted = Color(0xFF71717A),
            glowPrimary = Color(0xFF18181B).copy(alpha = 0.05f), glowSecondary = Color(0xFF059669).copy(alpha = 0.05f), isDark = false,
        ),
        dark = JamWavePalette(
            bg = Color(0xFF09090B), card = Color(0xFF131316), cardElevated = Color(0xFF1C1C21), borderSubtle = Color(0xFF27272A),
            accent = Color(0xFFE4E4E7), accentSoft = Color(0xFFD4D4D8), onAccent = Color(0xFF09090B), syncMint = Color(0xFF10B981),
            warnAmber = Color(0xFFFBBF24), dangerRose = Color(0xFFFB7185), textPrimary = Color(0xFFFAFAFA), textMuted = Color(0xFFA1A1AA),
            glowPrimary = Color.White.copy(alpha = 0.07f), glowSecondary = Color(0xFF10B981).copy(alpha = 0.06f), isDark = true,
        ),
    ),
}

@Immutable
data class JamWavePalette(
    val bg: Color,
    val card: Color,
    val cardElevated: Color,
    val borderSubtle: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val syncMint: Color,
    val warnAmber: Color,
    val dangerRose: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val glowPrimary: Color,
    val glowSecondary: Color,
    val isDark: Boolean,
)

val LocalJamWaveColors = staticCompositionLocalOf { ThemeStyle.ROSE.dark }

val BgDark: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.bg
val CardDark: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.card
val CardElevated: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.cardElevated
val BorderSubtle: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.borderSubtle
val AccentViolet: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.accent
val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.accentSoft
val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalJamWaveColors.current.onAccent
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
    themeStyle: ThemeStyle = ThemeStyle.ROSE,
    content: @Composable () -> Unit,
) {
    val isDark = resolveIsDarkTheme(themePreference)
    val palette = if (isDark) themeStyle.dark else themeStyle.light
    val colorScheme = if (isDark) {
        darkColorScheme(
            primary = palette.accent,
            secondary = palette.syncMint,
            background = palette.bg,
            surface = palette.card,
            surfaceVariant = palette.cardElevated,
            onPrimary = palette.onAccent,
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
            onPrimary = palette.onAccent,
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

/** Clean native Material 3 background surface adapting to the active Light/Dark palette. */
@Composable
fun AtmosphericOledBackdrop(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize().background(BgDark))
}

/** Native Material 3 bottom sheet for selecting Auto/Light/Dark + 6 color themes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerDialog(
    themePreference: ThemePreference,
    themeStyle: ThemeStyle,
    onSelectPreference: (ThemePreference) -> Unit,
    onSelectStyle: (ThemeStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = LocalJamWaveColors.current.isDark
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardDark,
        contentColor = TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
            )

            // Auto / Light / Dark tonal segmented control
            Surface(
                color = CardElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ThemePreference.entries.forEach { pref ->
                        val selected = pref == themePreference
                        Surface(
                            color = if (selected) CardDark else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            tonalElevation = if (selected) 2.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectPreference(pref) },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = pref.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) TextPrimary else TextMuted,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }

            // 2-column grid of color themes
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ThemeStyle.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { style ->
                            val selected = style == themeStyle
                            val swatch = if (isDark) style.dark.accent else style.light.accent
                            Surface(
                                color = if (selected) AccentViolet.copy(alpha = 0.14f) else CardElevated,
                                shape = RoundedCornerShape(16.dp),
                                border = if (selected) BorderStroke(1.5.dp, AccentViolet) else null,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSelectStyle(style) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(swatch),
                                        )
                                        Text(
                                            text = style.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = TextPrimary,
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected",
                                            tint = AccentViolet,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
