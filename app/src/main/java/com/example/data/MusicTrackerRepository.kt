package com.example.data

import androidx.room.withTransaction
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreTags
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class MonthlyStat(
    val month: Int, // 1 - 12
    val monthName: String,
    val totalSeconds: Long,
    val activeDays: Int
)

data class YearlySummary(
    val year: Int,
    val totalSeconds: Long,
    val activeDaysCount: Int,
    val averageDailySeconds: Long,
    val monthlyStats: List<MonthlyStat>,
    val peakMonthName: String,
    val peakMonthSeconds: Long
)

class MusicTrackerRepository(private val dao: MusicTrackerDao, private val database: AppDatabase? = null) {

    private suspend fun <T> runInTransaction(block: suspend () -> T): T =
        if (database != null) database.withTransaction { block() } else block()

    suspend fun setManualGenre(artist: String, title: String, genre: String) {
        val key = GenreTags.trackKey(artist, title) ?: return
        runInTransaction {
            dao.putResolvedGenre(ResolvedGenreEntity(key, genre, 1.0, "manual", System.currentTimeMillis()))
            dao.getAllSessionsSync()
                .filter { GenreTags.trackKey(it.artist, it.title) == key }
                .forEach { dao.updateSessionGenre(it.id, genre) }
        }
    }

    suspend fun getUnclassifiedTracksSync(): List<UnclassifiedTrackRow> =
        dao.getUnclassifiedTracksSync()

    suspend fun updateUnclassifiedSessionsForTrack(artist: String, title: String, genre: String): Int {
        val key = GenreTags.trackKey(artist, title) ?: return 0
        return runInTransaction {
            val manual = dao.getResolvedGenre(key)?.takeIf { it.source == "manual" }
            if (manual != null) return@runInTransaction 0
            val targets = dao.getAllSessionsSync().filter { session ->
                GenreTags.trackKey(session.artist, session.title) == key &&
                    (session.genre.isNullOrBlank() || session.genre.equals("Other", ignoreCase = true))
            }
            targets.forEach { dao.updateSessionGenre(it.id, genre) }
            targets.size
        }
    }

    fun getExistingGenres(): Flow<List<String>> = dao.getExistingGenres()

    fun getLikedTracks(): Flow<List<LikedTrackEntity>> = dao.getLikedTracks()

    suspend fun setTrackLiked(title: String, artist: String, artworkUrl: String?, liked: Boolean) {
        val key = GenreTags.trackKey(artist, title) ?: return
        if (liked) {
            val cleanedArtist = GenreTags.cleanArtist(artist)
                .takeUnless { GenreTags.isPlaceholderArtist(it) }
                ?: "Unknown artist"
            runInTransaction {
                dao.likeTrack(
                    LikedTrackEntity(
                        trackKey = key,
                        title = title.trim(),
                        artist = cleanedArtist,
                        artworkUrl = artworkUrl,
                        likedAt = System.currentTimeMillis()
                    )
                )
                if (!artworkUrl.isNullOrBlank()) {
                    dao.updateLikedTrackArtworkIfBetter(key, artworkUrl)
                }
            }
        } else {
            runInTransaction {
                dao.unlikeTrack(key)
                dao.getAllLikedTracksSync()
                    .filter { it.trackKey != key && GenreTags.trackKey(it.artist, it.title) == key }
                    .forEach { dao.unlikeTrack(it.trackKey) }
            }
        }
    }

    private val cleanupMutex = Mutex()
    private val dailyStatsMutex = Mutex()

    fun getTodayStat(date: String): Flow<DailyStatEntity?> = dao.getDailyStat(date)

    fun getRecentDailyStats(limit: Int = 14): Flow<List<DailyStatEntity>> =
        dao.getRecentDailyStats(limit)

    fun getDailyStatsForYear(year: Int): Flow<List<DailyStatEntity>> =
        dao.getDailyStatsForYear(year)

