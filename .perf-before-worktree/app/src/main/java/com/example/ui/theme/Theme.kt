package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ApexColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = BgCarbon,
    primaryContainer = PanelElevated,
    onPrimaryContainer = TextPrimary,
    secondary = RacingRed,
    onSecondary = TextPrimary,
    secondaryContainer = PanelGraphite,
    onSecondaryContainer = TextPrimary,
    tertiary = SignalGold,
    onTertiary = BgCarbon,
    background = BgCarbon,
    onBackground = TextPrimary,
    surface = PanelGraphite,
    onSurface = TextPrimary,
    surfaceVariant = PanelElevated,
    onSurfaceVariant = TextSecondary,
    error = RacingRed,
    onError = TextPrimary,
    outline = HairlineBorder
)

private val ApexShapes = Shapes(
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun ApexGpTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ApexColorScheme,
        typography = ApexTypography,
        shapes = ApexShapes,
        content = content
    )
}
