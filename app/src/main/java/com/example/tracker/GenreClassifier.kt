package com.example.tracker

import androidx.compose.ui.graphics.Color
import java.util.Locale

/**
 * Classifies music sessions into intuitive genre categories based on artist names,
 * track titles, album names, or metadata keywords.
 */
object GenreClassifier {

    // Electric, high-contrast Spotify Wrapped palette colors for genres
    val PopColor = Color(0xFFB5179E)          // Electric Magenta
    val HipHopColor = Color(0xFFFF6D00)       // Neon Tangerine
    val ElectronicColor = Color(0xFF00E5FF)   // Electric Cyan
    val RnBColor = Color(0xFFFF2E63)          // Hot Crimson Rose
    val RockColor = Color(0xFF3A86FF)         // Vivid Cobalt
    val LoFiColor = Color(0xFF06D6A0)         // Neon Mint
    val ClassicalColor = Color(0xFFFFC300)    // Radiant Gold
    val IndieColor = Color(0xFF9D4EDD)        // Electric Violet
    val JazzColor = Color(0xFFFF9F1C)         // Warm Amber
    val CountryColor = Color(0xFFE76F51)      // Terracotta Coral
    val LatinColor = Color(0xFFFF4D6D)        // Fiesta Pink
    val MetalColor = Color(0xFF8D99AE)        // Chrome Slate
    val BollywoodColor = Color(0xFFFFB703)    // Marigold Saffron
    val PunjabiColor = Color(0xFFFB5607)      // Vivid Flame
    val KPopColor = Color(0xFFFF70A6)         // Neon Bubblegum
    val PhonkColor = Color(0xFF7209B7)        // Deep Ultraviolet
    val AfrobeatsColor = Color(0xFF2EC4B6)    // Tropical Teal
    val AnimeColor = Color(0xFF4CC9F0)        // Sky Neon
    val OtherColor = Color(0xFF6C757D)        // Neutral Slate

