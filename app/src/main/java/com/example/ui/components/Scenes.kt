package com.example.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.graphics.get
import androidx.core.graphics.toColorInt
import coil.compose.AsyncImage
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreClassifier
import com.example.tracker.GenreTags
import com.example.tracker.TrackerUiState
import com.example.ui.TodayTrackFeedItem
import com.example.ui.TrackerTab
import com.example.ui.UniqueTrackItem
import com.example.ui.theme.WrappedTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Collections
import java.util.Locale
import kotlin.math.abs

@Immutable
internal data class Scene(
    val id: String,
    val title: String,
    val group: String,
    val tags: List<String>,
    val accent: Int,
) {
    val url get() = "file:///android_asset/aftertaste/scenes/$id.webp"
}

@Volatile
private var cachedScenes: List<Scene>? = null
@Volatile
private var cachedScenesBundleVersion: Int? = null

internal fun invalidateSceneCatalogCache() {
    cachedScenes = null
    cachedScenesBundleVersion = null
}

private val sampledColorCache: MutableMap<String, Int> = Collections.synchronizedMap(
    object : LinkedHashMap<String, Int>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean = size > 64
    }
)

internal fun loadScenes(context: Context): List<Scene> {
    val bundleManager = (context.applicationContext as? com.example.YTTrackerApplication)?.uiBundleManager
    val activeVersion = bundleManager?.state?.value?.activeUiVersion
    val cached = cachedScenes
    if (cached != null && cachedScenesBundleVersion == activeVersion) return cached
    val stream = bundleManager?.openAsset("aftertaste/scenes.json")
        ?: context.assets.open("aftertaste/scenes.json")
    val json = stream.bufferedReader().use { JSONArray(it.readText()) }
    val loaded = List(json.length()) { i ->
        val item = json.getJSONObject(i)
        val tags = item.getJSONArray("tags")
        Scene(
            item.getString("id"),
            item.getString("title"),
            item.getString("group"),
            List(tags.length()) { tags.getString(it).lowercase(Locale.ROOT) },
            item.getString("accent").toColorInt(),
        )
    }
    cachedScenes = loaded
    cachedScenesBundleVersion = activeVersion
    return loaded
}

private val keywords = mapOf(
    "golden_field" to "yellow|golden|sunrise|gold",
    "neon_rain" to "neon|lights|city",
    "sea_glass" to "ocean|waves?|sea",
    "blue_hour" to "night|midnight|raat",
    "lightning" to "thunder\\w*|storm|lightning",
    "rain_window" to "rain|baarish|tears",
    "apricot_lake" to "kesariya|orange|sunset",
    "terracotta_roofs" to "espresso|coffee|café",
    "star_pass" to "stars?|galaxy",
    "campfire" to "fire|flame",
    "moon_tide" to "moon|tide",
    "night_drive" to "drive|road",
    "tea_mist" to "mist|tea",
    "pine_echo" to "forest|pine",
).mapValues { Regex("\\b(${it.value})\\b", RegexOption.IGNORE_CASE) }

private val neutralScenes = setOf("ink", "vinyl", "amber_windows", "moon_tide")
private val related = mapOf(
    "synth-pop" to listOf("synthwave", "dance pop"),
    "film music" to listOf("filmi"),
    "pop" to listOf("dream pop", "folk pop", "dance pop", "soft pop"),
    "rock" to listOf("indie rock", "hard rock", "soft rock"),
    "rap" to listOf("hip-hop"),
    "podcast" to listOf("abstract", "quiet", "classics"),
    "bollywood" to listOf("filmi", "ghazal"),
)
private val moods = mapOf(
    "coldplay" to "hopeful",
    "the weeknd" to "night drive",
    "billie eilish" to "dream pop",
    "odesza" to "ethereal",
    "one direction" to "reflective",
    "kavita seth" to "peaceful",
    "sabrina carpenter" to "easygoing",
    "ac/dc" to "intense",
    "wake up sid" to "acoustic",
    "aashiqui 2" to "sad",
    "after hours" to "synthwave",
    "brahmāstra" to "filmi",
)

