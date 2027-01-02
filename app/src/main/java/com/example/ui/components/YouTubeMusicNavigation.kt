package com.example.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.example.tracker.YouTubeHelper
import com.example.tracker.TrackLinks

internal fun openTrackInYouTubeMusic(context: Context, title: String, artist: String) {
    openMusic(context, false, title, artist)
}

internal fun openMusic(context: Context, spotify: Boolean, title: String = "", artist: String = "") {
    val pkg = if (spotify) YouTubeHelper.PACKAGE_SPOTIFY else YouTubeHelper.PACKAGE_YOUTUBE_MUSIC
    val name = if (spotify) "Spotify" else "YouTube Music"
    val id = TrackLinks.find(context, spotify, title, artist)
    val query = "$title $artist".trim()
    val uri = Uri.Builder().scheme("https")
        .authority(if (spotify) "open.spotify.com" else "music.youtube.com")
        .apply {
            when {
                query.isEmpty() -> path("/")
                spotify && id != null -> path("/track").appendPath(id)
                spotify -> path("/search").appendPath(query)
                id != null -> path("/watch").appendQueryParameter("v", id)
                else -> path("/search").appendQueryParameter("q", query)
            }
        }.build()
    val web = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val app = Intent(web).setPackage(pkg)
    if (spotify) {
        app.data = Uri.parse(when {
            query.isEmpty() -> "spotify:home"
            id != null -> "spotify:track:$id"
            else -> "spotify:search:${Uri.encode(query)}"
        })
    }
    for (intent in listOf(app, web)) {
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the web link next.
        } catch (_: SecurityException) {
            // A restricted app may reject external intents.
        }
    }
    Toast.makeText(context, "Install $name or a browser to open this song.", Toast.LENGTH_LONG).show()
}