    private val artistMatchers: List<Pair<Regex, String>> = listOf(
        wordRegex("lofi girl", "chilledcow", "kupla", "jinsang", "idealism", "nujabes") to "Lo-Fi / Chill",
        wordRegex(
            "daft punk", "avicii", "calvin harris", "marshmello", "deadmau5",
            "skrillex", "tiesto", "tiësto", "david guetta", "alesso", "kygo",
            "chainsmokers", "zedd", "martin garrix", "fred again", "flume",
            "odesza", "illenium", "alan walker", "disclosure", "kaytranada"
        ) to "Electronic",
        wordRegex(
            "kendrick lamar", "drake", "eminem", "travis scott", "post malone",
            "kanye", "ye", "21 savage", "j. cole", "j cole", "future", "lil wayne",
            "cardi b", "nicki minaj", "metro boomin", "jack harlow", "playboi carti",
            "tyler, the creator", "tyler the creator", "asap rocky", "a\$ap rocky",
            "lil uzi vert", "juice wrld", "xxxtentacion", "central cee", "seedhe maut",
            "kr\$na", "krsna", "divine", "raftaar", "badshah", "yo yo honey singh",
            "emiway bantai", "mc stan", "hanumankind"
        ) to "Hip-Hop / Rap",
        wordRegex(
            "the weeknd", "sza", "bruno mars", "frank ocean", "beyoncé", "beyonce",
            "alicia keys", "khalid", "daniel caesar", "usher", "rihanna",
            "chris brown", "steve lacy", "brent faiyaz", "summer walker", "h.e.r.",
            "givēon", "giveon", "partynextdoor", "bryson tiller", "anderson .paak"
        ) to "R&B / Soul",
        wordRegex(
            "coldplay", "imagine dragons", "queen", "linkin park", "arctic monkeys",
            "nirvana", "foo fighters", "the killers", "ac/dc", "led zeppelin",
            "radiohead", "green day", "red hot chili peppers", "pink floyd",
            "the beatles", "fleetwood mac", "oasis", "muse", "paramore",
            "twenty one pilots", "fall out boy", "my chemical romance", "the strokes",
            "tame impala", "the neighbourhood", "cigarettes after sex", "the 1975",
            "local train", "the local train"
        ) to "Rock",
        wordRegex(
            "metallica", "slipknot", "iron maiden", "black sabbath", "system of a down",
            "avenged sevenfold", "bring me the horizon", "deftones", "tool", "rammstein"
        ) to "Metal",
        wordRegex(
            "beethoven", "mozart", "chopin", "hans zimmer", "ludovico einaudi",
            "max richter", "bach", "vivaldi", "debussy", "joe hisaishi",
            "ramin djawadi", "john williams", "yiruma"
        ) to "Classical / Instrumental",
        wordRegex(
            "hozier", "bon iver", "lumineers", "phoebe bridgers", "vampire weekend",
            "vance joy", "fleet foxes", "boygenius", "lord huron", "prateek kuhad",
            "anuv jain", "when chai met toast", "ritviz", "zaeden", "clairo",
            "beabadoobee", "mac demarco", "mitski", "laufey", "gracie abrams",
            "noah kahan", "conan gray", "tv girl", "men i trust", "beach house",
            "glass animals", "foster the people"
        ) to "Indie / Folk",
        wordRegex(
            "arijit singh", "pritam", "a.r. rahman", "ar rahman", "shreya ghoshal",
            "sonu nigam", "atif aslam", "kk", "vishal-shekhar", "vishal shekhar",
            "amit trivedi", "sachin-jigar", "sachin jigar", "mithoon", "sachet-parampara",
            "jubin nautiyal", "darshan raval", "armaan malik", "neha kakkar",
            "sunidhi chauhan", "shankar-ehsaan-loy", "mohit chauhan", "vishal mishra",
            "anirudh ravichander", "shilpa rao", "rekha bhardwaj", "rahat fateh ali khan",
            "nusrat fateh ali khan", "lata mangeshkar", "kishore kumar", "mohammed rafi",
            "udit narayan", "alka yagnik", "kumar sanu", "b praak", "jaani",
            "tanishk bagchi", "papon", "javed ali", "tulsi kumar", "asees kaur"
        ) to "Bollywood",
        wordRegex(
            "diljit dosanjh", "ap dhillon", "sidhu moose wala", "karan aujla",
            "shubh", "guru randhawa", "harrdy sandhu", "jass manak", "ammy virk",
            "parmish verma", "garry sandhu", "gurinder gill", "talwiinder", "bohemia"
        ) to "Punjabi",
        wordRegex(
            "bts", "blackpink", "newjeans", "stray kids", "twice", "seventeen",
            "exo", "aespa", "le sserafim", "ive", "txt", "enhypen", "jung kook",
            "jungkook", "jimin", "v", "suga", "iu", "red velvet", "itzy"
        ) to "K-Pop",
        wordRegex(
            "bad bunny", "j balvin", "karol g", "peso pluma", "feid", "rauw alejandro",
            "ozuna", "daddy yankee", "shakira", "maluma", "rosalia", "rosalía"
        ) to "Latin",
        wordRegex(
            "burna boy", "wizkid", "rema", "tems", "davido", "asake", "ayra starr",
            "ckay", "fireboy dml", "omah lay"
        ) to "Afrobeats",
        wordRegex(
            "kordhell", "interworld", "playaphonk", "dvrst", "kslv noh", "ghostface playa",
            "pharmacist", "sxmpra", "freddie dredd"
        ) to "Phonk",
        wordRegex(
            "taylor swift", "dua lipa", "billie eilish", "olivia rodrigo",
            "ariana grande", "ed sheeran", "harry styles", "katy perry",
            "justin bieber", "sabrina carpenter", "chappell roan", "charli xcx",
            "miley cyrus", "lady gaga", "shawn mendes", "selena gomez",
            "lana del rey", "adele", "sam smith", "sia", "charlie puth",
            "camila cabello", "halsey", "doja cat", "tate mcrae", "troye sivan",
            "benson boone", "teddy swims", "onerepublic", "maroon 5"
        ) to "Pop",
        wordRegex(
            "miles davis", "coltrane", "bb king", "b.b. king", "norah jones",
            "chet baker", "frank sinatra", "ella fitzgerald", "louis armstrong",
            "nina simone", "bill evans"
        ) to "Jazz / Blues"
    )

