package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tracker.GenreClassifier
import com.example.tracker.GenreTags
import com.example.ui.*
import com.example.ui.theme.*
import com.example.util.TimeFormatUtils
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun WeeklyAnalyticsView(
    state: AnalyticsUiState,
    onRangeSelected: (HistoryRange) -> Unit = {},
    onDaySelected: (String?) -> Unit = {},
    modifier: Modifier = Modifier,
    onTrackLiked: ((UniqueTrackItem, Boolean) -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        HistoryHeader(state, onRangeSelected, onDaySelected, {}, {})
        state.selectedHistoryDate?.let { date ->
            UniqueTracksListCard(
                prettyDayTitle(date),
                "Listening time and plays on this day.",
                state.selectedDayTracks,
                { onDaySelected(null) },
                editable = false,
                likedTracks = state.likedTracks,
                onTrackLiked = onTrackLiked,
                modifier = Modifier.testTag("last_seven_day_record_tracks_card"),
            )
        }
    }
}

@Composable
fun HistoryHeader(
    state: AnalyticsUiState,
    onRangeSelected: (HistoryRange) -> Unit,
    onDaySelected: (String?) -> Unit,
    onQueryChanged: (String) -> Unit,
    onSortSelected: (HistorySort) -> Unit,
) {
    val colors = WrappedTheme.colors
    var showDays by rememberSaveable { mutableStateOf(false) }
    val daysVisible = showDays || state.selectedHistoryDate != null
    val keyboard = LocalSoftwareKeyboardController.current
    val total = state.past7Days.sumOf { it.seconds }
    val peakDay = state.past7Days.maxByOrNull { it.seconds }?.takeIf { it.seconds > 0L }

    Column(
        Modifier.fillMaxWidth().testTag("last_seven_day_record_view"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ProposalTitle("History", "Find a song. Revisit a listening day.")

        OutlinedTextField(
            value = state.historyQuery,
            onValueChange = onQueryChanged,
            modifier = Modifier.fillMaxWidth().testTag("history_search"),
            label = { Text("Search history") },
            placeholder = { Text("Song, artist or album", fontSize = 14.sp) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = colors.primary) },
            trailingIcon =
                if (state.historyQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQueryChanged("") }) {
                            Icon(Icons.Default.Close, "Clear search")
                        }
                    }
                } else null,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.primary,
                unfocusedBorderColor = colors.glassBorderSubtle,
                focusedContainerColor = colors.glassSurface,
                unfocusedContainerColor = colors.glassSurface,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
                focusedLabelColor = colors.primary,
                unfocusedLabelColor = colors.textSecondary,
            ),
            shape = RoundedCornerShape(18.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        )

        ProposalSegmentedControl(
            HistoryRange.entries.map { it.label },
            HistoryRange.entries.indexOf(state.historyRange),
            { onRangeSelected(HistoryRange.entries[it]) },
            optionTestTag = { "history_range_${HistoryRange.entries[it].days}_days" },
        )

        // Frosted-glass period summary + inline activity sparkline bars
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .frostedGlass(shape = RoundedCornerShape(22.dp), tint = colors.cyanAccent)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${TimeFormatUtils.formatCompactDuration(total)} recorded",
                        color = colors.textPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                    )
                    val average =
                        if (state.weekAverageMinutes == 0 && total > 0L) "<1m"
                        else "${state.weekAverageMinutes}m"
                    Text(
                        "$average daily average · ${state.past7Days.size} ${if (state.past7Days.size == 1) "day" else "days"}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                TextButton(
                    onClick = {
                        if (daysVisible) {
                            showDays = false
                            if (state.selectedHistoryDate != null) {
                                onDaySelected(null)
                            }
                        } else {
                            showDays = true
                        }
                    }
                ) {
                    Text(
                        if (daysVisible) "Hide days" else "Browse days",
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            // Compact visual activity spark-bar preview
            if (state.past7Days.isNotEmpty() && total > 0L) {
                val maxSec = state.past7Days.maxOf { it.seconds }.coerceAtLeast(1L)
                val sparkDays = state.past7Days.take(14).reversed()
                Row(
                    modifier = Modifier.fillMaxWidth().height(36.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    sparkDays.forEach { day ->
                        val isPeak = peakDay?.dateStr == day.dateStr
                        val isSelected = day.dateStr == state.selectedHistoryDate
                        val ratio = (day.seconds.toFloat() / maxSec).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(maxOf(4.dp, (36f * ratio).dp))
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when {
                                        isSelected -> Brush.verticalGradient(listOf(colors.coralAccent, colors.primary))
                                        isPeak -> Brush.verticalGradient(listOf(colors.cyanAccent, colors.primary))
                                        day.seconds > 0L -> Brush.verticalGradient(
                                            listOf(colors.primary.copy(alpha = 0.7f), colors.primary.copy(alpha = 0.35f))
                                        )
                                        else -> Brush.verticalGradient(listOf(colors.trackBarBg, colors.trackBarBg))
                                    }
                                )
                                .clickable { onDaySelected(if (isSelected) null else day.dateStr) }
                        )
                    }
                }
            }
        }

        Column(Modifier.testTag("history_daily_chart_card")) {
            AnimatedVisibility(daysVisible) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val max = state.past7Days.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
                    state.past7Days.forEach { day ->
                        key(day.dateStr) {
                            val selected = day.dateStr == state.selectedHistoryDate
                            Column(
                                Modifier.width(88.dp)
                                    .frostedGlass(
                                        shape = RoundedCornerShape(18.dp),
                                        tint = if (selected) colors.primary else null,
                                        elevated = selected,
                                    )
                                    .clickable(role = Role.Button) {
                                        onDaySelected(if (selected) null else day.dateStr)
                                    }
                                    .padding(12.dp)
                                    .testTag("history_day_${day.dateStr}")
                                    .semantics(mergeDescendants = true) {
                                        contentDescription =
                                            "${prettyDayTitle(day.dateStr)}, ${TimeFormatUtils.formatCompactDuration(day.seconds)}"
                                    },
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(day.dayLabel, color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    day.dateStr.substring(5).replace('-', '/'),
                                    color = colors.textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                ProposalProgressBar(
                                    day.seconds.toFloat() / max,
                                    height = 5.dp,
                                    color = if (selected) colors.coralAccent else colors.cyanAccent,
                                )
                                Text(
                                    TimeFormatUtils.formatCompactDuration(day.seconds),
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }

        state.selectedHistoryDate?.let { date ->
            Row(
                Modifier.fillMaxWidth()
                    .frostedGlass(shape = RoundedCornerShape(14.dp), tint = colors.primary, elevated = true)
                    .padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Songs from ${prettyDayTitle(date)}",
                    Modifier.weight(1f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                )
                IconButton(onClick = { onDaySelected(null) }) {
                    Icon(Icons.Default.Close, "Show all days", tint = colors.textPrimary)
                }
            }
        }

        ProposalSegmentedControl(
            HistorySort.entries.map { it.label },
            HistorySort.entries.indexOf(state.historySort),
            { onSortSelected(HistorySort.entries[it]) },
        )
    }
}

fun LazyListScope.historyTrackItems(
    state: AnalyticsUiState,
    onTrackSelected: (UniqueTrackItem) -> Unit,
    onLoadMore: () -> Unit,
    onTrackLiked: ((UniqueTrackItem, Boolean) -> Unit)? = null,
) {
    if (state.historyTracks.isEmpty()) {
        item("empty_history") {
            JournalEmptyState(
                if (state.historyQuery.isBlank()) "No listening in this period"
                else "No matching songs",
                if (state.historyQuery.isBlank())
                    "Choose a longer period, or play music to start your history."
                else "Try another song or artist, or choose a longer period.",
            )
        }
    } else {
        val likedKeys = state.likedTracks.mapTo(hashSetOf()) { it.trackKey }
        item("history_tracks_header") {
            ProposalSectionHead(
                if (state.historyQuery.isBlank()) "Your listening" else "Search results",
                "${state.historyTracks.size} songs",
            )
        }
        itemsIndexed(
            items = state.historyTracks,
            key = { index, track -> "${track.title}|${track.artist}|${track.genre}|$index" },
        ) { _, track ->
            val genreColor = GenreClassifier.getColorForGenre(track.genre)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .frostedGlass(shape = RoundedCornerShape(18.dp))
                    .padding(horizontal = 10.dp)
            ) {
                SlimTrackRow(
                    track.title,
                    track.artist,
                    listeningDuration(track.totalSeconds),
                    playLabel(track.playCount),
                    artworkUrl = track.artworkUrl,
                    artColor = genreColor,
                    genreTag = track.genre.takeUnless { it.equals("Other", ignoreCase = true) },
                    genreColor = genreColor,
                    onClick = { onTrackSelected(track) },
                    isLiked =
                        GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } ==
                            true,
                    onLikeChanged = onTrackLiked?.let { callback -> { liked -> callback(track, liked) } },
                )
            }
        }
        if (state.historyTracks.size >= state.historyTrackLimit)
            item("more_history") {
                TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                    Text("Show more songs", fontWeight = FontWeight.Bold)
                }
            }
    }
}

private fun prettyDayTitle(date: String): String {
    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date) ?: return date
    return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(parsed)
}
