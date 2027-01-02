package com.example.tracker

import android.content.Context
import android.media.MediaMetadata

internal object TrackLinks {
    private val spotify = Regex("(?:spotify:track:|https://open\\.spotify\\.com/track/)([A-Za-z0-9]{22})(?:\\?.*)?")

    fun remember(context: Context, pkg: String, title: String, artist: String, metadata: MediaMetadata) {
        if (artist.isBlank() || !YouTubeHelper.isSupportedPlayer(pkg)) return
        val isSpotify = pkg == YouTubeHelper.PACKAGE_SPOTIFY
        if (!isSpotify) {
            val id = VideoLinks.parse(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
                ?: VideoLinks.parse(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_URI))
            VideoLinks.save(context, artist, title, id, chosen = false)
            return
        }
        val id = sequenceOf(MediaMetadata.METADATA_KEY_MEDIA_ID, MediaMetadata.METADATA_KEY_MEDIA_URI)
            .mapNotNull { metadata.getString(it)?.let(spotify::matchEntire)?.groupValues?.get(1) }
            .firstOrNull() ?: return
        val prefs = context.getSharedPreferences("track_links", Context.MODE_PRIVATE)
        val key = key(title, artist)
        if (prefs.getString(key, null) != id) prefs.edit().putString(key, id).apply()
    }

    fun find(context: Context, spotify: Boolean, title: String, artist: String): String? =
        if (!spotify) VideoLinks.lookup(context, artist, title) else
        context.getSharedPreferences("track_links", Context.MODE_PRIVATE)
            .getString(key(title, artist), null)

    private fun key(title: String, artist: String) =
        "spotify/" + ArtworkResolver.getCacheKey(artist, title)
}
