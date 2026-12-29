package com.example.update

import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import java.util.zip.ZipInputStream
import org.json.JSONObject

/** Signed descriptor for an over-the-air Midnight WebView UI bundle. */
data class UiOtaManifest(
    val schemaVersion: Int,
    val uiVersion: Int,
    val minNativeVersionCode: Long,
    val sourceVersionCode: Long,
    val bridgeVersion: Int,
    val bundleSha256: String,
    val bundleSizeBytes: Long,
    val bundleUrl: String,
    val publishedAt: String?,
    val notes: String?,
    val signature: String,
)

/**
 * Parses, cryptographically verifies (ECDSA P-256 / SHA256withECDSA), and safely
 * unpacks over-the-air UI bundles for MidnightScreen.
 */
object UiOtaVerifier {
    const val SCHEMA_VERSION = 1
    const val MAX_BUNDLE_SIZE_BYTES = 25L * 1024L * 1024L
    const val MAX_EXTRACTED_BYTES = 35L * 1024L * 1024L
    const val MAX_ZIP_ENTRIES = 200

    /**
     * Pinned SPKI DER ECDSA P-256 public key corresponding to GitHub Actions secret
     * `UI_OTA_PRIVATE_KEY_PEM`. Only bundles signed by that key are accepted.
     */
    const val DEFAULT_PUBLIC_KEY_SPKI_B64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEAS+fo3c6eLjMLG4hNjOYXs6IrYJGKZYFZXHAUdDZ7S6Y/9gQsOzByjGPaYz80O17z/v2HohU71BYLjxr+KLSZw=="

    val REQUIRED_CORE_FILES = listOf(
        "midnight/index.html",
        "midnight/main.js",
        "midnight/glass.js",
        "midnight/style.css",
    )

    private val allowedExactPaths = setOf(
        "midnight/index.html",
        "midnight/main.js",
        "midnight/glass.js",
        "midnight/style.css",
        "aftertaste/scenes.json",
    )
    private val allowedScenePattern = Regex("^aftertaste/scenes/[a-z0-9_]+\\.webp$")
    private val sha256Pattern = Regex("^[0-9a-f]{64}$")
    private val trustedDownloadHosts = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun parseManifest(payload: String): UiOtaManifest? = runCatching {
        val json = JSONObject(payload)
        val schemaVersion = json.optInt("schemaVersion", -1)
        val uiVersion = json.optInt("uiVersion", -1)
        val minNativeVersionCode = json.optLong("minNativeVersionCode", -1L)
        val sourceVersionCode = json.optLong("sourceVersionCode", -1L)
        val bridgeVersion = json.optInt("bridgeVersion", -1)
        val bundleSha256 = json.optString("bundleSha256", "").trim().lowercase(Locale.ROOT)
        val bundleSizeBytes = json.optLong("bundleSizeBytes", -1L)
        val bundleUrl = json.optString("bundleUrl", "").trim()
        val signature = json.optString("signature", "").trim()
        if (schemaVersion != SCHEMA_VERSION ||
            uiVersion <= 0 ||
            minNativeVersionCode <= 0L ||
            sourceVersionCode < minNativeVersionCode ||
            bridgeVersion <= 0 ||
            !sha256Pattern.matches(bundleSha256) ||
            bundleSizeBytes !in 1L..MAX_BUNDLE_SIZE_BYTES ||
            bundleUrl.isEmpty() ||
            signature.isEmpty()
        ) {
            return null
        }
        val publishedAt = json.optString("publishedAt", "").trim().takeIf(String::isNotEmpty)
        val notes = json.optString("notes", "").trim().take(240).takeIf(String::isNotEmpty)
        UiOtaManifest(
            schemaVersion = schemaVersion,
            uiVersion = uiVersion,
            minNativeVersionCode = minNativeVersionCode,
            sourceVersionCode = sourceVersionCode,
            bridgeVersion = bridgeVersion,
            bundleSha256 = bundleSha256,
            bundleSizeBytes = bundleSizeBytes,
            bundleUrl = bundleUrl,
            publishedAt = publishedAt,
            notes = notes,
            signature = signature,
        )
    }.getOrNull()

