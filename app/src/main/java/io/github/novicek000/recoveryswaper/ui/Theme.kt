package io.github.novicek000.recoveryswaper.ui

import android.os.Build
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.novicek000.recoveryswaper.R

// Used below Android 12, where there are no wallpaper colours.
private val Light = lightColorScheme(
    primary = Color(0xFF0B5CAD),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE2FF),
    onPrimaryContainer = Color(0xFF04264D),
    secondary = Color(0xFF4B5F7A),
    secondaryContainer = Color(0xFFBFE8D2),
    onSecondaryContainer = Color(0xFF062A19),
    tertiary = Color(0xFF7A5200),
    tertiaryContainer = Color(0xFFFFD9A8),
    onTertiaryContainer = Color(0xFF2B1A00),
    background = Color(0xFFF5F8FF),
    onBackground = Color(0xFF161C26),
    surface = Color(0xFFF5F8FF),
    onSurface = Color(0xFF161C26),
    onSurfaceVariant = Color(0xFF46505F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEEF3FC),
    surfaceContainer = Color(0xFFE6ECF7),
    surfaceContainerHigh = Color(0xFFDFE6F3),
    surfaceContainerHighest = Color(0xFFD8E0EF),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA5C8FF),
    onPrimary = Color(0xFF00315F),
    primaryContainer = Color(0xFF004786),
    onPrimaryContainer = Color(0xFFD5E3FF),
    secondary = Color(0xFFB4C8E8),
    secondaryContainer = Color(0xFF1F4D37),
    onSecondaryContainer = Color(0xFFBFE8D2),
    tertiary = Color(0xFFFFBA5C),
    tertiaryContainer = Color(0xFF5D3F00),
    onTertiaryContainer = Color(0xFFFFDDB3),
    background = Color(0xFF0F141B),
    onBackground = Color(0xFFE0E6F0),
    surface = Color(0xFF0F141B),
    onSurface = Color(0xFFE0E6F0),
    onSurfaceVariant = Color(0xFFBCC5D3),
    surfaceContainerLowest = Color(0xFF0A0E14),
    surfaceContainerLow = Color(0xFF171C24),
    surfaceContainer = Color(0xFF1B2129),
    surfaceContainerHigh = Color(0xFF262C35),
    surfaceContainerHighest = Color(0xFF313741),
)

private fun robotoFlex(weight: Int, width: Float) = Font(
    R.font.roboto_flex,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private val Body = FontFamily(robotoFlex(400, 100f), robotoFlex(500, 100f), robotoFlex(600, 100f), robotoFlex(700, 100f))
private val Wide = FontFamily(robotoFlex(800, 125f))

private fun TextStyle.wide() = copy(fontFamily = Wide, fontWeight = FontWeight.ExtraBold)
private fun TextStyle.body(weight: Int? = null) =
    copy(fontFamily = Body, fontWeight = weight?.let(::FontWeight) ?: fontWeight)

private val AppTypography = Typography().run {
    copy(
        displaySmall = displaySmall.wide(),
        headlineLarge = headlineLarge.wide(),
        headlineMedium = headlineMedium.wide(),
        headlineSmall = headlineSmall.wide(),
        titleLarge = titleLarge.body(700),
        titleMedium = titleMedium.body(600),
        titleSmall = titleSmall.body(600),
        bodyLarge = bodyLarge.body(),
        bodyMedium = bodyMedium.body(),
        bodySmall = bodySmall.body(),
        labelLarge = labelLarge.body(600),
        labelMedium = labelMedium.body(600),
        labelSmall = labelSmall.body(600),
    )
}

@Composable
fun AppTheme(dark: Boolean, wallpaperColors: Boolean = Build.VERSION.SDK_INT >= 31, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = when {
        wallpaperColors && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialExpressiveTheme(
        colorScheme = colors,
        motionScheme = MotionScheme.expressive(),
        typography = AppTypography,
        content = content,
    )
}
