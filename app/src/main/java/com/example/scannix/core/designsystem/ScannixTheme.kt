package com.example.scannix.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ScannixLightColorScheme = lightColorScheme(
    primary = ScannixForest,
    onPrimary = Color.White,
    primaryContainer = ScannixEmeraldContainer,
    onPrimaryContainer = ScannixOnEmeraldContainer,
    secondary = ScannixEmerald,
    onSecondary = Color.White,
    secondaryContainer = ScannixMintTint,
    onSecondaryContainer = ScannixForest,
    tertiary = ScannixForestDeep,
    onTertiary = Color.White,
    background = ScannixLightBg,
    onBackground = ScannixLightOnSurface,
    surface = ScannixLightSurface,
    onSurface = ScannixLightOnSurface,
    surfaceVariant = ScannixLightSurfaceAlt,
    onSurfaceVariant = ScannixLightOnSurfaceVariant,
    surfaceContainerLowest = ScannixLightSurface,
    surfaceContainerLow = ScannixLightBg,
    surfaceContainer = ScannixLightSurfaceAlt,
    surfaceContainerHigh = ScannixLightSurfaceContainer,
    surfaceContainerHighest = ScannixLightOutlineVariant,
    outline = ScannixLightOutline,
    outlineVariant = ScannixLightOutlineVariant,
    error = ScannixRed,
    onError = Color.White,
    errorContainer = ScannixRedContainer,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val ScannixDarkColorScheme = darkColorScheme(
    primary = ScannixEmeraldSoft,
    onPrimary = Color(0xFF042618),
    primaryContainer = ScannixForest,
    onPrimaryContainer = ScannixEmeraldContainer,
    secondary = ScannixEmerald,
    onSecondary = Color(0xFF042618),
    secondaryContainer = Color(0xFF103828),
    onSecondaryContainer = ScannixEmeraldSoft,
    tertiary = ScannixEmeraldContainer,
    onTertiary = Color(0xFF042618),
    background = ScannixDarkBg,
    onBackground = ScannixDarkOnSurface,
    surface = ScannixDarkSurface,
    onSurface = ScannixDarkOnSurface,
    surfaceVariant = ScannixDarkSurfaceAlt,
    onSurfaceVariant = ScannixDarkOnSurfaceVariant,
    surfaceContainerLowest = ScannixDarkBg,
    surfaceContainerLow = ScannixDarkSurface,
    surfaceContainer = ScannixDarkSurfaceAlt,
    surfaceContainerHigh = ScannixDarkSurfaceContainer,
    surfaceContainerHighest = Color(0xFF2B3A34),
    outline = ScannixDarkOutline,
    outlineVariant = ScannixDarkOutlineVariant,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

@Composable
fun ScannixTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ScannixDarkColorScheme else ScannixLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = ScannixTypography,
        shapes = ScannixShapes,
        content = content
    )
}
