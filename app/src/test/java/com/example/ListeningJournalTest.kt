package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.PlaybackSessionEntity
import com.example.ui.AnalyticsUiState
import com.example.ui.DayChartItem
import com.example.ui.components.JournalTimeline
import com.example.ui.components.ListeningCalendar
import com.example.ui.components.WeeklyAnalyticsView
import com.example.ui.dayJournal
import com.example.ui.listeningMonth
import com.example.ui.theme.MyApplicationTheme
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class ListeningJournalTest {
    @get:Rule val compose = createComposeRule()
    private val date = "2024-02-29"
    private val utc = TimeZone.getTimeZone("UTC")
    private val totals = mapOf("2024-02-01" to 300L, "2024-02-28" to 120L, date to 300L)
    private fun session(id: Long, hour: Int) = PlaybackSessionEntity(
        id = id, date = date, year = 2024, month = 2, startTime = 1709164800000L + hour * 3600000L,
        durationSeconds = 60, title = "Track $id", artist = "Artist", playCount = 2,
    )

    @Test
    fun calendarHandlesGapsTiesAndLeapYears() {
        val month = listeningMonth(2024, 2, totals)
        assertEquals(29, month.days.size)
        assertEquals(3, month.mondayOffset)
        assertEquals(2, month.longestRun)
        assertEquals("2024-02-01", month.peak?.date)
        val empty = listeningMonth(2025, 2, totals)
        assertEquals(28, empty.days.size)
        assertNull(empty.peak)
        assertEquals(0, empty.longestRun)
        assertEquals(0, listeningMonth(2024, 1, totals).mondayOffset)
    }

    @Test
    fun overnightPlayKeepsOnlyTheDaysContribution() {
        val overnight = session(1, 0).copy(
            date = "2024-02-28", startTime = 1709164770000L,
            dailyDurations = """{"2024-02-28":30,"2024-02-29":30}""",
        )
        val rows = dayJournal(date, listOf(overnight, session(2, 6).copy(durationSeconds = 4)), utc)
        assertEquals(30L, rows.single().song.totalSeconds)
        assertNull(rows.single().hour)
        assertEquals("Continued", rows.single().startLabel)
        assertEquals(0, dayJournal("2024-03-01", listOf(overnight), utc).size)
    }

    @Test
    fun calendarOpensTheChosenDate() {
        var opened: String? = null
        compose.setContent {
            MyApplicationTheme { ListeningCalendar(2024, 2, totals) { opened = it } }
        }
        compose.onNodeWithContentDescription(date, substring = true).performClick()
        compose.runOnIdle { assertEquals(date, opened) }
        compose.onNodeWithText("Busiest day", substring = true).performClick()
        compose.runOnIdle { assertEquals("2024-02-01", opened) }
    }

    @Test
    fun hourFilterCanBeClearedAndSongsOpen() {
        val entries = dayJournal(date, listOf(session(2, 15), session(1, 8)), utc)
        var opened: String? = null
        compose.setContent {
            MyApplicationTheme { Column { JournalTimeline(entries) { opened = it.title } } }
        }
        compose.onNodeWithText("08:00 · 1").performClick()
        compose.onNodeWithText("Track 2").assertDoesNotExist()
        compose.onNodeWithText("Track 1").performClick()
        compose.runOnIdle { assertEquals("Track 1", opened) }
        compose.onNodeWithText("All").performClick()
        compose.onNodeWithText("Track 2").assertExists()
    }

    @Test
    fun comparisonUsesCurrentRangeTotal() {
        val state = AnalyticsUiState(
            past7Days = listOf(DayChartItem(date, "Thu", 29, 3600, 60, true)),
            previousPeriodSeconds = 1800,
        )
        compose.setContent { MyApplicationTheme { WeeklyAnalyticsView(state) } }
        compose.onNodeWithText("more than the previous 7 days", substring = true).assertExists()
    }
}
