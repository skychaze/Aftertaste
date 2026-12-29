package com.example.ui

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.MediaStore
import com.example.service.MusicNotificationListenerService
import com.example.tracker.GenreTags
import kotlinx.coroutines.delay

// Never launch an activity from Play. The YouTube Music icon is the explicit handoff.
internal suspend fun requestHistoryPlayback(context: Context, title: String, artist: String): String? {
    val listener = ComponentName(context, MusicNotificationListenerService::class.java)
    val controller = context.getSystemService(MediaSessionManager::class.java)
        ?.getActiveSessions(listener)?.firstOrNull { it.packageName == "com.google.android.apps.youtube.music" }
        ?: return "No YouTube Music session. Use the music icon to open it."
    return requestSessionPlayback(controller, title, artist)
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
