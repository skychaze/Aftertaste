package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalWrappedColors = staticCompositionLocalOf { DarkWrappedColors }

object WrappedTheme {
    val colors: WrappedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWrappedColors.current
}

private val WrappedDarkColorScheme = darkColorScheme(
    primary = DarkWrappedColors.primary,
    onPrimary = DarkWrappedColors.onPrimary,
    primaryContainer = DarkWrappedColors.navSelectedPill,
    onPrimaryContainer = DarkWrappedColors.textPrimary,
    secondary = DarkWrappedColors.cyanAccent,
    onSecondary = Color(0xFF090911),
    secondaryContainer = DarkWrappedColors.glassSurfaceElevated,
    onSecondaryContainer = DarkWrappedColors.textPrimary,
    tertiary = DarkWrappedColors.amberAccent,
    onTertiary = Color(0xFF090911),
    background = DarkWrappedColors.canvasBase,
    onBackground = DarkWrappedColors.textPrimary,
    surface = DarkWrappedColors.sheetSurface,
    surfaceContainer = DarkWrappedColors.glassSurface,
    surfaceContainerLow = DarkWrappedColors.canvasBase,
    surfaceContainerHigh = DarkWrappedColors.sheetSurface,
    surfaceContainerHighest = DarkWrappedColors.glassSurfaceElevated,
    surfaceTint = DarkWrappedColors.primary,
    onSurface = DarkWrappedColors.textPrimary,
    surfaceVariant = DarkWrappedColors.glassSurfaceElevated,
    onSurfaceVariant = DarkWrappedColors.textSecondary,
    outline = DarkWrappedColors.textMuted,
)

private val WrappedLightColorScheme = lightColorScheme(
    primary = LightWrappedColors.primary,
    onPrimary = Color.White,
    primaryContainer = LightWrappedColors.navSelectedPill,
    onPrimaryContainer = LightWrappedColors.textPrimary,
    secondary = LightWrappedColors.secondaryAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7E6D8),
    onSecondaryContainer = LightWrappedColors.textPrimary,
    tertiary = LightWrappedColors.amberAccent,
    onTertiary = Color.White,
    background = LightWrappedColors.canvasBase,
    onBackground = LightWrappedColors.textPrimary,
    surface = LightWrappedColors.sheetSurface,
    surfaceContainer = LightWrappedColors.glassSurface,
    surfaceContainerLow = LightWrappedColors.canvasBase,
    surfaceContainerHigh = LightWrappedColors.sheetSurface,
    surfaceContainerHighest = LightWrappedColors.glassSurfaceElevated,
    surfaceTint = LightWrappedColors.primary,
    onSurface = LightWrappedColors.textPrimary,
    surfaceVariant = Color(0xFFF7E6D8),
    onSurfaceVariant = LightWrappedColors.textSecondary,
    outline = LightWrappedColors.textMuted,
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val wrappedColors = if (darkTheme) DarkWrappedColors else LightWrappedColors
    val materialScheme = if (darkTheme) WrappedDarkColorScheme else WrappedLightColorScheme
    CompositionLocalProvider(LocalWrappedColors provides wrappedColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = Typography,
            content = content,
        )
    }
}