    /** Deterministic canonical text signed by CI and verified on-device. */
    fun canonicalPayload(manifest: UiOtaManifest): String = buildString {
        append("aftertaste-ui-ota-v1\n")
        append("uiVersion=").append(manifest.uiVersion).append('\n')
        append("minNativeVersionCode=").append(manifest.minNativeVersionCode).append('\n')
        append("sourceVersionCode=").append(manifest.sourceVersionCode).append('\n')
        append("bridgeVersion=").append(manifest.bridgeVersion).append('\n')
        append("bundleSha256=").append(manifest.bundleSha256).append('\n')
        append("bundleSizeBytes=").append(manifest.bundleSizeBytes).append('\n')
        append("bundleUrl=").append(manifest.bundleUrl)
    }

    /** Verifies the manifest's DER-encoded SHA256withECDSA signature against the pinned P-256 key. */
    fun verifySignature(
        manifest: UiOtaManifest,
        publicKeySpkiB64: String = DEFAULT_PUBLIC_KEY_SPKI_B64,
    ): Boolean = runCatching {
        val publicKeyBytes = Base64.decode(publicKeySpkiB64, Base64.DEFAULT)
        val signatureBytes = Base64.decode(manifest.signature, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKeyBytes))
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKey)
        verifier.update(canonicalPayload(manifest).toByteArray(Charsets.UTF_8))
        verifier.verify(signatureBytes)
    }.getOrDefault(false)

    /**
     * A bundle applies to this APK only when the bridge matches, the APK meets the
     * minimum native version, and the APK is not already newer than the commit
     * version that produced the OTA bundle.
     */
    fun isCompatible(
        manifest: UiOtaManifest,
        installedVersionCode: Long,
        bridgeVersion: Int,
    ): Boolean =
        manifest.schemaVersion == SCHEMA_VERSION &&
            manifest.uiVersion > 0 &&
            manifest.bridgeVersion == bridgeVersion &&
            installedVersionCode >= manifest.minNativeVersionCode &&
            installedVersionCode <= manifest.sourceVersionCode &&
            manifest.bundleSizeBytes in 1L..MAX_BUNDLE_SIZE_BYTES &&
            sha256Pattern.matches(manifest.bundleSha256)

    fun isTrustedBundleUrl(url: String, allowLoopbackForTest: Boolean = false): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (allowLoopbackForTest && (scheme == "http" || scheme == "https") &&
            (host == "127.0.0.1" || host == "localhost")
        ) {
            return true
        }
        return scheme == "https" && host in trustedDownloadHosts
    }

    fun isAllowedBundlePath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith('/') || path.contains('\\') || path.contains("..")) {
            return false
        }
        return path in allowedExactPaths || allowedScenePattern.matches(path)
    }

    fun hasRequiredCoreFiles(dir: File): Boolean =
        REQUIRED_CORE_FILES.all { rel ->
            val file = File(dir, rel)
            file.isFile && file.length() > 0L
        }

    /**
     * Safely extracts a verified zip archive into [targetDir], enforcing strict
     * path allowlists, Zip-Slip protection, entry count, and uncompressed byte limits.
     */
    fun extractVerifiedZip(zipFile: File, targetDir: File): Boolean {
        if (targetDir.exists()) targetDir.deleteRecursively()
        if (!targetDir.mkdirs()) return false
        val canonicalRoot = runCatching { targetDir.canonicalFile }.getOrNull() ?: return false
        var entries = 0
        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)
        val ok = runCatching {
            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entries++
                    if (entries > MAX_ZIP_ENTRIES) return@runCatching false
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val name = entry.name
                    if (!isAllowedBundlePath(name)) return@runCatching false
                    val outFile = File(canonicalRoot, name).canonicalFile
                    if (!outFile.path.startsWith(canonicalRoot.path + File.separator)) {
                        return@runCatching false
                    }
                    val parent = outFile.parentFile ?: return@runCatching false
                    if (!parent.exists() && !parent.mkdirs()) return@runCatching false
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read < 0) break
                            totalBytes += read
                            if (totalBytes > MAX_EXTRACTED_BYTES) return@runCatching false
                            fos.write(buffer, 0, read)
                        }
                    }
                    zis.closeEntry()
                }
            }
            hasRequiredCoreFiles(canonicalRoot)
        }.getOrDefault(false)
        if (!ok) {
            targetDir.deleteRecursively()
        }
        return ok
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }
}
