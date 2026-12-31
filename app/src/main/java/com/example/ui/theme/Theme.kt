package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val CineDarkColorScheme = darkColorScheme(
    primary = CineAmber,
    onPrimary = CineOnAmber,
    primaryContainer = CineAmberDim,
    onPrimaryContainer = CineAmber,
    secondary = CineFujiTeal,
    onSecondary = CineVoid,
    tertiary = CinePeakingCyan,
    onTertiary = CineVoid,
    background = CineBackground,
    onBackground = CineTextPrimary,
    surface = CineSurface,
    onSurface = CineTextPrimary,
    surfaceVariant = CineSurfaceElevated,
    onSurfaceVariant = CineTextSecondary,
    outline = CineBorder,
    outlineVariant = CineBorderSubtle,
    error = CineTallyRed,
    onError = CineTextPrimary
)

@Composable
fun CineLutTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CineDarkColorScheme,
        typography = CineTypography,
        content = content
    )
}
