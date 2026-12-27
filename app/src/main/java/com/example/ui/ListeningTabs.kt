package com.example.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    val position = animateFloatAsState(
        targetValue = dragPosition ?: current.ordinal.toFloat(),
        animationSpec = if (dragPosition != null) snap() else spring(dampingRatio = 0.86f, stiffness = 520f),
        label = "Listening destination",
    )
    // Keep the contrasting foreground over the pill even during a multi-tab jump.
    val highlighted by remember { derivedStateOf { position.value.roundToInt() } }
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.navSurface)
            .border(1.dp, colors.navInk.copy(alpha = 0.22f), CircleShape)
            .padding(5.dp)
            .selectableGroup()
            .pointerInput(rtl) {
                // Keep this detector alive across destination changes during one drag.
                var previous: TrackerTab? = null
                detectHorizontalDragGestures(
                    onDragStart = { previous = active },
                    onDragEnd = { dragPosition = null },
                    onDragCancel = { dragPosition = null },
                    onHorizontalDrag = { change, _ ->
                        if (size.width <= 0) return@detectHorizontalDragGestures
                        change.consume()
                        val last = TrackerTab.entries.lastIndex.toFloat()
                        val slot = (change.position.x / size.width *
                            TrackerTab.entries.size - 0.5f).coerceIn(0f, last)
                        dragPosition = if (rtl) last - slot else slot
                        val next = tabAt(change.position.x, size.width, rtl)
                        if (next != previous) select(next)
                        previous = next
                    },
                )
            }
            .drawBehind {
                val width = size.width / TrackerTab.entries.size
                val slot = if (rtl) TrackerTab.entries.lastIndex - position.value else position.value
                drawRoundRect(
                    colors.tabHighlight,
                    Offset(width * slot.coerceIn(0f, TrackerTab.entries.lastIndex.toFloat()), 0f),
                    Size(width, size.height),
                    CornerRadius(size.height / 2),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackerTab.entries.forEach { tab ->
            val selected = tab == current
            val ink = if (tab.ordinal == highlighted) colors.tabInk else colors.navInk
            CompositionLocalProvider(LocalContentColor provides ink) {
                Column(
                    Modifier.weight(1f).clip(CircleShape)
                        .selectable(selected, role = Role.Tab, onClick = { onSelect(tab) })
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
    }
}
