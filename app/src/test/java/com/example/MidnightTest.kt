package com.example

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.example.ui.*
import com.example.ui.components.*
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h700dp")
class MidnightTest {
    @get:Rule val rule = createComposeRule()

    @Test fun offlineSceneCatalogAndMatching() {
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
        assertNotNull(match(""))
        assertEquals(match("Unknown"), match("Unknown"))
    }

    private val tracks = List(100) {
        UniqueTrackItem("Recording $it", "Artist", null, "Rock", null, 60L, 1, it.toLong())
    }

    @Test fun historyScrollsThroughEveryRowAndBack() {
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

    @Test fun genreDrilldownHasItsOwnScrollAndRestoresPage() {
        rule.setContent {
            var selected by remember { mutableStateOf<String?>("Rock") }
            MyApplicationTheme {
                LazyColumn(Modifier.fillMaxSize().testTag("genres")) {
                    item {
                        GenrePieChartCard(
                            GenreAnalyticsData(genres = listOf(GenreSliceData("Rock", 600L, 10, 100f, 100, Color.Blue)), totalSeconds = 600),
                            selectedGenre = selected, selectedGenreTracks = tracks, onGenreSelected = { selected = it },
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
        rule.onNodeWithText("Explore all 1 genres").assertIsDisplayed()
        rule.onNodeWithTag("genres").performTouchInput { swipeDown() }
        rule.onNodeWithText("Your taste").assertIsDisplayed()
    }
}
