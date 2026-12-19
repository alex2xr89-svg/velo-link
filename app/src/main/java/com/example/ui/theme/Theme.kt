package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VeloDarkColorScheme = darkColorScheme(
    primary = NeonGreen,
    onPrimary = OnNeonGreen,
    primaryContainer = NeonGreenContainer,
    onPrimaryContainer = OnNeonGreenContainer,
    secondary = NeonGreenDim,
    onSecondary = OnNeonGreen,
    secondaryContainer = SurfaceHighest,
    onSecondaryContainer = TextPrimary,
    tertiary = StatusInfo,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SurfaceLow,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceMid,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceMid,
    surfaceContainerHigh = SurfaceHigh,
    surfaceContainerHighest = SurfaceHighest,
    outline = BorderSubtle,
    outlineVariant = SurfaceHigh,
    error = StatusError,
    onError = ObsidianBg,
    errorContainer = StatusErrorContainer,
    onErrorContainer = StatusError
)

private val VeloShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun VeloLinkTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = VeloDarkColorScheme,
        typography = Typography,
        shapes = VeloShapes,
        content = content
    )
}
