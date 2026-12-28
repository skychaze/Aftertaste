package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.example.data.ArtistAggregateRow
import com.example.ui.*
import com.example.ui.theme.*
import com.example.util.TimeFormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

private fun posterTint(color: Color) = androidx.compose.ui.graphics.lerp(Color(0xFF101A23), color, 0.35f)
private enum class WrappedSlide(val sceneId: String) {
    INTRO("star_pass"),
    TOP_GENRE("neon_rain"),
    PALETTE("aurora"),
    DAYPART("mustard_train"),
    OBSESSION("moon_tide"),
    POSTER("golden_field"),
}

@Composable
fun WrappedStoryModal(
    genreData: GenreAnalyticsData,
    profile: WrappedTasteProfile,
    topTracks: List<UniqueTrackItem>,
    topArtists: List<ArtistAggregateRow>,
    periodSubtitle: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val knownGenres = remember(genreData.genres) {
        genreData.genres.filterNot { it.genreName.equals("Other", ignoreCase = true) }
    }
    val slides = remember(knownGenres, profile.dayparts, topTracks, topArtists) {
        buildList {
            add(WrappedSlide.INTRO)
            if (knownGenres.isNotEmpty()) add(WrappedSlide.TOP_GENRE)
            if (genreData.genres.isNotEmpty()) add(WrappedSlide.PALETTE)
            if (profile.dayparts.any { it.seconds > 0L }) add(WrappedSlide.DAYPART)
            if (topTracks.isNotEmpty() || topArtists.isNotEmpty()) add(WrappedSlide.OBSESSION)
            add(WrappedSlide.POSTER)
        }
    }
    val pagerState = rememberPagerState(pageCount = { slides.size })

    val latestDismiss by rememberUpdatedState(onDismiss)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF101A23))
                .testTag("wrapped_story_modal")
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        customActions = buildList {
                            if (pagerState.currentPage > 0) {
                                add(
                                    CustomAccessibilityAction("Previous page") {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                        true
                                    }
                                )
                            }
                            add(
                                CustomAccessibilityAction(
                                    if (pagerState.currentPage < slides.lastIndex) "Next page" else "Close recap"
                                ) {
                                    if (pagerState.currentPage < slides.lastIndex) {
                                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                    } else {
                                        latestDismiss()
                                    }
                                    true
                                }
                            )
                        }
                    }
                    .pointerInput(slides, pagerState) {
                        detectTapGestures { point ->
                            if (point.y < 88.dp.toPx() || point.y > size.height - 80.dp.toPx()) return@detectTapGestures
                            val page = pagerState.currentPage
                            when {
                                point.x < size.width * .32f && page > 0 ->
                                    scope.launch { pagerState.animateScrollToPage(page - 1) }
                                point.x > size.width * .68f && page < slides.lastIndex ->
                                    scope.launch { pagerState.animateScrollToPage(page + 1) }
                                point.x > size.width * .68f -> latestDismiss()
                            }
                        }
                    },
            ) { page ->
                val slide = slides[page]
                val isCurrent = pagerState.currentPage == page
                WrappedSlideSurface(slide = slide, topGenreColor = knownGenres.firstOrNull()?.color ?: WrappedViolet) {
                    when (slide) {
                        WrappedSlide.INTRO -> IntroSlide(genreData, periodSubtitle, isCurrent)
                        WrappedSlide.TOP_GENRE -> TopGenreSlide(knownGenres.first(), profile.trends[knownGenres.first().genreName], isCurrent)
                        WrappedSlide.PALETTE -> PaletteSlide(genreData.genres.take(5), isCurrent)
                        WrappedSlide.DAYPART -> DaypartSlide(profile.dayparts, profile.peakDaypartLabel, isCurrent)
                        WrappedSlide.OBSESSION -> ObsessionSlide(topTracks.firstOrNull(), topArtists.firstOrNull(), isCurrent)
                        WrappedSlide.POSTER -> PosterSlide(
                            genreData = genreData,
                            profile = profile,
                            topTrack = topTracks.firstOrNull(),
                            topArtist = topArtists.firstOrNull(),
                            periodSubtitle = periodSubtitle,
                            onShare = {
                                scope.launch {
                                    shareWrappedPoster(context, genreData, profile, topTracks.firstOrNull(), topArtists.firstOrNull(), periodSubtitle)
                                }
                            },
                        )
                    }
                }
            }

            // Story progress bars + header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    slides.indices.forEach { index ->
                        val filled = index <= pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (filled) Color.White else Color.White.copy(alpha = 0.28f)
                                )
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color.White.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            RecordMark(Modifier.size(20.dp), Color.White)
                        }
                        Text(
                            "AFTERTASTE RECAP",
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.4.sp,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                    ) {
                        Icon(Icons.Default.Close, "Close recap", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Row(
                Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 8.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = .35f)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val page = pagerState.currentPage
                TextButton(
                    enabled = page > 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(page - 1) } },
                ) { Text("Previous", color = Color.White.copy(alpha = if (page > 0) 1f else .5f)) }
                Text("${page + 1} / ${slides.size}", color = Color.White)
                TextButton(onClick = {
                    if (page == slides.lastIndex) latestDismiss()
                    else scope.launch { pagerState.animateScrollToPage(page + 1) }
                }) { Text(if (page == slides.lastIndex) "Done" else "Next", color = Color.White) }
            }
        }
    }
}

