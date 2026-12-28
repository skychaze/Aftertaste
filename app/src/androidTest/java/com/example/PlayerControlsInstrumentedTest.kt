package com.example

import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.data.ResolvedGenreEntity
import com.example.tracker.RepeatMode
import com.example.ui.UniqueTrackItem
import com.example.ui.components.TrackDetailsDialog
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PlayerControlsInstrumentedTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun seekAndRepeatReachTheConnectedSession() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = compose.activity.application as YTTrackerApplication
        val engine = app.trackerEngine
        // Optional visual test fixture. No sample recordings or art ship in the app.
        val cover = if (InstrumentationRegistry.getArguments().getString("referenceCover") == "true") {
            requireNotNull(android.graphics.BitmapFactory.decodeFile(
                java.io.File(app.cacheDir, "night-reference.jpg").path))
        } else null
        val onlyYouTubeMusic = engine.uiState.value.filterOnlyYouTubeMusic
        val session = MediaSessionCompat(compose.activity, "Player controls")
        var requestedPosition = -1L
        var customRepeatRequested = false
        fun publishPosition(position: Long) {
            session.setPlaybackState(PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_PAUSED, position, 0f)
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_SEEK_TO or
                    PlaybackStateCompat.ACTION_SET_REPEAT_MODE)
                .build())
        }
        instrumentation.runOnMainSync {
            engine.setFilterOnlyYouTubeMusic(false)
            session.setCallback(object : MediaSessionCompat.Callback() {
                override fun onSeekTo(pos: Long) {
                    requestedPosition = pos
                    publishPosition(pos)
                }
                override fun onSetRepeatMode(repeatMode: Int) = session.setRepeatMode(repeatMode)
                override fun onCustomAction(action: String?, extras: android.os.Bundle?) {
                    customRepeatRequested = action == com.example.tracker.PlaybackControls.YOUTUBE_MUSIC_REPEAT_ACTION
                    session.setRepeatMode(PlaybackStateCompat.REPEAT_MODE_ONE)
                }
            }, Handler(Looper.getMainLooper()))
            session.setMetadata(MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, "Night Changes")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "One Direction")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 226_000L)
                .apply { if (cover != null) putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, cover) }
                .build())
            session.setRepeatMode(PlaybackStateCompat.REPEAT_MODE_NONE)
            publishPosition(57_000L)
            val controller = MediaController(compose.activity, session.sessionToken.token as android.media.session.MediaSession.Token)
            engine.javaClass.getDeclaredMethod("switchActiveController", MediaController::class.java).apply {
                isAccessible = true
            }.invoke(engine, controller)
        }
        try {
            compose.waitUntil(10_000) { app.trackerEngine.uiState.value.trackTitle == "Night Changes" }
            if (cover != null) {
                compose.waitUntil(20_000) {
                    com.example.tracker.ArtworkResolver.peekMemoryCache("One Direction", "Night Changes") != null
                }
            }
            val slider = ".scroll .seek:not(:disabled)"
            touch(slider, .7f)
            compose.waitUntil(5_000) { requestedPosition in 150_000L..190_000L }
            touch(slider, .7f, .25f)
            compose.waitUntil(5_000) { requestedPosition in 45_000L..75_000L }

            if (InstrumentationRegistry.getArguments().getString("captureEvidence") == "true") {
                android.os.SystemClock.sleep(900)
                captureEvidence("midnight-player")
            }
            touch(".scroll .playing h1")
            touch(".sheet [data-go=repeat]")
            compose.waitUntil(5_000) { app.trackerEngine.uiState.value.repeatMode == RepeatMode.ALL }
            touch(".sheet [data-go=repeat]")
            compose.waitUntil(5_000) { app.trackerEngine.uiState.value.repeatMode == RepeatMode.ONE }
            instrumentation.runOnMainSync { session.setRepeatMode(PlaybackStateCompat.REPEAT_MODE_NONE) }
            compose.waitUntil(5_000) { app.trackerEngine.uiState.value.repeatMode == RepeatMode.OFF }
            instrumentation.runOnMainSync {
                session.setPlaybackState(PlaybackStateCompat.Builder()
                    .setState(PlaybackStateCompat.STATE_PAUSED, requestedPosition, 0f)
                    .addCustomAction(com.example.tracker.PlaybackControls.YOUTUBE_MUSIC_REPEAT_ACTION,
                        "Repeat off", android.R.drawable.ic_media_play)
                    .build())
            }
            compose.waitUntil(5_000) { !engine.uiState.value.playbackControls.canSeek }
            touch(".sheet [data-go=repeat]")
            compose.waitUntil(5_000) { customRepeatRequested && engine.uiState.value.repeatMode == RepeatMode.ONE }
        } finally {
            instrumentation.runOnMainSync {
                session.release()
                engine.setFilterOnlyYouTubeMusic(onlyYouTubeMusic)
            }
        }
    }

    @Test fun genrePickerReusesSavedGenresAndAllowsNewOnes() = runBlocking {
        val app = compose.activity.application as YTTrackerApplication
        app.database.musicTrackerDao().putResolvedGenre(ResolvedGenreEntity("picker-test", "Jazz", 1.0, "manual", 1L))
        val genres = app.repository.getExistingGenres().first()
        val track = UniqueTrackItem("Starboy", "The Weeknd", null, "Pop", null, 60L, 1, 1L)
        var selected: String? = null
        compose.runOnUiThread {
            compose.activity.setContentForGenreTest(track, genres) { selected = it }
        }
        compose.onNodeWithText("Edit this song's genre").performClick()
        compose.onNodeWithText("Choose an existing genre").performClick()
        compose.onNodeWithText("Jazz").performClick()
        captureEvidence("genre-picker")
        compose.onNodeWithText("Save genre").performClick()
        compose.runOnIdle { assertEquals("Jazz", selected) }
        compose.onNodeWithText("Genre for this song").performTextReplacement("Night drive")
        compose.onNodeWithText("Save genre").performClick()
        compose.runOnIdle { assertEquals("Night drive", selected) }
    }

    // Resolve the element in CSS pixels, then send real Android input events to the WebView.
    private fun touch(selector: String, start: Float = .5f, end: Float = start) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        fun find(view: android.view.View): android.webkit.WebView? {
            if (view is android.webkit.WebView) return view
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        val hit = java.util.concurrent.atomic.AtomicReference<FloatArray>()
        compose.waitUntil(30_000) {
            instrumentation.runOnMainSync {
                val web = find(compose.activity.window.decorView) ?: return@runOnMainSync
                val loc = IntArray(2)
                web.getLocationOnScreen(loc)
                web.evaluateJavascript("""
                    (() => {
                      const el = document.querySelector('#app $selector')
                      if (!el || el.closest(".sheet")?.getAnimations().some(a=>a.playState==="running")) return null
                      const r = el.getBoundingClientRect()
                      return [r.left, r.top+r.height/2, r.width, devicePixelRatio]
                    })()
                """.trimIndent()) { result ->
                    if (result.startsWith("[")) {
                        val a = org.json.JSONArray(result)
                        val scale = a.getDouble(3).toFloat()
                        hit.set(floatArrayOf(loc[0]+a.getDouble(0).toFloat()*scale,
                            loc[1]+a.getDouble(1).toFloat()*scale, a.getDouble(2).toFloat()*scale))
                    }
                }
            }
            hit.get() != null
        }
        val (left,y,width) = hit.get()
        val down = android.os.SystemClock.uptimeMillis()
        fun event(action: Int, fraction: Float) {
            val event = android.view.MotionEvent.obtain(down,android.os.SystemClock.uptimeMillis(),
                action,left+width*fraction,y,0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        event(android.view.MotionEvent.ACTION_DOWN,start)
        if (end != start) for (step in 1..10) {
            android.os.SystemClock.sleep(24)
            event(android.view.MotionEvent.ACTION_MOVE,start+(end-start)*step/10)
        }
        event(android.view.MotionEvent.ACTION_UP,end)
    }

    private fun captureEvidence(name: String) {
        if (InstrumentationRegistry.getArguments().getString("captureEvidence") != "true") return
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val node = if (name == "genre-picker") {
            compose.onNodeWithText("Genre for this song").onParent()
        } else compose.onRoot()
        val screenshot = if (name == "midnight-player") {
            instrumentation.uiAutomation.takeScreenshot()
        } else node.captureToImage().asAndroidBitmap()
        java.io.File(instrumentation.targetContext.cacheDir, "$name.png").outputStream().use {
            screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
        screenshot.recycle()
    }

}

private fun MainActivity.setContentForGenreTest(track: UniqueTrackItem, genres: List<String>, onSave: (String) -> Unit) {
    setContent {
        MyApplicationTheme {
            TrackDetailsDialog(track, {}, { _, genre -> onSave(genre) }, genres)
        }
    }
}