internal fun matchScene(
    scenes: List<Scene>,
    title: String,
    artist: String,
    album: String,
    genre: String,
    color: Int? = null,
): Scene? {
    if (scenes.isEmpty()) return null
    val style = genre.trim().lowercase(Locale.ROOT)
    val relatedTags = related[style]
    val hints = ArrayList<String>(2)
    for ((hintKey, moodTag) in moods) {
        if (artist.contains(hintKey, ignoreCase = true) || album.equals(hintKey, ignoreCase = true)) {
            hints.add(moodTag)
        }
    }
    val seed = "$artist|$title".lowercase(Locale.ROOT)
    val cR = if (color != null) (color shr 16) and 0xFF else 0
    val cG = if (color != null) (color shr 8) and 0xFF else 0
    val cB = if (color != null) color and 0xFF else 0
    return scenes.maxByOrNull { scene ->
        var score = if (keywords[scene.id]?.containsMatchIn(title) == true) 10.0 else 0.0
        if (style in scene.tags) score += 8.0
        else if (relatedTags != null && relatedTags.any { it in scene.tags }) score += 4.0
        if (hints.isNotEmpty()) {
            var hintMatches = 0
            for (hint in hints) {
                if (hint in scene.tags) hintMatches++
            }
            score += 3.0 * hintMatches
        }
        if (score == 0.0 && scene.id in neutralScenes) score += 2.0
        if (color != null) {
            val sR = (scene.accent shr 16) and 0xFF
            val sG = (scene.accent shr 8) and 0xFF
            val sB = scene.accent and 0xFF
            val difference = abs(cR - sR) + abs(cG - sG) + abs(cB - sB)
            score += 1.0 - difference / 765.0
        }
        // A repeatable tie break, independent of playlist order.
        score + (scene.id + seed).hashCode().toUInt().toDouble() / UInt.MAX_VALUE.toDouble() * 0.25
    }
}

private fun sampleAverageColor(path: String): Int? {
    sampledColorCache[path]?.let { return it }
    val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 32 })
        ?: return null
    return try {
        val count = bitmap.width * bitmap.height
        if (count <= 0) return null
        var red = 0L
        var green = 0L
        var blue = 0L
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val pixel = bitmap[x, y]
                red += (pixel shr 16) and 0xFF
                green += (pixel shr 8) and 0xFF
                blue += pixel and 0xFF
            }
        }
        val rgb = android.graphics.Color.rgb((red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
        sampledColorCache[path] = rgb
        rgb
    } finally {
        bitmap.recycle()
    }
}

@Stable
internal class SceneSelection(
    val catalog: List<Scene>,
    val scene: Scene?,
    val photo: Boolean,
    val cover: String?,
    val coverLoading: Boolean,
    val setPhoto: (Boolean) -> Unit,
    val choose: (Scene?) -> Unit,
)

internal val LocalScene = compositionLocalOf<SceneSelection?> { null }

@Composable
internal fun sceneAccent(): Color? {
    val accent = LocalScene.current?.scene?.accent?.let { Color(it) } ?: return null
    // Darken pastel scene colors against Daylight glass while retaining their hue.
    return if (WrappedTheme.colors.isDark) accent
    else androidx.compose.ui.graphics.lerp(accent, Color(0xFF102637), .52f)
}

