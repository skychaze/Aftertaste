package com.example.update

import android.app.Application
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.database.Cursor
import android.database.MatrixCursor
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AppUpdateManagerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("update_checks", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("app_update_download", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.getExternalFilesDir(null)?.let { File(it, "updates").deleteRecursively() }
    }

    @Test
    fun `foreground check advertises a newer release without starting a download`() = runBlocking {
        withReleaseServer(validReleaseJson("1.3.1", 1003001L, 16L, null)) { url ->
            val manager = AppUpdateManager(context, url, InstalledVersion("1.3.0", 1003000L))
            manager.checkOnForeground().join()
            assertEquals(AppUpdatePhase.AVAILABLE, manager.state.value.phase)
            assertEquals("1.3.1", manager.state.value.release?.versionName)
            assertFalse(manager.isPollingActive())
        }
    }

    @Test
    fun `foreground checks respect daily cooldown across restarts and recover from errors`() = runBlocking {
        val installed = InstalledVersion("1.3.0", 1003000L)
        withReleaseServer("invalid response") { url ->
            val manager = AppUpdateManager(context, url, installed)
            manager.checkOnForeground(1L).join()
            assertEquals(AppUpdatePhase.IDLE, manager.state.value.phase)
        }
        withReleaseServer(validReleaseJson("1.3.0", 1003000L, 16L, null)) { url ->
            val manager = AppUpdateManager(context, url, installed)
            manager.checkOnForeground(2L).join()
            assertEquals(AppUpdatePhase.IDLE, manager.state.value.phase)
            manager.checkOnForeground(900001L).join()
            assertEquals(AppUpdatePhase.UP_TO_DATE, manager.state.value.phase)
        }
        withReleaseServer(validReleaseJson("1.3.1", 1003001L, 16L, null)) { url ->
            val manager = AppUpdateManager(context, url, installed)
            manager.checkOnForeground(900002L).join()
            assertEquals(AppUpdatePhase.IDLE, manager.state.value.phase)
            manager.checkOnForeground(900001L + 86400000L).join()
            assertEquals(AppUpdatePhase.AVAILABLE, manager.state.value.phase)
        }
    }

    @Test
    fun `malformed release response reports a check failure`() = runBlocking {
        ServerSocket(0).use { server ->
            server.soTimeout = 5_000
            val responder = thread(isDaemon = true) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    val body = "not a release payload"
                    socket.getOutputStream().write(
                        ("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n" +
                            "Connection: close\r\n\r\n$body").toByteArray()
                    )
                }
            }
            val manager = AppUpdateManager(
                context,
                "http://127.0.0.1:${server.localPort}/latest"
            )
            manager.checkForUpdate()
            val result = withTimeout(5_000L) {
                manager.state.first { it.phase != AppUpdatePhase.CHECKING }
            }
            responder.join(1_000L)
            assertEquals(AppUpdatePhase.ERROR, result.phase)
            assertEquals(AppUpdateError.CHECK, result.error)
        }
    }

    @Test
    fun `enqueueDownload creates updates directory and clears preexisting file to avoid collision`() = runBlocking {
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        updatesDir.mkdirs()
        val existingFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")
        existingFile.writeText("stale partial apk")
        assertTrue(existingFile.exists())

        val existedAtEnqueue = AtomicBoolean(true)
        val dirExistedAtEnqueue = AtomicBoolean(false)
        val backend = FakeDownloadBackend(
            onEnqueue = {
                dirExistedAtEnqueue.set(updatesDir.isDirectory)
                existedAtEnqueue.set(existingFile.exists())
                101L
            },
            statusProvider = { statusCursor(DownloadManager.STATUS_RUNNING, 10L) }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = 16L, sha256 = null)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                pollIntervalMs = 5_000L,
                downloadBackendOverride = backend,
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }

                manager.startDownload()
                withTimeout(5_000L) {
                    while (backend.enqueuedCount == 0 || !manager.isPollingActive()) {
                        delay(10L)
                    }
                }

                assertTrue(dirExistedAtEnqueue.get())
                assertFalse(existedAtEnqueue.get())
                assertEquals(AppUpdatePhase.DOWNLOADING, manager.state.value.phase)
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `null cursor from DownloadManager transitions to download error safely`() = runBlocking {
        val backend = FakeDownloadBackend(
            onEnqueue = { 202L },
            statusProvider = { null }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = 16L, sha256 = null)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                pollIntervalMs = 20L,
                downloadBackendOverride = backend,
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }
                manager.startDownload()
                val errorState = withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.ERROR }
                }
                assertEquals(AppUpdateError.DOWNLOAD, errorState.error)
                assertFalse(manager.isPollingActive())
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `missing external files directory fails download gracefully`() = runBlocking {
        val backend = FakeDownloadBackend(onEnqueue = { 303L })

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = 16L, sha256 = null)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                downloadBackendOverride = backend,
                externalFilesDirOverride = { null },
            )
            manager.checkForUpdate()
            withTimeout(5_000L) {
                manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
            }
            manager.startDownload()
            val errorState = withTimeout(5_000L) {
                manager.state.first { it.phase == AppUpdatePhase.ERROR }
            }
            assertEquals(AppUpdateError.DOWNLOAD, errorState.error)
            assertEquals(0, backend.enqueuedCount)
        }
    }

    @Test
    fun `verifyDownload rejects APK with downgrade versionCode and deletes local file`() = runBlocking {
        val payload = "fake-apk-payload".toByteArray()
        val digest = sha256Hex(payload)
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        val apkFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")

        val backend = FakeDownloadBackend(
            onEnqueue = {
                apkFile.writeBytes(payload)
                404L
            },
            statusProvider = { statusCursor(DownloadManager.STATUS_SUCCESSFUL, payload.size.toLong()) }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = payload.size.toLong(), sha256 = digest)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 10L),
                pollIntervalMs = 20L,
                downloadBackendOverride = backend,
                installedInfoOverride = { fakePackageInfo(context.packageName, 10L) },
                archiveInfoOverride = { fakePackageInfo(context.packageName, 9L) },
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }
                manager.startDownload()
                val result = withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.ERROR }
                }
                assertEquals(AppUpdateError.VERIFY, result.error)
                assertFalse(apkFile.exists())
                assertTrue(backend.removedIds.contains(404L))
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `installUpdate re-verifies APK before launching installer and rejects tampered file`() = runBlocking {
        val payload = "valid-apk-bytes!".toByteArray()
        val digest = sha256Hex(payload)
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        val apkFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")
        val launchedFile = AtomicReference<File?>(null)

        val backend = FakeDownloadBackend(
            onEnqueue = {
                apkFile.writeBytes(payload)
                505L
            },
            statusProvider = { statusCursor(DownloadManager.STATUS_SUCCESSFUL, payload.size.toLong()) }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = payload.size.toLong(), sha256 = digest)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                pollIntervalMs = 20L,
                downloadBackendOverride = backend,
                installedInfoOverride = { fakePackageInfo(context.packageName, 1L) },
                archiveInfoOverride = { fakePackageInfo(context.packageName, 42L) },
                canInstallPackagesOverride = { true },
                launchInstallerOverride = { launchedFile.set(it) },
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }
                manager.startDownload()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.READY }
                }

                // Tamper with the APK on external storage while keeping the exact same byte length.
                apkFile.writeBytes("TAMPERED-BYTES!!".toByteArray())
                assertEquals(payload.size.toLong(), apkFile.length())

                manager.installUpdate()
                val errorState = withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.ERROR }
                }
                assertEquals(AppUpdateError.VERIFY, errorState.error)
                assertNull(launchedFile.get())
                assertFalse(apkFile.exists())
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `installUpdate transitions to verify error when pending download metadata is missing`() = runBlocking {
        val payload = "valid-apk-bytes!".toByteArray()
        val digest = sha256Hex(payload)
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        val apkFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")
        val launchedFile = AtomicReference<File?>(null)

        val backend = FakeDownloadBackend(
            onEnqueue = {
                apkFile.writeBytes(payload)
                606L
            },
            statusProvider = { statusCursor(DownloadManager.STATUS_SUCCESSFUL, payload.size.toLong()) }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = payload.size.toLong(), sha256 = digest)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                pollIntervalMs = 20L,
                downloadBackendOverride = backend,
                installedInfoOverride = { fakePackageInfo(context.packageName, 1L) },
                archiveInfoOverride = { fakePackageInfo(context.packageName, 42L) },
                canInstallPackagesOverride = { true },
                launchInstallerOverride = { launchedFile.set(it) },
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }
                manager.startDownload()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.READY }
                }

                context.getSharedPreferences("app_update_download", Context.MODE_PRIVATE)
                    .edit()
                    .clear()
                    .commit()

                manager.installUpdate()
                val errorState = withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.ERROR }
                }
                assertEquals(AppUpdateError.VERIFY, errorState.error)
                assertNull(launchedFile.get())
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `onActivityStopped stops polling and onActivityResumed refreshes status`() = runBlocking {
        val payload = "valid-apk-bytes!".toByteArray()
        val digest = sha256Hex(payload)
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        val apkFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")
        val completed = AtomicBoolean(false)

        val backend = FakeDownloadBackend(
            onEnqueue = { 707L },
            statusProvider = {
                if (completed.get()) {
                    statusCursor(DownloadManager.STATUS_SUCCESSFUL, payload.size.toLong())
                } else {
                    statusCursor(DownloadManager.STATUS_RUNNING, 4L)
                }
            }
        )

        withReleaseServer(validReleaseJson(versionName = "1.3.0", versionCode = 42L, size = payload.size.toLong(), sha256 = digest)) { url ->
            val manager = AppUpdateManager(
                context = context,
                latestReleaseUrl = url,
                installedVersion = InstalledVersion("1.0.0", 1L),
                pollIntervalMs = 5_000L,
                downloadBackendOverride = backend,
                installedInfoOverride = { fakePackageInfo(context.packageName, 1L) },
                archiveInfoOverride = { fakePackageInfo(context.packageName, 42L) },
                canInstallPackagesOverride = { true },
                launchInstallerOverride = {},
            )
            try {
                manager.checkForUpdate()
                withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.AVAILABLE }
                }
                manager.startDownload()
                withTimeout(5_000L) {
                    while (!manager.isPollingActive()) {
                        delay(10L)
                    }
                }

                manager.onActivityStopped()
                assertFalse(manager.isPollingActive())

                apkFile.writeBytes(payload)
                completed.set(true)
                manager.onActivityResumed()
                val readyState = withTimeout(5_000L) {
                    manager.state.first { it.phase == AppUpdatePhase.READY }
                }
                assertNotNull(readyState.release)
                assertFalse(manager.isPollingActive())
            } finally {
                manager.onActivityStopped()
            }
        }
    }

    @Test
    fun `checkForUpdate preserves verified READY download when offline`() = runBlocking {
        val payload = "valid-apk-bytes!".toByteArray()
        val digest = sha256Hex(payload)
        val updatesDir = File(requireNotNull(context.getExternalFilesDir(null)), "updates")
        updatesDir.mkdirs()
        val apkFile = File(updatesDir, "aftertaste-v1.3.0-42.apk")
        apkFile.writeBytes(payload)

        context.getSharedPreferences("app_update_download", Context.MODE_PRIVATE)
            .edit()
            .putLong("download_id", 808L)
            .putString("version_name", "1.3.0")
            .putLong("version_code", 42L)
            .putString("asset_name", "aftertaste-v1.3.0-42.apk")
            .putString("download_url", "https://github.com/skychaze/Aftertaste/releases/download/v1.3.0/aftertaste-v1.3.0-42.apk")
            .putLong("size_bytes", payload.size.toLong())
            .putString("sha256", digest)
            .putString("file_name", "aftertaste-v1.3.0-42.apk")
            .commit()

        val backend = FakeDownloadBackend(
            statusProvider = { statusCursor(DownloadManager.STATUS_SUCCESSFUL, payload.size.toLong()) }
        )

        val manager = AppUpdateManager(
            context = context,
            latestReleaseUrl = "http://127.0.0.1:1/unreachable",
            installedVersion = InstalledVersion("1.0.0", 1L),
            downloadBackendOverride = backend,
            installedInfoOverride = { fakePackageInfo(context.packageName, 1L) },
            archiveInfoOverride = { fakePackageInfo(context.packageName, 42L) },
        )

        manager.onAppStart()
        manager.checkForUpdate()

        val readyState = withTimeout(5_000L) {
            manager.state.first { it.phase == AppUpdatePhase.READY }
        }
        assertEquals("1.3.0", readyState.release?.versionName)
        assertNull(readyState.error)
    }

    @Test
    fun `signersMatch handles single signer, multi-signer, and v3 key rotation safely`() {
        val key1 = SignerInfo(currentDigests = setOf("k1"), historyDigests = setOf("k1"))
        val key1Copy = SignerInfo(currentDigests = setOf("k1"), historyDigests = setOf("k1"))
        val rotatedToKey2 = SignerInfo(currentDigests = setOf("k2"), historyDigests = setOf("k1", "k2"))
        val key2Only = SignerInfo(currentDigests = setOf("k2"), historyDigests = setOf("k2"))
        val attacker = SignerInfo(currentDigests = setOf("evil"), historyDigests = setOf("evil"))
        val multi = SignerInfo(currentDigests = setOf("k1", "k2"), hasMultipleSigners = true)

        assertTrue(AppUpdateManager.signersMatch(key1, key1Copy))
        assertTrue(AppUpdateManager.signersMatch(key1, rotatedToKey2))
        assertFalse(AppUpdateManager.signersMatch(key2Only, key1))
        assertFalse(AppUpdateManager.signersMatch(key1, attacker))
        assertFalse(AppUpdateManager.signersMatch(multi, key1))
        assertTrue(AppUpdateManager.signersMatch(multi, multi))
        assertFalse(AppUpdateManager.signersMatch(SignerInfo(emptySet()), key1))
    }

    private class FakeDownloadBackend(
        private val onEnqueue: (DownloadManager.Request) -> Long = { 1L },
        private val statusProvider: (Long) -> Cursor? = { null },
    ) : UpdateDownloadBackend {
        @Volatile
        var enqueuedCount: Int = 0
            private set

        val removedIds = CopyOnWriteArrayList<Long>()

        override fun enqueue(request: DownloadManager.Request): Long {
            val id = onEnqueue(request)
            enqueuedCount++
            return id
        }

        override fun query(id: Long): Cursor? = statusProvider(id)

        override fun remove(id: Long): Int {
            removedIds.add(id)
            return 1
        }
    }

    private fun statusCursor(status: Int, bytesDownloaded: Long): Cursor =
        MatrixCursor(
            arrayOf(
                DownloadManager.COLUMN_STATUS,
                DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR,
            )
        ).apply {
            addRow(arrayOf<Any>(status, bytesDownloaded))
        }

    @Suppress("DEPRECATION")
    private fun fakePackageInfo(
        packageName: String,
        versionCode: Long,
        signatureBytes: ByteArray = byteArrayOf(1, 2, 3, 4),
    ): PackageInfo = PackageInfo().apply {
        this.packageName = packageName
        this.longVersionCode = versionCode
        this.signatures = arrayOf(Signature(signatureBytes))
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(Locale.ROOT, it) }

    private fun validReleaseJson(
        versionName: String,
        versionCode: Long,
        size: Long,
        sha256: String?,
    ): String {
        val digestField = sha256?.let { "\"sha256:$it\"" } ?: "null"
        return """
            {
              "tag_name": "v$versionName",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "aftertaste-v$versionName-$versionCode.apk",
                  "size": $size,
                  "digest": $digestField,
                  "browser_download_url": "https://github.com/skychaze/Aftertaste/releases/download/v$versionName/aftertaste-v$versionName-$versionCode.apk"
                }
              ]
            }
        """.trimIndent()
    }

    private suspend fun withReleaseServer(body: String, block: suspend (String) -> Unit) {
        ServerSocket(0).use { server ->
            server.soTimeout = 5_000
            val responder = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        socket.getOutputStream().write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: ${body.toByteArray().size}\r\n" +
                                "Connection: close\r\n\r\n$body").toByteArray()
                        )
                    }
                }
            }
            try {
                block("http://127.0.0.1:${server.localPort}/latest")
            } finally {
                responder.join(1_000L)
            }
        }
    }
}
