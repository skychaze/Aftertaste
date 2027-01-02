package com.example.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import android.util.Base64
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.tracker.ArtworkResolver
import com.example.tracker.GenreTags
import com.example.tracker.PlaybackCommand
import com.example.ui.components.*
import com.example.update.AppUpdateManager
import com.example.update.UiBundleManager
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private const val ORIGIN = "https://appassets.androidplatform.net/"
private const val UI_BOOT_TIMEOUT_MS = 10_000L
private val NO_STORE_HEADERS = mapOf("Cache-Control" to "no-store")

private fun WebView.dispatchScript(script: String) {
    post {
        if (isAttachedToWindow) evaluateJavascript(script, null)
    }
}

private class Actions(private val receive: (String, String) -> Unit) {
    @JavascriptInterface fun send(name: String, value: String) = receive(name, value)
}

// Only local packaged resources or cryptographically verified OTA UI bundles can execute.
// Artwork URLs are opaque keys from the current model.
private class MidnightClient(
    private val context: Context,
    private val uiBundleManager: UiBundleManager,
    private val scope: CoroutineScope,
    val ready: (WebView) -> Unit,
) : WebViewClient() {
    @Volatile var tracks: Map<String, UniqueTrackItem> = emptyMap()
    private val pending = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val slots = Semaphore(3)

    private fun requestCover(view: WebView, track: UniqueTrackItem) {
        val key = track.key()
        if (!pending.add(key)) return
        scope.launch {
            try {
                val result = slots.withPermit {
                    if (!tracks.containsKey(key)) return@launch
                    ArtworkResolver.resolveArtwork(context, track.artist, track.title, track.artworkUrl)
                }
                if (result != null && key in tracks) {
                    view.dispatchScript("coverReady('$key')")
                }
            } finally {
                pending.remove(key)
            }
        }
    }

    // R.font.manrope is a binary TTF. Use its raw bytes for WebView so the APK
    // contains one copy shared with Compose. An XML font family would not work here.
    @SuppressLint("ResourceType")
    private fun manropeStream() = context.resources.openRawResource(R.font.manrope)

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
    override fun onPageFinished(view: WebView, url: String) {
        if (url == ORIGIN) ready(view)
    }

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
        val url = request.url.toString()
        val missing = WebResourceResponse("text/plain", "UTF-8", 404, "Missing", NO_STORE_HEADERS, byteArrayOf().inputStream())
        if (!url.startsWith(ORIGIN)) return missing
        val path = url.removePrefix(ORIGIN)
        return runCatching {
            val (type, stream) = when (path) {
                "" -> "text/html" to uiBundleManager.openAsset("midnight/index.html")
                "main.js", "glass.js" -> "application/javascript" to uiBundleManager.openAsset("midnight/$path")
                "style.css" -> "text/css" to uiBundleManager.openAsset("midnight/style.css")
                "font.ttf" -> "font/ttf" to manropeStream()
                else -> {
                    if (path.matches(Regex("scene/[a-z0-9_]+"))) {
                        "image/webp" to uiBundleManager.openAsset("aftertaste/scenes/${path.substringAfter('/')}.webp")
                    } else {
                        if (!path.startsWith("cover/")) return missing
                        val track = tracks[path.removePrefix("cover/").substringBefore('?')] ?: return missing
                        val local = ArtworkResolver.getCachedArtwork(context, track.artist, track.title)
                        if (local == null) {
                            requestCover(view, track)
                            return missing
                        }
                        val file = File(local).canonicalFile
                        if (file.parentFile != File(context.filesDir, "artworks").canonicalFile &&
                            file.parentFile != File(context.cacheDir, "artworks").canonicalFile) return missing
                        "image/jpeg" to file.inputStream()
                    }
                }
            }
            WebResourceResponse(
                type,
                if (type.startsWith("image")) null else "UTF-8",
                200,
                "OK",
                NO_STORE_HEADERS,
                stream,
            )
        }.getOrDefault(missing)
    }
}

