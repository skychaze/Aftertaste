package com.example.ui

import com.example.data.ArtistAggregateRow
import com.example.data.GenreAggregateRow
import java.util.Calendar
import kotlin.math.ln
import kotlin.math.roundToInt

enum class GenreTrendDirection { UP, DOWN, NEW, STEADY }

data class GenreTrend(
    val direction: GenreTrendDirection,
    val deltaPercent: Int = 0,
) {
    fun badgeText(): String? = when (direction) {
        GenreTrendDirection.NEW -> "NEW"
        GenreTrendDirection.UP -> if (deltaPercent >= 2) "↑ +${deltaPercent}%" else null
        GenreTrendDirection.DOWN -> if (deltaPercent >= 2) "↓ -${deltaPercent}%" else null
        GenreTrendDirection.STEADY -> null
    }
}

data class ListenerPersona(
    val title: String,
    val badge: String,
    val tagline: String,
)

data class DaypartSlot(
    val label: String,
    val windowLabel: String,
    val percentage: Float,
    val seconds: Long,
)

data class WrappedTasteProfile(
    val persona: ListenerPersona? = null,
    val trends: Map<String, GenreTrend> = emptyMap(),
    val dayparts: List<DaypartSlot> = emptyList(),
    val peakDaypartLabel: String? = null,
    val repeatRatio: Float = 1f,
    val diversityScore: Int = 0, // 0..100
)

data class GenreBackfillState(
    val isRunning: Boolean = false,
    val processed: Int = 0,
    val total: Int = 0,
    val lastUpdatedCount: Int = 0,
)

object WrappedTasteAnalytics {

    fun computeTrends(
        current: List<GenreSliceData>,
        previousRows: List<GenreAggregateRow>,
    ): Map<String, GenreTrend> {
        if (current.isEmpty() || previousRows.isEmpty()) return emptyMap()
        val prevTotal = previousRows.sumOf { it.totalSeconds }.coerceAtLeast(1L)
        val prevShare = previousRows.associate { row ->
            row.genreName.lowercase() to (row.totalSeconds * 100f / prevTotal)
        }
        return buildMap {
            current.forEach { slice ->
                if (slice.genreName.equals("Other", ignoreCase = true)) return@forEach
                val prev = prevShare[slice.genreName.lowercase()]
                val trend = when {
                    prev == null && slice.percentage >= 5f -> GenreTrend(GenreTrendDirection.NEW)
                    prev == null -> GenreTrend(GenreTrendDirection.STEADY)
                    else -> {
                        val diff = (slice.percentage - prev).roundToInt()
                        when {
                            diff >= 2 -> GenreTrend(GenreTrendDirection.UP, diff)
                            diff <= -2 -> GenreTrend(GenreTrendDirection.DOWN, -diff)
                            else -> GenreTrend(GenreTrendDirection.STEADY)
                        }
                    }
                }
                put(slice.genreName, trend)
            }
        }
    }

    fun computeDayparts(sessionTimestampsAndDurations: List<Pair<Long, Long>>): List<DaypartSlot> {
        if (sessionTimestampsAndDurations.isEmpty()) return emptyList()
        var morning = 0L    // 05:00 - 11:59
        var afternoon = 0L  // 12:00 - 16:59
        var evening = 0L    // 17:00 - 21:59
        var night = 0L      // 22:00 - 04:59
        val cal = Calendar.getInstance()
        sessionTimestampsAndDurations.forEach { (startMs, sec) ->
            if (sec <= 0L) return@forEach
            cal.timeInMillis = startMs
            when (cal.get(Calendar.HOUR_OF_DAY)) {
                in 5..11 -> morning += sec
                in 12..16 -> afternoon += sec
                in 17..21 -> evening += sec
                else -> night += sec
            }
        }
        val total = (morning + afternoon + evening + night).coerceAtLeast(1L)
        return listOf(
            DaypartSlot("Morning", "5am – 12pm", morning * 100f / total, morning),
            DaypartSlot("Afternoon", "12pm – 5pm", afternoon * 100f / total, afternoon),
            DaypartSlot("Evening", "5pm – 10pm", evening * 100f / total, evening),
            DaypartSlot("Late Night", "10pm – 5am", night * 100f / total, night),
        )
    }

