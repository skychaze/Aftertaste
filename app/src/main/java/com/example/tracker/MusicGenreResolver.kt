package com.example.tracker

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.AppDatabase
import com.example.data.MusicTrackerDao
import com.example.data.MusicTrackerRepository
import com.example.data.ResolvedGenreEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class GenreResolution(val genre: String, val confidence: Double, val source: String)

/**
 * Extension point for future last-resort genre classifiers (e.g. optional Gemini AI fallback).
 */
fun interface GenreFallbackProvider {
    suspend fun classify(artist: String, title: String, album: String): String?
}

internal fun firstResolved(vararg sources: () -> GenreResolution?): GenreResolution? =
    sources.firstNotNullOfOrNull { it() }

internal fun resolveByPriority(
    lastFmTrack: () -> GenreResolution?,
    lastFmArtist: () -> GenreResolution?,
    itunes: () -> GenreResolution?,
    musicBrainz: () -> GenreResolution?,
    local: () -> GenreResolution?
): GenreResolution? = firstResolved(lastFmTrack, lastFmArtist, itunes, musicBrainz, local)

object MusicGenreResolver {
    private const val TIMEOUT_MS = 3500
    private const val SOURCE_VERSION = "v3_"
    private const val REMOTE_TTL_MS = 2_592_000_000L // 30 days
    private const val FALLBACK_TTL_MS = 86_400_000L  // 24 hours

    /**
     * Optional last-resort fallback provider (kept null under Option A; ready for future Option B).
     */
    @Volatile
    var optionalFallbackProvider: GenreFallbackProvider? = null

    private class KeyLock {
        val mutex = Mutex()
        var waiters = 0
    }

    private sealed class FetchResult {
        data class Success(val json: JSONObject) : FetchResult()
        data object NotFound : FetchResult()
        data object NetworkError : FetchResult()
    }

    private data class LookupOutcome(
        val resolution: GenreResolution,
        val hadNetworkError: Boolean
    )

    private val keyLocksGuard = Any()
    private val keyLocks = HashMap<String, KeyLock>()

    private val musicBrainzLock = Any()
    private var lastMusicBrainzCall = 0L
    private val itunesLock = Any()
    private var lastItunesCall = 0L
    private val deezerLock = Any()
    private var lastDeezerCall = 0L
    private val lastFmLock = Any()
    private var lastLastFmCall = 0L
    @Volatile private var lastFmCooldownUntil = 0L

