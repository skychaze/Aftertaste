package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.YTTrackerApplication
import com.example.data.ArtistAggregateRow
import com.example.data.DailyStatEntity
import com.example.data.GenreAggregateRow
import com.example.data.LikedTrackEntity
import com.example.data.PlaybackSessionDurations
import com.example.data.PlaybackSessionEntity
import com.example.data.TrackAggregateRow
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreClassifier
import com.example.tracker.MusicGenreResolver
import com.example.tracker.PlaybackCommand
import com.example.tracker.TrackerUiState
import com.example.tracker.YouTubeHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TrackerTab(val label: String) {
    DAILY("Today"),
    HISTORY("History"),
    INSIGHTS("Insights"),
    GENRES("Genres"),
}

enum class HistoryRange(val days: Int, val label: String) {
    SEVEN_DAYS(7, "7 days"),
    THIRTY_DAYS(30, "30 days"),
    NINETY_DAYS(90, "90 days"),
}

enum class GenreScope(val label: String) {
    MONTH("1 month"),
    THREE_MONTHS("3 months"),
    SIX_MONTHS("6 months"),
    YEAR("This year"),
    ALL_TIME("All time"),
}

enum class HistorySort(val label: String) {
    RECENT("Recent"),
    PLAYS("Most played"),
    TIME("Listening time"),
}

@Immutable
data class UniqueTrackItem(
    val title: String,
    val artist: String,
    val album: String?,
    val genre: String,
    val artworkUrl: String? = null,
    val totalSeconds: Long,
    val playCount: Int,
    val lastPlayedTimestamp: Long,
)

@Immutable
data class TodayTrackFeedItem(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String?,
    val genre: String,
    val artworkUrl: String? = null,
    val durationSeconds: Long,
    val timestamp: Long,
    val isActivelyPlaying: Boolean = false,
    val playCount: Int = 1,
    val pastDurationSeconds: Long = 0L,
)

@Immutable
data class DayChartItem(
    val dateStr: String,
    val dayLabel: String,
    val dayNumber: Int,
    val seconds: Long,
    val minutes: Int,
    val isToday: Boolean,
    val uniqueTracks: List<UniqueTrackItem> = emptyList(),
)

@Immutable
data class MonthChartItem(
    val monthNumber: Int,
    val monthName: String,
    val totalSeconds: Long,
    val totalHours: Float,
    val activeDays: Int,
    val isCurrentMonth: Boolean,
)

@Immutable
data class Milestone(
    val title: String,
    val requiredHours: Int,
    val description: String,
    val isUnlocked: Boolean,
    val progressFraction: Float,
)

@Immutable
data class GenreSliceData(
    val genreName: String,
    val totalSeconds: Long,
    val totalMinutes: Int,
    val percentage: Float,
    val trackCount: Int,
    val color: Color,
    val topArtists: List<String> = emptyList(),
    val uniqueTracks: List<UniqueTrackItem> = emptyList(),
)

@Immutable
data class GenreAnalyticsData(
    val scope: GenreScope = GenreScope.MONTH,
    val genres: List<GenreSliceData> = emptyList(),
    val totalSeconds: Long = 0L,
    val dominantGenre: String = "-",
    val dominantGenrePercentage: Float = 0f,
    val totalTracksTracked: Int = 0,
)

@Immutable
data class AnalyticsUiState(
    val selectedTab: TrackerTab = TrackerTab.DAILY,
    val selectedYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    val availableYears: List<Int> = listOf(Calendar.getInstance().get(Calendar.YEAR)),
    val trackerState: TrackerUiState = TrackerUiState(),
    val todayTrackFeed: List<TodayTrackFeedItem> = emptyList(),
    val past7Days: List<DayChartItem> = emptyList(),
    val weekAverageMinutes: Int = 0,
    val previousPeriodSeconds: Long? = null,
    val listeningByDate: Map<String, Long> = emptyMap(),
    val historyRange: HistoryRange = HistoryRange.SEVEN_DAYS,
    val selectedHistoryDate: String? = null,
    val selectedDayTracks: List<UniqueTrackItem> = emptyList(),
    val historyQuery: String = "",
    val historySort: HistorySort = HistorySort.RECENT,
    val historyTracks: List<UniqueTrackItem> = emptyList(),
    val historyTrackLimit: Int = 50,
    val weekdaySeconds: List<Long> = emptyList(),
    val weekdayListeningDays: List<Int> = emptyList(),
    val yearTotalSeconds: Long = 0L,
    val yearActiveDays: Int = 0,
    val yearAverageMinutesPerDay: Int = 0,
    val monthlyBreakdown: List<MonthChartItem> = emptyList(),
    val peakMonthName: String = "-",
    val peakMonthHours: Float = 0f,
    val milestones: List<Milestone> = emptyList(),
    val currentStreakDays: Int = 0,
    val genreAnalytics: GenreAnalyticsData = GenreAnalyticsData(),
    val genreScope: GenreScope = GenreScope.MONTH,
    val selectedGenre: String? = null,
    val selectedGenreTracks: List<UniqueTrackItem> = emptyList(),
    val existingGenres: List<String> = emptyList(),
    val likedTracks: List<LikedTrackEntity> = emptyList(),
    val tasteTracks: List<UniqueTrackItem> = emptyList(),
    val tasteArtists: List<ArtistAggregateRow> = emptyList(),
    val tasteBounds: DateBounds? = null,
    val wrappedTasteProfile: WrappedTasteProfile = WrappedTasteProfile(),
    val genreBackfill: GenreBackfillState = GenreBackfillState(),
    val isDarkTheme: Boolean = true,
    val todayDate: String = "",
)

