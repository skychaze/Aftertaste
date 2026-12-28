package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.example.ui.TrackerTab
import com.example.ui.theme.WrappedTheme
import kotlin.math.roundToInt

// Only the scrolling content is captured. The glass never samples itself.
private val hasEffects = Build.VERSION.SDK_INT >= 31 && !Build.FINGERPRINT.equals("robolectric", true)
internal val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

@Stable
internal class Backdrop(val layer: GraphicsLayer, initialScroll: LazyListState? = null) {
    var origin by mutableStateOf(Offset.Zero)
    var scroll by mutableStateOf<LazyListState?>(initialScroll)
    var contentVersion by mutableIntStateOf(0)
        private set

    fun invalidate() {
        contentVersion++
    }
}

@Composable
internal fun Modifier.capture(backdrop: Backdrop): Modifier {
    if (!hasEffects) return this
    val view = LocalView.current
    val windowLoc = remember { IntArray(2) }
    return onPlaced { coords ->
        view.getLocationOnScreen(windowLoc)
        val inWindow = coords.positionInWindow()
        backdrop.origin = Offset(windowLoc[0] + inWindow.x, windowLoc[1] + inWindow.y)
    }.drawWithContent {
        backdrop.layer.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.layer)
    }
}

@RequiresApi(33)
private class Lens {
    private val shader = RuntimeShader(
        """
        uniform shader image;
        uniform float2 bounds;
        uniform float power;
        half4 main(float2 p) {
            float r = max(min(min(bounds.x, bounds.y) * 0.5, 90.0), 1.0);
            float2 q = p - bounds * 0.5;
            float2 limit = bounds * 0.5 - r;
            float2 v = q - clamp(q, -limit, limit);
            float t = clamp(length(v) / r, 0.0, 1.0);
            float2 maxCoord = max(bounds - 1.0, float2(0.0));
            float2 uv = clamp(p - v * (power * t * t * t + 0.04), float2(0.0), maxCoord);
            float2 stepSize = float2(0.02 * r, 0.0);
            half4 c = image.eval(uv);
            c.r = image.eval(clamp(uv + stepSize, float2(0.0), maxCoord)).r;
            c.b = image.eval(clamp(uv - stepSize, float2(0.0), maxCoord)).b;
            half luminance = dot(c.rgb, half3(0.2126, 0.7152, 0.0722));
            c.rgb = clamp(mix(half3(luminance), c.rgb, 1.45), 0.0, c.a);
            return c;
        }
        """.trimIndent()
    )

    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var cachedStrength = -1f
    private var cachedRadius = -1f
    private var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null

    fun effect(width: Float, height: Float, strength: Float, radius: Float): androidx.compose.ui.graphics.RenderEffect {
        cachedEffect?.let {
            if (width == cachedWidth && height == cachedHeight && strength == cachedStrength && radius == cachedRadius) {
                return it
            }
        }
        shader.setFloatUniform("bounds", width, height)
        shader.setFloatUniform("power", strength)
        val bend = RenderEffect.createRuntimeShaderEffect(shader, "image")
        val blur = RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
        return RenderEffect.createChainEffect(bend, blur).asComposeRenderEffect().also {
            cachedWidth = width
            cachedHeight = height
            cachedStrength = strength
            cachedRadius = radius
            cachedEffect = it
        }
    }
}

@Composable
private fun rememberGlassRim(dark: Boolean, lens: Boolean, pressed: Boolean): Brush =
    remember(dark, lens, pressed) {
        if (dark) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (pressed) 0.52f else if (lens) 0.40f else 0.24f),
                    Color.White.copy(alpha = 0.07f),
                    Color(0xFF73CFFF).copy(alpha = if (lens) 0.28f else 0.16f),
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = if (pressed) 0.95f else 0.85f),
                    Color.White.copy(alpha = 0.35f),
                    Color(0xFF155A80).copy(alpha = 0.18f),
                )
            )
        }
    }

/**
 * Live refractive glass surface for same-window overlays (floating header, nav bar,
 * mini-player, and seekbar lens). Samples the captured backdrop layer directly in the
 * draw phase without recomposing on scroll.
 */
