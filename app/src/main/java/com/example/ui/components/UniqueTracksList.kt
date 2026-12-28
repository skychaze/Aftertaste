package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LikedTrackEntity
import com.example.tracker.GenreTags
import com.example.ui.UniqueTrackItem
import com.example.ui.theme.WrappedTheme

@Composable
fun UniqueTracksListCard(
    title: String,
    helper: String,
    tracks: List<UniqueTrackItem>,
    onClose: () -> Unit,
    editable: Boolean = true,
    onEditGenre: (UniqueTrackItem, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    existingGenres: List<String> = emptyList(),
    likedTracks: List<LikedTrackEntity> = emptyList(),
    onTrackLiked: ((UniqueTrackItem, Boolean) -> Unit)? = null,
    inSheet: Boolean = false,
) {
    var selectedTrack by remember { mutableStateOf<UniqueTrackItem?>(null) }
    val likedKeys = remember(likedTracks) { likedTracks.mapTo(hashSetOf()) { it.trackKey } }
    selectedTrack?.let { track ->
        TrackDetailsDialog(
            track,
            { selectedTrack = null },
            if (editable) onEditGenre else null,
            existingGenres,
            isLiked = GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } == true,
            onLikeChanged = onTrackLiked?.let { callback -> { liked -> callback(track, liked) } },
        )
    }
    val listContent: @Composable () -> Unit = {
        if (tracks.isEmpty()) {
            Text(
                "No tracks recorded for this selection.",
                color = WrappedTheme.colors.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
            val navBottom = if (inSheet) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
            LazyColumn(
                Modifier.fillMaxWidth().then(if (inSheet) Modifier else Modifier.heightIn(max = maxHeight)),
                contentPadding = PaddingValues(bottom = navBottom),
            ) {
                items(
                    count = tracks.size,
                    key = { index ->
                        val track = tracks[index]
                        "${track.title}|${track.artist}|${track.genre}|$index"
                    },
                ) { index ->
                    val track = tracks[index]
                    if (index > 0) ProposalDividerLine()
                    SlimTrackRow(
                        title = track.title,
                        artist = track.artist,
                        duration = listeningDuration(track.totalSeconds),
                        plays = playLabel(track.playCount),
                        artworkUrl = track.artworkUrl,
                        onClick = { selectedTrack = track },
                        isLiked =
                            GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } ==
                                true,
                        onLikeChanged = onTrackLiked?.let { callback -> { liked -> callback(track, liked) } },
                    )
                }
            }
        }
    }
    if (inSheet) {
        val colors = WrappedTheme.colors
        Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("Close", color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Text(helper, color = colors.textSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.weight(1f, fill = false)) { listContent() }
        }
    } else {
        ProposalDetailPanel(
            title = title,
            helper = helper,
            onClose = onClose,
            modifier = modifier,
            content = listContent,
        )
    }
}