@Immutable
data class DateBounds(val startDate: String, val endDate: String) {
    operator fun contains(date: String): Boolean = date >= startDate && date <= endDate
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as YTTrackerApplication
    private val repository = app.repository
    private val engine = app.trackerEngine
    private val uiPrefs = application.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
    private val _selectedTab = MutableStateFlow(TrackerTab.DAILY)
    private val _selectedYear = MutableStateFlow(Calendar.getInstance().get(Calendar.YEAR))
    private val _yearPinnedByUser = MutableStateFlow(false)
    private val _currentDate = MutableStateFlow(currentDate())
    private val _historyRange = MutableStateFlow(HistoryRange.SEVEN_DAYS)
    private val _selectedHistoryDate = MutableStateFlow<String?>(null)
    private val _historyQuery = MutableStateFlow("")
    private val _historySort = MutableStateFlow(HistorySort.RECENT)
    private val _historyTrackLimit = MutableStateFlow(50)
    private val _genreScope = MutableStateFlow(GenreScope.MONTH)
    private val _selectedGenre = MutableStateFlow<String?>(null)
    private val _analyticsState = MutableStateFlow(
        AnalyticsUiState(
            isDarkTheme = uiPrefs.getBoolean(KEY_DARK_THEME, true),
            todayDate = _currentDate.value,
        )
    )
    val analyticsState: StateFlow<AnalyticsUiState> = _analyticsState.asStateFlow()
    @Volatile private var isSeedingSampleData = false
    @Volatile private var isBackfillingGenres = false

    private data class TodayTrackerSignal(
        val isActivelyPlaying: Boolean,
        val trackTitle: String,
        val artist: String,
        val album: String,
        val currentGenre: String,
        val artworkUrl: String?,
        val sessionId: Long?,
    )

    private val todayTrackerSignal: Flow<TodayTrackerSignal> =
        engine.uiState
            .map { state ->
                TodayTrackerSignal(
                    isActivelyPlaying = state.isActivelyPlaying,
                    trackTitle = state.trackTitle,
                    artist = state.artist,
                    album = state.album,
                    currentGenre = state.currentGenre,
                    artworkUrl = state.artworkUrl,
                    sessionId = engine.getCurrentDbSessionId(),
                )
            }
            .distinctUntilChanged()

    init {
        viewModelScope.launch {
            while (true) {
                delay(60_000L)
                _currentDate.value = currentDate()
            }
        }
        viewModelScope.launch {
            _currentDate.collect { date ->
                _analyticsState.value = _analyticsState.value.copy(todayDate = date)
                if (!_yearPinnedByUser.value) {
                    _selectedYear.value = date.substringBefore('-').toInt()
                }
            }
        }
        viewModelScope.launch {
            repository.getLikedTracks().collect { tracks ->
                _analyticsState.value = _analyticsState.value.copy(likedTracks = tracks)
            }
        }
        viewModelScope.launch {
            repository.getExistingGenres().collect { genres ->
                _analyticsState.value = _analyticsState.value.copy(existingGenres = genres)
            }
        }
        observeTracker()
        observeActiveSurface()
    }

    private fun observeTracker() {
        viewModelScope.launch {
            engine.uiState.collect { trackerState ->
                val today = currentDate()
                if (_currentDate.value != today) {
                    _currentDate.value = today
                }
                _analyticsState.value = _analyticsState.value.let { state ->
                    val feed = state.todayTrackFeed
                    val active = feed.firstOrNull()
                    // buildTodayFeed sorts the playing item first. Other tabs need only the mini-player.
                    val updated = if (state.selectedTab == TrackerTab.DAILY && trackerState.isActivelyPlaying &&
                        active?.isActivelyPlaying == true &&
                        normalizedTrackKey(active.title, active.artist) ==
                            normalizedTrackKey(trackerState.trackTitle, trackerState.artist)
                    ) {
                        val seconds = active.pastDurationSeconds + engine.getCurrentSessionSecondsForDate(today)
                        if (seconds == active.durationSeconds) feed
                        else feed.toMutableList().apply { this[0] = active.copy(durationSeconds = seconds) }
                    } else feed
                    state.copy(trackerState = trackerState, todayTrackFeed = updated)
                }
            }
        }
    }

    private fun observeActiveSurface() {
        viewModelScope.launch {
            _selectedTab
                .flatMapLatest { tab ->
                    when (tab) {
                        TrackerTab.DAILY -> todaySurface()
                        TrackerTab.HISTORY -> historySurface()
                        TrackerTab.INSIGHTS -> insightsSurface()
                        TrackerTab.GENRES -> genresSurface()
                    }
                }
                .flowOn(Dispatchers.Default)
                .collect { update -> update() }
        }
    }

