package com.example

import com.example.data.PlaybackSessionDurations
import com.example.data.PlaybackSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSessionDurationsTest {
    @Test
    fun `zero duration marker records that a session was counted on a date`() {
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = 0L,
            dailyDurations = "{\"2026-09-10\":30,\"2026-09-11\":0}"
        )

        assertEquals(true, PlaybackSessionDurations.includesDate(session, "2026-09-11"))
        assertEquals(0L, PlaybackSessionDurations.durationForDate(session, "2026-09-11"))
    }

    @Test
    fun `date contributions keep a cross-midnight session split`() {
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = 0L,
            durationSeconds = 120L,
            dailyDurations = "{\"2026-09-10\":90,\"2026-09-11\":30}"
        )

        assertEquals(90L, PlaybackSessionDurations.durationForDate(session, "2026-09-10"))
        assertEquals(30L, PlaybackSessionDurations.durationForDate(session, "2026-09-11"))
        assertEquals(
            30L,
            PlaybackSessionDurations.durationForPeriod(session) { it == "2026-09-11" }
        )
    }

    @Test
    fun `legacy sessions use their start date as their contribution`() {
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = 0L,
            durationSeconds = 120L
        )

        assertEquals(120L, PlaybackSessionDurations.durationForDate(session, "2026-09-10"))
        assertEquals(0L, PlaybackSessionDurations.durationForDate(session, "2026-09-11"))
    }

    @Test
    fun `legacy sessions expose the overlap on the following day`() {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        val start = format.parse("2026-09-10 23:59")!!.time
        val end = format.parse("2026-09-11 00:01")!!.time
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = start,
            endTime = end,
            durationSeconds = 120L
        )

        assertEquals(60L, PlaybackSessionDurations.durationForDate(session, "2026-09-10"))
        assertEquals(60L, PlaybackSessionDurations.durationForDate(session, "2026-09-11"))
        assertEquals(
            60L,
            PlaybackSessionDurations.durationForPeriod(session) { it == "2026-09-11" }
        )
    }

    @Test
    fun `parse regex fallback does not throw on overflowing numbers`() {
        val raw = "\"2026-09-10\":999999999999999999999999999999, broken"
        val parsed = PlaybackSessionDurations.parse(raw)
        assertEquals(0L, parsed["2026-09-10"])
    }

    @Test
    fun `legacy sessions with corrupt multi-year timestamp span fall back to session date`() {
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = 1_000L,
            endTime = 1_789_000_000_000L,
            durationSeconds = 180L
        )

        assertEquals(mapOf("2026-09-10" to 180L), PlaybackSessionDurations.contributionsForSession(session))
    }

    @Test
    fun `legacy sessions attribute shortfall to session date so total matches durationSeconds`() {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US)
        val start = format.parse("2026-09-10 23:59:00.500")!!.time
        val end = format.parse("2026-09-11 00:01:00.500")!!.time
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = start,
            endTime = end,
            durationSeconds = 120L
        )

        val contributions = PlaybackSessionDurations.contributionsForSession(session)
        assertEquals(120L, contributions.values.sum())
        assertEquals(60L, contributions["2026-09-10"])
        assertEquals(60L, contributions["2026-09-11"])
    }

    @Test
    fun `single-day timezone shifted legacy session anchors to session date`() {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        val start = format.parse("2026-09-09 14:00")!!.time
        val end = format.parse("2026-09-09 14:03")!!.time
        val session = PlaybackSessionEntity(
            date = "2026-09-10",
            year = 2026,
            month = 9,
            startTime = start,
            endTime = end,
            durationSeconds = 180L
        )

        assertEquals(mapOf("2026-09-10" to 180L), PlaybackSessionDurations.contributionsForSession(session))
    }
}
