package com.example.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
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

@Composable
fun WrappedAmbientBackdrop(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(WrappedTheme.colors.canvasBase))
}

val FeatureShape = RoundedCornerShape(28.dp, 28.dp, 28.dp, 10.dp)

@Composable
fun Modifier.frostedGlass(
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color? = null,
    elevated: Boolean = false,
    borderWidth: Dp = 1.dp,
): Modifier {
    val colors = WrappedTheme.colors
    val baseFill = if (elevated) colors.glassSurfaceElevated else colors.glassSurface
    val fill = tint?.copy(alpha = if (colors.isDark) 0.07f else 0.04f)
        ?.compositeOver(baseFill) ?: baseFill
    return clip(shape)
        .background(fill)
        .border(borderWidth, if (elevated) colors.glassBorder else colors.glassBorderSubtle, shape)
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
