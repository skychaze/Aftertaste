package com.example.tracker

import java.net.URLEncoder

internal object ITunesSearchApi {
    private val artistSplitRegex = Regex("\\s*(?:&|,|\\bfeat\\.?\\s+|\\bfeaturing\\s+)\\s*", RegexOption.IGNORE_CASE)

    fun buildSearchUrl(artist: String?, title: String?): String {
        val query = "${artist?.trim().orEmpty()} ${title?.trim().orEmpty()}".trim()
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&entity=song&limit=5"
    }

    fun matchesCreditedArtist(credit: String, artist: String): Boolean {
        val expected = GenreTags.normalize(artist)
        if (expected.isBlank()) return false
        if (GenreTags.normalize(credit) == expected) return true
        return credit.split(artistSplitRegex).any { GenreTags.normalize(it) == expected }
    }
}
