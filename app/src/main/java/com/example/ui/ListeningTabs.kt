package com.example.ui

import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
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

internal fun tabAt(x: Float, width: Int, rtl: Boolean): TrackerTab {
    val tabs = TrackerTab.entries
    val index = (x / width.coerceAtLeast(1) * tabs.size).toInt().coerceIn(0, tabs.lastIndex)
    return tabs[if (rtl) tabs.lastIndex - index else index]
}

@Composable
internal fun ListeningTabs(current: TrackerTab, onSelect: (TrackerTab) -> Unit) {
    val colors = WrappedTheme.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val select by rememberUpdatedState(onSelect)
    val position = animateFloatAsState(
        targetValue = current.ordinal.toFloat(),
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 520f),
        label = "Listening destination",
    )
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.navSurface)
            .padding(5.dp)
            .selectableGroup()
            .pointerInput(rtl) {
                // Keep this detector alive across destination changes during one drag.
                var previous: TrackerTab? = null
                detectHorizontalDragGestures(
                    onDragStart = { previous = null },
                    onHorizontalDrag = { change, _ ->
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
                    Offset(width * slot, 0f),
                    Size(width, size.height),
                    CornerRadius(size.height / 2),
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackerTab.entries.forEach { tab ->
            val selected = tab == current
            val ink = if (selected) colors.tabInk else colors.navInk
            Column(
                Modifier.weight(1f).clip(CircleShape)
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(tab) })
                    .heightIn(min = 56.dp).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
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
