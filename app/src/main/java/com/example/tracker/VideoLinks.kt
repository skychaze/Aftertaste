package com.example.tracker

import android.content.Context
import java.net.URI

internal object VideoLinks {
    private val id = Regex("[A-Za-z0-9_-]{11}")
    private val hosts = setOf("youtube.com", "www.youtube.com", "music.youtube.com", "m.youtube.com")

    fun parse(value: String?): String? {
        val input = value?.trim()?.takeIf { it.length in 11..4096 } ?: return null
        if (id.matches(input)) return input
        val uri = runCatching { URI(input) }.getOrNull() ?: return null
        if (uri.scheme != "https" || uri.userInfo != null || uri.port != -1) return null
        val path = uri.rawPath ?: return null
        val candidate = when {
            uri.host == "youtu.be" -> path.removePrefix("/")
            uri.host !in hosts -> null
            path == "/watch" -> uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("v=") }?.drop(2)
            path.startsWith("/shorts/") || path.startsWith("/embed/") -> path.substringAfter('/', "").substringAfter('/')
            else -> null
        }
        return candidate?.takeIf(id::matches)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("youtube_links", Context.MODE_PRIVATE)
    fun lookup(context: Context, artist: String?, title: String): String? {
        val key = GenreTags.trackKey(artist, title)?.let { android.net.Uri.encode(it) } ?: return null
        val store = prefs(context)
        return parse(store.getString("chosen:$key", null)) ?: parse(store.getString("session:$key", null))
    }

    fun save(context: Context, artist: String?, title: String, value: String?, chosen: Boolean) {
        val video = parse(value) ?: return
        val key = GenreTags.trackKey(artist, title)?.let { android.net.Uri.encode(it) } ?: return
        val field = (if (chosen) "chosen:" else "session:") + key
        val store = prefs(context)
        if (store.getString(field, null) != video) store.edit().putString(field, video).apply()
    }
}
