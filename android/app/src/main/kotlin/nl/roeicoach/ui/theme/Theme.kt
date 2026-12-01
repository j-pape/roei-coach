package nl.roeicoach.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Huisstijl "Verfijnd klassiek" (docs/huisstijl.md). Bewust geen dynamische (Material You) kleuren: het merk moet op elk toestel hetzelfde ogen.
 * Contrast (WCAG): wit op primair #0B5CAD 6,7:1; tekst #12202E op oppervlak 16,5:1; donker: #0B2A4A op primair #5CC8FF 7,7:1.
 */
object Brand {
    val Navy = Color(0xFF0B2A4A)
    val Primary = Color(0xFF0B5CAD)
    val Accent = Color(0xFF5CC8FF)
    val Page = Color(0xFFF6F9FC)
    val Ink = Color(0xFF12202E)
    val Muted = Color(0xFF475766)
    val Tile = Color(0xFFEAF1F8)
    val Line = Color(0xFFD5DFEA)
}

/** Semantische kleuren (ongewijzigde betekenis): groen = in orde, rood = waarschuwing, grijs = neutraal of onzeker. Voor vlakjes, bolletjes en pictogrammen; voor tekst de donkere variant. */
object Semantic {
    val Ok = Color(0xFF2E9E4F)
    val OkText = Color(0xFF1E7A3A)
    val Warn = Color(0xFFB3261E)
    /** Oranje voor tekst en kaders bij "mogelijk" of "minder zeker" (contrast 4,5:1 op wit, 3,6:1 op het donkere oppervlak); het lichtere oranje van de grafieken is alleen voor vlakken en lijnen. */
    val Caution = Color(0xFFC2570C)
    val Neutral = Color(0xFF7A7A85)
    val OkDark = Color(0xFF5FCB82)
    val WarnDark = Color(0xFFFF8A80)
    val NeutralDark = Color(0xFFA3A8B4)
}

private val LightColors = lightColorScheme(
    primary = Brand.Primary, onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E6F8), onPrimaryContainer = Brand.Navy,
    secondary = Brand.Accent, onSecondary = Brand.Navy,
    secondaryContainer = Brand.Tile, onSecondaryContainer = Brand.Navy,
    tertiary = Color(0xFF14477A), onTertiary = Color.White,
    background = Brand.Page, onBackground = Brand.Ink,
    surface = Color.White, onSurface = Brand.Ink,
    surfaceVariant = Brand.Tile, onSurfaceVariant = Brand.Muted,
    surfaceTint = Brand.Primary,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF1F6FB), surfaceContainer = Brand.Tile,
    surfaceContainerHigh = Color(0xFFE2EBF4), surfaceContainerHighest = Color(0xFFD9E4EF),
    outline = Color(0xFF6B7B8B), outlineVariant = Brand.Line,
    error = Semantic.Warn, onError = Color.White, errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

private val DarkColors = darkColorScheme(
    primary = Brand.Accent, onPrimary = Brand.Navy,
    primaryContainer = Color(0xFF14477A), onPrimaryContainer = Color(0xFFD3E6F8),
    secondary = Color(0xFF7CC4F2), onSecondary = Brand.Navy,
    secondaryContainer = Color(0xFF1B3A5A), onSecondaryContainer = Color(0xFFD3E6F8),
    tertiary = Color(0xFF9CCBF0), onTertiary = Brand.Navy,
    background = Color(0xFF08182A), onBackground = Color(0xFFE6EEF6),
    surface = Color(0xFF0F2236), onSurface = Color(0xFFE6EEF6),
    surfaceVariant = Color(0xFF1B3047), onSurfaceVariant = Color(0xFFB4C3D2),
    surfaceTint = Brand.Accent,
    surfaceContainerLowest = Color(0xFF061322), surfaceContainerLow = Color(0xFF0C1E32), surfaceContainer = Color(0xFF12283E),
    surfaceContainerHigh = Color(0xFF193048), surfaceContainerHighest = Color(0xFF213A54),
    outline = Color(0xFF8397AB), outlineVariant = Color(0xFF2B4259),
    error = Semantic.WarnDark, onError = Color(0xFF601410), errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
)

@Composable
fun RoeiCoachTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, typography = AppTypography, content = content)
}

/**
 * Eén typeschaal voor de hele app: headlineSmall = schermtitel (24 sp), titleMedium = kaarttitel (16 sp), bodyMedium = tekst (14 sp),
 * bodySmall = uitleg (12 sp), labelLarge = knoppen en chips (14 sp), labelMedium/labelSmall = bijschriften in grafieken en tabellen.
 */
val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
)
