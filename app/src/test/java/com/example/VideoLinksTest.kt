package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.tracker.VideoLinks
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36], application = android.app.Application::class)
class VideoLinksTest {
    private val id = "aB-cD_12345"

    @Test fun extractsOnlyVideoIdsFromTrustedLinks() {
        listOf(id, "https://youtu.be/$id?si=abc", "https://music.youtube.com/watch?list=demo&v=$id",
            "https://www.youtube.com/shorts/$id").forEach { assertEquals(id, VideoLinks.parse(it)) }
        listOf("https://youtu.be.evil.com/$id", "http://youtube.com/watch?v=$id",
            "https://youtube.com@evil.com/watch?v=$id", "javascript:alert(1)", "$id/extra",
            "https://youtube.com/watch?v=$id%22").forEach { assertNull(VideoLinks.parse(it)) }
    }

    @Test fun userSelectionWinsOverSubsequentSessionMetadata() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        VideoLinks.save(context, "Artist", "Track", id, chosen = false)
        assertEquals(id, VideoLinks.lookup(context, "Artist", "Track"))
        VideoLinks.save(context, "Artist", "Track", "00000000000", chosen = true)
        VideoLinks.save(context, "Artist", "Track", id, chosen = false)
        assertEquals("00000000000", VideoLinks.lookup(context, "Artist", "Track"))
        assertNull(VideoLinks.lookup(context, "Other", "Track"))
    }
}