    private val keywordMatchers: List<Pair<Regex, String>> = listOf(
        wordRegex(
            "lofi", "lo-fi", "chillhop", "chilledcow", "study beats", "sleep music",
            "relaxing", "rain sounds", "ambient", "meditation", "chillout"
        ) to "Lo-Fi / Chill",
        wordRegex("phonk", "brazilian phonk", "drift phonk") to "Phonk",
        wordRegex("bollywood", "filmi", "sufi", "ghazal", "qawwali", "hindi song", "desi") to "Bollywood",
        wordRegex("punjabi", "bhangra") to "Punjabi",
        wordRegex("k-pop", "kpop") to "K-Pop",
        wordRegex("afrobeats", "afrobeat", "amapiano") to "Afrobeats",
        wordRegex("anime", "opening", "ending theme") to "Anime / OST",
        wordRegex("edm", "electronic", "techno", "house", "synthwave", "dubstep", "dnb", "remix") to "Electronic",
        wordRegex("hip hop", "hip-hop", "rap", "trap", "drill", "freestyle") to "Hip-Hop / Rap",
        wordRegex("r&b", "soul", "neo soul") to "R&B / Soul",
        wordRegex("metal", "heavy metal", "metalcore") to "Metal",
        wordRegex("rock", "punk", "grunge", "emo") to "Rock",
        wordRegex("orchestra", "classical", "symphony", "piano solo", "soundtrack", "score", "ost") to "Classical / Instrumental",
        wordRegex("indie", "folk", "acoustic", "shoegaze") to "Indie / Folk",
        wordRegex("reggaeton", "latin", "salsa") to "Latin",
        wordRegex("reggae", "dancehall") to "Reggae",
        wordRegex("funk", "disco") to "Funk / Disco",
        wordRegex("country", "americana", "bluegrass") to "Country / Americana",
        wordRegex("pop") to "Pop",
        wordRegex("jazz", "blues", "bossa nova") to "Jazz / Blues"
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
            "bollywood", "hindi", "desi", "filmi" -> BollywoodColor
            "punjabi", "bhangra" -> PunjabiColor
            "k-pop", "c-pop", "j-pop" -> KPopColor
            "phonk" -> PhonkColor
            "afrobeats" -> AfrobeatsColor
            "anime / ost", "anime" -> AnimeColor
            "funk / disco" -> JazzColor
            "reggae" -> LoFiColor
            "romantic" -> RnBColor
            "other" -> OtherColor
            else -> {
                val hue = (normalized.hashCode().toLong() and 0xFFFF_FFFFL) % 360L
                Color(android.graphics.Color.HSVToColor(floatArrayOf(hue.toFloat(), 0.72f, 0.92f)))
            }
        }
    }

    /**
     * Normalizes a genre name returned by an external public music API (e.g. iTunes / Deezer)
     * into a canonical category for consistent analytics.
     */
    fun normalizeApiGenre(rawGenre: String): String {
        val trimmed = rawGenre.trim()
        val lower = trimmed.lowercase(Locale.ROOT)

        return when {
            lower.contains("bollywood") || lower.contains("filmi") || lower.contains("indian pop") ||
                lower.contains("hindi") || lower.contains("sufi") || lower.contains("ghazal") ||
                lower.contains("indian") -> "Bollywood"
            lower.contains("punjabi") || lower.contains("bhangra") -> "Punjabi"
            lower.contains("tollywood") || lower.contains("telugu") -> "Tollywood"
            lower.contains("kollywood") || lower.contains("tamil") -> "Kollywood"
            lower.contains("phonk") -> "Phonk"
            lower.contains("afrobeat") || lower.contains("african") -> "Afrobeats"
            lower.contains("anime") -> "Anime / OST"
            lower.contains("hip-hop") || lower.contains("hip hop") || lower.contains("rap") ||
                lower.contains("trap") || lower.contains("drill") -> "Hip-Hop / Rap"
            lower.contains("r&b") || lower.contains("soul") -> "R&B / Soul"
            lower.contains("funk") || lower.contains("disco") -> "Funk / Disco"
            lower.contains("dance") || lower.contains("electronic") || lower.contains("edm") ||
                lower.contains("house") || lower.contains("techno") || lower.contains("trance") -> "Electronic"
            lower.contains("metal") -> "Metal"
            lower.contains("hard rock") || lower.contains("classic rock") || lower.contains("rock") ||
                lower.contains("punk") || lower.contains("grunge") -> "Rock"
            lower.contains("alternative") || lower.contains("indie") || lower.contains("folk") ||
                lower.contains("singer/songwriter") -> "Indie / Folk"
            lower.contains("soundtrack") || lower.contains("score") || lower.contains("classical") ||
                lower.contains("orchestral") || lower.contains("instrumental") -> "Classical / Instrumental"
            lower.contains("jazz") || lower.contains("blues") -> "Jazz / Blues"
            lower.contains("lo-fi") || lower.contains("lofi") || lower.contains("chill") || lower.contains("ambient") -> "Lo-Fi / Chill"
            lower.contains("country") || lower.contains("americana") || lower.contains("bluegrass") -> "Country / Americana"
            lower.contains("latin") || lower.contains("reggaeton") || lower.contains("salsa") ||
                lower.contains("urbano") || lower.contains("mexican") -> "Latin"
            lower.contains("reggae") || lower.contains("dancehall") -> "Reggae"
            lower.contains("k-pop") || lower.contains("kpop") -> "K-Pop"
            lower.contains("j-pop") || lower.contains("jpop") -> "J-Pop"
            lower.contains("c-pop") || lower.contains("mandopop") || lower.contains("cantopop") -> "C-Pop"
            lower.contains("pop") -> "Pop"
            trimmed.isNotBlank() && !lower.equals("music") && !lower.equals("all") ->
                trimmed.split("/").map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "Other"
            else -> "Other"
        }
    }

    fun classify(artist: String?, title: String?, album: String?): String {
        val artistLower = GenreTags.cleanArtist(artist).lowercase(Locale.ROOT)
        if (artistLower.isNotBlank()) {
            artistMatchers.firstOrNull { (regex, _) -> regex.containsMatchIn(artistLower) }
                ?.let { return it.second }
        }

        val combined = "$artistLower ${title.orEmpty().lowercase(Locale.ROOT)} ${album.orEmpty().lowercase(Locale.ROOT)}"
        return keywordMatchers.firstOrNull { (regex, _) -> regex.containsMatchIn(combined) }
            ?.second ?: "Other"
    }
}
