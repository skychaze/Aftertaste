package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.ui.GenreAnalyticsData
import com.example.ui.GenreSliceData
import com.example.ui.components.GenrePieChartCard
import com.example.ui.theme.MyApplicationTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import androidx.compose.ui.test.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = RobolectricDeviceQualifiers.Pixel8)
class GenreSelectionTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `removed genre does not show another genres track panel`() {
        val genres = mutableStateOf(
            listOf(
                GenreSliceData("Pop", 600L, 10, 50f, 1, Color.Blue),
                GenreSliceData("Rock", 600L, 10, 50f, 1, Color.Red)
            )
        )
        composeTestRule.setContent {
            MyApplicationTheme {
                GenrePieChartCard(
                    genreData = GenreAnalyticsData(
                        genres = genres.value,
                        totalSeconds = genres.value.sumOf { it.totalSeconds }
                    ),
                    selectedGenre = "Rock",
                    onScopeSelected = {}
                )
            }
        }
        composeTestRule.onNodeWithText("Rock Tracks").assertIsDisplayed()
        composeTestRule.onNodeWithText("Listening breakdown").assertExists()
        composeTestRule.onNodeWithTag("genre_unique_tracks_card").assertIsDisplayed()

        composeTestRule.runOnIdle { genres.value = genres.value.filter { it.genreName != "Rock" } }
        composeTestRule.onNodeWithText("Rock Tracks").assertDoesNotExist()
        composeTestRule.onNodeWithText("Pop Tracks").assertDoesNotExist()
        composeTestRule.onNodeWithText("1 month").performClick()
        composeTestRule.onNodeWithText("3 months").assertIsDisplayed()
        composeTestRule.onNodeWithText("6 months").assertIsDisplayed()
        composeTestRule.onNodeWithText("All time").assertIsDisplayed()
    }
}
