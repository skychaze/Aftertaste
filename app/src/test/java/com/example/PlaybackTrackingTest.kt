package com.example

import android.app.Application
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Looper
import android.os.SystemClock
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.MusicTrackerRepository
import com.example.data.PlaybackSessionDurations
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreTags
import com.example.tracker.MusicTrackerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowMediaController
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackTrackingTest {
    @Test
    fun spotifyTracksByDefaultWhileVideoAndOtherAppsAreExcluded() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        val session = MediaSession(context, "Spotify default")
        try {
            runCurrent()
            val controller = controller(context, session)
            val shadow = shadowOf(controller)
            seedResolvers(context, "Song A", "Artist A")
            publishMetadata(shadow, "Song A", "Artist A", 180_000L, notify = false)
            publishState(shadow, PlaybackState.STATE_PLAYING, 0L)
            session.isActive = true
            for (pkg in listOf("com.google.android.youtube", "com.amazon.mp3")) {
                shadow.setPackageName(pkg)
                engine.onSingleControllerFromNotification(controller)
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(engine.uiState.value.isActivelyPlaying)
            }
            shadow.setPackageName("com.spotify.music")
            engine.onSingleControllerFromNotification(controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            assertEquals("com.spotify.music", engine.uiState.value.sourcePackage)
            assertFalse(engine.uiState.value.isYouTubeMusicSource)
            assertTrue(engine.getCurrentDbSessionId() != null)
            advancePlayback(6)
            assertTrue(engine.uiState.value.currentSessionSeconds >= 5L)
            publishMetadata(shadow, "Advertisement", "Spotify", 30_000L)
            assertFalse(engine.uiState.value.isActivelyPlaying)
            assertEquals("Song A", engine.uiState.value.trackTitle)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `seek buffering and new metadata create independent playback sessions`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Playback tracking")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        val transportShadow = shadowOf(controller.transportControls)
        seedResolvers(context, "Song A", "Artist A")
        seedResolvers(context, "Song B", "Artist B")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(controllerShadow, "Song A", "Artist A", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            val songASessionId = engine.getCurrentDbSessionId() ?: error("Song A session was not attached")
            advancePlayback(5)
            assertTrue(engine.uiState.value.currentSessionSeconds >= 5L)
            assertTrue(engine.uiState.value.trackPositionMs > 0L)

            engine.seekTo(150_000L)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(150_000L, transportShadow.seekToPositionMs)
            publishState(controllerShadow, PlaybackState.STATE_BUFFERING, 150_000L)

            publishMetadata(controllerShadow, "Song B", "Artist B", 180_000L)
            publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
            runCurrent()
            settle(engine)

            val songBSessionId = engine.getCurrentDbSessionId() ?: error("Song B session was not attached")
            assertNotEquals(songASessionId, songBSessionId)
            assertEquals("Song B", engine.uiState.value.trackTitle)
            assertEquals(180_000L, engine.uiState.value.trackDurationMs)

            advancePlayback(5)
            assertTrue(engine.uiState.value.currentSessionSeconds >= 5L)
            assertTrue(engine.uiState.value.trackPositionMs in 1L..180_000L)
            publishState(controllerShadow, PlaybackState.STATE_STOPPED, engine.uiState.value.trackPositionMs)
            runCurrent()
            settle(engine)

            val rows = database.musicTrackerDao().getAllSessionsSync().sortedBy { it.id }
            assertEquals(listOf("Song A", "Song B"), rows.map { it.title })
            assertTrue(rows.all { it.durationSeconds >= 5L && !it.isOpen })
            assertTrue(rows.all {
                PlaybackSessionDurations.parse(it.dailyDurations).values.sum() == it.durationSeconds
            })
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `buffering continuation keeps the same track session and accumulated seconds`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Buffering continuation")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Same Song", "Same Artist")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(controllerShadow, "Same Song", "Same Artist", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            val originalSessionId = engine.getCurrentDbSessionId() ?: error("Session was not attached")
            advancePlayback(3)
            publishState(controllerShadow, PlaybackState.STATE_BUFFERING, 25_000L)
            val secondsBeforeBuffer = engine.uiState.value.currentSessionSeconds
            advancePlayback(2)
            assertEquals(secondsBeforeBuffer, engine.uiState.value.currentSessionSeconds)
            publishState(controllerShadow, PlaybackState.STATE_PLAYING, 25_000L)
            runCurrent()
            settle(engine)

            advancePlayback(3)
            publishState(controllerShadow, PlaybackState.STATE_STOPPED, 28_000L)
            runCurrent()
            settle(engine)

            assertEquals(originalSessionId, engine.getCurrentDbSessionId())
            val row = database.musicTrackerDao().getAllSessionsSync().single()
            assertEquals("Same Song", row.title)
            assertTrue(row.durationSeconds >= 5L)
            assertTrue(!row.isOpen)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `queued seek is rejected after the visible track changes`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Stale seek")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "First Song", "First Artist")
        seedResolvers(context, "夜に駆ける", "YOASOBI")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(controllerShadow, "First Song", "First Artist", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            publishMetadata(controllerShadow, "Second Song", "Second Artist", 180_000L, notify = false)
            engine.seekTo(120_000L)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(0L, shadowOf(controller.transportControls).seekToPositionMs)

            publishMetadata(controllerShadow, "夜に駆ける", "YOASOBI", 180_000L)
            runCurrent()
            settle(engine)
            assertEquals("夜に駆ける", engine.uiState.value.trackTitle)
            engine.seekTo(90_000L)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(90_000L, shadowOf(controller.transportControls).seekToPositionMs)
            publishMetadata(controllerShadow, "夜に駆ける", "YOASOBI", 120_000L, notify = false)
            engine.seekTo(150_000L)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            assertEquals(119_999L, shadowOf(controller.transportControls).seekToPositionMs)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `pause and resume during attachment keeps one session`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Pending attachment")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Pending Song", "Pending Artist")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(controllerShadow, "Pending Song", "Pending Artist", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(engine.uiState.value.isActivelyPlaying)
            assertEquals(null, engine.getCurrentDbSessionId())

            publishState(controllerShadow, PlaybackState.STATE_PAUSED, 0L)
            publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
            assertTrue(engine.uiState.value.isActivelyPlaying)
            assertEquals(null, engine.getCurrentDbSessionId())

            runCurrent()
            settle(engine)
            val sessionId = engine.getCurrentDbSessionId() ?: error("Pending session was not attached")
            val row = database.musicTrackerDao().getAllSessionsSync().single()
            assertEquals(sessionId, row.id)
            assertEquals("Pending Song", row.title)
            assertTrue(row.isOpen)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `notification track change waits for matching controller timeline`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Notification timeline")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Old Song", "Old Artist")
        seedResolvers(context, "New Song", "New Artist")
        publishMetadata(controllerShadow, "Old Song", "Old Artist", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 100_000L)
        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            engine.onTrackDiscovered("New Song", "New Artist", "", controller.packageName, true)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            advancePlayback(1)
            assertEquals("New Song", engine.uiState.value.trackTitle)
            assertEquals(0L, engine.uiState.value.trackDurationMs)
            assertEquals(0L, engine.uiState.value.trackPositionMs)

            publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
            publishMetadata(controllerShadow, "New Song", "New Artist", 180_000L)
            runCurrent()
            settle(engine)
            assertEquals(180_000L, engine.uiState.value.trackDurationMs)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `elapsed realtime reconciliation credits full duration across ticker sleep gap`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        var fakeElapsedMs = 10_000L
        engine.elapsedRealtimeProvider = { fakeElapsedMs }
        runCurrent()
        val session = MediaSession(context, "Sleep reconciliation")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Sleep Song", "Sleep Artist")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(controllerShadow, "Sleep Song", "Sleep Artist", 240_000L)
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            assertTrue(engine.getCurrentDbSessionId() != null)

            // Simulate 2 minutes of screen-off audio offload with no ticker wakeups
            fakeElapsedMs += 120_000L
            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(120L, engine.uiState.value.currentSessionSeconds)
            assertEquals(120L, engine.uiState.value.todayTotalSeconds)

            // Simulate another 45 seconds before playback stops without an intervening tick
            fakeElapsedMs += 45_000L
            publishState(controllerShadow, PlaybackState.STATE_STOPPED, 165_000L)
            runCurrent()
            settle(engine)

            assertEquals(165L, engine.uiState.value.currentSessionSeconds)
            val row = database.musicTrackerDao().getAllSessionsSync().single()
            assertEquals(165L, row.durationSeconds)
            assertFalse(row.isOpen)
            assertEquals(165L, PlaybackSessionDurations.parse(row.dailyDurations).values.sum())
            assertEquals(165L, database.musicTrackerDao().getDailyStatSync(row.date)?.totalPlayTimeSeconds)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `handleMetadata starts tracking when STATE_PLAYING arrives before real metadata`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Late metadata")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Late Metadata Song", "Late Artist")
        publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
        session.isActive = true

        try {
            invoke(engine, "switchActiveController", controller)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            assertFalse(engine.uiState.value.isActivelyPlaying)
            assertEquals(null, engine.getCurrentDbSessionId())

            publishMetadata(controllerShadow, "Late Metadata Song", "Late Artist", 210_000L)
            runCurrent()
            settle(engine)

            assertTrue(engine.uiState.value.isActivelyPlaying)
            assertEquals("Late Metadata Song", engine.uiState.value.trackTitle)
            assertTrue(engine.getCurrentDbSessionId() != null)
            advancePlayback(2)
            assertTrue(engine.uiState.value.currentSessionSeconds >= 2L)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `evaluateControllers attaches to buffering session and tracks once playing`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val session = MediaSession(context, "Buffering start")
        val controller = controller(context, session)
        val controllerShadow = shadowOf(controller)
        seedResolvers(context, "Buffered Start", "Buffered Artist")
        publishMetadata(controllerShadow, "Buffered Start", "Buffered Artist", 200_000L, notify = false)
        publishState(controllerShadow, PlaybackState.STATE_BUFFERING, 0L)
        session.isActive = true

        try {
            engine.onSessionsChangedFromService(listOf(controller))
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            assertFalse(engine.uiState.value.isActivelyPlaying)
            assertEquals("Buffered Start", engine.uiState.value.trackTitle)

            publishState(controllerShadow, PlaybackState.STATE_PLAYING, 0L)
            runCurrent()
            settle(engine)

            assertTrue(engine.uiState.value.isActivelyPlaying)
            assertTrue(engine.getCurrentDbSessionId() != null)
        } finally {
            session.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `single controller notification from another app does not wipe active playing controller`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()
        val ytSession = MediaSession(context, "YT Music active")
        val ytController = controller(context, ytSession)
        val ytShadow = shadowOf(ytController)
        val spotifySession = MediaSession(context, "Spotify paused")
        val spotifyController = MediaController(context, spotifySession.sessionToken).also {
            shadowOf(it).setPackageName("com.spotify.music")
        }
        val spotifyShadow = shadowOf(spotifyController)
        val browserSession = MediaSession(context, "Browser media")
        val browserController = MediaController(context, browserSession.sessionToken).also {
            shadowOf(it).setPackageName("com.android.chrome")
        }
        seedResolvers(context, "Active YT Song", "YT Artist")
        engine.setFilterOnlyYouTubeMusic(false)
        publishMetadata(ytShadow, "Active YT Song", "YT Artist", 240_000L, notify = false)
        publishState(ytShadow, PlaybackState.STATE_PLAYING, 0L)
        publishMetadata(spotifyShadow, "Paused Spotify Song", "Spotify Artist", 180_000L, notify = false)
        publishState(spotifyShadow, PlaybackState.STATE_PAUSED, 30_000L)
        ytSession.isActive = true
        spotifySession.isActive = true
        browserSession.isActive = true

        try {
            engine.onSessionsChangedFromService(listOf(ytController))
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)
            val ytSessionId = engine.getCurrentDbSessionId() ?: error("YT Music session was not attached")
            assertTrue(engine.uiState.value.isActivelyPlaying)

            engine.onSingleControllerFromNotification(spotifyController)
            engine.onSingleControllerFromNotification(browserController)
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            settle(engine)

            assertTrue(engine.uiState.value.isActivelyPlaying)
            assertEquals("Active YT Song", engine.uiState.value.trackTitle)
            assertEquals(ytSessionId, engine.getCurrentDbSessionId())
            advancePlayback(2)
            assertTrue(engine.uiState.value.currentSessionSeconds >= 2L)
        } finally {
            ytSession.release()
            spotifySession.release()
            browserSession.release()
            engine.onPlaybackPausedOrStopped()
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `cleanArtistName and normalizeTrackTitle preserve leading ft and symbol titles`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val engine = newEngine(context, MusicTrackerRepository(database.musicTrackerDao(), database))
        runCurrent()

        try {
            assertEquals("FT Island", engine.cleanArtistName("FT Island"))
            assertEquals("The Weeknd", engine.cleanArtistName("The Weeknd ft. Daft Punk"))
            assertEquals("The Weeknd", engine.cleanArtistName("The Weeknd feat. Daft Punk"))
            assertEquals("The Weeknd", engine.cleanArtistName("The Weeknd featuring Daft Punk"))
            assertTrue(engine.isSameTrack("♥", "Artist", "♥", "Artist"))
            assertTrue(engine.isSameTrack("(Live)", "FT Island", "(Live)", "FT Island"))
            assertEquals("ft worth", engine.normalizeTrackTitle("FT Worth"))
            assertEquals("starboy", engine.normalizeTrackTitle("Starboy (ft. Daft Punk)"))
            assertEquals("starboy", engine.normalizeTrackTitle("Starboy ft. Daft Punk"))
        } finally {
            invoke(engine, "stopTicker")
            settle(engine)
            cancelEngine(engine)
            database.close()
            Dispatchers.resetMain()
        }
    }

    private fun newEngine(context: Context, repository: MusicTrackerRepository): MusicTrackerEngine =
        MusicTrackerEngine::class.java.getDeclaredConstructor(Context::class.java, MusicTrackerRepository::class.java)
            .apply { isAccessible = true }
            .newInstance(context, repository)

    private fun controller(context: Context, session: MediaSession): MediaController =
        MediaController(context, session.sessionToken).also {
            shadowOf(it).setPackageName("com.google.android.apps.youtube.music")
        }

    private fun metadata(title: String, artist: String, durationMs: Long) =
        MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            .build()

    private fun publishMetadata(
        controller: ShadowMediaController,
        title: String,
        artist: String,
        durationMs: Long,
        notify: Boolean = true
    ) {
        val metadata = metadata(title, artist, durationMs)
        controller.setMetadata(metadata)
        if (notify) controller.executeOnMetadataChanged(metadata)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun publishState(controller: ShadowMediaController, state: Int, positionMs: Long) {
        val playbackState = PlaybackState.Builder()
                .setState(state, positionMs, 1f, SystemClock.elapsedRealtime())
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_SEEK_TO
                )
                .build()
        controller.setPlaybackState(playbackState)
        controller.executeOnPlaybackStateChanged(playbackState)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun invoke(target: MusicTrackerEngine, methodName: String, vararg args: Any?) {
        val method = MusicTrackerEngine::class.java.declaredMethods.single {
            it.name == methodName && it.parameterCount == args.size
        }.apply { isAccessible = true }
        method.invoke(target, *args)
    }

    private fun seedResolvers(context: Context, title: String, artist: String) {
        val key = GenreTags.trackKey(artist, title) ?: error("Track key was blank")
        runBlocking {
            AppDatabase.getInstance(context).musicTrackerDao().putResolvedGenre(
                com.example.data.ResolvedGenreEntity(key, "Pop", 1.0, "manual", System.currentTimeMillis())
            )
        }
        val artwork = File(context.filesDir, "artworks/${ArtworkResolver.getCacheKey(artist, title)}.jpg")
        artwork.parentFile?.mkdirs()
        artwork.writeBytes(byteArrayOf(1))
    }

    private suspend fun TestScope.advancePlayback(seconds: Int) {
        repeat(seconds) {
            shadowOf(Looper.getMainLooper()).idleFor(1_000L, TimeUnit.MILLISECONDS)
            advanceTimeBy(1_000L)
            runCurrent()
        }
    }

    private fun TestScope.settle(engine: MusicTrackerEngine) {
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idle()
            runCurrent()
            val tail = MusicTrackerEngine::class.java.getDeclaredField("dbWriteTail")
                .apply { isAccessible = true }
                .get(engine) as? Job
            if (tail != null) {
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
                while (!tail.isCompleted && System.nanoTime() < deadline) {
                    shadowOf(Looper.getMainLooper()).idle()
                    runCurrent()
                    Thread.sleep(1L)
                }
                assertTrue("Database write queue did not settle", tail.isCompleted)
            }
            runCurrent()
        }
    }

    private fun cancelEngine(engine: MusicTrackerEngine) {
        listOf("scope", "dbWriteScope").forEach { name ->
            val scope = MusicTrackerEngine::class.java.getDeclaredField(name)
                .apply { isAccessible = true }
                .get(engine) as CoroutineScope
            scope.cancel()
        }
    }
}
