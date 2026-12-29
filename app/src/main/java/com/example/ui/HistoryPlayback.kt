package com.example.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.service.media.MediaBrowserService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.MediaStore
import com.example.service.MusicNotificationListenerService
import com.example.tracker.GenreTags
import kotlinx.coroutines.delay

private const val MUSIC_PACKAGE = "com.google.android.apps.youtube.music"

// Never launch an activity from Play. Only the separate music icon opens YouTube Music.
internal suspend fun requestHistoryPlayback(context: Context, title: String, artist: String): String? {
    val listener = ComponentName(context, MusicNotificationListenerService::class.java)
    var denied: SecurityException? = null
    val active = try {
        context.getSystemService(MediaSessionManager::class.java)
            ?.getActiveSessions(listener)?.firstOrNull { it.packageName == MUSIC_PACKAGE }
    } catch (e: SecurityException) {
        denied = e
        // A browser connection can still be allowed without notification access.
        null
    }
    if (active != null) return requestSessionPlayback(active, title, artist)

    val intent = Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(MUSIC_PACKAGE)
    val services = context.packageManager.queryIntentServices(intent, 0)
        .mapNotNull { it.serviceInfo }
        .filter { it.exported && it.packageName == MUSIC_PACKAGE }
    for (service in services) {
        val result = playThroughBrowser(context, ComponentName(service.packageName, service.name), title, artist)
        if (result.connected) return result.message
    }
    denied?.let { throw it }
    if (services.isEmpty()) return "No YouTube Music playback service available. Use the music icon to open it."
    return "Couldn’t connect to YouTube Music. Use the music icon to open it."
}

internal data class BrowserResult(val connected: Boolean, val message: String? = null)

internal suspend fun playThroughBrowser(
    context: Context, component: ComponentName, title: String, artist: String,
): BrowserResult {
    val ready = CompletableDeferred<MediaController?>()
    var browser: MediaBrowser? = null
    try {
        withContext(Dispatchers.Main.immediate) {
            val callback = object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() {
                    val token = browser?.sessionToken
                    ready.complete(token?.let { MediaController(context.applicationContext, it) })
                }
                override fun onConnectionFailed() { ready.complete(null) }
                override fun onConnectionSuspended() { ready.complete(null) }
            }
            browser = MediaBrowser(context.applicationContext, component, callback, null)
            try {
                browser?.connect()
            } catch (_: SecurityException) {
                ready.complete(null)
            }
        }
        val controller = withTimeoutOrNull(5000) { ready.await() } ?: return BrowserResult(false)
        // Newly started players may publish their supported actions after the token.
        val selection = PlaybackState.ACTION_PLAY_FROM_SEARCH or
            PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM
        withTimeoutOrNull(2000) {
            while (((controller.playbackState?.actions ?: 0L) and selection) == 0L) delay(100)
        }
        return BrowserResult(true, requestSessionPlayback(controller, title, artist))
    } finally {
        withContext(NonCancellable + Dispatchers.Main.immediate) {
            browser?.disconnect()
            browser = null
        }
    }
}

internal suspend fun requestSessionPlayback(
    controller: android.media.session.MediaController,
    title: String,
    artist: String,
): String? {
    val credit = artist.takeUnless { it.isBlank() || GenreTags.isPlaceholderArtist(it) }
    if (GenreTags.trackKey(credit, title) == null) return "Missing song information"
    fun matches(name: String?, performer: String?): Boolean {
        if (name.isNullOrBlank()) return false
        // Don't select a different recording just because its title contains this title.
        return GenreTags.sanitizeTitle(name).equals(GenreTags.sanitizeTitle(title), true) &&
            (credit == null || GenreTags.artistsMatch(performer.orEmpty().substringBefore(" • "), credit))
    }
    fun current(): Boolean {
        val metadata = controller.metadata ?: return false
        return matches(metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
            metadata.getString(MediaMetadata.METADATA_KEY_ARTIST))
    }
    val controls = controller.transportControls
    val actions = controller.playbackState?.actions ?: 0L
    val queued = controller.queue?.firstOrNull {
        matches(it.description.title?.toString(), it.description.subtitle?.toString())
    }
    when {
        current() -> controls.play()
        queued != null && actions and PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM != 0L -> {
            controls.skipToQueueItem(queued.queueId)
            controls.play()
        }
        !queued?.description?.mediaId.isNullOrBlank() && actions and PlaybackState.ACTION_PLAY_FROM_MEDIA_ID != 0L ->
            controls.playFromMediaId(requireNotNull(queued?.description?.mediaId), null)
        actions and PlaybackState.ACTION_PLAY_FROM_SEARCH != 0L -> {
            val extras = Bundle().apply {
                putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
                putString(MediaStore.EXTRA_MEDIA_TITLE, title)
                if (credit != null) putString(MediaStore.EXTRA_MEDIA_ARTIST, credit)
            }
            controls.playFromSearch(if (credit == null) title else "$title $credit", extras)
        }
        else -> return "YouTube Music doesn’t support this request in the current session."
    }
    repeat(24) {
        delay(250)
        if (current() && controller.playbackState?.state == PlaybackState.STATE_PLAYING) return null
    }
    return "Couldn’t confirm playback of this song in YouTube Music."
}
