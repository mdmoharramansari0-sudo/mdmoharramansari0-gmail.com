package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LiveCamDarkColorScheme = darkColorScheme(
    primary = ViewfinderCyan,
    onPrimary = ObsidianBg,
    primaryContainer = ViewfinderCyanDark,
    onPrimaryContainer = ViewfinderCyan,
    secondary = LiveCrimson,
    onSecondary = OpticalWhite,
    secondaryContainer = LiveCrimsonDark,
    onSecondaryContainer = LiveCrimson,
    tertiary = SignalEmerald,
    onTertiary = ObsidianBg,
    tertiaryContainer = SignalEmeraldDark,
    onTertiaryContainer = SignalEmerald,
    background = ObsidianBg,
    onBackground = OpticalWhite,
    surface = ObsidianSurface,
    onSurface = OpticalWhite,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = SlateSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianCard,
    surfaceContainerHigh = ObsidianElevated,
    surfaceContainerHighest = ObsidianElevated,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutline,
    error = LiveCrimson,
    onError = OpticalWhite,
    errorContainer = LiveCrimsonDark,
    onErrorContainer = LiveCrimson
)

val LiveCamShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LiveCamTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LiveCamDarkColorScheme,
        typography = LiveCamTypography,
        shapes = LiveCamShapes,
        content = content
    )
}
