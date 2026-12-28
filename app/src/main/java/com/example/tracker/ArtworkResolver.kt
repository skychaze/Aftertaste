package com.example.tracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

object ArtworkResolver {

    private const val TAG = "ArtworkResolver"
    private const val MAX_MEMORY_CACHE_ENTRIES = 512
    private const val MAX_ARTWORK_DIMENSION = 600
    private const val MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024 // 10 MB

    private val memoryCacheLock = Any()
    private val memoryCache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_MEMORY_CACHE_ENTRIES
    }

    // Cache only network misses. Newly supplied artwork and disk hits always win.
    private val retryAfter = android.util.LruCache<String, Long>(256)

    private class KeyMutex {
        val mutex = Mutex()
        var waiters = 0
    }

    private val resolveLocksGuard = Any()
    private val resolveLocks = HashMap<String, KeyMutex>()

    private class FileLock {
        var waiters = 0
    }

    private val fileLocksGuard = Any()
    private val fileLocks = HashMap<String, FileLock>()

    private val httpClient =
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()

    fun getCacheKey(artist: String?, title: String?): String {
        val cleanA = artist?.trim()?.lowercase(Locale.ROOT) ?: ""
        val cleanT = title?.trim()?.lowercase(Locale.ROOT) ?: ""
        return md5("$cleanA|$cleanT")
    }

    private val hexChars = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    )

    private fun md5(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = hexChars[v ushr 4]
            out[i * 2 + 1] = hexChars[v and 0x0F]
        }
        return String(out)
    }

    /** Fast, zero-disk-I/O memory cache lookup safe to call on the main thread. */
    fun peekMemoryCache(artist: String?, title: String?): String? {
        if (isPlaceholderMetadata(artist, title)) return null
        return readMemoryCache(getCacheKey(artist, title))
    }

    fun evictMemoryCache(artist: String?, title: String?, expectedPath: String) {
        removeMemoryCache(getCacheKey(artist, title), expectedPath)
    }

    private fun readMemoryCache(key: String): String? =
        synchronized(memoryCacheLock) { memoryCache[key] }

    private fun putMemoryCache(key: String, path: String) {
        synchronized(memoryCacheLock) { memoryCache[key] = path }
    }

    private fun removeMemoryCache(key: String, expectedPath: String) {
        synchronized(memoryCacheLock) {
            if (memoryCache[key] == expectedPath) {
                memoryCache.remove(key)
            }
        }
    }

    fun clearMemoryCache() {
        synchronized(memoryCacheLock) {
            memoryCache.clear()
            retryAfter.evictAll()
        }
    }

    fun clearCache(context: Context? = null) {
        clearMemoryCache()
        context?.let { ctx ->
            runCatching { File(ctx.filesDir, "artworks").deleteRecursively() }
            runCatching { File(ctx.cacheDir, "artworks").deleteRecursively() }
        }
    }

    private inline fun <T> withFileLock(key: String, block: () -> T): T {
        val entry = synchronized(fileLocksGuard) {
            val lock = fileLocks.getOrPut(key) { FileLock() }
            lock.waiters++
            lock
        }
        return try {
            synchronized(entry) { block() }
        } finally {
            synchronized(fileLocksGuard) {
                entry.waiters--
                if (entry.waiters <= 0) {
                    fileLocks.remove(key, entry)
                }
            }
        }
    }

    private suspend fun <T> withResolveLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(resolveLocksGuard) {
            val lock = resolveLocks.getOrPut(key) { KeyMutex() }
            lock.waiters++
            lock
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            synchronized(resolveLocksGuard) {
                entry.waiters--
                if (entry.waiters <= 0) {
                    resolveLocks.remove(key, entry)
                }
            }
        }
    }

    fun saveBitmapToCache(
        context: Context,
        artist: String?,
        title: String?,
        bitmap: Bitmap,
    ): String? {
        return try {
            val key = getCacheKey(artist, title)
            withFileLock(key) {
                val artworkDir = File(context.filesDir, "artworks").apply { if (!exists()) mkdirs() }
                val file = File(artworkDir, "$key.jpg")
                if (file.isFile && file.length() > 0L) {
                    val existingPath = file.absolutePath
                    putMemoryCache(key, existingPath)
                    return@withFileLock existingPath
                }
                val output = AtomicFile(file)
                val stream = output.startWrite()
                try {
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, stream))
                    output.finishWrite(stream)
                } catch (error: Exception) {
                    output.failWrite(stream)
                    throw error
                }
                if (file.length() == 0L) return@withFileLock null
                val path = file.absolutePath
                putMemoryCache(key, path)
                path
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving bitmap to cache: ${e.message}")
            null
        }
    }

    fun getCachedArtwork(context: Context, artist: String?, title: String?): String? {
        val key = getCacheKey(artist, title)
        readMemoryCache(key)?.let { path ->
            val file = File(path)
            if (file.isFile && file.length() > 0L) return path
            removeMemoryCache(key, path)
        }
        val file = File(File(context.filesDir, "artworks"), "$key.jpg")
        if (file.isFile && file.length() > 0L) {
            putMemoryCache(key, file.absolutePath)
            return file.absolutePath
        }
        return null
    }

    private fun migrateLegacyArtwork(context: Context, key: String): String? {
        val file = File(File(context.filesDir, "artworks"), "$key.jpg")
        val legacy = File(File(context.cacheDir, "artworks"), "$key.jpg")
        if (!legacy.isFile || legacy.length() == 0L) return null
        return withFileLock(key) {
            if (file.isFile && file.length() > 0L) {
                legacy.delete()
                putMemoryCache(key, file.absolutePath)
                return@withFileLock file.absolutePath
            }
            if (!legacy.isFile || legacy.length() == 0L) return@withFileLock null
            runCatching {
                file.parentFile?.mkdirs()
                val output = AtomicFile(file)
                val stream = output.startWrite()
                try {
                    legacy.inputStream().use { it.copyTo(stream) }
                    output.finishWrite(stream)
                } catch (error: Exception) {
                    output.failWrite(stream)
                    throw error
                }
                legacy.delete()
                putMemoryCache(key, file.absolutePath)
                file.absolutePath
            }.getOrNull()
        }
    }

    internal fun isPlaceholderMetadata(artist: String?, title: String?): Boolean =
        GenreTags.isPlaceholderTitle(title) || GenreTags.isPlaceholderArtist(artist)

    suspend fun resolveArtwork(
        context: Context,
        artist: String?,
        title: String?,
        directUri: String? = null,
    ): String? =
        withContext(Dispatchers.IO) {
            if (isPlaceholderMetadata(artist, title)) {
                return@withContext null
            }

            val cached = getCachedArtwork(context, artist, title)
            if (cached != null) return@withContext cached

            val key = getCacheKey(artist, title)
            withResolveLock(key) {
                getCachedArtwork(context, artist, title)?.let { return@withResolveLock it }
                migrateLegacyArtwork(context, key)?.let { return@withResolveLock it }

                if (!directUri.isNullOrBlank()) {
                    persistUri(context, artist, title, directUri)?.let {
                        return@withResolveLock it
                    }
                }

                val now = android.os.SystemClock.elapsedRealtime()
                if ((retryAfter.get(key) ?: 0L) > now) return@withResolveLock null
                var retryDelay = 60_000L
                try {
                    val cleanArtist = GenreTags.cleanArtist(artist)
                    val cleanTitle = title.orEmpty().trim()
                    val url = ITunesSearchApi.buildSearchUrl(cleanArtist, cleanTitle)

                    val request =
                        Request.Builder()
                            .url(url)
                            .header("User-Agent", "AfterTaste-MusicTracker/1.0")
                            .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val body = response.body?.string()
                            if (!body.isNullOrBlank()) {
                                val artwork = parseItunesArtworkUrl(JSONObject(body), cleanArtist, cleanTitle)
                                if (!artwork.isNullOrBlank()) {
                                    persistUri(context, artist, title, artwork)?.let { return@withResolveLock it }
                                } else {
                                    retryDelay = 15 * 60_000L
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Online artwork lookup failed: ${e.message}")
                }
                retryAfter.put(key, now + retryDelay)
                null
            }
        }

    internal fun parseItunesArtworkUrl(json: JSONObject, artist: String, title: String): String? {
        val results = json.optJSONArray("results") ?: return null
        val normalizedTitle = GenreTags.normalize(title)
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            if (GenreTags.normalize(item.optString("trackName")) != normalizedTitle ||
                !ITunesSearchApi.matchesCreditedArtist(item.optString("artistName"), artist)
            ) continue
            val artwork = item.optString("artworkUrl100", "")
            if (artwork.isNotBlank()) {
                return artwork.replace("100x100bb.jpg", "300x300bb.jpg")
            }
        }
        return null
    }

    internal fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimension: Int = MAX_ARTWORK_DIMENSION,
    ): Int {
        var inSampleSize = 1
        while (width / inSampleSize > maxDimension || height / inSampleSize > maxDimension) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun readBoundedBytes(stream: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > MAX_DOWNLOAD_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun decodeSampledBytes(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun decodeSampledFile(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun decodeSampledContentUri(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun persistUri(
        context: Context,
        artist: String?,
        title: String?,
        uri: String,
    ): String? = runCatching {
        val parsed = Uri.parse(uri)
        val bitmap =
            when (parsed.scheme) {
                "http",
                "https" ->
                    httpClient.newCall(Request.Builder().url(uri).build()).execute().use { response ->
                        if (!response.isSuccessful) null
                        else response.body?.byteStream()?.use { stream ->
                            readBoundedBytes(stream)?.let { decodeSampledBytes(it) }
                        }
                    }
                "content",
                "android.resource" -> decodeSampledContentUri(context, parsed)
                "file" -> decodeSampledFile(parsed.path)
                null -> decodeSampledFile(uri)
                else -> null
            } ?: return null
        try {
            saveBitmapToCache(context, artist, title, bitmap)
        } finally {
            bitmap.recycle()
        }
    }
        .getOrNull()
}
