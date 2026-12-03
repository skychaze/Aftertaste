package com.example.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.WrappedTheme

@Composable
fun rememberAnimationsEnabled(): Boolean {
    if (LocalInspectionMode.current) return false
    if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return false
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }
}

/**
 * Ambient Spotify Wrapped backdrop with soft layered luminous orbs behind frosted glass cards.
 */
@Composable
fun WrappedAmbientBackdrop(
    modifier: Modifier = Modifier,
    accentOverride: Color? = null,
) {
    val colors = WrappedTheme.colors
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(colors.canvasBase)

        val primaryOrb = accentOverride?.copy(alpha = if (colors.isDark) 0.34f else 0.22f) ?: colors.orbPrimary
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryOrb, Color.Transparent),
                center = Offset(size.width * 0.14f, size.height * 0.08f),
                radius = size.width * 0.85f,
            ),
            radius = size.width * 0.85f,
            center = Offset(size.width * 0.14f, size.height * 0.08f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.orbSecondary, Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.32f),
                radius = size.width * 0.78f,
            ),
            radius = size.width * 0.78f,
            center = Offset(size.width * 0.92f, size.height * 0.32f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.orbTertiary, Color.Transparent),
                center = Offset(size.width * 0.18f, size.height * 0.76f),
                radius = size.width * 0.72f,
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.18f, size.height * 0.76f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(colors.orbWarm, Color.Transparent),
                center = Offset(size.width * 0.86f, size.height * 0.92f),
                radius = size.width * 0.65f,
            ),
            radius = size.width * 0.65f,
            center = Offset(size.width * 0.86f, size.height * 0.92f),
        )
    }
}

/**
 * Translucent frosted-glass surface with subtle top sheen and specular luminous border.
 */
@Composable
fun Modifier.frostedGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
): Modifier {
    val colors = WrappedTheme.colors
    val baseFill = if (elevated) colors.glassSurfaceElevated else colors.glassSurface
    val topSheen = tint?.copy(alpha = if (colors.isDark) 0.24f else 0.16f) ?: colors.glassHighlightTop
    val bottomFill = tint?.copy(alpha = if (colors.isDark) 0.10f else 0.05f) ?: baseFill
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            tint?.copy(alpha = if (colors.isDark) 0.55f else 0.45f) ?: colors.glassBorder,
            colors.glassBorderSubtle,
            colors.glassBorder.copy(alpha = if (colors.isDark) 0.18f else 0.45f),
        )
    )
    return this
        .clip(shape)
        .background(baseFill)
        .background(Brush.verticalGradient(listOf(topSheen, bottomFill)))
        .border(borderWidth, borderBrush, shape)
}

@Composable
fun FrostedGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    tint: Color? = null,
    elevated: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.frostedGlass(
            shape = RoundedCornerShape(cornerRadius),
            tint = tint,
            elevated = elevated,
        ),
        content = content,
    )
}

@Composable
fun AnimatedEqualizerBars(
    color: Color,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barHeight: Dp = 14.dp,
) {
    val animate = isPlaying && rememberAnimationsEnabled()
    val h1: Float
    val h2: Float
    val h3: Float
    if (animate) {
        val transition = rememberInfiniteTransition(label = "eq_bars")
        h1 = transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "eq_1",
        ).value
        h2 = transition.animateFloat(
            initialValue = 0.95f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(360, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "eq_2",
        ).value
        h3 = transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 0.88f,
            animationSpec = infiniteRepeatable(tween(510, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "eq_3",
        ).value
    } else {
        h1 = 0.55f
        h2 = 0.90f
        h3 = 0.45f
    }

    Row(
        modifier = modifier.height(barHeight),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(h1, h2, h3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(barHeight * fraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
    }
}