@Composable
internal fun Modifier.liquidSurface(
    backdrop: Backdrop? = LocalBackdrop.current,
    lens: Boolean = false,
    pressed: Boolean = false,
    shape: Shape = RoundedCornerShape(28.dp),
    lensOffset: (() -> Float)? = null,
    lensTransform: Modifier = Modifier,
): Modifier {
    val colors = WrappedTheme.colors
    val dark = colors.isDark
    val rimBrush = rememberGlassRim(dark, lens, pressed)
    val accent = sceneAccent() ?: colors.primary
    if (!hasEffects || backdrop == null) {
        val fallbackTint = if (lens) {
            accent.copy(alpha = if (dark) 0.26f else 0.18f)
        } else {
            colors.sheetSurface.copy(alpha = 0.95f)
        }
        return this.then(lensTransform).clip(shape)
            .background(fallbackTint, shape)
            .border(0.85.dp, rimBrush, shape)
    }
    val view = LocalView.current
    val windowLoc = remember { IntArray(2) }
    val position = remember { mutableStateOf(Offset.Zero) }
    val sample = rememberGraphicsLayer()
    val shader = if (Build.VERSION.SDK_INT >= 33) remember { Lens() } else null
    val strength = if (pressed) .57f else if (lens) .41f else .24f
    return onPlaced { coords ->
        view.getLocationOnScreen(windowLoc)
        val inWindow = coords.positionInWindow()
        position.value = Offset(windowLoc[0] + inWindow.x, windowLoc[1] + inWindow.y)
    }
        // Measure the stationary slot before applying the moving lens transform.
        .then(lensTransform).clip(shape)
        .drawWithCache {
            val blur = if (lens) 1.3.dp.toPx() else 5.dp.toPx()
            if (size.minDimension > 0f) {
                sample.renderEffect = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
                    shader.effect(size.width, size.height, strength, blur)
                } else {
                    BlurEffect(blur, blur, TileMode.Clamp)
                }
            }
            val base = if (dark) Color(0xff102231) else Color(0xffe4eef6)
            val tint = base.copy(alpha = if (!lens) .74f else if (shader == null || !dark) .62f else .32f)
            val glow = Brush.verticalGradient(
                listOf(
                    Color.White.copy(if (lens) .28f else .14f),
                    Color.Transparent,
                    Color.Transparent,
                    accent.copy(alpha = .12f),
                )
            )
            onDrawBehind {
                if (size.minDimension <= 0f) return@onDrawBehind
                // Read in draw only. No recomposition or remeasurement on scroll or banner updates.
                backdrop.contentVersion
                backdrop.scroll?.firstVisibleItemScrollOffset
                backdrop.scroll?.firstVisibleItemIndex
                val shift = (lensOffset?.invoke() ?: 0f) * size.width
                val offset = backdrop.origin - position.value - Offset(shift, 0f)
                sample.record { translate(offset.x, offset.y) { drawLayer(backdrop.layer) } }
                drawLayer(sample)
                drawRect(tint)
                drawRect(glow)
            }
        }
        .border(0.85.dp, rimBrush, shape)
}

/**
 * High-contrast frosted liquid surface for separate modal windows (bottom sheets,
 * dialogs, and dropdown menus) where cross-window GraphicsLayer sampling would
 * misalign under IME resize or drag animations.
 */
@Composable
internal fun Modifier.liquidModalSurface(
    shape: Shape = RoundedCornerShape(28.dp),
): Modifier {
    val colors = WrappedTheme.colors
    val dark = colors.isDark
    val rimBrush = rememberGlassRim(dark = dark, lens = false, pressed = false)
    val surfaceBrush = remember(dark, colors.sheetSurface) {
        if (dark) {
            Brush.verticalGradient(
                listOf(
                    Color(0xFF1B3245),
                    Color(0xFF142738),
                    Color(0xFF101E2B),
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color(0xFFF3F8FC),
                    Color(0xFFE7F0F6),
                    Color(0xFFDDE8F0),
                )
            )
        }
    }
    return this
        .clip(shape)
        .background(surfaceBrush, shape)
        .border(0.85.dp, rimBrush, shape)
}

@Composable
internal fun GlassPill(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    lens: Boolean = false,
    pressed: Boolean = false,
    lensOffset: (() -> Float)? = null,
    lensTransform: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(modifier.liquidSurface(backdrop, lens, pressed, CircleShape, lensOffset, lensTransform)) {
        content()
    }
}

