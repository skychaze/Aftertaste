package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.IconToggleButton
import com.example.tracker.GenreTags
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlin.math.abs
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.unit.DpSize
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.example.tracker.RepeatMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.tracker.TrackerUiState
import com.example.ui.theme.BentoHeroOnContainer
import com.example.ui.theme.BentoPrimary
import com.example.ui.theme.BentoTextPrimary
import com.example.ui.theme.BentoTextSecondary
import com.example.ui.theme.ProposalLive
import com.example.ui.theme.ProposalPlayingContainer
import java.util.Locale
import kotlin.math.roundToLong
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingCard(
    state: TrackerUiState,
    onOpenYtMusic: () -> Unit,
    modifier: Modifier = Modifier,
    onPlaybackCommand: (com.example.tracker.PlaybackCommand) -> Unit = {},
    isLiked: Boolean = false,
    onLikeChanged: (Boolean) -> Unit = {},
    onSeek: (Long) -> Unit = {},
) {
    val hasTrack = !state.isPlaceholderTrack()
    val cleanArtistKey = GenreTags.cleanArtist(state.artist)
    var seekFraction by remember(state.trackTitle, cleanArtistKey, state.sourcePackage) {
        mutableStateOf<Float?>(null)
    }
    var pendingSeekFraction by remember(state.trackTitle, cleanArtistKey, state.sourcePackage) {
        mutableStateOf<Float?>(null)
    }
    var pendingSeekBasePositionMs by remember(state.trackTitle, cleanArtistKey, state.sourcePackage) {
        mutableStateOf<Long?>(null)
    }
    var pendingSeekToken by remember(state.trackTitle, cleanArtistKey, state.sourcePackage) {
        mutableIntStateOf(0)
    }
    LaunchedEffect(state.playbackControls.canSeek) {
        if (!state.playbackControls.canSeek) {
            seekFraction = null
            pendingSeekFraction = null
            pendingSeekBasePositionMs = null
        }
    }
    LaunchedEffect(pendingSeekFraction, state.trackPositionMs) {
        val pending = pendingSeekFraction
        val basePosition = pendingSeekBasePositionMs
        if (pending != null && basePosition != null && state.trackPositionMs != basePosition) {
            val targetMs = (pending.toDouble() * state.trackDurationMs).roundToLong()
            val reachedTarget = abs(state.trackPositionMs - targetMs) <= 2_500L
            val jumpedFromBase = abs(state.trackPositionMs - basePosition) > 2_500L
            if (reachedTarget || jumpedFromBase) {
                pendingSeekFraction = null
                pendingSeekBasePositionMs = null
            }
        }
    }
    LaunchedEffect(pendingSeekToken) {
        if (pendingSeekToken > 0 && pendingSeekFraction != null) {
            delay(1_500L)
            pendingSeekFraction = null
            pendingSeekBasePositionMs = null
        }
    }
    val seekInteractionSource = remember { MutableInteractionSource() }
    val seekColors = SliderDefaults.colors(thumbColor = BentoPrimary, activeTrackColor = BentoPrimary)
    val activeFraction = seekFraction ?: pendingSeekFraction
    val displayPositionMs = activeFraction?.let { (it.toDouble() * state.trackDurationMs).roundToLong() }
        ?: state.trackPositionMs.coerceIn(0L, state.trackDurationMs.coerceAtLeast(0L))
    val progress = activeFraction ?: (state.trackPositionMs.toFloat() / state.trackDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFFE2EBE6))
            .padding(18.dp)
            .testTag("now_playing_card"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (state.isActivelyPlaying) "Now playing"
                else if (hasTrack) "Paused" else "Ready when you are",
                color = if (state.isActivelyPlaying) ProposalLive else BentoTextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasTrack && GenreTags.trackKey(state.artist, state.trackTitle) != null) {
                    IconToggleButton(
                        checked = isLiked,
                        onCheckedChange = onLikeChanged,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            if (isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                            if (isLiked) "Unlike song" else "Like song",
                            tint = BentoPrimary,
                        )
                    }
                }
                androidx.compose.material3.IconButton(onClick = onOpenYtMusic) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        "Open YouTube Music",
                        tint = BentoPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TrackArtwork(
                state.trackTitle,
                state.artist,
                state.artworkUrl,
                Modifier.size(88.dp),
                color = Color(0xFFF9D6C0),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (hasTrack) state.trackTitle else "Press play in YouTube Music",
                    color = BentoTextPrimary,
                    fontSize = 20.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (hasTrack) state.artist else "Your listening journal starts with a song.",
                    color = BentoTextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (hasTrack) {
            if (state.trackDurationMs > 0L) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    key(state.trackTitle, cleanArtistKey, state.sourcePackage) {
                        Slider(
                            value = progress,
                            onValueChange = {
                                pendingSeekFraction = null
                                pendingSeekBasePositionMs = null
                                seekFraction = it
                            },
                            onValueChangeFinished = {
                                seekFraction?.let { fraction ->
                                    pendingSeekFraction = fraction
                                    pendingSeekBasePositionMs = state.trackPositionMs
                                    pendingSeekToken += 1
                                    onSeek((fraction.toDouble() * state.trackDurationMs).roundToLong())
                                }
                                seekFraction = null
                            },
                            enabled = state.playbackControls.canSeek,
                            colors = seekColors,
                            interactionSource = seekInteractionSource,
                            thumb = {
                                SliderDefaults.Thumb(
                                    interactionSource = seekInteractionSource,
                                    colors = seekColors,
                                    enabled = state.playbackControls.canSeek,
                                    thumbSize = DpSize(12.dp, 12.dp),
                                )
                            },
                            track = {
                                SliderDefaults.Track(
                                    sliderState = it,
                                    colors = seekColors,
                                    enabled = state.playbackControls.canSeek,
                                    modifier = Modifier.height(4.dp),
                                )
                            },
                            modifier = Modifier.fillMaxWidth().semantics {
                                contentDescription = "Playback position"
                                stateDescription = formatTrackClock(displayPositionMs)
                            },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            formatTrackClock(displayPositionMs),
                            fontSize = 12.sp,
                            color = BentoTextSecondary,
                        )
                        Text(
                            formatTrackClock(state.trackDurationMs),
                            fontSize = 12.sp,
                            color = BentoTextSecondary,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.IconButton(
                    onClick = { onPlaybackCommand(com.example.tracker.PlaybackCommand.REPEAT) },
                    enabled = state.playbackControls.canRepeat,
                    modifier = Modifier.size(48.dp).semantics { stateDescription = state.repeatMode.label },
                ) {
                    Icon(
                        if (state.repeatMode == RepeatMode.ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                        "${state.repeatMode.label}. Change repeat mode",
                        tint = if (state.playbackControls.canRepeat && state.repeatMode != RepeatMode.OFF) BentoPrimary
                            else androidx.compose.material3.LocalContentColor.current,
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = { onPlaybackCommand(com.example.tracker.PlaybackCommand.PREVIOUS) },
                    enabled = state.playbackControls.canGoPrevious,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Default.SkipPrevious,
                        "Previous track",
                        modifier = Modifier.size(30.dp),
                    )
                }
                androidx.compose.material3.FilledIconButton(
                    onClick = { onPlaybackCommand(com.example.tracker.PlaybackCommand.PLAY_PAUSE) },
                    enabled = state.playbackControls.canPlayPause,
                    modifier = Modifier.size(60.dp),
                ) {
                    Icon(
                        if (state.isActivelyPlaying) Icons.Default.Pause
                        else Icons.Default.PlayArrow,
                        if (state.isActivelyPlaying) "Pause playback" else "Resume playback",
                        modifier = Modifier.size(30.dp),
                    )
                }
                androidx.compose.material3.IconButton(
                    onClick = { onPlaybackCommand(com.example.tracker.PlaybackCommand.NEXT) },
                    enabled = state.playbackControls.canGoNext,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(Icons.Default.SkipNext, "Next track", modifier = Modifier.size(30.dp))
                }
            }
            if (!state.playbackControls.canPlayPause)
                Text(
                    "Open your player to connect playback controls.",
                    color = BentoTextSecondary,
                    fontSize = 12.sp,
                )
        } else {
            androidx.compose.material3.TextButton(onClick = onOpenYtMusic) {
                Text("Open YouTube Music", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PermissionBanner(
    onGrantPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(ProposalPlayingContainer)
                .padding(12.dp)
                .testTag("permission_banner"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(BentoPrimary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = "Permission Alert",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Notification Access Required",
                color = BentoHeroOnContainer,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Grant access to track YouTube Music playback automatically.",
                color = BentoHeroOnContainer.copy(alpha = 0.75f),
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = onGrantPermission,
            modifier = Modifier.testTag("grant_permission_button"),
            colors = ButtonDefaults.buttonColors(containerColor = BentoPrimary),
            shape = RoundedCornerShape(12.dp),
            contentPadding =
                androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 14.dp,
                    vertical = 8.dp,
                ),
        ) {
            Text("Enable", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
    }
}

fun formatSecondsToHoursMinutes(seconds: Long): Pair<Int, Int> {
    val totalMinutes = seconds / 60
    val hours = (totalMinutes / 60).toInt()
    val minutes = (totalMinutes % 60).toInt()
    return Pair(hours, minutes)
}

fun formatDurationDetailed(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%dh %02dm %02ds", hours, minutes, secs)
    } else {
        String.format(Locale.US, "%02dm %02ds", minutes, secs)
    }
}

/** Formats a track position/duration in milliseconds as a player clock (m:ss / h:mm:ss). */
fun formatTrackClock(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, secs)
    }
}

@Composable
fun MiniPlaybackBar(
    state: TrackerUiState,
    onCommand: (com.example.tracker.PlaybackCommand) -> Unit,
    onOpenPlayer: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(ProposalPlayingContainer)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TrackArtwork(state.trackTitle, state.artist, state.artworkUrl, Modifier.size(40.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpenPlayer)) {
            Text(
                state.trackTitle,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                state.artist,
                color = BentoTextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        androidx.compose.material3.IconButton(
            onClick = { onCommand(com.example.tracker.PlaybackCommand.PREVIOUS) },
            enabled = state.playbackControls.canGoPrevious,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Default.SkipPrevious, "Previous track")
        }
        androidx.compose.material3.IconButton(
            onClick = { onCommand(com.example.tracker.PlaybackCommand.PLAY_PAUSE) },
            enabled = state.playbackControls.canPlayPause,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                if (state.isActivelyPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (state.isActivelyPlaying) "Pause playback" else "Resume playback",
            )
        }
        androidx.compose.material3.IconButton(
            onClick = { onCommand(com.example.tracker.PlaybackCommand.NEXT) },
            enabled = state.playbackControls.canGoNext,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Default.SkipNext, "Next track")
        }
    }
}

internal fun TrackerUiState.isPlaceholderTrack(): Boolean =
    GenreTags.isPlaceholderTitle(trackTitle)

/**
 * Slim single-row banner: icon, two lines of text, and an Enable action. Stays compact so the
 * listening summary keeps its place on first use.
 */
