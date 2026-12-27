package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tracker.GenreClassifier
import com.example.tracker.GenreTags
import com.example.ui.AnalyticsUiState
import com.example.ui.TodayTrackFeedItem
import com.example.ui.theme.WrappedTheme
import com.example.util.TimeFormatUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DailyListeningView(
    state: AnalyticsUiState,
    todayTracks: List<TodayTrackFeedItem> = state.todayTrackFeed,
    onSetDailyGoal: (Int) -> Unit,
    onOpenYtMusic: () -> Unit,
    modifier: Modifier = Modifier,
    onPlaybackCommand: (com.example.tracker.PlaybackCommand) -> Unit = {},
    onSeek: (Long) -> Unit = {},
    onTrackLiked: (String, String, String?, Boolean) -> Unit = { _, _, _, _ -> },
    dateLabel: String = rememberTodayDateLabel(state.todayDate),
    onEditTrackGenre: ((com.example.ui.UniqueTrackItem, String) -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    var selectedTrack by remember { mutableStateOf<com.example.ui.UniqueTrackItem?>(null) }
    var isEditingGoal by remember { mutableStateOf(false) }
    val likedKeys =
        remember(state.likedTracks) { state.likedTracks.mapTo(hashSetOf()) { it.trackKey } }
    val tracker = state.trackerState
    val totalSeconds = tracker.todayTotalSeconds

    val goalMinutes = tracker.dailyGoalMinutes
    val goalSeconds = goalMinutes * 60L
    val goalProgress =
        if (goalSeconds > 0) (totalSeconds.toFloat() / goalSeconds).coerceIn(0f, 1f) else 0f
    val animatedProgress by
        animateFloatAsState(
            targetValue = goalProgress,
            animationSpec = tween(550, easing = FastOutSlowInEasing),
            label = "goalProgress",
        )
    val remainingMinutes = ((goalSeconds - totalSeconds).coerceAtLeast(0L) + 59L) / 60L

    Column(
        modifier = modifier.fillMaxWidth().testTag("daily_listening_view"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        ProposalTitle(
            title = "Today",
            subtitle = dateLabel,
            status = {
                val (dot, label) =
                    when {
                        tracker.isActivelyPlaying -> colors.liveGreen to "Tracking"
                        tracker.playbackControls.canPlayPause -> colors.amberAccent to "Paused"
                        else -> colors.textMuted to "Waiting"
                    }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(dot.copy(alpha = if (colors.isDark) 0.18f else 0.12f))
                        .border(0.75.dp, dot.copy(alpha = 0.45f), RoundedCornerShape(100.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
                    Spacer(Modifier.width(6.dp))
                    Text(label, color = dot, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            },
        )

        NowPlayingCard(
            state = tracker,
            onOpenYtMusic = onOpenYtMusic,
            onPlaybackCommand = onPlaybackCommand,
            onSeek = onSeek,
            isLiked =
                GenreTags.trackKey(tracker.artist, tracker.trackTitle)?.let { it in likedKeys } ==
                    true,
            onLikeChanged = { liked ->
                onTrackLiked(tracker.trackTitle, tracker.artist, tracker.artworkUrl, liked)
            },
        )

        // Daily goal and listening time
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    when {
                        goalProgress >= 1f -> colors.liveGreen.copy(alpha = 0.14f)
                        colors.isDark -> colors.glassSurfaceElevated
                        else -> colors.goalSurface
                    }
                )
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Listening time",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textSecondary,
                )
                TextButton(
                    onClick = { isEditingGoal = !isEditingGoal },
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text(
                        if (isEditingGoal) "Done" else "Edit goal",
                        color = colors.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            ProposalTotal(
                formatTodayTrackingDuration(totalSeconds),
                numberSize = 32.sp,
                unitSize = 16.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text =
                        "${TimeFormatUtils.formatCompactDuration(totalSeconds)} of ${goalMinutes}m",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${(goalProgress * 100).toInt()}%",
                    color = if (goalProgress >= 1f) colors.liveGreen else colors.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }

            ProposalProgressBar(
                progress = animatedProgress,
                height = 8.dp,
                color = if (goalProgress >= 1f) colors.liveGreen else colors.primary,
            )

            Text(
                text =
                    if (goalProgress >= 1f) "Daily goal reached"
                    else if (remainingMinutes == 1L) "1 minute to your daily goal"
                    else "$remainingMinutes minutes to your daily goal",
                color = if (goalProgress >= 1f) colors.liveGreen else colors.textSecondary,
                fontSize = 13.sp,
                fontWeight = if (goalProgress >= 1f) FontWeight.Bold else FontWeight.Normal,
            )

            if (isEditingGoal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(30, 60, 90, 120).forEach { targetMins ->
                        val chosen = goalMinutes == targetMins
                        TextButton(
                            onClick = {
                                onSetDailyGoal(targetMins)
                                isEditingGoal = false
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (chosen) colors.primary.copy(alpha = 0.22f)
                                    else colors.trackBarBg.copy(alpha = 0.5f)
                                ),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                        ) {
                            Text(
                                text = "${targetMins}m",
                                color = if (chosen) (if (colors.isDark) Color.White else colors.primary) else colors.textSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (chosen) FontWeight.ExtraBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ProposalSectionHead(
                title = "Today's tracks",
                count = "${todayTracks.size} ${if (todayTracks.size == 1) "track" else "tracks"}",
            )

            if (todayTracks.isEmpty()) {
                Box(
                    modifier =
                        Modifier.fillMaxWidth()
                            .frostedGlass(shape = RoundedCornerShape(22.dp))
                            .padding(vertical = 26.dp, horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "No tracks yet today",
                            color = colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Songs you play in YouTube Music will appear here.",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .frostedGlass(shape = RoundedCornerShape(22.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    todayTracks.forEachIndexed { index, track ->
                        key("${track.id}|${track.title}|${track.artist}|$index") {
                            if (index > 0) ProposalDividerLine()
                            val genreColor = GenreClassifier.getColorForGenre(track.genre)
                            SlimTrackRow(
                                title = track.title,
                                artist = track.artist,
                                duration = listeningDuration(track.durationSeconds),
                                plays =
                                    "${track.playCount} ${if (track.playCount == 1) "play" else "plays"}",
                                artworkUrl = track.artworkUrl,
                                artColor = genreColor,
                                genreTag = track.genre.takeUnless { it.equals("Other", ignoreCase = true) },
                                genreColor = genreColor,
                                isLiked =
                                    GenreTags.trackKey(track.artist, track.title)?.let {
                                        it in likedKeys
                                    } == true,
                                onLikeChanged = {
                                    onTrackLiked(track.title, track.artist, track.artworkUrl, it)
                                },
                                onClick = {
                                    selectedTrack =
                                        com.example.ui.UniqueTrackItem(
                                            track.title,
                                            track.artist,
                                            track.album,
                                            track.genre,
                                            track.artworkUrl,
                                            track.durationSeconds,
                                            track.playCount,
                                            track.timestamp,
                                        )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
    selectedTrack?.let { track ->
        TrackDetailsDialog(
            track, { selectedTrack = null },
            onEditGenre = onEditTrackGenre,
            existingGenres = state.existingGenres,
            isLiked = GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } == true,
            onLikeChanged = { onTrackLiked(track.title, track.artist, track.artworkUrl, it) },
        )
    }
}

@Composable
private fun rememberTodayDateLabel(todayDate: String): String {
    val locale = Locale.getDefault()
    return remember(todayDate, locale) {
        val date =
            todayDate
                .takeIf(String::isNotBlank)
                ?.let {
                    runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(it) }.getOrNull()
                }
                ?: Date()
        SimpleDateFormat("EEEE, d MMMM", locale).format(date)
    }
}

internal fun formatTodayTrackingDuration(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val remainingSeconds = seconds % 60L
    return when {
        hours > 0L -> String.format(Locale.US, "%d hr %02d min %02d sec", hours, minutes, remainingSeconds)
        minutes > 0L -> String.format(Locale.US, "%d min %02d sec", minutes, remainingSeconds)
        else -> "$remainingSeconds sec"
    }
}