    fun getDailyStatsBetween(startDate: String, endDate: String): Flow<List<DailyStatEntity>> =
        dao.getDailyStatsBetween(startDate, endDate)

    fun getAvailableYears(): Flow<List<Int>> = dao.getAvailableYears()

    fun getCurrentStreak(today: String, yesterday: String): Flow<Int> =
        dao.getCurrentStreak(today, yesterday)

    fun getAllDailyStats(): Flow<List<DailyStatEntity>> = dao.getAllDailyStats()

    fun getTotalSecondsForYear(year: Int): Flow<Long> = dao.getTotalSecondsForYear(year)

    fun getActiveDaysCountForYear(year: Int): Flow<Int> = dao.getActiveDaysCountForYear(year)

    fun getTotalLifetimeSeconds(): Flow<Long> = dao.getTotalLifetimeSeconds()

    fun getRecentSessions(limit: Int = 50): Flow<List<PlaybackSessionEntity>> =
        dao.getRecentSessions(limit)

    fun getAllSessions(): Flow<List<PlaybackSessionEntity>> = dao.getAllSessions()

    fun getSessionsForYear(year: Int): Flow<List<PlaybackSessionEntity>> =
        dao.getSessionsForYear(year)

    fun getSessionsForMonth(year: Int, month: Int): Flow<List<PlaybackSessionEntity>> =
        dao.getSessionsForMonth(year, month)

    fun getSessionsForDate(date: String): Flow<List<PlaybackSessionEntity>> =
        dao.getSessionsForDate(date)

    fun getRecentSessionsForDate(date: String, limit: Int = 30): Flow<List<PlaybackSessionEntity>> =
        dao.getRecentSessionsForDate(date, limit)

    fun getSessionsOverlappingRange(
        startDate: String,
        endDate: String,
        rangeStartTime: Long
    ): Flow<List<PlaybackSessionEntity>> =
        dao.getSessionsOverlappingRange(startDate, endDate, rangeStartTime)

    fun getSessionsCrossingRange(rangeStartTime: Long, rangeEndTime: Long): Flow<List<PlaybackSessionEntity>> =
        dao.getSessionsCrossingRange(rangeStartTime, rangeEndTime)

    fun getGenreAggregates(startDate: String, endDate: String): Flow<List<GenreAggregateRow>> =
        dao.getGenreAggregates(startDate, endDate)

    fun getTopTracksForGenre(
        startDate: String,
        endDate: String,
        genre: String,
        limit: Int = 100
    ): Flow<List<TrackAggregateRow>> =
        dao.getTopTracksForGenre(startDate, endDate, genre, limit)

    fun getListeningTracks(
        startDate: String,
        endDate: String,
        genre: String? = null,
        query: String = "",
        sort: String = "TIME",
        limit: Int = 100
    ): Flow<List<TrackAggregateRow>> = dao.getListeningTracks(startDate, endDate, genre, query, sort, limit)

    fun getListeningArtists(startDate: String, endDate: String, genre: String? = null): Flow<List<ArtistAggregateRow>> =
        dao.getListeningArtists(startDate, endDate, genre)

    suspend fun getTrackAggregateForGenre(
        startDate: String,
        endDate: String,
        genre: String,
        title: String?,
        artist: String?
    ): TrackAggregateRow? = dao.getTrackAggregateForGenre(startDate, endDate, genre, title, artist)

    suspend fun getDailyStatSync(date: String): DailyStatEntity? =
        dao.getDailyStatSync(date)

