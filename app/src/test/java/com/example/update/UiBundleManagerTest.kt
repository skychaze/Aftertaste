package com.example.update

import android.app.Application
import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
class UiBundleManagerTest {

    private lateinit var context: Context
    private lateinit var keyPair: KeyPair
    private lateinit var publicKeyB64: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("ui_ota_bundles", Context.MODE_PRIVATE).edit().clear().commit()
        File(context.filesDir, "ui_bundles").deleteRecursively()
        keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        publicKeyB64 = Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)
    }

    @Test
    fun `manifest signature verification accepts valid payload and rejects any tampering`() {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>v1</html>",
                "midnight/main.js" to "console.log('v1');",
                "midnight/glass.js" to "const icons = {};",
                "midnight/style.css" to "body{}",
            )
        )
        val manifestJson = signedManifestJson(
            uiVersion = 1,
            minNative = 1003005L,
            sourceNative = 1003005L,
            bridgeVersion = 1,
            bundleBytes = zipBytes,
            bundleUrl = "https://github.com/skychaze/Aftertaste/releases/download/ota-ui/aftertaste-ui-v1.zip",
        )
        val parsed = requireNotNull(UiOtaVerifier.parseManifest(manifestJson))
        assertTrue(UiOtaVerifier.verifySignature(parsed, publicKeyB64))

        // Tampering any signed field invalidates the ECDSA signature.
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(uiVersion = 2), publicKeyB64))
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(minNativeVersionCode = 1L), publicKeyB64))
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(sourceVersionCode = 9999999L), publicKeyB64))
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(bridgeVersion = 2), publicKeyB64))
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(bundleSizeBytes = parsed.bundleSizeBytes + 1), publicKeyB64))
        assertFalse(UiOtaVerifier.verifySignature(parsed.copy(bundleUrl = parsed.bundleUrl + "?x=1"), publicKeyB64))

        val otherKey = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val otherPubB64 = Base64.encodeToString(otherKey.public.encoded, Base64.NO_WRAP)
        assertFalse(UiOtaVerifier.verifySignature(parsed, otherPubB64))
    }

    @Test
    fun `pinned default public key parses as valid EC key`() {
        val dummyManifest = UiOtaManifest(
            schemaVersion = 1,
            uiVersion = 1,
            minNativeVersionCode = 1003005L,
            sourceVersionCode = 1003005L,
            bridgeVersion = 1,
            bundleSha256 = "0".repeat(64),
            bundleSizeBytes = 100L,
            bundleUrl = "https://github.com/skychaze/Aftertaste/releases/download/ota-ui/aftertaste-ui-v1.zip",
            publishedAt = null,
            notes = null,
            signature = Base64.encodeToString(byteArrayOf(1, 2, 3), Base64.NO_WRAP),
        )
        // Verifies key decodes without crashing and properly rejects invalid signature.
        assertFalse(UiOtaVerifier.verifySignature(dummyManifest))
    }

    @Test
    fun `extractVerifiedZip rejects zip slip, disallowed paths, and missing core files`() {
        val outDir = File(context.cacheDir, "zip-extract-test")
        try {
            val zipSlip = File(context.cacheDir, "slip.zip").apply {
                writeBytes(createZip(mapOf("../evil.js" to "alert(1)")))
            }
            assertFalse(UiOtaVerifier.extractVerifiedZip(zipSlip, outDir))
            assertFalse(outDir.exists())

            val disallowed = File(context.cacheDir, "disallowed.zip").apply {
                writeBytes(
                    createZip(
                        mapOf(
                            "midnight/index.html" to "<html/>",
                            "midnight/main.js" to "1",
                            "midnight/glass.js" to "1",
                            "midnight/style.css" to "1",
                            "midnight/extra.sh" to "rm -rf /",
                        )
                    )
                )
            }
            assertFalse(UiOtaVerifier.extractVerifiedZip(disallowed, outDir))

            val missingCore = File(context.cacheDir, "missing.zip").apply {
                writeBytes(
                    createZip(
                        mapOf(
                            "midnight/index.html" to "<html/>",
                            "midnight/main.js" to "1",
                            "midnight/glass.js" to "1",
                        )
                    )
                )
            }
            assertFalse(UiOtaVerifier.extractVerifiedZip(missingCore, outDir))

            val valid = File(context.cacheDir, "valid.zip").apply {
                writeBytes(
                    createZip(
                        mapOf(
                            "midnight/index.html" to "<html>ok</html>",
                            "midnight/main.js" to "console.log('ok')",
                            "midnight/glass.js" to "const icons={}",
                            "midnight/style.css" to "body{}",
                            "aftertaste/scenes.json" to "[]",
                            "aftertaste/scenes/custom_scene.webp" to "webpdata",
                        )
                    )
                )
            }
            assertTrue(UiOtaVerifier.extractVerifiedZip(valid, outDir))
            assertEquals("<html>ok</html>", File(outDir, "midnight/index.html").readText())
            assertEquals("webpdata", File(outDir, "aftertaste/scenes/custom_scene.webp").readText())
        } finally {
            outDir.deleteRecursively()
        }
    }

    @Test
    fun `background check stages verified bundle and next launch activates it with scene fallback`() = runBlocking {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>ota-v2</html>",
                "midnight/main.js" to "// ota-v2 main.js",
                "midnight/glass.js" to "// ota-v2 glass.js",
                "midnight/style.css" to "/* ota-v2 */",
            )
        )
        withOtaServer(
            manifestProvider = { baseUrl ->
                signedManifestJson(
                    uiVersion = 2,
                    minNative = 1003005L,
                    sourceNative = 1003005L,
                    bridgeVersion = UiBundleManager.NATIVE_BRIDGE_VERSION,
                    bundleBytes = zipBytes,
                    bundleUrl = "$baseUrl/aftertaste-ui-v2.zip",
                )
            },
            bundleBytes = zipBytes,
        ) { manifestUrl ->
            val firstSession = UiBundleManager(
                context = context,
                manifestUrl = manifestUrl,
                installedVersionCode = 1003005L,
                publicKeySpkiB64 = publicKeyB64,
                allowLoopbackForTest = true,
            )
            assertNull(firstSession.prepareForLaunch())
            val originalMain = firstSession.openAsset("midnight/main.js").bufferedReader().use { it.readText() }
            assertFalse(originalMain.contains("ota-v2"))

            firstSession.checkInBackground(force = true, now = 1_000L).join()
            // Still serves built-in assets during the current session; staged for next launch.
            assertEquals(2, firstSession.state.value.stagedUiVersion)
            assertNull(firstSession.state.value.activeUiVersion)
            assertFalse(firstSession.openAsset("midnight/main.js").bufferedReader().use { it.readText() }.contains("ota-v2"))

            // Next launch activates the staged bundle automatically.
            val nextSession = UiBundleManager(
                context = context,
                manifestUrl = manifestUrl,
                installedVersionCode = 1003005L,
                publicKeySpkiB64 = publicKeyB64,
                allowLoopbackForTest = true,
            )
            assertNotNull(nextSession.prepareForLaunch())
            assertEquals(2, nextSession.state.value.activeUiVersion)
            assertTrue(nextSession.state.value.awaitingConfirmation)
            assertEquals(
                "// ota-v2 main.js",
                nextSession.openAsset("midnight/main.js").bufferedReader().use { it.readText() },
            )
            // Non-overridden scenes still fall back cleanly to APK assets.
            assertTrue(nextSession.openAsset("aftertaste/scenes.json").bufferedReader().use { it.readText() }.contains("neon_rain"))

            nextSession.confirmActiveBundleBooted()
            assertEquals("UI #2 applied", nextSession.feedback.value.text)
            assertFalse(nextSession.rollbackFailedBundle())
            assertFalse(nextSession.state.value.awaitingConfirmation)
        }
    }

    @Test
    fun `apk upgrade past sourceVersionCode automatically purges older OTA bundle`() = runBlocking {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>ota-v1</html>",
                "midnight/main.js" to "// ota-v1",
                "midnight/glass.js" to "// glass",
                "midnight/style.css" to "/* css */",
            )
        )
        withOtaServer(
            manifestProvider = { baseUrl ->
                signedManifestJson(
                    uiVersion = 1,
                    minNative = 1003005L,
                    sourceNative = 1003005L,
                    bridgeVersion = UiBundleManager.NATIVE_BRIDGE_VERSION,
                    bundleBytes = zipBytes,
                    bundleUrl = "$baseUrl/aftertaste-ui-v1.zip",
                )
            },
            bundleBytes = zipBytes,
        ) { manifestUrl ->
            val oldApk = UiBundleManager(
                context = context,
                manifestUrl = manifestUrl,
                installedVersionCode = 1003005L,
                publicKeySpkiB64 = publicKeyB64,
                allowLoopbackForTest = true,
            )
            oldApk.checkInBackground(force = true, now = 1_000L).join()
            assertNotNull(oldApk.prepareForLaunch())
            oldApk.confirmActiveBundleBooted()
            assertEquals(1, oldApk.state.value.activeUiVersion)

            // User upgrades to APK 1.3.6 (1003006), which already ships newer built-in UI.
            val upgradedApk = UiBundleManager(
                context = context,
                manifestUrl = manifestUrl,
                installedVersionCode = 1003006L,
                publicKeySpkiB64 = publicKeyB64,
                allowLoopbackForTest = true,
            )
            assertNull(upgradedApk.prepareForLaunch())
            assertNull(upgradedApk.state.value.activeUiVersion)
            assertFalse(upgradedApk.openAsset("midnight/main.js").bufferedReader().use { it.readText() }.contains("ota-v1"))

            // Re-checking the same old manifest does not re-stage it for the newer APK.
            upgradedApk.checkInBackground(force = true, now = 2_000L).join()
            assertNull(upgradedApk.state.value.stagedUiVersion)
        }
    }

    @Test
    fun `unconfirmed boot failures roll back and blocklist bad UI version`() = runBlocking {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>broken</html>",
                "midnight/main.js" to "throw new Error('boom')",
                "midnight/glass.js" to "// glass",
                "midnight/style.css" to "/* css */",
            )
        )
        withOtaServer(
            manifestProvider = { baseUrl ->
                signedManifestJson(
                    uiVersion = 3,
                    minNative = 1003005L,
                    sourceNative = 1003005L,
                    bridgeVersion = UiBundleManager.NATIVE_BRIDGE_VERSION,
                    bundleBytes = zipBytes,
                    bundleUrl = "$baseUrl/aftertaste-ui-v3.zip",
                )
            },
            bundleBytes = zipBytes,
        ) { manifestUrl ->
            val stager = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            stager.checkInBackground(force = true, now = 1_000L).join()
            assertEquals(3, stager.state.value.stagedUiVersion)

            // Launch 1: promotes v3 (attempt 1), crashes before confirmActiveBundleBooted().
            val launch1 = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            assertNotNull(launch1.prepareForLaunch())
            assertEquals(3, launch1.state.value.activeUiVersion)
            // Activity recreation inside the same process does not double-count attempts.
            assertNotNull(launch1.prepareForLaunch())

            // Launch 2: second unconfirmed cold boot (attempt 2).
            val launch2 = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            assertNotNull(launch2.prepareForLaunch())
            assertEquals(3, launch2.state.value.activeUiVersion)

            // Launch 3: exceeds MAX_UNCONFIRMED_BOOTS -> automatic rollback + blocklist.
            val launch3 = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            assertNull(launch3.prepareForLaunch())
            assertNull(launch3.state.value.activeUiVersion)

            // Checking again will not re-download the blocklisted v3.
            launch3.checkInBackground(force = true, now = 2_000L).join()
            assertNull(launch3.state.value.stagedUiVersion)
        }
    }

    @Test
    fun `explicit watchdog rollback reverts immediately and blocklists version`() = runBlocking {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>hung</html>",
                "midnight/main.js" to "// hung",
                "midnight/glass.js" to "// glass",
                "midnight/style.css" to "/* css */",
            )
        )
        withOtaServer(
            manifestProvider = { baseUrl ->
                signedManifestJson(
                    uiVersion = 4,
                    minNative = 1003005L,
                    sourceNative = 1003005L,
                    bridgeVersion = UiBundleManager.NATIVE_BRIDGE_VERSION,
                    bundleBytes = zipBytes,
                    bundleUrl = "$baseUrl/aftertaste-ui-v4.zip",
                )
            },
            bundleBytes = zipBytes,
        ) { manifestUrl ->
            val manager = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            manager.checkInBackground(force = true, now = 1_000L).join()
            manager.activateStaged()
            assertEquals(4, manager.state.value.activeUiVersion)
            manager.confirmActiveBundleBooted(null)
            assertTrue(manager.state.value.awaitingConfirmation)
            manager.confirmActiveBundleBooted(3)
            assertTrue(manager.state.value.awaitingConfirmation)

            assertFalse(manager.rollbackFailedBundle(3))
            assertTrue(manager.rollbackFailedBundle())
            assertTrue(manager.feedback.value.notifyUser)
            assertNull(manager.state.value.activeUiVersion)
            assertFalse(manager.openAsset("midnight/main.js").bufferedReader().use { it.readText() }.contains("// hung"))
            assertFalse(manager.rollbackFailedBundle())
        }
    }

    @Test
    fun `invalid signature and hash mismatch are rejected`() = runBlocking {
        val zipBytes = createZip(
            mapOf(
                "midnight/index.html" to "<html>v5</html>",
                "midnight/main.js" to "// v5",
                "midnight/glass.js" to "// glass",
                "midnight/style.css" to "/* css */",
            )
        )
        val corruptedZip = zipBytes.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0xFF).toByte() }
        withOtaServer(
            manifestProvider = { baseUrl ->
                signedManifestJson(
                    uiVersion = 5,
                    minNative = 1003005L,
                    sourceNative = 1003005L,
                    bridgeVersion = UiBundleManager.NATIVE_BRIDGE_VERSION,
                    bundleBytes = zipBytes,
                    bundleUrl = "$baseUrl/aftertaste-ui-v5.zip",
                )
            },
            bundleBytes = corruptedZip,
        ) { manifestUrl ->
            val manager = UiBundleManager(context, manifestUrl, 1003005L, publicKeySpkiB64 = publicKeyB64, allowLoopbackForTest = true)
            manager.checkInBackground(force = true, now = 1_000L).join()
            assertNull(manager.state.value.stagedUiVersion)
            assertTrue(manager.feedback.value.text.contains("failed"))
        }
    }

    private fun createZip(entries: Map<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun signedManifestJson(
        uiVersion: Int,
        minNative: Long,
        sourceNative: Long,
        bridgeVersion: Int,
        bundleBytes: ByteArray,
        bundleUrl: String,
    ): String {
        val sha256 = MessageDigest.getInstance("SHA-256")
            .digest(bundleBytes)
            .joinToString("") { "%02x".format(Locale.US, it) }
        val unsigned = UiOtaManifest(
            schemaVersion = 1,
            uiVersion = uiVersion,
            minNativeVersionCode = minNative,
            sourceVersionCode = sourceNative,
            bridgeVersion = bridgeVersion,
            bundleSha256 = sha256,
            bundleSizeBytes = bundleBytes.size.toLong(),
            bundleUrl = bundleUrl,
            publishedAt = "2026-12-30T00:00:00Z",
            notes = "Test OTA",
            signature = "placeholder",
        )
        val signer = Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(UiOtaVerifier.canonicalPayload(unsigned).toByteArray(Charsets.UTF_8))
        }
        val sigB64 = Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
        return JSONObject().apply {
            put("schemaVersion", 1)
            put("uiVersion", uiVersion)
            put("minNativeVersionCode", minNative)
            put("sourceVersionCode", sourceNative)
            put("bridgeVersion", bridgeVersion)
            put("bundleSha256", sha256)
            put("bundleSizeBytes", bundleBytes.size.toLong())
            put("bundleUrl", bundleUrl)
            put("publishedAt", "2026-12-30T00:00:00Z")
            put("notes", "Test OTA")
            put("signature", sigB64)
        }.toString()
    }

    private suspend fun withOtaServer(
        manifestProvider: (baseUrl: String) -> String,
        bundleBytes: ByteArray,
        block: suspend (manifestUrl: String) -> Unit,
    ) {
        ServerSocket(0).use { server ->
            server.soTimeout = 5_000
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val running = AtomicInteger(1)
            val serverThread = thread(isDaemon = true) {
                while (running.get() == 1) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    socket.use { s ->
                        val reader = s.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        while (!reader.readLine().isNullOrEmpty()) Unit
                        val path = requestLine.split(' ').getOrNull(1).orEmpty()
                        val (contentType, body) = if (path.endsWith(".zip")) {
                            "application/zip" to bundleBytes
                        } else {
                            "application/json" to manifestProvider(baseUrl).toByteArray(Charsets.UTF_8)
                        }
                        val header = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: $contentType\r\n" +
                            "Content-Length: ${body.size}\r\n" +
                            "ETag: \"test-etag\"\r\n" +
                            "Connection: close\r\n\r\n"
                        s.getOutputStream().write(header.toByteArray(Charsets.UTF_8))
                        s.getOutputStream().write(body)
                        s.getOutputStream().flush()
                    }
                }
            }
            try {
                block("$baseUrl/ui-manifest.json")
            } finally {
                running.set(0)
                runCatching { server.close() }
                serverThread.join(1_000L)
            }
        }
    }
}
