package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val TitaniumDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnElectricCyan,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = ElectricViolet,
    onSecondary = TextPrimaryDark,
    secondaryContainer = ElectricVioletContainer,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = EmeraldShield,
    onTertiary = TitaniumObsidian,
    tertiaryContainer = EmeraldShieldContainer,
    onTertiaryContainer = EmeraldShield,
    background = TitaniumObsidian,
    onBackground = TextPrimaryDark,
    surface = TitaniumSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = TitaniumCard,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = TitaniumObsidian,
    surfaceContainerLow = TitaniumSurface,
    surfaceContainer = TitaniumCard,
    surfaceContainerHigh = TitaniumElevated,
    outline = TitaniumBorder,
    outlineVariant = TitaniumElevated,
    error = CrimsonAlert,
    onError = TextPrimaryDark,
    errorContainer = CrimsonContainer,
    onErrorContainer = TextPrimaryDark
)

private val TitaniumLightColorScheme = lightColorScheme(
    primary = CobaltPrimaryLight,
    onPrimary = TitaniumMistSurface,
    primaryContainer = CobaltContainerLight,
    onPrimaryContainer = TextPrimaryLight,
    secondary = SovereignCobalt,
    onSecondary = TitaniumMistSurface,
    secondaryContainer = TitaniumMistVariant,
    onSecondaryContainer = TextPrimaryLight,
    tertiary = EmeraldShield,
    onTertiary = TitaniumMistSurface,
    background = TitaniumMist,
    onBackground = TextPrimaryLight,
    surface = TitaniumMistSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = TitaniumMistVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = TitaniumMistVariant,
    error = CrimsonAlert
)

val PrismVaultShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun PrismVaultTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) TitaniumDarkColorScheme else TitaniumLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PrismVaultTypography,
        shapes = PrismVaultShapes,
        content = content
    )
}