@Composable
internal fun rememberScenes(track: TrackerUiState): SceneSelection {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("midnight", Context.MODE_PRIVATE) }
    val manager = (context as? com.example.YTTrackerApplication)?.uiBundleManager
    val version = manager?.state?.value?.activeUiVersion
    val catalog by produceState(cachedScenes?.takeIf { cachedScenesBundleVersion == version }.orEmpty(), version) {
        if (value.isEmpty()) {
            value = withContext(Dispatchers.IO) {
                try {
                    loadScenes(context)
                } catch (error: Exception) {
                    if (version == null || manager?.rollbackFailedBundle(version) != true) throw error
                    loadScenes(context)
                }
            }
        }
    }
    val key = remember(track.artist, track.trackTitle) { ArtworkResolver.getCacheKey(track.artist, track.trackTitle) }
    var photo by remember { mutableStateOf(prefs.getBoolean("photo", false)) }
    var overrideId by remember(key) { mutableStateOf(prefs.getString(key, null)) }
    val isPlaceholder = track.isPlaceholderTrack()
    val memoryCover = remember(track.artist, track.trackTitle, isPlaceholder) {
        if (isPlaceholder) null else ArtworkResolver.peekMemoryCache(track.artist, track.trackTitle)
    }
    val artState = key(key, track.artworkUrl, photo) {
        produceState(Triple(memoryCover, memoryCover?.let { sampledColorCache[it] }, !isPlaceholder && memoryCover == null)) {
            if (isPlaceholder) {
                value = Triple(null, null, false)
            } else {
                value = withContext(Dispatchers.IO) {
                    val path = ArtworkResolver.resolveArtwork(context, track.artist, track.trackTitle, track.artworkUrl)
                    val color = if (photo && path != null) sampleAverageColor(path) else null
                    Triple(path, color, false)
                }
            }
        }
    }.value
    return remember(catalog, key, track.album, track.currentGenre, photo, overrideId, artState) {
        val selected = catalog.find { it.id == overrideId }
            ?: matchScene(catalog, track.trackTitle, track.artist, track.album, track.currentGenre, artState.second)
        SceneSelection(
            catalog = catalog,
            scene = selected,
            photo = photo,
            cover = artState.first,
            coverLoading = artState.third,
            setPhoto = {
                photo = it
                prefs.edit { putBoolean("photo", it) }
            },
            choose = {
                overrideId = it?.id
                prefs.edit { putString(key, it?.id) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SceneControls() {
    val state = LocalScene.current ?: return
    var opened by remember { mutableStateOf(false) }
    val colors = WrappedTheme.colors
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "Today",
            modifier = Modifier.weight(1f),
            color = colors.textPrimary,
            style = MaterialTheme.typography.titleLarge,
        )
        if (state.photo) {
            state.scene?.let { activeScene ->
                TextButton(
                    onClick = { opened = true },
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(max = 180.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(activeScene.accent))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        activeScene.title,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        TextButton(
            onClick = { state.setPhoto(!state.photo) },
            modifier = Modifier.heightIn(min = 48.dp).frostedGlass(shape = CircleShape),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
        ) {
            Text(
                if (state.photo) "Cover" else "Photo",
                color = colors.primary,
                fontSize = 12.sp,
            )
        }
    }
    if (opened) {
        val grouped = remember(state.catalog) { state.catalog.groupBy { it.group } }
        LiquidBottomSheet(
            onDismissRequest = { opened = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Backgrounds", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = colors.textPrimary)
                TextButton(onClick = { state.choose(null); opened = false }) { Text("Use automatic") }
            }
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            LazyVerticalGrid(
                GridCells.Adaptive(68.dp),
                Modifier.fillMaxWidth().weight(1f, false),
                contentPadding = PaddingValues(start = 14.dp, top = 14.dp, end = 14.dp, bottom = 14.dp + navBottom),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                grouped.forEach { (group, scenes) ->
                    item(key = group, span = { GridItemSpan(maxLineSpan) }, contentType = { "group" }) {
                        Text(group, Modifier.padding(vertical = 5.dp), color = colors.textSecondary)
                    }
                    items(scenes, key = { it.id }, contentType = { "scene" }) { scene ->
                        val isChosen = scene == state.scene
                        Box(
                            Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(13.dp))
                                .semantics {
                                    selected = isChosen
                                    contentDescription = scene.title
                                }
                                .clickable { state.choose(scene); opened = false }
                        ) {
                            AsyncImage(scene.url, scene.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            if (isChosen) {
                                Text(
                                    "✓",
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .background(Color.Black.copy(alpha = .65f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 6.dp),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MidnightBanner(
    tab: TrackerTab,
    scroll: LazyListState,
    inset: Dp,
    hasPermissionBanner: Boolean = false,
) {
    val scenes = LocalScene.current ?: return
    val backdrop = LocalBackdrop.current
    val colors = WrappedTheme.colors
    val today = tab == TrackerTab.DAILY
    val base = colors.canvasBase
    val shade = Color(0xff091421)
    // In Cover mode, avoid flashing an unrelated landscape photo while artwork is still loading.
    val targetImage = when {
        today && !scenes.photo -> scenes.cover ?: if (scenes.coverLoading) null else scenes.scene?.url
        else -> scenes.scene?.url
    }
    LaunchedEffect(tab, targetImage, colors.isDark) {
        backdrop?.invalidate()
    }
    val gradientBrush = remember(colors.isDark, today, base) {
        val backing = if (colors.isDark) shade else base
        Brush.verticalGradient(
            0f to backing.copy(if (colors.isDark) .32f else .22f),
            .28f to backing.copy(if (today) (if (colors.isDark) .09f else .10f) else .64f),
            .44f to backing.copy(if (today && colors.isDark) .56f else .72f),
            .51f to backing.copy(if (colors.isDark) .68f else .76f),
            .79f to base.copy(.92f),
            1f to base,
        )
    }
    fun bannerOffset(height: Float, permissionHeight: Float): Float {
        val first = scroll.layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0f
        return when {
            first.index == 0 -> -first.offset.toFloat()
            hasPermissionBanner && first.index == 1 -> permissionHeight - first.offset
            else -> height
        }.coerceIn(0f, height)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(inset + if (today) 395.dp else 317.dp)
            .graphicsLayer {
                val offset = bannerOffset(size.height, 88.dp.toPx())
                translationY = -offset * .55f
                alpha = if (offset >= size.height) 0f else 1f
            }
            .drawWithContent {
                // Fade into the opaque canvas without compositing a translucent offscreen layer.
                val offset = bannerOffset(size.height, 88.dp.toPx())
                if (offset < size.height) {
                    drawContent()
                    if (offset > 0f) drawRect(base, alpha = offset / size.height)
                }
            }
    ) {
        Crossfade(targetImage, label = "Atmosphere") { image ->
            AsyncImage(
                model = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onSuccess = { backdrop?.invalidate() },
            )
        }
        Spacer(Modifier.fillMaxSize().background(gradientBrush))
    }
}

internal fun LazyListScope.todayFeedItems(
    feed: List<TodayTrackFeedItem>,
    liked: Set<String>,
    open: (UniqueTrackItem) -> Unit,
    like: (String, String, String?, Boolean) -> Unit,
) {
    item("today_header") { ProposalSectionHead("Today's tracks", "${feed.size} ${if (feed.size == 1) "track" else "tracks"}") }
    if (feed.isEmpty()) item("empty_today") {
        JournalEmptyState("No tracks yet today", "Songs you play in YouTube Music will appear here.")
    }
    items(feed.size, key = { "today:${feed[it].id}" }, contentType = { "today" }) { index ->
        val t = feed[index]
        val genreColor = GenreClassifier.getColorForGenre(t.genre)
        SlimTrackRow(
            t.title,
            t.artist,
            listeningDuration(t.durationSeconds),
            playLabel(t.playCount),
            artworkUrl = t.artworkUrl,
            artColor = genreColor,
            genreTag = t.genre.takeUnless { it.equals("Other", ignoreCase = true) },
            genreColor = genreColor,
            isLiked = GenreTags.trackKey(t.artist, t.title)?.let { it in liked } == true,
            onLikeChanged = { like(t.title, t.artist, t.artworkUrl, it) },
            onClick = {
                open(
                    UniqueTrackItem(
                        t.title,
                        t.artist,
                        t.album,
                        t.genre,
                        t.artworkUrl,
                        t.durationSeconds,
                        t.playCount,
                        t.timestamp,
                    )
                )
            },
        )
    }
}
