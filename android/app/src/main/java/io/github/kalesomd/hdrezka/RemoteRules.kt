package io.github.kalesomd.hdrezka

import android.content.Context
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Удалённый rules.json (этап 6): скачивается по HTTPS, проверяется схема и
 * (если задан) SHA-256, кладётся в internal storage. Применяется при
 * следующем запуске; при ошибке остаётся встроенная или прошлая копия.
 */
class RemoteRules(context: Context) {

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, FILE_NAME)
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadCached(expectedSha256: String): Rules? {
        if (!file.exists()) return null
        if (!isSha256(expectedSha256)) return null
        return runCatching {
            val text = file.readText()
            if (RulesIntegrity.canonicalSha256(text) != expectedSha256.lowercase()) {
                Log.w(TAG, "Cached rules SHA-256 mismatch")
                return null
            }
            Rules.parse(text)
        }
            .onFailure { Log.w(TAG, "Cached rules are invalid") }
            .getOrNull()
    }

    fun cachedAt(): Long = if (file.exists()) file.lastModified() else 0L

    fun fetchAsync(url: String, sha256: String) {
        if (!url.startsWith("https://")) return
        if (!isSha256(sha256)) {
            Log.w(TAG, "Remote rules disabled: missing SHA-256 pin")
            return
        }
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_FETCH, 0L) < MIN_INTERVAL_MS) return

        Thread {
            runCatching { download(url, sha256) }
                .onSuccess { text ->
                    val temp = File(appContext.filesDir, "$FILE_NAME.tmp")
                    temp.writeText(text)
                    if (file.exists()) file.delete()
                    if (temp.renameTo(file)) {
                        prefs.edit().putLong(KEY_LAST_FETCH, System.currentTimeMillis()).apply()
                        Log.d(TAG, "Remote rules updated")
                    }
                }
                .onFailure { Log.w(TAG, "Remote rules update failed: ${it.message}") }
        }.apply { isDaemon = true }.start()
    }

    private fun download(url: String, sha256: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) error("HTTP $code")
            val bytes = connection.inputStream.use { readLimited(it, MAX_BYTES) }
            val text = String(bytes, Charsets.UTF_8)
            val actual = RulesIntegrity.canonicalSha256(text)
            if (actual != sha256.lowercase()) {
                error("SHA-256 mismatch")
            }
            Rules.parse(text)
            return text
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) error("Rules are too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun isSha256(value: String): Boolean =
        value.matches(Regex("[0-9a-fA-F]{64}"))

    private companion object {
        const val TAG = "RemoteRules"
        const val FILE_NAME = "rules_remote.json"
        const val PREFS = "remote_rules"
        const val KEY_LAST_FETCH = "last_fetch"
        const val MAX_BYTES = 256 * 1024
        const val MIN_INTERVAL_MS = 12 * 60 * 60 * 1000L
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
    }
}
