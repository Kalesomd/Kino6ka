package io.github.kalesomd.hdrezka

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val version: String,
    val tag: String,
    val apkUrl: String,
    val shaUrl: String,
    val size: Long,
)

sealed class UpdateResult {
    data class Available(val info: UpdateInfo) : UpdateResult()
    data object UpToDate : UpdateResult()
    data object Skipped : UpdateResult()
    data class Error(val message: String) : UpdateResult()
}

/**
 * Проверка релизов на GitHub и загрузка APK (FR-5).
 * Репозиторий публичный, токен не нужен; проверка не чаще раза в 6 часов.
 */
class Updater(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    fun checkAsync(force: Boolean, callback: (UpdateResult) -> Unit) {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS) {
            callback(UpdateResult.Skipped)
            return
        }

        Thread {
            val result = try {
                val info = fetchLatest()
                when {
                    info == null -> UpdateResult.UpToDate
                    !isNewer(info.version, BuildConfig.VERSION_NAME) -> UpdateResult.UpToDate
                    !force && prefs.getString(KEY_SKIPPED, null) == info.tag -> UpdateResult.Skipped
                    else -> UpdateResult.Available(info)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed", e)
                UpdateResult.Error(e.message ?: "check failed")
            }
            main.post { callback(result) }
        }.apply { isDaemon = true }.start()
    }

    fun skip(tag: String) {
        prefs.edit().putString(KEY_SKIPPED, tag).apply()
    }

    fun downloadAsync(
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
        callback: (Result<File>) -> Unit,
    ) {
        Thread {
            val result = runCatching { download(info) { percent -> main.post { onProgress(percent) } } }
            main.post { callback(result) }
        }.apply { isDaemon = true }.start()
    }

    fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun openInstallSettings(activity: android.app.Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        )
        activity.startActivity(intent)
    }

    fun install(activity: android.app.Activity, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.updates",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(intent)
    }

    private fun fetchLatest(): UpdateInfo? {
        val url = URL(
            "https://api.github.com/repos/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}/releases/latest",
        )
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "HDrezkaTV/${BuildConfig.VERSION_NAME}")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) error("GitHub API HTTP $code")
            val text = connection.inputStream.use { readLimited(it, MAX_JSON_BYTES) }
                .toString(Charsets.UTF_8)
            val root = JSONObject(text)
            prefs.edit().putLong(KEY_LAST_CHECK, System.currentTimeMillis()).apply()

            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null
            val tag = root.optString("tag_name")
            val version = tag.removePrefix("v")
            if (!isSemver(version)) return null

            val assets = root.optJSONArray("assets") ?: return null
            var apk: JSONObject? = null
            var sha: JSONObject? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                when (asset.optString("name")) {
                    APK_ASSET -> apk = asset
                    SHA_ASSET -> sha = asset
                }
            }
            val apkAsset = apk ?: return null
            val shaAsset = sha ?: return null
            val apkUrl = apkAsset.optString("browser_download_url")
            val shaUrl = shaAsset.optString("browser_download_url")
            if (!isGithubUrl(apkUrl) || !isGithubUrl(shaUrl)) return null

            return UpdateInfo(
                version = version,
                tag = tag,
                apkUrl = apkUrl,
                shaUrl = shaUrl,
                size = apkAsset.optLong("size", 0L),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun download(info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        val apk = File(dir, APK_ASSET)
        val temp = File(dir, "$APK_ASSET.tmp")
        if (temp.exists()) temp.delete()

        val expectedSha = downloadText(info.shaUrl, MAX_SHA_BYTES).trim()
            .substringBefore(' ')
            .lowercase()
        if (!expectedSha.matches(Regex("[0-9a-f]{64}"))) error("Bad SHA-256 file")

        val total = info.size.coerceAtLeast(0L)
        var lastPercent = -1
        downloadFile(info.apkUrl, temp, MAX_APK_BYTES) { read, contentLength ->
            val length = if (contentLength > 0) contentLength else total
            val percent = if (length > 0) ((read * 100) / length).toInt() else 0
            if (percent != lastPercent) {
                lastPercent = percent
                onProgress(percent.coerceIn(0, 100))
            }
        }

        val actualSha = sha256Hex(temp)
        if (actualSha != expectedSha) {
            temp.delete()
            error("SHA-256 mismatch")
        }

        verifyApk(temp)
        if (apk.exists()) apk.delete()
        if (!temp.renameTo(apk)) error("Cannot save APK")
        return apk
    }

    private fun verifyApk(file: File) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: error("Cannot read APK")
        if (archive.packageName != context.packageName) error("Package mismatch")

        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archive.versionCode.toLong()
        }
        if (archiveCode <= BuildConfig.VERSION_CODE) error("Not newer")

        val installed = pm.getPackageInfo(context.packageName, flags)
        val installedCerts = certHashes(installed)
        val archiveCerts = certHashes(archive)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty()) error("No signatures")
        if (!archiveCerts.containsAll(installedCerts)) error("Signature mismatch")
    }

    private fun certHashes(packageInfo: android.content.pm.PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures.orEmpty()
        }
        return signatures.mapNotNull { signature ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            }.getOrNull()
        }.toSet()
    }

    private fun downloadText(url: String, maxBytes: Int): String {
        val connection = open(url)
        return try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { readLimited(it, maxBytes) }.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadFile(
        url: String,
        target: File,
        maxBytes: Long,
        onProgress: (Long, Long) -> Unit,
    ) {
        val connection = open(url)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("HTTP ${connection.responseCode}")
            }
            val length = connection.contentLengthLong
            if (length > maxBytes) error("APK is too large")
            var total = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) error("APK is too large")
                        output.write(buffer, 0, read)
                        onProgress(total, length)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        if (!isGithubUrl(url)) error("Unexpected URL")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "HDrezkaTV/${BuildConfig.VERSION_NAME}")
        return connection
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("Response is too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun isGithubUrl(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        return uri.scheme == "https" &&
            (uri.host == "github.com" || uri.host == "objects.githubusercontent.com")
    }

    private fun isSemver(version: String): Boolean =
        Regex("^\\d+(\\.\\d+){0,2}$").matches(version)

    private fun isNewer(remote: String, current: String): Boolean {
        val remoteParts = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val currentParts = current.split('.').map { it.toIntOrNull() ?: 0 }
        val size = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until size) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private companion object {
        const val TAG = "Updater"
        const val PREFS = "updater"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_SKIPPED = "skipped_version"
        const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_JSON_BYTES = 1024 * 1024
        const val MAX_SHA_BYTES = 2 * 1024
        const val MAX_APK_BYTES = 100L * 1024 * 1024
        const val APK_ASSET = "app-release.apk"
        const val SHA_ASSET = "app-release.apk.sha256"
        const val UPDATE_DIR = "updates"
    }
}
