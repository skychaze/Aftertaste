package com.example.ui.theme

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.ui.components.LocalAnimationsEnabled
import com.example.ui.components.computeAnimationsEnabled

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
    primaryContainer = Color(0xFF233D52),
    onPrimaryContainer = DarkWrappedColors.textPrimary,
    secondary = DarkWrappedColors.cyanAccent,
    onSecondary = Color(0xFF090911),
    secondaryContainer = Color(0xFF1F3546),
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
    surfaceVariant = Color(0xFF1F3546),
    onSurfaceVariant = DarkWrappedColors.textSecondary,
    outline = DarkWrappedColors.textMuted,
)

private val WrappedLightColorScheme = lightColorScheme(
    primary = LightWrappedColors.primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC3DBEC),
    onPrimaryContainer = LightWrappedColors.textPrimary,
    secondary = LightWrappedColors.secondaryAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E5F0),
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
    surfaceVariant = Color(0xFFD5E5F0),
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
    val animationsEnabled = computeAnimationsEnabled()
    CompositionLocalProvider(
        LocalWrappedColors provides wrappedColors,
        LocalAnimationsEnabled provides animationsEnabled,
    ) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = Typography,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides wrappedColors.textPrimary,
                content = content,
            )
        }
    }
}
