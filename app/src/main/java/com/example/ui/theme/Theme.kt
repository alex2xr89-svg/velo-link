package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.example.model.StereoOptions

fun resolveAccentColor(accentStyle: String): Color {
    return StereoOptions.accentStyles
        .firstOrNull { it.key == accentStyle }
        ?.swatch
        ?: NeonGreen
}

fun buildVeloDarkColorScheme(accentStyle: String = "neon_green"): ColorScheme {
    val accent = resolveAccentColor(accentStyle)
    val onAccent = if (accent.luminance() > 0.36f) ObsidianBg else TextPrimary
    val accentContainer = lerp(ObsidianBg, accent, 0.18f)
    val onAccentContainer = lerp(accent, Color.White, 0.35f)
    val accentDim = lerp(accent, Color.Black, 0.2f)

    return darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accentContainer,
        onPrimaryContainer = onAccentContainer,
        secondary = accentDim,
        onSecondary = onAccent,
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
}

private val VeloShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun VeloLinkTheme(
    accentStyle: String = "neon_green",
    content: @Composable () -> Unit
) {
    val colorScheme = remember(accentStyle) {
        buildVeloDarkColorScheme(accentStyle)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = VeloShapes,
        content = content
    )
}
