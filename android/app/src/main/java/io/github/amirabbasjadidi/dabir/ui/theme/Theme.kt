package io.github.amirabbasjadidi.dabir.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.amirabbasjadidi.dabir.R

// Tokens from design/DESIGN.md. Keep in step with design/tokens.css.
object DabirColors {
    val Accent = Color(0xFFC2410C)
    val AccentDark = Color(0xFFFB923C)
    val Success = Color(0xFF15803D)
    val SuccessDark = Color(0xFF4ADE80)
    val Warning = Color(0xFFA16207)
    val WarningDark = Color(0xFFFACC15)
}

private val Light = lightColorScheme(
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1), onPrimaryContainer = Color(0xFF134E4A),
    secondary = Color(0xFF0F766E), onSecondary = Color.White,
    tertiary = DabirColors.Accent, onTertiary = Color.White,
    background = Color(0xFFF7FAF9), onBackground = Color(0xFF0F1F1C),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF0F1F1C),
    surfaceVariant = Color(0xFFEEF4F2), onSurfaceVariant = Color(0xFF4B5B58),
    surfaceContainer = Color(0xFFEEF4F2), surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF3F7F6), surfaceContainerHighest = Color(0xFFE6EEEC), surfaceBright = Color.White, surfaceDim = Color(0xFFE6EEEC),
    secondaryContainer = Color(0xFFCCFBF1), onSecondaryContainer = Color(0xFF134E4A),
    tertiaryContainer = Color(0xFFFFEDD5), onTertiaryContainer = Color(0xFF7C2D12),
    errorContainer = Color(0xFFFEE2E2), onErrorContainer = Color(0xFF7F1D1D),
    inverseSurface = Color(0xFF0F1F1C), inverseOnSurface = Color(0xFFE6F0EE), inversePrimary = Color(0xFF2DD4BF),
    surfaceTint = Color(0xFF0F766E),
    outline = Color(0xFF8FA39F), outlineVariant = Color(0xFFD5E0DD),
    error = Color(0xFFB91C1C), onError = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF2DD4BF), onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF134E4A), onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFF2DD4BF), onSecondary = Color(0xFF042F2E),
    tertiary = DabirColors.AccentDark, onTertiary = Color(0xFF1C0A00),
    background = Color(0xFF0B1513), onBackground = Color(0xFFE6F0EE),
    surface = Color(0xFF12201D), onSurface = Color(0xFFE6F0EE),
    surfaceVariant = Color(0xFF1A2C28), onSurfaceVariant = Color(0xFF9FB3AE),
    surfaceContainer = Color(0xFF1A2C28), surfaceContainerLowest = Color(0xFF07100E), surfaceContainerLow = Color(0xFF12201D),
    surfaceContainerHigh = Color(0xFF1F332F), surfaceContainerHighest = Color(0xFF263B37), surfaceBright = Color(0xFF263B37), surfaceDim = Color(0xFF0B1513),
    secondaryContainer = Color(0xFF134E4A), onSecondaryContainer = Color(0xFFCCFBF1),
    tertiaryContainer = Color(0xFF7C2D12), onTertiaryContainer = Color(0xFFFFEDD5),
    errorContainer = Color(0xFF7F1D1D), onErrorContainer = Color(0xFFFEE2E2),
    inverseSurface = Color(0xFFE6F0EE), inverseOnSurface = Color(0xFF0F1F1C), inversePrimary = Color(0xFF0F766E),
    surfaceTint = Color(0xFF2DD4BF),
    outline = Color(0xFF5E746F), outlineVariant = Color(0xFF2A3D39),
    error = Color(0xFFF87171), onError = Color(0xFF2A0000),
)

/** Vazirmatn for Persian; its Latin glyphs derive from Roboto, so English uses the system Roboto. */
val Vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private fun typography(family: FontFamily, persian: Boolean): Typography {
    val lh = if (persian) 1.6f else 1.5f
    fun s(size: Int, w: FontWeight = FontWeight.Normal) = TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = (size * lh).sp, fontWeight = w)
    return Typography(
        displaySmall = s(30, FontWeight.Bold), headlineSmall = s(24, FontWeight.Bold),
        titleLarge = s(20, FontWeight.Medium), titleMedium = s(18, FontWeight.Medium), titleSmall = s(16, FontWeight.Medium),
        bodyLarge = s(18), bodyMedium = s(16), bodySmall = s(13),
        labelLarge = s(16, FontWeight.Medium), labelMedium = s(13, FontWeight.Medium), labelSmall = s(13),
    )
}

object Dimens {
    val space1 = 4.dp; val space2 = 8.dp; val space3 = 12.dp; val space4 = 16.dp; val space5 = 24.dp; val space6 = 32.dp
    val radiusSm = 8.dp; val radius = 12.dp; val radiusLg = 16.dp
    val tap = 48.dp
    val talk = 72.dp
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Composable
fun DabirTheme(mode: ThemeMode = ThemeMode.SYSTEM, persian: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = typography(if (persian) Vazirmatn else FontFamily.Default, persian),
        content = content,
    )
}
