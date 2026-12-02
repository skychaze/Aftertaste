package com.example

import com.example.data.ArtistAggregateRow
import com.example.data.GenreAggregateRow
import com.example.data.PlaybackSessionEntity
import com.example.data.TrackAggregateRow
import com.example.ui.DateBounds
import com.example.ui.GenrePeriodAdjustments
import com.example.ui.ScopedGenreSession
import com.example.ui.UniqueTrackItem
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenrePeriodAdjustmentsTest {
    private val bounds = DateBounds("2026-09-01", "2026-09-30")

    @Test
    fun `short incoming boundary contribution remains in genre totals and tracks`() {
        val session = PlaybackSessionEntity(
            date = "2026-08-31",
            year = 2026,
            month = 8,
            startTime = 0L,
            durationSeconds = 10L,
            title = "Short split",
            artist = "Artist",
            genre = "Pop",
            playCount = 1,
            dailyDurations = "{\"2026-08-31\":6,\"2026-09-01\":4}"
        )
        val scoped = ScopedGenreSession(session, "Pop", seconds = 4L)
        val key = GenrePeriodAdjustments.trackKey("Pop", session.title, session.artist)

        val genres = GenrePeriodAdjustments.adjustGenreAggregates(
            baseRows = emptyList(),
            sessions = listOf(scoped),
            bounds = bounds,
            baseTracks = mapOf(key to null)
        )
        val tracks = GenrePeriodAdjustments.adjustGenreTracks(
            baseRows = emptyList(),
            sessions = listOf(scoped),
            genre = "Pop",
            bounds = bounds,
            baseTracks = mapOf(key to null)
        )

        assertEquals(4L, genres.single().totalSeconds)
        assertEquals(1, genres.single().trackCount)
        assertEquals(4L, tracks.single().totalSeconds)
        assertEquals(1, tracks.single().playCount)
    }

    @Test
    fun `outgoing boundary-only track is removed from genre track count`() {
        val boundary = session("Outgoing", "Jazz", "2026-09-30", 10L)
        val key = GenrePeriodAdjustments.trackKey("Jazz", boundary.title, boundary.artist)
        val baseTrack = track("Outgoing", "Jazz", 10L)

        val genres = GenrePeriodAdjustments.adjustGenreAggregates(
            baseRows = listOf(GenreAggregateRow("Jazz", 30L, 2)),
            sessions = listOf(ScopedGenreSession(boundary, "Jazz", seconds = 0L)),
            bounds = bounds,
            baseTracks = mapOf(key to baseTrack)
        )

        assertEquals(20L, genres.single().totalSeconds)
        assertEquals(1, genres.single().trackCount)
    }

    @Test
    fun `top track query includes a replacement for outgoing boundary candidates`() {
        val boundary = session("Song 99", "Rock", "2026-09-30", 1_901L)
        val scoped = listOf(ScopedGenreSession(boundary, "Rock", seconds = 0L))
        val baseRows = (0..100).map { index -> track("Song $index", "Rock", 2_000L - index) }
        val key = GenrePeriodAdjustments.trackKey("Rock", boundary.title, boundary.artist)

        assertEquals(101, GenrePeriodAdjustments.topTracksQueryLimit(scoped, "Rock", bounds))

        val adjusted = GenrePeriodAdjustments.adjustGenreTracks(
            baseRows = baseRows,
            sessions = scoped,
            genre = "Rock",
            bounds = bounds,
            baseTracks = mapOf(key to baseRows[99])
        )

        assertEquals(100, adjusted.size)
        assertFalse(adjusted.any { it.title == "Song 99" })
        assertTrue(adjusted.any { it.title == "Song 100" })
    }

    @Test
    fun `zero-second boundary session does not advance lastPlayedTimestamp`() {
        val boundary = session("Song", "Pop", "2026-09-30", 10L).copy(startTime = 9_999L)
        val baseTrack = track("Song", "Pop", 100L).copy(lastPlayedTimestamp = 5_000L)
        val key = GenrePeriodAdjustments.trackKey("Pop", boundary.title, boundary.artist)

        val adjusted = GenrePeriodAdjustments.adjustGenreTracks(
            baseRows = listOf(baseTrack),
            sessions = listOf(ScopedGenreSession(boundary, "Pop", seconds = 0L)),
            genre = "Pop",
            bounds = bounds,
            baseTracks = mapOf(key to baseTrack)
        )

        assertEquals(1, adjusted.size)
        assertEquals(90L, adjusted.single().totalSeconds)
        assertEquals(5_000L, adjusted.single().lastPlayedTimestamp)
    }

    @Test
    fun `mergeUniqueTracks combines duplicate cleaned tracks and preserves metadata`() {
        val merged = GenrePeriodAdjustments.mergeUniqueTracks(
            tracks = listOf(
                UniqueTrackItem(
                    title = "Blinding Lights",
                    artist = "The Weeknd",
                    album = null,
                    genre = "Pop",
                    artworkUrl = null,
                    totalSeconds = 120L,
                    playCount = 1,
                    lastPlayedTimestamp = 1_000L
                ),
                UniqueTrackItem(
                    title = "blinding lights ",
                    artist = "the weeknd",
                    album = "After Hours",
                    genre = "Pop",
                    artworkUrl = "https://example.com/art.jpg",
                    totalSeconds = 180L,
                    playCount = 2,
                    lastPlayedTimestamp = 2_000L
                )
            ),
            sort = "TIME",
            limit = 50
        )

        assertEquals(1, merged.size)
        assertEquals(300L, merged.single().totalSeconds)
        assertEquals(3, merged.single().playCount)
        assertEquals("After Hours", merged.single().album)
        assertEquals("https://example.com/art.jpg", merged.single().artworkUrl)
        assertEquals(2_000L, merged.single().lastPlayedTimestamp)
    }

    @Test
    fun `adjustArtistAggregates cleans artist names merges variants and subtracts outgoing sessions`() {
        val outgoing = session("Song", "Pop", "2026-09-30", 40L).copy(artist = "The Weeknd • YouTube Music")
        val rows = listOf(
            ArtistAggregateRow("The Weeknd", 100L, 2, 1),
            ArtistAggregateRow("The Weeknd • YouTube Music", 40L, 1, 1)
        )

        val adjusted = GenrePeriodAdjustments.adjustArtistAggregates(
            rows = rows,
            sessions = listOf(ScopedGenreSession(outgoing, "Pop", seconds = 0L)),
            bounds = bounds
        )

        assertEquals(1, adjusted.size)
        assertEquals("The Weeknd", adjusted.single().artist)
        assertEquals(100L, adjusted.single().totalSeconds)
        assertEquals(2, adjusted.single().playCount)
    }

    @Test
    fun `historyDates keeps end date across midnight DST spring-forward`() {
        val havana = TimeZone.getTimeZone("America/Havana")
        val dates = GenrePeriodAdjustments.historyDates(
            bounds = DateBounds("2026-03-08", "2026-03-14"),
            timeZone = havana
        )

        assertEquals(
            listOf(
                "2026-03-08",
                "2026-03-09",
                "2026-03-10",
                "2026-03-11",
                "2026-03-12",
                "2026-03-13",
                "2026-03-14"
            ),
            dates
        )
    }

    private fun session(title: String, genre: String, date: String, duration: Long) = PlaybackSessionEntity(
        date = date,
        year = date.substring(0, 4).toInt(),
        month = date.substring(5, 7).toInt(),
        startTime = 0L,
        durationSeconds = duration,
        title = title,
        artist = "Artist",
        genre = genre
    )

    private fun track(title: String, genre: String, seconds: Long) = TrackAggregateRow(
        title = title,
        artist = "Artist",
        album = null,
        genre = genre,
        artworkUrl = null,
        totalSeconds = seconds,
        playCount = 1,
        lastPlayedTimestamp = 0L
    )
}
