package com.pocketcore.assistant.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

/** Field Notes: serif for headings and reading text, system sans for UI. */
val ScoutSerif: FontFamily = FontFamily.Serif

// ---- Field Notes palette (dark) ----
private val DarkBg = Color(0xFF17140F)
private val DarkSurface = Color(0xFF211D17)
private val DarkHairline = Color(0xFF3A342A)
private val DarkText = Color(0xFFF1EADB)
private val DarkTextSecondary = Color(0xFFA39A87)
private val DarkAccent = Color(0xFFE08A60)

// ---- Field Notes palette (light) ----
private val LightBg = Color(0xFFF6F1E7)
private val LightSurface = Color(0xFFFFFDF8)
private val LightHairline = Color(0xFFDDD3C0)
private val LightText = Color(0xFF2A2620)
private val LightTextSecondary = Color(0xFF6E675B)
private val LightAccent = Color(0xFFB4502D)

// NOTE: Material3 1.3 fills every surfaceContainer* role with baseline purple-grey tones
// unless they are set explicitly. They are all set below so dialogs, sheets, text fields,
// cards and menus stay on-palette.
private val DarkColorScheme = darkColorScheme(
    primary = DarkAccent,
    onPrimary = Color(0xFF1B0F08),
    primaryContainer = Color(0xFF3E2D22),
    onPrimaryContainer = DarkAccent,
    secondary = Color(0xFFC7A88A),
    onSecondary = Color(0xFF1B0F08),
    secondaryContainer = DarkHairline,
    onSecondaryContainer = DarkText,
    tertiary = Color(0xFFC7A88A),
    onTertiary = Color(0xFF1B0F08),
    tertiaryContainer = DarkHairline,
    onTertiaryContainer = DarkText,
    background = DarkBg,
    onBackground = DarkText,
    surface = DarkSurface,
    onSurface = DarkText,
    surfaceVariant = DarkHairline,
    onSurfaceVariant = DarkTextSecondary,
    surfaceTint = DarkAccent,
    inverseSurface = DarkText,
    inverseOnSurface = DarkBg,
    inversePrimary = LightAccent,
    error = Color(0xFFE57D6E),
    onError = Color(0xFF2B0905),
    errorContainer = Color(0xFF4A2420),
    onErrorContainer = Color(0xFFFFDAD4),
    outline = DarkHairline,
    outlineVariant = DarkHairline,
    scrim = Color.Black,
    surfaceDim = DarkBg,
    surfaceBright = Color(0xFF2B261E),
    surfaceContainerLowest = Color(0xFF120F0B),
    surfaceContainerLow = Color(0xFF1C1812),
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = Color(0xFF2A251E),
    surfaceContainerHighest = Color(0xFF332E25)
)

private val LightColorScheme = lightColorScheme(
    primary = LightAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF4E3DA),
    onPrimaryContainer = Color(0xFF8F3C1F),
    secondary = Color(0xFF8A6A4F),
    onSecondary = Color.White,
    secondaryContainer = LightHairline,
    onSecondaryContainer = LightText,
    tertiary = Color(0xFF8A6A4F),
    onTertiary = Color.White,
    tertiaryContainer = LightHairline,
    onTertiaryContainer = LightText,
    background = LightBg,
    onBackground = LightText,
    surface = LightSurface,
    onSurface = LightText,
    surfaceVariant = LightHairline,
    onSurfaceVariant = LightTextSecondary,
    surfaceTint = LightAccent,
    inverseSurface = LightText,
    inverseOnSurface = LightBg,
    inversePrimary = DarkAccent,
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = LightHairline,
    outlineVariant = LightHairline,
    scrim = Color.Black,
    surfaceDim = Color(0xFFE9E3D6),
    surfaceBright = LightSurface,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFBF7EE),
    surfaceContainer = LightSurface,
    surfaceContainerHigh = Color(0xFFF1EBDD),
    surfaceContainerHighest = Color(0xFFEAE3D3)
)

private val ScoutTypography = Typography(
    displaySmall = TextStyle(fontFamily = ScoutSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontFamily = ScoutSerif, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = ScoutSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = ScoutSerif, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 16.sp)
)

private val ScoutShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun PocketCoreTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isSystemDark = isSystemInDarkTheme()
    val useDarkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme,
        typography = ScoutTypography,
        shapes = ScoutShapes,
        content = content
    )
}
