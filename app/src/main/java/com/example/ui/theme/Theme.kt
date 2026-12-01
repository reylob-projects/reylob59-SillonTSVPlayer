package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ChapterPlayerDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnCyan,
    primaryContainer = CyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = CinemaAmber,
    onSecondary = OnAmber,
    secondaryContainer = AmberContainer,
    onSecondaryContainer = CinemaAmber,
    tertiary = EmeraldCast,
    onTertiary = OnCyan,
    background = ObsidianBackground,
    onBackground = CrispWhite,
    surface = SlateTheaterSurface,
    onSurface = CrispWhite,
    surfaceVariant = ElevatedMidnight,
    onSurfaceVariant = MutedSlate,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = SlateTheaterSurface,
    surfaceContainer = ElevatedMidnight,
    surfaceContainerHigh = HigherMidnight,
    outline = SubtleOutline,
    outlineVariant = SubtleOutline,
    error = CoralError,
    onError = CrispWhite
)

private val ChapterPlayerShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun ChapterPlayerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ChapterPlayerDarkColorScheme,
        typography = ChapterPlayerTypography,
        shapes = ChapterPlayerShapes,
        content = content
    )
}
