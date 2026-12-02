package com.example.ui

import com.example.data.ArtistAggregateRow
import com.example.data.GenreAggregateRow
import com.example.data.PlaybackSessionEntity
import com.example.data.TrackAggregateRow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

internal data class ScopedGenreSession(
    val session: PlaybackSessionEntity,
    val genre: String,
    val seconds: Long,
)

internal data class GenreTrackKey(
    val genre: String,
    val title: String,
    val artist: String,
)

internal object GenrePeriodAdjustments {
    const val TRACK_LIMIT = 100

    fun cleanArtistName(artist: String?): String =
        artist
            .orEmpty()
            .replace("• YouTube Music", "", ignoreCase = true)
            .replace("• YouTube", "", ignoreCase = true)
            .replace("• Spotify", "", ignoreCase = true)
            .trim()
            .ifBlank { "Unknown artist" }

    fun historyDates(
        bounds: DateBounds,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): List<String> {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
        val calendar = Calendar.getInstance(timeZone).apply {
            time = requireNotNull(formatter.parse(bounds.startDate))
        }
        return buildList {
            while (true) {
                val date = formatter.format(calendar.time)
                if (date > bounds.endDate) break
                add(date)
                calendar.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    fun mergeUniqueTracks(
        tracks: List<UniqueTrackItem>,
        sort: String = "TIME",
        limit: Int = Int.MAX_VALUE,
    ): List<UniqueTrackItem> {
        val merged = linkedMapOf<GenreTrackKey, UniqueTrackItem>()
        for (track in tracks) {
            val key = trackKey(track.genre, track.title, track.artist)
            val existing = merged[key]
            merged[key] =
                if (existing == null) {
                    track
                } else {
                    existing.copy(
                        album =
                            existing.album?.takeIf(String::isNotBlank)
                                ?: track.album?.takeIf(String::isNotBlank),
                        artworkUrl =
                            existing.artworkUrl?.takeIf(String::isNotBlank)
                                ?: track.artworkUrl?.takeIf(String::isNotBlank),
                        totalSeconds = existing.totalSeconds + track.totalSeconds,
                        playCount = existing.playCount + track.playCount,
                        lastPlayedTimestamp =
                            maxOf(existing.lastPlayedTimestamp, track.lastPlayedTimestamp),
                    )
                }
        }
        return merged.values
            .asSequence()
            .filter { it.totalSeconds > 0L }
            .sortedWith(
                when (sort) {
                        "RECENT" ->
                            compareByDescending<UniqueTrackItem> { it.lastPlayedTimestamp }
                        "PLAYS" -> compareByDescending<UniqueTrackItem> { it.playCount }
                        else -> compareByDescending<UniqueTrackItem> { it.totalSeconds }
                    }
                    .thenByDescending { it.totalSeconds }
                    .thenBy { it.title }
                    .thenBy { it.artist }
            )
            .take(limit)
            .toList()
    }

    fun adjustArtistAggregates(
        rows: List<ArtistAggregateRow>,
        sessions: List<ScopedGenreSession>,
        bounds: DateBounds,
        limit: Int = 5,
    ): List<ArtistAggregateRow> {
        val artists = linkedMapOf<String, ArtistAggregateRow>()
        for (row in rows) {
            val cleanedName = cleanArtistName(row.artist)
            val key = cleanedName.lowercase(Locale.ROOT)
            val existing = artists[key]
            artists[key] =
                if (existing == null) {
                    row.copy(artist = cleanedName)
                } else {
                    existing.copy(
                        totalSeconds = existing.totalSeconds + row.totalSeconds,
                        playCount = existing.playCount + row.playCount,
                        trackCount = existing.trackCount + row.trackCount,
                    )
                }
        }
        sessions
            .groupBy { cleanArtistName(it.session.artist).lowercase(Locale.ROOT) }
            .forEach { (key, contributions) ->
                val first = contributions.first().session
                val base =
                    artists[key] ?: ArtistAggregateRow(cleanArtistName(first.artist), 0L, 0, 0)
                val secondsDelta = contributions.sumOf {
                    it.seconds -
                        if (it.session.date in bounds) it.session.durationSeconds else 0L
                }
                val playsDelta = contributions.sumOf {
                    (if (it.seconds > 0L) it.session.playCount else 0) -
                        (if (it.session.date in bounds) it.session.playCount else 0)
                }
                artists[key] =
                    base.copy(
                        totalSeconds = (base.totalSeconds + secondsDelta).coerceAtLeast(0L),
                        playCount = (base.playCount + playsDelta).coerceAtLeast(0),
                    )
            }
        return artists.values
            .filter { it.totalSeconds > 0L }
            .sortedWith(compareByDescending<ArtistAggregateRow> { it.totalSeconds }.thenBy { it.artist })
            .take(limit)
    }

    fun trackKey(genre: String, title: String?, artist: String?): GenreTrackKey =
        GenreTrackKey(
            genre = genre,
            title = title?.trim()?.lowercase(Locale.ROOT) ?: "unknown track",
            artist =
                artist?.trim()?.takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT)
                    ?: "unknown artist",
        )

    fun topTracksQueryLimit(
        sessions: List<ScopedGenreSession>,
        genre: String,
        bounds: DateBounds,
    ): Int {
        val outgoingTracks =
            sessions
                .asSequence()
                .filter { it.genre == genre && it.session.date in bounds }
                .map { trackKey(it.genre, it.session.title, it.session.artist) }
                .distinct()
                .count()
        return TRACK_LIMIT + outgoingTracks
    }

    fun adjustGenreAggregates(
        baseRows: List<GenreAggregateRow>,
        sessions: List<ScopedGenreSession>,
        bounds: DateBounds,
        baseTracks: Map<GenreTrackKey, TrackAggregateRow?>,
    ): List<GenreAggregateRow> {
        val rows = baseRows.associateBy { it.genreName }.toMutableMap()
        for ((genre, genreSessions) in sessions.groupBy { it.genre }) {
            val secondsDelta = genreSessions.sumOf { contribution ->
                val previous =
                    if (contribution.session.date in bounds) {
                        contribution.session.durationSeconds
                    } else {
                        0L
                    }
                contribution.seconds - previous
            }
            val trackCountDelta =
                genreSessions
                    .groupBy {
                        trackKey(genre, it.session.title, it.session.artist)
                    }
                    .entries
                    .sumOf { (key, trackSessions) ->
                        val base = baseTracks[key]
                        val baseBoundarySeconds =
                            trackSessions
                                .asSequence()
                                .filter { it.session.date in bounds }
                                .sumOf { it.session.durationSeconds }
                        val hasOtherBaseSession = (base?.totalSeconds ?: 0L) > baseBoundarySeconds
                        val hasPeriodContribution = trackSessions.any { it.seconds > 0L }
                        val wasCounted = base != null
                        (if (hasOtherBaseSession || hasPeriodContribution) 1 else 0) -
                            (if (wasCounted) 1 else 0)
                    }
            val base = rows[genre] ?: GenreAggregateRow(genre, 0L, 0)
            rows[genre] =
                base.copy(
                    totalSeconds = (base.totalSeconds + secondsDelta).coerceAtLeast(0L),
                    trackCount = (base.trackCount + trackCountDelta).coerceAtLeast(0),
                )
        }
        return rows.values.filter { it.totalSeconds > 0L }.sortedByDescending { it.totalSeconds }
    }

    fun adjustGenreTracks(
        baseRows: List<TrackAggregateRow>,
        sessions: List<ScopedGenreSession>,
        genre: String?,
        bounds: DateBounds,
        baseTracks: Map<GenreTrackKey, TrackAggregateRow?>,
        sort: String = "TIME",
        limit: Int = TRACK_LIMIT,
    ): List<TrackAggregateRow> {
        val tracks =
            baseRows.associateByTo(linkedMapOf()) {
                trackKey(it.genre, it.title, it.artist)
            }
        val corrections =
            sessions
                .filter { genre == null || it.genre == genre }
                .groupBy {
                    trackKey(it.genre, it.session.title, it.session.artist)
                }

        for ((key, trackSessions) in corrections) {
            val first = trackSessions.first().session
            val base = baseTracks[key]
            val totalDelta = trackSessions.sumOf { contribution ->
                val previous =
                    if (contribution.session.date in bounds) {
                        contribution.session.durationSeconds
                    } else {
                        0L
                    }
                contribution.seconds - previous
            }
            val playCountDelta = trackSessions.sumOf { contribution ->
                val previous =
                    if (contribution.session.date in bounds) contribution.session.playCount else 0
                val current =
                    contribution.session.playCount.takeIf { contribution.seconds > 0L } ?: 0
                current - previous
            }
            val totalSeconds = ((base?.totalSeconds ?: 0L) + totalDelta).coerceAtLeast(0L)
            if (totalSeconds == 0L) {
                tracks.remove(key)
            } else {
                tracks[key] =
                    TrackAggregateRow(
                        title = base?.title ?: first.title ?: "Unknown Track",
                        artist =
                            base?.artist
                                ?: first.artist?.trim()?.takeIf(String::isNotEmpty)
                                ?: "Unknown Artist",
                        album = base?.album ?: first.album,
                        genre = key.genre,
                        artworkUrl = base?.artworkUrl ?: first.artworkUrl,
                        totalSeconds = totalSeconds,
                        playCount = ((base?.playCount ?: 0) + playCountDelta).coerceAtLeast(0),
                        lastPlayedTimestamp =
                            maxOf(
                                base?.lastPlayedTimestamp ?: 0L,
                                trackSessions
                                    .asSequence()
                                    .filter { it.seconds > 0L }
                                    .maxOfOrNull { it.session.startTime }
                                    ?: 0L,
                            ),
                    )
            }
        }
        return tracks.values
            .asSequence()
            .filter { it.totalSeconds > 0L }
            .sortedWith(
                when (sort) {
                        "RECENT" ->
                            compareByDescending<TrackAggregateRow> { it.lastPlayedTimestamp }
                        "PLAYS" -> compareByDescending<TrackAggregateRow> { it.playCount }
                        else -> compareByDescending<TrackAggregateRow> { it.totalSeconds }
                    }
                    .thenByDescending { it.totalSeconds }
                    .thenBy { it.title }
                    .thenBy { it.artist }
            )
            .take(limit)
            .toList()
    }
}
