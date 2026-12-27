package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.ArtistAggregateRow
import com.example.data.LikedTrackEntity
import com.example.ui.*
import com.example.ui.theme.*
import com.example.util.TimeFormatUtils
import java.util.Locale

private enum class TasteSection(val label: String) {
    GENRES("Genres"),
    SONGS("Songs"),
    ARTISTS("Artists"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenrePieChartCard(
    genreData: GenreAnalyticsData,
    selectedGenre: String? = null,
    selectedGenreTracks: List<UniqueTrackItem> = emptyList(),
    onGenreSelected: (String?) -> Unit = {},
    onEditTrackGenre: (UniqueTrackItem, String) -> Unit = { _, _ -> },
    onScopeSelected: (GenreScope) -> Unit,
    modifier: Modifier = Modifier,
    onSeedSampleData: (() -> Unit)? = null,
    topTracks: List<UniqueTrackItem> = emptyList(),
    topArtists: List<ArtistAggregateRow> = emptyList(),
    bounds: DateBounds? = null,
    likedTracks: List<LikedTrackEntity> = emptyList(),
    onUnlikeTrack: (LikedTrackEntity) -> Unit = {},
    existingGenres: List<String> = emptyList(),
    onTrackLiked: ((UniqueTrackItem, Boolean) -> Unit)? = null,
    wrappedProfile: WrappedTasteProfile = WrappedTasteProfile(),
    genreBackfill: GenreBackfillState = GenreBackfillState(),
    onReclassifyUnclassified: (() -> Unit)? = null,
) {
    val colors = WrappedTheme.colors
    val selected = genreData.genres.firstOrNull { it.genreName == selectedGenre }
    val known = remember(genreData.genres) { genreData.genres.filter { !it.genreName.equals("Other", ignoreCase = true) } }
    val leader = known.firstOrNull()
    val effectiveProfile = remember(wrappedProfile, genreData, topTracks, topArtists) {
        if (wrappedProfile.persona != null || genreData.genres.isEmpty()) wrappedProfile
        else WrappedTasteAnalytics.computeProfile(genreData, topTracks, topArtists)
    }
    var showAllGenres by remember { mutableStateOf(false) }
    var showWrappedStory by remember { mutableStateOf(false) }
    var section by rememberSaveable { mutableStateOf(TasteSection.GENRES) }

    val animationsEnabled = rememberAnimationsEnabled()

    Column(
        modifier = modifier.fillMaxWidth().testTag("genre_analytics_card"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ProposalTitle("Your taste", "") {
            MidnightMenu(GenreScope.entries.map { it.label }, GenreScope.entries.indexOf(genreData.scope),
                { onScopeSelected(GenreScope.entries[it]) }, "Listening period") { "taste_period_${GenreScope.entries[it].name}" }
        }

        if (genreData.genres.isEmpty()) {
            if (section == TasteSection.GENRES) {
                JournalEmptyState(
                    "No listening in this period",
                    "Choose another period or play a song to start tracking.",
                )
                if (onSeedSampleData != null)
                    TextButton(onClick = onSeedSampleData) {
                        Text("Explore with sample history", color = colors.primary, fontWeight = FontWeight.Bold)
                    }
            }
        } else {
            val auraPrimary = leader?.color ?: colors.primary
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    effectiveProfile.persona?.let { persona ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(auraPrimary.copy(alpha = if (colors.isDark) 0.30f else 0.18f))
                                    .border(1.dp, auraPrimary.copy(alpha = 0.6f), RoundedCornerShape(100.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    persona.title,
                                    color = if (colors.isDark) Color.White else auraPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp,
                                )
                            }
                            if (effectiveProfile.diversityScore > 0) {
                                Text(
                                    "Mix ${effectiveProfile.diversityScore}%",
                                    color = colors.textSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                leader?.genreName ?: "Unclassified",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 28.sp,
                                lineHeight = 34.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.8).sp,
                                color = colors.textPrimary,
                            )
                            Text(
                                if (leader == null) "Choose a song to add a genre."
                                else "${TimeFormatUtils.formatCompactDuration(leader.totalSeconds)} · ${String.format(Locale.getDefault(), "%.1f%%", leader.percentage)} of listening time",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = colors.textSecondary,
                            )
                            Text(
                                "${TimeFormatUtils.formatCompactDuration(genreData.totalSeconds)} total",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textMuted,
                            )
                        }
                        TasteRecord(
                            genres = genreData.genres,
                            animate = animationsEnabled,
                            modifier = Modifier.size(84.dp),
                        )
                    }
                }
            }

        }

        ProposalSegmentedControl(
            options = TasteSection.entries.map { it.label },
            selectedIndex = section.ordinal,
            onSelect = { section = TasteSection.entries[it] },
        )

        when (section) {
            TasteSection.SONGS -> {
                if (topTracks.isNotEmpty())
                    TrackRanking(
                        "On repeat",
                        "Most plays in this period",
                        topTracks,
                        onEditTrackGenre,
                        existingGenres,
                        likedTracks,
                        onTrackLiked,
                    )
                else
                    JournalEmptyState(
                        "No songs in this period",
                        "Choose a longer period to explore your most played songs.",
                    )
                LikedMusicSection(likedTracks, onUnlikeTrack)
            }
            TasteSection.ARTISTS ->
                if (topArtists.isNotEmpty()) ArtistRanking(topArtists)
                else
                    JournalEmptyState(
                        "No artists in this period",
                        "Choose a longer period to explore your favourite artists.",
                    )
            TasteSection.GENRES -> {
                if (genreData.genres.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ProposalSectionHead(
                            "Listening breakdown",
                            "By listening time",
                        )

                        val preview =
                            genreData.genres.take(3).let { rows ->
                                if (selected != null && selected !in rows) rows + selected else rows
                            }
                        preview.forEach { genre ->
                            key(genre.genreName) {
                                val progress by animateFloatAsState(
                                    targetValue = genre.percentage / 100f,
                                    animationSpec = tween(420, easing = FastOutSlowInEasing),
                                    label = "genre share",
                                )
                                val label = displayGenreName(genre.genreName)
                                val isChosen = selected?.genreName == genre.genreName
                                val trend = effectiveProfile.trends[genre.genreName]
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .frostedGlass(
                                            shape = RoundedCornerShape(16.dp),
                                            tint = if (isChosen) genre.color else null,
                                            elevated = isChosen,
                                        )
                                        .clickable(role = Role.Button) {
                                            onGenreSelected(if (isChosen) null else genre.genreName)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(genre.color.copy(alpha = 0.22f))
                                                .border(1.dp, genre.color.copy(alpha = 0.6f), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                "${genreData.genres.indexOf(genre) + 1}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = colors.textPrimary,
                                            )
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    label,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 16.sp,
                                                    color = colors.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                trend?.badgeText()?.let { badge ->
                                                    val badgeColor = when (trend.direction) {
                                                        GenreTrendDirection.UP -> colors.liveGreen
                                                        GenreTrendDirection.NEW -> colors.cyanAccent
                                                        GenreTrendDirection.DOWN -> colors.coralAccent
                                                        GenreTrendDirection.STEADY -> colors.textMuted
                                                    }
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(badgeColor.copy(alpha = 0.18f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            badge,
                                                            color = badgeColor,
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                        )
                                                    }
                                                }
                                            }
                                            Text(
                                                "${genre.trackCount} ${if (genre.trackCount == 1) "song" else "songs"} · ${TimeFormatUtils.formatCompactDuration(genre.totalSeconds)}",
                                                fontSize = 12.sp,
                                                color = colors.textSecondary,
                                            )
                                        }
                                        Text(
                                            String.format(
                                                Locale.getDefault(),
                                                "%.1f%%",
                                                genre.percentage,
                                            ),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 17.sp,
                                            color = colors.textPrimary,
                                        )
                                    }
                                    ProposalProgressBar(progress, height = 7.dp, color = genre.color)
                                }
                            }
                        }
                    }

