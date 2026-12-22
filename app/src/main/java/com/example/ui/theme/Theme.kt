package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ZuhriDarkColorScheme = darkColorScheme(
    primary = BullionGold,
    onPrimary = VoidObsidian,
    primaryContainer = GoldContainer,
    onPrimaryContainer = ChampagneGold,
    secondary = IceCyan,
    onSecondary = VoidObsidian,
    secondaryContainer = CyanDim,
    onSecondaryContainer = IceCyan,
    tertiary = EmeraldBuy,
    onTertiary = VoidObsidian,
    tertiaryContainer = EmeraldDim,
    onTertiaryContainer = EmeraldBuy,
    error = CrimsonSell,
    onError = InkPrimary,
    errorContainer = CrimsonDim,
    onErrorContainer = CrimsonSell,
    background = VoidObsidian,
    onBackground = InkPrimary,
    surface = CarbonSurface,
    onSurface = InkPrimary,
    surfaceVariant = ElevatedGraphite,
    onSurfaceVariant = InkSecondary,
    outline = HairlineBorder,
    outlineVariant = SubtleBorder,
    surfaceContainerLowest = VoidObsidian,
    surfaceContainerLow = DeepSlate,
    surfaceContainer = CarbonSurface,
    surfaceContainerHigh = ElevatedGraphite,
    surfaceContainerHighest = HighGraphite
)

private val ZuhriShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp)
)

@Composable
fun ZuhriTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZuhriDarkColorScheme,
        typography = Typography,
        shapes = ZuhriShapes,
        content = content
    )
}
