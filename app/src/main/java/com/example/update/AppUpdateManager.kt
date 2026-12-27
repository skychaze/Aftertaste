package com.example.update

import android.app.DownloadManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import com.example.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

enum class AppUpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, READY, ERROR }

enum class AppUpdateError { CHECK, DOWNLOAD, VERIFY, INSTALL }

data class AppUpdateState(
    val phase: AppUpdatePhase = AppUpdatePhase.IDLE,
    val installed: InstalledVersion,
    val release: AvailableRelease? = null,
    val progress: Float = 0f,
    val waitingForNetwork: Boolean = false,
    val error: AppUpdateError? = null,
)

private data class PendingDownload(
    val id: Long,
    val release: AvailableRelease,
    val fileName: String,
)

internal data class SignerInfo(
    val currentDigests: Set<String>,
    val historyDigests: Set<String> = emptySet(),
    val hasMultipleSigners: Boolean = false,
)

internal interface UpdateDownloadBackend {
    fun enqueue(request: DownloadManager.Request): Long
    fun query(id: Long): Cursor?
    fun remove(id: Long): Int
}

private class SystemDownloadBackend(
    private val downloadManagerProvider: () -> DownloadManager?,
) : UpdateDownloadBackend {
    override fun enqueue(request: DownloadManager.Request): Long {
        val dm = downloadManagerProvider() ?: error("DownloadManager unavailable")
        return dm.enqueue(request)
    }

    override fun query(id: Long): Cursor? =
        downloadManagerProvider()?.query(DownloadManager.Query().setFilterById(id))

    override fun remove(id: Long): Int =
        downloadManagerProvider()?.remove(id) ?: 0
}

private const val TAG = "AppUpdateManager"
private const val DEFAULT_LATEST_RELEASE_URL = "https://api.github.com/repos/skychaze/Aftertaste/releases/latest"
private const val PREFERENCES_NAME = "app_update_download"
private const val UPDATE_DIRECTORY = "updates"
private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

private const val DAY_MS = 86_400_000L
private const val RETRY_MS = 900_000L
private const val KEY_DOWNLOAD_ID = "download_id"
private const val KEY_VERSION_NAME = "version_name"
private const val KEY_VERSION_CODE = "version_code"
private const val KEY_ASSET_NAME = "asset_name"
private const val KEY_DOWNLOAD_URL = "download_url"
private const val KEY_SIZE_BYTES = "size_bytes"
private const val KEY_SHA256 = "sha256"
private const val KEY_FILE_NAME = "file_name"
private const val KEY_RELEASE_NOTES = "release_notes"

/**
 * Owns the in-app update flow: checks the newest GitHub release, downloads the
 * APK through DownloadManager, verifies it, and hands it to the package
 * installer. One instance lives in [com.example.YTTrackerApplication] so a
 * download survives Activity restarts.
 */
