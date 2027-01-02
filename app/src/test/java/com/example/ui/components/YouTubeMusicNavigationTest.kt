package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.MediaMetadata
import com.example.tracker.TrackLinks
import androidx.test.core.app.ApplicationProvider
import com.example.tracker.YouTubeHelper
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class YouTubeMusicNavigationTest {
    @Test
    fun spotifySearchEncodesOnePathSegmentAndFallsBackToWeb() {
        val attempts = mutableListOf<Intent>()
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                attempts += intent
                if (intent.`package` != null) throw ActivityNotFoundException()
            }
        }
        openMusic(context, true, "A/B & 東京?", "Artist + guest")
        assertEquals(2, attempts.size)
        assertEquals("com.spotify.music", attempts.first().`package`)
        assertEquals("spotify", attempts.first().data?.scheme)
        assertEquals("search:A/B & 東京? Artist + guest", attempts.first().data?.schemeSpecificPart)
        assertEquals("open.spotify.com", attempts.last().data?.host)
        assertEquals(listOf("search", "A/B & 東京? Artist + guest"), attempts.last().data?.pathSegments)
    }

    @Test
    fun directLinksStayWithTheirProviderAndSong() {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            lateinit var launched: Intent
            override fun startActivity(intent: Intent) { launched = intent }
        }
        fun save(pkg: String, id: String) {
            TrackLinks.remember(context, pkg, "Song", "Artist",
                MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_MEDIA_ID, id).build())
        }
        val uri = "spotify:track:1234567890123456789012"
        save(YouTubeHelper.PACKAGE_SPOTIFY, uri)
        save(YouTubeHelper.PACKAGE_YOUTUBE_MUSIC, "aBcd_1234-5")
        openMusic(context, true, "Song", "Artist")
        assertEquals(uri, context.launched.dataString)
        openMusic(context, false, "Song", "Artist")
        assertEquals("https://music.youtube.com/watch?v=aBcd_1234-5", context.launched.dataString)
        openMusic(context, true, "Song", "Different artist")
        assertTrue(context.launched.dataString!!.startsWith("spotify:search:"))
    }

    @Test
    fun `search prefers music app and falls back to browser with identical encoded query`() {
        val attempts = mutableListOf<Intent>()
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) {
                attempts += intent
                if (intent.`package` != null) throw ActivityNotFoundException()
            }
        }
        openTrackInYouTubeMusic(context, "Song & more / 東京?", "Artist + guest")
        assertEquals(2, attempts.size)
        assertEquals(YouTubeHelper.PACKAGE_YOUTUBE_MUSIC, attempts[0].`package`)
        assertNull(attempts[1].`package`)
        attempts.forEach {
            assertEquals(Intent.ACTION_VIEW, it.action)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, it.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
            assertEquals("https", it.data?.scheme)
            assertEquals("music.youtube.com", it.data?.host)
            assertEquals("/search", it.data?.path)
            assertEquals("Song & more / 東京? Artist + guest", it.data?.getQueryParameter("q"))
        }
        assertEquals(attempts[0].data, attempts[1].data)
    }

    @Test
    fun `missing app and browser retain the existing helpful message`() {
        val context = object : ContextWrapper(ApplicationProvider.getApplicationContext<Context>()) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        openTrackInYouTubeMusic(context, "Song", "Artist")
        assertEquals("Install YouTube Music or a browser to open this song.", ShadowToast.getTextOfLatestToast())
    }
}
