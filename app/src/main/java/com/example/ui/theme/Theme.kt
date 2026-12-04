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
import com.example.data.model.ThemePreference

private val HelloLightColors = lightColorScheme(
    primary = HelloEmerald,
    onPrimary = Color.White,
    primaryContainer = HelloMintContainer,
    onPrimaryContainer = HelloEmeraldDark,
    secondary = HelloMint,
    onSecondary = Color.White,
    secondaryContainer = HelloLightSurfaceVariant,
    onSecondaryContainer = HelloLightOnSurface,
    background = HelloLightBackground,
    onBackground = HelloLightOnSurface,
    surface = HelloLightSurface,
    onSurface = HelloLightOnSurface,
    surfaceVariant = HelloLightSurfaceVariant,
    onSurfaceVariant = HelloLightOnSurfaceVariant,
    error = HelloCoral,
    onError = Color.White
)

private val HelloDarkColors = darkColorScheme(
    primary = HelloMint,
    onPrimary = Color(0xFF00241D),
    primaryContainer = HelloEmeraldDark,
    onPrimaryContainer = HelloMintLight,
    secondary = HelloEmerald,
    onSecondary = Color.White,
    secondaryContainer = HelloDarkSurfaceVariant,
    onSecondaryContainer = HelloDarkOnSurface,
    background = HelloDarkBackground,
    onBackground = HelloDarkOnSurface,
    surface = HelloDarkSurface,
    onSurface = HelloDarkOnSurface,
    surfaceVariant = HelloDarkSurfaceVariant,
    onSurfaceVariant = HelloDarkOnSurfaceVariant,
    error = HelloCoral,
    onError = Color.White
)

private val HelloShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun HelloTheme(
    themePreference: ThemePreference = ThemePreference.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themePreference) {
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (useDark) HelloDarkColors else HelloLightColors,
        typography = HelloTypography,
        shapes = HelloShapes,
        content = content
    )
}
