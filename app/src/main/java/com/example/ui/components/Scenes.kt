package com.example.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.tracker.ArtworkResolver
import com.example.tracker.TrackerUiState
import com.example.ui.theme.WrappedTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.math.abs

internal data class Scene(val id: String, val title: String, val group: String, val tags: List<String>, val accent: Int) {
    val url get() = "file:///android_asset/aftertaste/scenes/$id.webp"
}

internal fun loadScenes(context: Context): List<Scene> {
    val json = context.assets.open("aftertaste/scenes.json").bufferedReader().use { JSONArray(it.readText()) }
    return List(json.length()) { i ->
        val item = json.getJSONObject(i)
        val tags = item.getJSONArray("tags")
        Scene(item.getString("id"), item.getString("title"), item.getString("group"),
            List(tags.length()) { tags.getString(it).lowercase() },
            android.graphics.Color.parseColor(item.getString("accent")))
    }
}

private val keywords = mapOf(
    "golden_field" to "yellow|golden|sunrise|gold", "neon_rain" to "neon|lights|city",
    "sea_glass" to "ocean|waves?|sea", "blue_hour" to "night|midnight|raat",
    "lightning" to "thunder\\w*|storm|lightning", "rain_window" to "rain|baarish|tears",
    "apricot_lake" to "kesariya|orange|sunset", "terracotta_roofs" to "espresso|coffee|café",
    "star_pass" to "stars?|galaxy", "campfire" to "fire|flame", "moon_tide" to "moon|tide",
    "night_drive" to "drive|road", "tea_mist" to "mist|tea", "pine_echo" to "forest|pine",
).mapValues { Regex("\\b(${it.value})\\b", RegexOption.IGNORE_CASE) }

private val neutralScenes = setOf("ink", "vinyl", "amber_windows", "moon_tide")
private val related = mapOf(
    "synth-pop" to listOf("synthwave", "dance pop"), "film music" to listOf("filmi"),
    "pop" to listOf("dream pop", "folk pop", "dance pop", "soft pop"),
    "rock" to listOf("indie rock", "hard rock", "soft rock"), "rap" to listOf("hip-hop"),
    "podcast" to listOf("abstract", "quiet", "classics"), "bollywood" to listOf("filmi", "ghazal"),
)
private val moods = mapOf(
    "coldplay" to "hopeful", "the weeknd" to "night drive", "billie eilish" to "dream pop",
    "odesza" to "ethereal", "one direction" to "reflective", "kavita seth" to "peaceful",
    "sabrina carpenter" to "easygoing", "ac/dc" to "intense", "wake up sid" to "acoustic",
    "aashiqui 2" to "sad", "after hours" to "synthwave", "brahmāstra" to "filmi",
)

internal fun matchScene(
    scenes: List<Scene>, title: String, artist: String, album: String, genre: String, color: Int? = null,
): Scene? {
    val style = genre.trim().lowercase()
    val hints = moods.filterKeys { artist.contains(it, true) || album.equals(it, true) }.values
    val seed = "$artist|$title".lowercase()
    return scenes.maxByOrNull { scene ->
        var score = if (keywords[scene.id]?.containsMatchIn(title) == true) 10.0 else 0.0
        if (style in scene.tags) score += 8
        else if (related[style]?.any { it in scene.tags } == true) score += 4
        score += 3 * hints.count { it in scene.tags }
        if (score == 0.0 && scene.id in neutralScenes) score += 2
        if (color != null) {
            val difference = listOf(0, 8, 16).sumOf { abs(((color shr it) and 255) - ((scene.accent shr it) and 255)) }
            score += 1.0 - difference / 765.0
        }
        // A repeatable tie break, independent of playlist order.
        score + (scene.id + seed).hashCode().toUInt().toDouble() / UInt.MAX_VALUE.toDouble() * 0.25
    }
}

internal class SceneSelection(
    val catalog: List<Scene>, val scene: Scene?, val photo: Boolean, val cover: String?,
    val setPhoto: (Boolean) -> Unit, val choose: (Scene?) -> Unit,
)

internal val LocalScene = compositionLocalOf<SceneSelection?> { null }

