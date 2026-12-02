package com.example.tracker

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.AppDatabase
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
    private const val SOURCE_VERSION = "v2_"
    private const val REMOTE_TTL_MS = 2_592_000_000L // 30 days
    private const val FALLBACK_TTL_MS = 86_400_000L  // 24 hours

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

    suspend fun resolveGenre(artist: String?, title: String?, album: String?, context: Context? = null): String =
        withContext(Dispatchers.IO) {
            val key = GenreTags.trackKey(artist, title) ?: return@withContext "Other"
            withKeyLock(key) {
                val dao = context?.let { AppDatabase.getInstance(it).musicTrackerDao() }
                dao?.getResolvedGenre(key)?.let { cached ->
                    val ttl = cacheTtlMs(cached.source)
                    if (cached.source == "manual" ||
                        (cached.source.startsWith(SOURCE_VERSION) && System.currentTimeMillis() - cached.resolvedAt < ttl)
                    ) return@withKeyLock cached.genre
                }

                val cleanArtist = GenreTags.cleanArtist(artist)
                val cleanTitle = title.orEmpty().trim()
                val cleanAlbum = album.orEmpty().trim()
                if (GenreTags.isPlaceholderArtist(cleanArtist)) {
                    val local = GenreClassifier.classify(cleanArtist, cleanTitle, cleanAlbum)
                    return@withKeyLock GenreTags.withTitleLanguage(local, cleanTitle)
                }

                val outcome = resolveSources(cleanArtist, cleanTitle, cleanAlbum)
                val result = outcome.resolution
                val isFallback = result.source == "local" || result.source == "unknown"
                if (isFallback && outcome.hadNetworkError) {
                    return@withKeyLock dao?.getResolvedGenre(key)
                        ?.takeIf { it.source == "manual" }?.genre
                        ?: result.genre
                }
                val entity = ResolvedGenreEntity(
                    trackKey = key,
                    genre = result.genre,
                    confidence = result.confidence,
                    source = SOURCE_VERSION + result.source,
                    resolvedAt = System.currentTimeMillis()
                )
                dao?.putResolvedGenreIfNotManual(entity) ?: result.genre
            }
        }

    internal fun cacheTtlMs(source: String): Long =
        if (source.endsWith("unknown") || source.endsWith("local")) FALLBACK_TTL_MS else REMOTE_TTL_MS

    internal fun escapeLucenePhrase(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace(Regex("[\\r\\n]+"), " ")
            .trim()

    private suspend fun resolveSources(artist: String, title: String, album: String): LookupOutcome {
        var hadNetworkError = false

        if (BuildConfig.LASTFM_API_KEY.isNotBlank()) {
            val (trackTags, trackErr) = lastFmTags("track", artist, title)
            if (trackErr) hadNetworkError = true
            GenreTags.score(trackTags, 0.95, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_track"), hadNetworkError)
            }

            val (artistTags, artistErr) = lastFmTags("artist", artist, title)
            if (artistErr) hadNetworkError = true
            GenreTags.score(artistTags, 0.75, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_artist"), hadNetworkError)
            }
        }

        val (itunesResult, itunesErr) = itunesGenre(artist, title)
        if (itunesErr) hadNetworkError = true
        itunesResult?.let {
            return LookupOutcome(GenreResolution(it, 0.9, "itunes"), hadNetworkError)
        }

        val (mbResult, mbErr) = musicBrainzTags(artist, title)
        if (mbErr) hadNetworkError = true
        mbResult?.let { (tags, scope) ->
            GenreTags.score(tags, if (scope == "recording") 0.82 else 0.65, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "musicbrainz_$scope"), hadNetworkError)
            }
        }

        val local = GenreClassifier.classify(artist, title, album)
        val labeled = GenreTags.withTitleLanguage(local, title)
        val fallback = GenreResolution(
            genre = labeled,
            confidence = if (labeled == "Other") 0.0 else 0.4,
            source = if (labeled == "Other") "unknown" else "local"
        )
        return LookupOutcome(fallback, hadNetworkError)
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

    private suspend fun musicBrainzTags(artist: String, title: String): Pair<Pair<List<GenreTag>, String>?, Boolean> {
        var hadError = false
        val safeTitle = escapeLucenePhrase(title)
        val safeArtist = escapeLucenePhrase(artist)
        val query = "recording:\"$safeTitle\" AND artist:\"$safeArtist\""
        val search = when (val res = getJson("https://musicbrainz.org/ws/2/recording/?query=${encode(query)}&fmt=json&limit=3", musicBrainz = true)) {
            is FetchResult.Success -> res.json
            FetchResult.NotFound -> null
            FetchResult.NetworkError -> { hadError = true; null }
        }
        val recordings = search?.optJSONArray("recordings") ?: JSONArray()
        for (i in 0 until recordings.length()) {
            val candidate = recordings.optJSONObject(i) ?: continue
            if (GenreTags.normalize(candidate.optString("title")) != GenreTags.normalize(title)) continue
            val credit = candidate.optJSONArray("artist-credit")?.optJSONObject(0)
            val candidateArtist = credit?.optJSONObject("artist")?.optString("name") ?: continue
            if (GenreTags.normalize(candidateArtist) != GenreTags.normalize(artist)) continue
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
            if (GenreTags.normalize(candidate.optString("name")) != GenreTags.normalize(artist)) continue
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
        awaitRateLimit(itunesLock, 3100L, { lastItunesCall }, { lastItunesCall = it })
        val json = when (val fetched = getJson(ITunesSearchApi.buildSearchUrl(artist, title))) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> return null to false
            FetchResult.NetworkError -> return null to true
        }
        return parseItunesGenre(json, artist, title) to false
    }

    internal fun parseItunesGenre(json: JSONObject, artist: String, title: String): String? {
        val results = json.optJSONArray("results") ?: return null
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (GenreTags.normalize(item.optString("trackName")) != GenreTags.normalize(title) ||
                !ITunesSearchApi.matchesCreditedArtist(item.optString("artistName"), artist)
            ) continue
            val rawGenre = item.optString("primaryGenreName")
            if (rawGenre.isNotBlank()) {
                val genre = GenreTags.mapTag(rawGenre) ?: GenreClassifier.normalizeApiGenre(rawGenre)
                return GenreTags.withTitleLanguage(genre, title)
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