    suspend fun addListeningTime(
        date: String,
        year: Int,
        month: Int,
        day: Int,
        dayOfWeek: Int,
        additionalSeconds: Long
    ) {
        if (additionalSeconds <= 0L) return
        dailyStatsMutex.withLock {
            runInTransaction {
                val now = System.currentTimeMillis()
                val updated = dao.addListeningSeconds(date, additionalSeconds, now)
                if (updated == 0) {
                    dao.insertOrUpdateDaily(
                        DailyStatEntity(
                            date = date,
                            year = year,
                            month = month,
                            day = day,
                            dayOfWeek = dayOfWeek,
                            totalPlayTimeSeconds = additionalSeconds,
                            sessionCount = 0,
                            lastUpdatedTimestamp = now
                        )
                    )
                }
            }
        }
    }

    suspend fun subtractListeningTime(date: String, secondsToRemove: Long) = dailyStatsMutex.withLock {
        if (secondsToRemove > 0L) {
            dao.subtractListeningSeconds(date, secondsToRemove)
        }
    }

    suspend fun incrementSessionCount(date: String, year: Int, month: Int, day: Int, dayOfWeek: Int) = dailyStatsMutex.withLock {
        runInTransaction {
            val now = System.currentTimeMillis()
            val updated = dao.addSessionCount(date, now)
            if (updated == 0) {
                dao.insertOrUpdateDaily(
                    DailyStatEntity(
                        date = date,
                        year = year,
                        month = month,
                        day = day,
                        dayOfWeek = dayOfWeek,
                        totalPlayTimeSeconds = 0L,
                        sessionCount = 1,
                        lastUpdatedTimestamp = now
                    )
                )
            }
        }
    }

    suspend fun decrementSessionCount(date: String) = dailyStatsMutex.withLock {
        dao.subtractSessionCount(date)
    }

    suspend fun startSession(
        date: String,
        year: Int,
        month: Int,
        title: String?,
        artist: String?,
        album: String?,
        genre: String? = null,
        artworkUrl: String? = null,
        sourcePackage: String
    ): Long {
        val now = System.currentTimeMillis()
        val detectedGenre = genre ?: com.example.tracker.GenreClassifier.classify(artist, title, album)
        val session = PlaybackSessionEntity(
            date = date,
            year = year,
            month = month,
            startTime = now,
            endTime = now,
            durationSeconds = 0L,
            title = title,
            artist = artist,
            album = album,
            genre = detectedGenre,
            artworkUrl = artworkUrl,
            sourcePackage = sourcePackage
        )
        val insert: suspend () -> Long = {
            val manual = GenreTags.trackKey(artist, title)?.let { dao.getResolvedGenre(it) }
                ?.takeIf { it.source == "manual" }?.genre
            dao.insertSession(session.copy(genre = manual ?: detectedGenre))
        }
        return if (database != null) database.withTransaction { insert() } else insert()
    }

    suspend fun updateSession(
        sessionId: Long,
        endTime: Long,
        durationSeconds: Long,
        dailyDurations: String?,
        closeSession: Boolean = false
    ) {
        runInTransaction {
            val existing = dao.getSessionById(sessionId)
            val mergedDailyDurations = mergeDailyDurationsMonotonically(existing?.dailyDurations, dailyDurations)
            dao.updateSession(sessionId, endTime, durationSeconds, mergedDailyDurations, closeSession)
        }
    }

    private fun mergeDailyDurationsMonotonically(existingRaw: String?, incomingRaw: String?): String? {
        if (incomingRaw == null) return existingRaw
        if (existingRaw == null) return incomingRaw
        val existingMap = PlaybackSessionDurations.parse(existingRaw)
        val incomingMap = PlaybackSessionDurations.parse(incomingRaw)
        if (incomingMap.isEmpty()) return existingRaw
        if (existingMap.isEmpty()) return incomingRaw
        val merged = linkedMapOf<String, Long>()
        for (date in existingMap.keys + incomingMap.keys) {
            merged[date] = maxOf(existingMap[date] ?: 0L, incomingMap[date] ?: 0L)
        }
        return PlaybackSessionDurations.encode(merged) ?: existingRaw
    }

    suspend fun reopenSession(sessionId: Long) {
        dao.reopenSession(sessionId)
    }