@Composable
internal fun rememberScenes(track: TrackerUiState): SceneSelection {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("midnight", Context.MODE_PRIVATE) }
    val catalog by produceState(emptyList<Scene>()) {
        value = withContext(Dispatchers.IO) { loadScenes(context) }
    }
    val key = remember(track.artist, track.trackTitle) { ArtworkResolver.getCacheKey(track.artist, track.trackTitle) }
    var photo by remember { mutableStateOf(prefs.getBoolean("photo", false)) }
    var overrideId by remember(key) { mutableStateOf(prefs.getString(key, null)) }
    val art = key(key, track.artworkUrl) {
        produceState<Pair<String?, Int?>>(null to null) {
            if (!track.isPlaceholderTrack()) value = withContext(Dispatchers.IO) {
                val path = ArtworkResolver.resolveArtwork(context, track.artist, track.trackTitle, track.artworkUrl)
                val bitmap = path?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 32 }) }
                val sample = bitmap?.let {
                    var red = 0
                    var green = 0
                    var blue = 0
                    for (y in 0 until it.height) for (x in 0 until it.width) {
                        val pixel = it.getPixel(x, y)
                        red += android.graphics.Color.red(pixel)
                        green += android.graphics.Color.green(pixel)
                        blue += android.graphics.Color.blue(pixel)
                    }
                    val count = it.width * it.height
                    android.graphics.Color.rgb(red / count, green / count, blue / count)
                }
                bitmap?.recycle()
                path to sample
            }
        }
    }.value
    return remember(catalog, key, track.album, track.currentGenre, photo, overrideId, art) {
        val selected = catalog.find { it.id == overrideId }
            ?: matchScene(catalog, track.trackTitle, track.artist, track.album, track.currentGenre, art.second)
        SceneSelection(catalog, selected, photo, art.first, {
            photo = it
            prefs.edit().putBoolean("photo", it).apply()
        }, {
            overrideId = it?.id
            prefs.edit().putString(key, it?.id).apply()
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SceneControls() {
    val state = LocalScene.current ?: return
    var opened by remember { mutableStateOf(false) }
    val colors = WrappedTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Today", color = colors.textPrimary, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.weight(1f))
        if (state.photo) {
            TextButton(onClick = { opened = true }, modifier = Modifier.weight(1.5f, fill = false)) {
                Text(state.scene?.title.orEmpty(), maxLines = 1)
            }
        }
        TextButton(onClick = { state.setPhoto(!state.photo) }, modifier = Modifier.frostedGlass()) {
            Text(if (state.photo) "Cover" else "Photo", fontSize = 12.sp)
        }
    }
    if (opened) ModalBottomSheet(onDismissRequest = { opened = false }, modifier = Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).liquidSurface(),
        containerColor = Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Backgrounds", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { state.choose(null); opened = false }) { Text("Use automatic") }
        }
        LazyVerticalGrid(GridCells.Adaptive(60.dp), Modifier.fillMaxWidth().weight(1f, false),
            contentPadding = PaddingValues(14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.catalog.groupBy { it.group }.forEach { (group, scenes) ->
                item(key = group, span = { GridItemSpan(maxLineSpan) }) { Text(group, Modifier.padding(vertical = 5.dp)) }
                items(scenes, key = { it.id }) { scene ->
                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(13.dp))
                        .semantics { selected = scene == state.scene }
                        .clickable { state.choose(scene); opened = false }) {
                        AsyncImage(scene.url, scene.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (scene == state.scene) Text("✓", Modifier.align(Alignment.BottomEnd)
                            .background(Color.Black.copy(alpha = .65f), RoundedCornerShape(12.dp)).padding(horizontal = 6.dp), color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MidnightBanner(
    tab: com.example.ui.TrackerTab,
    scroll: androidx.compose.foundation.lazy.LazyListState,
    inset: androidx.compose.ui.unit.Dp,
) {
    val scenes = LocalScene.current ?: return
    val colors = WrappedTheme.colors
    val today = tab == com.example.ui.TrackerTab.DAILY
    val base = colors.canvasBase
    val shade = Color(0xff091421)
    val cover = if (today && !scenes.photo) scenes.cover else null
    Box(Modifier.fillMaxWidth().height(inset + if (today) 395.dp else 317.dp)
        .graphicsLayer {
            val first = scroll.layoutInfo.visibleItemsInfo.firstOrNull()
            val offset = if (first == null) 0f else if (first.index == 0) -first.offset.toFloat() else size.height
            translationY = -offset * .55f
            alpha = (1f - offset / size.height).coerceIn(0f, 1f)
        }) {
        androidx.compose.animation.Crossfade(cover ?: scenes.scene?.url, label = "Atmosphere") { image ->
            AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter)
        }
        val backing = if (colors.isDark) shade else base
        Spacer(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
            0f to backing.copy(.32f),
            .28f to backing.copy(if (today) .09f else .64f),
            .51f to backing.copy(.68f),
            .79f to base.copy(.92f),
            1f to base,
        )))
    }
}

internal fun androidx.compose.foundation.lazy.LazyListScope.todayFeedItems(
    feed: List<com.example.ui.TodayTrackFeedItem>,
    liked: Set<String>,
    open: (com.example.ui.UniqueTrackItem) -> Unit,
    like: (String, String, String?, Boolean) -> Unit,
) {
    item("today_header") { ProposalSectionHead("Today's tracks", "${feed.size} tracks") }
    if (feed.isEmpty()) item("empty_today") {
        JournalEmptyState("No tracks played yet today", "Play any song in YouTube Music to build your daily feed.")
    }
    items(feed.size, key = { "today:${feed[it].id}" }, contentType = { "today" }) { index ->
        val t = feed[index]
        SlimTrackRow(t.title, t.artist, listeningDuration(t.durationSeconds), playLabel(t.playCount),
            artworkUrl = t.artworkUrl, artColor = WrappedTheme.colors.primary,
            isLiked = com.example.tracker.GenreTags.trackKey(t.artist, t.title)?.let { it in liked } == true,
            onLikeChanged = { like(t.title, t.artist, t.artworkUrl, it) },
            onClick = { open(com.example.ui.UniqueTrackItem(t.title, t.artist, t.album, t.genre,
                t.artworkUrl, t.durationSeconds, t.playCount, t.timestamp)) })
    }
}