    private suspend fun <T> withKeyLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(keyLocksGuard) {
            val lock = keyLocks.getOrPut(key) { KeyLock() }
            lock.waiters++
            lock
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            synchronized(keyLocksGuard) {
                entry.waiters--
                if (entry.waiters <= 0) {
                    keyLocks.remove(key, entry)
                }
            }
        }
    }

    suspend fun resolveGenre(
        artist: String?,
        title: String?,
        album: String?,
        context: Context? = null,
        metadataGenre: String? = null
    ): String = withContext(Dispatchers.IO) {
        val key = GenreTags.trackKey(artist, title) ?: return@withContext "Other"
        withKeyLock(key) {
            val dao = context?.let { AppDatabase.getInstance(it).musicTrackerDao() }
            dao?.getResolvedGenre(key)?.let { cached ->
                val ttl = cacheTtlMs(cached.source)
                if (cached.source == "manual" ||
                    (cached.source != "v3_unknown" && cached.source.startsWith(SOURCE_VERSION) && System.currentTimeMillis() - cached.resolvedAt < ttl)
                ) return@withKeyLock cached.genre
            }

            val cleanArtist = GenreTags.cleanArtist(artist)
            val cleanTitle = title.orEmpty().trim()
            val cleanAlbum = album.orEmpty().trim()

            // Instant metadata genre hint from player MediaMetadata if present and valid
            parseMetadataGenre(metadataGenre, cleanTitle)?.let { hinted ->
                val entity = ResolvedGenreEntity(
                    trackKey = key,
                    genre = hinted,
                    confidence = 0.85,
                    source = SOURCE_VERSION + "metadata",
                    resolvedAt = System.currentTimeMillis()
                )
                warmArtistCache(dao, cleanArtist, hinted, 0.72, "metadata")
                return@withKeyLock dao?.putResolvedGenreIfNotManual(entity) ?: hinted
            }

            if (GenreTags.isPlaceholderArtist(cleanArtist)) {
                val local = GenreClassifier.classify(cleanArtist, cleanTitle, cleanAlbum)
                return@withKeyLock GenreTags.withTitleLanguage(local, cleanTitle)
            }

            val outcome = resolveSources(cleanArtist, cleanTitle, cleanAlbum, dao)
            val result = outcome.resolution
            val isFallback = result.source in setOf("local", "unknown", "artist_cache", "history")
            if (isFallback) {
                dao?.getResolvedGenre(key)?.let { saved ->
                    if (saved.source == "manual") return@withKeyLock saved.genre
                    if (saved.genre.isNotBlank() && !saved.genre.equals("Other", true)) {
                        if (outcome.hadNetworkError) return@withKeyLock saved.genre
                        // A completed lookup found nothing better. Keep the label and restart its TTL.
                        val source = saved.source.replaceFirst(Regex("^v[0-9]+_"), "")
                        return@withKeyLock dao.putResolvedGenreIfNotManual(
                            saved.copy(source = SOURCE_VERSION + source, resolvedAt = System.currentTimeMillis())
                        )
                    }
                }
            }
            if (isFallback && outcome.hadNetworkError) {
                return@withKeyLock result.genre
            }
            val entity = ResolvedGenreEntity(
                trackKey = key,
                genre = result.genre,
                confidence = result.confidence,
                source = if (result.source == "unknown") "v3_history_unknown" else SOURCE_VERSION + result.source,
                resolvedAt = System.currentTimeMillis()
            )
            if (!isFallback && result.genre != "Other") {
                warmArtistCache(dao, cleanArtist, result.genre, (result.confidence * 0.8).coerceAtMost(0.75), result.source)
            }
            dao?.putResolvedGenreIfNotManual(entity) ?: result.genre
        }
    }

    /**
     * Re-resolves existing unclassified ("Other" / blank) tracks in the database using the
     * upgraded v3 pipeline. Never touches manual overrides.
     */
    suspend fun backfillUnclassifiedGenres(
        context: Context,
        repository: MusicTrackerRepository,
        onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): Int = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("genre-scan", Context.MODE_PRIVATE)
        var offset = prefs.getInt("offset", 0)
        val unclassified = repository.getUnclassifiedTracksSync(offset).ifEmpty {
            if (offset == 0) return@ifEmpty emptyList()
            offset = 0
            prefs.edit().remove("offset").apply()
            repository.getUnclassifiedTracksSync()
        }
        if (unclassified.isEmpty()) {
            onProgress(0, 0)
            return@withContext 0
        }
        val updated = mutableSetOf<String>()
        onProgress(0, unclassified.size)
        unclassified.forEachIndexed { index, row ->
            val resolved = resolveGenre(row.artist, row.title, row.album, context)
            if (resolved.isNotBlank() && !resolved.equals("Other", ignoreCase = true)) {
                // A new lookup may already have updated the track in the cache transaction.
                repository.updateUnclassifiedSessionsForTrack(row.artist, row.title, resolved)
                val key = GenreTags.trackKey(row.artist, row.title)
                if (key != null && repository.hasAutomaticGenre(key, resolved)) updated.add(key)
            }
            // Classified rows disappear from the query. Advance only past unresolved rows.
            if (resolved.isBlank() || resolved.equals("Other", true)) offset++
            if (index == unclassified.lastIndex && unclassified.size < 80) offset = 0
            prefs.edit().putInt("offset", offset).apply()
            onProgress(index + 1, unclassified.size)
        }
        updated.size
    }

    internal fun parseMetadataGenre(rawMetadataGenre: String?, title: String): String? {
        val trimmed = rawMetadataGenre?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.equals("Other", ignoreCase = true) || trimmed.equals("Unknown", ignoreCase = true)) {
            return null
        }
        val mapped = GenreTags.mapTag(trimmed) ?: GenreClassifier.normalizeApiGenre(trimmed)
        return mapped.takeUnless { it.equals("Other", ignoreCase = true) }
            ?.let { GenreTags.withTitleLanguage(it, title) }
    }

    private suspend fun warmArtistCache(
        dao: MusicTrackerDao?,
        artist: String,
        genre: String,
        confidence: Double,
        source: String
    ) {
        val artistKey = GenreTags.artistCacheKey(artist) ?: return
        dao?.putResolvedGenreIfNotManual(
            ResolvedGenreEntity(
                trackKey = artistKey,
                genre = genre,
                confidence = confidence,
                source = SOURCE_VERSION + "artist_cache_" + source,
                resolvedAt = System.currentTimeMillis()
            )
        )
    }

    internal fun cacheTtlMs(source: String): Long =
        if (source.endsWith("history") || source.endsWith("unknown") || source.endsWith("local") || source.endsWith("artist_cache")) FALLBACK_TTL_MS else REMOTE_TTL_MS

    internal fun escapeLucenePhrase(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace(Regex("[\\r\\n]+"), " ")
            .trim()

    internal fun consensus(labels: List<String>, minimum: Int): String? {
        val best = labels.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        return best.key.takeIf { best.value >= minimum && best.value * 5 >= labels.size * 4 }
    }

    private suspend fun resolveSources(
        artist: String,
        title: String,
        album: String,
        dao: MusicTrackerDao?
    ): LookupOutcome {
        var hadNetworkError = false
        val primaryArtist = GenreTags.primaryArtist(artist)
        val cleanTitle = GenreTags.sanitizeTitle(title)

        // 1. Last.fm (when configured)
        if (BuildConfig.LASTFM_API_KEY.isNotBlank()) {
            val (trackTags, trackErr) = lastFmTags("track", primaryArtist, cleanTitle)
            if (trackErr) hadNetworkError = true
            GenreTags.score(trackTags, 0.95, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_track"), hadNetworkError)
            }

            val (artistTags, artistErr) = lastFmTags("artist", primaryArtist, cleanTitle)
            if (artistErr) hadNetworkError = true
            GenreTags.score(artistTags, 0.75, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_artist"), hadNetworkError)
            }
        }

        // 2. iTunes Song Search (sanitized + fuzzy match)
        val (itunesResult, itunesErr) = itunesGenre(artist, title)
        if (itunesErr) hadNetworkError = true
        itunesResult?.let {
            return LookupOutcome(GenreResolution(it, 0.9, "itunes"), hadNetworkError)
        }

        // 3. Deezer Public Catalog API (free, no key required)
        val (deezerResult, deezerErr) = deezerGenre(artist, title)
        if (deezerErr) hadNetworkError = true
        deezerResult?.let {
            return LookupOutcome(GenreResolution(it, 0.86, "deezer"), hadNetworkError)
        }

        // 4. iTunes Artist Fallback
        val (itunesArtistResult, itunesArtistErr) = itunesArtistGenre(artist, title)
        if (itunesArtistErr) hadNetworkError = true
        itunesArtistResult?.let {
            return LookupOutcome(GenreResolution(it, 0.76, "itunes_artist"), hadNetworkError)
        }

        // 5. MusicBrainz Recording -> Artist (sanitized + fuzzy match)
        val (mbResult, mbErr) = musicBrainzTags(artist, title)
        if (mbErr) hadNetworkError = true
        mbResult?.let { (tags, scope) ->
            GenreTags.score(tags, if (scope == "recording") 0.82 else 0.65, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "musicbrainz_$scope"), hadNetworkError)
            }
        }

        // 6. Artist-level cache from previous remote resolutions
        GenreTags.artistCacheKey(artist)?.let { artistKey ->
            dao?.getResolvedGenre(artistKey)?.takeIf {
                it.genre != "Other" &&
                    it.source.startsWith(SOURCE_VERSION) &&
                    System.currentTimeMillis() - it.resolvedAt < REMOTE_TTL_MS
            }?.let { cached ->
                val labeled = GenreTags.withTitleLanguage(cached.genre, title)
                return LookupOutcome(GenreResolution(labeled, 0.62, "artist_cache"), hadNetworkError)
            }
        }

        // 7. Local classifier (expanded artists + keywords + title script language)
        val local = GenreClassifier.classify(artist, title, album)
        val labeled = GenreTags.withTitleLanguage(local, title)
        if (labeled != "Other") {
            return LookupOutcome(GenreResolution(labeled, 0.45, "local"), hadNetworkError)
        }

        if (dao != null && artist.isNotBlank() && !GenreTags.isPlaceholderArtist(artist)) {
            val albumMatch = if (album.isNotBlank() && !album.startsWith("Unknown", true))
                consensus(dao.relatedGenres(artist, title, album), 2) else null
            val match = albumMatch ?: consensus(dao.relatedGenres(artist, title, ""), 3)
            if (match != null) return LookupOutcome(GenreResolution(match, 0.55, "history"), hadNetworkError)
        }

        // 8. Optional future fallback provider (e.g. Gemini AI — null by default under Option A)
        optionalFallbackProvider?.let { provider ->
            runCatching { provider.classify(artist, cleanTitle, album) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() && !it.equals("Other", ignoreCase = true) }
                ?.let { aiGenre ->
                    val normalized = GenreTags.mapTag(aiGenre) ?: GenreClassifier.normalizeApiGenre(aiGenre)
                    if (normalized != "Other") {
                        return LookupOutcome(
                            GenreResolution(GenreTags.withTitleLanguage(normalized, title), 0.70, "ai_fallback"),
                            hadNetworkError
                        )
                    }
                }
        }

        return LookupOutcome(GenreResolution("Other", 0.0, "unknown"), hadNetworkError)
    }

    private suspend fun awaitRateLimit(
        lock: Any,
        intervalMs: Long,
        getLast: () -> Long,
        setLast: (Long) -> Unit
    ) {
        val waitMs = synchronized(lock) {
            val now = System.currentTimeMillis()
            val nextAllowed = getLast() + intervalMs
            val scheduled = maxOf(now, nextAllowed)
            setLast(scheduled)
            scheduled - now
        }
        if (waitMs > 0L) delay(waitMs)
    }

    private suspend fun lastFmTags(scope: String, artist: String, title: String): Pair<List<GenreTag>, Boolean> {
        if (System.currentTimeMillis() < lastFmCooldownUntil) return emptyList<GenreTag>() to true
        awaitRateLimit(lastFmLock, 1100L, { lastLastFmCall }, { lastLastFmCall = it })
        val method = if (scope == "track") "track.getTopTags" else "artist.getTopTags"
        val url = "https://ws.audioscrobbler.com/2.0/?method=$method&artist=${encode(artist)}" +
            (if (scope == "track") "&track=${encode(title)}" else "") +
            "&api_key=${encode(BuildConfig.LASTFM_API_KEY)}&format=json&autocorrect=1"
        val json = when (val fetched = getJson(url, lastFm = true)) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> return emptyList<GenreTag>() to false
            FetchResult.NetworkError -> return emptyList<GenreTag>() to true
        }
        if (json.optInt("error") == 29) {
            lastFmCooldownUntil = System.currentTimeMillis() + 60_000L
            return emptyList<GenreTag>() to true
        }
        return parseLastFmTags(json) to false
    }

    private suspend fun deezerGenre(artist: String, title: String): Pair<String?, Boolean> {
        var hadError = false
        awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
        val strictRes = getJson(DeezerSearchApi.buildTrackSearchUrl(artist, title))
        var albumId = when (strictRes) {
            is FetchResult.Success -> DeezerSearchApi.findMatchingAlbumId(strictRes.json, artist, title)
            FetchResult.NotFound -> null
            FetchResult.NetworkError -> { hadError = true; null }
        }
        if (albumId == null && !hadError) {
            awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
            val broadRes = getJson(DeezerSearchApi.buildFallbackSearchUrl(artist, title))
            albumId = when (broadRes) {
                is FetchResult.Success -> DeezerSearchApi.findMatchingAlbumId(broadRes.json, artist, title)
                FetchResult.NotFound -> null
                FetchResult.NetworkError -> { hadError = true; null }
            }
        }
        if (albumId == null) return null to hadError

        awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
        val albumJson = when (val res = getJson(DeezerSearchApi.buildAlbumUrl(albumId))) {
            is FetchResult.Success -> res.json
            FetchResult.NotFound -> return null to hadError
            FetchResult.NetworkError -> return null to true
        }
        val (directGenre, genreId) = DeezerSearchApi.extractAlbumGenre(albumJson, title)
        if (directGenre != null) return directGenre to hadError
        if (genreId != null) {
            awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
            val genreJson = when (val res = getJson(DeezerSearchApi.buildGenreUrl(genreId))) {
                is FetchResult.Success -> res.json
                FetchResult.NotFound -> return null to hadError
                FetchResult.NetworkError -> return null to true
            }
            return DeezerSearchApi.parseGenreName(genreJson, title) to hadError
        }
        return null to hadError
    }

    private suspend fun musicBrainzTags(artist: String, title: String): Pair<Pair<List<GenreTag>, String>?, Boolean> {
        var hadError = false
        val safeTitle = escapeLucenePhrase(GenreTags.sanitizeTitle(title))
        val safeArtist = escapeLucenePhrase(GenreTags.primaryArtist(artist))
        val query = "recording:\"$safeTitle\" AND artist:\"$safeArtist\""
        val search = when (val res = getJson("https://musicbrainz.org/ws/2/recording/?query=${encode(query)}&fmt=json&limit=5", musicBrainz = true)) {
            is FetchResult.Success -> res.json
            FetchResult.NotFound -> null
            FetchResult.NetworkError -> { hadError = true; null }
        }
        val recordings = search?.optJSONArray("recordings") ?: JSONArray()
        for (i in 0 until recordings.length()) {
            val candidate = recordings.optJSONObject(i) ?: continue
            if (!GenreTags.titlesMatch(candidate.optString("title"), title)) continue
            val credit = candidate.optJSONArray("artist-credit")?.optJSONObject(0)
            val candidateArtist = credit?.optJSONObject("artist")?.optString("name") ?: continue
            if (!GenreTags.artistsMatch(candidateArtist, artist)) continue
            val id = candidate.optString("id")
            if (id.isBlank()) continue
            val recording = when (val res = getJson("https://musicbrainz.org/ws/2/recording/$id?inc=genres+tags&fmt=json", musicBrainz = true)) {
                is FetchResult.Success -> res.json
                FetchResult.NotFound -> null
                FetchResult.NetworkError -> { hadError = true; null }
            }
            val recordingTags = readTags(recording?.optJSONArray("genres")) + readTags(recording?.optJSONArray("tags"))
            if (GenreTags.score(recordingTags, 0.82, title) != null) return (recordingTags to "recording") to hadError
            val artistId = credit.optJSONObject("artist")?.optString("id").orEmpty()
            if (artistId.isNotBlank()) {
                val artistJson = when (val res = getJson("https://musicbrainz.org/ws/2/artist/$artistId?inc=genres+tags&fmt=json", musicBrainz = true)) {
                    is FetchResult.Success -> res.json
                    FetchResult.NotFound -> null
                    FetchResult.NetworkError -> { hadError = true; null }
                }
                val artistTags = readTags(artistJson?.optJSONArray("genres")) + readTags(artistJson?.optJSONArray("tags"))
                if (GenreTags.score(artistTags, 0.65, title) != null) return (artistTags to "artist") to hadError
            }
        }
        val artistSearch = when (val res = getJson("https://musicbrainz.org/ws/2/artist/?query=${encode("artist:\"$safeArtist\"")}&fmt=json&limit=3", musicBrainz = true)) {
            is FetchResult.Success -> res.json
            FetchResult.NotFound -> null
            FetchResult.NetworkError -> { hadError = true; null }
        }
        val artists = artistSearch?.optJSONArray("artists") ?: return null to hadError
        for (i in 0 until artists.length()) {
            val candidate = artists.optJSONObject(i) ?: continue
            if (!GenreTags.artistsMatch(candidate.optString("name"), artist)) continue
            val id = candidate.optString("id")
            if (id.isBlank()) continue
            val details = when (val res = getJson("https://musicbrainz.org/ws/2/artist/$id?inc=genres+tags&fmt=json", musicBrainz = true)) {
                is FetchResult.Success -> res.json
                FetchResult.NotFound -> null
                FetchResult.NetworkError -> { hadError = true; null }
            }
            val tags = readTags(details?.optJSONArray("genres")) + readTags(details?.optJSONArray("tags"))
            if (GenreTags.score(tags, 0.65, title) != null) return (tags to "artist") to hadError
        }
        return null to hadError
    }

    private suspend fun itunesGenre(artist: String, title: String): Pair<String?, Boolean> {
        awaitRateLimit(itunesLock, 1200L, { lastItunesCall }, { lastItunesCall = it })
        val json = when (val fetched = getJson(ITunesSearchApi.buildSearchUrl(artist, title))) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> return null to false
            FetchResult.NetworkError -> return null to true
        }
        return parseItunesGenre(json, artist, title) to false
    }

    private suspend fun itunesArtistGenre(artist: String, title: String): Pair<String?, Boolean> {
        awaitRateLimit(itunesLock, 1200L, { lastItunesCall }, { lastItunesCall = it })
        val json = when (val fetched = getJson(ITunesSearchApi.buildArtistSearchUrl(artist))) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> return null to false
            FetchResult.NetworkError -> return null to true
        }
        return parseItunesArtistGenre(json, artist, title) to false
    }

    internal fun parseItunesGenre(json: JSONObject, artist: String, title: String): String? {
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (!GenreTags.titlesMatch(item.optString("trackName"), title) ||
                !ITunesSearchApi.matchesCreditedArtist(item.optString("artistName"), artist)
            ) continue
            val rawGenre = item.optString("primaryGenreName")
            if (rawGenre.isNotBlank()) {
                val genre = GenreTags.mapTag(rawGenre) ?: GenreClassifier.normalizeApiGenre(rawGenre)
                if (genre != "Other") return GenreTags.withTitleLanguage(genre, title)
            }
        }
        return null
    }

    internal fun parseItunesArtistGenre(json: JSONObject, artist: String, title: String): String? {
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (!ITunesSearchApi.matchesCreditedArtist(item.optString("artistName"), artist)) continue
            val rawGenre = item.optString("primaryGenreName")
            if (rawGenre.isNotBlank()) {
                val genre = GenreTags.mapTag(rawGenre) ?: GenreClassifier.normalizeApiGenre(rawGenre)
                if (genre != "Other") return GenreTags.withTitleLanguage(genre, title)
            }
        }
        return null
    }

    private fun readTags(array: JSONArray?): List<GenreTag> = buildList {
        if (array == null) return@buildList
        for (i in 0 until array.length()) {
            val tag = array.optJSONObject(i) ?: continue
            val count = tag.optInt("count", 1)
            add(GenreTag(tag.optString("name"), count))
        }
    }

    internal fun parseLastFmTags(json: JSONObject): List<GenreTag> =
        readTags(json.optJSONObject("toptags")?.optJSONArray("tag"))

    private suspend fun getJson(url: String, musicBrainz: Boolean = false, lastFm: Boolean = false): FetchResult {
        if (musicBrainz) {
            awaitRateLimit(musicBrainzLock, 1100L, { lastMusicBrainzCall }, { lastMusicBrainzCall = it })
        }
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return FetchResult.NetworkError
        }
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "AfterTaste/${BuildConfig.VERSION_NAME} (https://github.com/skychaze/Aftertaste)")
            val code = connection.responseCode
            if (code == 429) {
                if (lastFm) lastFmCooldownUntil = System.currentTimeMillis() + 60_000L
                return FetchResult.NetworkError
            }
            if (code == 404) return FetchResult.NotFound
            if (code >= 500 || code != 200) return FetchResult.NetworkError
            FetchResult.Success(JSONObject(connection.inputStream.bufferedReader().use { it.readText() }))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MusicGenreResolver", "Genre lookup failed: ${e.javaClass.simpleName}")
            FetchResult.NetworkError
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}
