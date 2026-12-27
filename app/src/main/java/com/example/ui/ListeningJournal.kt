package com.example.ui

import com.example.data.DailyStatEntity
import com.example.data.PlaybackSessionDurations
import com.example.data.PlaybackSessionEntity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// A recorded day can start as early as UTC+14. Fetch possible overnight
// sessions even after travel, then use the persisted per-day contribution.
internal fun journalQueryStart(date: String): Long {
    val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT+14:00")
    }
    return requireNotNull(formatter.parse(date)).time
}

internal fun previousListeningSeconds(stats: List<DailyStatEntity>, start: String): Long? =
    stats.sumOf { if (it.date < start) it.totalPlayTimeSeconds.coerceAtLeast(0L) else 0L }
        .takeIf { it > 0L }

internal data class ListeningDay(val date: String, val seconds: Long)

internal data class ListeningMonth(
    val mondayOffset: Int,
    val days: List<ListeningDay>,
    val peak: ListeningDay?,
    val longestRun: Int,
)

internal fun listeningMonth(year: Int, month: Int, totals: Map<String, Long>): ListeningMonth {
    val first = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply {
        clear()
        set(year, month - 1, 1)
    }
    val offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val prefix = String.format(Locale.US, "%04d-%02d-", year, month)
    var run = 0
    var longest = 0
    val days = (1..first.getActualMaximum(Calendar.DAY_OF_MONTH)).map { day ->
        val date = prefix + day.toString().padStart(2, '0')
        val seconds = (totals[date] ?: 0L).coerceAtLeast(0L)
        run = if (seconds > 0) run + 1 else 0
        longest = maxOf(run, longest)
        ListeningDay(date, seconds)
    }
    return ListeningMonth(offset, days, days.maxByOrNull { it.seconds }?.takeIf { it.seconds > 0 }, longest)
}

internal data class JournalEntry(
    val id: Long,
    val startLabel: String,
    val hour: Int?,
    val song: UniqueTrackItem,
)

// An hour represents the session start, never an estimate of continuous play.
// Keep overnight carry-ins separate so they don't create fictional midnight starts.
internal fun dayJournal(
    date: String,
    sessions: List<PlaybackSessionEntity>,
    zone: TimeZone = TimeZone.getDefault(),
): List<JournalEntry> {
    val clock = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = zone }
    return sessions.mapNotNull { session ->
        val title = session.title?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val seconds = PlaybackSessionDurations.durationForDate(session, date)
        if (seconds <= 0 || session.durationSeconds < 5) return@mapNotNull null
        val carry = session.date != date
        val label = if (carry) "Continued" else clock.format(session.startTime)
        JournalEntry(
            session.id, label, if (carry) null else label.take(2).toInt(),
            UniqueTrackItem(
                title, GenrePeriodAdjustments.cleanArtistName(session.artist), session.album,
                session.genre?.trim()?.takeIf { it.isNotBlank() } ?: "Other", session.artworkUrl,
                seconds, session.playCount.coerceAtLeast(1), session.startTime,
            ),
        )
    }
}
