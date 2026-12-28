package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.JournalEntry
import com.example.ui.UniqueTrackItem
import com.example.ui.listeningMonth
import com.example.ui.theme.WrappedTheme
import java.text.SimpleDateFormat
import java.util.Locale

private fun journalDate(date: String): String {
    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) ?: return date
    return SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(day)
}

@Composable
internal fun ListeningCalendar(
    year: Int,
    month: Int,
    totals: Map<String, Long>,
    today: String = "",
    onOpenDay: (String) -> Unit,
) {
    val colors = WrappedTheme.colors
    val calendar = remember(year, month, totals) { listeningMonth(year, month, totals) }
    val peak = calendar.peak ?: return
    val pastDays = remember(calendar, today) {
        calendar.days.filter { it.seconds > 0 && it.date < today && it.date != peak.date }
    }
    var lastPick by rememberSaveable(year, month) { mutableStateOf<String?>(null) }
    val name = remember(peak.date) { journalDate(peak.date) }
    val monthLabel = remember(year, month) {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(peak.date)
        SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(requireNotNull(day))
    }
    Column(
        Modifier.fillMaxWidth().frostedGlass(FeatureShape).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            ProposalSectionHead("Listening calendar", monthLabel)
            Text("Tap a shaded day to see its songs. Deeper color means more time.",
                color = colors.textSecondary, fontSize = 13.sp)
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = maxOf(40.dp, maxWidth / 7)
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row {
                    listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su").forEach {
                        Box(Modifier.width(cell).height(28.dp), contentAlignment = Alignment.Center) {
                            Text(it, color = colors.textMuted, fontSize = 12.sp)
                        }
                    }
                }
                val weeks = (calendar.mondayOffset + calendar.days.size + 6) / 7
                repeat(weeks) { week ->
                    Row {
                        repeat(7) { column ->
                            val index = week * 7 + column - calendar.mondayOffset
                            val day = calendar.days.getOrNull(index)
                            if (day == null) {
                                Spacer(Modifier.size(cell, 48.dp))
                            } else {
                                val ratio = day.seconds.toFloat() / peak.seconds
                                val active = day.seconds > 0
                                val strong = ratio >= 0.55f
                                val fill = when {
                                    strong -> lerp(colors.primary, colors.textPrimary, (ratio - 0.55f) * 0.6f)
                                    active -> lerp(colors.glassSurface, colors.primary, 0.14f + ratio * 0.36f)
                                    else -> colors.canvasBase
                                }
                                val action = if (active) {
                                    Modifier.clickable(role = Role.Button) { onOpenDay(day.date) }
                                        .semantics { contentDescription = "${day.date}, ${listeningDuration(day.seconds)}" }
                                } else Modifier.clearAndSetSemantics {}
                                Box(Modifier.size(cell, 48.dp).then(action).padding(3.dp)
                                    .clip(RoundedCornerShape(13.dp)).background(fill),
                                    contentAlignment = Alignment.Center) {
                                    Text((index + 1).toString(), fontSize = 14.sp,
                                        color = when {
                                            strong -> colors.onPrimary
                                            active -> colors.textPrimary
                                            else -> colors.textMuted
                                        },
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Longest run this month · ${calendar.longestRun} " +
                if (calendar.longestRun == 1) "day" else "days",
                color = colors.textSecondary, fontSize = 13.sp)
            TextButton(onClick = { onOpenDay(peak.date) }, contentPadding = PaddingValues(vertical = 8.dp)) {
                Text("Busiest day · $name · ${listeningDuration(peak.seconds)}")
            }
            if (pastDays.isNotEmpty()) {
                FilledTonalButton(
                    onClick = {
                        val choices = pastDays.filterNot { it.date == lastPick }.ifEmpty { pastDays }
                        val pick = choices.random().date
                        lastPick = pick
                        onOpenDay(pick)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Rediscover a random day")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayJournalSheet(
    date: String,
    entries: List<JournalEntry>?,
    onDismiss: () -> Unit,
    onSong: (UniqueTrackItem) -> Unit,
) {
    val colors = WrappedTheme.colors
    val label = remember(date) { journalDate(date) }
    LiquidBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            when {
                entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                entries.isEmpty() -> Text("Only the daily total is available for this date.", color = colors.textSecondary)
                else -> JournalTimeline(entries, onSong)
            }
        }
    }
}

@Composable
internal fun JournalTimeline(entries: List<JournalEntry>, onSong: (UniqueTrackItem) -> Unit) {
    val colors = WrappedTheme.colors
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val hours = remember(entries) { entries.mapNotNull { it.hour }.groupingBy { it }.eachCount().toSortedMap() }
    val hour = selected?.takeIf { it in hours }
    LaunchedEffect(hour, selected) { if (hour == null) selected = null }
    val visible = remember(entries, hour) { if (hour == null) entries else entries.filter { it.hour == hour } }
    val duration = remember(visible) { listeningDuration(visible.sumOf { it.song.totalSeconds }) }
    val heading = if (hours.isEmpty()) "Continued from an earlier day" else "Session starts"
    Text("$heading · $duration listened", color = colors.textSecondary, fontSize = 14.sp)
    if (hours.isNotEmpty()) {
        val peak = hours.maxByOrNull { it.value }!!
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(top = 8.dp)
                .semantics {
                    val unit = if (peak.value == 1) "session" else "sessions"
                    contentDescription = "Most session starts at ${peak.key}:00, ${peak.value} $unit"
                },
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            repeat(24) { slot ->
                val starts = hours[slot] ?: 0
                val tint = when {
                    starts == 0 -> colors.trackBarBg
                    hour == null || hour == slot -> colors.primary
                    else -> colors.primary.copy(alpha = 0.32f)
                }
                Box(Modifier.weight(1f).height((3 + 42f * starts / peak.value).dp)
                    .background(tint, RoundedCornerShape(6.dp)))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("00", "06", "12", "18", "24").forEach {
                Text(it, color = colors.textMuted, fontSize = 11.sp)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(hour == null, { selected = null }, label = { Text("All") })
            hours.forEach { (value, count) ->
                FilterChip(hour == value, { selected = if (hour == value) null else value },
                    label = { Text("${value.toString().padStart(2, '0')}:00 · $count") })
            }
        }
    }
    val maxListHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    key(hour) {
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = maxListHeight).testTag("day_timeline"),
            contentPadding = PaddingValues(bottom = navBottom),
        ) {
            items(visible, key = { it.id }) { entry ->
                val song = entry.song
                SlimTrackRow(
                    song.title, song.artist, listeningDuration(song.totalSeconds), entry.startLabel,
                    artworkUrl = song.artworkUrl, onClick = { onSong(song) },
                )
            }
        }
    }
}
