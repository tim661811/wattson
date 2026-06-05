package dev.wattson.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

/**
 * Full token set from the Wattson design system (wattson.css oklch values
 * converted to hex in docs/design/UI/assets/compose-palette.md). Exposed via
 * [LocalWattsonColors] for any composable that needs a token MaterialTheme
 * does not carry.
 */
object WattsonColors {
    val background = Color(0xFF010202)
    val surface1 = Color(0xFF05080B)
    val surface2 = Color(0xFF0A1015)
    val surface3 = Color(0xFF12191F)

    val foreground = Color(0xFFEFF2F5)
    val foregroundStrong = Color(0xFFFAFCFE)
    val muted = Color(0xFF80878D)
    val subtle = Color(0xFF4D5459)
    val faint = Color(0xFF292F32)

    val border = Color(0xFF1A2024)
    val border2 = Color(0xFF282F34)

    val accent = Color(0xFF16B3EB)
    val accentDim = Color(0xFF00678B)
    val accentInk = Color(0xFF000616)

    val positive = Color(0xFF32C364)
    val positiveDim = Color(0xFF085023)
    val negative = Color(0xFFFF822A)
    val negativeDim = Color(0xFF713408)
    val warning = Color(0xFFE8A127)
    val warningDim = Color(0xFF5B3B00)
    val error = Color(0xFFF3625D)
    val errorDim = Color(0xFF6E2826)

    /** The app-mark gradient end (wattson.css oklch(58% 0.16 250)). */
    val markGradientEnd = Color(0xFF0D7DD4)
}

val LocalWattsonColors = staticCompositionLocalOf { WattsonColors }

/**
 * The design system's numeric/mono face. Bundled (OFL license, see NOTICE)
 * because the design's width-stable values and mono caps are JetBrains Mono
 * specifically; Android's FontFamily.Monospace is a different face and reads
 * visibly off next to the design.
 */
val WattsonMono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_bold, FontWeight.Bold),
)

private val wattsonDarkColorScheme = darkColorScheme(
    background = WattsonColors.background,
    surface = WattsonColors.surface1,
    surfaceVariant = WattsonColors.surface2,
    primary = WattsonColors.accent,
    onPrimary = WattsonColors.accentInk,
    secondary = WattsonColors.accentDim,
    onSecondary = WattsonColors.foreground,
    error = WattsonColors.error,
    onError = WattsonColors.foregroundStrong,
    onBackground = WattsonColors.foreground,
    onSurface = WattsonColors.foreground,
    outline = WattsonColors.border,
    outlineVariant = WattsonColors.border2,
)

/** Dark-only on purpose: the design system is a dark instrument theme (camper night use). */
@Composable
fun WattsonTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalWattsonColors provides WattsonColors) {
        MaterialTheme(
            colorScheme = wattsonDarkColorScheme,
            content = content,
        )
    }
}
