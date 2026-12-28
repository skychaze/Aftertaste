package com.example.ui.components

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.ArtistAggregateRow
import com.example.data.LikedTrackEntity
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreClassifier
import com.example.tracker.GenreTags
import com.example.ui.DateBounds
import com.example.ui.UniqueTrackItem
import com.example.ui.theme.*
import com.example.util.TimeFormatUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun TrackArtwork(
    title: String,
    artist: String,
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    color: Color = WrappedTheme.colors.primary.copy(alpha = 0.22f),
) {
    val context = LocalContext.current
    val colors = WrappedTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val memoryCover = remember(title, artist) { ArtworkResolver.peekMemoryCache(artist, title) }
    var imageLoaded by remember(title, artist, artworkUrl) { mutableStateOf(false) }
    val resolved by key(title, artist, artworkUrl) {
        produceState(memoryCover) {
            if (value == null) {
                value =
                    withContext(Dispatchers.IO) {
                        ArtworkResolver.resolveArtwork(context, artist, title, artworkUrl)
                    }
            }
        }
    }
    val isRobolectric = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    Box(
        modifier.clip(RoundedCornerShape(14.dp)).background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded || isRobolectric) {
            RecordMark(Modifier.fillMaxSize().padding(10.dp), colors.primary.copy(alpha = 0.85f))
        }
        resolved?.let { path ->
            val imageRequest =
                remember(context, path, animationsEnabled) {
                    ImageRequest.Builder(context)
                        .data(path)
                        .crossfade(if (animationsEnabled && memoryCover == null) 180 else 0)
                        .build()
                }
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onSuccess = { imageLoaded = true },
                onError = {
                    imageLoaded = false
                    ArtworkResolver.evictMemoryCache(artist, title, path)
                },
            )
        }
    }
}

@Composable
fun RecordMark(modifier: Modifier = Modifier, color: Color = WrappedTheme.colors.primary) {
    Canvas(modifier) {
        val radius = size.minDimension * 0.38f
        drawCircle(color, radius, style = Stroke(size.minDimension * 0.07f))
        drawCircle(color, radius * 0.57f, style = Stroke(size.minDimension * 0.07f))
        drawCircle(color, radius * 0.14f)
        drawLine(
            color,
            center.copy(x = center.x + radius * 0.85f, y = center.y - radius * 1.1f),
            center.copy(x = center.x + radius * 0.85f, y = center.y - radius * 0.15f),
            strokeWidth = size.minDimension * 0.09f,
        )
        drawLine(
            color,
            center.copy(x = center.x + radius * 0.85f, y = center.y - radius * 0.15f),
            center.copy(x = center.x + radius * 0.35f, y = center.y + radius * 0.35f),
            strokeWidth = size.minDimension * 0.09f,
        )
    }
}

@Composable
fun JournalEmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    val colors = WrappedTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .frostedGlass(shape = RoundedCornerShape(24.dp), tint = colors.primary)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecordMark(Modifier.size(44.dp), colors.primary)
        Text(title, color = colors.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        Text(body, color = colors.textSecondary, fontSize = 14.sp, lineHeight = 22.sp)
    }
}

