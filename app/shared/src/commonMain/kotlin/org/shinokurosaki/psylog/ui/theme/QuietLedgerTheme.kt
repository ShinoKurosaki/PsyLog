package org.shinokurosaki.psylog.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class QuietThemeMode(val label: String) {
    LIGHT("浅色"),
    DARK("深色"),
    AMOLED("纯黑");

    fun next(): QuietThemeMode = entries[(ordinal + 1) % entries.size]
}

@Immutable
data class QuietLedgerPalette(
    val isDark: Boolean,
    val canvas: Color,
    val plate: Color,
    val plateSubtle: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val hairline: Color,
    val inkBlue: Color,
    val onInkBlue: Color,
    val inkBlueSoft: Color,
    val rose: Color,
    val roseSoft: Color,
    val error: Color,
    val errorSoft: Color,
    val navGlass: Color,
)

val LightQuietLedger = QuietLedgerPalette(
    isDark = false,
    canvas = Color(0xFFFAF8FE),
    plate = Color(0xFFEDEDF6),
    plateSubtle = Color(0xFFE1E2ED),
    ink = Color(0xFF30323A),
    inkSecondary = Color(0xFF5D5F68),
    inkTertiary = Color(0xA65D5F68),
    hairline = Color(0x4DB0B1BC),
    inkBlue = Color(0xFF4C5E8B),
    onInkBlue = Color(0xFFF9F8FF),
    inkBlueSoft = Color(0x1F4C5E8B),
    rose = Color(0xFF6B5780),
    roseSoft = Color(0x1F6B5780),
    error = Color(0xFFBA1A1A),
    errorSoft = Color(0xFFFFDAD6),
    navGlass = Color(0xF0F4F3FA),
)

val DarkQuietLedger = QuietLedgerPalette(
    isDark = true,
    canvas = Color(0xFF0D0E12),
    plate = Color(0xFF18191F),
    plateSubtle = Color(0xFF23262E),
    ink = Color(0xFFE4E5F0),
    inkSecondary = Color(0xFFA9AAB5),
    inkTertiary = Color(0x99A9AAB5),
    hairline = Color(0x73454850),
    inkBlue = Color(0xFFB3C6F9),
    onInkBlue = Color(0xFF1D2D52),
    inkBlueSoft = Color(0x24B3C6F9),
    rose = Color(0xFFD9C0F2),
    roseSoft = Color(0x24D9C0F2),
    error = Color(0xFFFFB4AB),
    errorSoft = Color(0xFF4D1E1E),
    navGlass = Color(0xF018191F),
)

val AmoledQuietLedger = QuietLedgerPalette(
    isDark = true,
    canvas = Color(0xFF000000),
    plate = Color(0xFF0E0F15),
    plateSubtle = Color(0xFF181B23),
    ink = Color(0xFFE4E5F0),
    inkSecondary = Color(0xFFA9AAB5),
    inkTertiary = Color(0x99A9AAB5),
    hairline = Color(0x66454850),
    inkBlue = Color(0xFFB3C6F9),
    onInkBlue = Color(0xFF1D2D52),
    inkBlueSoft = Color(0x24B3C6F9),
    rose = Color(0xFFE1CCF5),
    roseSoft = Color(0x24E1CCF5),
    error = Color(0xFFFFB4AB),
    errorSoft = Color(0xFF4D1E1E),
    navGlass = Color(0xF00E0F15),
)

val LocalQuietLedger = staticCompositionLocalOf { LightQuietLedger }
val QLColors: QuietLedgerPalette @Composable get() = LocalQuietLedger.current

/**
 * Strict 5-size Quiet Ledger typography scale (46 / 30 / 20 / 15 / 13sp)
 * with tabular numerals (`tnum`) and zero CJK letter-spacing.
 */
val QuietLedgerTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 46.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 52.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    displaySmall = TextStyle(
        fontSize = 30.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 36.sp,
        letterSpacing = 0.sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 26.sp,
        letterSpacing = 0.sp,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 21.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    bodySmall = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    labelLarge = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 21.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 18.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun QuietLedgerTheme(
    mode: QuietThemeMode = if (isSystemInDarkTheme()) QuietThemeMode.DARK else QuietThemeMode.LIGHT,
    content: @Composable () -> Unit,
) {
    val palette = when (mode) {
        QuietThemeMode.LIGHT -> LightQuietLedger
        QuietThemeMode.DARK -> DarkQuietLedger
        QuietThemeMode.AMOLED -> AmoledQuietLedger
    }

    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.inkBlue,
            onPrimary = palette.onInkBlue,
            primaryContainer = palette.inkBlueSoft,
            onPrimaryContainer = palette.inkBlue,
            secondary = palette.inkSecondary,
            onSecondary = palette.canvas,
            secondaryContainer = palette.plateSubtle,
            onSecondaryContainer = palette.ink,
            tertiary = palette.rose,
            onTertiary = palette.canvas,
            tertiaryContainer = palette.roseSoft,
            onTertiaryContainer = palette.rose,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.plate,
            onSurface = palette.ink,
            surfaceVariant = palette.plateSubtle,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
            outlineVariant = palette.hairline,
            error = palette.error,
            onError = palette.canvas,
            errorContainer = palette.errorSoft,
            onErrorContainer = palette.error,
        )
    } else {
        lightColorScheme(
            primary = palette.inkBlue,
            onPrimary = palette.onInkBlue,
            primaryContainer = palette.inkBlueSoft,
            onPrimaryContainer = palette.inkBlue,
            secondary = palette.inkSecondary,
            onSecondary = palette.canvas,
            secondaryContainer = palette.plateSubtle,
            onSecondaryContainer = palette.ink,
            tertiary = palette.rose,
            onTertiary = palette.canvas,
            tertiaryContainer = palette.roseSoft,
            onTertiaryContainer = palette.rose,
            background = palette.canvas,
            onBackground = palette.ink,
            surface = palette.plate,
            onSurface = palette.ink,
            surfaceVariant = palette.plateSubtle,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
            outlineVariant = palette.hairline,
            error = palette.error,
            onError = palette.canvas,
            errorContainer = palette.errorSoft,
            onErrorContainer = palette.error,
        )
    }

    CompositionLocalProvider(LocalQuietLedger provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = QuietLedgerTypography,
            content = content,
        )
    }
}
