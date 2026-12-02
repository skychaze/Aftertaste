package com.example.tracker

import androidx.compose.ui.graphics.Color
import java.util.Locale

/**
 * Classifies music sessions into intuitive genre categories based on artist names,
 * track titles, album names, or metadata keywords.
 */
object GenreClassifier {

    // Distinctive, modern Bento palette colors for genres
    val PopColor = Color(0xFF8E24AA)          // Vibrant Violet
    val HipHopColor = Color(0xFFE65100)       // Deep Amber / Orange
    val ElectronicColor = Color(0xFF00838F)   // Cyan / Ocean Teal
    val RnBColor = Color(0xFFC2185B)          // Rose / Crimson
    val RockColor = Color(0xFF1565C0)         // Rich Cobalt Blue
    val LoFiColor = Color(0xFF2E7D32)         // Mint / Forest Green
    val ClassicalColor = Color(0xFFF9A825)    // Golden Amber
    val IndieColor = Color(0xFF6A1B9A)        // Deep Purple
    val JazzColor = Color(0xFF4E342E)         // Warm Mocha
    val CountryColor = Color(0xFFD84315)      // Rustic Rust
    val LatinColor = Color(0xFFC62828)        // Fiesta Carmine
    val MetalColor = Color(0xFF37474F)        // Charcoal Slate
    val OtherColor = Color(0xFF546E7A)        // Slate Grey

    private val artistMatchers: List<Pair<Regex, String>> = listOf(
        wordRegex("lofi girl", "chilledcow") to "Lo-Fi / Chill",
        wordRegex(
            "daft punk", "avicii", "calvin harris", "marshmello", "deadmau5",
            "skrillex", "tiesto", "tiësto", "david guetta", "alesso", "kygo",
            "chainsmokers", "zedd"
        ) to "Electronic",
        wordRegex(
            "kendrick lamar", "drake", "eminem", "travis scott", "post malone",
            "kanye", "21 savage", "j. cole", "future", "lil wayne", "cardi b",
            "nicki minaj", "metro boomin", "jack harlow"
        ) to "Hip-Hop / Rap",
        wordRegex(
            "the weeknd", "sza", "bruno mars", "frank ocean", "beyoncé", "beyonce",
            "alicia keys", "khalid", "daniel caesar", "usher", "rihanna",
            "chris brown", "steve lacy"
        ) to "R&B / Soul",
        wordRegex(
            "coldplay", "imagine dragons", "queen", "linkin park", "arctic monkeys",
            "nirvana", "foo fighters", "the killers", "ac/dc", "led zeppelin",
            "radiohead", "green day", "red hot chili peppers"
        ) to "Rock",
        wordRegex(
            "beethoven", "mozart", "chopin", "hans zimmer", "ludovico einaudi",
            "max richter", "bach"
        ) to "Classical / Instrumental",
        wordRegex(
            "hozier", "bon iver", "lumineers", "phoebe bridgers", "vampire weekend",
            "vance joy", "fleet foxes", "boygenius", "lord huron"
        ) to "Indie / Folk",
        wordRegex(
            "taylor swift", "dua lipa", "billie eilish", "olivia rodrigo",
            "ariana grande", "ed sheeran", "harry styles", "katy perry",
            "justin bieber", "sabrina carpenter", "chappell roan", "charli xcx",
            "miley cyrus", "lady gaga", "shawn mendes", "selena gomez"
        ) to "Pop",
        wordRegex(
            "miles davis", "coltrane", "bb king", "b.b. king", "norah jones", "chet baker"
        ) to "Jazz / Blues"
    )

    private val keywordMatchers: List<Pair<Regex, String>> = listOf(
        wordRegex(
            "lofi", "lo-fi", "chillhop", "chilledcow", "study beats", "sleep music",
            "relaxing", "rain sounds", "ambient", "meditation"
        ) to "Lo-Fi / Chill",
        wordRegex("edm", "electronic", "techno", "house", "remix") to "Electronic",
        wordRegex("hip hop", "hip-hop", "rap") to "Hip-Hop / Rap",
        wordRegex("r&b", "soul") to "R&B / Soul",
        wordRegex("rock", "metal") to "Rock",
        wordRegex("orchestra", "classical", "symphony", "piano solo", "soundtrack") to "Classical / Instrumental",
        wordRegex("indie", "folk") to "Indie / Folk",
        wordRegex("pop") to "Pop",
        wordRegex("jazz", "blues") to "Jazz / Blues"
    )

