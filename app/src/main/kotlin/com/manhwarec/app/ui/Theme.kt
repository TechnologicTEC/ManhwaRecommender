package com.manhwarec.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.manhwarec.app.R
import com.manhwarec.model.LibraryStatus

/*
 * v2 theme: "Cover Stage" layout with "Paper" colours (docs/design/v2-design.md, Figma page
 * "★ v2 — Cover Stage × Paper colours"). The app follows the phone's light/dark setting and no longer
 * uses wallpaper colours, which is what made v1 look grey.
 */

private val LightColors = lightColorScheme(
    primary = Color(0xFF9C3D24), onPrimary = Color.White,
    primaryContainer = Color(0xFFF3DDD2), onPrimaryContainer = Color(0xFF5C2010), inversePrimary = Color(0xFFF3DDD2),
    // Tonal buttons and other "secondary" pieces use the surface-high colour.
    secondary = Color(0xFF6A6257), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAE3D6), onSecondaryContainer = Color(0xFF1F1B16),
    tertiary = Color(0xFF4E6B4A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEAE3D6), onTertiaryContainer = Color(0xFF1F1B16),
    background = Color(0xFFF4EFE6), onBackground = Color(0xFF1F1B16),
    surface = Color(0xFFFBF8F2), onSurface = Color(0xFF1F1B16),
    surfaceVariant = Color(0xFFEAE3D6), onSurfaceVariant = Color(0xFF6A6257),
    surfaceTint = Color(0xFF9C3D24),
    surfaceBright = Color(0xFFFBF8F2), surfaceDim = Color(0xFFEAE3D6),
    surfaceContainerLowest = Color(0xFFFBF8F2), surfaceContainerLow = Color(0xFFFBF8F2), surfaceContainer = Color(0xFFFBF8F2),
    surfaceContainerHigh = Color(0xFFEAE3D6), surfaceContainerHighest = Color(0xFFEAE3D6),
    inverseSurface = Color(0xFF1F1B16), inverseOnSurface = Color(0xFFFBF8F2),
    outline = Color(0xFFD8CFBF), outlineVariant = Color(0xFFD8CFBF),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE59A80), onPrimary = Color(0xFF2E1007),
    primaryContainer = Color(0xFF4A2418), onPrimaryContainer = Color(0xFFF6D5C8), inversePrimary = Color(0xFF9C3D24),
    secondary = Color(0xFFA69D90), onSecondary = Color(0xFF161412),
    secondaryContainer = Color(0xFF2A2622), onSecondaryContainer = Color(0xFFEDE6DA),
    tertiary = Color(0xFFA8C3A3), onTertiary = Color(0xFF16261A),
    tertiaryContainer = Color(0xFF2A2622), onTertiaryContainer = Color(0xFFEDE6DA),
    background = Color(0xFF161412), onBackground = Color(0xFFEDE6DA),
    surface = Color(0xFF1E1B18), onSurface = Color(0xFFEDE6DA),
    surfaceVariant = Color(0xFF2A2622), onSurfaceVariant = Color(0xFFA69D90),
    surfaceTint = Color(0xFFE59A80),
    surfaceBright = Color(0xFF2A2622), surfaceDim = Color(0xFF161412),
    surfaceContainerLowest = Color(0xFF1E1B18), surfaceContainerLow = Color(0xFF1E1B18), surfaceContainer = Color(0xFF1E1B18),
    surfaceContainerHigh = Color(0xFF2A2622), surfaceContainerHighest = Color(0xFF2A2622),
    inverseSurface = Color(0xFFEDE6DA), inverseOnSurface = Color(0xFF1E1B18),
    outline = Color(0xFF3B3530), outlineVariant = Color(0xFF3B3530),
)

/** Colours v2 needs that Material 3 has no slot for. */
@Immutable
data class ExtendedColors(
    /** A number going the good way (sage). */
    val trendUp: Color,
    /** The dark wash on covers; text on it is always [onCover]. */
    val coverScrim: Color,
    val onCover: Color = Color.White,
    /** Sparkle icons and the genre line on covers: fixed, they sit on the dark scrim in both modes. */
    val coverAccent: Color = Color(0xFFE59A80),
    /** The rating star on covers. */
    val star: Color = Color(0xFFE9B872),
    /** The soft terracotta glow behind the Rate Finished cover. */
    val glow: Color,
    /** The snackbar's action ("Undo"): the wash colour, because terracotta fails contrast on the dark snackbar. */
    val snackbarAction: Color,
    /** The status dot's colour per library status (Plan to Read is drawn as a ring in its colour). */
    val status: Map<LibraryStatus, Color>,
)

