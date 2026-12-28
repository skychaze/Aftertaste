package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LikedTrackEntity
import com.example.ui.theme.WrappedTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LikedMusicSection(tracks: List<LikedTrackEntity>, onUnlike: (LikedTrackEntity) -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    val colors = WrappedTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProposalSectionHead(
            "Liked music",
            "${tracks.size} ${if (tracks.size == 1) "song" else "songs"}",
            Modifier.semantics { heading() },
        )
        Text(
            "Saved across all time. Open a song in YouTube Music to play it.",
            color = colors.textSecondary,
            fontSize = 13.sp,
        )
        if (tracks.isEmpty()) {
            Box(
                Modifier.fillMaxWidth()
                    .frostedGlass(shape = RoundedCornerShape(20.dp))
                    .padding(18.dp)
            ) {
                Text(
                    "Tap the heart on Today's playing card to save a song here.",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            }
        } else {
            Column(
                Modifier.fillMaxWidth()
                    .frostedGlass(shape = RoundedCornerShape(22.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                val preview = tracks.take(5)
                preview.forEachIndexed { index, track ->
                    key(track.trackKey) {
                        LikedRow(track, onUnlike)
                        if (index < preview.lastIndex) ProposalDividerLine()
                    }
                }
            }
            if (tracks.size > 5) {
                TextButton(onClick = { showAll = true }) { Text("View all ${tracks.size} liked songs") }
            }
        }
    }
    if (showAll) {
        LiquidBottomSheet(
            onDismissRequest = { showAll = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp + navBottom),
            ) {
                item { Text("Liked music", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge) }
                items(tracks, key = { it.trackKey }) { LikedRow(it, onUnlike) }
            }
        }
    }
}

@Composable
private fun LikedRow(track: LikedTrackEntity, onUnlike: (LikedTrackEntity) -> Unit) {
    val colors = WrappedTheme.colors
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "Open ${track.title} in YouTube Music",
                ) {
                    openTrackInYouTubeMusic(context, track.title, track.artist)
                }
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TrackArtwork(track.title, track.artist, track.artworkUrl, Modifier.size(54.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    track.title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist,
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = { onUnlike(track) }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Favorite, "Unlike ${track.title}", tint = colors.coralAccent)
        }
    }
}
