package com.example.update

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.example.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

private const val CHECKING = "Checking for UI updates…"
data class UiUpdateFeedback(val text: String = "", val notifyUser: Boolean = false)

data class UiBundleState(
    val activeUiVersion: Int? = null,
    val stagedUiVersion: Int? = null,
    val awaitingConfirmation: Boolean = false,
)

private const val UI_OTA_TAG = "UiBundleManager"
private const val PREFS_NAME = "ui_ota_bundles"
private const val BUNDLES_DIR_NAME = "ui_bundles"

private const val KEY_ACTIVE_VERSION = "active_version"
private const val KEY_ACTIVE_BRIDGE = "active_bridge"
private const val KEY_ACTIVE_MIN_NATIVE = "active_min_native"
private const val KEY_ACTIVE_SOURCE_NATIVE = "active_source_native"

private const val KEY_STAGED_VERSION = "staged_version"
private const val KEY_STAGED_BRIDGE = "staged_bridge"
private const val KEY_STAGED_MIN_NATIVE = "staged_min_native"
private const val KEY_STAGED_SOURCE_NATIVE = "staged_source_native"

private const val KEY_UNCONFIRMED_VERSION = "unconfirmed_version"
private const val KEY_BOOT_ATTEMPTS = "boot_attempts"
private const val KEY_FAILED_VERSION = "failed_version"

private const val KEY_LAST_CHECKED_AT = "last_checked_at"
private const val KEY_LAST_ATTEMPTED_AT = "last_attempted_at"
private const val KEY_MANIFEST_ETAG = "manifest_etag"

/**
 * Silently checks, cryptographically verifies, stages, and activates over-the-air
 * Midnight WebView UI bundles so icons, CSS, layouts, JS, and scenes update
 * automatically on the next app launch with automatic rollback on boot failure.
 */