/*
 * Status colours, all from the Paper palette's family. Each passes 4.5:1 on paper, surface and
 * surface-high in its mode, so it could carry text too; next to their labels the dots only need 3:1.
 * Tried is slate blue: the one cool colour, so it never reads as On-hold's ochre or Dropped's grey.
 */
private val LightStatus = mapOf(
    LibraryStatus.READING to Color(0xFF9C3D24),
    LibraryStatus.COMPLETED to Color(0xFF4E6B4A),
    LibraryStatus.ON_HOLD to Color(0xFF7E5D10),
    LibraryStatus.TRIED to Color(0xFF3F6385),
    LibraryStatus.DROPPED to Color(0xFF6A6257),
    LibraryStatus.PLAN_TO_READ to Color(0xFF6A6257),
)
private val DarkStatus = mapOf(
    LibraryStatus.READING to Color(0xFFE59A80),
    LibraryStatus.COMPLETED to Color(0xFFA8C3A3),
    LibraryStatus.ON_HOLD to Color(0xFFE9B872),
    LibraryStatus.TRIED to Color(0xFF9DBAD6),
    LibraryStatus.DROPPED to Color(0xFFA69D90),
    LibraryStatus.PLAN_TO_READ to Color(0xFFA69D90),
)

private val LightExtended = ExtendedColors(
    trendUp = Color(0xFF4E6B4A), coverScrim = Color(0xFF16130F),
    glow = Color(0x59C26A4E), snackbarAction = Color(0xFFF3DDD2), status = LightStatus,
)
private val DarkExtended = ExtendedColors(
    trendUp = Color(0xFFA8C3A3), coverScrim = Color(0xFF0E0C0A),
    glow = Color(0x66E59A80), snackbarAction = Color(0xFF9C3D24), status = DarkStatus,
)

val LocalExtendedColors = staticCompositionLocalOf { LightExtended }

/** `MaterialTheme.extended.trendUp` and friends. */
val MaterialTheme.extended: ExtendedColors
    @Composable @ReadOnlyComposable get() = LocalExtendedColors.current

/** Manrope, bundled (one variable-weight file) so it works offline and never flashes a fallback font. */
@OptIn(ExperimentalTextApi::class)
private fun manrope(weight: FontWeight) =
    Font(R.font.manrope, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

val Manrope = FontFamily(
    manrope(FontWeight.Normal), manrope(FontWeight.Medium), manrope(FontWeight.SemiBold),
    manrope(FontWeight.Bold), manrope(FontWeight.ExtraBold),
)

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double = 0.0) = TextStyle(
    fontFamily = Manrope, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
)

/**
 * The v2 type scale. Display: screen titles. Headline: the hero title and big numbers. Title: section
 * and card titles. Body: reasons, synopsis. Label: chips and buttons. bodySmall is the 12 sp caption.
 */
val AppTypography = Typography(
    displayLarge = style(40, 44, FontWeight.ExtraBold, -0.02),
    displayMedium = style(36, 40, FontWeight.ExtraBold, -0.02),
    displaySmall = style(32, 36, FontWeight.ExtraBold, -0.02),
    headlineLarge = style(32, 36, FontWeight.ExtraBold, -0.02),
    headlineMedium = style(28, 32, FontWeight.ExtraBold, -0.01),
    headlineSmall = style(24, 30, FontWeight.ExtraBold, -0.01),
    titleLarge = style(20, 22, FontWeight.ExtraBold),
    titleMedium = style(17, 22, FontWeight.Bold),
    titleSmall = style(15, 20, FontWeight.Bold),
    bodyLarge = style(15, 20, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    bodySmall = style(12, 16, FontWeight.Medium),
    labelLarge = style(14, 16, FontWeight.Bold),
    labelMedium = style(13, 16, FontWeight.SemiBold),
    labelSmall = style(11, 16, FontWeight.Medium),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtendedColors provides if (dark) DarkExtended else LightExtended) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
