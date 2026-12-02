package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.tracker.ArtworkResolver
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ArtworkPersistenceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `historical artwork survives Android cache eviction`() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val saved =
            ArtworkResolver.saveBitmapToCache(
                context,
                "Persistence artist",
                "Persistence song",
                bitmap,
            )
        assertNotNull(saved)
        File(context.cacheDir, "artworks").deleteRecursively()

        val artwork =
            ArtworkResolver.getCachedArtwork(context, "Persistence artist", "Persistence song")
        assertNotNull(artwork)
        assertTrue(
            "Historical artwork must remain readable after cache eviction",
            File(requireNotNull(artwork)).isFile,
        )
    }

    @Test
    fun `a deleted file is never returned as usable artwork`() {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val saved =
            ArtworkResolver.saveBitmapToCache(context, "Deleted artist", "Deleted song", bitmap)
        File(requireNotNull(saved)).delete()

        assertNull(ArtworkResolver.getCachedArtwork(context, "Deleted artist", "Deleted song"))
    }

    @Test
    fun `placeholder metadata does not pollute cache keys via directUri`() = runBlocking {
        val source = File(context.cacheDir, "source-art.png")
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }

        assertNull(ArtworkResolver.resolveArtwork(context, "", "YouTube Music", source.absolutePath))
        assertNull(ArtworkResolver.resolveArtwork(context, "Unknown Artist", "Real Song", source.absolutePath))
        assertNull(ArtworkResolver.getCachedArtwork(context, "", "YouTube Music"))
        assertNull(ArtworkResolver.getCachedArtwork(context, "Unknown Artist", "Real Song"))
    }

    @Test
    fun `itunes artwork matching verifies track and artist before returning url`() {
        val response = JSONObject(
            """
            {
              "results": [
                {
                  "trackName": "Completely Different Song",
                  "artistName": "Wrong Artist",
                  "artworkUrl100": "https://example.com/wrong/100x100bb.jpg"
                },
                {
                  "trackName": "Tum Hi Ho",
                  "artistName": "Mithoon & Arijit Singh",
                  "artworkUrl100": "https://example.com/right/100x100bb.jpg"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(
            "https://example.com/right/300x300bb.jpg",
            ArtworkResolver.parseItunesArtworkUrl(response, "Arijit Singh", "Tum Hi Ho")
        )
        assertNull(ArtworkResolver.parseItunesArtworkUrl(response, "Other Artist", "Unmatched Song"))
    }

    @Test
    fun `legacy cache migration runs on IO during resolveArtwork and not on getCachedArtwork`() = runBlocking {
        val artist = "Legacy Artist"
        val title = "Legacy Song"
        val key = ArtworkResolver.getCacheKey(artist, title)
        val legacyFile = File(File(context.cacheDir, "artworks").apply { mkdirs() }, "$key.jpg")
        legacyFile.writeBytes(byteArrayOf(1, 2, 3, 4))
        File(File(context.filesDir, "artworks"), "$key.jpg").delete()
        ArtworkResolver.clearMemoryCache()

        assertNull(ArtworkResolver.getCachedArtwork(context, artist, title))
        val migrated = ArtworkResolver.resolveArtwork(context, artist, title)
        assertNotNull(migrated)
        assertTrue(File(requireNotNull(migrated)).isFile)
        assertFalse("Legacy cache file should be deleted after migration", legacyFile.exists())
    }

    @Test
    fun `saveBitmapToCache skips re-encoding existing non-empty cache file`() {
        val artist = "Existing Art Artist"
        val title = "Existing Art Song"
        val key = ArtworkResolver.getCacheKey(artist, title)
        val file = File(File(context.filesDir, "artworks").apply { mkdirs() }, "$key.jpg")
        val sentinel = byteArrayOf(9, 8, 7, 6)
        file.writeBytes(sentinel)

        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        try {
            val saved = ArtworkResolver.saveBitmapToCache(context, artist, title, bitmap)
            assertEquals(file.absolutePath, saved)
            assertTrue(file.readBytes().contentEquals(sentinel))
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun `calculateInSampleSize downsamples oversized dimensions`() {
        assertEquals(1, ArtworkResolver.calculateInSampleSize(300, 300))
        assertEquals(1, ArtworkResolver.calculateInSampleSize(600, 600))
        assertEquals(2, ArtworkResolver.calculateInSampleSize(1200, 1200))
        assertEquals(4, ArtworkResolver.calculateInSampleSize(2400, 2400))
    }
}