    private fun todaySurface(): Flow<() -> Unit> = _currentDate.flatMapLatest { today ->
        combine(
            repository.getSessionsOverlappingRange(today, today, parseDate(today).time),
            todayTrackerSignal,
        ) { sessions, _ ->
            val feed = buildTodayFeed(today, sessions, engine.uiState.value)
            val update: () -> Unit = {
                _analyticsState.value = _analyticsState.value.copy(todayTrackFeed = feed)
            }
            update
        }
    }

    private data class HistorySelection(
        val range: HistoryRange,
        val date: String?,
        val query: String,
        val sort: HistorySort,
        val limit: Int,
    )

    private fun historySurface(): Flow<() -> Unit> =
        combine(
                _historyRange,
                _selectedHistoryDate,
                _historyQuery,
                _historySort,
                _historyTrackLimit,
            ) { range, date, query, sort, limit ->
                HistorySelection(range, date, query, sort, limit)
            }
            .combine(_currentDate) { selection, today -> selection to today }
            .flatMapLatest { (selection, today) ->
                val bounds = historyBounds(selection.range, today)
                val priorStart = dateDaysAgo(selection.range.days, bounds.startDate)
                val trackBounds = selection.date?.let { DateBounds(it, it) } ?: bounds
                combine(
                    repository.getDailyStatsBetween(priorStart, bounds.endDate),
                    scopedTracks(
                        trackBounds,
                        query = selection.query,
                        sort = selection.sort.name,
                        limit = selection.limit,
                    ),
                ) { stats, tracks ->
                    val days = buildHistoryDays(bounds, stats)
                    val previous = previousListeningSeconds(stats, bounds.startDate)
                    val update: () -> Unit = {
                        if (selection.query == _historyQuery.value) {
                            _analyticsState.value =
                                _analyticsState.value.copy(
                                    past7Days = days,
                                    previousPeriodSeconds = previous,
                                    weekAverageMinutes =
                                        if (days.isEmpty()) 0
                                        else (days.sumOf { it.seconds } / 60L / days.size).toInt(),
                                    historyRange = selection.range,
                                    selectedHistoryDate = selection.date,
                                    selectedDayTracks =
                                        if (selection.date != null) tracks else emptyList(),
                                    historyTracks = tracks,
                                    historySort = selection.sort,
                                    historyTrackLimit = selection.limit,
                                )
                        }
                    }
                    update
                }
            }

    private fun boundarySessions(bounds: DateBounds): Flow<List<ScopedGenreSession>> {
        if (bounds.startDate == "0001-01-01") return flowOf(emptyList())
        val end =
            Calendar.getInstance()
                .apply {
                    time = parseDate(bounds.endDate)
                    add(Calendar.DAY_OF_YEAR, 1)
                }
                .timeInMillis
        return repository.getSessionsCrossingRange(parseDate(bounds.startDate).time, end).map {
            validBoundarySessions(it, bounds)
        }
    }

    private fun scopedTracks(
        bounds: DateBounds,
        genre: String? = null,
        query: String = "",
        sort: String = "TIME",
        limit: Int = 100,
    ): Flow<List<UniqueTrackItem>> =
        boundarySessions(bounds).flatMapLatest { sessions ->
            val search = query.trim().lowercase(Locale.ROOT)
            val corrections = sessions.filter {
                (genre == null || it.genre == genre) &&
                    (search.isEmpty() ||
                        listOf(it.session.title, it.session.artist, it.session.album)
                            .joinToString(" ")
                            .lowercase(Locale.ROOT)
                            .contains(search))
            }
            repository
                .getListeningTracks(
                    bounds.startDate,
                    bounds.endDate,
                    genre,
                    search,
                    sort,
                    limit + corrections.size,
                )
                .mapLatest { rows ->
                    GenrePeriodAdjustments.adjustGenreTracks(
                            rows,
                            corrections,
                            genre,
                            bounds,
                            queryBoundaryTrackAggregates(corrections, bounds, search, rows),
                            sort,
                            limit + corrections.size,
                        )
                        .map(::mapTrackAggregate)
                        .let { GenrePeriodAdjustments.mergeUniqueTracks(it, sort, limit) }
                }
        }

    private fun scopedArtists(bounds: DateBounds): Flow<List<ArtistAggregateRow>> =
        combine(
            repository.getListeningArtists(bounds.startDate, bounds.endDate),
            boundarySessions(bounds),
        ) { rows, sessions ->
            GenrePeriodAdjustments.adjustArtistAggregates(rows, sessions, bounds, limit = 5)
        }

