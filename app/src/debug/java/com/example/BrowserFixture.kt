package com.example

import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.provider.MediaStore
import android.service.media.MediaBrowserService

// Debug-only service in its own process. Publishes metadata without playing audio.
class BrowserFixture : MediaBrowserService() {
    private lateinit var session: MediaSession
    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "BrowserFixture")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                session.setMetadata(MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, extras?.getString(MediaStore.EXTRA_MEDIA_TITLE))
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST))
                    .build())
                session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            }
        })
        session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY).build())
        android.os.Handler(mainLooper).postDelayed({
            session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_FROM_SEARCH).build())
        }, 600)
        sessionToken = session.sessionToken
    }
    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (clientPackageName == packageName) BrowserRoot("root", null) else null
    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        result.sendResult(mutableListOf())
    }
    override fun onDestroy() {
        session.release()
        super.onDestroy()
    }
}
