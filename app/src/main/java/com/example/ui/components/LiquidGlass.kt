package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.ui.TrackerTab
import com.example.ui.theme.WrappedTheme
import kotlin.math.roundToInt

// Only the scrolling content is captured. The glass never samples itself.
private val hasEffects = Build.VERSION.SDK_INT >= 31 && !Build.FINGERPRINT.equals("robolectric", true)
internal val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

internal class Backdrop(val layer: GraphicsLayer, val scroll: LazyListState? = null) {
    var origin by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
}

internal fun Modifier.capture(backdrop: Backdrop) = if (!hasEffects) this else onPlaced { backdrop.origin = it.positionInRoot() }
    .drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }

@RequiresApi(33)
private class Lens {
    private val shader = RuntimeShader("""
        uniform shader image;
        uniform float2 bounds;
        uniform float power;
        half4 main(float2 p) {
            float r = min(min(bounds.x,bounds.y) * 0.5, 90.);
            float2 q = p - bounds * 0.5;
            float2 limit = bounds * 0.5 - r;
            float2 v = q - clamp(q, -limit, limit);
            float t = clamp(length(v)/r, 0., 1.);
            float2 uv = p - v * (power * t*t*t + 0.04);
            float2 stepSize = float2(0.02*r, 0.0);
            half4 c = image.eval(uv);
            c.r = image.eval(clamp(uv + stepSize, float2(0.), bounds-1.)).r;
            c.b = image.eval(clamp(uv - stepSize, float2(0.), bounds-1.)).b;
            half luminance = dot(c.rgb, half3(0.2126, 0.7152, 0.0722));
            c.rgb = clamp(mix(half3(luminance), c.rgb, 1.45), 0., c.a);
            return c;
        }
    """.trimIndent())
    fun effect(width: Float, height: Float, strength: Float, radius: Float): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("bounds", width, height)
        shader.setFloatUniform("power", strength)
        val bend = RenderEffect.createRuntimeShaderEffect(shader, "image")
        val blur = RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
        return RenderEffect.createChainEffect(bend, blur).asComposeRenderEffect()
    }
}

@Composable
internal fun Modifier.liquidSurface(backdrop: Backdrop? = LocalBackdrop.current, lens: Boolean = false, pressed: Boolean = false): Modifier {
    val dark = WrappedTheme.colors.isDark
    if (!hasEffects || backdrop == null) return this.background(WrappedTheme.colors.sheetSurface.copy(.96f))
    val position = remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val sample = rememberGraphicsLayer()
    val shader = if (Build.VERSION.SDK_INT >= 33) remember { Lens() } else null
    return onPlaced { position.value = it.positionInRoot() }
        .drawWithCache {
            val blur = if (lens) 1.3.dp.toPx() else 5.dp.toPx()
            sample.renderEffect = if (Build.VERSION.SDK_INT >= 33 && shader != null && size.minDimension > 0) {
                shader.effect(size.width, size.height, if (pressed) .57f else if (lens) .41f else .24f, blur)
            } else BlurEffect(blur, blur, TileMode.Clamp)
            val base = if (dark) Color(0xff102231) else Color(0xffe4eef6)
            val tint = base.copy(alpha = if (lens) .32f else .75f)
            val glow = Brush.verticalGradient(listOf(Color.White.copy(if (lens) .26f else .13f),
                Color.Transparent, Color.Transparent, Color(0x1873cfff)))
            onDrawBehind {
                // Read in draw only. No recomposition or remeasurement on scroll.
                backdrop.scroll?.firstVisibleItemScrollOffset
                backdrop.scroll?.firstVisibleItemIndex
                val offset = backdrop.origin - position.value
                sample.record { translate(offset.x, offset.y) { drawLayer(backdrop.layer) } }
                drawLayer(sample)
                drawRect(tint)
                drawRect(glow)
            }
        }
}

@Composable
internal fun GlassPill(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    lens: Boolean = false,
    pressed: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.clip(CircleShape).liquidSurface(backdrop, lens, pressed)) {
        content()
    }
}

@Composable
internal fun MidnightNavigation(current: TrackerTab, backdrop: Backdrop, select: (TrackerTab) -> Unit) {
    val tabs = TrackerTab.entries
    val colors = WrappedTheme.colors
    var drag by remember { mutableStateOf<Float?>(null) }
    val animated = remember { Animatable(current.ordinal.toFloat()) }
    val latestSelect by rememberUpdatedState(select)
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) { animated.animateTo(current.ordinal.toFloat(), spring(dampingRatio = .78f)) }
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    GlassPill(backdrop, Modifier.fillMaxWidth().height(66.dp).selectableGroup()
        .pointerInput(rtl) {
            fun index(x: Float): Float {
                val fraction = x / size.width
                return ((if (rtl) 1f - fraction else fraction) * tabs.size - .5f).coerceIn(0f, tabs.lastIndex.toFloat())
            }
            detectHorizontalDragGestures(
                onDragStart = { drag = index(it.x) },
                onDragCancel = { drag = null },
                onDragEnd = {
                    drag?.let { value ->
                        scope.launch {
                            animated.snapTo(value)
                            drag = null
                            latestSelect(tabs[value.roundToInt()])
                            animated.animateTo(value.roundToInt().toFloat(), spring(dampingRatio = .78f))
                        }
                    }
                },
            ) { change, _ -> change.consume(); drag = index(change.position.x) }
        }) {
        Box(Modifier.fillMaxSize().padding(4.dp)) {
            GlassPill(backdrop, Modifier.fillMaxHeight().fillMaxWidth(1f / tabs.size)
                .layout { measurable, constraints ->
                    val child = measurable.measure(constraints)
                    layout(child.width, child.height) { child.placeRelative(((drag ?: animated.value) * child.width).roundToInt(), 0) }
                },
                lens = true, pressed = drag != null)
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
            tabs.forEach { tab ->
                val active = (drag?.roundToInt() ?: current.ordinal) == tab.ordinal
                val tint = if (active) colors.textPrimary else colors.textSecondary
                Column(Modifier.weight(1f).fillMaxHeight()
                    .selectable(current == tab, role = Role.Tab, onClick = { select(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Icon(when(tab) {
                        TrackerTab.DAILY -> Icons.Default.Headphones
                        TrackerTab.HISTORY -> Icons.Default.History
                        TrackerTab.INSIGHTS -> Icons.Default.Equalizer
                        TrackerTab.GENRES -> Icons.Default.Album
                    }, null, Modifier.size(21.dp), tint)
                    Text(tab.label, color = tint, fontSize = 11.sp, lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun MidnightMenu(
    labels: List<String>, selection: Int, onSelect: (Int) -> Unit,
    description: String, tag: (Int) -> String = { "$description-$it" },
) {
    val colors = WrappedTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.frostedGlass().clickable(onClickLabel = description) { expanded = true }
            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(labels[selection], fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.primary)
            Icon(Icons.Default.ExpandMore, description, tint = colors.primary)
        }
        androidx.compose.material3.DropdownMenu(
            expanded, { expanded = false }, shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
            modifier = Modifier.liquidSurface(),
            containerColor = Color.Transparent,
        ) {
            labels.forEachIndexed { index, label ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label, color = colors.textPrimary) },
                    onClick = { expanded = false; onSelect(index) },
                    trailingIcon = { if (selection == index) Icon(Icons.Default.Check, null, tint = colors.primary) },
                    modifier = Modifier.testTag(tag(index)).semantics { selected = selection == index },
                )
            }
        }
    }
}
