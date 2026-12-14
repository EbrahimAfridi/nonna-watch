package app.nonnawatch.core.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.nonnawatch.core.R

/**
 * Both apps' palette: a near-black ground, panels lifted by a hairline, one cobalt accent for what
 * can be tapped, and two glows that carry meaning: cobalt blue when the home is calm, red-orange
 * when it needs someone.
 */
object Night {
    val Ground = Color(0xFF050507)
    val Panel = Color(0xFF0E0E13)
    val PanelHigh = Color(0xFF17171E)
    val PanelHigher = Color(0xFF22222B)
    val Hairline = Color(0x17FFFFFF)
    val HairlineStrong = Color(0x2EFFFFFF)

    val Text = Color(0xFFF5F5F7)
    val TextSoft = Color(0xADF5F5F7)
    val TextFaint = Color(0x6BF5F5F7)

    /** What can be tapped: buttons, the chosen tab, chosen pills. */
    val Accent = Color(0xFF4D7CFF)
    val OnAccent = Color.White

    /** The accent as light on the dark ground: dots, lines, small icons. */
    val AccentLight = Color(0xFF9CB6FF)

    val CalmBright = Color(0xFF3D6BFF)
    val CalmDeep = Color(0xFF1A3BD6)
    val AlertBright = Color(0xFFFF7A1F)
    val AlertDeep = Color(0xFFF2213F)

    val Live = Color(0xFF3DDC97)
    val Amber = Color(0xFFFFB547)
    val Danger = Color(0xFFFF5A5F)

    /** The calm hero: cobalt at the top sinking into the ground. */
    val CalmFill = Brush.verticalGradient(listOf(Color(0xFF3A63FF), Color(0xFF16288A), Color(0xFF0B1233)))

    /** The alert hero: the one red box on the screen. */
    val AlertFill = Brush.linearGradient(listOf(Color(0xFFFF3B3B), Color(0xFFF2213F), Color(0xFFFF6A1F)))

    /** A gentle notice (a routine broken, a listener offline): amber rather than red. */
    val NoticeFill = Brush.linearGradient(listOf(Color(0xFFFFB547), Color(0xFFFF7A1F), Color(0xFFE2552B)))
}

private fun urbanist(weight: Int) = Font(
    R.font.urbanist,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Urbanist, a geometric sans, from light display numbers to bold titles. */
val Urbanist = FontFamily(
    urbanist(300),
    urbanist(400),
    urbanist(500),
    urbanist(600),
    urbanist(700),
    urbanist(800),
)

private fun style(size: Int, line: Int, weight: Int, tracking: Double = 0.0) = TextStyle(
    fontFamily = Urbanist,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = FontWeight(weight),
    letterSpacing = tracking.em,
)

private val NightTypography = Typography(
    displayLarge = style(64, 66, 300, -0.03),
    displayMedium = style(48, 52, 300, -0.03),
    displaySmall = style(36, 40, 600, -0.02),
    headlineLarge = style(32, 38, 700, -0.02),
    headlineMedium = style(28, 34, 700, -0.02),
    headlineSmall = style(24, 30, 700, -0.01),
    titleLarge = style(20, 26, 700, -0.01),
    titleMedium = style(17, 22, 700),
    titleSmall = style(15, 20, 700),
    bodyLarge = style(16, 24, 500),
    bodyMedium = style(14, 20, 500),
    bodySmall = style(12, 16, 500),
    labelLarge = style(15, 20, 700),
    labelMedium = style(13, 16, 700),
    labelSmall = style(11, 14, 700, 0.02),
)

private val NightColors = darkColorScheme(
    primary = Night.Accent,
    onPrimary = Night.OnAccent,
    primaryContainer = Color(0xFF14286E),
    onPrimaryContainer = Night.AccentLight,
    secondary = Night.Accent,
    onSecondary = Night.OnAccent,
    secondaryContainer = Night.PanelHigher,
    onSecondaryContainer = Night.Text,
    background = Night.Ground,
    onBackground = Night.Text,
    surface = Night.Ground,
    onSurface = Night.Text,
    surfaceVariant = Night.PanelHigh,
    onSurfaceVariant = Night.TextSoft,
    surfaceContainerLowest = Night.Ground,
    surfaceContainerLow = Night.Panel,
    surfaceContainer = Night.Panel,
    surfaceContainerHigh = Night.PanelHigh,
    surfaceContainerHighest = Night.PanelHigher,
    inverseSurface = Night.Text,
    inverseOnSurface = Night.Ground,
    outline = Night.HairlineStrong,
    outlineVariant = Night.Hairline,
    error = Night.Danger,
    onError = Color.White,
    errorContainer = Color(0xFF3A1016),
    onErrorContainer = Color(0xFFFFB3B5),
)

/** The dark world both apps live in, whatever the phone's own theme. */
@Composable
fun NightTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NightColors, typography = NightTypography) {
        // No Surface sits at the root, so without this, text, icons and tap ripples would default to black.
        CompositionLocalProvider(LocalContentColor provides Night.Text, content = content)
    }
}