    private fun wordRegex(vararg keywords: String): Regex {
        val alternation = keywords.joinToString("|") { Regex.escape(it) }
        return Regex("(?<![\\p{L}\\p{N}])(?:$alternation)(?![\\p{L}\\p{N}])")
    }

    fun getColorForGenre(genre: String): Color {
        val normalized = genre.lowercase(Locale.ROOT).trim()
        return when (normalized) {
            "pop" -> PopColor
            "hip-hop / rap", "hip-hop", "rap" -> HipHopColor
            "electronic", "edm", "dance" -> ElectronicColor
            "r&b / soul", "r&b", "soul" -> RnBColor
            "rock", "rock / alternative", "alternative" -> RockColor
            "metal", "heavy metal" -> MetalColor
            "lo-fi / chill", "lo-fi", "chill", "ambient" -> LoFiColor
            "classical / instrumental", "classical", "instrumental", "soundtrack", "score" -> ClassicalColor
            "indie / folk", "indie", "folk", "singer/songwriter" -> IndieColor
            "jazz / blues", "jazz", "blues" -> JazzColor
            "country", "country / americana" -> CountryColor
            "latin", "reggaeton" -> LatinColor
            "other" -> OtherColor
            else -> {
                val hue = (normalized.hashCode().toLong() and 0xFFFF_FFFFL) % 360L
                Color(android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.62f, 0.72f)))
            }
        }
    }

    /**
     * Normalizes a genre name returned by an external public music API (e.g. iTunes Search API)
     * into a canonical category for consistent analytics.
     */
    fun normalizeApiGenre(rawGenre: String): String {
        val trimmed = rawGenre.trim()
        val lower = trimmed.lowercase(Locale.ROOT)

        return when {
            lower.contains("hip-hop") || lower.contains("rap") || lower.contains("trap") -> "Hip-Hop / Rap"
            lower.contains("r&b") || lower.contains("soul") -> "R&B / Soul"
            lower.contains("dance") || lower.contains("electronic") || lower.contains("edm") || lower.contains("house") || lower.contains("techno") -> "Electronic"
            lower.contains("metal") -> "Metal"
            lower.contains("hard rock") || lower.contains("classic rock") || lower.contains("rock") -> "Rock"
            lower.contains("alternative") || lower.contains("indie") || lower.contains("folk") || lower.contains("singer/songwriter") -> "Indie / Folk"
            lower.contains("soundtrack") || lower.contains("score") || lower.contains("classical") || lower.contains("orchestral") || lower.contains("instrumental") -> "Classical / Instrumental"
            lower.contains("jazz") || lower.contains("blues") -> "Jazz / Blues"
            lower.contains("lo-fi") || lower.contains("lofi") || lower.contains("chill") || lower.contains("ambient") -> "Lo-Fi / Chill"
            lower.contains("country") || lower.contains("americana") || lower.contains("bluegrass") -> "Country / Americana"
            lower.contains("latin") || lower.contains("reggaeton") || lower.contains("salsa") -> "Latin"
            lower.contains("k-pop") || lower.contains("j-pop") -> "Pop"
            lower.contains("pop") -> "Pop"
            trimmed.isNotBlank() ->
                trimmed.split("/").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "Other"
            else -> "Other"
        }
    }

    fun classify(artist: String?, title: String?, album: String?): String {
        val artistLower = artist.orEmpty().lowercase(Locale.ROOT)
        if (artistLower.isNotBlank()) {
            artistMatchers.firstOrNull { (regex, _) -> regex.containsMatchIn(artistLower) }
                ?.let { return it.second }
        }

        val combined = "$artistLower ${title.orEmpty().lowercase(Locale.ROOT)} ${album.orEmpty().lowercase(Locale.ROOT)}"
        return keywordMatchers.firstOrNull { (regex, _) -> regex.containsMatchIn(combined) }
            ?.second ?: "Other"
    }
}
