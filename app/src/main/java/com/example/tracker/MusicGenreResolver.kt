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
    private const val MEMORY_CACHE_TTL_MS = 900_000L // 15 minutes
    private const val MEMORY_CACHE_MAX_ENTRIES = 256
    private const val PROVIDER_COOLDOWN_MS = 30_000L
    private const val LASTFM_COOLDOWN_MS = 60_000L
    private const val RELIABLE_ARTIST_CACHE_CONFIDENCE = 0.60
    private const val MAX_MB_RECORDING_LOOKUPS = 2
    private const val MAX_MB_ARTIST_LOOKUPS = 2

    private val genericArtists = setOf(
        "various artists", "various", "soundtrack", "original soundtrack",
        "original motion picture soundtrack", "original cast", "cast",
        "original broadway cast", "ost", "unknown"
    )
    private val reliableArtistCacheSources = setOf(
        "lastfm_track", "lastfm_artist", "itunes", "deezer",
        "itunes_artist", "musicbrainz_recording", "metadata"
    )

    /**
     * Optional last-resort fallback provider (kept null under Option A; ready for future Option B).
     */
    @Volatile
    var optionalFallbackProvider: GenreFallbackProvider? = null

    private enum class ApiProvider { LASTFM, ITUNES, DEEZER, MUSICBRAINZ }

    private class KeyLock {
        val mutex = Mutex()
        var waiters = 0
    }

    private data class TimedCacheEntry<T>(val value: T, val storedAt: Long)

    private class BoundedTtlCache<K, V>(
        private val maxEntries: Int,
        private val ttlMs: Long
    ) {
        private val map = object : LinkedHashMap<K, TimedCacheEntry<V>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, TimedCacheEntry<V>>?): Boolean =
                size > maxEntries
        }

        @Synchronized
        fun get(key: K, now: Long = System.currentTimeMillis()): TimedCacheEntry<V>? {
            val entry = map[key] ?: return null
            if (now - entry.storedAt >= ttlMs) {
                map.remove(key)
                return null
            }
            return entry
        }

        @Synchronized
        fun put(key: K, value: V, now: Long = System.currentTimeMillis()) {
            map[key] = TimedCacheEntry(value, now)
        }

        @Synchronized
        fun clear() {
            map.clear()
        }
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

    private data class ItunesSongLookup(
        val trackGenre: String?,
        val artistConsensusBaseGenre: String?,
        val hadNetworkError: Boolean
    )

    private val keyLocksGuard = Any()
    private val keyLocks = HashMap<String, KeyLock>()

    private val musicBrainzLock = Any()
    private var lastMusicBrainzCall = 0L
    @Volatile private var musicBrainzCooldownUntil = 0L
    private val itunesLock = Any()
    private var lastItunesCall = 0L
    @Volatile private var itunesCooldownUntil = 0L
    private val deezerLock = Any()
    private var lastDeezerCall = 0L
    @Volatile private var deezerCooldownUntil = 0L
    private val lastFmLock = Any()
    private var lastLastFmCall = 0L
    @Volatile private var lastFmCooldownUntil = 0L

    private val lastFmArtistCache = BoundedTtlCache<String, List<GenreTag>>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)
    private val itunesArtistCache = BoundedTtlCache<String, String?>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)
    private val deezerAlbumCache = BoundedTtlCache<Long, String?>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)
    private val deezerGenreIdCache = BoundedTtlCache<Int, String?>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)
    private val musicBrainzArtistCache = BoundedTtlCache<String, List<GenreTag>>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)
    private val musicBrainzArtistByIdCache = BoundedTtlCache<String, List<GenreTag>>(MEMORY_CACHE_MAX_ENTRIES, MEMORY_CACHE_TTL_MS)

    internal fun clearRuntimeCaches() {
        lastFmArtistCache.clear()
        itunesArtistCache.clear()
        deezerAlbumCache.clear()
        deezerGenreIdCache.clear()
        musicBrainzArtistCache.clear()
        musicBrainzArtistByIdCache.clear()
        lastFmCooldownUntil = 0L
        itunesCooldownUntil = 0L
        deezerCooldownUntil = 0L
        musicBrainzCooldownUntil = 0L
    }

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
        metadataGenre: String? = null,
        retryUnknown: Boolean = false,
        preferArtistCache: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val key = GenreTags.trackKey(artist, title) ?: return@withContext "Other"
        withKeyLock(key) {
            val dao = context?.let { AppDatabase.getInstance(it).musicTrackerDao() }
            dao?.getResolvedGenre(key)?.let { cached ->
                val ttl = cacheTtlMs(cached.source)
                if (cached.source == "manual" ||
                    (!(retryUnknown && cached.genre.equals("Other", true)) &&
                        cached.source != "v3_unknown" && cached.source.startsWith(SOURCE_VERSION) && System.currentTimeMillis() - cached.resolvedAt < ttl)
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

            val outcome = resolveSources(cleanArtist, cleanTitle, cleanAlbum, dao, preferArtistCache)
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
        jobId: String,
        retryUnknown: Boolean,
        onProgress: suspend (processed: Int, total: Int) -> Unit = { _, _ -> }
    ): com.example.data.ScanCounts = withContext(Dispatchers.IO) {
        var (checked, updated) = repository.scanCounts(jobId)
        var rows = repository.getUnclassifiedTracksSync(retryUnknown, jobId)
        while (rows.isNotEmpty()) {
            val total = checked + rows.size
            onProgress(checked, total)
            for (row in rows) {
                val resolved = resolveGenre(
                    row.artist, row.title, row.album, context,
                    retryUnknown = retryUnknown, preferArtistCache = !retryUnknown
                )
                val classified = if (resolved.isNotBlank() && !resolved.equals("Other", ignoreCase = true)) {
                    // A new lookup may already have updated the track in the cache transaction.
                    repository.updateUnclassifiedSessionsForTrack(row.artist, row.title, resolved)
                    repository.hasAutomaticGenre(row.trackKey, resolved)
                } else false
                repository.recordAttempt(row.trackKey, jobId, classified)
                if (classified) updated++
                checked++
                onProgress(checked, total)
            }
            // Include songs that arrived while this unique worker was active.
            rows = repository.getUnclassifiedTracksSync()
        }
        com.example.data.ScanCounts(checked, updated)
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

    internal fun isCacheableArtist(artist: String?): Boolean {
        val primary = GenreTags.normalize(GenreTags.primaryArtist(artist))
        return primary.isNotBlank() &&
            !GenreTags.isPlaceholderArtist(primary) &&
            primary !in genericArtists
    }

    internal fun isReliableArtistCache(entry: ResolvedGenreEntity, now: Long = System.currentTimeMillis()): Boolean {
        if (entry.genre.isBlank() || entry.genre.equals("Other", ignoreCase = true)) return false
        if (now - entry.resolvedAt >= REMOTE_TTL_MS) return false
        if (entry.source == "manual") return true
        val prefix = SOURCE_VERSION + "artist_cache_"
        if (!entry.source.startsWith(prefix)) return false
        val origin = entry.source.removePrefix(prefix)
        return origin in reliableArtistCacheSources && entry.confidence >= RELIABLE_ARTIST_CACHE_CONFIDENCE
    }

    private suspend fun warmArtistCache(
        dao: MusicTrackerDao?,
        artist: String,
        genre: String,
        confidence: Double,
        source: String
    ) {
        if (dao == null || !isCacheableArtist(artist)) return
        val artistKey = GenreTags.artistCacheKey(artist) ?: return
        val now = System.currentTimeMillis()
        val isSoloOrArtistSource = GenreTags.splitArtists(artist).size <= 1 || source.endsWith("_artist")
        val effectiveConfidence = if (isSoloOrArtistSource) confidence else (confidence * 0.9).coerceAtMost(0.65)
        dao.getResolvedGenre(artistKey)?.let { existing ->
            if (existing.source == "manual") return
            val existingFresh = existing.genre.isNotBlank() &&
                !existing.genre.equals("Other", ignoreCase = true) &&
                now - existing.resolvedAt < REMOTE_TTL_MS
            if (existingFresh && existing.confidence > effectiveConfidence) return
        }
        dao.putResolvedGenreIfNotManual(
            ResolvedGenreEntity(
                trackKey = artistKey,
                genre = genre,
                confidence = effectiveConfidence,
                source = SOURCE_VERSION + "artist_cache_" + source,
                resolvedAt = now
            )
        )
    }

    private suspend fun cachedArtistGenre(
        dao: MusicTrackerDao?,
        artist: String,
        title: String,
        requireReliable: Boolean
    ): GenreResolution? {
        if (dao == null || !isCacheableArtist(artist)) return null
        val artistKey = GenreTags.artistCacheKey(artist) ?: return null
        val now = System.currentTimeMillis()
        val cached = dao.getResolvedGenre(artistKey) ?: return null
        if (requireReliable) {
            if (!isReliableArtistCache(cached, now)) return null
            // Avoid short-circuiting cross-genre collaborations when another credited artist
            // already has a conflicting reliable genre in the cache.
            val credited = GenreTags.splitArtists(artist)
            if (credited.size > 1) {
                for (secondary in credited.drop(1)) {
                    if (!isCacheableArtist(secondary)) continue
                    val secondaryKey = GenreTags.artistCacheKey(secondary) ?: continue
                    if (secondaryKey == artistKey) continue
                    val secondaryEntry = dao.getResolvedGenre(secondaryKey) ?: continue
                    if (isReliableArtistCache(secondaryEntry, now) &&
                        !secondaryEntry.genre.equals(cached.genre, ignoreCase = true)
                    ) {
                        return null
                    }
                }
            }
        } else {
            if (cached.genre.isBlank() ||
                cached.genre.equals("Other", ignoreCase = true) ||
                (cached.source != "manual" && !cached.source.startsWith(SOURCE_VERSION)) ||
                now - cached.resolvedAt >= REMOTE_TTL_MS
            ) return null
        }
        val labeled = GenreTags.withTitleLanguage(cached.genre, title)
        val confidence = if (requireReliable) cached.confidence.coerceAtMost(0.72) else 0.62
        return GenreResolution(labeled, confidence, "artist_cache")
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
        dao: MusicTrackerDao?,
        preferArtistCache: Boolean
    ): LookupOutcome {
        var hadNetworkError = false
        val primaryArtist = GenreTags.primaryArtist(artist)
        val cleanTitle = GenreTags.sanitizeTitle(title)

        val cacheableArtist = isCacheableArtist(artist)

        // 0. Reliable artist cache from previous remote/metadata resolutions
        if (preferArtistCache && cacheableArtist) {
            cachedArtistGenre(dao, artist, title, requireReliable = true)?.let {
                return LookupOutcome(it, hadNetworkError = false)
            }
        }

        // 1. Last.fm (when configured)
        if (BuildConfig.LASTFM_API_KEY.isNotBlank() && primaryArtist.isNotBlank()) {
            val (trackTags, trackErr) = lastFmTags("track", primaryArtist, cleanTitle)
            if (trackErr) hadNetworkError = true
            GenreTags.score(trackTags, 0.95, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_track"), hadNetworkError)
            }

            if (cacheableArtist) {
                val (artistTags, artistErr) = lastFmTags("artist", primaryArtist, cleanTitle)
                if (artistErr) hadNetworkError = true
                GenreTags.score(artistTags, 0.75, title)?.let {
                    return LookupOutcome(GenreResolution(it.genre, it.confidence, "lastfm_artist"), hadNetworkError)
                }
            }
        }

        // 2. iTunes Song Search (sanitized + fuzzy match, capturing artist consensus from the same response)
        val itunesLookup = itunesTrackAndArtistHint(artist, title, captureArtistConsensus = cacheableArtist)
        if (itunesLookup.hadNetworkError) hadNetworkError = true
        itunesLookup.trackGenre?.let {
            return LookupOutcome(GenreResolution(it, 0.9, "itunes"), hadNetworkError)
        }

        // 3. Deezer Public Catalog API (free, no key required)
        val (deezerResult, deezerErr) = deezerGenre(artist, title)
        if (deezerErr) hadNetworkError = true
        deezerResult?.let {
            return LookupOutcome(GenreResolution(it, 0.86, "deezer"), hadNetworkError)
        }

        // 4. iTunes Artist Fallback (reuse song-search consensus if present before making a second HTTP call)
        if (cacheableArtist) {
            itunesLookup.artistConsensusBaseGenre?.let { baseGenre ->
                val artistKey = GenreTags.normalize(primaryArtist)
                if (artistKey.isNotBlank()) itunesArtistCache.put(artistKey, baseGenre)
                return LookupOutcome(
                    GenreResolution(GenreTags.withTitleLanguage(baseGenre, title), 0.76, "itunes_artist"),
                    hadNetworkError
                )
            }
            if (primaryArtist.isNotBlank()) {
                val (itunesArtistResult, itunesArtistErr) = itunesArtistGenre(artist, title)
                if (itunesArtistErr) hadNetworkError = true
                itunesArtistResult?.let {
                    return LookupOutcome(GenreResolution(it, 0.76, "itunes_artist"), hadNetworkError)
                }
            }
        }

        // 5. MusicBrainz Recording -> Artist (sanitized + fuzzy match)
        val (mbResult, mbErr) = musicBrainzTags(artist, title, allowArtistFallback = cacheableArtist)
        if (mbErr) hadNetworkError = true
        mbResult?.let { (tags, scope) ->
            GenreTags.score(tags, if (scope == "recording") 0.82 else 0.65, title)?.let {
                return LookupOutcome(GenreResolution(it.genre, it.confidence, "musicbrainz_$scope"), hadNetworkError)
            }
        }

        // 6. Artist-level cache fallback (covers lower-confidence or conflicting-collab entries)
        cachedArtistGenre(dao, artist, title, requireReliable = false)?.let {
            return LookupOutcome(it, hadNetworkError)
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
        val artistCacheKey = if (scope == "artist") GenreTags.normalize(artist) else null
        if (artistCacheKey != null) {
            if (artistCacheKey.isBlank()) return emptyList<GenreTag>() to false
            lastFmArtistCache.get(artistCacheKey)?.let { return it.value to false }
        }
        if (System.currentTimeMillis() < lastFmCooldownUntil) return emptyList<GenreTag>() to true
        awaitRateLimit(lastFmLock, 1100L, { lastLastFmCall }, { lastLastFmCall = it })
        val method = if (scope == "track") "track.getTopTags" else "artist.getTopTags"
        val url = "https://ws.audioscrobbler.com/2.0/?method=$method&artist=${encode(artist)}" +
            (if (scope == "track") "&track=${encode(title)}" else "") +
            "&api_key=${encode(BuildConfig.LASTFM_API_KEY)}&format=json&autocorrect=1"
        val json = when (val fetched = getJson(url, provider = ApiProvider.LASTFM)) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> {
                if (artistCacheKey != null) lastFmArtistCache.put(artistCacheKey, emptyList())
                return emptyList<GenreTag>() to false
            }
            FetchResult.NetworkError -> return emptyList<GenreTag>() to true
        }
        val errorCode = json.optInt("error")
        if (errorCode == 29) {
            lastFmCooldownUntil = System.currentTimeMillis() + LASTFM_COOLDOWN_MS
            return emptyList<GenreTag>() to true
        }
        if (errorCode == 8 || errorCode == 11 || errorCode == 16) {
            return emptyList<GenreTag>() to true
        }
        val tags = parseLastFmTags(json)
        if (artistCacheKey != null) lastFmArtistCache.put(artistCacheKey, tags)
        return tags to false
    }

    private fun isDeezerQuotaError(json: JSONObject): Boolean =
        json.optJSONObject("error")?.optInt("code", 0) == 4

    private suspend fun deezerGenre(artist: String, title: String): Pair<String?, Boolean> {
        if (System.currentTimeMillis() < deezerCooldownUntil) return null to true
        var hadError = false
        awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
        val strictRes = getJson(DeezerSearchApi.buildTrackSearchUrl(artist, title), provider = ApiProvider.DEEZER)
        var albumId = when (strictRes) {
            is FetchResult.Success -> {
                if (isDeezerQuotaError(strictRes.json)) {
                    deezerCooldownUntil = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
                    return null to true
                }
                DeezerSearchApi.findMatchingAlbumId(strictRes.json, artist, title)
            }
            FetchResult.NotFound -> null
            FetchResult.NetworkError -> { hadError = true; null }
        }
        if (albumId == null && !hadError) {
            if (System.currentTimeMillis() < deezerCooldownUntil) return null to true
            awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
            val broadRes = getJson(DeezerSearchApi.buildFallbackSearchUrl(artist, title), provider = ApiProvider.DEEZER)
            albumId = when (broadRes) {
                is FetchResult.Success -> {
                    if (isDeezerQuotaError(broadRes.json)) {
                        deezerCooldownUntil = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
                        return null to true
                    }
                    DeezerSearchApi.findMatchingAlbumId(broadRes.json, artist, title)
                }
                FetchResult.NotFound -> null
                FetchResult.NetworkError -> { hadError = true; null }
            }
        }
        if (albumId == null) return null to hadError

        deezerAlbumCache.get(albumId)?.let { cached ->
            return cached.value?.let { GenreTags.withTitleLanguage(it, title) } to hadError
        }

        if (System.currentTimeMillis() < deezerCooldownUntil) return null to true
        awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
        val albumJson = when (val res = getJson(DeezerSearchApi.buildAlbumUrl(albumId), provider = ApiProvider.DEEZER)) {
            is FetchResult.Success -> {
                if (isDeezerQuotaError(res.json)) {
                    deezerCooldownUntil = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
                    return null to true
                }
                res.json
            }
            FetchResult.NotFound -> {
                deezerAlbumCache.put(albumId, null)
                return null to hadError
            }
            FetchResult.NetworkError -> return null to true
        }
        val (directBaseGenre, genreId) = DeezerSearchApi.extractAlbumGenre(albumJson, "")
        if (directBaseGenre != null) {
            deezerAlbumCache.put(albumId, directBaseGenre)
            return GenreTags.withTitleLanguage(directBaseGenre, title) to hadError
        }
        if (genreId != null) {
            deezerGenreIdCache.get(genreId)?.let { cached ->
                deezerAlbumCache.put(albumId, cached.value)
                return cached.value?.let { GenreTags.withTitleLanguage(it, title) } to hadError
            }
            if (System.currentTimeMillis() < deezerCooldownUntil) return null to true
            awaitRateLimit(deezerLock, 450L, { lastDeezerCall }, { lastDeezerCall = it })
            val genreJson = when (val res = getJson(DeezerSearchApi.buildGenreUrl(genreId), provider = ApiProvider.DEEZER)) {
                is FetchResult.Success -> {
                    if (isDeezerQuotaError(res.json)) {
                        deezerCooldownUntil = System.currentTimeMillis() + PROVIDER_COOLDOWN_MS
                        return null to true
                    }
                    res.json
                }
                FetchResult.NotFound -> {
                    deezerGenreIdCache.put(genreId, null)
                    deezerAlbumCache.put(albumId, null)
                    return null to hadError
                }
                FetchResult.NetworkError -> return null to true
            }
            val parsedBaseGenre = DeezerSearchApi.parseGenreName(genreJson, "")
            deezerGenreIdCache.put(genreId, parsedBaseGenre)
            deezerAlbumCache.put(albumId, parsedBaseGenre)
            return parsedBaseGenre?.let { GenreTags.withTitleLanguage(it, title) } to hadError
        }
        deezerAlbumCache.put(albumId, null)
        return null to hadError
    }

    private suspend fun fetchMusicBrainzArtistTags(artistId: String): Pair<List<GenreTag>, Boolean> {
        musicBrainzArtistByIdCache.get(artistId)?.let { return it.value to false }
        if (System.currentTimeMillis() < musicBrainzCooldownUntil) return emptyList<GenreTag>() to true
        return when (val res = getJson("https://musicbrainz.org/ws/2/artist/$artistId?inc=genres+tags&fmt=json", provider = ApiProvider.MUSICBRAINZ)) {
            is FetchResult.Success -> {
                val tags = readTags(res.json.optJSONArray("genres")) + readTags(res.json.optJSONArray("tags"))
                musicBrainzArtistByIdCache.put(artistId, tags)
                tags to false
            }
            FetchResult.NotFound -> {
                musicBrainzArtistByIdCache.put(artistId, emptyList())
                emptyList<GenreTag>() to false
            }
            FetchResult.NetworkError -> emptyList<GenreTag>() to true
        }
    }

    private suspend fun musicBrainzTags(
        artist: String,
        title: String,
        allowArtistFallback: Boolean = true
    ): Pair<Pair<List<GenreTag>, String>?, Boolean> {
        val safeTitle = escapeLucenePhrase(GenreTags.sanitizeTitle(title))
        val primaryArtist = GenreTags.primaryArtist(artist)
        val safeArtist = escapeLucenePhrase(primaryArtist)
        if (safeArtist.isBlank()) return null to false
        val artistKey = GenreTags.normalize(primaryArtist)

        var hadError = false
        var matchedArtistId: String? = null
        if (safeTitle.isNotBlank()) {
            if (System.currentTimeMillis() < musicBrainzCooldownUntil) return null to true
            val query = "recording:\"$safeTitle\" AND artist:\"$safeArtist\""
            val search = when (val res = getJson("https://musicbrainz.org/ws/2/recording/?query=${encode(query)}&fmt=json&limit=5", provider = ApiProvider.MUSICBRAINZ)) {
                is FetchResult.Success -> res.json
                FetchResult.NotFound -> null
                FetchResult.NetworkError -> return null to true
            }
            val recordings = search?.optJSONArray("recordings") ?: JSONArray()
            val checkedRecordingIds = HashSet<String>()
            var detailLookups = 0
            for (i in 0 until recordings.length()) {
                val candidate = recordings.optJSONObject(i) ?: continue
                if (!GenreTags.titlesMatch(candidate.optString("title"), title)) continue
                val credit = candidate.optJSONArray("artist-credit")?.optJSONObject(0)
                val candidateArtist = credit?.optJSONObject("artist")?.optString("name") ?: continue
                if (!GenreTags.artistsMatch(candidateArtist, artist)) continue
                if (matchedArtistId == null) {
                    matchedArtistId = credit.optJSONObject("artist")?.optString("id")?.takeIf { it.isNotBlank() }
                }
                val inlineTags = readTags(candidate.optJSONArray("tags"))
                if (GenreTags.score(inlineTags, 0.82, title) != null) {
                    return (inlineTags to "recording") to hadError
                }
                val id = candidate.optString("id")
                if (id.isBlank() || !checkedRecordingIds.add(id) || detailLookups >= MAX_MB_RECORDING_LOOKUPS) continue
                detailLookups++
                val recording = when (val res = getJson("https://musicbrainz.org/ws/2/recording/$id?inc=genres+tags&fmt=json", provider = ApiProvider.MUSICBRAINZ)) {
                    is FetchResult.Success -> res.json
                    FetchResult.NotFound -> null
                    FetchResult.NetworkError -> { hadError = true; break }
                }
                val recordingTags = readTags(recording?.optJSONArray("genres")) + readTags(recording?.optJSONArray("tags"))
                if (GenreTags.score(recordingTags, 0.82, title) != null) {
                    return (recordingTags to "recording") to hadError
                }
            }
            if (hadError) return null to true
        }

        if (!allowArtistFallback) return null to false

        if (artistKey.isNotBlank()) {
            musicBrainzArtistCache.get(artistKey)?.let { cached ->
                val scored = if (GenreTags.score(cached.value, 0.65, title) != null) cached.value to "artist" else null
                return scored to false
            }
        }

        if (matchedArtistId != null) {
            val (artistTags, artistErr) = fetchMusicBrainzArtistTags(matchedArtistId)
            if (artistErr) return null to true
            if (artistKey.isNotBlank()) musicBrainzArtistCache.put(artistKey, artistTags)
            val scored = if (GenreTags.score(artistTags, 0.65, title) != null) artistTags to "artist" else null
            return scored to false
        }

        if (System.currentTimeMillis() < musicBrainzCooldownUntil) return null to true
        val artistSearch = when (val res = getJson("https://musicbrainz.org/ws/2/artist/?query=${encode("artist:\"$safeArtist\"")}&fmt=json&limit=3", provider = ApiProvider.MUSICBRAINZ)) {
            is FetchResult.Success -> res.json
            FetchResult.NotFound -> {
                if (artistKey.isNotBlank()) musicBrainzArtistCache.put(artistKey, emptyList())
                return null to false
            }
            FetchResult.NetworkError -> return null to true
        }
        val artists = artistSearch.optJSONArray("artists") ?: JSONArray()
        val checkedArtistIds = HashSet<String>()
        var artistLookups = 0
        for (i in 0 until artists.length()) {
            val candidate = artists.optJSONObject(i) ?: continue
            if (!GenreTags.artistsMatch(candidate.optString("name"), artist)) continue
            val inlineTags = readTags(candidate.optJSONArray("tags"))
            if (GenreTags.score(inlineTags, 0.65, title) != null) {
                if (artistKey.isNotBlank()) musicBrainzArtistCache.put(artistKey, inlineTags)
                return (inlineTags to "artist") to false
            }
            val id = candidate.optString("id")
            if (id.isBlank() || !checkedArtistIds.add(id) || artistLookups >= MAX_MB_ARTIST_LOOKUPS) continue
            artistLookups++
            val (tags, err) = fetchMusicBrainzArtistTags(id)
            if (err) return null to true
            if (GenreTags.score(tags, 0.65, title) != null) {
                if (artistKey.isNotBlank()) musicBrainzArtistCache.put(artistKey, tags)
                return (tags to "artist") to false
            }
        }
        if (artistKey.isNotBlank()) musicBrainzArtistCache.put(artistKey, emptyList())
        return null to false
    }

    private suspend fun itunesTrackAndArtistHint(
        artist: String,
        title: String,
        captureArtistConsensus: Boolean = true
    ): ItunesSongLookup {
        if (System.currentTimeMillis() < itunesCooldownUntil) {
            return ItunesSongLookup(null, null, hadNetworkError = true)
        }
        awaitRateLimit(itunesLock, 1200L, { lastItunesCall }, { lastItunesCall = it })
        val json = when (val fetched = getJson(ITunesSearchApi.buildSearchUrl(artist, title), provider = ApiProvider.ITUNES)) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> return ItunesSongLookup(null, null, hadNetworkError = false)
            FetchResult.NetworkError -> return ItunesSongLookup(null, null, hadNetworkError = true)
        }
        val trackGenre = parseItunesGenre(json, artist, title)
        val artistHint = if (trackGenre == null && captureArtistConsensus) parseItunesArtistConsensus(json, artist) else null
        return ItunesSongLookup(trackGenre, artistHint, hadNetworkError = false)
    }

    private suspend fun itunesArtistGenre(artist: String, title: String): Pair<String?, Boolean> {
        val artistKey = GenreTags.normalize(GenreTags.primaryArtist(artist))
        if (artistKey.isBlank()) return null to false
        itunesArtistCache.get(artistKey)?.let { cached ->
            return cached.value?.let { GenreTags.withTitleLanguage(it, title) } to false
        }
        if (System.currentTimeMillis() < itunesCooldownUntil) return null to true
        awaitRateLimit(itunesLock, 1200L, { lastItunesCall }, { lastItunesCall = it })
        val json = when (val fetched = getJson(ITunesSearchApi.buildArtistSearchUrl(artist), provider = ApiProvider.ITUNES)) {
            is FetchResult.Success -> fetched.json
            FetchResult.NotFound -> {
                itunesArtistCache.put(artistKey, null)
                return null to false
            }
            FetchResult.NetworkError -> return null to true
        }
        val baseGenre = parseItunesArtistGenre(json, artist, "")
        itunesArtistCache.put(artistKey, baseGenre)
        return baseGenre?.let { GenreTags.withTitleLanguage(it, title) } to false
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

    internal fun parseItunesArtistConsensus(json: JSONObject, artist: String): String? {
        val results = json.optJSONArray("results") ?: return null
        val genres = buildList {
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                if (!ITunesSearchApi.matchesCreditedArtist(item.optString("artistName"), artist)) continue
                val rawGenre = item.optString("primaryGenreName")
                if (rawGenre.isNotBlank()) {
                    val genre = GenreTags.mapTag(rawGenre) ?: GenreClassifier.normalizeApiGenre(rawGenre)
                    if (genre != "Other") add(genre)
                }
            }
        }
        return consensus(genres, 2)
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

    private fun recordCooldown(provider: ApiProvider?) {
        val now = System.currentTimeMillis()
        when (provider) {
            ApiProvider.LASTFM -> lastFmCooldownUntil = now + LASTFM_COOLDOWN_MS
            ApiProvider.ITUNES -> itunesCooldownUntil = now + PROVIDER_COOLDOWN_MS
            ApiProvider.DEEZER -> deezerCooldownUntil = now + PROVIDER_COOLDOWN_MS
            ApiProvider.MUSICBRAINZ -> musicBrainzCooldownUntil = now + PROVIDER_COOLDOWN_MS
            null -> Unit
        }
    }

    private suspend fun getJson(url: String, provider: ApiProvider? = null): FetchResult {
        if (provider == ApiProvider.MUSICBRAINZ) {
            if (System.currentTimeMillis() < musicBrainzCooldownUntil) return FetchResult.NetworkError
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
            if (code == 429 || (code == 503 && provider == ApiProvider.MUSICBRAINZ)) {
                recordCooldown(provider)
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