                    // Spotify Wrapped Story CTA
                    Button(
                        onClick = { showWrappedStory = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open_wrapped_story_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (colors.isDark) colors.primary.copy(.25f) else colors.primary,
                            contentColor = if (colors.isDark) colors.textPrimary else Color.White,
                        ),
                    ) {
                        Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Play Taste Wrapped",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    // Listening Clock mini card when daypart data exists
                    if (effectiveProfile.dayparts.any { it.seconds > 0L }) {
                        DaypartSummaryCard(effectiveProfile.dayparts, effectiveProfile.peakDaypartLabel)
                    }

                    OutlinedButton(
                        onClick = { showAllGenres = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(
                            if (genreData.genres.size == 1) "View genre details"
                            else "Explore all ${genreData.genres.size} genres",
                            color = colors.textPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Icon(
                            Icons.Default.ExpandMore,
                            null,
                            tint = colors.textPrimary,
                            modifier = Modifier.padding(start = 8.dp).size(20.dp),
                        )
                    }

                    // Unclassified cleanup / auto-detect banner
                    val unknown = genreData.genres.firstOrNull { it.genreName.equals("Other", ignoreCase = true) }
                    if (unknown != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .frostedGlass(shape = RoundedCornerShape(20.dp), tint = colors.amberAccent)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Default.AutoAwesome, null, tint = colors.amberAccent, modifier = Modifier.size(18.dp))
                                Text(
                                    "${String.format(Locale.getDefault(), "%.0f", unknown.percentage)}% is unclassified",
                                    color = colors.textPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(
                                "Open Unclassified to label songs manually, or run Auto-detect to match them with iTunes, Deezer & MusicBrainz.",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.textSecondary,
                            )
                            if (onReclassifyUnclassified != null) {
                                Button(
                                    onClick = onReclassifyUnclassified,
                                    enabled = !genreBackfill.isRunning,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary,
                                    ),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                ) {
                                    if (genreBackfill.isRunning) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.textSecondary,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            if (genreBackfill.total > 0)
                                                "Scanning ${genreBackfill.processed}/${genreBackfill.total}…"
                                            else "Scanning songs…",
                                            fontWeight = FontWeight.Bold,
                                        )
                                    } else {
                                        Text("Auto-detect unclassified songs", fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (BuildConfig.LASTFM_API_KEY.isNotBlank())
            Text(
                "Genre data provided in part by Last.fm",
                fontSize = 12.sp,
                color = colors.textMuted,
            )
    }

    if (showWrappedStory && genreData.genres.isNotEmpty()) {
        WrappedStoryModal(
            genreData = genreData,
            profile = effectiveProfile,
            topTracks = topTracks,
            topArtists = topArtists,
            periodSubtitle = bounds?.let { periodLabel(it) } ?: genreData.scope.label,
            onDismiss = { showWrappedStory = false },
        )
    }

    if (selected != null && !showAllGenres && section == TasteSection.GENRES) {
        ModalBottomSheet(
            onDismissRequest = { onGenreSelected(null) },
            modifier = Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).liquidSurface(),
            containerColor = Color.Transparent,
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            UniqueTracksListCard(
                title = displayGenreName(selected.genreName) + " Tracks",
                helper = "Ranked by listening time. Tap a song to inspect or label it.",
                tracks = selectedGenreTracks,
                onClose = { onGenreSelected(null) },
                onEditGenre = onEditTrackGenre,
                existingGenres = existingGenres,
                likedTracks = likedTracks,
                onTrackLiked = onTrackLiked,
                modifier = Modifier.testTag("genre_unique_tracks_card"),
            )
        }
    }

    if (showAllGenres) {
        ModalBottomSheet(
            onDismissRequest = { showAllGenres = false },
            modifier = Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).liquidSurface(),
            containerColor = Color.Transparent,
        ) {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 520.dp),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    ProposalTitle("All your genres", "Ranked by listening time in this period.")
                    bounds?.let {
                        Text(
                            periodLabel(it),
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
                items(genreData.genres, key = { it.genreName }) { genre ->
                    Column(
                        Modifier.fillMaxWidth()
                            .frostedGlass(shape = RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button) {
                                section = TasteSection.GENRES
                                onGenreSelected(genre.genreName)
                                showAllGenres = false
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                displayGenreName(genre.genreName),
                                Modifier.weight(1f),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                            )
                            Text(
                                String.format(Locale.getDefault(), "%.1f%%", genre.percentage),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colors.textPrimary,
                            )
                        }
                        Text(
                            "${listeningDuration(genre.totalSeconds)} · ${genre.trackCount} ${if (genre.trackCount == 1) "song" else "songs"}",
                            fontSize = 13.sp,
                            color = colors.textSecondary,
                        )
                        ProposalProgressBar(
                            genre.percentage / 100f,
                            height = 6.dp,
                            color = genre.color,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DaypartSummaryCard(dayparts: List<DaypartSlot>, peakLabel: String?) {
    val colors = WrappedTheme.colors
    val slotColors = listOf(colors.amberAccent, colors.cyanAccent, colors.coralAccent, colors.primary)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .frostedGlass(shape = RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Listening clock", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            peakLabel?.let {
                Text("Peak: $it", color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            dayparts.forEachIndexed { index, slot ->
                val accent = slotColors[index % slotColors.size]
                val isPeak = slot.label == peakLabel
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (isPeak) accent.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                            else colors.trackBarBg.copy(alpha = 0.5f)
                        )
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        "${slot.percentage.toInt()}%",
                        color = if (isPeak) accent else colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        slot.label.replace("Late ", ""),
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun displayGenreName(genreName: String): String =
    if (genreName.equals("Other", ignoreCase = true)) "Unclassified" else genreName

@Composable
private fun TasteRecord(
    genres: List<GenreSliceData>,
    animate: Boolean,
    modifier: Modifier,
) {
    val colors = WrappedTheme.colors
    val spinAngle = if (animate) {
        val infinite = rememberInfiniteTransition(label = "vinyl_spin")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Restart),
            label = "vinyl_rotation",
        )
    } else null

    Canvas(modifier) {
        val stroke = size.width * 0.16f
        val inset = stroke / 2
        rotate(spinAngle?.value ?: 0f) {
            var angle = -90f
            genres.forEach { genre ->
                val sweep = genre.percentage * 3.6f
                if (sweep > 0f) {
                    val arcSweep =
                        if (genres.size == 1 || sweep >= 359.9f) 360f
                        else maxOf(sweep - 3f, 0.5f).coerceAtMost(sweep)
                    drawArc(
                        genre.color,
                        angle,
                        arcSweep,
                        false,
                        Offset(inset, inset),
                        Size(size.width - stroke, size.height - stroke),
                        style = Stroke(stroke),
                    )
                }
                angle += sweep
            }
        }
        drawCircle(colors.canvasBase, size.width * 0.25f)
        drawCircle(colors.primary, size.width * 0.21f)
        drawCircle(colors.onPrimary, size.width * 0.06f)
    }
}
