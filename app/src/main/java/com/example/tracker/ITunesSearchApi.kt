package com.example.tracker

import java.net.URLEncoder

internal object ITunesSearchApi {
    fun buildSearchUrl(artist: String?, title: String?): String {
        val cleanArtist = GenreTags.primaryArtist(artist)
        val cleanTitle = GenreTags.sanitizeTitle(title.orEmpty())
        val query = "$cleanArtist $cleanTitle".trim()
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&entity=song&limit=8"
    }

    fun buildArtistSearchUrl(artist: String?): String {
        val cleanArtist = GenreTags.primaryArtist(artist)
        val encoded = URLEncoder.encode(cleanArtist, "UTF-8")
        return "https://itunes.apple.com/search?term=$encoded&entity=musicArtist&limit=3"
    }

    fun matchesCreditedArtist(credit: String, artist: String): Boolean =
        GenreTags.artistsMatch(credit, artist)
}