private fun UniqueTrackItem.key() = ArtworkResolver.getCacheKey(artist, title)
private fun AnalyticsUiState.page(selection: SceneSelection, journal: List<JournalEntry>?): Pair<String, Map<String, UniqueTrackItem>> {
    val t = trackerState
    val tracks = mutableMapOf<String, UniqueTrackItem>()
    val liked = likedTracks.mapTo(hashSetOf()) { GenreTags.trackKey(it.artist, it.title) }
    fun row(item: UniqueTrackItem): JSONObject {
        val key = item.key()
        tracks.putIfAbsent(key, item)
        return JSONObject().apply {
            put("id", key)
            put("title", item.title)
            put("artist", item.artist)
            put("album", item.album.orEmpty())
            put("genre", item.genre)
            put("seconds", item.totalSeconds)
            put("plays", item.playCount)
            put("last", item.lastPlayedTimestamp)
            put("liked", GenreTags.trackKey(item.artist, item.title) in liked)
            put("revision", item.artworkUrl.hashCode())
        }
    }
    val json = JSONObject().apply {
        put("tab", selectedTab.ordinal)
        put("light", !isDarkTheme)
        put("photo", selection.photo)
        put("scene", selection.scene?.id)
        put("access", t.isNotificationAccessGranted)
        put("paused", !t.isActivelyPlaying)
        put("duration", t.trackDurationMs)
        put("goal", t.dailyGoalMinutes)
        put("repeat", t.repeatMode.name)
        put("canRepeat", t.playbackControls.canRepeat)
        put("canSeek", t.playbackControls.canSeek)
        put("canPlay", t.playbackControls.canPlayPause)
        put("canPrev", t.playbackControls.canGoPrevious)
        put("canNext", t.playbackControls.canGoNext)
        put("genres", JSONArray(existingGenres))
        if (!t.isPlaceholderTrack()) {
            val current = todayTrackFeed.find { it.title == t.trackTitle && it.artist == t.artist }
            put("current", row(UniqueTrackItem(t.trackTitle,t.artist,t.album,t.currentGenre,t.artworkUrl,
                current?.durationSeconds ?: t.currentSessionSeconds,current?.playCount ?: 1,current?.timestamp ?: 0L)))
        }
        when (selectedTab) {
            TrackerTab.DAILY -> put("rows", JSONArray(todayTrackFeed.map {
                row(UniqueTrackItem(it.title,it.artist,it.album,it.genre,it.artworkUrl,it.durationSeconds,it.playCount,it.timestamp))
            }))
            TrackerTab.HISTORY -> {
                put("rows", JSONArray(historyTracks.map(::row)))
                put("more", historyTracks.size >= historyTrackLimit)
                put("days", JSONArray(past7Days.map { JSONArray(listOf(it.dateStr,it.seconds)) }))
                put("date", selectedHistoryDate)
                journal?.let { entries ->
                    put("journal", JSONArray(entries.map { row(it.song).put("start", it.startLabel) }))
                }
                put("range", historyRange.ordinal)
                put("sort", historySort.ordinal)
                put("query", historyQuery)
            }
            TrackerTab.INSIGHTS -> {
                put("year", selectedYear)
                put("years", JSONArray(availableYears))
                put("monthly", JSONArray(monthlyBreakdown.map { it.totalSeconds }))
                put("dates", JSONObject(listeningByDate))
                put("total", yearTotalSeconds)
                put("active", yearActiveDays)
                put("avg", yearAverageMinutesPerDay)
                put("streak", currentStreakDays)
                put("peak", peakMonthName)
            }
            TrackerTab.GENRES -> {
                put("scope", genreScope.ordinal)
                put("scanning", genreBackfill.isRunning)
                put("processed", genreBackfill.processed)
                put("scanTotal", genreBackfill.total)
                put("scanUpdated", genreBackfill.lastUpdatedCount)
                put("total", genreAnalytics.totalSeconds)
                put("count", genreAnalytics.totalTracksTracked)
                put("slices", JSONArray(genreAnalytics.genres.map { JSONArray(listOf(it.genreName,it.percentage)) }))
                put("rows", JSONArray(tasteTracks.map(::row)))
                put("artists", JSONArray(tasteArtists.map { JSONArray(listOf(it.artist,it.totalSeconds)) }))
                put("parts", JSONArray(wrappedTasteProfile.dayparts.map { JSONArray(listOf(it.label,it.percentage)) }))
                put("selected", selectedGenre)
                put("songs", JSONArray(selectedGenreTracks.map(::row)))
                put("liked", JSONArray(likedTracks.map {
                    row(tracks[ArtworkResolver.getCacheKey(it.artist,it.title)] ?: UniqueTrackItem(
                        it.title,it.artist,null,"",it.artworkUrl,0,0,it.likedAt))
                }))
            }
        }
    }
    return json.toString() to tracks
}

