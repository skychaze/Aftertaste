package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.tracker.GenreTags

@Entity(tableName = "resolved_genres")
data class ResolvedGenreEntity(
    @PrimaryKey val trackKey: String,
    val genre: String,
    val confidence: Double,
    val source: String,
    val resolvedAt: Long
)

// Use one conflict rule at upgrade and during legacy maintenance. An artist hint
// must never replace an explicit label on a particular recording.
internal fun ResolvedGenreEntity.canonicalKey(): String? {
    if (trackKey.startsWith(GenreTags.ARTIST_CACHE_PREFIX)) return null
    val parts = trackKey.split('\u001f')
    if (parts.size != 2) return null
    return GenreTags.trackKey(parts[0], parts[1])
}

internal val genrePreference = compareBy<ResolvedGenreEntity> {
    when {
        it.source == "manual" -> 3
        it.genre.isBlank() || it.genre.equals("Other", true) -> 0
        it.source.endsWith("local") || it.source.endsWith("unknown") || it.source.endsWith("artist_cache") -> 1
        else -> 2
    }
}.thenBy { it.resolvedAt }.thenBy { it.confidence }.thenBy { it.trackKey }

internal fun ResolvedGenreEntity.canApplyToHistory(): Boolean =
    source == "manual" || (!trackKey.startsWith("unknown artist\u001f") &&
        genre.isNotBlank() && !genre.equals("Other", true))
