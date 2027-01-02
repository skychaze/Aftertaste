package com.example.tracker

import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.example.data.MusicTrackerRepository
import com.example.data.PlaybackSessionDurations
import com.example.service.MusicNotificationListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class TrackerUiState(
    val isActivelyPlaying: Boolean = false,
    val trackTitle: String = "No music playing",
    val artist: String = "Waiting for YouTube Music",
    val album: String = "",
    val currentGenre: String = "Other",
    val artworkUrl: String? = null,
    val sourcePackage: String = "com.google.android.apps.youtube.music",
    val isYouTubeMusicSource: Boolean = false,
    val currentSessionSeconds: Long = 0L,
    val trackPositionMs: Long = 0L,
    val trackDurationMs: Long = 0L,
    val todayTotalSeconds: Long = 0L,
    val todaySessionCount: Int = 0,
    val isNotificationAccessGranted: Boolean = false,
    val filterOnlyYouTubeMusic: Boolean = true,
    val dailyGoalMinutes: Int = 60,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val playbackControls: PlaybackControls = PlaybackControls()
)

class MusicTrackerEngine private constructor(
    private val context: Context,
    private val repository: MusicTrackerRepository
) {
    fun applyManualGenre(artist: String, title: String, genre: String) {
        if (GenreTags.trackKey(_uiState.value.artist, _uiState.value.trackTitle) == GenreTags.trackKey(artist, title)) {
            manualGenreRevision.incrementAndGet()
            _uiState.update { it.copy(currentGenre = genre) }
        }
    }
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val dbWriteScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val dbWriteScheduleLock = Any()
    private var dbWriteTail: Job? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        TrackerUiState(dailyGoalMinutes = DEFAULT_DAILY_GOAL_MINUTES)
    )
    val uiState: StateFlow<TrackerUiState> = _uiState.asStateFlow()

    internal var elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() }

    private var tickerJob: Job? = null
    private var lastTickElapsedRealtimeMs: Long = -1L
    private var accumulatedSubSecondMs: Long = 0L
    @Volatile
    private var currentDbSessionId: Long? = null
    private data class SessionTrack(val title: String, val artist: String, val sourcePackage: String)
    private var sessionTrack: SessionTrack? = null
    private var sessionAttachmentPending = false
    private val activeSessionGeneration = AtomicLong(0L)
    private val manualGenreRevision = AtomicLong(0L)
    private val shortSessionDiscardToken = AtomicLong(0L)
    private val pendingSecondsForDb = AtomicLong(0L)
    private var activeController: MediaController? = null
    private var activeControllerCallback: MediaController.Callback? = null
    private var repeatController: MediaControllerCompat? = null
    private var repeatControllerCallback: MediaControllerCompat.Callback? = null
    private val packageResourcesCache = java.util.concurrent.ConcurrentHashMap<String, Resources>()

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    private fun createRepeatCallback(boundToken: MediaSession.Token): MediaControllerCompat.Callback =
        object : MediaControllerCompat.Callback() {
            override fun onSessionReady() {
                runOnMain {
                    if (activeController?.sessionToken != boundToken) return@runOnMain
                    _uiState.update { it.copy(repeatMode = readRepeatMode(activeController?.playbackState)) }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                runOnMain {
                    if (activeController?.sessionToken != boundToken) return@runOnMain
                    _uiState.update { it.copy(repeatMode = readRepeatMode(activeController?.playbackState)) }
                }
            }
        }

    private fun readRepeatMode(state: PlaybackState?): RepeatMode {
        val action = state?.customActions?.firstOrNull {
            it.action == PlaybackControls.YOUTUBE_MUSIC_REPEAT_ACTION
        }
        val packageName = activeController?.packageName
        if (action != null && packageName != null) {
            val iconName = runCatching {
                val resources = packageResourcesCache[packageName]
                    ?: context.packageManager.getResourcesForApplication(packageName).also {
                        packageResourcesCache[packageName] = it
                    }
                resources.getResourceEntryName(action.icon)
            }.onFailure {
                packageResourcesCache.remove(packageName)
            }.getOrNull()
            RepeatMode.fromYouTubeMusicIcon(iconName)?.let { return it }
        }
        return RepeatMode.from(repeatController?.repeatMode ?: -1)
    }

    private fun disconnectRepeatController() {
        val oldRepeatController = repeatController
        val oldRepeatCallback = repeatControllerCallback
        repeatController = null
        repeatControllerCallback = null
        if (oldRepeatController != null && oldRepeatCallback != null) {
            runCatching { oldRepeatController.unregisterCallback(oldRepeatCallback) }
        }
        _uiState.update { it.copy(repeatMode = RepeatMode.OFF) }
    }

    private fun clearActiveController() {
        val oldController = activeController
        val oldCallback = activeControllerCallback
        activeController = null
        activeControllerCallback = null
        if (oldController != null && oldCallback != null) {
            runCatching { oldController.unregisterCallback(oldCallback) }
        }
        disconnectRepeatController()
        _uiState.update { it.copy(playbackControls = PlaybackControls()) }
    }

    // Date the in-memory "today" counters and DB writes are anchored to;
    // checkDayRollover() re-anchors it when the calendar day changes
    @Volatile
    private var todayDay = currentDayKey()

    // Date the active session was started on; discard rollbacks must target it
    @Volatile
    private var currentSessionDate: String = todayDay.date

    // Seconds of the open session already flushed to each calendar date.
    // The ticker anchors every flush to the day it ticked under, so this map is
    // the exact per-day split used to roll back discards without touching days
    // that never received these seconds.
    private val currentSessionSecondsByDate = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // Calendar dates whose daily_stats sessionCount already includes the open
    // session (start date, plus each midnight it played across). Guards the
    // rollover/resume increments against double-counting.
    private val countedDatesForCurrentSession: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    // YT Music sometimes reports a shrinking duration mid-track while position
    // keeps growing. stableTrackDurationMs keeps the largest duration observed
    // for the current track so progress rendering and loop detection reason
    // from stable input instead of the flapping values.
    @Volatile
    private var stableTrackDurationMs: Long = 0L

    // Track loop detection state
    private var maxObservedPositionMs: Long = 0L
    private var lastLoopDetectionTimestamp: Long = -1L

    // Plays recorded for the current session; loops absorbed into the session
    // increment this and the session row's playCount
    private var currentSessionPlayCount = 1

    private data class SessionAttachment(
        val sessionId: Long,
        val carriedSeconds: Long,
        val playCount: Int,
        val sessionDate: String,
        val created: Boolean,
        val countedToday: Boolean,
        val dailyDurations: String?
    )

    private data class PendingShortSessionDiscard(
        val token: Long,
        val track: SessionTrack,
        val sessionId: Long,
        val sessionDate: String,
        val durationSeconds: Long,
        val perDateSeconds: Map<String, Long>,
        val countedDates: Set<String>
    )

    private val pendingShortSessionDiscards = java.util.concurrent.ConcurrentHashMap<Long, PendingShortSessionDiscard>()

    private fun <T> enqueueDbWrite(block: suspend () -> T): Deferred<T> {
        synchronized(dbWriteScheduleLock) {
            val previous = dbWriteTail
            val deferred = dbWriteScope.async {
                previous?.let { previousJob ->
                    runCatching { previousJob.join() }
                        .onFailure { Log.w(TAG, "Previous database operation failed", it) }
                }
                block()
            }
            dbWriteTail = deferred
            deferred.invokeOnCompletion { error ->
                if (error != null) {
                    Log.w(TAG, "Database operation failed: ${error.message}")
                }
            }
            return deferred
        }
    }

    private fun createControllerCallback(boundController: MediaController): MediaController.Callback {
        val boundToken = boundController.sessionToken
        return object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                runOnMain {
                    if (activeController?.sessionToken != boundToken) return@runOnMain
                    handlePlaybackState(state, boundController)
                }
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                runOnMain {
                    if (activeController?.sessionToken != boundToken) return@runOnMain
                    handleMetadata(metadata, boundController)
                }
            }

            override fun onSessionDestroyed() {
                runOnMain {
                    if (activeController?.sessionToken != boundToken) return@runOnMain
                    clearActiveController()
                    onPlaybackPausedOrStopped()
                }
            }
        }
    }

    init {
        checkPermission()
        _uiState.update {
            it.copy(dailyGoalMinutes = prefs.getInt(KEY_DAILY_GOAL_MINUTES, DEFAULT_DAILY_GOAL_MINUTES))
        }
        scope.launch {
            runCatching { loadTodayStatFromDb() }
                .onFailure { Log.e(TAG, "Unable to load today's statistics", it) }
            if (!_uiState.value.isActivelyPlaying) {
                scanActiveMediaSessions()
            }
        }
        scope.launch {
            delay(30_000L)
            runCatching {
                enqueueDbWrite {
                    repository.cleanCorruptSessions()
                    repository.deleteShortSessions(currentDbSessionId ?: -1L)
                }.await()
            }.onFailure { Log.e(TAG, "Deferred cleanup failed", it) }
        }
    }

    fun getCurrentDbSessionId(): Long? = currentDbSessionId

    fun getCurrentSessionSecondsForDate(date: String): Long {
        return getCurrentSessionSecondsForPeriod { it == date }
    }

    fun getCurrentSessionSecondsForPeriod(includeDate: (String) -> Boolean): Long {
        val mappedTotal = currentSessionSecondsByDate.values.sum()
        val untrackedSeconds = (_uiState.value.currentSessionSeconds - mappedTotal).coerceAtLeast(0L)
        return currentSessionSecondsByDate
            .filterKeys(includeDate)
            .values
            .sum() + if (includeDate(todayDay.date)) untrackedSeconds else 0L
    }

    private fun isCurrentSession(generation: Long): Boolean =
        activeSessionGeneration.get() == generation

    fun checkPermission(): Boolean {
        val granted = NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
        _uiState.update { it.copy(isNotificationAccessGranted = granted) }
        return granted
    }

    private suspend fun loadTodayStatFromDb() {
        val stat = repository.getDailyStatSync(todayDay.date)
        val storedTotal = stat?.totalPlayTimeSeconds ?: 0L
        val storedSessionCount = stat?.sessionCount ?: 0
        _uiState.update {
            if (it.isActivelyPlaying) {
                it.copy(
                    todayTotalSeconds = maxOf(it.todayTotalSeconds, storedTotal),
                    todaySessionCount = maxOf(it.todaySessionCount, storedSessionCount)
                )
            } else {
                it.copy(
                    todayTotalSeconds = storedTotal,
                    todaySessionCount = storedSessionCount
                )
            }
        }
    }

    /**
     * Re-reads today's stored sessionCount and raises the live counter to it.
     * Session starts and resumes bump the live counter synchronously while the
     * DB write lands async; a day-rollover reload in flight at the same moment
     * must never clobber that bump back down, so the DB value wins upwards.
     * Totals are deliberately untouched here so live ticks are never rewound.
     */
    private fun convergeTodayCountFromDb(date: String) {
        scope.launch {
            val dbCount = repository.getDailyStatSync(date)?.sessionCount ?: 0
            _uiState.update {
                it.copy(todaySessionCount = it.todaySessionCount.coerceAtLeast(dbCount))
            }
        }
    }

    /**
     * Re-anchors the in-memory "today" counters when the calendar day changes,
     * so a long-lived process does not keep counting yesterday's total into the
     * new day. Called from the ticker (playing across midnight) and from
     * scanActiveMediaSessions() (app reopened while paused after midnight).
     */
    private fun checkDayRollover(reconcileFirst: Boolean = true) {
        if (reconcileFirst) {
            reconcileActiveElapsedTime()
        }
        val now = currentDayKey()
        if (now.date == todayDay.date) return
        // Drain unflushed seconds onto the day they were listened on, then
        // re-anchor. Counters are zeroed synchronously so no tick or analytics
        // rebuild can observe yesterday's total; the async reload below
        // corrects them if today's row already holds seconds. The open
        // session keeps its start date, so discards still roll back the
        // day that received its seconds.
        flushPendingSecondsToDb()
        val continuingSessionId = currentDbSessionId.takeIf { _uiState.value.isActivelyPlaying }
        val continuing = continuingSessionId != null
        todayDay = now
        if (continuing) {
            currentSessionSecondsByDate.putIfAbsent(now.date, 0L)
        }
        val shouldCountSession = continuing && countedDatesForCurrentSession.add(now.date)
        val sessionDuration = _uiState.value.currentSessionSeconds
        val sessionDurationsByDate = currentSessionSecondsByDate.toMap()
        _uiState.update {
            it.copy(todayTotalSeconds = 0L, todaySessionCount = if (continuing) 1 else 0)
        }
        scope.launch {
            val stat = enqueueDbWrite {
                if (shouldCountSession) {
                    repository.incrementSessionCount(now.date, now.year, now.month, now.day, now.dayOfWeek)
                }
                continuingSessionId?.let { sessionId ->
                    repository.updateSession(
                        sessionId = sessionId,
                        endTime = System.currentTimeMillis(),
                        durationSeconds = sessionDuration,
                        dailyDurations = PlaybackSessionDurations.encode(sessionDurationsByDate)
                    )
                }
                repository.getDailyStatSync(now.date)
            }.await()
            val storedTotal = stat?.totalPlayTimeSeconds ?: 0L
            val storedSessionCount = stat?.sessionCount ?: 0
            _uiState.update {
                it.copy(
                    todayTotalSeconds = maxOf(it.todayTotalSeconds, storedTotal),
                    todaySessionCount = maxOf(it.todaySessionCount, storedSessionCount)
                )
            }
        }
    }

    private fun isSpotifyAd(pkg: String, title: String?, artist: String?, metadata: MediaMetadata? = null): Boolean {
        if (pkg != YouTubeHelper.PACKAGE_SPOTIFY) return false
        val mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        return mediaId?.startsWith("spotify:ad:") == true ||
            metadata?.getLong("android.media.metadata.ADVERTISEMENT") == 1L ||
            ((artist.isNullOrBlank() || artist.equals("Spotify", ignoreCase = true)) &&
                (title.equals("Advertisement", ignoreCase = true) || title.equals("Spotify", ignoreCase = true)))
    }

    private fun acceptsPlayer(pkg: String) =
        YouTubeHelper.isSupportedPlayer(pkg) ||
            (!_uiState.value.filterOnlyYouTubeMusic && YouTubeHelper.isLikelyMusicPackage(pkg))

    fun setFilterOnlyYouTubeMusic(onlyYt: Boolean) {
        _uiState.update { it.copy(filterOnlyYouTubeMusic = onlyYt) }
        scanActiveMediaSessions()
    }

    fun setDailyGoalMinutes(minutes: Int) {
        _uiState.update { it.copy(dailyGoalMinutes = minutes) }
        prefs.edit { putInt(KEY_DAILY_GOAL_MINUTES, minutes) }
    }

    fun clearAllData() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { clearAllData() }
            return
        }

        activeSessionGeneration.incrementAndGet()
        stopTicker()
        currentDbSessionId = null
        sessionTrack = null
        sessionAttachmentPending = false
        stableTrackDurationMs = 0L
        resetLoopTracking()
        pendingShortSessionDiscards.clear()
        pendingSecondsForDb.set(0L)
        currentSessionSecondsByDate.clear()
        countedDatesForCurrentSession.clear()
        _uiState.update {
            it.copy(
                isActivelyPlaying = false,
                trackTitle = "No music playing",
                artist = "Waiting for YouTube Music",
                album = "",
                currentGenre = "Other",
                artworkUrl = null,
                currentSessionSeconds = 0L,
                trackPositionMs = 0L,
                trackDurationMs = 0L,
                todayTotalSeconds = 0L,
                todaySessionCount = 0
            )
        }
        enqueueDbWrite { repository.clearAll() }
    }

    fun scanActiveMediaSessions() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { scanActiveMediaSessions() }
            return
        }

        checkPermission()
        checkDayRollover()
        if (pendingSecondsForDb.get() >= 5) {
            flushPendingSecondsToDb()
        }

        try {
            val mediaSessionManager =
                context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val component = ComponentName(context, MusicNotificationListenerService::class.java)

            if (checkPermission() && mediaSessionManager != null) {
                val rawControllers = mediaSessionManager.getActiveSessions(component)
                val controllers = rawControllers?.filter { ctrl ->
                    !YouTubeHelper.isYouTubeVideoPackage(ctrl.packageName)
                }
                if (!controllers.isNullOrEmpty()) {
                    evaluateControllers(controllers)
                } else {
                    // Check active notifications from listener service
                    val notifService = MusicNotificationListenerService.instance
                    val activeNotifs = notifService?.activeNotifications
                    var foundMediaNotif = false
                    if (activeNotifs != null) {
                        for (sbn in activeNotifs) {
                            val pkg = sbn.packageName ?: ""
                            if (YouTubeHelper.isYouTubeVideoPackage(pkg)) continue
                            if (acceptsPlayer(pkg)) {
                                if (notifService.extractAndNotifyMedia(sbn)) {
                                    foundMediaNotif = true
                                    break
                                }
                            }
                        }
                    }

                    if (!foundMediaNotif && _uiState.value.isActivelyPlaying) {
                        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                        if (audioManager?.isMusicActive != true) {
                            onPlaybackPausedOrStopped()
                        }
                    }
                }
            } else {
                // If notification permission not granted, check AudioManager as simple status check
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val isMusicPlaying = audioManager?.isMusicActive == true
                if (!isMusicPlaying && _uiState.value.isActivelyPlaying) {
                    onPlaybackPausedOrStopped()
                }
            }
        } catch (e: SecurityException) {
            // Permission not granted or listener not enabled yet
        } catch (e: Exception) {
            Log.e(TAG, "Media session operation failed", e)
        }
    }

    fun onSessionsChangedFromService(controllers: List<MediaController>?) {
        runOnMain {
            evaluateControllers(controllers ?: emptyList())
        }
    }

    fun onSingleControllerFromNotification(controller: MediaController) {
        runOnMain {
            evaluateSingleNotificationController(controller)
        }
    }

    fun onNotificationListenerDisconnected() {
        runOnMain {
            clearActiveController()
            onPlaybackPausedOrStopped()
            checkPermission()
        }
    }

    fun onTrackDetectedFromNotification(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean,
        bitmap: Bitmap? = null
    ) {
        mainHandler.post {
            if (YouTubeHelper.isYouTubeVideoPackage(pkg)) return@post
            if (YouTubeHelper.isYouTubeVideoNotification(pkg, title, artist, album)) return@post
            val isYtMusic = YouTubeHelper.isYouTubeMusic(pkg)
            if (!acceptsPlayer(pkg) || isSpotifyAd(pkg, title, artist)) return@post

            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.isMusicActive != true) {
                // Audio is not actively playing, ignore non-playing notification
                return@post
            }
            if (bitmap != null) {
                val cleanedArtist = cleanArtistName(artist)
                if (isPlaceholderTitle(title) || isPlaceholderArtist(cleanedArtist)) {
                    onTrackDiscovered(title, artist, album, pkg, isYtMusic)
                    return@post
                }
                val existingCached = ArtworkResolver.peekMemoryCache(cleanedArtist, title)
                if (existingCached != null) {
                    onTrackDiscovered(title, artist, album, pkg, isYtMusic, directArtUrl = existingCached)
                } else {
                    scope.launch(Dispatchers.IO) {
                        val cachedArtUrl = ArtworkResolver.getCachedArtwork(context, cleanedArtist, title)
                            ?: ArtworkResolver.saveBitmapToCache(context, cleanedArtist, title, bitmap)
                        mainHandler.post {
                            val stillPlaying = (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)
                                ?.isMusicActive == true
                            if (stillPlaying) {
                                onTrackDiscovered(title, artist, album, pkg, isYtMusic, directArtUrl = cachedArtUrl)
                            }
                        }
                    }
                }
            } else {
                onTrackDiscovered(title, artist, album, pkg, isYtMusic)
            }
        }
    }

    private fun isConnectingOrBufferingState(state: Int?): Boolean =
        state == PlaybackState.STATE_BUFFERING || state == PlaybackState.STATE_CONNECTING

    private fun evaluateSingleNotificationController(controller: MediaController) {
        val pkg = controller.packageName
        if (YouTubeHelper.isYouTubeVideoPackage(pkg)) return
        val isYt = YouTubeHelper.isYouTubeMusic(pkg)
        if (!acceptsPlayer(pkg)) return

        val current = activeController
        if (current == null || current.sessionToken == controller.sessionToken) {
            switchActiveController(controller)
            return
        }

        val currentState = current.playbackState?.state
        val newState = controller.playbackState?.state
        val currentIsPlaying = currentState == PlaybackState.STATE_PLAYING
        val newIsPlaying = newState == PlaybackState.STATE_PLAYING
        val currentIsYt = YouTubeHelper.isYouTubeMusic(current.packageName)
        val currentIsBuffering = isConnectingOrBufferingState(currentState)
        val newIsBuffering = isConnectingOrBufferingState(newState)

        val shouldSwitch = when {
            newIsPlaying && (!currentIsPlaying || (isYt && !currentIsYt)) -> true
            !currentIsPlaying && newIsBuffering && (!currentIsBuffering || (isYt && !currentIsYt)) -> true
            else -> false
        }
        if (shouldSwitch) {
            switchActiveController(controller)
        }
    }

    private fun evaluateControllers(controllers: List<MediaController>) {
        // Exclude all YouTube Video apps (main YouTube, kids, tv)
        val nonVideoControllers = controllers.filter { ctrl ->
            !YouTubeHelper.isYouTubeVideoPackage(ctrl.packageName)
        }

        // Look for YouTube Music first, then other music apps if the filter allows
        val eligibleControllers = nonVideoControllers.filter { ctrl ->
            acceptsPlayer(ctrl.packageName)
        }
        val targetController = eligibleControllers.firstOrNull { ctrl ->
            YouTubeHelper.isYouTubeMusic(ctrl.packageName) &&
                ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: eligibleControllers.firstOrNull { ctrl ->
            ctrl.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: eligibleControllers.firstOrNull { ctrl ->
            ctrl.sessionToken == activeController?.sessionToken &&
                isConnectingOrBufferingState(ctrl.playbackState?.state)
        } ?: eligibleControllers.firstOrNull { ctrl ->
            YouTubeHelper.isYouTubeMusic(ctrl.packageName) &&
                isConnectingOrBufferingState(ctrl.playbackState?.state)
        } ?: eligibleControllers.firstOrNull { ctrl ->
            isConnectingOrBufferingState(ctrl.playbackState?.state)
        } ?: eligibleControllers.firstOrNull { it.sessionToken == activeController?.sessionToken }
            ?: eligibleControllers.firstOrNull { ctrl ->
                YouTubeHelper.isYouTubeMusic(ctrl.packageName) &&
                    ctrl.playbackState?.state == PlaybackState.STATE_PAUSED
            } ?: eligibleControllers.firstOrNull { ctrl ->
                ctrl.playbackState?.state == PlaybackState.STATE_PAUSED
            } ?: eligibleControllers.firstOrNull { ctrl ->
                YouTubeHelper.isYouTubeMusic(ctrl.packageName)
            } ?: eligibleControllers.firstOrNull()

        if (targetController != null) {
            switchActiveController(targetController)
        } else {
            if (eligibleControllers.none { it.sessionToken == activeController?.sessionToken }) {
                clearActiveController()
            }
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val currentIsPlaying = activeController?.playbackState?.state == PlaybackState.STATE_PLAYING
            if (!currentIsPlaying && audioManager?.isMusicActive != true) {
                if (_uiState.value.isActivelyPlaying) {
                    onPlaybackPausedOrStopped()
                }
            }
        }
    }

    private fun switchActiveController(newController: MediaController) {
        if (activeController?.sessionToken != newController.sessionToken) {
            val oldController = activeController
            val oldCallback = activeControllerCallback
            if (oldController != null && oldCallback != null) {
                runCatching { oldController.unregisterCallback(oldCallback) }
            }
            disconnectRepeatController()

            val newCallback = createControllerCallback(newController)
            activeController = newController
            activeControllerCallback = newCallback

            runCatching {
                val compat = MediaControllerCompat(
                    context,
                    MediaSessionCompat.Token.fromToken(newController.sessionToken)
                )
                val compatCallback = createRepeatCallback(newController.sessionToken)
                compat.registerCallback(compatCallback, mainHandler)
                repeatController = compat
                repeatControllerCallback = compatCallback
            }.onFailure { e ->
                Log.w(TAG, "Unable to attach repeat controller: ${e.message}")
                repeatController = null
                repeatControllerCallback = null
            }

            _uiState.update { it.copy(repeatMode = readRepeatMode(activeController?.playbackState)) }
            runCatching {
                newController.registerCallback(newCallback, mainHandler)
            }.onFailure { e ->
                Log.e(TAG, "Media session operation failed", e)
            }
        }

        handlePlaybackState(newController.playbackState, newController)
        handleMetadata(newController.metadata, newController)
    }

    private fun handlePlaybackState(state: PlaybackState?, controller: MediaController?) {
        val isPlaying = state?.state == PlaybackState.STATE_PLAYING
        val pkg = controller?.packageName ?: "com.google.android.apps.youtube.music"

        // Strictly reject YouTube Video applications
        if (YouTubeHelper.isYouTubeVideoPackage(pkg)) {
            if (_uiState.value.isActivelyPlaying) {
                onPlaybackPausedOrStopped()
            }
            return
        }

        val isYt = YouTubeHelper.isYouTubeMusic(pkg)

        if (!acceptsPlayer(pkg)) {
            if (_uiState.value.isActivelyPlaying) {
                onPlaybackPausedOrStopped()
            }
            return
        }

        _uiState.update { it.copy(playbackControls = PlaybackControls.from(state), repeatMode = readRepeatMode(state)) }
        if (isPlaying) {
            val metadata = controller?.metadata
            val rawTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
            val rawArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()
            val rawAlbum = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim() ?: ""

            // Guard against video metadata
            if (isSpotifyAd(pkg, rawTitle, rawArtist, metadata)) {
                onPlaybackPausedOrStopped()
                return
            }
            if (YouTubeHelper.isYouTubeVideoNotification(pkg, rawTitle, rawArtist, rawAlbum)) {
                return
            }

            val title = if (!rawTitle.isNullOrBlank()) rawTitle else (if (isYt) "YouTube Music" else "Music Track")
            val artist = if (!rawArtist.isNullOrBlank()) rawArtist else (if (isYt) "YouTube Music" else "Unknown Artist")

            if (_uiState.value.isActivelyPlaying) {
                reconcileActiveElapsedTime()
            }

            // Check if active track has repeated / looped
            val pos = getEstimatedPlaybackPositionMs()
            if (_uiState.value.isActivelyPlaying && pkg == _uiState.value.sourcePackage &&
                isSameTrack(title, artist, _uiState.value.trackTitle, _uiState.value.artist)) {
                if (checkAndHandleTrackLoop(pos, state, "handlePlaybackState")) {
                    updatePlaybackProgress(pos)
                    return
                }
            }

            val cachedArtUrl = extractArtworkUrl(metadata, artist, title)

            onTrackDiscovered(title, artist, rawAlbum, pkg, isYt, directArtUrl = cachedArtUrl)
        } else if (state?.state == PlaybackState.STATE_BUFFERING || state?.state == PlaybackState.STATE_CONNECTING) {
            reconcileActiveElapsedTime()
            stopTicker()
            flushPendingSecondsToDb()
            _uiState.update { it.copy(isActivelyPlaying = false) }
            handleMetadata(controller?.metadata, controller)
        } else {
            onPlaybackPausedOrStopped()
            handleMetadata(controller?.metadata, controller)
        }
        updatePlaybackProgress(getEstimatedPlaybackPositionMs())
    }

    fun sendPlaybackCommand(command: PlaybackCommand) {
        mainHandler.post {
            val controller = activeController ?: return@post
            val state = controller.playbackState
            if (!PlaybackControls.from(state).supports(command)) return@post
            runCatching {
                when (command) {
                    PlaybackCommand.PLAY_PAUSE -> if (state?.state == PlaybackState.STATE_PLAYING) {
                        controller.transportControls.pause()
                    } else controller.transportControls.play()
                    PlaybackCommand.PREVIOUS -> controller.transportControls.skipToPrevious()
                    PlaybackCommand.NEXT -> controller.transportControls.skipToNext()
                    PlaybackCommand.REPEAT -> {
                        val action = state?.customActions?.firstOrNull {
                            it.action == PlaybackControls.YOUTUBE_MUSIC_REPEAT_ACTION
                        }
                        if (action != null) {
                            controller.transportControls.sendCustomAction(action.action, action.extras)
                        } else {
                            repeatController?.transportControls?.setRepeatMode(
                                RepeatMode.from(repeatController?.repeatMode ?: -1).next().sessionValue
                            )
                        }
                    }
                }
            }.onFailure {
                _uiState.update { it.copy(playbackControls = PlaybackControls()) }
                scanActiveMediaSessions()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val token = activeController?.sessionToken ?: return
        val intended = _uiState.value
        val generation = activeSessionGeneration.get()
        mainHandler.post {
            val controller = activeController ?: return@post
            val current = _uiState.value
            val metadata = controller.metadata ?: return@post
            val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
            if (controller.sessionToken != token || !isCurrentSession(generation) ||
                controller.packageName != intended.sourcePackage ||
                current.sourcePackage != intended.sourcePackage ||
                !isSameTrack(intended.trackTitle, intended.artist, current.trackTitle, current.artist) ||
                !isSameTrack(intended.trackTitle, intended.artist, title, artist) ||
                !PlaybackControls.from(controller.playbackState).canSeek || duration <= 0L
            ) return@post
            runCatching {
                val target = positionMs.coerceIn(0L, duration - 1L)
                controller.transportControls.seekTo(target)
                resetLoopTracking()
                _uiState.update { it.copy(trackPositionMs = target) }
            }.onFailure {
                scanActiveMediaSessions()
            }
        }
    }

    private fun handleMetadata(metadata: MediaMetadata?, controller: MediaController?) {
        if (metadata != null) {
            val pkg = controller?.packageName ?: _uiState.value.sourcePackage
            if (YouTubeHelper.isYouTubeVideoPackage(pkg)) return

            val isYt = YouTubeHelper.isYouTubeMusic(pkg)
            if (!acceptsPlayer(pkg)) return

            val rawTitle = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
            val rawArtist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim()
            val rawAlbum = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim() ?: ""

            if (isSpotifyAd(pkg, rawTitle, rawArtist, metadata)) {
                onPlaybackPausedOrStopped()
                return
            }
            if (YouTubeHelper.isYouTubeVideoNotification(pkg, rawTitle, rawArtist, rawAlbum)) {
                return
            }

            val title = if (!rawTitle.isNullOrBlank()) rawTitle else _uiState.value.trackTitle
            val artist = if (!rawArtist.isNullOrBlank()) rawArtist else {
                _uiState.value.artist.takeIf {
                    pkg == _uiState.value.sourcePackage && isSameTrack(title, "", _uiState.value.trackTitle, it)
                }.orEmpty()
            }

            if (pkg == YouTubeHelper.PACKAGE_SPOTIFY && !rawTitle.isNullOrBlank() && !rawArtist.isNullOrBlank()) {
                TrackLinks.remember(context, pkg, rawTitle, cleanArtistName(rawArtist), metadata)
            }
            if (pkg == "com.google.android.apps.youtube.music" && !rawTitle.isNullOrBlank()) {
                val credit = cleanArtistName(artist)
                if (!isPlaceholderArtist(credit) && !isPlaceholderTitle(title)) {
                    TrackLinks.remember(context, pkg, title, credit, metadata)
                }
            }
            val controllerIsPlaying = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
            if (!_uiState.value.isActivelyPlaying && !controllerIsPlaying) {
                if (isPlaceholderTitle(title)) return
                val cleanArtist = cleanArtistName(artist)
                val owner = sessionTrack
                val display = _uiState.value
                val changed = if (owner != null) {
                    !matchesSessionTrack(owner, title, cleanArtist, pkg)
                } else {
                    display.sourcePackage != pkg || !isSameTrack(title, cleanArtist, display.trackTitle, display.artist)
                }
                if (changed) finishCurrentTrackSession()
                val artwork = extractArtworkUrl(metadata, artist, title)
                if (!changed && owner != null && !isPlaceholderArtist(cleanArtist) && isPlaceholderArtist(owner.artist)) {
                    updateCurrentSessionDetails(title, cleanArtist, rawAlbum, pkg, isYt, artwork)
                }
                val cacheArtist = cleanArtist.ifBlank { artist }
                _uiState.update {
                    it.copy(trackTitle = title, artist = cleanArtist.ifBlank { if (changed) "" else it.artist }, album = rawAlbum,
                        sourcePackage = pkg, isYouTubeMusicSource = isYt,
                        artworkUrl = artwork ?: ArtworkResolver.peekMemoryCache(cacheArtist, title),
                        currentGenre = if (changed) GenreClassifier.classify(cleanArtist, title, rawAlbum) else it.currentGenre)
                }
                if (changed || (isPlaceholderArtist(display.artist) && !isPlaceholderArtist(cleanArtist))) {
                    val generation = activeSessionGeneration.get()
                    val revision = manualGenreRevision.get()
                    scope.launch {
                        val saved = repository.savedGenre(cleanArtist, title) ?: return@launch
                        _uiState.update { current ->
                            if (isCurrentSession(generation) && manualGenreRevision.get() == revision &&
                                current.sourcePackage == pkg && current.trackTitle == title && current.artist == cleanArtist
                            ) current.copy(currentGenre = saved) else current
                        }
                    }
                }
                updatePlaybackProgress(if (changed) 0L else getEstimatedPlaybackPositionMs())
                return
            }
            if (isPlaceholderTitle(title)) return
            if (_uiState.value.isActivelyPlaying) {
                reconcileActiveElapsedTime()
            }
            val pos = getEstimatedPlaybackPositionMs()
            if (_uiState.value.isActivelyPlaying && isSameTrack(title, artist, _uiState.value.trackTitle, _uiState.value.artist)) {
                if (checkAndHandleTrackLoop(pos, controller?.playbackState, "handleMetadata")) {
                    updatePlaybackProgress(pos)
                    return
                }
            }

            val cachedArtUrl = extractArtworkUrl(metadata, artist, title)

            onTrackDiscovered(title, artist, rawAlbum, pkg, isYt, directArtUrl = cachedArtUrl)
            updatePlaybackProgress(getEstimatedPlaybackPositionMs())
        }
    }

    private fun extractArtworkUrl(metadata: MediaMetadata?, artist: String, title: String): String? {
        if (metadata == null || isPlaceholderTitle(title)) return null
        val artUri = metadata.getString(MediaMetadata.METADATA_KEY_ART_URI)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)

        val cleanedArtist = cleanArtistName(artist)
        if (isPlaceholderArtist(cleanedArtist)) {
            return artUri
        }
        val existingCached = ArtworkResolver.peekMemoryCache(cleanedArtist, title)
        if (existingCached != null) {
            return existingCached
        }

        val artBitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        if (artBitmap != null) {
            scope.launch(Dispatchers.IO) {
                val cachedPath = ArtworkResolver.getCachedArtwork(context, cleanedArtist, title)
                    ?: ArtworkResolver.saveBitmapToCache(context, cleanedArtist, title, artBitmap)
                if (cachedPath != null) {
                    mainHandler.post {
                        if (isSameTrack(title, artist, _uiState.value.trackTitle, _uiState.value.artist)) {
                            _uiState.update { it.copy(artworkUrl = cachedPath) }
                            currentDbSessionId?.let { sid ->
                                enqueueDbWrite { repository.updateSessionArtwork(sid, cachedPath) }
                            }
                        }
                    }
                }
            }
        }
        return artUri
    }

    fun cleanArtistName(rawArtist: String?): String {
        if (rawArtist.isNullOrBlank()) return ""
        val cleaned = rawArtist
            .replace("• YouTube Music", "", ignoreCase = true)
            .replace("• YouTube", "", ignoreCase = true)
            .replace("YouTube Music", "", ignoreCase = true)
            .replace("• Spotify", "", ignoreCase = true)
            .replace("• Topic", "", ignoreCase = true)
            .replace("- Topic", "", ignoreCase = true)
            .replace(Regex("\\s+\\b(ft|feat|featuring)\\.?\\s+.*$", RegexOption.IGNORE_CASE), "")
            .trim()
        return if (isPlaceholderArtist(cleaned)) "" else cleaned
    }

    fun normalizeTrackTitle(title: String?): String {
        if (title.isNullOrBlank()) return ""
        var t = title.lowercase(Locale.ROOT)
        // Remove bracketed info like (Official Video), (feat. Artist), [Lyrics], etc.
        t = t.replace(Regex("\\((official|lyrics?|audio|video|visualizer|live|remix|remaster|hd|4k|ft|feat|featuring)[^\\)]*\\)", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("\\[(official|lyrics?|audio|video|visualizer|live|remix|remaster|hd|4k|ft|feat|featuring)[^\\]]*\\]", RegexOption.IGNORE_CASE), "")
        t = t.replace(Regex("\\s+\\b(ft|feat|featuring)\\.?\\s+.*$", RegexOption.IGNORE_CASE), "")

        val tags = listOf(
            "(official video)", "[official video]",
            "(official music video)", "[official music video]",
            "(official audio)", "[official audio]",
            "(audio)", "[audio]",
            "(lyrics)", "[lyrics]",
            "(lyric video)", "[lyric video]",
            "(visualizer)", "[visualizer]",
            "(music video)", "[music video]",
            "(live)", "[live]",
            "(remix)", "[remix]",
            "(remastered)", "[remastered]",
            "(hd)", "[hd]",
            "(4k)", "[4k]"
        )
        for (tag in tags) {
            t = t.replace(tag, "")
        }
        val normalized = t.replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), "").trim().replace(Regex("\\s+"), " ")
        return normalized.ifBlank { title.trim().lowercase(Locale.ROOT) }
    }

    fun normalizeArtistName(artist: String?): String {
        val cleaned = cleanArtistName(artist)
        if (cleaned.isBlank() || isPlaceholderArtist(cleaned)) return "unknown artist"
        val normalized = cleaned.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), "").trim().replace(Regex("\\s+"), " ")
        return normalized.ifBlank { cleaned.lowercase(Locale.ROOT) }
    }

    fun isSameTrack(t1: String?, a1: String?, t2: String?, a2: String?): Boolean {
        if (t1.isNullOrBlank() || t2.isNullOrBlank()) return false
        val normT1 = normalizeTrackTitle(t1)
        val normT2 = normalizeTrackTitle(t2)
        if (normT1.isBlank() || normT2.isBlank()) return false
        if (normT1 != normT2) return false

        val normA1 = normalizeArtistName(a1)
        val normA2 = normalizeArtistName(a2)
        if (normA1 == "unknown artist" || normA2 == "unknown artist") return true
        return normA1 == normA2
    }

    fun onTrackDiscovered(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean,
        directArtUrl: String? = null
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onTrackDiscovered(title, artist, album, pkg, isYt, directArtUrl) }
            return
        }
        // Strictly reject any YouTube Video playback
        if (YouTubeHelper.isYouTubeVideoPackage(pkg)) return
        if (YouTubeHelper.isYouTubeVideoNotification(pkg, title, artist, album)) return
        if (!acceptsPlayer(pkg)) return

        val currentTitle = sessionTrack?.title ?: _uiState.value.trackTitle.trim()
        val currentArtist = sessionTrack?.artist ?: _uiState.value.artist.trim()
        val currentPackage = sessionTrack?.sourcePackage ?: _uiState.value.sourcePackage
        val isCurrentlyPlaying = _uiState.value.isActivelyPlaying

        val cleanTitle = title.trim()
        // Deliberately no fallback to the raw artist here: strings like "YouTube Music"
        // (used as a display placeholder) must never be persisted as a real artist
        val cleanArtist = cleanArtistName(artist)
        val cleanAlbum = album.trim()

        val currentIsPlaceholder = isPlaceholderTitle(currentTitle)
        val newIsPlaceholder = isPlaceholderTitle(cleanTitle)

        if (newIsPlaceholder) {
            // Do not replace real track with placeholder
            return
        }

        // A paused session resumed after midnight must count toward the new day;
        // without this the Daily feed shows the carried track while the stored
        // sessionCount stays 0.
        checkDayRollover()

        val sameTrack = pkg == currentPackage && isSameTrack(cleanTitle, cleanArtist, currentTitle, currentArtist)

        if (sameTrack) {
            // Check if this same-track discovery event is a track repeat/loop!
            val posToCheck = getEstimatedPlaybackPositionMs()

            if (isCurrentlyPlaying && checkAndHandleTrackLoop(posToCheck, activeController?.playbackState, "onTrackDiscovered")) {
                return
            }

            if (!isCurrentlyPlaying && currentDbSessionId == null && !sessionAttachmentPending) {
                if (resumePendingShortSession(cleanTitle, cleanArtist, cleanAlbum, pkg, isYt, directArtUrl)) {
                    return
                }
                startNewTrackSession(cleanTitle, cleanArtist, cleanAlbum, pkg, isYt, directArtUrl)
                return
            }

            if (!isCurrentlyPlaying) {
                // Resume existing session
                _uiState.update {
                    it.copy(
                        isActivelyPlaying = true,
                        sourcePackage = pkg,
                        isYouTubeMusicSource = isYt,
                        artist = if (!isPlaceholderArtist(cleanArtist)) cleanArtist else it.artist,
                        artworkUrl = directArtUrl ?: it.artworkUrl
                    )
                }
                if (currentDbSessionId != null) {
                    val sid = currentDbSessionId!!
                    enqueueDbWrite { repository.reopenSession(sid) }
                }
                if (currentDbSessionId != null && countedDatesForCurrentSession.add(todayDay.date)) {
                    val anchor = todayDay
                    _uiState.update { it.copy(todaySessionCount = it.todaySessionCount + 1) }
                    enqueueDbWrite {
                        repository.incrementSessionCount(anchor.date, anchor.year, anchor.month, anchor.day, anchor.dayOfWeek)
                    }
                    convergeTodayCountFromDb(anchor.date)
                }
                if (currentDbSessionId != null) startTicker()
            } else {
                // Same track continuing, update album or details if missing
                _uiState.update {
                    it.copy(
                        trackTitle = cleanTitle,
                        artist = if (!isPlaceholderArtist(cleanArtist)) cleanArtist else it.artist,
                        album = cleanAlbum.ifBlank { it.album },
                        artworkUrl = directArtUrl ?: it.artworkUrl,
                        sourcePackage = pkg,
                        isYouTubeMusicSource = isYt
                    )
                }
            }

            sessionTrack = SessionTrack(cleanTitle, _uiState.value.artist, pkg)

            // YT Music exposes the title before the artist when a track is started
            // manually, so the session row is created with a blank artist. Backfill
            // the DB row once the real artist shows up; the UI copy above already
            // picks it up.
            if (!isPlaceholderArtist(cleanArtist) && isPlaceholderArtist(currentArtist) && currentDbSessionId != null) {
                val sid = currentDbSessionId!!
                val generation = activeSessionGeneration.get()
                val genreRevision = manualGenreRevision.get()
                scope.launch {
                    enqueueDbWrite { repository.updateSessionArtist(sid, cleanArtist) }.await()
                    repository.savedGenre(cleanArtist, cleanTitle)?.let { saved ->
                        if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                            _uiState.update { it.copy(currentGenre = saved) }
                        }
                    }
                    val metadataGenre = metadataForTrack(cleanTitle, cleanArtist, pkg)
                        ?.getString(MediaMetadata.METADATA_KEY_GENRE)
                    val resolved = MusicGenreResolver.resolveGenre(cleanArtist, cleanTitle, cleanAlbum, context, metadataGenre)
                    if (resolved.isNotBlank()) {
                        val effective = enqueueDbWrite { repository.updateSessionGenre(sid, resolved) }.await()
                        if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                            _uiState.update { it.copy(currentGenre = effective) }
                        }
                    }
                }
            }

            if (directArtUrl != null && currentDbSessionId != null) {
                val sid = currentDbSessionId!!
                enqueueDbWrite { repository.updateSessionArtwork(sid, directArtUrl) }
            }
            return
        }

        if (currentIsPlaceholder) {
            // Previous title was a placeholder, update current session in-place
            if (isCurrentlyPlaying && currentDbSessionId != null) {
                updateCurrentSessionDetails(cleanTitle, cleanArtist, cleanAlbum, pkg, isYt, directArtUrl)
            } else {
                startNewTrackSession(cleanTitle, cleanArtist, cleanAlbum, pkg, isYt, directArtUrl)
            }
        } else {
            // A genuine new song in playlist has started!
            finishCurrentTrackSession()
            startNewTrackSession(cleanTitle, cleanArtist, cleanAlbum, pkg, isYt, directArtUrl)
        }
    }

    private fun matchesSessionTrack(track: SessionTrack, title: String, artist: String, pkg: String): Boolean =
        track.sourcePackage == pkg && isSameTrack(title, artist, track.title, track.artist)

    private fun finishCurrentTrackSession() {
        reconcileActiveElapsedTime()
        stopTicker()
        flushPendingSecondsToDb()
        val seconds = _uiState.value.currentSessionSeconds
        currentDbSessionId?.let { sid ->
            closeSessionInDatabase(sid, seconds)
            if (seconds < 5L) discardShortSession(sid, seconds, allowResume = false)
        }
        activeSessionGeneration.incrementAndGet()
        currentDbSessionId = null
        sessionTrack = null
        sessionAttachmentPending = false
        currentSessionSecondsByDate.clear()
        countedDatesForCurrentSession.clear()
        currentSessionPlayCount = 1
        stableTrackDurationMs = 0L
        resetLoopTracking()
        _uiState.update { it.copy(currentSessionSeconds = 0L, trackPositionMs = 0L, trackDurationMs = 0L) }
    }

    private fun resumePendingShortSession(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean,
        directArtUrl: String?
    ): Boolean {
        val pending = pendingShortSessionDiscards.values
            .filter { matchesSessionTrack(it.track, title, artist, pkg) }
            .maxByOrNull { it.token }
            ?: return false
        if (pendingShortSessionDiscards.remove(pending.token) == null) return false

        activeSessionGeneration.incrementAndGet()
        currentDbSessionId = pending.sessionId
        sessionTrack = SessionTrack(title, artist, pkg)
        currentSessionDate = pending.sessionDate
        currentSessionSecondsByDate.clear()
        currentSessionSecondsByDate.putAll(pending.perDateSeconds)
        countedDatesForCurrentSession.clear()
        countedDatesForCurrentSession.addAll(pending.countedDates)
        _uiState.update {
            it.copy(
                isActivelyPlaying = true,
                trackTitle = title,
                artist = artist,
                album = album,
                sourcePackage = pkg,
                isYouTubeMusicSource = isYt,
                artworkUrl = directArtUrl ?: it.artworkUrl,
                currentSessionSeconds = pending.durationSeconds,
                todayTotalSeconds = it.todayTotalSeconds + (pending.perDateSeconds[todayDay.date] ?: 0L),
                todaySessionCount = it.todaySessionCount + if (todayDay.date in pending.countedDates) 1 else 0
            )
        }
        enqueueDbWrite { repository.reopenSession(pending.sessionId) }
        startTicker()
        return true
    }

    private fun startNewTrackSession(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean,
        directArtUrl: String? = null
    ) {
        val generation = activeSessionGeneration.incrementAndGet()
        sessionTrack = SessionTrack(title, artist, pkg)
        sessionAttachmentPending = true
        val genreRevision = manualGenreRevision.get()
        maxObservedPositionMs = 0L
        lastLoopDetectionTimestamp = -1L
        currentSessionPlayCount = 1
        stableTrackDurationMs = metadataForTrack(title, artist, pkg)
            ?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0L } ?: 0L

        val today = todayDay
        currentSessionDate = today.date
        currentSessionSecondsByDate.clear()
        currentSessionSecondsByDate[today.date] = 0L
        countedDatesForCurrentSession.clear()
        countedDatesForCurrentSession.add(today.date)
        stopTicker()

        val initialGenre = GenreClassifier.classify(artist, title, album)
        _uiState.update {
            it.copy(
                isActivelyPlaying = true,
                trackTitle = title,
                artist = artist,
                album = album,
                currentGenre = initialGenre,
                artworkUrl = directArtUrl,
                sourcePackage = pkg,
                isYouTubeMusicSource = isYt,
                currentSessionSeconds = 0L,
                trackPositionMs = 0L,
                trackDurationMs = stableTrackDurationMs
            )
        }

        scope.launch {
            val attachment = runCatching {
                enqueueDbWrite {
                    val resumed = repository.getRecentSessionsSync(20).firstOrNull {
                        it.isOpen && it.sourcePackage == pkg &&
                                it.endTime >= System.currentTimeMillis() - RESUME_WINDOW_MS &&
                                isSameTrack(title, artist, it.title, it.artist)
                    }
                    val candidate = if (resumed != null) {
                        val addedTodayCount = !PlaybackSessionDurations.includesDate(resumed, today.date)
                        if (addedTodayCount) {
                            repository.incrementSessionCount(
                                today.date,
                                today.year,
                                today.month,
                                today.day,
                                today.dayOfWeek
                            )
                        }
                        SessionAttachment(
                            sessionId = resumed.id,
                            carriedSeconds = resumed.durationSeconds,
                            playCount = resumed.playCount,
                            sessionDate = resumed.date,
                            created = false,
                            countedToday = addedTodayCount,
                            dailyDurations = resumed.dailyDurations
                        )
                    } else {
                        val sid = repository.startSession(
                            date = today.date,
                            year = today.year,
                            month = today.month,
                            title = title,
                            artist = artist,
                            album = album,
                            genre = initialGenre,
                            sourcePackage = pkg,
                            artworkUrl = directArtUrl
                        )
                        repository.incrementSessionCount(
                            today.date,
                            today.year,
                            today.month,
                            today.day,
                            today.dayOfWeek
                        )
                        SessionAttachment(
                            sessionId = sid,
                            carriedSeconds = 0L,
                            playCount = 1,
                            sessionDate = today.date,
                            created = true,
                            countedToday = true,
                            dailyDurations = null
                        )
                    }
                    val accepted = withContext(Dispatchers.Main.immediate) {
                        if (!isCurrentSession(generation)) return@withContext false
                        sessionAttachmentPending = false
                        currentDbSessionId = candidate.sessionId
                        currentSessionPlayCount = candidate.playCount
                        currentSessionDate = candidate.sessionDate
                        val liveToday = todayDay
                        val rolledOverDuringAttach = liveToday.date != today.date
                        currentSessionSecondsByDate.clear()
                        val restoredDurations = PlaybackSessionDurations.parse(candidate.dailyDurations)
                        if (restoredDurations.isEmpty()) {
                            currentSessionSecondsByDate[candidate.sessionDate] = candidate.carriedSeconds
                        } else {
                            currentSessionSecondsByDate.putAll(restoredDurations)
                        }
                        currentSessionSecondsByDate.putIfAbsent(today.date, 0L)
                        countedDatesForCurrentSession.clear()
                        countedDatesForCurrentSession.addAll(currentSessionSecondsByDate.keys)
                        countedDatesForCurrentSession.add(candidate.sessionDate)
                        currentSessionSecondsByDate.putIfAbsent(liveToday.date, 0L)
                        val shouldCountLiveToday = if (rolledOverDuringAttach) {
                            countedDatesForCurrentSession.add(liveToday.date)
                        } else {
                            candidate.countedToday
                        }

                        _uiState.update {
                            it.copy(
                                currentSessionSeconds = candidate.carriedSeconds,
                                todaySessionCount = if (shouldCountLiveToday) it.todaySessionCount + 1 else it.todaySessionCount
                            )
                        }
                        if (rolledOverDuringAttach && shouldCountLiveToday) {
                            enqueueDbWrite {
                                repository.incrementSessionCount(
                                    liveToday.date,
                                    liveToday.year,
                                    liveToday.month,
                                    liveToday.day,
                                    liveToday.dayOfWeek
                                )
                            }
                            convergeTodayCountFromDb(liveToday.date)
                        } else if (candidate.countedToday) {
                            convergeTodayCountFromDb(today.date)
                        }
                        if (_uiState.value.isActivelyPlaying) startTicker()
                        true
                    }
                    if (!accepted) {
                        if (candidate.created) repository.deleteSession(candidate.sessionId)
                        if (candidate.countedToday) repository.decrementSessionCount(today.date)
                        null
                    } else candidate
                }.await()
            }.getOrElse {
                if (isCurrentSession(generation)) {
                    sessionAttachmentPending = false
                    _uiState.update { state -> state.copy(isActivelyPlaying = false) }
                }
                Log.w(TAG, "Unable to attach playback session: ${it.message}")
                return@launch
            } ?: return@launch

            if (!isCurrentSession(generation)) return@launch

            if (!isPlaceholderTitle(title)) {
                val latestArtist = _uiState.value.takeIf { isSameTrack(title, artist, it.trackTitle, it.artist) }
                    ?.artist?.takeUnless { isPlaceholderArtist(it) } ?: artist
                if (latestArtist != artist) {
                    enqueueDbWrite { repository.updateSessionArtist(attachment.sessionId, latestArtist) }.await()
                }
                repository.savedGenre(latestArtist, title)?.let { saved ->
                    if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                        _uiState.update { it.copy(currentGenre = saved) }
                    }
                }
                val metadataGenre = metadataForTrack(title, latestArtist, pkg)
                    ?.getString(MediaMetadata.METADATA_KEY_GENRE)
                val resolvedGenre = MusicGenreResolver.resolveGenre(latestArtist, title, album, context, metadataGenre)
                if (resolvedGenre.isNotBlank()) {
                    val effective = enqueueDbWrite { repository.updateSessionGenre(attachment.sessionId, resolvedGenre) }.await()
                    if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                        _uiState.update { it.copy(currentGenre = effective) }
                    }
                }

                val resolvedArt = ArtworkResolver.resolveArtwork(context, latestArtist, title, directArtUrl)
                if (isCurrentSession(generation) && !resolvedArt.isNullOrBlank() && resolvedArt != directArtUrl) {
                    _uiState.update { it.copy(artworkUrl = resolvedArt) }
                    enqueueDbWrite { repository.updateSessionArtwork(attachment.sessionId, resolvedArt) }.await()
                }
            }
        }
    }

    private fun metadataForTrack(title: String, artist: String, pkg: String): MediaMetadata? {
        val controller = activeController ?: return null
        if (controller.packageName != pkg) return null
        val metadata = controller.metadata ?: return null
        return metadata.takeIf {
            isSameTrack(title, artist, it.getString(MediaMetadata.METADATA_KEY_TITLE),
                it.getString(MediaMetadata.METADATA_KEY_ARTIST))
        }
    }

    private fun getEstimatedPlaybackPositionMs(): Long {
        val current = _uiState.value
        if (metadataForTrack(current.trackTitle, current.artist, current.sourcePackage) == null) return -1L
        val state = activeController?.playbackState ?: return -1L
        if (state.position < 0L || state.state != PlaybackState.STATE_PLAYING) return state.position
        val updateTime = state.lastPositionUpdateTime
        if (updateTime <= 0L) return state.position
        val timeDelta = (SystemClock.elapsedRealtime() - updateTime).coerceAtLeast(0L)
        val speed = if (state.playbackSpeed > 0f) state.playbackSpeed else 1.0f
        return (state.position + (timeDelta * speed).toLong()).coerceAtLeast(0L)
    }

    /**
     * Tracks the largest duration reported for the current track. YT Music
     * occasionally reports a shrinking duration mid-track while position keeps
     * growing; those backwards samples are ignored so progress rendering and
     * loop detection never reason from bad input.
     */
    private fun observeDurationSample(rawMs: Long): Long {
        if (rawMs > 0L && (stableTrackDurationMs <= 0L || rawMs >= stableTrackDurationMs)) {
            stableTrackDurationMs = rawMs
        }
        return stableTrackDurationMs
    }

    /**
     * Publishes the live track position and duration to the UI so the live
     * tracking card can render a moving playback timeline. Position comes from
     * the same estimate the loop detector uses; while paused the values freeze
     * because the ticker only runs during active playback. Position is clamped
     * at the stable duration so a flapping metadata shrink can never render a
     * position past the end of the track.
     */
    private fun updatePlaybackProgress(positionMs: Long) {
        val current = _uiState.value
        val rawDurationMs = metadataForTrack(current.trackTitle, current.artist, current.sourcePackage)
            ?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val durationMs = observeDurationSample(rawDurationMs)
        val clampedPos = if (durationMs > 0L) {
            positionMs.coerceIn(0L, durationMs)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        _uiState.update {
            it.copy(
                trackPositionMs = clampedPos,
                trackDurationMs = durationMs.coerceAtLeast(0L)
            )
        }
    }

    /**
     * Detects when the currently playing track loops and restarts from the beginning.
     * A loop is absorbed into the current session: listening time keeps accumulating
     * and no new play is recorded, so repeated tracks never duplicate in the feed.
     * Returns true when a loop was detected so callers skip new-track handling.
     */
    fun checkAndHandleTrackLoop(
        controllerPosMs: Long,
        state: PlaybackState?,
        triggerSource: String
    ): Boolean {
        if (!_uiState.value.isActivelyPlaying || controllerPosMs < 0L) return false
        if (isPlaceholderTitle(_uiState.value.trackTitle)) return false

        val now = elapsedRealtimeProvider()
        if (lastLoopDetectionTimestamp >= 0L && (now - lastLoopDetectionTimestamp) in 0L until 5000L) {
            // Debounce loop triggers within 5 seconds
            return false
        }

        val sessionSec = _uiState.value.currentSessionSeconds
        val current = _uiState.value
        val rawDurationMs = metadataForTrack(current.trackTitle, current.artist, current.sourcePackage)
            ?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0L } ?: -1L
        // Backwards-moving durations mid-track are metadata flaps, not real
        // track changes; the stable maximum keeps loop reasoning honest.
        val durationMs = if (rawDurationMs > 0L) observeDurationSample(rawDurationMs) else stableTrackDurationMs.takeIf { it > 0L } ?: -1L

        // Update maximum position reached during this loop iteration
        if (controllerPosMs > maxObservedPositionMs) {
            maxObservedPositionMs = controllerPosMs
        }

        // Loop detection criteria:
        // 1. Position-based rewind: We have progressed at least 15s (or >= 60% of track),
        //    and position suddenly jumps back to near beginning (0..6s).
        val minPositionThresholdMs = if (durationMs > 0L) {
            minOf(20_000L, (durationMs * 0.60f).toLong()).coerceAtLeast(10_000L)
        } else {
            15_000L
        }

        val isPositionRewoundToStart = durationMs <= 0L &&
                maxObservedPositionMs >= minPositionThresholdMs &&
                controllerPosMs in 0L..6_000L &&
                sessionSec >= 15L

        // 2. Duration-based wrap: Session time reached or exceeded the track duration,
        //    and position is near the beginning (0..8s).
        //    maxObservedPositionMs > 8s proves the position has left the near-start
        //    band since the previous loop; without it the per-second ticker re-fires
        //    here for ~8s after every wrap (sessionSec keeps accumulating across
        //    loops) and records the same loop twice.
        val effectiveDurationSec = if (durationMs > 0L) durationMs / 1000L else 0L
        val isDurationWrap = durationMs in 15_000L..1_800_000L &&
                sessionSec >= (effectiveDurationSec - 3L) &&
                maxObservedPositionMs > 8_000L &&
                controllerPosMs in 0L..8_000L

        // 3. Significant rewind when position was near end (> 80% of song) and dropped below 10s
        val isNearEndRewind = durationMs > 15_000L &&
                maxObservedPositionMs >= (durationMs * 0.80f).toLong() &&
                controllerPosMs <= 10_000L &&
                sessionSec >= (effectiveDurationSec - 3L)

        if (isPositionRewoundToStart || isDurationWrap || isNearEndRewind) {
            Log.d(TAG, "Track loop absorbed into current session via $triggerSource (pos=$controllerPosMs, maxPos=$maxObservedPositionMs, sessionSec=$sessionSec, durationMs=$durationMs)")
            resetLoopTracking()
            recordLoop()
            return true
        }

        return false
    }

    /**
     * Counts a detected loop as an additional play of the current track and
     * persists it to the session row so grouping can show repeat labels like
     * "3x". Loop detection needs at least 12s of session time, by which point
     * the session row always exists.
     */
    private fun recordLoop() {
        currentSessionPlayCount++
        currentDbSessionId?.let { sid ->
            enqueueDbWrite { repository.incrementSessionPlayCount(sid) }
        }
    }

    private fun resetLoopTracking() {
        maxObservedPositionMs = 0L
        lastLoopDetectionTimestamp = elapsedRealtimeProvider()
    }

    private fun updateCurrentSessionDetails(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean,
        directArtUrl: String? = null
    ) {
        sessionTrack = SessionTrack(title, artist, pkg)
        val initialGenre = GenreClassifier.classify(artist, title, album)

        _uiState.update {
            it.copy(
                trackTitle = title,
                artist = artist,
                album = album,
                currentGenre = initialGenre,
                artworkUrl = directArtUrl ?: it.artworkUrl,
                sourcePackage = pkg,
                isYouTubeMusicSource = isYt
            )
        }

        val sid = currentDbSessionId
        val generation = activeSessionGeneration.get()
        val genreRevision = manualGenreRevision.get()
        scope.launch {
            if (sid != null) {
                val effective = enqueueDbWrite {
                    repository.updateSessionDetails(sid, title, artist, album, initialGenre, directArtUrl)
                }.await()
                if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                    _uiState.update { it.copy(currentGenre = effective) }
                }
            }
            val metadataGenre = metadataForTrack(title, artist, pkg)
                ?.getString(MediaMetadata.METADATA_KEY_GENRE)
            val resolvedGenre = MusicGenreResolver.resolveGenre(artist, title, album, context, metadataGenre)
            if (resolvedGenre.isNotBlank()) {
                if (sid != null) {
                    val effective = enqueueDbWrite { repository.updateSessionGenre(sid, resolvedGenre) }.await()
                    if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                        _uiState.update { it.copy(currentGenre = effective) }
                    }
                } else if (isCurrentSession(generation) && manualGenreRevision.get() == genreRevision) {
                    _uiState.update { it.copy(currentGenre = resolvedGenre) }
                }
            }
            val resolvedArt = ArtworkResolver.resolveArtwork(context, artist, title, directArtUrl)
            if (isCurrentSession(generation) && !resolvedArt.isNullOrBlank()) {
                _uiState.update { it.copy(artworkUrl = resolvedArt) }
                if (sid != null) {
                    enqueueDbWrite { repository.updateSessionArtwork(sid, resolvedArt) }.await()
                }
            }
        }
    }

    private fun isYouTubePackage(pkg: String): Boolean {
        return YouTubeHelper.isYouTubeMusic(pkg)
    }

    fun isPlaceholderTitle(title: String?): Boolean {
        if (title.isNullOrBlank()) return true
        val lower = title.lowercase(Locale.ROOT).trim()
        return lower == "no music playing" ||
                lower == "youtube music" ||
                lower == "music track" ||
                lower == "waiting for youtube music" ||
                lower == "background audio active" ||
                lower == "background music playing" ||
                lower == "media player" ||
                lower == "youtube music track" ||
                lower == "syncing track info..." ||
                lower == "detecting..." ||
                lower == "detecting track..." ||
                lower == "unknown track"
    }

    fun isPlaceholderArtist(artist: String?): Boolean {
        if (artist.isNullOrBlank()) return true
        val lower = artist.lowercase(Locale.ROOT).trim()
        return lower == "waiting for youtube music" ||
                lower == "media player" ||
                lower == "unknown artist"
    }

    fun onPlaybackStarted(
        title: String,
        artist: String,
        album: String,
        pkg: String,
        isYt: Boolean
    ) {
        onTrackDiscovered(title, artist, album, pkg, isYt)
    }

    /**
     * Removes a discarded (< 5s) session and rolls back the seconds it already
     * contributed to daily stats and the live "today" counter, so skipped tracks
     * and ghost sessions do not inflate listening time. Sessions that played
     * across midnight contributed to more than one day; each day rolls back
     * only what it received.
     */
    private fun discardShortSession(sid: Long, seconds: Long, allowResume: Boolean = true) {
        val sessionDate = currentSessionDate
        val perDate = currentSessionSecondsByDate.toMap()
        val mappedSum = perDate.values.sum()
        // Pre-restart seconds of a resumed session were never tracked in the
        // map; they belong to the start date this process did not observe.
        val untracked = (seconds - mappedSum).coerceAtLeast(0L)
        val counted = countedDatesForCurrentSession.toSet()
        val pending = if (allowResume) {
            PendingShortSessionDiscard(
                token = shortSessionDiscardToken.incrementAndGet(),
                track = sessionTrack ?: SessionTrack(_uiState.value.trackTitle, _uiState.value.artist, _uiState.value.sourcePackage),
                sessionId = sid,
                sessionDate = sessionDate,
                durationSeconds = seconds,
                perDateSeconds = perDate,
                countedDates = counted
            ).also { pendingShortSessionDiscards[it.token] = it }
        } else {
            null
        }
        currentDbSessionId = null
        currentSessionSecondsByDate.clear()
        countedDatesForCurrentSession.clear()

        enqueueDbWrite {
            if (pending != null && pendingShortSessionDiscards.remove(pending.token) == null) {
                return@enqueueDbWrite false
            }
            repository.deleteSession(sid)
            for ((date, secs) in perDate) {
                if (secs > 0L) repository.subtractListeningTime(date, secs)
            }
            if (untracked > 0L) repository.subtractListeningTime(sessionDate, untracked)
            for (date in counted) {
                repository.decrementSessionCount(date)
            }
            true
        }

        _uiState.update {
            val todayRollback = (perDate[todayDay.date] ?: 0L) +
                    if (sessionDate == todayDay.date) untracked else 0L
            it.copy(
                todayTotalSeconds = (it.todayTotalSeconds - todayRollback).coerceAtLeast(0L),
                todaySessionCount = (if (todayDay.date in counted) {
                    it.todaySessionCount - 1
                } else {
                    it.todaySessionCount
                }).coerceAtLeast(0)
            )
        }
    }

    fun onPlaybackPausedOrStopped() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { onPlaybackPausedOrStopped() }
            return
        }

        if (!_uiState.value.isActivelyPlaying && !sessionAttachmentPending && currentDbSessionId == null) return

        reconcileActiveElapsedTime()
        stopTicker()
        flushPendingSecondsToDb()

        val sessionTotalSec = _uiState.value.currentSessionSeconds
        val sid = currentDbSessionId
        if (sid != null) {
            closeSessionInDatabase(sid, sessionTotalSec)
        }
        activeSessionGeneration.incrementAndGet()
        sessionAttachmentPending = false
        if (sessionTotalSec < 5L && sid != null) {
            // Discard session shorter than 5 seconds (ghost/skip)
            discardShortSession(sid, sessionTotalSec, allowResume = true)
            _uiState.update {
                it.copy(
                    isActivelyPlaying = false,
                    currentSessionSeconds = 0L
                )
            }
        } else {
            // Keep currentSessionSeconds so looping or unpausing resumes seamlessly without resetting timer!
            _uiState.update {
                it.copy(
                    isActivelyPlaying = false
                )
            }
        }
    }

    private fun creditElapsedSeconds(seconds: Long) {
        if (seconds <= 0L) return
        // Increments run inside update so a concurrent DB reload's
        // write can never be reverted by a stale-base copy
        _uiState.update {
            it.copy(
                currentSessionSeconds = it.currentSessionSeconds + seconds,
                todayTotalSeconds = it.todayTotalSeconds + seconds
            )
        }
        pendingSecondsForDb.addAndGet(seconds)
    }

    /**
     * Reconciles active playback time using monotonic [SystemClock.elapsedRealtime]
     * so screen-off audio offload or delayed coroutine wakeups still credit the
     * full elapsed listening duration. Splits credits across midnight when the
     * calendar date changes between ticks.
     */
    private fun reconcileActiveElapsedTime(): Long {
        if (!_uiState.value.isActivelyPlaying || lastTickElapsedRealtimeMs < 0L) {
            return 0L
        }
        val nowElapsed = elapsedRealtimeProvider()
        val deltaMs = (nowElapsed - lastTickElapsedRealtimeMs).coerceAtLeast(0L)
        lastTickElapsedRealtimeMs = nowElapsed

        val totalMs = accumulatedSubSecondMs + deltaMs
        val secondsToAdd = totalMs / 1_000L
        accumulatedSubSecondMs = totalMs % 1_000L
        if (secondsToAdd <= 0L) return 0L

        val nowDay = currentDayKey()
        if (nowDay.date == todayDay.date) {
            creditElapsedSeconds(secondsToAdd)
        } else {
            val nowWallMs = System.currentTimeMillis()
            val afterMidnightSeconds = ((nowWallMs - startOfDayMillis(nowDay)).coerceAtLeast(0L) / 1_000L)
                .coerceAtMost(secondsToAdd)
            val beforeMidnightSeconds = (secondsToAdd - afterMidnightSeconds).coerceAtLeast(0L)
            creditElapsedSeconds(beforeMidnightSeconds)
            checkDayRollover(reconcileFirst = false)
            creditElapsedSeconds(afterMidnightSeconds)
        }
        return secondsToAdd
    }

    private fun startTicker() {
        tickerJob?.cancel()
        lastTickElapsedRealtimeMs = elapsedRealtimeProvider()
        accumulatedSubSecondMs = 0L
        tickerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                reconcileActiveElapsedTime()
                checkDayRollover(reconcileFirst = false)

                // Check for real-time track looping/repeating during active playback.
                // The ticker shares the main dispatcher with playback and metadata callbacks.
                val position = getEstimatedPlaybackPositionMs()
                checkAndHandleTrackLoop(position, activeController?.playbackState, "ticker")
                updatePlaybackProgress(position)

                // Every 5 seconds, flush to DB to prevent SQLite disk thrashing while keeping data fresh
                if (pendingSecondsForDb.get() >= 5) {
                    flushPendingSecondsToDb()
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
        lastTickElapsedRealtimeMs = -1L
        accumulatedSubSecondMs = 0L
    }

    /**
     * Writes pending seconds to the daily stats row for the anchor day
     * (todayDay), which is still the day the seconds were listened on: the
     * rollover re-anchors it only after draining the buffer, and the pause /
     * 5-second flushes run on the anchor they ticked under. getAndSet(0) is
     * atomic so concurrent flushes (ticker, pause, rollover) can never
     * double-count.
     */
    private fun flushPendingSecondsToDb() {
        val secToSave = pendingSecondsForDb.getAndSet(0L)
        if (secToSave <= 0L) return
        val anchor = todayDay
        val sessionId = currentDbSessionId
        val sessionTotalSec = _uiState.value.currentSessionSeconds
        currentSessionSecondsByDate.merge(anchor.date, secToSave) { a, b -> a + b }
        val dailyDurations = PlaybackSessionDurations.encode(currentSessionSecondsByDate.toMap())

        enqueueDbWrite {
            repository.addListeningTime(
                date = anchor.date,
                year = anchor.year,
                month = anchor.month,
                day = anchor.day,
                dayOfWeek = anchor.dayOfWeek,
                additionalSeconds = secToSave
            )
            if (sessionId != null) {
                repository.updateSession(
                    sessionId = sessionId,
                    endTime = System.currentTimeMillis(),
                    durationSeconds = sessionTotalSec,
                    dailyDurations = dailyDurations
                )
            }
        }
    }

    private fun closeSessionInDatabase(sessionId: Long, durationSeconds: Long) {
        val dailyDurations = PlaybackSessionDurations.encode(currentSessionSecondsByDate.toMap())
        enqueueDbWrite {
            repository.updateSession(
                sessionId = sessionId,
                endTime = System.currentTimeMillis(),
                durationSeconds = durationSeconds,
                dailyDurations = dailyDurations,
                closeSession = true
            )
        }
    }

    /**
     * Simulates the current active track looping (useful for automated testing and UI verification).
     * A loop stays inside the current session and counts as an additional play.
     */
    fun simulateTrackLoop() {
        if (!_uiState.value.isActivelyPlaying) return
        resetLoopTracking()
        recordLoop()
    }

    private data class DayKey(
        val date: String,
        val year: Int,
        val month: Int,
        val day: Int,
        val dayOfWeek: Int
    )

    private fun currentDayKey(): DayKey {
        val cal = Calendar.getInstance()
        return DayKey(
            date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time),
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        )
    }

    private fun startOfDayMillis(day: DayKey): Long =
        Calendar.getInstance().apply {
            set(Calendar.YEAR, day.year)
            set(Calendar.MONTH, day.month - 1)
            set(Calendar.DAY_OF_MONTH, day.day)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Suppress("StaticFieldLeak")
    companion object {
        private const val TAG = "MusicTrackerEngine"
        private const val PREFS_NAME = "tracker_settings"
        private const val KEY_DAILY_GOAL_MINUTES = "daily_goal_minutes"
        private const val DEFAULT_DAILY_GOAL_MINUTES = 60

        // How long after a session's last DB flush a process restart may still
        // reattach to it instead of starting a duplicate session
        private const val RESUME_WINDOW_MS = 120_000L

        @Volatile
        @Suppress("StaticFieldLeak")
        private var INSTANCE: MusicTrackerEngine? = null

        fun getInstance(context: Context, repository: MusicTrackerRepository): MusicTrackerEngine {
            return INSTANCE ?: synchronized(this) {
                val instance = MusicTrackerEngine(context.applicationContext, repository)
                INSTANCE = instance
                instance
            }
        }

        fun getExisting(): MusicTrackerEngine? = INSTANCE
    }
}