@Composable
fun TrackRanking(
    title: String,
    helper: String,
    tracks: List<UniqueTrackItem>,
    onEditGenre: ((UniqueTrackItem, String) -> Unit)? = null,
    existingGenres: List<String> = emptyList(),
    likedTracks: List<LikedTrackEntity> = emptyList(),
    onTrackLiked: ((UniqueTrackItem, Boolean) -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    var selected by remember { mutableStateOf<UniqueTrackItem?>(null) }
    val likedKeys = remember(likedTracks) { likedTracks.mapTo(hashSetOf()) { it.trackKey } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ProposalSectionHead(title, "${tracks.size} songs")
        Text(helper, color = colors.textSecondary, fontSize = 13.sp)
        Column(
            modifier = Modifier.fillMaxWidth().frostedGlass(shape = RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            tracks.forEachIndexed { index, track ->
                key("${track.title}|${track.artist}|${track.genre}|$index") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "${index + 1}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (index == 0) colors.amberAccent else colors.textMuted,
                            modifier = Modifier.width(20.dp),
                        )
                        SlimTrackRow(
                            track.title,
                            track.artist,
                            listeningDuration(track.totalSeconds),
                            playLabel(track.playCount),
                            artworkUrl = track.artworkUrl,
                            genreTag = track.genre.takeUnless { it.equals("Other", ignoreCase = true) },
                            genreColor = GenreClassifier.getColorForGenre(track.genre),
                            onClick = { selected = track },
                            isLiked =
                                GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } ==
                                    true,
                            onLikeChanged =
                                onTrackLiked?.let { callback -> { liked -> callback(track, liked) } },
                        )
                    }
                    if (index < tracks.lastIndex) ProposalDividerLine()
                }
            }
        }
    }
    selected?.let { track ->
        TrackDetailsDialog(
            track, { selected = null }, onEditGenre, existingGenres,
            isLiked = GenreTags.trackKey(track.artist, track.title)?.let { it in likedKeys } == true,
            onLikeChanged = onTrackLiked?.let { callback -> { liked -> callback(track, liked) } },
        )
    }
}

