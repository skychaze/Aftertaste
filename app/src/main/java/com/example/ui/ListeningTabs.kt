package com.example.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.WrappedColors
import com.example.ui.theme.WrappedTheme
import kotlin.math.roundToInt

internal fun tabAt(x: Float, width: Int, rtl: Boolean): TrackerTab {
    val tabs = TrackerTab.entries
    val index = (x / width.coerceAtLeast(1) * tabs.size).toInt().coerceIn(0, tabs.lastIndex)
    return tabs[if (rtl) tabs.lastIndex - index else index]
}

@Composable
internal fun ListeningTabs(current: TrackerTab, onSelect: (TrackerTab) -> Unit) {
    val colors = WrappedTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val active by rememberUpdatedState(current)
    val select by rememberUpdatedState(onSelect)
    val animated = remember { Animatable(current.ordinal.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableFloatStateOf(Float.NaN) }
    var release by remember { mutableIntStateOf(0) }
    val last = TrackerTab.entries.lastIndex.toFloat()
    // A complete flick can happen between frames. Keep the last touch coordinate
    // until the animation has taken ownership, even if the destination didn't change.
    LaunchedEffect(if (dragging) null else current, release) {
        if (dragging) return@LaunchedEffect
        if (!finger.isNaN()) {
            val anchor = finger
            val generation = release
            animated.snapTo(anchor)
            if (dragging || generation != release || finger != anchor) return@LaunchedEffect
            finger = Float.NaN
        }
        val target = current.ordinal.toFloat()
        if (animated.value != target) animated.animateTo(target, LensSpring)
    }
    val position = remember {
        { (if (finger.isNaN()) animated.value else finger).coerceIn(0f, last) }
    }
    val highlighted = remember { derivedStateOf { position().roundToInt() } }
    val dock = remember(colors) { Modifier.glassDock(colors) }
    val lens = remember(colors) { Modifier.glassLens(colors) }
    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(CircleShape)
            .then(dock)
            .border(1.dp, Color.White.copy(alpha = if (colors.isDark) 0.28f else 0.92f), CircleShape)
            .padding(5.dp)
            .selectableGroup()
            .pointerInput(rtl) {
                // Keep this detector alive across destination changes during one drag.
                var previous: TrackerTab? = null
                fun finishDrag() {
                    if (dragging) {
                        dragging = false
                        release++
                    }
                }
                try {
                    detectHorizontalDragGestures(
                        onDragStart = { previous = active },
                        onDragEnd = { finishDrag() },
                        onDragCancel = { finishDrag() },
                        onHorizontalDrag = { change, _ ->
                            if (size.width <= 0) return@detectHorizontalDragGestures
                            change.consume()
                            val slot = (change.position.x / size.width *
                                TrackerTab.entries.size - 0.5f).coerceIn(0f, last)
                            finger = if (rtl) last - slot else slot
                            dragging = true
                            val next = tabAt(change.position.x, size.width, rtl)
                            if (next != previous) select(next)
                            previous = next
                        },
                    )
                } finally {
                    finishDrag()
                }
            },
    ) {
        Spacer(
            Modifier.matchParentSize()
                .graphicsLayer {
                    val slot = position()
                    translationX = size.width / TrackerTab.entries.size * (if (rtl) last - slot else slot)
                }
                .then(lens)
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TrackerTab.entries.forEach { tab ->
                ListeningTabItem(tab, current == tab, highlighted, onSelect)
            }
        }
    }
}

private val LensSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 520f, visibilityThreshold = 0.001f)

@Composable
private fun RowScope.ListeningTabItem(
    tab: TrackerTab,
    selected: Boolean,
    highlighted: State<Int>,
    onSelect: (TrackerTab) -> Unit,
) {
    val colors = WrappedTheme.colors
    val underLens by remember(tab, highlighted) { derivedStateOf { highlighted.value == tab.ordinal } }
    val ink = if (underLens) colors.tabInk else colors.navInk
    CompositionLocalProvider(LocalContentColor provides ink) {
        Column(
            Modifier.weight(1f).clip(CircleShape)
                .selectable(selected, role = Role.Tab, onClick = { if (!selected) onSelect(tab) })
                .heightIn(min = 56.dp).padding(horizontal = 3.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = when (tab) {
                    TrackerTab.DAILY ->
                        if (selected) Icons.Filled.Headphones
                        else Icons.Outlined.Headphones
                    TrackerTab.HISTORY ->
                        if (selected) Icons.AutoMirrored.Filled.QueueMusic
                        else Icons.AutoMirrored.Outlined.QueueMusic
                    TrackerTab.INSIGHTS ->
                        if (selected) Icons.Filled.Equalizer
                        else Icons.Outlined.Equalizer
                    TrackerTab.GENRES ->
                        if (selected) Icons.Filled.Album
                        else Icons.Outlined.Album
                },
                contentDescription = null,
                tint = ink,
            )
            Text(
                tab.label,
                color = ink,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

// Use local gradients instead of sampling or blurring the scrolling list behind the dock.
private fun Modifier.glassDock(colors: WrappedColors) = drawWithCache {
    if (size.isEmpty()) return@drawWithCache onDrawBehind {}
    val rim = if (colors.isDark) Color(0xFF594337) else Color(0xFFFFF3E6)
    val edge = if (colors.isDark) Color(0xFF503540) else Color(0xFFEBC5BF)
    val base = Brush.linearGradient(listOf(rim, colors.navSurface, edge))
    val sheen = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = if (colors.isDark) 0.10f else 0.44f), Color.Transparent),
        endY = size.height * 0.56f,
    )
    val sheenSize = Size(size.width, size.height * 0.56f)
    onDrawBehind {
        drawRect(base)
        drawRect(sheen, size = sheenSize)
    }
}

private fun Modifier.glassLens(colors: WrappedColors) =
    drawWithCache {
        if (size.isEmpty()) return@drawWithCache onDrawBehind {}
        val width = size.width / TrackerTab.entries.size
        val lens = Size(width, size.height)
        val radius = CornerRadius(size.height / 2)
        val fill = Brush.verticalGradient(
            listOf(Color(0xFFFFF4E6), colors.tabHighlight, Color(0xFFFFD9BB)),
            endY = size.height,
        )
        val stroke = Stroke(1.dp.toPx())
        val shadow = Color(0x38733820)
        val shadowOffset = Offset(0f, 2.dp.toPx())
        onDrawBehind {
            drawRoundRect(shadow, shadowOffset, lens, radius)
            drawRoundRect(fill, size = lens, cornerRadius = radius)
            drawRoundRect(Color.White, size = lens, cornerRadius = radius, style = stroke)
        }
    }