private suspend fun share(context: Context, png: String) {
    if (png.length > 10_000_000) return
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        val file = File(dir, "AfterTaste-Wrapped.png")
        file.writeBytes(Base64.decode(png, Base64.DEFAULT))
        FileProvider.getUriForFile(context, context.packageName + ".update.fileprovider", file)
    }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Share recap"))
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MidnightScreen(
    viewModel: MainViewModel,
    updateManager: AppUpdateManager,
    uiBundleManager: UiBundleManager,
) {
    val bundle by uiBundleManager.state.collectAsStateWithLifecycle()
    val feedback by uiBundleManager.feedback.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, bundle.stagedUiVersion, bundle.awaitingConfirmation) {
        if (bundle.stagedUiVersion != null && !bundle.awaitingConfirmation) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                withContext(Dispatchers.IO) { uiBundleManager.activateStaged() }
            }
        }
    }
    LaunchedEffect(lifecycle, bundle.activeUiVersion, bundle.awaitingConfirmation) {
        if (bundle.awaitingConfirmation) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(UI_BOOT_TIMEOUT_MS)
                withContext(Dispatchers.IO) { uiBundleManager.rollbackFailedBundle(bundle.activeUiVersion) }
            }
        }
    }
    LaunchedEffect(lifecycle, uiBundleManager) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            uiBundleManager.notifications.collect {
                Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            }
        }
    }
    key(bundle.activeUiVersion) {
        MidnightPage(viewModel, updateManager, uiBundleManager, bundle.activeUiVersion, feedback.text)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MidnightPage(
    viewModel: MainViewModel,
    updateManager: AppUpdateManager,
    uiBundleManager: UiBundleManager,
    pageVersion: Int?,
    message: String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.analyticsState.collectAsStateWithLifecycle()
    val uiBundleState by uiBundleManager.state.collectAsStateWithLifecycle()
    val selection = rememberScenes(state.trackerState)
    var attached by remember { mutableStateOf<WebView?>(null) }
    var pageGeneration by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf(false) }
    var videoTrack by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Array<String>?>(null) }
    var journal by remember { mutableStateOf<String?>(null) }
    val entries = journal?.let { date ->
        remember(date) { viewModel.journalFor(date) }.collectAsStateWithLifecycle(initialValue=null).value
    }
    val client = remember(uiBundleManager) {
        MidnightClient(context.applicationContext, uiBundleManager, scope) {
            attached = it
            pageGeneration++
        }
    }
    val handle by rememberUpdatedState<(String, String) -> Unit> { action, arg ->
        val n = arg.toIntOrNull() ?: -1
        val track = client.tracks[arg.substringBefore(':')]
        when (action) {
            "uiReady" -> scope.launch(Dispatchers.IO) { uiBundleManager.confirmActiveBundleBooted(pageVersion) }
            "overlay" -> overlay = arg == "true"
            "tab" -> TrackerTab.entries.getOrNull(n)?.let(viewModel::selectTab)
            "theme" -> viewModel.toggleTheme()
            "access" -> viewModel.openNotificationListenerSettings(context)
            "requestTrack" -> if (track != null) videoTrack = arrayOf(track.title, track.artist)
            "update" -> {
                if (presentUpdate(updateManager.state.value).action == UpdateAction.CHECK) {
                    updateManager.checkForUpdate()
                }
                uiBundleManager.checkInBackground(force = true)
            }
            "updateAction" -> when (presentUpdate(updateManager.state.value).action) {
                UpdateAction.CHECK -> {
                    updateManager.checkForUpdate()
                    uiBundleManager.checkInBackground(force = true)
                }
                UpdateAction.DOWNLOAD -> updateManager.startDownload()
                UpdateAction.INSTALL -> updateManager.installUpdate()
                null -> Unit
            }
            "open", "spotify" -> {
                if (arg.isEmpty()) openMusic(context, action == "spotify")
                else track?.let { openMusic(context, action == "spotify", it.title, it.artist) }
            }
            "command" -> PlaybackCommand.entries.find { it.name == arg }?.let(viewModel::sendPlaybackCommand)
            "seek" -> arg.toLongOrNull()?.let { viewModel.seekTo(it.coerceIn(0L,state.trackerState.trackDurationMs.coerceAtLeast(0))) }
            "goal" -> if (n in 15..360) viewModel.setDailyGoalMinutes(n)
            "photo" -> selection.setPhoto(arg == "true")
            "scene" -> selection.choose(selection.catalog.find { it.id == arg })
            "like" -> track?.let { viewModel.setTrackLiked(it.title,it.artist,it.artworkUrl,arg.endsWith(":true")) }
            "edit" -> track?.let { arg.substringAfter(':',"").trim().take(35).takeIf(String::isNotEmpty)?.let { genre -> viewModel.setTrackGenre(it,genre) } }
            "range" -> HistoryRange.entries.getOrNull(n)?.let(viewModel::selectHistoryRange)
            "sort" -> HistorySort.entries.getOrNull(n)?.let(viewModel::selectHistorySort)
            "search" -> viewModel.setHistoryQuery(arg.take(200))
            "more" -> viewModel.loadMoreHistory()
            "day" -> if (arg.isEmpty() || arg.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) viewModel.selectHistoryDate(arg.ifBlank { null })
            "journal" -> if (arg.isEmpty() || arg.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) journal = arg.ifEmpty { null }
            "year" -> if (n in state.availableYears) viewModel.selectYear(n)
            "scope" -> GenreScope.entries.getOrNull(n)?.let(viewModel::selectGenreScope)
            "genre" -> viewModel.selectGenre(arg.ifEmpty { null })
            "scan" -> viewModel.reclassifyUnclassifiedGenres()
            "shareError" -> Toast.makeText(context,"Could not create recap",Toast.LENGTH_SHORT).show()
            "share" -> scope.launch {
                runCatching { share(context,arg) }.onFailure {
                    Toast.makeText(context,"Could not share recap",Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Color(if (state.isDarkTheme) 0xff101a23 else 0xffe4eaee))
            .windowInsetsPadding(WindowInsets.safeDrawing),
        factory = { host -> WebView(host).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(-1,-1)
            setBackgroundColor(if (state.isDarkTheme) Color.rgb(16,26,35) else Color.rgb(228,234,238))
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = client
            addJavascriptInterface(Actions { name, value -> scope.launch(Dispatchers.Main.immediate) { handle(name,value) } }, "Android")
            loadUrl(ORIGIN)
        } },
        onRelease = { view ->
            attached = null
            view.stopLoading()
            view.removeJavascriptInterface("Android")
            view.webViewClient = WebViewClient()
            view.destroy()
        },
    )
    videoTrack?.let { track ->
        VideoPlayerDialog(track[0], track[1], state.isDarkTheme) { videoTrack = null }
    }
    val web = attached ?: return
    LifecycleResumeEffect(web) {
        web.onResume()
        onPauseOrDispose { web.onPause() }
    }
    BackHandler(overlay || state.selectedTab != TrackerTab.DAILY) {
        web.dispatchScript("goBack()")
    }
    if (selection.catalog.isNotEmpty()) {
        LaunchedEffect(web, pageGeneration) {
            val catalog = withContext(Dispatchers.IO) {
                uiBundleManager.openAsset("aftertaste/scenes.json").bufferedReader().use { it.readText() }
            }
            web.dispatchScript("catalog($catalog)")
        }
        val t = state.trackerState
        val elapsed = state.todayTrackFeed.firstOrNull {
            it.title == t.trackTitle && it.artist == t.artist
        }?.durationSeconds ?: t.currentSessionSeconds
        LaunchedEffect(pageGeneration, t.trackPositionMs, t.todayTotalSeconds, elapsed) {
            web.dispatchScript("clock(${t.trackPositionMs},${t.todayTotalSeconds},$elapsed)")
        }
        val status by updateManager.state.collectAsStateWithLifecycle()
        LaunchedEffect(web, pageGeneration, status, uiBundleState, message) {
            val display = presentUpdate(status)
            val uiSuffix = buildString {
                uiBundleState.activeUiVersion?.let { append(" • UI #$it") }
                uiBundleState.stagedUiVersion?.let { append(" (applying UI #$it)") }
            }
            val sheet = JSONObject().apply {
                put("status", listOf("App: ${display.status}", message).filter { it.isNotBlank() }.joinToString(" • "))
                put("action", display.actionLabel)
                put("installed", "Installed v${status.installed.versionName} (${status.installed.versionCode})$uiSuffix")
                put("notes", status.release?.releaseNotes)
            }
            val safeSheet = sheet.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
            web.dispatchScript("setUpdateInfo($safeSheet)")
            val percent = (status.progress * 100).toInt().coerceIn(0, 100)
            web.dispatchScript("updateBadge('${status.phase.name}', $percent)")
        }
        // Position ticks update only the seek thumb, never rebuild the glass layers.
        val pageState = state.copy(
            genreBackfill = if (state.selectedTab == TrackerTab.GENRES && state.selectedGenre == "Other")
                state.genreBackfill else GenreBackfillState(),
            trackerState = t.copy(trackPositionMs=0,todayTotalSeconds=0,currentSessionSeconds=0),
            todayTrackFeed = if (state.todayTrackFeed.firstOrNull()?.isActivelyPlaying == true)
                state.todayTrackFeed.toMutableList().apply { this[0] = first().copy(durationSeconds=0) } else state.todayTrackFeed)
        LaunchedEffect(pageGeneration, pageState, selection.scene, selection.photo, entries) {
            val (json, tracks) = withContext(Dispatchers.Default) { pageState.page(selection,entries) }
            client.tracks = tracks
            val safeJson = json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
            web.dispatchScript("receive($safeJson)")
        }
    }

}