@Composable
internal fun MidnightNavigation(current: TrackerTab, backdrop: Backdrop, select: (TrackerTab) -> Unit) {
    val tabs = TrackerTab.entries
    val colors = WrappedTheme.colors
    var drag by remember { mutableStateOf<Float?>(null) }
    var release by remember { mutableStateOf<Float?>(null) }
    val latestTab by rememberUpdatedState(current)
    val animated = remember { Animatable(current.ordinal.toFloat()) }
    val latestSelect by rememberUpdatedState(select)
    val isDragging by remember { derivedStateOf { drag != null } }
    val activeIndex by remember(current) { derivedStateOf { drag?.roundToInt() ?: current.ordinal } }

    LaunchedEffect(current, isDragging) {
        if (!isDragging) {
            release?.let {
                animated.snapTo(it)
                release = null
            }
            animated.animateTo(current.ordinal.toFloat(), spring(dampingRatio = .78f))
        }
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val lensOffset = remember(rtl) {
        { (drag ?: release ?: animated.value) * if (rtl) -1f else 1f }
    }
    val lensScaleX by animateFloatAsState(
        targetValue = if (isDragging) 1.03f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "navLensScaleX",
    )
    val lensScaleY by animateFloatAsState(
        targetValue = if (isDragging) 1.08f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "navLensScaleY",
    )
    GlassPill(
        backdrop,
        Modifier
            .fillMaxWidth()
            .height(66.dp)
            .selectableGroup()
            .pointerInput(rtl) {
                fun index(x: Float): Float {
                    val fraction = x / size.width.coerceAtLeast(1)
                    return ((if (rtl) 1f - fraction else fraction) * tabs.size - .5f)
                        .coerceIn(0f, tabs.lastIndex.toFloat())
                }
                detectHorizontalDragGestures(
                    onDragStart = { drag = index(it.x) },
                    onDragCancel = {
                        release = drag
                        drag = null
                    },
                    onDragEnd = {
                        drag?.let { value ->
                            val target = value.roundToInt()
                            release = value
                            drag = null
                            if (tabs[target] != latestTab) latestSelect(tabs[target])
                        }
                    },
                ) { change, _ -> change.consume(); drag = index(change.position.x) }
            },
    ) {
        Box(Modifier.fillMaxSize().padding(4.dp)) {
            GlassPill(
                backdrop,
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(1f / tabs.size),
                lensTransform = Modifier.graphicsLayer {
                    translationX = lensOffset() * size.width
                    scaleX = lensScaleX
                    scaleY = lensScaleY
                },
                lensOffset = lensOffset,
                lens = true,
                pressed = isDragging,
            )
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
            tabs.forEach { tab ->
                val active = activeIndex == tab.ordinal
                val tint = if (active) colors.primary else colors.textSecondary
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(current == tab, role = Role.Tab, onClick = { select(tab) }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        when (tab) {
                            TrackerTab.DAILY -> Icons.Default.Headphones
                            TrackerTab.HISTORY -> Icons.Default.History
                            TrackerTab.INSIGHTS -> Icons.Default.Equalizer
                            TrackerTab.GENRES -> Icons.Default.Album
                        },
                        null,
                        Modifier.size(21.dp),
                        tint,
                    )
                    Text(
                        tab.label,
                        color = tint,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiquidBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val colors = WrappedTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = sheetShape,
        containerColor = Color.Transparent,
        contentColor = colors.textPrimary,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .liquidModalSurface(shape = sheetShape),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BottomSheetDefaults.DragHandle(color = colors.textMuted.copy(alpha = 0.45f))
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
internal fun MidnightMenu(
    labels: List<String>,
    selection: Int,
    onSelect: (Int) -> Unit,
    description: String,
    tag: (Int) -> String = { "$description-$it" },
) {
    val colors = WrappedTheme.colors
    var expanded by remember { mutableStateOf(false) }
    val menuShape = RoundedCornerShape(22.dp)
    Box {
        Row(
            Modifier
                .frostedGlass()
                .clickable(onClickLabel = description) { expanded = true }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(labels[selection], fontWeight = FontWeight.Bold, fontSize = 13.sp, color = colors.primary)
            Icon(Icons.Default.ExpandMore, description, tint = colors.primary)
        }
        DropdownMenu(
            expanded,
            { expanded = false },
            shape = menuShape,
            modifier = Modifier.liquidModalSurface(shape = menuShape),
            containerColor = Color.Transparent,
        ) {
            labels.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label, color = colors.textPrimary) },
                    onClick = { expanded = false; onSelect(index) },
                    trailingIcon = {
                        if (selection == index) Icon(Icons.Default.Check, null, tint = colors.primary)
                    },
                    modifier = Modifier.testTag(tag(index)).semantics { selected = selection == index },
                )
            }
        }
    }
}