    fun computeProfile(
        genreData: GenreAnalyticsData,
        topTracks: List<UniqueTrackItem>,
        topArtists: List<ArtistAggregateRow>,
        previousRows: List<GenreAggregateRow> = emptyList(),
        sessionTimestampsAndDurations: List<Pair<Long, Long>> = emptyList(),
    ): WrappedTasteProfile {
        val known = genreData.genres.filterNot { it.genreName.equals("Other", ignoreCase = true) }
        val trends = computeTrends(genreData.genres, previousRows)
        val dayparts = computeDayparts(sessionTimestampsAndDurations)
        val peakDaypart = dayparts.maxByOrNull { it.seconds }?.takeIf { it.seconds > 0L }?.label

        val totalPlays = topTracks.sumOf { it.playCount }.coerceAtLeast(1)
        val uniqueCount = topTracks.size.coerceAtLeast(1)
        val repeatRatio = totalPlays.toFloat() / uniqueCount.toFloat()

        // Shannon diversity normalized to 0..100
        val diversityScore = if (known.size <= 1) {
            if (known.isEmpty()) 0 else 18
        } else {
            val totalKnown = known.sumOf { it.totalSeconds }.coerceAtLeast(1L).toDouble()
            val entropy = -known.sumOf { slice ->
                val p = slice.totalSeconds / totalKnown
                if (p > 0.0) p * ln(p) else 0.0
            }
            val maxEntropy = ln(known.size.toDouble())
            ((entropy / maxEntropy) * 100.0).roundToInt().coerceIn(0, 100)
        }

        val persona = buildPersona(known, diversityScore, repeatRatio, peakDaypart, topArtists.firstOrNull()?.artist)
        return WrappedTasteProfile(
            persona = persona,
            trends = trends,
            dayparts = dayparts,
            peakDaypartLabel = peakDaypart,
            repeatRatio = repeatRatio,
            diversityScore = diversityScore,
        )
    }

    private fun buildPersona(
        known: List<GenreSliceData>,
        diversityScore: Int,
        repeatRatio: Float,
        peakDaypart: String?,
        topArtist: String?,
    ): ListenerPersona? {
        val leader = known.firstOrNull() ?: return null
        val isNight = peakDaypart == "Late Night"
        val isMorning = peakDaypart == "Morning"

        return when {
            repeatRatio >= 2.8f -> ListenerPersona(
                title = "The Loop Specialist",
                badge = "HIGH REPEAT · OBSESSED",
                tagline = "When a track hits right, you play it until you know every breath.",
            )
            leader.percentage >= 58f -> ListenerPersona(
                title = if (isNight) "The Midnight Purist" else "The Devoted Purist",
                badge = "${leader.genreName.uppercase()} CORE",
                tagline = "${leader.genreName} is your unmistakable sonic home base.",
            )
            diversityScore >= 72 && known.size >= 4 -> ListenerPersona(
                title = "The Genre Nomad",
                badge = "DIVERSITY $diversityScore/100",
                tagline = "No single sound can box you in — you jump effortlessly across ${known.size} genres.",
            )
            isNight -> ListenerPersona(
                title = "The After-Hours Vibe",
                badge = "LATE NIGHT LISTENER",
                tagline = "Your best ${leader.genreName} sessions happen when the rest of the world slows down.",
            )
            isMorning -> ListenerPersona(
                title = "The Morning Ritualist",
                badge = "SUNRISE SOUNDTRACK",
                tagline = "You kick off your day with ${leader.genreName}${topArtist?.let { " and $it" } ?: ""}.",
            )
            else -> ListenerPersona(
                title = "The Taste Curator",
                badge = "${known.size} SOUNDS · BALANCED",
                tagline = "Anchored in ${leader.genreName}, with room for fresh discoveries.",
            )
        }
    }
}