class UiBundleManager internal constructor(
    context: Context,
    private val manifestUrl: String,
    private val installedVersionCode: Long,
    private val bridgeVersion: Int = NATIVE_BRIDGE_VERSION,
    private val publicKeySpkiB64: String = UiOtaVerifier.DEFAULT_PUBLIC_KEY_SPKI_B64,
    private val allowLoopbackForTest: Boolean = false,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(
        context: Context,
        manifestUrl: String = DEFAULT_MANIFEST_URL,
    ) : this(
        context = context,
        manifestUrl = manifestUrl,
        installedVersionCode = BuildConfig.VERSION_CODE.toLong(),
    )

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val bundlesRoot = File(appContext.filesDir, BUNDLES_DIR_NAME)
    private val client = defaultClient()
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.w(UI_OTA_TAG, "Unhandled error in UiBundleManager", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher + exceptionHandler)

    private val _message = MutableStateFlow(UiUpdateFeedback())
    val feedback = _message.asStateFlow()

    private val notices = Channel<String>(Channel.BUFFERED)
    val notifications = notices.receiveAsFlow()
    private val manualPending = AtomicBoolean(false)

    private fun report(text: String, notifyUser: Boolean = false) {
        _message.value = UiUpdateFeedback(text, notifyUser)
        if (notifyUser) notices.trySend(text)
    }

    internal fun activateStaged() = synchronized(launchLock) {
        if (state.value.stagedUiVersion != null && !state.value.awaitingConfirmation) {
            prepareForLaunch()
            if (!state.value.awaitingConfirmation) {
                report("UI activation failed. Try again.", true)
            }
        }
    }

    private val launchLock = Any()
    private val checkMutex = Mutex()
    private val checkInProgress = AtomicBoolean(false)
    private var bootCountedInProcess = false

    @Volatile
    private var activeDir: File? = null

    private val _state = MutableStateFlow(UiBundleState())
    val state: StateFlow<UiBundleState> = _state.asStateFlow()

    /**
     * Promotes any staged compatible UI bundle for this launch, purges stale bundles
     * after an APK upgrade, and rolls back bundles that repeatedly failed to boot.
     * Call at app start and in MainActivity.onCreate before creating the WebView.
     */
    fun prepareForLaunch(): File? = synchronized(launchLock) {
        val failedVersion = prefs.getInt(KEY_FAILED_VERSION, 0)

        // 1. Validate or clear any currently active bundle.
        var activeVersion = prefs.getInt(KEY_ACTIVE_VERSION, 0)
        if (activeVersion > 0) {
            val activeCompatible = isStoredCompatible(
                bridge = prefs.getInt(KEY_ACTIVE_BRIDGE, 0),
                minNative = prefs.getLong(KEY_ACTIVE_MIN_NATIVE, 0L),
                sourceNative = prefs.getLong(KEY_ACTIVE_SOURCE_NATIVE, 0L),
            )
            val dir = bundleDir(activeVersion)
            if (!activeCompatible || activeVersion == failedVersion || !UiOtaVerifier.hasRequiredCoreFiles(dir)) {
                clearActiveLocked()
                activeVersion = 0
            }
        }

        // 2. If the active bundle never confirmed boot and exceeded attempts, roll back.
        var unconfirmed = prefs.getInt(KEY_UNCONFIRMED_VERSION, 0)
        var attempts = prefs.getInt(KEY_BOOT_ATTEMPTS, 0)
        if (activeVersion > 0 && unconfirmed == activeVersion && attempts >= MAX_UNCONFIRMED_BOOTS) {
            report("UI update failed to load. Restored the built-in interface.", true)
            Log.w(UI_OTA_TAG, "Rolling back unconfirmed UI bundle v$activeVersion after $attempts failed boots")
            prefs.edit(commit = true) { putInt(KEY_FAILED_VERSION, activeVersion); remove(KEY_MANIFEST_ETAG) }
            clearActiveLocked()
            activeVersion = 0
            unconfirmed = 0
            attempts = 0
        }

        // 3. Promote a compatible staged bundle for this new launch.
        val stagedVersion = prefs.getInt(KEY_STAGED_VERSION, 0)
        if (stagedVersion > 0) {
            val stagedCompatible = isStoredCompatible(
                bridge = prefs.getInt(KEY_STAGED_BRIDGE, 0),
                minNative = prefs.getLong(KEY_STAGED_MIN_NATIVE, 0L),
                sourceNative = prefs.getLong(KEY_STAGED_SOURCE_NATIVE, 0L),
            )
            val stagedDir = bundleDir(stagedVersion)
            val updatedFailed = prefs.getInt(KEY_FAILED_VERSION, 0)
            if (stagedCompatible &&
                stagedVersion != updatedFailed &&
                stagedVersion > activeVersion &&
                UiOtaVerifier.hasRequiredCoreFiles(stagedDir)
            ) {
                val stagedBridge = prefs.getInt(KEY_STAGED_BRIDGE, 0)
                val stagedMin = prefs.getLong(KEY_STAGED_MIN_NATIVE, 0L)
                val stagedSource = prefs.getLong(KEY_STAGED_SOURCE_NATIVE, 0L)
                prefs.edit(commit = true) {
                    putInt(KEY_ACTIVE_VERSION, stagedVersion)
                    putInt(KEY_ACTIVE_BRIDGE, stagedBridge)
                    putLong(KEY_ACTIVE_MIN_NATIVE, stagedMin)
                    putLong(KEY_ACTIVE_SOURCE_NATIVE, stagedSource)
                    putInt(KEY_UNCONFIRMED_VERSION, stagedVersion)
                    putInt(KEY_BOOT_ATTEMPTS, 1)
                    remove(KEY_STAGED_VERSION)
                    remove(KEY_STAGED_BRIDGE)
                    remove(KEY_STAGED_MIN_NATIVE)
                    remove(KEY_STAGED_SOURCE_NATIVE)
                }
                activeVersion = stagedVersion
                unconfirmed = stagedVersion
                attempts = 1
                bootCountedInProcess = true
            } else {
                clearStagedLocked()
                report("Staged UI discarded. Using the installed interface.")
            }
        } else if (activeVersion > 0 && unconfirmed == activeVersion && !bootCountedInProcess) {
            attempts += 1
            bootCountedInProcess = true
            prefs.edit(commit = true) { putInt(KEY_BOOT_ATTEMPTS, attempts) }
        }

        val resolvedDir = if (activeVersion > 0) {
            bundleDir(activeVersion).takeIf(UiOtaVerifier::hasRequiredCoreFiles)
        } else {
            null
        }
        if (resolvedDir == null && activeVersion > 0) {
            clearActiveLocked()
            activeVersion = 0
            unconfirmed = 0
        }
        activeDir = resolvedDir
        pruneUnusedDirsLocked(keepVersions = setOfNotNull(activeVersion.takeIf { it > 0 }, prefs.getInt(KEY_STAGED_VERSION, 0).takeIf { it > 0 }))
        publishStateLocked()
        resolvedDir
    }

    /** Opens an asset from the active OTA bundle if present, otherwise falls back to APK assets. */
    fun openAsset(relativePath: String): InputStream {
        val dir = activeDir
        if (dir != null && UiOtaVerifier.isAllowedBundlePath(relativePath)) {
            val candidate = runCatching {
                val root = dir.canonicalFile
                val file = File(root, relativePath).canonicalFile
                if (file.path.startsWith(root.path + File.separator) && file.isFile) file else null
            }.getOrNull()
            if (candidate != null) {
                return candidate.inputStream()
            }
        }
        return appContext.assets.open(relativePath)
    }

    /** True when the active OTA bundle includes an overridden copy of [relativePath]. */
    fun hasOverride(relativePath: String): Boolean {
        val dir = activeDir ?: return false
        if (!UiOtaVerifier.isAllowedBundlePath(relativePath)) return false
        return runCatching {
            val root = dir.canonicalFile
            val file = File(root, relativePath).canonicalFile
            file.path.startsWith(root.path + File.separator) && file.isFile
        }.getOrDefault(false)
    }

    /** Marks the active OTA bundle healthy once MidnightScreen confirms JS booted cleanly. */
    fun confirmActiveBundleBooted(expected: Int? = state.value.activeUiVersion) = synchronized(launchLock) {
        val activeVersion = prefs.getInt(KEY_ACTIVE_VERSION, 0)
        val unconfirmed = prefs.getInt(KEY_UNCONFIRMED_VERSION, 0)
        if (activeVersion > 0 && activeVersion == expected && unconfirmed == activeVersion) {
            report("UI #$activeVersion applied", true)
            prefs.edit(commit = true) {
                remove(KEY_UNCONFIRMED_VERSION)
                putInt(KEY_BOOT_ATTEMPTS, 0)
            }
            publishStateLocked()
        }
    }

    /**
     * Immediately rolls back an unconfirmed OTA bundle (e.g. boot watchdog timeout or
     * WebView render crash) to built-in APK assets and blocklists that uiVersion.
     * Returns true if an active OTA bundle was rolled back.
     */
    fun rollbackFailedBundle(expected: Int? = state.value.activeUiVersion): Boolean = synchronized(launchLock) {
        val activeVersion = prefs.getInt(KEY_ACTIVE_VERSION, 0)
        if (activeVersion <= 0 || activeVersion != expected || !state.value.awaitingConfirmation) return false
        Log.w(UI_OTA_TAG, "Rolling back failed UI bundle v$activeVersion to built-in APK assets")
        prefs.edit(commit = true) { putInt(KEY_FAILED_VERSION, activeVersion); remove(KEY_MANIFEST_ETAG) }
        clearActiveLocked()
        activeDir = null
        report("UI update failed to load. Restored the built-in interface.", true)
        runCatching { bundleDir(activeVersion).deleteRecursively() }
        publishStateLocked()
        true
    }

    /**
     * Silently checks the signed OTA UI manifest in the background and stages any newer
     * compatible bundle for the visible screen or the next launch.
     */
    fun checkInBackground(force: Boolean = false, now: Long = System.currentTimeMillis()): Job =
        scope.launch {
            val pending = if (force) manualPending else checkInProgress
            if (!pending.compareAndSet(false, true)) return@launch
            try {
                checkMutex.withLock {
                    if (!force) {
                        val lastChecked = prefs.getLong(KEY_LAST_CHECKED_AT, 0L)
                        if (lastChecked > 0L && now - lastChecked in 0 until CHECK_COOLDOWN_MS) {
                            return@withLock
                        }
                        val lastAttempted = prefs.getLong(KEY_LAST_ATTEMPTED_AT, 0L)
                        if (lastAttempted > 0L && now - lastAttempted in 0 until RETRY_COOLDOWN_MS) {
                            return@withLock
                        }
                    }
                    prefs.edit { putLong(KEY_LAST_ATTEMPTED_AT, now) }
                    report(CHECKING)
                    try {
                        fetchAndStageLocked(force = force, now = now)
                    } finally {
                        if (_message.value.text == CHECKING) {
                            report("UI check failed. Check your connection and retry.")
                        }
                    }
                }
            } finally {
                pending.set(false)
            }
        }

    private fun fetchAndStageLocked(force: Boolean, now: Long) {
        val requestBuilder = Request.Builder()
            .url(manifestUrl)
            .header("Accept", "application/json")
            .header("User-Agent", "AfterTaste")
        val savedEtag = if (force) null else prefs.getString(KEY_MANIFEST_ETAG, null)
        if (!savedEtag.isNullOrBlank()) {
            requestBuilder.header("If-None-Match", savedEtag)
        }

        val manifestBody: String
        val responseEtag: String?
        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 304) {
                    markCleanCheck(now, savedEtag)
                    return
                }
                if (response.code == 404) {
                    // No OTA bundle published yet; treat as clean check so we respect cooldown.
                    markCleanCheck(now, null)
                    return
                }
                if (!response.isSuccessful) {
                    Log.d(UI_OTA_TAG, "UI OTA manifest check failed with HTTP ${response.code}")
                    return
                }
                responseEtag = response.header("ETag")
                manifestBody = response.body?.string() ?: return
            }
        } catch (t: Throwable) {
            Log.d(UI_OTA_TAG, "UI OTA manifest check skipped: ${t.message}")
            return
        }

        val manifest = UiOtaVerifier.parseManifest(manifestBody) ?: run {
            report("Invalid UI update manifest.")
            Log.w(UI_OTA_TAG, "Ignoring malformed UI OTA manifest")
            return
        }
        if (!UiOtaVerifier.isTrustedBundleUrl(manifest.bundleUrl, allowLoopbackForTest)) {
            report("UI update failed verification.")
            Log.w(UI_OTA_TAG, "Rejecting untrusted UI OTA bundle URL")
            return
        }
        if (!UiOtaVerifier.verifySignature(manifest, publicKeySpkiB64)) {
            report("UI update failed verification.")
            Log.w(UI_OTA_TAG, "Rejecting UI OTA manifest with invalid signature")
            return
        }
        if (!UiOtaVerifier.isCompatible(manifest, installedVersionCode, bridgeVersion)) {
            report("No compatible UI update for this APK.")
            markCleanCheck(now, responseEtag)
            return
        }

        val currentHighest = synchronized(launchLock) {
            maxOf(prefs.getInt(KEY_ACTIVE_VERSION, 0), prefs.getInt(KEY_STAGED_VERSION, 0))
        }
        val failedVersion = prefs.getInt(KEY_FAILED_VERSION, 0)
        if (manifest.uiVersion == failedVersion) {
            report("UI update failed to load. Waiting for a newer version.")
            return
        }
        if (manifest.uiVersion <= currentHighest) {
            markCleanCheck(now, responseEtag)
            return
        }

        if (downloadAndStageBundle(manifest)) {
            markCleanCheck(now, responseEtag)
        } else {
            report("UI download or verification failed. Try again.")
        }
    }

    private fun downloadAndStageBundle(manifest: UiOtaManifest): Boolean {
        if (!bundlesRoot.exists() && !bundlesRoot.mkdirs()) return false
        val tempZip = File(bundlesRoot, "tmp-v${manifest.uiVersion}.zip")
        val stagingDir = File(bundlesRoot, "v${manifest.uiVersion}.staging")
        val finalDir = bundleDir(manifest.uiVersion)
        try {
            val request = Request.Builder()
                .url(manifest.bundleUrl)
                .header("User-Agent", "AfterTaste")
                .build()
            val downloaded = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body ?: return false
                var written = 0L
                val buffer = ByteArray(16 * 1024)
                FileOutputStream(tempZip).use { out ->
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            written += read
                            if (written > manifest.bundleSizeBytes) return false
                            out.write(buffer, 0, read)
                        }
                    }
                }
                written == manifest.bundleSizeBytes
            }
            if (!downloaded) return false
            if (tempZip.length() != manifest.bundleSizeBytes) return false
            if (UiOtaVerifier.sha256Hex(tempZip) != manifest.bundleSha256) {
                Log.w(UI_OTA_TAG, "UI OTA bundle SHA-256 mismatch for v${manifest.uiVersion}")
                return false
            }
            if (!UiOtaVerifier.extractVerifiedZip(tempZip, stagingDir)) {
                Log.w(UI_OTA_TAG, "UI OTA bundle failed safe extraction for v${manifest.uiVersion}")
                return false
            }

            synchronized(launchLock) {
                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!stagingDir.renameTo(finalDir)) {
                    stagingDir.deleteRecursively()
                    return false
                }
                prefs.edit(commit = true) {
                    putInt(KEY_STAGED_VERSION, manifest.uiVersion)
                    putInt(KEY_STAGED_BRIDGE, manifest.bridgeVersion)
                    putLong(KEY_STAGED_MIN_NATIVE, manifest.minNativeVersionCode)
                    putLong(KEY_STAGED_SOURCE_NATIVE, manifest.sourceVersionCode)
                }
                pruneUnusedDirsLocked(
                    keepVersions = setOfNotNull(
                        prefs.getInt(KEY_ACTIVE_VERSION, 0).takeIf { it > 0 },
                        manifest.uiVersion,
                    )
                )
                report("Applying UI update…")
                publishStateLocked()
            }
            Log.i(UI_OTA_TAG, "Staged verified UI OTA bundle v${manifest.uiVersion} for next launch")
            return true
        } catch (t: Throwable) {
            Log.w(UI_OTA_TAG, "Failed staging UI OTA bundle v${manifest.uiVersion}: ${t.message}")
            return false
        } finally {
            runCatching { tempZip.delete() }
            runCatching { if (stagingDir.exists()) stagingDir.deleteRecursively() }
        }
    }

    private fun markCleanCheck(now: Long, etag: String?) {
        if (_message.value.text == CHECKING) report("UI is up to date.")
        prefs.edit {
            putLong(KEY_LAST_CHECKED_AT, now)
            remove(KEY_LAST_ATTEMPTED_AT)
            if (!etag.isNullOrBlank()) putString(KEY_MANIFEST_ETAG, etag) else remove(KEY_MANIFEST_ETAG)
        }
    }

    private fun isStoredCompatible(bridge: Int, minNative: Long, sourceNative: Long): Boolean =
        bridge == bridgeVersion &&
            minNative > 0L &&
            installedVersionCode >= minNative &&
            installedVersionCode <= sourceNative

    private fun clearActiveLocked() {
        prefs.edit(commit = true) {
            remove(KEY_ACTIVE_VERSION)
            remove(KEY_ACTIVE_BRIDGE)
            remove(KEY_ACTIVE_MIN_NATIVE)
            remove(KEY_ACTIVE_SOURCE_NATIVE)
            remove(KEY_UNCONFIRMED_VERSION)
            putInt(KEY_BOOT_ATTEMPTS, 0)
        }
    }

    private fun clearStagedLocked() {
        prefs.edit(commit = true) {
            remove(KEY_STAGED_VERSION)
            remove(KEY_STAGED_BRIDGE)
            remove(KEY_STAGED_MIN_NATIVE)
            remove(KEY_STAGED_SOURCE_NATIVE)
        }
    }

    private fun pruneUnusedDirsLocked(keepVersions: Set<Int>) {
        val keepNames = keepVersions.mapTo(hashSetOf()) { "v$it" }
        runCatching {
            bundlesRoot.listFiles().orEmpty().forEach { child ->
                if (child.name !in keepNames) {
                    child.deleteRecursively()
                }
            }
        }
    }

    private fun publishStateLocked() {
        val active = prefs.getInt(KEY_ACTIVE_VERSION, 0).takeIf { it > 0 }
        val staged = prefs.getInt(KEY_STAGED_VERSION, 0).takeIf { it > 0 }
        val unconfirmed = prefs.getInt(KEY_UNCONFIRMED_VERSION, 0)
        _state.value = UiBundleState(
            activeUiVersion = active,
            stagedUiVersion = staged,
            awaitingConfirmation = active != null && unconfirmed == active,
        )
    }

    private fun bundleDir(version: Int): File = File(bundlesRoot, "v$version")

    companion object {
        /** Bump whenever the Kotlin <-> Midnight WebView JS bridge changes incompatibly. */
        const val NATIVE_BRIDGE_VERSION = 2

        const val DEFAULT_MANIFEST_URL =
            "https://github.com/skychaze/Aftertaste/releases/download/ota-ui/ui-manifest.json"

        internal const val CHECK_COOLDOWN_MS = 15L * 60L * 1000L
        internal const val RETRY_COOLDOWN_MS = 5L * 60L * 1000L
        internal const val MAX_UNCONFIRMED_BOOTS = 2

        private fun defaultClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
    }
}