@Composable
private fun WrappedSlideSurface(
    slide: WrappedSlide,
    topGenreColor: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scene = LocalScene.current?.catalog?.firstOrNull { it.id == slide.sceneId }
    val gradientBrush = remember(topGenreColor) {
        Brush.verticalGradient(listOf(Color(0x97081929), topGenreColor.copy(.22f), Color(0xf0101a23)))
    }
    Box(Modifier.fillMaxSize().background(Color(0xff101a23))) {
        coil.compose.AsyncImage(
            scene?.url,
            null,
            Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(gradientBrush)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp)
            .padding(top = 104.dp, bottom = 70.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
    }
}

@Composable
private fun rememberSlideRevealState(active: Boolean): State<Float> {
    val animationsEnabled = rememberAnimationsEnabled()
    val anim = remember { Animatable(if (active && animationsEnabled) 0f else 1f) }
    LaunchedEffect(active, animationsEnabled) {
        if (!animationsEnabled || !active) {
            anim.snapTo(1f)
        } else {
            anim.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
        }
    }
    return anim.asState()
}

@Composable
private fun RecapCounter(size: Int, text: () -> String) {
    Text(
        text(), color = WrappedLime, fontFamily = JournalTypeface, fontSize = size.sp,
        fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp,
    )
}

@Composable
private fun IntroSlide(
    genreData: GenreAnalyticsData,
    periodSubtitle: String,
    active: Boolean,
) {
    val reveal by rememberSlideRevealState(active)
    Column(
        modifier = Modifier.graphicsLayer {
            alpha = reveal
            translationY = (1f - reveal) * 40f
        },
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        StoryPill(genreData.scope.label.uppercase(Locale.ROOT), WrappedLime)
        Text(
            "Your listening time",
            color = Color.White,
            fontFamily = com.example.ui.theme.JournalTypeface,
            fontSize = 36.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1.2).sp,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.26f), RoundedCornerShape(28.dp))
                .padding(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RecapCounter(54) { TimeFormatUtils.formatCompactDuration((genreData.totalSeconds * reveal).toLong()) }
                Text(
                    "Across ${genreData.totalTracksTracked} unique songs and ${genreData.genres.size} genres.",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                    lineHeight = 22.sp,
                )
                Text(periodSubtitle, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TopGenreSlide(
    leader: GenreSliceData,
    trend: GenreTrend?,
    active: Boolean,
) {
    val reveal by rememberSlideRevealState(active)
    Column(
        modifier = Modifier.graphicsLayer {
            alpha = reveal
            scaleX = 0.92f + 0.08f * reveal
            scaleY = 0.92f + 0.08f * reveal
        },
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        StoryPill("TOP GENRE", Color.White)
        Text(
            leader.genreName,
            color = Color.White,
            fontFamily = com.example.ui.theme.JournalTypeface,
            fontSize = 46.sp,
            lineHeight = 50.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-1.5).sp,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RecapCounter(48) { String.format(Locale.getDefault(), "%.0f%%", leader.percentage * reveal) }
            trend?.badgeText()?.let { badge ->
                StoryPill(badge, if (trend.direction == GenreTrendDirection.DOWN) WrappedCoral else WrappedCyan)
            }
        }
        Text(
            "${leader.trackCount} songs · ${TimeFormatUtils.formatCompactDuration(leader.totalSeconds)} of pure ${leader.genreName} energy.",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 16.sp,
            lineHeight = 24.sp,
        )
    }
}

@Composable
private fun PaletteSlide(
    topGenres: List<GenreSliceData>,
    active: Boolean,
) {
    val revealState = rememberSlideRevealState(active)
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        StoryPill("GENRES", WrappedCyan)
        Text(
            "Your most played genres",
            color = Color.White,
            fontFamily = com.example.ui.theme.JournalTypeface,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(26.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            topGenres.forEachIndexed { index, genre ->
                val label = if (genre.genreName.equals("Other", ignoreCase = true)) "Unclassified" else genre.genreName
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "#${index + 1}  $label",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            String.format(Locale.getDefault(), "%.0f%%", genre.percentage),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((genre.percentage / 100f).coerceIn(0.04f, 1f))
                                .fillMaxHeight()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    scaleX = revealState.value.coerceIn(0.04f, 1f)
                                }
                                .clip(RoundedCornerShape(5.dp))
                                .background(genre.color)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DaypartSlide(
    dayparts: List<DaypartSlot>,
    peakLabel: String?,
    active: Boolean,
) {
    val revealState = rememberSlideRevealState(active)
    val peak = peakLabel ?: "Evening"
    val slotColors = listOf(WrappedAmber, WrappedCyan, WrappedCoral, WrappedViolet)
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        StoryPill("TIME OF DAY", WrappedAmber)
        Text(
            "You listen most during $peak.",
            color = Color.White,
            fontFamily = com.example.ui.theme.JournalTypeface,
            fontSize = 34.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(26.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            dayparts.forEachIndexed { index, slot ->
                val accent = slotColors[index % slotColors.size]
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${slot.label} · ${slot.windowLabel}",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (slot.label == peak) FontWeight.ExtraBold else FontWeight.Medium,
                        )
                        Text(
                            "${slot.percentage.toInt()}%",
                            color = if (slot.label == peak) accent else Color.White.copy(alpha = 0.8f),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(9.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth((slot.percentage / 100f).coerceIn(0.03f, 1f))
                                .fillMaxHeight()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                    scaleX = revealState.value.coerceIn(0.03f, 1f)
                                }
                                .clip(RoundedCornerShape(5.dp))
                                .background(accent)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ObsessionSlide(
    topTrack: UniqueTrackItem?,
    topArtist: ArtistAggregateRow?,
    active: Boolean,
) {
    val revealState = rememberSlideRevealState(active)
    Column(
        modifier = Modifier.graphicsLayer {
            val r = revealState.value
            alpha = r
            translationY = (1f - r) * 32f
        },
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        StoryPill("ON REPEAT", WrappedCoral)
        Text(
            "Your most played music",
            color = Color.White,
            fontFamily = com.example.ui.theme.JournalTypeface,
            fontSize = 32.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        topTrack?.let { track ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(26.dp))
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TrackArtwork(track.title, track.artist, track.artworkUrl, Modifier.size(84.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("TOP TRACK", color = WrappedLime, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    Text(track.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${playLabel(track.playCount)} · ${listeningDuration(track.totalSeconds)}",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
        topArtist?.let { artist ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(22.dp))
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("TOP ARTIST", color = WrappedCyan, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    Text(artist.artist, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    TimeFormatUtils.formatCompactDuration(artist.totalSeconds),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

@Composable
private fun PosterSlide(
    genreData: GenreAnalyticsData,
    profile: WrappedTasteProfile,
    topTrack: UniqueTrackItem?,
    topArtist: ArtistAggregateRow?,
    periodSubtitle: String,
    onShare: () -> Unit,
) {
    val top3 = genreData.genres.filterNot { it.genreName.equals("Other", ignoreCase = true) }.take(3)
    val primaryColor = top3.firstOrNull()?.color ?: WrappedViolet
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(30.dp))
                .background(
                    Brush.linearGradient(
                        listOf(posterTint(primaryColor), Color(0xFF16324A), Color(0xFF101A23))
                    )
                )
                .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(30.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("AFTERTASTE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp)
                Text(genreData.scope.label.uppercase(Locale.ROOT), color = WrappedLime, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            profile.persona?.let { persona ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(persona.badge, color = WrappedCyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                    Text(persona.title, fontFamily = com.example.ui.theme.JournalTypeface, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 32.sp)
                }
            }
            if (top3.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("TOP GENRES", color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    top3.forEachIndexed { i, slice ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${i + 1}. ${slice.genreName}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${slice.percentage.toInt()}%", color = WrappedLime, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                topArtist?.let {
                    Column(Modifier.weight(1f)) {
                        Text("TOP ARTIST", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(it.artist, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                topTrack?.let {
                    Column(Modifier.weight(1f)) {
                        Text("TOP SONG", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(it.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("MINUTES LISTENED", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(
                        TimeFormatUtils.formatCompactDuration(genreData.totalSeconds),
                        color = WrappedLime,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Text(periodSubtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
            }
        }
        Button(
            onClick = onShare,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(26.dp),
            colors = ButtonDefaults.buttonColors(containerColor = WrappedLime, contentColor = Color(0xFF101A23)),
        ) {
            Icon(Icons.Default.Share, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share recap", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun StoryPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(color.copy(alpha = 0.22f))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(100.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
    }
}

private suspend fun shareWrappedPoster(
    context: Context,
    genreData: GenreAnalyticsData,
    profile: WrappedTasteProfile,
    topTrack: UniqueTrackItem?,
    topArtist: ArtistAggregateRow?,
    periodSubtitle: String,
) {
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val width = 1080
            val height = 1350
            val bitmap = createBitmap(width, height)
            try {
                val canvas = AndroidCanvas(bitmap)
                val top3 = genreData.genres.filterNot { it.genreName.equals("Other", ignoreCase = true) }.take(3)
                val primaryColor = posterTint(top3.firstOrNull()?.color ?: WrappedViolet).toArgb()

                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, width.toFloat(), height.toFloat(),
                        intArrayOf(primaryColor, 0xFF16324A.toInt(), 0xFF101A23.toInt()),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                context.assets.open("aftertaste/scenes/${WrappedSlide.POSTER.sceneId}.webp").use { input ->
                    android.graphics.BitmapFactory.decodeStream(input)?.let { photo ->
                        try {
                            val margin = (height - width) / 2f
                            canvas.drawBitmap(photo, null, RectF(-margin, 0f, width + margin, height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                            bgPaint.alpha = 204
                        } finally {
                            photo.recycle()
                        }
                    }
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

                val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = 0x55FFFFFF
                }
                val cardRect = RectF(72f, 96f, width - 72f, height - 96f)
                canvas.drawRoundRect(cardRect, 56f, 56f, cardPaint)
                canvas.drawRoundRect(cardRect, 56f, 56f, borderPaint)

                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = WrappedLime.toArgb()
                    textSize = 34f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFFFFF.toInt()
                    textSize = 72f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFFFF4EB.toInt()
                    textSize = 42f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFFC3AB9E.toInt()
                    textSize = 32f
                }

                var y = 200f
                canvas.drawText("AFTERTASTE RECAP · ${genreData.scope.label.uppercase(Locale.ROOT)}", 130f, y, labelPaint)
                y += 110f
                canvas.drawText(profile.persona?.title ?: "Your Sound Profile", 130f, y, titlePaint)
                y += 64f
                canvas.drawText(periodSubtitle, 130f, y, mutedPaint)

                y += 110f
                canvas.drawText("TOP GENRES", 130f, y, labelPaint)
                y += 64f
                top3.forEachIndexed { idx, slice ->
                    canvas.drawText("${idx + 1}. ${slice.genreName}  —  ${slice.percentage.toInt()}%", 130f, y, bodyPaint)
                    y += 68f
                }

                y += 60f
                topArtist?.let {
                    canvas.drawText("TOP ARTIST", 130f, y, labelPaint)
                    y += 58f
                    canvas.drawText(it.artist.take(28), 130f, y, bodyPaint)
                    y += 88f
                }
                topTrack?.let {
                    canvas.drawText("ON REPEAT", 130f, y, labelPaint)
                    y += 58f
                    canvas.drawText(it.title.take(28), 130f, y, bodyPaint)
                    y += 88f
                }

                canvas.drawText(
                    "TOTAL LISTENING: ${TimeFormatUtils.formatCompactDuration(genreData.totalSeconds)}",
                    130f,
                    height - 170f,
                    labelPaint,
                )

                val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
                val file = File(dir, "aftertaste-wrapped.png")
                FileOutputStream(file).use { out -> check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) }
                FileProvider.getUriForFile(context, "${context.packageName}.update.fileprovider", file)
            } finally {
                bitmap.recycle()
            }
        }.getOrNull()
    } ?: return

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, "My AfterTaste recap (${genreData.scope.label})")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Share listening recap"))
    }
}