    internal fun journalFor(date: String): Flow<List<JournalEntry>> =
        repository.getSessionsOverlappingRange(date, date, journalQueryStart(date))
            .mapLatest { rows ->
                dayJournal(date, rows.filterNot {
                    YouTubeHelper.isYouTubeVideoPackage(it.sourcePackage) || engine.isPlaceholderTitle(it.title)
                })
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    private fun insightsSurface(): Flow<() -> Unit> =
        combine(_selectedYear, _currentDate) { year, today ->
                year to today
            }
            .flatMapLatest { (year, today) ->
                combine(
                    repository.getDailyStatsForYear(year),
                    repository.getAvailableYears(),
                    repository.getCurrentStreak(today, dateDaysAgo(1, today)),
                ) { stats, years, streak ->
                    val summary = buildYearSummary(year, stats, streak)
                    val totals = stats.associate { it.date to it.totalPlayTimeSeconds }
                    val update: () -> Unit = {
                        _analyticsState.value =
                            _analyticsState.value.copy(
                                selectedYear = year,
                                availableYears =
                                    (years + Calendar.getInstance().get(Calendar.YEAR))
                                        .distinct()
                                        .sortedDescending(),
                                yearTotalSeconds = summary.totalSeconds,
                                listeningByDate = totals,
                                yearActiveDays = summary.activeDays,
                                yearAverageMinutesPerDay = summary.averageMinutes,
                                monthlyBreakdown = summary.months,
                                peakMonthName = summary.peakMonthName,
                                peakMonthHours = summary.peakMonthHours,
                                milestones = summary.milestones,
                                currentStreakDays = summary.streak,
                                weekdaySeconds =
                                    (0..6).map { day ->
                                        stats
                                            .filter { (it.dayOfWeek + 5) % 7 == day }
                                            .sumOf { it.totalPlayTimeSeconds }
                                    },
                                weekdayListeningDays =
                                    (0..6).map { day ->
                                        stats.count {
                                            (it.dayOfWeek + 5) % 7 == day &&
                                                it.totalPlayTimeSeconds > 0L
                                        }
                                    },
                            )
                    }
                    update
                }
            }

    private fun genresSurface(): Flow<() -> Unit> =
        combine(_genreScope, _currentDate) { scope, today ->
                scope to today
            }
            .flatMapLatest { (scope, today) ->
                val bounds = ListeningPeriods.bounds(scope, today)
                val boundarySessions =
                    if (scope == GenreScope.ALL_TIME) {
                        flowOf(emptyList())
                    } else {
                        val rangeStart = parseDate(bounds.startDate).time
                        val rangeEnd =
                            Calendar.getInstance()
                                .apply {
                                    time = parseDate(bounds.endDate)
                                    add(Calendar.DAY_OF_YEAR, 1)
                                }
                                .timeInMillis
                        repository.getSessionsCrossingRange(rangeStart, rangeEnd)
                    }
                val analytics = repository.getGenreAggregates(bounds.startDate, bounds.endDate)
                val previousBounds = previousPeriodBounds(scope, bounds)
                val previousAnalytics =
                    if (previousBounds == null) flowOf(emptyList())
                    else repository.getGenreAggregates(previousBounds.startDate, previousBounds.endDate)
                val periodSessionsFlow =
                    if (scope == GenreScope.ALL_TIME) repository.getRecentSessions(400)
                    else repository.getSessionsOverlappingRange(
                        bounds.startDate,
                        bounds.endDate,
                        parseDate(bounds.startDate).time,
                    )
                val selectedTracks = _selectedGenre.flatMapLatest { genre ->
                    if (genre == null) {
                        flowOf(null to emptyList<UniqueTrackItem>())
                    } else {
                        boundarySessions.flatMapLatest { sessions ->
                            val scopedSessions = validBoundarySessions(sessions, bounds)
                            val limit =
                                GenrePeriodAdjustments.topTracksQueryLimit(
                                    scopedSessions,
                                    genre,
                                    bounds,
                                )
                            repository
                                .getTopTracksForGenre(
                                    bounds.startDate,
                                    bounds.endDate,
                                    genre,
                                    limit,
                                )
                                .mapLatest { rows ->
                                    val tracks =
                                        if (scope == GenreScope.ALL_TIME) {
                                            GenrePeriodAdjustments.mergeUniqueTracks(
                                                rows.map(::mapTrackAggregate),
                                                sort = "TIME",
                                                limit = GenrePeriodAdjustments.TRACK_LIMIT,
                                            )
                                        } else {
                                            val trackBases =
                                                queryBoundaryTrackAggregates(
                                                    scopedSessions.filter { it.genre == genre },
                                                    bounds,
                                                )
                                            GenrePeriodAdjustments.adjustGenreTracks(
                                                    rows,
                                                    scopedSessions,
                                                    genre,
                                                    bounds,
                                                    trackBases,
                                                    limit = limit,
                                                )
                                                .map(::mapTrackAggregate)
                                                .let {
                                                    GenrePeriodAdjustments.mergeUniqueTracks(
                                                        it,
                                                        sort = "TIME",
                                                        limit = GenrePeriodAdjustments.TRACK_LIMIT,
                                                    )
                                                }
                                        }
                                    genre to tracks
                                }
                        }
                    }
                }
                data class TasteSurface(
                    val rows: List<GenreAggregateRow>,
                    val sessions: List<PlaybackSessionEntity>,
                    val selection: Pair<String?, List<UniqueTrackItem>>,
                    val tracks: List<UniqueTrackItem>,
                    val artists: List<ArtistAggregateRow>,
                    val previousRows: List<GenreAggregateRow>,
                    val periodSessions: List<PlaybackSessionEntity>,
                )
                combine(
                        combine(
                            analytics,
                            boundarySessions,
                            selectedTracks,
                            scopedTracks(bounds, sort = "PLAYS", limit = 100),
                            scopedArtists(bounds),
                        ) { rows, sessions, selection, tracks, artists ->
                            TasteSurface(rows, sessions, selection, tracks, artists, emptyList(), emptyList())
                        },
                        previousAnalytics,
                        periodSessionsFlow,
                    ) { base, prevRows, periodSessions ->
                        base.copy(previousRows = prevRows, periodSessions = periodSessions)
                    }
                    .mapLatest { surface ->
                        val (rows, sessions, selection, topTracks, artists, prevRows, periodSessions) = surface
                        val (genre, tracks) = selection
                        val adjustedRows =
                            if (scope == GenreScope.ALL_TIME) rows
                            else {
                                val scopedSessions = validBoundarySessions(sessions, bounds)
                                val trackBases =
                                    queryBoundaryTrackAggregates(scopedSessions, bounds)
                                GenrePeriodAdjustments.adjustGenreAggregates(
                                    rows,
                                    scopedSessions,
                                    bounds,
                                    trackBases,
                                )
                            }
                        val analyticsState = buildGenreAnalytics(scope, adjustedRows)
                        val sessionPairs = periodSessions
                            .filter { it.durationSeconds >= 5L && !engine.isPlaceholderTitle(it.title) }
                            .map { it.startTime to it.durationSeconds }
                        val wrappedProfile = WrappedTasteAnalytics.computeProfile(
                            genreData = analyticsState,
                            topTracks = topTracks,
                            topArtists = artists,
                            previousRows = prevRows,
                            sessionTimestampsAndDurations = sessionPairs,
                        )
                        val update: () -> Unit = {
                            _analyticsState.value =
                                _analyticsState.value.copy(
                                    genreAnalytics = analyticsState,
                                    genreScope = scope,
                                    selectedGenre = genre,
                                    selectedGenreTracks = tracks,
                                    tasteTracks = topTracks,
                                    tasteArtists = artists,
                                    tasteBounds = bounds,
                                    wrappedTasteProfile = wrappedProfile,
                                )
                        }
                        update
                    }
            }

    private fun buildTodayFeed(
        date: String,
        rawSessions: List<PlaybackSessionEntity>,
        trackerState: TrackerUiState,
    ): List<TodayTrackFeedItem> {
        val sessions = rawSessions.filter {
            !YouTubeHelper.isYouTubeVideoPackage(it.sourcePackage) &&
                !engine.isPlaceholderTitle(it.title) &&
                ((it.durationSeconds >= 5L &&
                    PlaybackSessionDurations.durationForDate(it, date) > 0L) ||
                    it.id == engine.getCurrentDbSessionId())
        }
        val grouped =
            sessions
                .groupBy { normalizedTrackKey(it.title, it.artist) }
                .map { (key, group) ->
                    val first = group.first()
                    val current =
                        trackerState.isActivelyPlaying &&
                            (group.any { it.id == engine.getCurrentDbSessionId() } ||
                                key ==
                                    normalizedTrackKey(
                                        trackerState.trackTitle,
                                        trackerState.artist,
                                    ))
                    val bestTitle =
                        group.firstNotNullOfOrNull { it.title?.trim()?.takeIf(String::isNotBlank) }
                            ?: "Unknown track"
                    val bestArtist =
                        group
                            .map { cleanArtist(it.artist) }
                            .firstOrNull { !it.equals("Unknown artist", ignoreCase = true) }
                            ?: if (current) cleanArtist(trackerState.artist) else "Unknown artist"
                    val bestAlbum =
                        group.firstNotNullOfOrNull {
                            it.album
                                ?.trim()
                                ?.takeIf { album ->
                                    album.isNotBlank() &&
                                        !album.equals("YouTube Music", ignoreCase = true)
                                }
                        }
                            ?: group.firstNotNullOfOrNull { it.album?.takeIf(String::isNotBlank) }
                            ?: if (current) trackerState.album.takeIf(String::isNotBlank) else null
                    val pastSeconds =
                        group
                            .filter { it.id != engine.getCurrentDbSessionId() }
                            .sumOf { PlaybackSessionDurations.durationForDate(it, date) }
                    TodayTrackFeedItem(
                        id = first.id,
                        title = bestTitle,
                        artist = bestArtist,
                        album = bestAlbum,
                        genre =
                            group.firstNotNullOfOrNull { it.genre?.takeIf(String::isNotBlank) }
                                ?: GenreClassifier.classify(bestArtist, bestTitle, bestAlbum),
                        artworkUrl =
                            group.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) }
                                ?: if (current) trackerState.artworkUrl else null,
                        durationSeconds =
                            if (current) pastSeconds + engine.getCurrentSessionSecondsForDate(date)
                            else group.sumOf { PlaybackSessionDurations.durationForDate(it, date) },
                        timestamp = group.maxOf { it.startTime },
                        isActivelyPlaying = current,
                        playCount = group.sumOf { it.playCount },
                        pastDurationSeconds = pastSeconds,
                    )
                }
        val activeKey = normalizedTrackKey(trackerState.trackTitle, trackerState.artist)
        val withLive =
            if (
                trackerState.isActivelyPlaying &&
                    !engine.isPlaceholderTitle(trackerState.trackTitle) &&
                    grouped.none { it.isActivelyPlaying }
            ) {
                listOf(
                    TodayTrackFeedItem(
                        id = -1L,
                        title = trackerState.trackTitle,
                        artist = cleanArtist(trackerState.artist),
                        album = trackerState.album,
                        genre = trackerState.currentGenre,
                        artworkUrl =
                            trackerState.artworkUrl
                                ?: ArtworkResolver.getCachedArtwork(
                                    getApplication(),
                                    cleanArtist(trackerState.artist),
                                    trackerState.trackTitle,
                                ),
                        durationSeconds = engine.getCurrentSessionSecondsForDate(date),
                        timestamp = System.currentTimeMillis(),
                        isActivelyPlaying = true,
                    )
                ) + grouped
            } else grouped
        return withLive
            .sortedWith(
                compareByDescending<TodayTrackFeedItem> {
                        it.isActivelyPlaying || normalizedTrackKey(it.title, it.artist) == activeKey
                    }
                    .thenByDescending { it.timestamp }
            )
            .take(30)
    }

    private fun buildHistoryDays(
        bounds: DateBounds,
        stats: List<DailyStatEntity>,
    ): List<DayChartItem> {
        val byDate = stats.associateBy { it.date }
        val dayLabel = SimpleDateFormat("EEE", Locale.getDefault())
        val calendar = Calendar.getInstance()
        return GenrePeriodAdjustments.historyDates(bounds)
            .map { date ->
                val parsed = parseDate(date)
                calendar.time = parsed
                val seconds = byDate[date]?.totalPlayTimeSeconds ?: 0L
                DayChartItem(
                    date,
                    dayLabel.format(parsed),
                    calendar.get(Calendar.DAY_OF_MONTH),
                    seconds,
                    (seconds / 60L).toInt(),
                    date == bounds.endDate,
                )
            }
            .asReversed()
    }

    private fun buildUniqueTracks(
        rawSessions: List<PlaybackSessionEntity>,
        date: String,
    ): List<UniqueTrackItem> =
        rawSessions
            .filter {
                !YouTubeHelper.isYouTubeVideoPackage(it.sourcePackage) &&
                    !engine.isPlaceholderTitle(it.title) &&
                    it.durationSeconds >= 5L &&
                    PlaybackSessionDurations.durationForDate(it, date) > 0L
            }
            .groupBy { normalizedTrackKey(it.title, it.artist) }
            .map { (_, sessions) ->
                val first = sessions.first()
                UniqueTrackItem(
                    title = first.title ?: "Unknown track",
                    artist = cleanArtist(first.artist),
                    album = first.album,
                    genre =
                        sessions.firstNotNullOfOrNull { it.genre?.takeIf(String::isNotBlank) }
                            ?: GenreClassifier.classify(first.artist, first.title, first.album),
                    artworkUrl =
                        sessions.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
                    totalSeconds =
                        sessions.sumOf { PlaybackSessionDurations.durationForDate(it, date) },
                    playCount = sessions.sumOf { it.playCount },
                    lastPlayedTimestamp = sessions.maxOf { it.startTime },
                )
            }
            .sortedByDescending { it.totalSeconds }

    private data class YearSummary(
        val totalSeconds: Long,
        val activeDays: Int,
        val averageMinutes: Int,
        val months: List<MonthChartItem>,
        val peakMonthName: String,
        val peakMonthHours: Float,
        val milestones: List<Milestone>,
        val streak: Int,
    )

    private fun buildYearSummary(
        year: Int,
        stats: List<DailyStatEntity>,
        streak: Int,
    ): YearSummary {
        val current = Calendar.getInstance()
        val names =
            arrayOf(
                "Jan",
                "Feb",
                "Mar",
                "Apr",
                "May",
                "Jun",
                "Jul",
                "Aug",
                "Sep",
                "Oct",
                "Nov",
                "Dec",
            )
        val months =
            (1..12).map { month ->
                val monthStats = stats.filter { it.month == month }
                val seconds = monthStats.sumOf { it.totalPlayTimeSeconds }
                MonthChartItem(
                    month,
                    names[month - 1],
                    seconds,
                    seconds / 3600f,
                    monthStats.count { it.totalPlayTimeSeconds > 0L },
                    year == current.get(Calendar.YEAR) && month == current.get(Calendar.MONTH) + 1,
                )
            }
        val total = months.sumOf { it.totalSeconds }
        val activeDays = months.sumOf { it.activeDays }
        val peak = months.maxByOrNull { it.totalSeconds }
        val milestoneDefinitions =
            listOf(
                Triple("Bronze listener", 5, "First 5 hours listened"),
                Triple("Silver beat", 25, "25 hours listened"),
                Triple("Gold listener", 50, "50 hours listened"),
                Triple("Platinum listener", 100, "100 hours listened"),
                Triple("Diamond listener", 250, "250 hours listened"),
            )
        val hours = total / 3600f
        return YearSummary(
            total,
            activeDays,
            if (activeDays == 0) 0 else (total / 60L / activeDays).toInt(),
            months,
            peak?.takeIf { it.totalSeconds > 0L }?.monthName ?: "-",
            peak?.totalHours ?: 0f,
            milestoneDefinitions.map { (title, requiredHours, description) ->
                Milestone(
                    title,
                    requiredHours,
                    description,
                    hours >= requiredHours,
                    (hours / requiredHours).coerceIn(0f, 1f),
                )
            },
            streak,
        )
    }

    private fun buildGenreAnalytics(
        scope: GenreScope,
        rows: List<GenreAggregateRow>,
    ): GenreAnalyticsData {
        val total = rows.sumOf { it.totalSeconds }
        val genres = rows.map { row ->
            GenreSliceData(
                row.genreName,
                row.totalSeconds,
                (row.totalSeconds / 60L).toInt(),
                if (total == 0L) 0f else row.totalSeconds.toFloat() / total * 100f,
                row.trackCount,
                GenreClassifier.getColorForGenre(row.genreName),
            )
        }
        return GenreAnalyticsData(
            scope,
            genres,
            total,
            genres.firstOrNull()?.genreName ?: "-",
            genres.firstOrNull()?.percentage ?: 0f,
            genres.sumOf { it.trackCount },
        )
    }

    private fun validBoundarySessions(
        sessions: List<PlaybackSessionEntity>,
        bounds: DateBounds,
    ): List<ScopedGenreSession> = sessions.mapNotNull { session ->
        if (
            YouTubeHelper.isYouTubeVideoPackage(session.sourcePackage) ||
                engine.isPlaceholderTitle(session.title) ||
                session.title.isNullOrBlank() ||
                session.durationSeconds < 5L
        )
            return@mapNotNull null
        ScopedGenreSession(
            session = session,
            genre = session.genre?.trim()?.takeIf(String::isNotEmpty) ?: "Other",
            seconds =
                PlaybackSessionDurations.durationForPeriod(session) { date ->
                    date in bounds
                },
        )
    }

    private suspend fun queryBoundaryTrackAggregates(
        sessions: List<ScopedGenreSession>,
        bounds: DateBounds,
        search: String = "",
        filteredRows: List<TrackAggregateRow> = emptyList(),
    ): Map<GenreTrackKey, TrackAggregateRow?> {
        val filteredByKey =
            if (search.isEmpty()) emptyMap()
            else
                filteredRows.associateBy {
                    GenrePeriodAdjustments.trackKey(it.genre, it.title, it.artist)
                }
        val trackBases = mutableMapOf<GenreTrackKey, TrackAggregateRow?>()
        for (contribution in sessions) {
            val session = contribution.session
            val key =
                GenrePeriodAdjustments.trackKey(contribution.genre, session.title, session.artist)
            if (!trackBases.containsKey(key)) {
                val matchesTitleOrArtist =
                    search.isEmpty() ||
                        "${session.title.orEmpty()} ${session.artist.orEmpty()}"
                            .lowercase(Locale.ROOT)
                            .contains(search)
                trackBases[key] =
                    if (matchesTitleOrArtist) {
                        repository.getTrackAggregateForGenre(
                            bounds.startDate,
                            bounds.endDate,
                            contribution.genre,
                            session.title,
                            session.artist,
                        )
                    } else {
                        filteredByKey[key]
                    }
            }
        }
        return trackBases
    }

    private fun mapTrackAggregate(row: TrackAggregateRow) =
        UniqueTrackItem(
            row.title,
            cleanArtist(row.artist),
            row.album,
            row.genre,
            row.artworkUrl,
            row.totalSeconds,
            row.playCount,
            row.lastPlayedTimestamp,
        )

    private fun normalizedTrackKey(title: String?, artist: String?) =
        "${engine.normalizeTrackTitle(title)}|${engine.normalizeArtistName(artist)}"

    private fun cleanArtist(artist: String?): String = GenrePeriodAdjustments.cleanArtistName(artist)

    private fun dateFormatter() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun parseDate(date: String) = requireNotNull(dateFormatter().parse(date))

    private fun formatDate(date: Date) = dateFormatter().format(date)

    private fun currentDate() = formatDate(Date())

    private fun dateDaysAgo(days: Int, fromDate: String = currentDate()) =
        formatDate(
            Calendar.getInstance()
                .apply {
                    time = parseDate(fromDate)
                    add(Calendar.DAY_OF_YEAR, -days)
                }
                .time
        )

    fun historyBounds(range: HistoryRange, today: String = currentDate()): DateBounds {
        val start =
            Calendar.getInstance().apply {
                time = parseDate(today)
                add(Calendar.DAY_OF_YEAR, -(range.days - 1))
            }
        return DateBounds(formatDate(start.time), today)
    }

    fun selectTab(tab: TrackerTab) {
        _selectedTab.value = tab
        _analyticsState.value = _analyticsState.value.copy(selectedTab = tab)
    }

    fun toggleTheme() {
        val next = !_analyticsState.value.isDarkTheme
        uiPrefs.edit().putBoolean(KEY_DARK_THEME, next).apply()
        _analyticsState.update { it.copy(isDarkTheme = next) }
    }

    private var lastScan: Long? = null

    fun scanGenresOnOpen() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastScan?.let { now - it < 300_000 } == true) return
        lastScan = now
        reclassifyUnclassifiedGenres()
    }

    fun reclassifyUnclassifiedGenres() {
        if (isBackfillingGenres) return
        isBackfillingGenres = true
        _analyticsState.update {
            it.copy(genreBackfill = GenreBackfillState(isRunning = true))
        }
        viewModelScope.launch {
            try {
                val updated = MusicGenreResolver.backfillUnclassifiedGenres(
                    context = getApplication(),
                    repository = repository,
                ) { processed, total ->
                    _analyticsState.update {
                        it.copy(
                            genreBackfill = GenreBackfillState(
                                isRunning = true,
                                processed = processed,
                                total = total,
                            )
                        )
                    }
                }
                _analyticsState.update {
                    it.copy(
                        genreBackfill = GenreBackfillState(
                            isRunning = false,
                            lastUpdatedCount = updated,
                        )
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                _analyticsState.update { it.copy(genreBackfill = GenreBackfillState()) }
            } finally {
                isBackfillingGenres = false
            }
        }
    }

    private fun previousPeriodBounds(scope: GenreScope, current: DateBounds): DateBounds? {
        if (scope == GenreScope.ALL_TIME || current.startDate == "0001-01-01") return null
        val startMs = parseDate(current.startDate).time
        val endMs = parseDate(current.endDate).time
        val spanDays = (((endMs - startMs) / 86_400_000L).toInt() + 1).coerceAtLeast(1)
        val prevEnd = Calendar.getInstance().apply {
            timeInMillis = startMs
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val prevStart = Calendar.getInstance().apply {
            timeInMillis = prevEnd.timeInMillis
            add(Calendar.DAY_OF_YEAR, -(spanDays - 1))
        }
        return DateBounds(formatDate(prevStart.time), formatDate(prevEnd.time))
    }

    fun selectHistoryRange(range: HistoryRange) {
        _historyTrackLimit.value = 50
        _selectedHistoryDate.value = null
        _historyRange.value = range
    }

    fun setHistoryQuery(query: String) {
        _analyticsState.value = _analyticsState.value.copy(historyQuery = query)
        _historyQuery.value = query
        _historyTrackLimit.value = 50
    }

    fun selectHistorySort(sort: HistorySort) {
        _historySort.value = sort
    }

    fun loadMoreHistory() {
        _historyTrackLimit.value += 50
    }

    fun setTrackLiked(title: String, artist: String, artworkUrl: String?, liked: Boolean) {
        viewModelScope.launch {
            repository.setTrackLiked(title, artist, artworkUrl, liked)
        }
    }

    fun seekTo(positionMs: Long) = engine.seekTo(positionMs)

    fun sendPlaybackCommand(command: PlaybackCommand) {
        engine.sendPlaybackCommand(command)
    }

    fun selectHistoryDate(date: String?) {
        _selectedHistoryDate.value = date
    }

    fun selectYear(year: Int) {
        _yearPinnedByUser.value = year != _currentDate.value.substringBefore('-').toInt()
        _selectedYear.value = year
    }

    fun selectGenreScope(scope: GenreScope) {
        _selectedGenre.value = null
        _genreScope.value = scope
    }

    fun selectGenre(genre: String?) {
        _selectedGenre.value = genre
    }

    fun setTrackGenre(track: UniqueTrackItem, genre: String) {
        val clean = genre.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank() || clean.length > 60) return
        viewModelScope.launch {
            repository.setManualGenre(track.artist, track.title, clean)
            engine.applyManualGenre(track.artist, track.title, clean)
        }
    }

    fun setFilterOnlyYouTubeMusic(onlyYt: Boolean) {
        engine.setFilterOnlyYouTubeMusic(onlyYt)
    }

    fun setDailyGoalMinutes(minutes: Int) {
        engine.setDailyGoalMinutes(minutes)
    }

    fun refreshTrackingState() {
        val today = currentDate()
        if (_currentDate.value != today) {
            _currentDate.value = today
        }
        engine.scanActiveMediaSessions()
    }

    fun openNotificationListenerSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            )
        } catch (error: Exception) {
            Log.e(TAG, "Intent launch failed", error)
        }
    }

    fun launchYouTubeMusic(context: Context) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(YOUTUBE_MUSIC_PACKAGE)
        if (launchIntent != null) {
            launchIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(launchIntent)
            return
        }
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, "https://music.youtube.com".toUri()).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
            )
        } catch (error: Exception) {
            Log.e(TAG, "Intent launch failed", error)
        }
    }

    fun seedSampleData() {
        if (isSeedingSampleData) return
        isSeedingSampleData = true
        viewModelScope.launch {
            try {
                repository.seedSampleAnalyticsForYear(_selectedYear.value)
            } finally {
                isSeedingSampleData = false
            }
        }
    }

    fun clearAllData() {
        engine.clearAllData()
    }

    private companion object {
        const val TAG = "MainViewModel"
        const val YOUTUBE_MUSIC_PACKAGE = "com.google.android.apps.youtube.music"
        const val UI_PREFS_NAME = "aftertaste_ui_prefs"
        const val KEY_DARK_THEME = "dark_theme_enabled"
    }
}
