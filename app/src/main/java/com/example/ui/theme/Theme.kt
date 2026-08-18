package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Shaded black, blue, grey, and white - premium dark theme
private val DarkColorScheme = darkColorScheme(
    primary = LightNeonBlue,
    onPrimary = Color.White,
    secondary = HighTechBlue,
    onSecondary = Color.White,
    tertiary = CoolMutedGrey,
    background = PremiumDeepBlack,
    onBackground = Color.White,
    surface = PremiumObsidian,
    onSurface = Color.White,
    surfaceVariant = SlateCharcoal,
    onSurfaceVariant = SteelLightGrey,
    error = CoralAlert
)

// Clean white, cool blue-grey engineering light theme
private val LightColorScheme = lightColorScheme(
    primary = HighTechBlue,
    onPrimary = Color.White,
    secondary = LightNeonBlue,
    onSecondary = Color.White,
    tertiary = CoolMutedGrey,
    background = Color(0xFFF8FAFC), // Slate light grey-white base
    onBackground = PremiumDeepBlack,
    surface = Color.White,
    onSurface = PremiumDeepBlack,
    surfaceVariant = Color(0xFFEDF2F7),
    onSurfaceVariant = CoolMutedGrey,
    error = CoralAlert
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true, // default to dark mode
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
