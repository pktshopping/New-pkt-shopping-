package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = PktGreen,
    onPrimary = Color.White,
    primaryContainer = PktGreenContainer,
    onPrimaryContainer = PktOnGreenContainer,
    secondary = PktSaffron,
    onSecondary = Color.White,
    secondaryContainer = PktSaffronContainer,
    onSecondaryContainer = PktOnSaffronContainer,
    tertiary = PktTerracotta,
    onTertiary = Color.White,
    tertiaryContainer = PktTerracottaContainer,
    onTertiaryContainer = PktOnSaffronContainer,
    background = PktIvoryBg,
    onBackground = PktInk,
    surface = PktSurfaceCard,
    onSurface = PktInk,
    surfaceVariant = PktSurfaceWarm,
    onSurfaceVariant = PktMutedInk,
    surfaceContainerLowest = PktSurfaceCard,
    surfaceContainerLow = PktIvoryBg,
    surfaceContainer = PktSurfaceWarm,
    surfaceContainerHigh = PktSurfaceDeep,
    outline = PktOutline,
    error = PktErrorRed,
    onError = Color.White,
    errorContainer = PktErrorContainer
)

private val DarkColorScheme = darkColorScheme(
    primary = PktDarkGreen,
    onPrimary = PktDarkOnGreen,
    primaryContainer = PktDarkGreenContainer,
    onPrimaryContainer = PktGreenContainer,
    secondary = PktDarkSaffron,
    onSecondary = Color(0xFF3F2300),
    secondaryContainer = PktDarkSaffronContainer,
    onSecondaryContainer = PktSaffronContainer,
    tertiary = PktDarkSaffron,
    onTertiary = Color(0xFF3F2300),
    background = PktDarkBg,
    onBackground = PktDarkInk,
    surface = PktDarkSurface,
    onSurface = PktDarkInk,
    surfaceVariant = PktDarkSurfaceHigh,
    onSurfaceVariant = PktDarkMutedInk,
    surfaceContainerLowest = PktDarkBg,
    surfaceContainerLow = PktDarkSurface,
    surfaceContainer = PktDarkSurfaceHigh,
    outline = PktDarkOutline,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005)
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PktShoppingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
