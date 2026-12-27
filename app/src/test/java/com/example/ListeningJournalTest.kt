package com.example

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.DailyStatEntity
import com.example.data.PlaybackSessionEntity
import com.example.ui.AnalyticsUiState
import com.example.ui.DayChartItem
import com.example.ui.components.DayJournalSheet
import com.example.ui.components.HistoryHeader
import com.example.ui.components.JournalTimeline
import com.example.ui.components.ListeningCalendar
import com.example.ui.components.WeeklyAnalyticsView
import com.example.ui.dayJournal
import com.example.ui.journalQueryStart
import com.example.ui.listeningMonth
import com.example.ui.previousListeningSeconds
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.WrappedTheme
import com.github.takahirom.roborazzi.captureRoboImage
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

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
    fun storedOvernightContributionSurvivesTravel() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val dao = database.musicTrackerDao()
            // Recorded around midnight in Japan. Both timestamps are on Feb 28 in UTC.
            val midnight = 1709164800000L - 9 * 3600000L
            dao.insertSession(session(1, 0).copy(
                date = "2024-02-28", startTime = midnight - 30000, endTime = midnight + 30000,
                dailyDurations = """{"2024-02-28":30,"2024-02-29":30}""",
            ))
            val rows = dao.getSessionsOverlappingRange(date, date, journalQueryStart(date)).first()
            val entry = dayJournal(date, rows, utc).single()
            assertNull(entry.hour)
            assertEquals(30L, entry.song.totalSeconds)
            assertEquals(60L, dao.getAllSessionsSync().single().durationSeconds)
        } finally {
            database.close()
        }
    }

    @Test
    fun zeroSecondRowsDoNotCreateComparisons() {
        val old = DailyStatEntity("2024-02-28", 2024, 2, 28, 4, sessionCount = 1)
        val current = old.copy(date = date, day = 29, totalPlayTimeSeconds = 300)
        assertNull(previousListeningSeconds(listOf(old, current), date))
        assertEquals(120L, previousListeningSeconds(listOf(old.copy(totalPlayTimeSeconds = 120), current), date))
    }

    @Test
    fun dayWithNoSessionDetailsCanBeDismissed() {
        var closed = false
        compose.setContent {
            MyApplicationTheme {
                DayJournalSheet(date, emptyList(), { closed = true }) {}
            }
        }
        compose.onNodeWithText("Only the daily total is available for this date.").assertExists()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { assertEquals(true, closed) }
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
    fun rediscoveryOnlyOffersPastListeningDaysBeyondThePeak() {
        var opened: String? = null
        compose.setContent {
            MyApplicationTheme { ListeningCalendar(2024, 2, totals, date) { opened = it } }
        }
        compose.onNodeWithText("Rediscover a random day").performClick()
        compose.runOnIdle { assertEquals("2024-02-28", opened) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun calendarScreenshot() {
        val month = (1..29).associate {
            "2024-02-" + it.toString().padStart(2, '0') to (it * 83L % 19) * 244
        }
        compose.setContent {
            MyApplicationTheme(darkTheme = false) {
                Column(Modifier.background(WrappedTheme.colors.canvasBase).padding(20.dp)) {
                    ListeningCalendar(2024, 2, month, date) {}
                }
            }
        }
        compose.onRoot().captureRoboImage(filePath = "src/test/screenshots/calendar.png")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun timelineScreenshot() {
        val sessions = listOf(session(3, 20), session(2, 20), session(1, 8))
        sessions.forEach { cacheTransparentArtwork("Artist", requireNotNull(it.title)) }
        val entries = dayJournal(date, sessions, utc)
        compose.setContent {
            MyApplicationTheme {
                Column(Modifier.background(WrappedTheme.colors.canvasBase).padding(16.dp)) {
                    JournalTimeline(entries) {}
                }
            }
        }
        compose.onRoot().captureRoboImage(filePath = "src/test/screenshots/timeline.png")
    }

    @Test
    fun historyOnlyOffersTimelineForDaysWithListening() {
        val seconds = androidx.compose.runtime.mutableLongStateOf(0L)
        var opened: String? = null
        compose.setContent {
            MyApplicationTheme {
                HistoryHeader(
                    AnalyticsUiState(
                        selectedHistoryDate = date,
                        past7Days = listOf(DayChartItem(date, "Thu", 29, seconds.longValue, 0, true)),
                    ),
                    {}, {}, {}, {}, onOpenDay = { opened = it },
                )
            }
        }
        compose.onNodeWithText("Timeline").assertDoesNotExist()
        compose.runOnIdle { seconds.longValue = 15L }
        compose.onNodeWithText("Timeline").performClick()
        compose.runOnIdle { assertEquals(date, opened) }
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
