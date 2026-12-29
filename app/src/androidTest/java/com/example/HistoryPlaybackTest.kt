package com.example

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.example.ui.requestSessionPlayback
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HistoryPlaybackTest {
    @Test fun bindsToStoppedBrowserAndConfirmsPlayback() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = com.example.ui.playThroughBrowser(context,
            android.content.ComponentName(context, BrowserFixture::class.java), "Ocean", "Example")
        assertTrue(result.connected)
        assertNull(result.message)
    }

    @Test fun missingBrowserFailsWithoutOpeningAnActivity() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val result = com.example.ui.playThroughBrowser(context,
            android.content.ComponentName(context, "com.example.MissingService"), "Ocean", "Example")
        assertFalse(result.connected)
    }

    @Test fun requestsSearchAndConfirmsMetadataWithoutLaunchingAnActivity() = runBlocking {
        val session = MediaSession(InstrumentationRegistry.getInstrumentation().targetContext, "HistoryTest")
        try {
            session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_FROM_SEARCH).build())
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                    session.setMetadata(MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, extras?.getString(MediaStore.EXTRA_MEDIA_TITLE))
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST))
                        .build())
                    session.setPlaybackState(PlaybackState.Builder()
                        .setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
                }
            }, Handler(Looper.getMainLooper()))
            session.isActive = true
            assertNull(requestSessionPlayback(session.controller, "Ocean", "Example"))
            assertNotNull(requestSessionPlayback(session.controller, "Unsupported", "Example"))
        } finally {
            session.release()
        }
    }
}
