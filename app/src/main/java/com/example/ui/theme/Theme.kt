package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ShadowCinemaColorScheme = darkColorScheme(
    primary = ElectricViolet,
    onPrimary = TextPrimary,
    primaryContainer = DeepViolet,
    onPrimaryContainer = TextPrimary,
    secondary = CinemaBlue,
    onSecondary = CinemaObsidian,
    secondaryContainer = SapphireBlue,
    onSecondaryContainer = TextPrimary,
    tertiary = AmberSlate,
    onTertiary = CinemaObsidian,
    background = CinemaObsidian,
    onBackground = TextPrimary,
    surface = CinemaSurface,
    onSurface = TextPrimary,
    surfaceVariant = CinemaSurfaceElevated,
    onSurfaceVariant = TextMuted,
    outline = CinemaGlassBorder,
    outlineVariant = CinemaGlassBorderSubtle,
    error = CrimsonAlert,
    onError = TextPrimary
)

val CinemaShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

object CinemaBrushes {
    val ObsidianBackdrop = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF05050A),
            Color(0xFF0A0C18),
            Color(0xFF05050A)
        )
    )

    val VioletBlueGlow = Brush.linearGradient(
        colors = listOf(ElectricViolet, SapphireBlue, CinemaBlue)
    )

    val GlassCardBorder = BorderStroke(
        width = 1.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                ElectricViolet.copy(alpha = 0.45f),
                CinemaBlue.copy(alpha = 0.30f)
            )
        )
    )
}

@Composable
fun ShadowVideoTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ShadowCinemaColorScheme,
        typography = CinemaTypography,
        shapes = CinemaShapes,
        content = content
    )
}
