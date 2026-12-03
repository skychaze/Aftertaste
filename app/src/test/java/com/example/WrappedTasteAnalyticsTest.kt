package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.ArtistAggregateRow
import com.example.data.GenreAggregateRow
import com.example.ui.GenreAnalyticsData
import com.example.ui.GenreScope
import com.example.ui.GenreSliceData
import com.example.ui.GenreTrendDirection
import com.example.ui.UniqueTrackItem
import com.example.ui.WrappedTasteAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class WrappedTasteAnalyticsTest {

    @Test
    fun computesPeriodTrendsAccurately() {
        val current = listOf(
            GenreSliceData("Pop", 600L, 10, 60f, 3, Color.Magenta),
            GenreSliceData("Bollywood", 300L, 5, 30f, 2, Color.Yellow),
            GenreSliceData("Rock", 100L, 1, 10f, 1, Color.Blue),
        )
        val previous = listOf(
            GenreAggregateRow("Pop", 400L, 2), // 40% -> +20%
            GenreAggregateRow("Rock", 600L, 2), // 60% -> -50%
        )
        val trends = WrappedTasteAnalytics.computeTrends(current, previous)
        assertEquals(GenreTrendDirection.UP, trends["Pop"]?.direction)
        assertEquals(20, trends["Pop"]?.deltaPercent)
        assertEquals("↑ +20%", trends["Pop"]?.badgeText())
        assertEquals(GenreTrendDirection.NEW, trends["Bollywood"]?.direction)
        assertEquals("NEW", trends["Bollywood"]?.badgeText())
        assertEquals(GenreTrendDirection.DOWN, trends["Rock"]?.direction)
        assertEquals(50, trends["Rock"]?.deltaPercent)
    }

    @Test
    fun computesDaypartsAndPersona() {
        val lateNightCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 15)
        }
        val morningCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
        }
        val genres = listOf(
            GenreSliceData("R&B / Soul", 1800L, 30, 75f, 4, Color.Red),
            GenreSliceData("Pop", 600L, 10, 25f, 2, Color.Magenta),
        )
        val profile = WrappedTasteAnalytics.computeProfile(
            genreData = GenreAnalyticsData(
                scope = GenreScope.MONTH,
                genres = genres,
                totalSeconds = 2400L,
                dominantGenre = "R&B / Soul",
                dominantGenrePercentage = 75f,
                totalTracksTracked = 6,
            ),
            topTracks = listOf(
                UniqueTrackItem("Blinding Lights", "The Weeknd", null, "R&B / Soul", null, 600L, 2, 1L)
            ),
            topArtists = listOf(ArtistAggregateRow("The Weeknd", 1800L, 5, 3)),
            sessionTimestampsAndDurations = listOf(
                lateNightCal.timeInMillis to 1800L,
                morningCal.timeInMillis to 600L,
            ),
        )
        assertEquals("Late Night", profile.peakDaypartLabel)
        assertNotNull(profile.persona)
        assertEquals("The Midnight Purist", profile.persona?.title)
        assertTrue(profile.diversityScore in 1..100)
    }
}
