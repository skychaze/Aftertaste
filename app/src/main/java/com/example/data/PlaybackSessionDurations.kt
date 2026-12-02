package com.example.data

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object PlaybackSessionDurations {
    private const val MAX_LEGACY_DAYS = 366
    private const val MAX_LEGACY_SPAN_MS = MAX_LEGACY_DAYS * 86_400_000L

    fun parse(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val parsed = runCatching {
            val json = JSONObject(raw)
            json.keys().asSequence()
                .associateWith { json.optLong(it).coerceAtLeast(0L) }
        }.getOrDefault(emptyMap())
        if (parsed.isNotEmpty()) return parsed
        return Regex("\\\"([^\\\"]+)\\\"\\s*:\\s*(\\d+)")
            .findAll(raw)
            .associate { match ->
                match.groupValues[1] to (match.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(0L)
            }
    }

    fun encode(durations: Map<String, Long>): String? {
        val nonNegative = durations.mapValues { (_, seconds) -> seconds.coerceAtLeast(0L) }
        if (nonNegative.isEmpty()) return null
        return JSONObject().apply {
            nonNegative.forEach { (date, seconds) -> put(date, seconds) }
        }.toString()
    }

    fun includesDate(session: PlaybackSessionEntity, date: String): Boolean {
        return session.date == date || parse(session.dailyDurations).containsKey(date)
    }

    fun contributionsForSession(session: PlaybackSessionEntity): Map<String, Long> {
        val durations = parse(session.dailyDurations).filterValues { it > 0L }
        if (durations.isNotEmpty()) return durations
        if (session.durationSeconds <= 0L) return emptyMap()
        if (session.endTime <= session.startTime) {
            return mapOf(session.date to session.durationSeconds)
        }
        if (session.endTime - session.startTime > MAX_LEGACY_SPAN_MS) {
            return mapOf(session.date to session.durationSeconds)
        }

        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val day = Calendar.getInstance().apply {
            timeInMillis = session.startTime
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val lastDay = Calendar.getInstance().apply {
            timeInMillis = session.endTime
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val result = linkedMapOf<String, Long>()
        var daysChecked = 0
        while (!day.after(lastDay)) {
            if (++daysChecked > MAX_LEGACY_DAYS) {
                return mapOf(session.date to session.durationSeconds)
            }
            val dayStart = day.timeInMillis
            val date = formatter.format(day.time)
            day.add(Calendar.DAY_OF_YEAR, 1)
            val dayEnd = day.timeInMillis
            val seconds = legacyOverlapSeconds(session, dayStart, dayEnd)
            if (seconds > 0L) result[date] = seconds
        }
        if (result.isEmpty()) {
            return mapOf(session.date to session.durationSeconds)
        }
        if (result.size == 1 && !result.containsKey(session.date)) {
            return mapOf(session.date to session.durationSeconds)
        }
        val totalOverlap = result.values.sum()
        if (totalOverlap == session.durationSeconds) return result
        if (totalOverlap < session.durationSeconds) {
            val shortfall = session.durationSeconds - totalOverlap
            val anchorDate = if (result.containsKey(session.date)) session.date else result.keys.first()
            result[anchorDate] = (result[anchorDate] ?: 0L) + shortfall
            return result
        }

        val capped = linkedMapOf<String, Long>()
        var remaining = session.durationSeconds
        for ((date, seconds) in result) {
            if (remaining <= 0L) break
            val contribution = minOf(seconds, remaining)
            if (contribution > 0L) capped[date] = contribution
            remaining -= contribution
        }
        return capped
    }

    fun durationForDate(session: PlaybackSessionEntity, date: String): Long {
        val durations = parse(session.dailyDurations)
        if (durations.values.any { it > 0L }) return durations[date] ?: 0L
        return contributionsForSession(session)[date] ?: 0L
    }

    private fun legacyOverlapSeconds(
        session: PlaybackSessionEntity,
        dayStart: Long,
        dayEnd: Long
    ): Long {
        if (session.durationSeconds <= 0L || session.endTime <= session.startTime) return 0L
        val overlapMillis = (minOf(session.endTime, dayEnd) - maxOf(session.startTime, dayStart)).coerceAtLeast(0L)
        return (overlapMillis / 1000L).coerceAtLeast(0L)
    }

    fun durationForPeriod(
        session: PlaybackSessionEntity,
        includeDate: (String) -> Boolean
    ): Long {
        val durations = parse(session.dailyDurations)
        if (durations.values.any { it > 0L }) {
            return durations.filterKeys(includeDate).values.sum()
        }
        return contributionsForSession(session)
            .filterKeys(includeDate)
            .values
            .sum()
    }
}