    suspend fun updateSessionGenre(sessionId: Long, genre: String): String {
        val update: suspend () -> String = {
            val session = dao.getSessionById(sessionId)
            val manual = GenreTags.trackKey(session?.artist, session?.title)
                ?.let { dao.getResolvedGenre(it) }?.takeIf { it.source == "manual" }?.genre
            val effective = manual ?: genre
            if (session != null) dao.updateSessionGenre(sessionId, effective)
            effective
        }
        return if (database != null) database.withTransaction { update() } else update()
    }

    suspend fun updateSessionArtwork(sessionId: Long, artworkUrl: String) {
        dao.updateSessionArtwork(sessionId, artworkUrl)
    }

    /** Backfills a missing artist on an existing session row. */
    suspend fun updateSessionArtist(sessionId: Long, artist: String) {
        dao.updateSessionArtist(sessionId, artist)
    }

    /** Records absorbed track loops as extra plays on the session row. */
    suspend fun incrementSessionPlayCount(sessionId: Long, plays: Int = 1) {
        if (plays > 0) {
            dao.incrementSessionPlayCount(sessionId, plays)
        }
    }

    suspend fun updateSessionDetails(
        sessionId: Long,
        title: String,
        artist: String,
        album: String,
        genre: String,
        artworkUrl: String? = null
    ): String {
        val update: suspend () -> String = {
            val manual = GenreTags.trackKey(artist, title)?.let { dao.getResolvedGenre(it) }
                ?.takeIf { it.source == "manual" }?.genre
            val effective = manual ?: genre
            dao.updateSessionDetails(sessionId, title, artist, album, effective, artworkUrl)
            effective
        }
        return if (database != null) database.withTransaction { update() } else update()
    }

    suspend fun cleanCorruptSessions() = cleanupMutex.withLock {
        dailyStatsMutex.withLock {
            runInTransaction {
                // Subtractive cleanup: daily_stats already holds the exact per-day splits
                // flushed live by the engine (including post-midnight portions of spanning
                // sessions). Recomputing totals from sessions by start date would collapse
                // those splits back onto the start day, so deletions adjust daily_stats
                // incrementally instead and no full resync runs here.
                for (s in dao.getCorruptSessionsSync()) {
                    subtractSessionContributionLocked(s)
                    dao.deleteSession(s.id)
                }
                dao.cleanPlaceholderArtists()
                normalizeLegacyKeysLocked()
                dao.deleteEmptyDailyStats()
            }
        }
    }

    private suspend fun normalizeLegacyKeysLocked() {
        for (liked in dao.getAllLikedTracksSync()) {
            val canonicalKey = GenreTags.trackKey(liked.artist, liked.title) ?: continue
            if (canonicalKey == liked.trackKey) continue
            val cleanedArtist = GenreTags.cleanArtist(liked.artist)
                .takeUnless { GenreTags.isPlaceholderArtist(it) }
                ?: "Unknown artist"
            dao.likeTrack(
                liked.copy(
                    trackKey = canonicalKey,
                    title = liked.title.trim(),
                    artist = cleanedArtist
                )
            )
            if (!liked.artworkUrl.isNullOrBlank()) {
                dao.updateLikedTrackArtworkIfBetter(canonicalKey, liked.artworkUrl)
            }
            dao.unlikeTrack(liked.trackKey)
        }

        for (resolved in dao.getAllResolvedGenresSync()) {
            if (resolved.trackKey.startsWith(GenreTags.ARTIST_CACHE_PREFIX)) continue
            val parts = resolved.trackKey.split('\u001f')
            if (parts.size != 2) continue
            val canonicalKey = GenreTags.trackKey(parts[0], parts[1]) ?: continue
            if (canonicalKey == resolved.trackKey) continue
            val existing = dao.getResolvedGenre(canonicalKey)
            if (existing == null || (resolved.source == "manual" && existing.source != "manual")) {
                dao.putResolvedGenre(resolved.copy(trackKey = canonicalKey))
            }
            dao.deleteResolvedGenre(resolved.trackKey)
        }
    }

