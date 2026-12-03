package com.example.tracker

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Free, zero-API-key genre lookup helper for Deezer's public catalog API.
 */
internal object DeezerSearchApi {
    private val knownGenreIds = mapOf(
        132 to "Pop",
        116 to "Hip-Hop / Rap",
        152 to "Rock",
        113 to "Electronic",
        106 to "Electronic",
        165 to "R&B / Soul",
        85 to "Indie / Folk",
        464 to "Metal",
        129 to "Jazz / Blues",
        153 to "Jazz / Blues",
        98 to "Classical / Instrumental",
        173 to "Classical / Instrumental",
        84 to "Country / Americana",
        197 to "Latin",
        144 to "Reggae",
        169 to "R&B / Soul",
        466 to "Indie / Folk",
        2 to "Afrobeats",
        16 to "Pop",
        81 to "Bollywood",
        75 to "Latin",
        95 to "Classical / Instrumental",
        457 to "Classical / Instrumental",
        12 to "Arabic",
    )

    fun buildTrackSearchUrl(artist: String, title: String): String {
        val cleanArtist = GenreTags.primaryArtist(artist)
        val cleanTitle = GenreTags.sanitizeTitle(title)
        val q = "artist:\"$cleanArtist\" track:\"$cleanTitle\""
        return "https://api.deezer.com/search?q=${URLEncoder.encode(q, "UTF-8")}&limit=5"
    }

    fun buildFallbackSearchUrl(artist: String, title: String): String {
        val cleanArtist = GenreTags.primaryArtist(artist)
        val cleanTitle = GenreTags.sanitizeTitle(title)
        val q = "$cleanArtist $cleanTitle".trim()
        return "https://api.deezer.com/search?q=${URLEncoder.encode(q, "UTF-8")}&limit=5"
    }

    fun buildAlbumUrl(albumId: Long): String = "https://api.deezer.com/album/$albumId"

    fun buildGenreUrl(genreId: Int): String = "https://api.deezer.com/genre/$genreId"

    fun findMatchingAlbumId(searchJson: JSONObject, artist: String, title: String): Long? {
        val data = searchJson.optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val candidateTitle = item.optString("title")
            val candidateArtist = item.optJSONObject("artist")?.optString("name").orEmpty()
            if (GenreTags.titlesMatch(candidateTitle, title) && GenreTags.artistsMatch(candidateArtist, artist)) {
                val albumId = item.optJSONObject("album")?.optLong("id", 0L) ?: 0L
                if (albumId > 0L) return albumId
            }
        }
        return null
    }

    fun extractAlbumGenre(albumJson: JSONObject, title: String): Pair<String?, Int?> {
        val genresData = albumJson.optJSONObject("genres")?.optJSONArray("data")
        if (genresData != null) {
            for (i in 0 until genresData.length()) {
                val g = genresData.optJSONObject(i) ?: continue
                val name = g.optString("name").trim()
                if (name.isNotBlank() && !name.equals("All", ignoreCase = true)) {
                    val mapped = GenreTags.mapTag(name) ?: GenreClassifier.normalizeApiGenre(name)
                    if (mapped != "Other") return GenreTags.withTitleLanguage(mapped, title) to null
                }
            }
        }
        val genreId = albumJson.optInt("genre_id", -1)
        if (genreId > 0) {
            knownGenreIds[genreId]?.let { return GenreTags.withTitleLanguage(it, title) to null }
            return null to genreId
        }
        return null to null
    }

    fun parseGenreName(genreJson: JSONObject, title: String): String? {
        val name = genreJson.optString("name").trim()
        if (name.isBlank() || name.equals("All", ignoreCase = true)) return null
        val mapped = GenreTags.mapTag(name) ?: GenreClassifier.normalizeApiGenre(name)
        return mapped.takeUnless { it == "Other" }?.let { GenreTags.withTitleLanguage(it, title) }
    }
}