@Composable
fun ArtistRanking(artists: List<ArtistAggregateRow>) {
    val colors = WrappedTheme.colors
    val palette = listOf(colors.primary, colors.coralAccent, colors.cyanAccent, colors.amberAccent, colors.liveGreen)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ProposalSectionHead("Top artists", "By listening time")
        val maximum = artists.maxOfOrNull { it.totalSeconds }?.coerceAtLeast(1L) ?: 1L
        Column(
            modifier = Modifier.fillMaxWidth().frostedGlass(shape = RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            artists.forEachIndexed { index, artist ->
                key("${artist.artist}|$index") {
                    val accent = palette[index % palette.size]
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier.size(42.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    artist.artist.take(1).uppercase(Locale.getDefault()),
                                    color = colors.textPrimary,
                                    fontFamily = com.example.ui.theme.JournalTypeface,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    artist.artist,
                                    fontSize = 16.sp,
                                    color = colors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    "${artist.playCount} ${if (artist.playCount == 1) "play" else "plays"}",
                                    fontSize = 12.sp,
                                    color = colors.textMuted,
                                )
                            }
                            Text(
                                TimeFormatUtils.formatCompactDuration(artist.totalSeconds),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                            )
                        }
                        ProposalProgressBar(
                            { artist.totalSeconds.toFloat() / maximum },
                            height = 6.dp,
                            color = accent,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackDetailsDialog(
    track: UniqueTrackItem,
    onDismiss: () -> Unit,
    onEditGenre: ((UniqueTrackItem, String) -> Unit)? = null,
    existingGenres: List<String> = emptyList(),
    isLiked: Boolean = false,
    onLikeChanged: ((Boolean) -> Unit)? = null,
    sessionDetails: Boolean = false,
) {
    val context = LocalContext.current
    val colors = WrappedTheme.colors
    var editing by remember(track) { mutableStateOf(false) }
    var genre by remember(track) {
        mutableStateOf(if (track.genre.equals("Other", ignoreCase = true)) "" else track.genre)
    }
    var pickedExistingGenre by remember(track) { mutableStateOf<String?>(null) }
    var genresExpanded by remember(track) { mutableStateOf(false) }
    val locale = Locale.getDefault()
    val lastPlayedText =
        remember(track.lastPlayedTimestamp, locale, sessionDetails) {
            val prefix = if (sessionDetails) "Session started" else "Last played"
            "$prefix ${SimpleDateFormat("d MMM yyyy, HH:mm", locale).format(Date(track.lastPlayedTimestamp))}"
        }
    LiquidBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .imePadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TrackArtwork(track.title, track.artist, track.artworkUrl, Modifier.size(64.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        track.title,
                        fontFamily = com.example.ui.theme.JournalTypeface,
                        fontSize = 19.sp,
                        lineHeight = 25.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.textPrimary,
                    )
                    Text(track.artist, fontSize = 16.sp, color = colors.textSecondary)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (track.genre.equals("Other", ignoreCase = true)) "Genre not yet classified"
                    else track.genre,
                    modifier = Modifier.weight(1f),
                    color = colors.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                Row {
                    IconButton(
                        onClick = { openTrackInYouTubeMusic(context, track.title, track.artist) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_youtube_music_mark),
                            "Open in YouTube Music",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    onLikeChanged?.let { TrackLikeButton(track.title, isLiked, it) }
                }
            }
            track.album
                ?.takeIf { it.isNotBlank() && it != "YouTube Music" }
                ?.let { Text(it, color = colors.textSecondary, fontSize = 14.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    Modifier.weight(1f).frostedGlass(shape = RoundedCornerShape(18.dp)).padding(14.dp)
                ) {
                    Text(
                        listeningDuration(track.totalSeconds),
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = com.example.ui.theme.JournalTypeface,
                        fontSize = 22.sp,
                        color = colors.textPrimary,
                    )
                    Text(
                        if (sessionDetails) "Time on this day" else "Listening time in this view",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
                Column(
                    Modifier.weight(1f).frostedGlass(shape = RoundedCornerShape(18.dp)).padding(14.dp)
                ) {
                    Text(
                        "${track.playCount}",
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = com.example.ui.theme.JournalTypeface,
                        fontSize = 22.sp,
                        color = colors.textPrimary,
                    )
                    Text(if (sessionDetails) "Plays in session" else "Plays in this view", fontSize = 12.sp, color = colors.textSecondary)
                }
            }
            Text(
                lastPlayedText,
                fontSize = 13.sp,
                color = colors.textSecondary,
            )
            if (onEditGenre != null) {
                if (editing) {
                    if (existingGenres.isNotEmpty()) {
                        ExposedDropdownMenuBox(
                            expanded = genresExpanded,
                            onExpandedChange = { genresExpanded = it },
                        ) {
                            OutlinedTextField(
                                value =
                                    pickedExistingGenre?.takeIf { it == genre }
                                        ?: "Choose an existing genre",
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Existing genres") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(genresExpanded) },
                                modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                            )
                            ExposedDropdownMenu(
                                modifier = Modifier.liquidModalSurface(RoundedCornerShape(18.dp)),
                                containerColor = Color.Transparent,
                                expanded = genresExpanded,
                                onDismissRequest = { genresExpanded = false },
                            ) {
                                existingGenres.forEach { existing ->
                                    DropdownMenuItem(
                                        text = { Text(existing) },
                                        onClick = {
                                            genre = existing
                                            pickedExistingGenre = existing
                                            genresExpanded = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        genre,
                        { genre = it.take(60) },
                        label = { Text("Genre for this song") },
                        supportingText = { Text("Choose a saved genre or type a new one.") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onEditGenre(track, genre.trim())
                            onDismiss()
                        },
                        enabled = genre.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save genre")
                    }
                } else TextButton(onClick = { editing = true }) { Text("Edit this song's genre") }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}

fun playLabel(count: Int): String = "$count ${if (count == 1) "play" else "plays"}"

fun periodLabel(bounds: DateBounds): String {
    if (bounds.startDate == "0001-01-01") return "Across your listening history"
    val input = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val output = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
    return "${output.format(requireNotNull(input.parse(bounds.startDate)))} to ${output.format(requireNotNull(input.parse(bounds.endDate)))}"
}

fun listeningDuration(seconds: Long): String =
    if (seconds >= 3600L) TimeFormatUtils.formatCompactDuration(seconds)
    else TimeFormatUtils.formatTrackDuration(seconds)