class AppUpdateManager internal constructor(
    context: Context,
    private val latestReleaseUrl: String,
    private val installedVersion: InstalledVersion,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val pollIntervalMs: Long = POLL_INTERVAL_MS,
    downloadBackendOverride: UpdateDownloadBackend? = null,
    private val externalFilesDirOverride: (() -> File?)? = null,
    private val archiveInfoOverride: ((File) -> PackageInfo?)? = null,
    private val installedInfoOverride: (() -> PackageInfo?)? = null,
    private val canInstallPackagesOverride: (() -> Boolean)? = null,
    private val launchInstallerOverride: ((File) -> Unit)? = null,
) {
    constructor(
        context: Context,
        latestReleaseUrl: String = DEFAULT_LATEST_RELEASE_URL,
    ) : this(
        context = context,
        latestReleaseUrl = latestReleaseUrl,
        installedVersion = InstalledVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong()),
    )

    private val appContext = context.applicationContext
    private val downloadBackend: UpdateDownloadBackend = downloadBackendOverride
        ?: SystemDownloadBackend { appContext.getSystemService(DownloadManager::class.java) }
    private val preferences = appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val packageManager = appContext.packageManager
    private val client = defaultClient()
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(TAG, "Unhandled error in AppUpdateManager", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher + exceptionHandler)

    private val _state = MutableStateFlow(AppUpdateState(installed = installedVersion))
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val stateMutex = Mutex()
    private val enqueueInProgress = AtomicBoolean(false)
    private val checkInProgress = AtomicBoolean(false)
    private val pollLock = Any()

    @Volatile
    private var pollJob: Job? = null

    @Volatile
    private var awaitingInstallPermission = false

    @Volatile
    private var pollingPaused = false

    @Volatile private var restoreJob: Job? = null

    /** Restores a download that outlived the previous process without touching the network. */
    fun onAppStart() {
        restoreJob = scope.launch {
            stateMutex.withLock {
                restorePendingDownloadLocked()
            }
        }
    }

    // Only the foreground activity checks for new releases. The playback service
    // can start the application on its own and should never trigger this request.
    private val foregroundChecks = appContext.getSharedPreferences("update_checks", Context.MODE_PRIVATE)

    internal fun checkOnForeground(now: Long = System.currentTimeMillis()): Job = scope.launch {
        restoreJob?.join()
        val check = stateMutex.withLock {
            if (readPendingDownload() != null) return@launch
            val last = foregroundChecks.getLong("checked_at", 0L)
            if (last > 0 && now - last in 0 until DAY_MS) return@launch
            val attempt = foregroundChecks.getLong("attempted_at", 0L)
            if (attempt > 0 && now - attempt in 0 until RETRY_MS) return@launch
            startCheck(force = false, automaticAt = now)
        }
        check?.join()
    }

    /** Checks the newest release. Ignored while a download is pending or ready. */
    fun checkForUpdate() = checkForUpdate(force = false)

    /** Checks the newest release. When [force] is true, re-checks even from AVAILABLE or READY. */
    fun checkForUpdate(force: Boolean) {
        startCheck(force, automaticAt = null)
    }

    private fun startCheck(force: Boolean, automaticAt: Long?): Job? {
        if (!checkInProgress.compareAndSet(false, true)) return null
        var transitioned = false
        while (true) {
            val current = _state.value
            val phase = current.phase
            if (automaticAt != null && phase != AppUpdatePhase.IDLE && phase != AppUpdatePhase.UP_TO_DATE) break
            if (phase == AppUpdatePhase.CHECKING || phase == AppUpdatePhase.DOWNLOADING) {
                break
            }
            if (!force && (phase == AppUpdatePhase.AVAILABLE || phase == AppUpdatePhase.READY)) {
                break
            }
            val next = current.copy(
                phase = AppUpdatePhase.CHECKING,
                release = null,
                progress = 0f,
                waitingForNetwork = false,
                error = null,
            )
            if (_state.compareAndSet(current, next)) {
                transitioned = true
                break
            }
        }
        if (!transitioned) {
            checkInProgress.set(false)
            return null
        }
        return scope.launch {
            try {
                val shouldFetch = stateMutex.withLock {
                    if (_state.value.phase != AppUpdatePhase.CHECKING) return@withLock false
                    if (!force) {
                        val pending = readPendingDownload()
                        if (pending != null) {
                            if (!ReleaseParser.isUpdateAvailable(installedVersion, pending.release)) {
                                forgetDownload(pending)
                                pruneUpdateDirectory(keep = null)
                            } else {
                                refreshDownloadStatusLocked()
                                val restoredPhase = _state.value.phase
                                if (restoredPhase == AppUpdatePhase.DOWNLOADING || restoredPhase == AppUpdatePhase.READY) {
                                    return@withLock false
                                }
                                _state.update {
                                    it.copy(
                                        phase = AppUpdatePhase.CHECKING,
                                        release = null,
                                        progress = 0f,
                                        waitingForNetwork = false,
                                        error = null,
                                    )
                                }
                            }
                        }
                    }
                    true
                }
                if (!shouldFetch) return@launch

                val checkedAt = automaticAt ?: System.currentTimeMillis()
                foregroundChecks.edit { putLong("attempted_at", checkedAt) }
                val result = fetchLatestRelease()
                stateMutex.withLock {
                    if (_state.value.phase != AppUpdatePhase.CHECKING) return@withLock
                    result
                        .onSuccess { release ->
                            val available = ReleaseParser.isUpdateAvailable(installedVersion, release)
                            foregroundChecks.edit {
                                remove("attempted_at")
                                if (available) remove("checked_at") else putLong("checked_at", checkedAt)
                            }
                            if (!available) {
                                forgetDownload(readPendingDownload())
                                pruneUpdateDirectory(keep = null)
                                markUpToDate()
                            } else {
                                val pending = readPendingDownload()
                                if (pending != null &&
                                    pending.release.versionName == release.versionName &&
                                    pending.release.versionCode == release.versionCode
                                ) {
                                    pruneUpdateDirectory(keep = pending.fileName)
                                    refreshDownloadStatusLocked()
                                } else {
                                    if (pending != null) {
                                        forgetDownload(pending)
                                    }
                                    pruneUpdateDirectory(keep = null)
                                    setAvailable(release)
                                }
                            }
                        }
                        .onFailure {
                            _state.update {
                                it.copy(
                                    phase = if (automaticAt != null) AppUpdatePhase.IDLE else AppUpdatePhase.ERROR,
                                    release = null,
                                    progress = 0f,
                                    waitingForNetwork = false,
                                    error = if (automaticAt != null) null else AppUpdateError.CHECK,
                                )
                            }
                        }
                }
            } finally {
                checkInProgress.set(false)
            }
        }
    }

    /** Enqueues the release APK in DownloadManager and tracks its progress. */
    fun startDownload() {
        if (!enqueueInProgress.compareAndSet(false, true)) return
        var releaseToDownload: AvailableRelease? = null
        while (true) {
            val current = _state.value
            val release = current.release
            val canStart = release != null && (
                current.phase == AppUpdatePhase.AVAILABLE ||
                    (current.phase == AppUpdatePhase.ERROR &&
                        (current.error == AppUpdateError.DOWNLOAD || current.error == AppUpdateError.VERIFY))
                )
            if (!canStart) break
            val next = current.copy(
                phase = AppUpdatePhase.DOWNLOADING,
                progress = 0f,
                waitingForNetwork = false,
                error = null,
            )
            if (_state.compareAndSet(current, next)) {
                releaseToDownload = release
                break
            }
        }
        val release = releaseToDownload
        if (release == null) {
            enqueueInProgress.set(false)
            return
        }
        pollingPaused = false
        scope.launch {
            var cleared = false
            try {
                stateMutex.withLock {
                    try {
                        enqueueDownloadLocked(release)
                    } finally {
                        enqueueInProgress.set(false)
                        cleared = true
                    }
                }
            } finally {
                if (!cleared) {
                    enqueueInProgress.set(false)
                }
            }
        }
    }

    /** Re-verifies the APK and opens the installer, or the unknown-sources setting when needed. */
    fun installUpdate() {
        val current = _state.value
        val canInstall = current.phase == AppUpdatePhase.READY ||
            (current.phase == AppUpdatePhase.ERROR && current.error == AppUpdateError.INSTALL)
        if (!canInstall) return
        scope.launch {
            stateMutex.withLock {
                val locked = _state.value
                val stillCanInstall = locked.phase == AppUpdatePhase.READY ||
                    (locked.phase == AppUpdatePhase.ERROR && locked.error == AppUpdateError.INSTALL)
                if (!stillCanInstall) return@withLock

                val pending = readPendingDownload()
                if (pending == null) {
                    forgetDownload(null)
                    _state.update {
                        it.copy(
                            phase = AppUpdatePhase.ERROR,
                            progress = 0f,
                            waitingForNetwork = false,
                            error = AppUpdateError.VERIFY,
                        )
                    }
                    return@withLock
                }
                val file = verifyFileIntegrity(pending)
                if (file == null) {
                    forgetDownload(pending)
                    _state.update {
                        it.copy(
                            phase = AppUpdatePhase.ERROR,
                            release = pending.release,
                            progress = 0f,
                            waitingForNetwork = false,
                            error = AppUpdateError.VERIFY,
                        )
                    }
                    return@withLock
                }
                if (!canInstallPackages()) {
                    awaitingInstallPermission = true
                    runCatching {
                        appContext.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                "package:${appContext.packageName}".toUri(),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onSuccess {
                        _state.update {
                            it.copy(
                                phase = AppUpdatePhase.READY,
                                release = pending.release,
                                progress = 1f,
                                waitingForNetwork = false,
                                error = null,
                            )
                        }
                    }.onFailure {
                        awaitingInstallPermission = false
                        _state.update {
                            it.copy(
                                phase = AppUpdatePhase.ERROR,
                                release = pending.release,
                                error = AppUpdateError.INSTALL,
                            )
                        }
                    }
                    return@withLock
                }
                runCatching { launchInstaller(file) }.onSuccess {
                    _state.update {
                        it.copy(
                            phase = AppUpdatePhase.READY,
                            release = pending.release,
                            progress = 1f,
                            waitingForNetwork = false,
                            error = null,
                        )
                    }
                }.onFailure {
                    _state.update {
                        it.copy(
                            phase = AppUpdatePhase.ERROR,
                            release = pending.release,
                            error = AppUpdateError.INSTALL,
                        )
                    }
                }
            }
        }
    }

    /** Resumes an install interrupted by the unknown-sources setting and refreshes download progress. */
    fun onActivityResumed() {
        pollingPaused = false
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false
            if (canInstallPackages()) installUpdate()
            return
        }
        if (_state.value.phase == AppUpdatePhase.DOWNLOADING) {
            scope.launch {
                stateMutex.withLock {
                    refreshDownloadStatusLocked()
                }
            }
        }
    }

    /** Stops background polling while the Activity is not visible. */
    fun onActivityStopped() {
        pollingPaused = true
        stopPolling()
    }

    internal fun isPollingActive(): Boolean = synchronized(pollLock) { pollJob?.isActive == true }

    private fun restorePendingDownloadLocked() {
        val pending = readPendingDownload()
        if (pending == null) {
            pruneUpdateDirectory(keep = null)
            return
        }
        if (!ReleaseParser.isUpdateAvailable(installedVersion, pending.release)) {
            forgetDownload(pending)
            pruneUpdateDirectory(keep = null)
            if (_state.value.phase == AppUpdatePhase.IDLE) {
                markUpToDate()
            }
            return
        }
        refreshDownloadStatusLocked()
    }

    private fun enqueueDownloadLocked(release: AvailableRelease) {
        val fileName = ReleaseParser.downloadFileName(release)
        runCatching {
            readPendingDownload()?.let { forgetDownload(it) }
            val dir = updateDirectory() ?: error("External files directory unavailable")
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
                error("Could not create update directory")
            }
            val destination = File(dir, fileName)
            if (destination.exists() && !destination.delete()) {
                error("Could not remove existing update file")
            }
            val request = DownloadManager.Request(release.downloadUrl.toUri())
                .setTitle("AfterTaste update")
                .setMimeType(APK_MIME_TYPE)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(appContext, null, "$UPDATE_DIRECTORY/$fileName")
            val id = downloadBackend.enqueue(request)
            val saved = preferences.edit()
                .putLong(KEY_DOWNLOAD_ID, id)
                .putString(KEY_VERSION_NAME, release.versionName)
                .putLong(KEY_VERSION_CODE, release.versionCode ?: -1L)
                .putString(KEY_ASSET_NAME, release.assetName)
                .putString(KEY_DOWNLOAD_URL, release.downloadUrl)
                .putLong(KEY_SIZE_BYTES, release.sizeBytes)
                .putString(KEY_SHA256, release.sha256)
                .putString(KEY_RELEASE_NOTES, release.releaseNotes)
                .putString(KEY_FILE_NAME, fileName)
                .commit()
            if (!saved) {
                runCatching { downloadBackend.remove(id) }
                error("Could not persist the download id")
            }
        }.onFailure {
            _state.update {
                it.copy(
                    phase = AppUpdatePhase.ERROR,
                    release = release,
                    progress = 0f,
                    waitingForNetwork = false,
                    error = AppUpdateError.DOWNLOAD,
                )
            }
            return
        }
        startPolling()
    }

    private fun refreshDownloadStatusLocked() {
        if (enqueueInProgress.get()) return
        val pending = readPendingDownload()
        if (pending == null) {
            if (_state.value.phase == AppUpdatePhase.DOWNLOADING) {
                stopPolling()
                _state.update { it.copy(phase = AppUpdatePhase.AVAILABLE, progress = 0f, waitingForNetwork = false) }
            }
            return
        }
        if (!ReleaseParser.isUpdateAvailable(installedVersion, pending.release)) {
            forgetDownload(pending)
            pruneUpdateDirectory(keep = null)
            markUpToDate()
            return
        }
        queryDownloadManager(pending)
    }

    private fun markUpToDate() {
        _state.update {
            it.copy(phase = AppUpdatePhase.UP_TO_DATE, release = null, progress = 0f, waitingForNetwork = false, error = null)
        }
    }

    private fun queryDownloadManager(pending: PendingDownload) {
        val cursor = runCatching { downloadBackend.query(pending.id) }.getOrNull()
        if (cursor == null) {
            forgetDownload(pending)
            _state.update {
                it.copy(
                    phase = AppUpdatePhase.ERROR,
                    release = pending.release,
                    progress = 0f,
                    waitingForNetwork = false,
                    error = AppUpdateError.DOWNLOAD,
                )
            }
            return
        }
        cursor.use {
            if (!it.moveToFirst()) {
                forgetDownload(pending)
                setAvailable(pending.release)
                return
            }
            val statusIndex = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val writtenIndex = it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            if (statusIndex < 0 || writtenIndex < 0) {
                forgetDownload(pending)
                _state.update { state ->
                    state.copy(
                        phase = AppUpdatePhase.ERROR,
                        release = pending.release,
                        progress = 0f,
                        waitingForNetwork = false,
                        error = AppUpdateError.DOWNLOAD,
                    )
                }
                return
            }
            val status = it.getInt(statusIndex)
            val written = it.getLong(writtenIndex)
            val progress = if (pending.release.sizeBytes > 0L) {
                (written.toFloat() / pending.release.sizeBytes).coerceIn(0f, 1f)
            } else {
                0f
            }
            when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> verifyDownload(pending)
                DownloadManager.STATUS_FAILED -> {
                    forgetDownload(pending)
                    _state.update { state ->
                        state.copy(
                            phase = AppUpdatePhase.ERROR,
                            release = pending.release,
                            progress = 0f,
                            waitingForNetwork = false,
                            error = AppUpdateError.DOWNLOAD,
                        )
                    }
                }
                DownloadManager.STATUS_PAUSED -> setDownloading(pending.release, progress, waitingForNetwork = true)
                else -> setDownloading(pending.release, progress, waitingForNetwork = false)
            }
        }
    }

    private fun verifyDownload(pending: PendingDownload) {
        val file = verifyFileIntegrity(pending)
        if (file != null) {
            stopPolling()
            _state.update {
                it.copy(
                    phase = AppUpdatePhase.READY,
                    release = pending.release,
                    progress = 1f,
                    waitingForNetwork = false,
                    error = null,
                )
            }
        } else {
            forgetDownload(pending)
            _state.update {
                it.copy(
                    phase = AppUpdatePhase.ERROR,
                    release = pending.release,
                    progress = 0f,
                    waitingForNetwork = false,
                    error = AppUpdateError.VERIFY,
                )
            }
        }
    }

    private fun verifyFileIntegrity(pending: PendingDownload): File? {
        val file = releaseFile(pending) ?: return null
        val valid = runCatching {
            file.isFile &&
                file.length() == pending.release.sizeBytes &&
                (pending.release.sha256 == null || sha256(file) == pending.release.sha256) &&
                apkMatchesInstalledApp(file, pending.release.versionCode)
        }.getOrDefault(false)
        return if (valid) file else null
    }

    private fun setAvailable(release: AvailableRelease) {
        _state.update {
            it.copy(phase = AppUpdatePhase.AVAILABLE, release = release, progress = 0f, waitingForNetwork = false, error = null)
        }
    }

    private fun setDownloading(release: AvailableRelease, progress: Float, waitingForNetwork: Boolean) {
        _state.update {
            it.copy(
                phase = AppUpdatePhase.DOWNLOADING,
                release = release,
                progress = progress,
                waitingForNetwork = waitingForNetwork,
                error = null,
            )
        }
        startPolling()
    }

    private fun startPolling() {
        synchronized(pollLock) {
            if (pollingPaused || pollJob?.isActive == true) return
            pollJob = scope.launch {
                while (isActive) {
                    delay(pollIntervalMs)
                    if (_state.value.phase != AppUpdatePhase.DOWNLOADING) break
                    stateMutex.withLock {
                        if (_state.value.phase != AppUpdatePhase.DOWNLOADING) return@withLock
                        refreshDownloadStatusLocked()
                    }
                }
            }
        }
    }

    private fun stopPolling() {
        synchronized(pollLock) {
            pollJob?.cancel()
            pollJob = null
        }
    }

    private suspend fun fetchLatestRelease(): Result<AvailableRelease> = runCatching {
        val request = Request.Builder()
            .url(latestReleaseUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AfterTaste")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("release check failed with status ${response.code}")
            val body = response.body?.string() ?: error("empty release response")
            ReleaseParser.parseLatestRelease(body) ?: error("release response has no usable APK")
        }
    }

    private fun readPendingDownload(): PendingDownload? {
        val id = preferences.getLong(KEY_DOWNLOAD_ID, -1L)
        if (id < 0) return null
        val fileName = preferences.getString(KEY_FILE_NAME, null) ?: return null
        val versionName = preferences.getString(KEY_VERSION_NAME, null) ?: return null
        val downloadUrl = preferences.getString(KEY_DOWNLOAD_URL, null) ?: return null
        val sizeBytes = preferences.getLong(KEY_SIZE_BYTES, 0L).takeIf { it > 0 } ?: return null
        val release = AvailableRelease(
            versionName = versionName,
            versionCode = preferences.getLong(KEY_VERSION_CODE, -1L).takeIf { it > 0 },
            assetName = preferences.getString(KEY_ASSET_NAME, null) ?: fileName,
            downloadUrl = downloadUrl,
            sizeBytes = sizeBytes,
            sha256 = preferences.getString(KEY_SHA256, null),
            releaseNotes = preferences.getString(KEY_RELEASE_NOTES, null),
        )
        return PendingDownload(id, release, fileName)
    }

    private fun forgetDownload(pending: PendingDownload?) {
        val resolved = pending ?: readPendingDownload()
        val id = resolved?.id ?: preferences.getLong(KEY_DOWNLOAD_ID, -1L)
        if (id >= 0) {
            runCatching { downloadBackend.remove(id) }
        }
        val fileName = resolved?.fileName ?: preferences.getString(KEY_FILE_NAME, null)
        if (fileName != null) {
            runCatching {
                updateDirectory()?.let { dir -> File(dir, fileName).takeIf(File::exists)?.delete() }
            }
        }
        preferences.edit(commit = true) { clear() }
        stopPolling()
    }

    private fun pruneUpdateDirectory(keep: String?) {
        val directory = updateDirectory() ?: return
        runCatching {
            directory.listFiles().orEmpty()
                .filter { it.isFile && it.name.endsWith(".apk") && it.name != keep }
                .forEach { it.delete() }
        }
    }

    private fun updateDirectory(): File? {
        val base = if (externalFilesDirOverride != null) {
            externalFilesDirOverride.invoke()
        } else {
            appContext.getExternalFilesDir(null)
        }
        return base?.let { File(it, UPDATE_DIRECTORY) }
    }

    private fun releaseFile(pending: PendingDownload): File? =
        updateDirectory()?.let { File(it, pending.fileName) }

    private fun canInstallPackages(): Boolean =
        canInstallPackagesOverride?.invoke()
            ?: (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls())

    private fun launchInstaller(file: File) {
        if (launchInstallerOverride != null) {
            launchInstallerOverride.invoke(file)
            return
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.update.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.clipData = ClipData.newUri(appContext.contentResolver, file.name, uri)
        appContext.startActivity(intent)
    }

    /** The APK must carry the same package name, a newer version code, and a trusted signer. */
    private fun apkMatchesInstalledApp(file: File, expectedVersionCode: Long?): Boolean {
        val archive = archivePackageInfo(file) ?: return false
        if (archive.packageName != appContext.packageName) return false
        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(archive)
        if (archiveVersionCode <= installedVersion.versionCode) return false
        if (expectedVersionCode != null && archiveVersionCode != expectedVersionCode) return false
        val installedInfo = installedPackageInfo() ?: return false
        return signersMatch(signerInfoOf(installedInfo), signerInfoOf(archive))
    }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun installedPackageInfo(): PackageInfo? = runCatching {
        if (installedInfoOverride != null) {
            installedInfoOverride.invoke()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(appContext.packageName, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            packageManager.getPackageInfo(appContext.packageName, signingFlags())
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun archivePackageInfo(file: File): PackageInfo? = runCatching {
        if (archiveInfoOverride != null) {
            archiveInfoOverride.invoke(file)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(signingFlags().toLong()))
        } else {
            packageManager.getPackageArchiveInfo(file.path, signingFlags())
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun signerInfoOf(info: PackageInfo): SignerInfo {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                val current = signingInfo.apkContentsSigners.orEmpty()
                    .map { sha256(it.toByteArray()) }
                    .toSet()
                val history = if (signingInfo.hasMultipleSigners()) {
                    emptySet()
                } else {
                    signingInfo.signingCertificateHistory.orEmpty()
                        .map { sha256(it.toByteArray()) }
                        .toSet()
                }
                return SignerInfo(
                    currentDigests = current,
                    historyDigests = history,
                    hasMultipleSigners = signingInfo.hasMultipleSigners(),
                )
            }
        }
        val legacy = info.signatures.orEmpty().map { sha256(it.toByteArray()) }.toSet()
        return SignerInfo(
            currentDigests = legacy,
            historyDigests = emptySet(),
            hasMultipleSigners = legacy.size > 1,
        )
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(data: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(data).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(Locale.ROOT, it) }

    companion object {
        private const val POLL_INTERVAL_MS = 1_000L

        internal fun signersMatch(installed: SignerInfo, archive: SignerInfo): Boolean {
            if (installed.currentDigests.isEmpty() || archive.currentDigests.isEmpty()) return false
            if (installed.hasMultipleSigners || archive.hasMultipleSigners) {
                return archive.currentDigests == installed.currentDigests
            }
            if (archive.currentDigests == installed.currentDigests) return true
            return archive.historyDigests.isNotEmpty() &&
                installed.currentDigests.all { it in archive.historyDigests }
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
