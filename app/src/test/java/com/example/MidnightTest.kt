package com.example

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.example.tracker.PlaybackControls
import com.example.tracker.TrackerUiState
import com.example.ui.*
import com.example.ui.components.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.WrappedTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h700dp")
class MidnightTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun offlineSceneCatalogAndMatching() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val entries = loadScenes(app)
        assertEquals(36, entries.distinctBy { it.id }.size)
        entries.forEach { scene ->
            app.assets.open("aftertaste/scenes/${scene.id}.webp").use { assertTrue(it.available() > 0) }
        }
        fun match(title: String, genre: String = "") = matchScene(entries, title, "", "", genre)?.id
        assertEquals("sea_glass", match("Ocean Eyes"))
        assertEquals("neon_rain", match("Blinding Lights"))
        assertEquals("lightning", match("Unknown", "Hard rock"))
        assertEquals("terracotta_roofs", match("Espresso"))
        assertNotNull(match(""))
        assertEquals(match("Unknown"), match("Unknown"))
    }

    private val tracks = List(100) {
        UniqueTrackItem("Recording $it", "Artist", null, "Rock", null, 60L, 1, it.toLong())
    }

    @Test
    fun todayAndLikedSongsScrollIndependently() {
        val feed = List(100) {
            TodayTrackFeedItem(it.toLong(), "Today $it", "Artist", null, "Pop", durationSeconds = 120, timestamp = 1)
        }
        val likes = List(100) {
            com.example.data.LikedTrackEntity("key$it", "Like $it", "Artist", null, 1)
        }
        rule.setContent {
            MyApplicationTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("feed")) {
                    todayFeedItems(feed, emptySet(), {}) { _, _, _, _ -> }
                    item { LikedMusicSection(likes) {} }
                }
            }
        }
        val page = rule.onNodeWithTag("feed")
        page.performScrollToIndex(100)
        rule.onNodeWithText("Today 99").assertIsDisplayed()
        page.performScrollToIndex(0)
        rule.onNodeWithText("Today 0").assertIsDisplayed()
        page.performScrollToIndex(101)
        rule.onNodeWithText("View all 100 liked songs").performScrollTo().performClick()
        val sheet = rule.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog()))
        sheet.performScrollToIndex(100)
        rule.onNodeWithText("Like 99").assertIsDisplayed()
        sheet.performScrollToIndex(0)
        rule.onAllNodesWithText("Like 0").onLast().assertIsDisplayed()
    }

    @Test
    fun historyScrollsThroughEveryRowAndBack() {
        rule.setContent {
            MyApplicationTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("history")) {
                    historyTrackItems(AnalyticsUiState(historyTracks = tracks, historyTrackLimit = 100), {}, {})
                }
            }
        }
        repeat(2) {
            rule.onNodeWithTag("history").performScrollToIndex(49)
            rule.onNodeWithText("Recording 99").assertIsDisplayed()
            rule.onNodeWithTag("history").performScrollToIndex(0)
            rule.onNodeWithText("Recording 0").assertIsDisplayed()
        }
    }

    @Test
    fun genreDrilldownHasItsOwnScrollAndRestoresPage() {
        rule.setContent {
            var selected by remember { mutableStateOf<String?>("Rock") }
            MyApplicationTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("genres")) {
                    item {
                        GenrePieChartCard(
                            GenreAnalyticsData(
                                genres = listOf(
                                    GenreSliceData("Rock", 400L, 6, 66.7f, 60, Color.Blue),
                                    GenreSliceData("Pop", 200L, 4, 33.3f, 40, Color.Cyan),
                                ),
                                totalSeconds = 600,
                            ),
                            selectedGenre = selected,
                            selectedGenreTracks = tracks,
                            onGenreSelected = { selected = it },
                            onScopeSelected = {},
                        )
                    }
                }
            }
        }
        val songs = rule.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("genre_unique_tracks_card")))
        repeat(2) {
            songs.performScrollToIndex(99)
            rule.onNodeWithText("Recording 99").assertIsDisplayed()
            songs.performScrollToIndex(0)
            rule.onNodeWithText("Recording 0").assertIsDisplayed()
        }
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithTag("genre_unique_tracks_card").assertDoesNotExist()
        rule.onNodeWithTag("genres").performTouchInput { swipeUp() }
        rule.onNodeWithText("Explore all 2 genres").assertIsDisplayed()
        rule.onNodeWithTag("genres").performTouchInput { swipeDown() }
        rule.onNodeWithText("Your taste").assertIsDisplayed()
    }

    @Test
    fun photoModePersistsAcrossTracksAndScenePickerOverrides() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        app.getSharedPreferences("midnight", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val track = mutableStateOf(TrackerUiState(trackTitle = "Ocean Eyes", artist = "Billie Eilish", currentGenre = "Pop"))
        val generation = mutableIntStateOf(0)
        rule.setContent {
            MyApplicationTheme {
                key(generation.intValue) {
                    val scenes = rememberScenes(track.value)
                    CompositionLocalProvider(LocalScene provides scenes) {
                        SceneControls()
                    }
                }
            }
        }
        rule.waitUntil(5_000L) {
            rule.onAllNodesWithText("Photo").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Photo").performClick()
        rule.onNodeWithText("Cover").assertIsDisplayed()
        rule.waitUntil(5_000L) {
            rule.onAllNodesWithText("Sea glass").fetchSemanticsNodes().isNotEmpty()
        }
        // Switch track: Photo mode stays active and scene automatically updates
        rule.runOnIdle {
            track.value = TrackerUiState(trackTitle = "Blinding Lights", artist = "The Weeknd", currentGenre = "Synth-pop")
        }
        rule.onNodeWithText("Cover").assertIsDisplayed()
        rule.waitUntil(5_000L) {
            rule.onAllNodesWithText("Neon rain").fetchSemanticsNodes().isNotEmpty()
        }
        // Open scene picker by tapping scene name (no arrow / no "Why this scene?")
        rule.onNodeWithText("Neon rain").performClick()
        rule.onNodeWithText("Backgrounds").assertIsDisplayed()
        rule.onNodeWithText("Use automatic").assertIsDisplayed()
        val last = loadScenes(app).last()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(41)
        rule.onNodeWithContentDescription(last.title).performClick()
        rule.onNodeWithText(last.title).assertIsDisplayed()
        rule.runOnIdle { generation.intValue++ }
        rule.onNodeWithText("Cover").assertIsDisplayed()
        rule.onNodeWithText(last.title).performClick()
        rule.onNodeWithText("Use automatic").performClick()
        rule.onNodeWithText("Neon rain").assertIsDisplayed()
        rule.onNodeWithText("Cover").performClick()
        rule.runOnIdle { generation.intValue++ }
        rule.onNodeWithText("Photo").assertIsDisplayed()
        rule.onNodeWithText("Neon rain").assertDoesNotExist()
    }

    @Test
    fun wrappedStorySupportsSwipeNavigationAndDismiss() {
        var dismissed = false
        val genres = listOf(
            GenreSliceData("Pop", 600L, 10, 60f, 5, Color.Cyan),
            GenreSliceData("Rock", 400L, 6, 40f, 3, Color.Blue),
        )
        val data = GenreAnalyticsData(scope = GenreScope.MONTH, genres = genres, totalSeconds = 1000L, totalTracksTracked = 8)
        val profile = WrappedTasteAnalytics.computeProfile(data, tracks.take(3), emptyList(), sessionTimestampsAndDurations = listOf(1L to 1000L))
        rule.setContent {
            MyApplicationTheme {
                WrappedStoryModal(
                    genreData = data,
                    profile = profile,
                    topTracks = tracks.take(3),
                    topArtists = emptyList(),
                    periodSubtitle = "Last 30 days",
                    onDismiss = { dismissed = true },
                )
            }
        }
        rule.onNodeWithTag("wrapped_story_modal").assertIsDisplayed()
        rule.onNodeWithText("Your listening time").assertIsDisplayed()
        val pager = rule.onNodeWithTag("wrapped_story_modal")
        val chapters = listOf("TOP GENRE", "GENRES", "TIME OF DAY", "ON REPEAT", "AFTERTASTE")
        chapters.forEach { heading ->
            pager.performTouchInput { swipeLeft() }
            rule.onNodeWithText(heading).assertIsDisplayed()
        }
        repeat(chapters.size) { pager.performTouchInput { swipeRight() } }
        rule.onNodeWithText("Your listening time").assertIsDisplayed()
        rule.onNodeWithContentDescription("Close recap").performClick()
        rule.runOnIdle { assertTrue(dismissed) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [36], qualifiers = RobolectricDeviceQualifiers.Pixel8)
    fun midnightFullChromeScreenshots() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val catalog = loadScenes(app)
        val neonScene = catalog.first { it.id == "neon_rain" }
        val state = AnalyticsUiState(
            trackerState = TrackerUiState(
                isActivelyPlaying = true,
                trackTitle = "Blinding Lights",
                artist = "The Weeknd",
                currentGenre = "Synth-pop",
                trackPositionMs = 52_000L,
                trackDurationMs = 200_000L,
                todayTotalSeconds = 2_538L,
                dailyGoalMinutes = 60,
                playbackControls = PlaybackControls(true, true, true, canSeek = true, canRepeat = true),
            ),
            todayTrackFeed = listOf(
                TodayTrackFeedItem(1L, "Blinding Lights", "The Weeknd", null, "Synth-pop", durationSeconds = 404L, timestamp = 1L, playCount = 2),
                TodayTrackFeedItem(2L, "Ocean Eyes", "Billie Eilish", null, "Pop", durationSeconds = 197L, timestamp = 2L, playCount = 1),
            ),
        )
        val syncLoader = coil.ImageLoader.Builder(app)
            .dispatcher(kotlinx.coroutines.Dispatchers.Main.immediate)
            .build()
        val previousLoader = coil.Coil.imageLoader(app)
        coil.Coil.setImageLoader(syncLoader)
        try {
            cacheTransparentArtwork("The Weeknd", "Blinding Lights")
            cacheTransparentArtwork("Billie Eilish", "Ocean Eyes")
            val darkState = mutableStateOf(true)
            rule.setContent {
                val isDark = darkState.value
                MyApplicationTheme(darkTheme = isDark) {
                    val colors = WrappedTheme.colors
                    val scroll = rememberLazyListState()
                    val layer = rememberGraphicsLayer()
                    val backdrop = remember(layer, scroll) { Backdrop(layer, scroll) }
                    val selection = remember(neonScene) {
                        SceneSelection(catalog, neonScene, photo = true, cover = null, coverLoading = false, setPhoto = {}, choose = {})
                    }
                    CompositionLocalProvider(LocalScene provides selection, LocalBackdrop provides backdrop) {
                        Box(Modifier.fillMaxSize().background(colors.canvasBase)) {
                            Box(Modifier.fillMaxSize().capture(backdrop)) {
                                MidnightBanner(TrackerTab.DAILY, scroll, 0.dp)
                                LazyColumn(
                                    state = scroll,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 168.dp, bottom = 94.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    item {
                                        DailyListeningView(
                                            state = state,
                                            showFeed = false,
                                            onSetDailyGoal = {},
                                            onOpenYtMusic = {},
                                        )
                                    }
                                    todayFeedItems(state.todayTrackFeed, emptySet(), {}) { _, _, _, _ -> }
                                }
                            }
                            GlassPill(backdrop, Modifier.padding(top = 12.dp, start = 12.dp, end = 12.dp).fillMaxWidth().height(50.dp)) {
                                Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RecordMark(Modifier.size(22.dp), colors.textPrimary)
                                    Text("AfterTaste", Modifier.weight(1f).padding(start = 6.dp), color = colors.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                    IconButton(onClick = {}) {
                                        Icon(if (isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode, null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                                    }
                                    IconButton(onClick = {}) {
                                        Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                            Box(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                                MidnightNavigation(TrackerTab.DAILY, backdrop) {}
                            }
                        }
                    }
                }
            }
            rule.onRoot().captureRoboImage(filePath = "src/test/screenshots/midnight-today.png")
            rule.runOnIdle { darkState.value = false }
            rule.onRoot().captureRoboImage(filePath = "src/test/screenshots/midnight-today-light.png")
        } finally {
            coil.Coil.setImageLoader(previousLoader)
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [36], qualifiers = RobolectricDeviceQualifiers.Pixel8)
    fun midnightHistoryAndWrappedScreenshots() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
        val catalog = loadScenes(app)
        val apricot = catalog.first { it.id == "apricot_lake" }
        val demoTracks = listOf(
            UniqueTrackItem("Blinding Lights", "The Weeknd", "After Hours", "Synth-pop", null, 404L, 4, 4L),
            UniqueTrackItem("Ocean Eyes", "Billie Eilish", "Don't Smile at Me", "Pop", null, 312L, 3, 3L),
            UniqueTrackItem("Kesariya", "Arijit Singh", "Brahmāstra", "Bollywood", null, 268L, 2, 2L),
            UniqueTrackItem("Yellow", "Coldplay", "Parachutes", "Rock", null, 245L, 2, 1L),
        )
        val syncLoader = coil.ImageLoader.Builder(app)
            .dispatcher(kotlinx.coroutines.Dispatchers.Main.immediate)
            .build()
        val previousLoader = coil.Coil.imageLoader(app)
        coil.Coil.setImageLoader(syncLoader)
        try {
            listOf(
                Triple("The Weeknd", "Blinding Lights", "neon_rain"),
                Triple("Billie Eilish", "Ocean Eyes", "sea_glass"),
                Triple("Arijit Singh", "Kesariya", "apricot_lake"),
                Triple("Coldplay", "Yellow", "golden_field"),
            ).forEach { (artist, title, sceneId) ->
                app.assets.open("aftertaste/scenes/$sceneId.webp").use { stream ->
                    val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                    val bmp = android.graphics.BitmapFactory.decodeStream(stream, null, opts)
                    if (bmp != null) {
                        try {
                            com.example.tracker.ArtworkResolver.saveBitmapToCache(app, artist, title, bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }
                }
            }
            val historyState = AnalyticsUiState(
                selectedTab = TrackerTab.HISTORY,
                past7Days = listOf(
                    DayChartItem("2026-09-10", "Thu", 10, 360L, 6, false),
                    DayChartItem("2026-09-11", "Fri", 11, 540L, 9, false),
                    DayChartItem("2026-09-12", "Sat", 12, 720L, 12, true),
                ),
                weekAverageMinutes = 9,
                previousPeriodSeconds = 1100L,
                historyTracks = demoTracks,
            )
            val genreData = GenreAnalyticsData(
                scope = GenreScope.MONTH,
                genres = listOf(
                    GenreSliceData("Synth-pop", 404L, 6, 33f, 1, Color(0xFF8DDEFC)),
                    GenreSliceData("Pop", 312L, 5, 25f, 1, Color(0xFF9D4EDD)),
                    GenreSliceData("Bollywood", 268L, 4, 22f, 1, Color(0xFFF5BD82)),
                    GenreSliceData("Rock", 245L, 4, 20f, 1, Color(0xFFFF4D6D)),
                ),
                totalSeconds = 1229L,
                totalTracksTracked = 4,
            )
            val profile = WrappedTasteAnalytics.computeProfile(genreData, demoTracks, emptyList())
            val showWrapped = mutableStateOf(false)
            rule.setContent {
                MyApplicationTheme(darkTheme = true) {
                    val colors = WrappedTheme.colors
                    val scroll = rememberLazyListState()
                    val layer = rememberGraphicsLayer()
                    val backdrop = remember(layer, scroll) { Backdrop(layer, scroll) }
                    val selection = remember(apricot) {
                        SceneSelection(catalog, apricot, photo = true, cover = null, coverLoading = false, setPhoto = {}, choose = {})
                    }
                    CompositionLocalProvider(LocalScene provides selection, LocalBackdrop provides backdrop) {
                        if (showWrapped.value) {
                            WrappedStoryModal(
                                genreData = genreData,
                                profile = profile,
                                topTracks = demoTracks,
                                topArtists = emptyList(),
                                periodSubtitle = "Last 30 days",
                                onDismiss = {},
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(colors.canvasBase)) {
                                Box(Modifier.fillMaxSize().capture(backdrop)) {
                                    MidnightBanner(TrackerTab.HISTORY, scroll, 0.dp)
                                    LazyColumn(
                                        state = scroll,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 84.dp, bottom = 94.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        item {
                                            HistoryHeader(historyState, {}, {}, {}, {})
                                        }
                                        historyTrackItems(historyState, {}, {})
                                    }
                                }
                                GlassPill(backdrop, Modifier.padding(top = 12.dp, start = 12.dp, end = 12.dp).fillMaxWidth().height(50.dp)) {
                                    Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RecordMark(Modifier.size(22.dp), colors.textPrimary)
                                        Text("AfterTaste", Modifier.weight(1f).padding(start = 6.dp), color = colors.textPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                                    }
                                }
                                Box(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                                    MidnightNavigation(TrackerTab.HISTORY, backdrop) {}
                                }
                            }
                        }
                    }
                }
            }
            rule.waitForIdle()
            rule.onRoot().captureRoboImage(filePath = "src/test/screenshots/midnight-history.png")
            rule.runOnIdle { showWrapped.value = true }
            rule.waitForIdle()
            rule.onRoot().captureRoboImage(filePath = "src/test/screenshots/midnight-wrapped.png")
        } finally {
            coil.Coil.setImageLoader(previousLoader)
            com.example.tracker.ArtworkResolver.clearCache(app)
        }
    }
}
