package com.example.tracker

import java.text.Normalizer
import java.util.Locale

internal data class GenreTag(val name: String, val count: Int)
internal data class ScoredGenre(val genre: String, val confidence: Double)

internal object GenreTags {
    private val ignored = Regex("^(19|20)\\d{2}s?$|^(seen live|favorites?|favourites?|love(d)?|beautiful|sad|happy|chill|relaxing|male vocalists?|female vocalists?|american|british)$")
    private val styles = mapOf(
        "hip hop" to "Hip-Hop / Rap", "hip hop rap" to "Hip-Hop / Rap", "rap" to "Hip-Hop / Rap",
        "trap" to "Hip-Hop / Rap", "drill" to "Hip-Hop / Rap", "uk drill" to "Hip-Hop / Rap",
        "grime" to "Hip-Hop / Rap", "boom bap" to "Hip-Hop / Rap", "desi hip hop" to "Hip-Hop / Rap",
        "phonk" to "Phonk", "drift phonk" to "Phonk",
        "r&b" to "R&B / Soul", "r&b soul" to "R&B / Soul", "rhythm and blues" to "R&B / Soul",
        "soul" to "R&B / Soul", "neo soul" to "R&B / Soul", "contemporary r&b" to "R&B / Soul",
        "trap soul" to "R&B / Soul", "motown" to "R&B / Soul", "funk" to "Funk / Disco",
        "disco" to "Funk / Disco", "nu disco" to "Funk / Disco",
        "house" to "Electronic", "deep house" to "Electronic", "tech house" to "Electronic",
        "progressive house" to "Electronic", "afro house" to "Electronic", "techno" to "Electronic",
        "melodic techno" to "Electronic", "trance" to "Electronic", "edm" to "Electronic",
        "electronic" to "Electronic", "dance" to "Electronic", "dubstep" to "Electronic",
        "drum and bass" to "Electronic", "future bass" to "Electronic", "hardstyle" to "Electronic",
        "uk garage" to "Electronic", "breakbeat" to "Electronic", "synthwave" to "Electronic",
        "retrowave" to "Electronic", "vaporwave" to "Electronic", "hyperpop" to "Electronic",
        "rock" to "Rock", "hard rock" to "Rock", "classic rock" to "Rock", "alternative rock" to "Rock",
        "punk rock" to "Rock", "punk" to "Rock", "pop punk" to "Rock", "grunge" to "Rock",
        "emo" to "Rock", "post punk" to "Rock", "psychedelic rock" to "Rock", "prog rock" to "Rock",
        "progressive rock" to "Rock", "blues rock" to "Rock", "southern rock" to "Rock",
        "stoner rock" to "Rock", "post rock" to "Rock", "math rock" to "Rock", "j rock" to "Rock",
        "metal" to "Metal", "heavy metal" to "Heavy Metal", "death metal" to "Metal",
        "black metal" to "Metal", "metalcore" to "Metal", "nu metal" to "Metal",
        "thrash metal" to "Metal", "doom metal" to "Metal", "symphonic metal" to "Metal",
        "power metal" to "Metal", "industrial" to "Metal",
        "indie" to "Indie / Folk", "indie rock" to "Indie / Folk", "indie pop" to "Indie / Folk",
        "indie folk" to "Indie / Folk", "folk" to "Indie / Folk", "folk rock" to "Indie / Folk",
        "alternative" to "Indie / Folk", "singer songwriter" to "Indie / Folk",
        "shoegaze" to "Indie / Folk", "dream pop" to "Indie / Folk", "bedroom pop" to "Indie / Folk",
        "chamber pop" to "Indie / Folk", "acoustic" to "Indie / Folk",
        "lofi" to "Lo-Fi / Chill", "lo fi" to "Lo-Fi / Chill", "lo fi hip hop" to "Lo-Fi / Chill",
        "lofi hip hop" to "Lo-Fi / Chill", "chillhop" to "Lo-Fi / Chill", "chillout" to "Lo-Fi / Chill",
        "chillwave" to "Lo-Fi / Chill", "ambient" to "Lo-Fi / Chill", "downtempo" to "Lo-Fi / Chill",
        "classical" to "Classical / Instrumental", "orchestral" to "Classical / Instrumental",
        "instrumental" to "Classical / Instrumental", "soundtrack" to "Classical / Instrumental",
        "film score" to "Classical / Instrumental", "ost" to "Classical / Instrumental",
        "anime" to "Anime / OST", "video game" to "Classical / Instrumental",
        "jazz" to "Jazz / Blues", "blues" to "Jazz / Blues", "bebop" to "Jazz / Blues",
        "bossa nova" to "Jazz / Blues",
        "country" to "Country / Americana", "americana" to "Country / Americana",
        "bluegrass" to "Country / Americana",
        "latin" to "Latin", "reggaeton" to "Latin", "salsa" to "Latin", "bachata" to "Latin",
        "cumbia" to "Latin", "flamenco" to "Latin", "regional mexican" to "Latin",
        "afrobeats" to "Afrobeats", "afrobeat" to "Afrobeats", "afropop" to "Afrobeats",
        "reggae" to "Reggae", "dancehall" to "Reggae", "ska" to "Reggae",
        "gospel" to "Gospel", "christian" to "Gospel",
        "pop" to "Pop", "dance pop" to "Pop", "synth pop" to "Pop", "electropop" to "Pop",
        "electro pop" to "Pop", "alt pop" to "Pop", "art pop" to "Pop", "k pop" to "Pop",
        "j pop" to "Pop", "c pop" to "Pop", "mandopop" to "Pop", "cantopop" to "Pop",
        "romantic" to "Romantic", "romance" to "Romantic", "romantic songs" to "Romantic",
        "love song" to "Romantic", "love songs" to "Romantic",
        "bollywood" to "Bollywood", "filmi" to "Bollywood", "indian pop" to "Bollywood",
        "indipop" to "Bollywood", "hindi pop" to "Bollywood", "sufi" to "Bollywood",
        "ghazal" to "Bollywood", "qawwali" to "Bollywood", "desi" to "Bollywood",
        "punjabi" to "Punjabi", "bhangra" to "Punjabi", "punjabi pop" to "Punjabi",
        "tollywood" to "Tollywood", "kollywood" to "Kollywood"
    )
    private val languages = buildMap {
        Locale.getISOLanguages().forEach { code ->
            val language = Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH)
            val tag = normalizedTag(language)
            if (tag.isNotBlank() && tag !in styles) put(tag, language)
        }
        putAll(mapOf(
            "bangla" to "Bengali", "bengali" to "Bengali", "k pop" to "Korean",
            "mandarin" to "Chinese", "cantonese" to "Chinese", "c pop" to "Chinese",
            "mandopop" to "Chinese", "cantopop" to "Chinese", "bollywood" to "Hindi",
            "j pop" to "Japanese"
        ))
    }

    private val placeholderTitles = setOf(
        "unknown track", "no music playing", "youtube music", "waiting for youtube music",
        "music track", "background audio active", "background music playing",
        "media player", "youtube music track", "syncing track info...",
        "detecting...", "detecting track..."
    )
    private val placeholderArtists = setOf(
        "", "youtube music", "waiting for youtube music", "unknown artist"
    )

    private val artistSplitRegex = Regex(
        "\\s*(?:&|,|;|\\bfeat\\.?\\s+|\\bfeaturing\\s+|\\bft\\.?\\s+|\\bwith\\s+|\\s+[x×]\\s+|\\s*·\\s*)\\s*",
        RegexOption.IGNORE_CASE
    )
    private val titleNoiseParensRegex = Regex(
        "\\s*[(\\[](?:[^)\\]]*(?:official|video|lyric|lyrics|audio|mv|hd|4k|remaster|remastered|feat\\.?|ft\\.?|featuring|from\\s+\"|from\\s+'|from\\s+|slowed|reverb|sped\\s*up|acoustic|live|radio\\s*edit|explicit|clean|deluxe|bonus|version|visualizer|full\\s*song|original\\s*motion|soundtrack|ost)[^)\\]]*)[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val titleNoiseSuffixRegex = Regex(
        "\\s*[-–—|]\\s*(?:official.*|lyric.*|audio.*|remaster.*|from\\s+.*|slowed.*|sped\\s*up.*|acoustic.*|live.*|radio\\s*edit.*|single.*|topic.*|full\\s*video.*)$",
        RegexOption.IGNORE_CASE
    )
    private val artistNoiseSuffixRegex = Regex(
        "\\s*(?:-\\s*topic|\\bvevo\\b|\\bofficial\\b)\\s*$",
        RegexOption.IGNORE_CASE
    )

    fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[-‐‑‒–—_]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun cleanArtist(artist: String?): String = artist
        .orEmpty()
        .replace("• YouTube Music", "", ignoreCase = true)
        .replace("• YouTube", "", ignoreCase = true)
        .replace("• Spotify", "", ignoreCase = true)
        .replace(artistNoiseSuffixRegex, "")
        .trim()

    fun sanitizeTitle(title: String): String {
        var cleaned = title.trim()
        repeat(3) {
            val next = cleaned.replace(titleNoiseParensRegex, " ").trim()
            if (next == cleaned) return@repeat
            cleaned = next
        }
        cleaned = cleaned.replace(titleNoiseSuffixRegex, "").trim()
        return cleaned.ifBlank { title.trim() }
    }

    fun splitArtists(artist: String?): List<String> = cleanArtist(artist)
        .split(artistSplitRegex)
        .map { it.trim() }
        .filter { it.isNotBlank() && !isPlaceholderArtist(it) }

    fun primaryArtist(artist: String?): String =
        splitArtists(artist).firstOrNull() ?: cleanArtist(artist)

    const val ARTIST_CACHE_PREFIX = "__artist__\u001f"

    fun artistCacheKey(artist: String?): String? {
        val primary = normalize(primaryArtist(artist))
        if (primary.isBlank() || primary in placeholderArtists) return null
        return ARTIST_CACHE_PREFIX + primary
    }

    private fun significantTokens(value: String): Set<String> = normalize(value)
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 2 }
        .toSet()

    fun titlesMatch(candidate: String, target: String): Boolean {
        val normCandidate = normalize(candidate)
        val normTarget = normalize(target)
        if (normCandidate.isBlank() || normTarget.isBlank()) return false
        if (normCandidate == normTarget) return true
        val sanCandidate = normalize(sanitizeTitle(candidate))
        val sanTarget = normalize(sanitizeTitle(target))
        if (sanCandidate.isNotBlank() && sanCandidate == sanTarget) return true
        if (sanCandidate.length >= 4 && sanTarget.length >= 4 &&
            (sanCandidate.contains(sanTarget) || sanTarget.contains(sanCandidate))
        ) return true
        val candTokens = significantTokens(sanitizeTitle(candidate))
        val targetTokens = significantTokens(sanitizeTitle(target))
        if (candTokens.isEmpty() || targetTokens.isEmpty()) return false
        val overlap = candTokens.intersect(targetTokens).size.toDouble()
        val smaller = minOf(candTokens.size, targetTokens.size).toDouble()
        val larger = maxOf(candTokens.size, targetTokens.size).toDouble()
        return (overlap / smaller >= 0.8 && overlap / larger >= 0.5)
    }

    fun artistsMatch(candidate: String, target: String): Boolean {
        val normCandidate = normalize(cleanArtist(candidate))
        val normTarget = normalize(cleanArtist(target))
        if (normCandidate.isBlank() || normTarget.isBlank()) return false
        if (normCandidate == normTarget) return true
        val candParts = splitArtists(candidate).map(::normalize).toSet()
        val targetParts = splitArtists(target).map(::normalize).toSet()
        if (candParts.isEmpty() || targetParts.isEmpty()) return false
        if (candParts.intersect(targetParts).isNotEmpty()) return true
        return candParts.any { c -> targetParts.any { t -> (c.length >= 4 && t.length >= 4) && (c.contains(t) || t.contains(c)) } }
    }

    fun isPlaceholderArtist(artist: String?): Boolean =
        normalize(cleanArtist(artist)) in placeholderArtists

    fun isPlaceholderTitle(title: String?): Boolean {
        val t = normalize(title.orEmpty())
        return t.isBlank() || t in placeholderTitles
    }

    fun trackKey(artist: String?, title: String?): String? {
        val t = normalize(title.orEmpty())
        if (t.isBlank() || t in placeholderTitles) return null
        val cleaned = normalize(cleanArtist(artist))
        val a = if (cleaned in placeholderArtists) "unknown artist" else cleaned
        return a + "\u001f" + t
    }

    private fun normalizedTag(raw: String): String = normalize(raw)
        .replace(Regex("[^\\p{L}\\p{N}& ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun meaning(raw: String): Pair<String?, String?> {
        val tag = normalizedTag(raw)
        if (ignored.matches(tag)) return null to null
        val languageEntry = languages.entries.firstOrNull { tag == it.key || tag.startsWith(it.key + " ") }
        val language = languageEntry?.value
        val style = styles[tag] ?: languageEntry?.let { styles[tag.removePrefix(it.key).trim()] }
        return language to style
    }

    private fun label(language: String?, style: String?): String? = when {
        style == "Bollywood" && (language == null || language == "Hindi") -> "Bollywood"
        style == "Punjabi" && (language == null || language == "Punjabi") -> "Punjabi"
        language == "Korean" && style == "Pop" -> "K-Pop"
        language == "Chinese" && style == "Pop" -> "C-Pop"
        language == "Japanese" && style == "Pop" -> "J-Pop"
        language == null || language == "English" -> style
        style == null -> language
        else -> language + "-" + style
    }

    private fun titleLanguage(title: String?): String? = when {
        title == null -> null
        title.any { it in '\uAC00'..'\uD7AF' } -> "Korean"
        title.any { it in '\u0980'..'\u09FF' } -> "Bengali"
        title.any { it in '\u3040'..'\u30FF' } -> "Japanese"
        title.any { it in '\u0900'..'\u097F' } -> "Hindi"
        title.any { it in '\u0A00'..'\u0A7F' } -> "Punjabi"
        title.any { it in '\u0B80'..'\u0BFF' } -> "Tamil"
        title.any { it in '\u0C00'..'\u0C7F' } -> "Telugu"
        title.any { it in '\u0600'..'\u06FF' } -> "Arabic"
        else -> null
    }

    fun withTitleLanguage(genre: String, title: String): String {
        val language = titleLanguage(title) ?: return genre
        if (genre == "Bollywood" || genre == "Punjabi" || genre == "Tollywood" || genre == "Kollywood" ||
            genre == "K-Pop" || genre == "C-Pop" || genre == "J-Pop" ||
            languages.values.any { genre == it || genre.startsWith(it + "-") }
        ) return genre
        return label(language, genre.takeUnless { it == "Other" }) ?: genre
    }

    fun mapTag(raw: String): String? {
        val (language, style) = meaning(raw)
        return label(language, style)
    }

    fun score(tags: List<GenreTag>, sourceWeight: Double, title: String? = null): ScoredGenre? {
        val languageTotals = mutableMapOf<String, Double>()
        val styleTotals = mutableMapOf<String, Double>()
        tags.take(30).forEach { tag ->
            if (tag.count <= 0) return@forEach
            val (language, style) = meaning(tag.name)
            val weight = tag.count.coerceAtMost(1000).toDouble()
            if (language != null && language != "English") {
                languageTotals[language] = languageTotals.getOrDefault(language, 0.0) + weight
            }
            if (style != null) styleTotals[style] = styleTotals.getOrDefault(style, 0.0) + weight
        }
        if (languageTotals.isEmpty() && styleTotals.isEmpty()) return null
        val taggedLanguage = languageTotals.maxByOrNull { it.value }?.takeIf { winner ->
            languageTotals.values.count { it == winner.value } == 1
        }?.key
        val language = titleLanguage(title) ?: taggedLanguage
        val style = styleTotals.maxByOrNull { it.value }?.key
        val genre = label(language, style) ?: return null
        val totals = styleTotals.ifEmpty { languageTotals }
        val totalWeight = totals.values.sum()
        val winningWeight = when {
            style != null -> styleTotals[style] ?: 0.0
            language != null && languageTotals.containsKey(language) -> languageTotals[language] ?: 0.0
            else -> totalWeight
        }
        val share = if (totalWeight > 0.0) (winningWeight / totalWeight).coerceIn(0.0, 1.0) else 1.0
        return ScoredGenre(genre, (sourceWeight * (0.55 + 0.45 * share)).coerceIn(0.0, 1.0))
    }
}