    private fun dateOf(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    private suspend fun subtractSessionContributionLocked(s: PlaybackSessionEntity) {
        val contributions = PlaybackSessionDurations.contributionsForSession(s)
        for ((date, seconds) in contributions) {
            if (seconds > 0L) {
                dao.subtractListeningSeconds(date, seconds)
            }
        }

        val parsedDailyDates = PlaybackSessionDurations.parse(s.dailyDurations).keys
        val countedDates = buildSet {
            add(s.date)
            addAll(contributions.keys)
            addAll(parsedDailyDates)
            if (s.endTime > 0L) {
                val endDate = dateOf(s.endTime)
                val withinValidSpan = s.endTime > s.startTime && (s.endTime - s.startTime) <= 366L * 86_400_000L
                if (contributions.containsKey(endDate) || (s.dailyDurations == null && withinValidSpan)) {
                    add(endDate)
                }
            }
        }
        for (date in countedDates) {
            dao.subtractSessionCount(date)
        }
    }

    suspend fun getRecentSessionsSync(limit: Int = 20): List<PlaybackSessionEntity> =
        dao.getRecentSessionsSync(limit)

    suspend fun deleteSession(sessionId: Long) {
        dao.deleteSession(sessionId)
    }

    suspend fun deleteShortSessions(activeSessionId: Long = -1L) = cleanupMutex.withLock {
        dailyStatsMutex.withLock {
            runInTransaction {
                val shorts = dao.getShortSessionsSync(activeSessionId)
                for (s in shorts) {
                    subtractSessionContributionLocked(s)
                    dao.deleteSession(s.id)
                }
                dao.deleteEmptyDailyStats()
            }
        }
    }

    suspend fun clearAll() = cleanupMutex.withLock {
        dailyStatsMutex.withLock {
            runInTransaction {
                dao.clearDailyStats()
                dao.clearSessions()
                dao.clearResolvedGenres()
                dao.clearLikedTracks()
            }
            ArtworkResolver.clearMemoryCache()
        }
    }

    suspend fun seedSampleAnalyticsForYear(targetYear: Int) = cleanupMutex.withLock {
        dailyStatsMutex.withLock {
            runInTransaction {
                if (dao.hasDailyStatsForYear(targetYear) || dao.hasSessionsForYear(targetYear)) {
                    return@runInTransaction
                }

                // Generates realistic playback history for the selected year
                val cal = Calendar.getInstance()
                val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)

                // Seed rich catalog of sample artists with genre classifications
                data class SeedTrack(val artist: String, val title: String, val genre: String)
                val sampleCatalog = listOf(
                    SeedTrack("Taylor Swift", "Anti-Hero", "Pop"),
                    SeedTrack("Daft Punk", "Get Lucky", "Electronic"),
                    SeedTrack("The Weeknd", "Blinding Lights", "R&B / Soul"),
                    SeedTrack("Kendrick Lamar", "HUMBLE.", "Hip-Hop / Rap"),
                    SeedTrack("Billie Eilish", "Birds of a Feather", "Pop"),
                    SeedTrack("Coldplay", "Viva La Vida", "Rock"),
                    SeedTrack("Dua Lipa", "Levitating", "Pop"),
                    SeedTrack("Travis Scott", "SICKO MODE", "Hip-Hop / Rap"),
                    SeedTrack("Calvin Harris", "Summer", "Electronic"),
                    SeedTrack("Lofi Girl", "Cozy Coffee Morning", "Lo-Fi / Chill"),
                    SeedTrack("SZA", "Kill Bill", "R&B / Soul"),
                    SeedTrack("Arctic Monkeys", "Do I Wanna Know?", "Rock"),
                    SeedTrack("Hans Zimmer", "Time", "Classical / Instrumental"),
                    SeedTrack("Hozier", "Too Sweet", "Indie / Folk"),
                    SeedTrack("Drake", "God's Plan", "Hip-Hop / Rap"),
                    SeedTrack("Avicii", "Levels", "Electronic"),
                    SeedTrack("Post Malone", "Circles", "Hip-Hop / Rap"),
                    SeedTrack("Ludovico Einaudi", "Nuvole Bianche", "Classical / Instrumental")
                )

                val currentYear = cal.get(Calendar.YEAR)
                val currentMonth = cal.get(Calendar.MONTH) + 1
                val currentDay = cal.get(Calendar.DAY_OF_MONTH)
                val lastMonth = if (targetYear == currentYear) currentMonth else 12

                // Normalize time of day to midday so subtracting session durations
                // never crosses midnight onto the previous calendar day.
                cal.set(Calendar.HOUR_OF_DAY, 12)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)

                for (m in 1..lastMonth) {
                    val daysInMonth = if (targetYear == currentYear && m == currentMonth) {
                        currentDay
                    } else {
                        cal.set(targetYear, m - 1, 1)
                        cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    }
                    val activeDaysCount = when {
                        targetYear == currentYear && m == currentMonth -> (daysInMonth * 0.75).toInt().coerceAtLeast(1)
                        else -> 18 + (m % 5)
                    }

                    val step = (daysInMonth / activeDaysCount).coerceAtLeast(1)
                    for (d in 1..daysInMonth step step) {
                        cal.set(targetYear, m - 1, d)
                        val dateStr = sdf.format(cal.time)
                        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
                        val minutes = 35 + ((d * 17 + m * 23) % 125)
                        val seconds = minutes * 60L
                        val hasSecondSession = seconds > 1800
                        val sessionCount = if (hasSecondSession) 2 else 1

                        dao.insertOrUpdateDaily(
                            DailyStatEntity(
                                date = dateStr,
                                year = targetYear,
                                month = m,
                                day = d,
                                dayOfWeek = dayOfWeek,
                                totalPlayTimeSeconds = seconds,
                                sessionCount = sessionCount,
                                lastUpdatedTimestamp = cal.timeInMillis
                            )
                        )

                        // Add 1-2 realistic playback sessions per active day for genre & session logs
                        val trackIndex1 = (d * 3 + m * 7) % sampleCatalog.size
                        val track1 = sampleCatalog[trackIndex1]
                        val dur1 = if (hasSecondSession) (seconds * 0.6).toLong() else seconds
                        val dur2 = seconds - dur1
                        val track1End = cal.timeInMillis - (dur2 * 1000L)
                        val track1Start = track1End - (dur1 * 1000L)

                        dao.insertSession(
                            PlaybackSessionEntity(
                                date = dateStr,
                                year = targetYear,
                                month = m,
                                startTime = track1Start,
                                endTime = track1End,
                                durationSeconds = dur1,
                                title = track1.title,
                                artist = track1.artist,
                                album = "YouTube Music",
                                genre = track1.genre,
                                sourcePackage = "com.google.android.apps.youtube.music",
                                isOpen = false
                            )
                        )

                        if (hasSecondSession) {
                            val trackIndex2 = (trackIndex1 + 5) % sampleCatalog.size
                            val track2 = sampleCatalog[trackIndex2]
                            dao.insertSession(
                                PlaybackSessionEntity(
                                    date = dateStr,
                                    year = targetYear,
                                    month = m,
                                    startTime = cal.timeInMillis - (dur2 * 1000L),
                                    endTime = cal.timeInMillis,
                                    durationSeconds = dur2,
                                    title = track2.title,
                                    artist = track2.artist,
                                    album = "Top Charts",
                                    genre = track2.genre,
                                    sourcePackage = "com.google.android.apps.youtube.music",
                                    isOpen = false
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
