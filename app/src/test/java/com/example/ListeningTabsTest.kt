package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.ListeningTabs
import com.example.ui.TrackerTab
import com.example.ui.tabAt
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ListeningTabsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun boundariesClampAndMirror() {
        assertEquals(TrackerTab.DAILY, tabAt(-10f, 400, false))
        assertEquals(TrackerTab.HISTORY, tabAt(100f, 400, false))
        assertEquals(TrackerTab.INSIGHTS, tabAt(100f, 400, true))
        assertEquals(TrackerTab.DAILY, tabAt(422f, 400, true))
    }

    @Test
    fun dragVisitsConsecutiveTabsAndReversesWithoutLifting() {
        val selected = mutableStateOf(TrackerTab.DAILY)
        val visited = mutableListOf<TrackerTab>()
        compose.setContent {
            ListeningTabs(selected.value) {
                selected.value = it
                visited.add(it)
            }
        }
        val today = compose.onNodeWithText("Today")
        today.performClick()
        today.performTouchInput {
            down(center)
            for (step in 1..8) moveTo(center + Offset(width * step / 8f, 0f))
        }
        compose.onNodeWithText("History").assertIsSelected()
        today.performTouchInput {
            moveTo(center + Offset(width * 2f, 0f))
            moveTo(center + Offset(width * 3f, 0f))
            moveTo(center + Offset(width * 2f, 0f))
            up()
        }
        compose.onNodeWithText("Insights").assertIsSelected()
        assertEquals(
            listOf(TrackerTab.HISTORY, TrackerTab.INSIGHTS, TrackerTab.GENRES, TrackerTab.INSIGHTS),
            visited,
        )
        today.performClick().assertIsSelected()
    }

    @Test
    fun shortDragDoesNotReselectAndRtlDragClampsAtTheEdge() {
        val selected = mutableStateOf(TrackerTab.DAILY)
        val visited = mutableListOf<TrackerTab>()
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MyApplicationTheme(darkTheme = false) {
                    ListeningTabs(selected.value) {
                        selected.value = it
                        visited.add(it)
                    }
                }
            }
        }
        val today = compose.onNodeWithText("Today")
        today.performClick()
        today.performTouchInput {
            down(center)
            moveTo(center - Offset(width * 0.35f, 0f))
            up()
        }
        compose.runOnIdle { assertEquals(emptyList<TrackerTab>(), visited) }
        today.performTouchInput {
            down(center)
            moveTo(center - Offset(width.toFloat(), 0f))
            moveTo(center - Offset(width * 4f, 0f))
            up()
        }
        compose.onNodeWithText("Genres").assertIsSelected()
        assertEquals(listOf(TrackerTab.HISTORY, TrackerTab.GENRES), visited)
    }
}
