package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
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

private val HISTORY_RANGE_LABELS = HistoryRange.entries.map { it.label }
private val HISTORY_SORT_LABELS = HistorySort.entries.map { it.label }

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
    onOpenDay: ((String) -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    var showDays by rememberSaveable { mutableStateOf(false) }
    val daysVisible = showDays || state.selectedHistoryDate != null
    val keyboard = LocalSoftwareKeyboardController.current
    val total = state.past7Days.sumOf { it.seconds }


    Column(
        Modifier.fillMaxWidth().testTag("last_seven_day_record_view"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ProposalTitle("History", "") {
            MidnightMenu(HISTORY_RANGE_LABELS, HistoryRange.entries.indexOf(state.historyRange),
                { onRangeSelected(HistoryRange.entries[it]) }, "History range") {
                "history_range_${HistoryRange.entries[it].days}_days"
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${TimeFormatUtils.formatCompactDuration(total)} listened",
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

            state.previousPeriodSeconds?.let { previous ->
                val difference = total - previous
                val change = when {
                    difference == 0L -> "Same listening time as"
                    difference > 0L -> "${listeningDuration(difference)} more than"
                    else -> "${listeningDuration(-difference)} less than"
                }
                Text(
                    "$change the previous ${state.historyRange.days} days",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                )
            }
        }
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
                unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedContainerColor = colors.glassSurface,
                unfocusedContainerColor = colors.glassSurface,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
                focusedLabelColor = colors.primary,
                unfocusedLabelColor = colors.textSecondary,
            ),
            shape = RoundedCornerShape(30.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        )

        Column(Modifier.testTag("history_daily_chart_card")) {
            AnimatedVisibility(daysVisible) {
                val days = state.past7Days.asReversed()
                val selectedIndex = days.indexOfFirst { it.dateStr == state.selectedHistoryDate }
                val dayList = rememberLazyListState()
                LaunchedEffect(state.historyRange, selectedIndex, days.size) {
                    if (days.isNotEmpty()) dayList.scrollToItem(if (selectedIndex >= 0) selectedIndex else days.lastIndex)
                }
                val max = days.maxOfOrNull { it.seconds }?.coerceAtLeast(1L) ?: 1L
                LazyRow(
                    modifier = Modifier.fillMaxWidth().testTag("history_days"),
                    state = dayList,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(days, key = { it.dateStr }) { day ->
                        val selected = day.dateStr == state.selectedHistoryDate
                        val dayDescription = remember(day.dateStr, day.seconds) {
                            "${prettyDayTitle(day.dateStr)}, ${TimeFormatUtils.formatCompactDuration(day.seconds)}"
                        }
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
                                    contentDescription = dayDescription
                                },
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(day.dayLabel, color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Text(
                                day.dateStr.substring(5).replace('-', '/'),
                                color = colors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            ProposalProgressBar(
                                { day.seconds.toFloat() / max },
                                height = 5.dp,
                                color = if (selected) colors.coralAccent else colors.cyanAccent,
                            )
                            Text(
                                TimeFormatUtils.formatCompactDuration(day.seconds),
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                fontWeight = FontWeight.SemiBold,
                            )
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
                val selectedDay = state.past7Days.firstOrNull { it.dateStr == date }
                if (onOpenDay != null && selectedDay != null && selectedDay.seconds > 0L) {
                    TextButton(onClick = { onOpenDay(date) }) { Text("Timeline") }
                }
                IconButton(onClick = { onDaySelected(null) }) {
                    Icon(Icons.Default.Close, "Show all days", tint = colors.textPrimary)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.historyQuery.isBlank()) "Your listening" else "Search results",
                Modifier.weight(1f), color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 19.sp)
            MidnightMenu(HISTORY_SORT_LABELS, HistorySort.entries.indexOf(state.historySort),
                { onSortSelected(HistorySort.entries[it]) }, "Sort songs")
        }
    }
}

fun LazyListScope.historyTrackItems(
    state: AnalyticsUiState,
    onTrackSelected: (UniqueTrackItem) -> Unit,
    onLoadMore: () -> Unit,
    likedKeysOverride: Set<String>? = null,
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
        val likedKeys = likedKeysOverride ?: state.likedTracks.mapTo(hashSetOf()) { it.trackKey }
        val tracks = state.historyTracks
        items(
            count = (tracks.size + 1) / 2,
            key = { row ->
                val a = tracks[row * 2]
                val b = tracks.getOrNull(row * 2 + 1)
                "history:$row:${a.title}|${a.artist}|${b?.title.orEmpty()}"
            },
            contentType = { "history-pair" },
        ) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) { column ->
                    val track = tracks.getOrNull(row * 2 + column)
                    if (track == null) Spacer(Modifier.weight(1f))
                    else key(column, track.title, track.artist, track.artworkUrl) {
                        HistoryTile(
                            track,
                            state.historySort,
                            Modifier.weight(1f),
                            GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } == true,
                            onTrackLiked,
                        ) {
                            onTrackSelected(track)
                        }
                    }
                }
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

@Composable
private fun HistoryTile(
    track: UniqueTrackItem,
    sort: HistorySort,
    modifier: Modifier,
    liked: Boolean,
    like: ((UniqueTrackItem, Boolean) -> Unit)?,
    onClick: () -> Unit,
) {
    val colors = WrappedTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val scenes = LocalScene.current?.catalog.orEmpty()
    var failed by remember(track.title, track.artist, track.artworkUrl) { mutableStateOf(false) }
    val memoryCover = remember(track.title, track.artist) {
        com.example.tracker.ArtworkResolver.peekMemoryCache(track.artist, track.title)
    }
    val coverState by key(track.title, track.artist, track.artworkUrl) {
        produceState(memoryCover to (memoryCover != null)) {
            if (memoryCover == null) {
                val resolved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.example.tracker.ArtworkResolver.resolveArtwork(
                        context,
                        track.artist,
                        track.title,
                        track.artworkUrl,
                    )
                }
                value = resolved to true
            }
        }
    }
    val (resolvedCover, resolvedDone) = coverState
    // Only run 36-scene matching if artwork resolution finished empty or failed.
    val needsFallback = failed || (resolvedDone && resolvedCover == null)
    val fallbackUrl = remember(needsFallback, scenes, track.title, track.artist, track.album, track.genre) {
        if (needsFallback) {
            matchScene(scenes, track.title, track.artist, track.album.orEmpty(), track.genre)?.url
        } else null
    }
    val image = if (needsFallback) fallbackUrl else resolvedCover
    val base = colors.sheetSurface
    val gradient = remember(base) {
        Brush.verticalGradient(.6f to base.copy(0f), 1f to base)
    }
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(base)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9)) {
            coil.compose.AsyncImage(
                model = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                onError = {
                    val badPath = resolvedCover
                    if (!failed && badPath != null) {
                        com.example.tracker.ArtworkResolver.evictMemoryCache(track.artist, track.title, badPath)
                        failed = true
                    }
                },
            )
            Spacer(Modifier.matchParentSize().background(gradient))
            if (sort != HistorySort.RECENT) Text(
                if (sort == HistorySort.PLAYS) playLabel(track.playCount) else listeningDuration(track.totalSeconds),
                Modifier.align(Alignment.TopEnd).padding(6.dp).frostedGlass().padding(6.dp, 3.dp),
                color = colors.textPrimary,
                fontSize = 11.sp,
            )
        }
        Row(Modifier.padding(start = 10.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (like != null) TrackLikeButton(track.title, liked) { like(track, it) }
        }
    }
}
