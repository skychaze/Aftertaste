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
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2B1B4D),
    onPrimaryContainer = DarkWrappedColors.textPrimary,
    secondary = DarkWrappedColors.cyanAccent,
    onSecondary = Color(0xFF090911),
    secondaryContainer = Color(0xFF1F1F36),
    onSecondaryContainer = DarkWrappedColors.textPrimary,
    tertiary = DarkWrappedColors.amberAccent,
    onTertiary = Color(0xFF090911),
    background = DarkWrappedColors.canvasBase,
    onBackground = DarkWrappedColors.textPrimary,
    surface = DarkWrappedColors.sheetSurface,
    onSurface = DarkWrappedColors.textPrimary,
    surfaceVariant = Color(0xFF1F1F36),
    onSurfaceVariant = DarkWrappedColors.textSecondary,
    outline = DarkWrappedColors.glassBorder,
)

private val WrappedLightColorScheme = lightColorScheme(
    primary = LightWrappedColors.primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E0FF),
    onPrimaryContainer = LightWrappedColors.textPrimary,
    secondary = LightWrappedColors.secondaryAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFECE9FA),
    onSecondaryContainer = LightWrappedColors.textPrimary,
    tertiary = LightWrappedColors.amberAccent,
    onTertiary = Color.White,
    background = LightWrappedColors.canvasBase,
    onBackground = LightWrappedColors.textPrimary,
    surface = Color.White,
    onSurface = LightWrappedColors.textPrimary,
    surfaceVariant = Color(0xFFECE9FA),
    onSurfaceVariant = LightWrappedColors.textSecondary,
    outline = LightWrappedColors.glassBorderSubtle,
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
