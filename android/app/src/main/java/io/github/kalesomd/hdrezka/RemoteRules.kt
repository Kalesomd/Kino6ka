package io.github.kalesomd.hdrezka

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

class RulesTooLargeException : IOException("Rules are too large")

data class RulesHttpRequest(
    val url: String,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val maxBytes: Int,
)

data class RulesHttpResponse(
    val statusCode: Int,
    val location: String? = null,
    val body: ByteArray? = null,
)

/** Транспорт загрузки пакета правил; в тестах подменяется локальным стендом. */
interface RulesTransport {
    fun execute(request: RulesHttpRequest): RulesHttpResponse
}

/**
 * Боевой HTTPS-транспорт: только HTTPS, без cookies/авторизации, без
 * автоматических редиректов (их проверяет RemoteRules), ограниченное чтение.
 */
class UrlConnectionRulesTransport(
    private val userAgent: String = "HDrezkaTV-rules/1",
) : RulesTransport {
    override fun execute(request: RulesHttpRequest): RulesHttpResponse {
        val url = try {
            URL(request.url)
        } catch (e: Exception) {
            throw IOException("Bad rules URL", e)
        }
        if (!url.protocol.equals("https", ignoreCase = true)) {
            throw IOException("Only HTTPS rules URL allowed")
        }
        if (!url.userInfo.isNullOrEmpty()) throw IOException("Userinfo is not allowed")
        val connection = url.openConnection() as? HttpsURLConnection
            ?: throw IOException("HTTPS connection expected")
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = request.connectTimeoutMs.coerceAtLeast(1)
        connection.readTimeout = request.readTimeoutMs.coerceAtLeast(1)
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", userAgent)
        try {
            val code = connection.responseCode
            val location = connection.getHeaderField("Location")
            var body: ByteArray? = null
            if (code == HttpsURLConnection.HTTP_OK) {
                val raw = connection.inputStream
                val encoding = connection.contentEncoding.orEmpty().lowercase()
                val stream: InputStream = if (encoding.contains("gzip")) {
                    GZIPInputStream(raw)
                } else {
                    raw
                }
                body = stream.use { readLimited(it, request.maxBytes) }
            }
            return RulesHttpResponse(code, location, body)
        } finally {
            runCatching { connection.disconnect() }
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
            if (total > maxBytes) throw RulesTooLargeException()
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}

sealed class RulesFetchResult {
    data class Updated(val version: Long) : RulesFetchResult()
    data class Skipped(val reason: String) : RulesFetchResult()
    data class Failed(val reason: String) : RulesFetchResult()
}

/**
 * Удалённый подписанный пакет правил (этап 6 + закрытие).
 *
 * Версии (единое правило):
 * floorBundled = max(bundledRulesVersion, RulesTrust.BUNDLED_RULES_VERSION).
 * - Пакет (кэш или новый) применяется только если version > floorBundled;
 *   версия, равная встроенной, встроенные правила не перекрывает.
 * - Кэш/новый пакет с version < installed_version (или < floorBundled) не
 *   применяется; исправный файл кэша при этом не удаляется.
 * - Новый пакет с version > installed_version принимается и активируется.
 * - При отсутствующем/повреждённом кэше допускается восстановление ровно той
 *   же версии installed_version, только если совпали сохранённые хеши пакета и
 *   правил (тогда же правило действует для повторного пакета той же версии:
 *   другое содержимое под той же версией отклоняется). Без сохранённых хешей
 *   same-version пакет считается неподтверждённым и отклоняется.
 * - Запись: temp+fsync, резервная копия прежнего файла, pending-метаданные,
 *   атомарный rename, затем активация installed_version/хешей/last_fetch.
 *   При сбое commit после rename файл откатывается к резервной копии (или
 *   удаляется, если прежнего кэша не было), pending очищается, операция
 *   возвращает meta_failed; следующее чтение видит прежнюю версию. При
 *   аварийном завершении в окне pending следующий startup откатывает
 *   неподтверждённую замену по резервной копии.
 */
class RemoteRules(
    context: Context,
    private val transport: RulesTransport = UrlConnectionRulesTransport(),
    private val verifier: RulesPackageVerifier = RulesPackageVerifier(),
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val runner: (Runnable) -> Unit = { runnable ->
        Thread(runnable).apply { isDaemon = true }.start()
    },
    storageDir: File? = null,
    private val bundledRulesVersion: Long = RulesTrust.BUNDLED_RULES_VERSION,
    private val commitEditor: (SharedPreferences.Editor) -> Boolean = { it.commit() },
    private val deleteTargetFile: (File) -> Boolean = { target -> target.delete() },
) {
    private val appContext = context.applicationContext
    private val dir = storageDir ?: appContext.filesDir
    private val file = File(dir, FILE_NAME)
    private val tempFile = File(dir, "$FILE_NAME.tmp")
    private val backupFile = File(dir, "$FILE_NAME.bak")
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val fetchInProgress = AtomicBoolean(false)
    private var cachedValid = false
    private var cachedLoadedAt = 0L
    private var cachedLoadedVersion = 0L

    init {
        runCatching { if (!dir.exists()) dir.mkdirs() }
    }

    private fun effectiveBundledVersion(): Long =
        maxOf(bundledRulesVersion, RulesTrust.BUNDLED_RULES_VERSION, 1L)

    fun loadCached(bundled: Rules): Rules? {
        cachedValid = false
        cachedLoadedAt = 0L
        cachedLoadedVersion = 0L
        if (!recoverPendingOnStartup()) return null
        cleanupTemp()
        if (!file.exists() || !file.isFile) return null
        if (file.length() > RulesTrust.MAX_PACKAGE_BYTES) {
            Log.w(TAG, "Cached rules package is too large")
            markCacheInvalid()
            return null
        }
        val rawBytes = runCatching { file.readBytes() }.getOrNull()
        if (rawBytes == null) {
            markCacheInvalid()
            return null
        }
        val packageHash = RulesPackageCrypto.sha256Hex(rawBytes)
        val text = rawBytes.toString(Charsets.UTF_8)
        if (!rawBytes.contentEquals(text.toByteArray(Charsets.UTF_8))) {
            Log.w(TAG, "Cached rules package is not valid UTF-8")
            markCacheInvalid()
            return null
        }
        return when (val result = verifier.verify(text, bundled)) {
            is RulesVerifyResult.Error -> {
                Log.w(TAG, "Cached rules rejected: ${result.reason}")
                markCacheInvalid()
                null
            }
            is RulesVerifyResult.Ok -> {
                val pkg = result.packageData
                val installed = prefs.getLong(KEY_INSTALLED_VERSION, 0L)
                val bundledFloor = effectiveBundledVersion()
                if (pkg.packageVersion <= bundledFloor) {
                    Log.w(TAG, "Cached rules are not newer than bundled version")
                    return null
                }
                if (installed > 0L && pkg.packageVersion < installed) {
                    Log.w(TAG, "Cached rules rollback detected")
                    return null
                }
                val storedRules = prefs.getString(KEY_INSTALLED_RULES_SHA256, null)
                val storedPackage = prefs.getString(KEY_INSTALLED_PACKAGE_SHA256, null)
                if (installed > 0L && pkg.packageVersion == installed &&
                    (storedRules != null || storedPackage != null)
                ) {
                    if (storedRules == null || storedPackage == null ||
                        storedRules != pkg.rulesSha256 || storedPackage != packageHash
                    ) {
                        Log.w(TAG, "Cached rules content differs from accepted version")
                        markCacheInvalid()
                        return null
                    }
                }
                cachedValid = true
                cachedLoadedAt = file.lastModified()
                cachedLoadedVersion = pkg.packageVersion
                val metaChanged = pkg.packageVersion != installed ||
                    storedRules != pkg.rulesSha256 ||
                    storedPackage != packageHash
                if (metaChanged) {
                    val editor = prefs.edit()
                        .putLong(KEY_INSTALLED_VERSION, pkg.packageVersion)
                        .putString(KEY_INSTALLED_RULES_SHA256, pkg.rulesSha256)
                        .putString(KEY_INSTALLED_PACKAGE_SHA256, packageHash)
                    if (!commitEditor(editor)) {
                        Log.w(TAG, "Rules metadata commit failed on cache load")
                    }
                }
                pkg.rules
            }
        }
    }

    fun cachedAt(): Long = if (cachedValid) cachedLoadedAt else 0L

    fun cachedVersion(): Long = if (cachedValid) cachedLoadedVersion else 0L

    fun fetchAsync(bundled: Rules, callback: ((RulesFetchResult) -> Unit)? = null) {
        val source = bundled.remoteRulesUrl
        if (!isAllowedSourceUrl(source)) {
            callback?.invoke(RulesFetchResult.Skipped("invalid_source"))
            return
        }
        val now = clock()
        val lastFetch = prefs.getLong(KEY_LAST_FETCH, 0L)
        if (lastFetch > 0L && now - lastFetch < MIN_INTERVAL_MS) {
            callback?.invoke(RulesFetchResult.Skipped("throttled"))
            return
        }
        if (!fetchInProgress.compareAndSet(false, true)) {
            callback?.invoke(RulesFetchResult.Skipped("in_progress"))
            return
        }
        runner(Runnable {
            val result = try {
                fetchCore(bundled)
            } catch (e: Exception) {
                Log.w(TAG, "Rules update failed: ${e.javaClass.simpleName}")
                RulesFetchResult.Failed("network")
            }
            fetchInProgress.set(false)
            callback?.invoke(result)
        })
    }

    private fun fetchCore(bundled: Rules): RulesFetchResult {
        if (!recoverPendingOnStartup()) return RulesFetchResult.Failed("recovery_failed")
        val source = bundled.remoteRulesUrl
        if (!isAllowedSourceUrl(source)) return RulesFetchResult.Skipped("invalid_source")
        val allowedHost = runCatching { URL(source).host.lowercase() }.getOrNull()
            ?: return RulesFetchResult.Skipped("invalid_source")

        var current = source
        var redirects = 0
        var packageText: String
        while (true) {
            val response = try {
                transport.execute(
                    RulesHttpRequest(
                        url = current,
                        connectTimeoutMs = RulesTrust.CONNECT_TIMEOUT_MS,
                        readTimeoutMs = RulesTrust.READ_TIMEOUT_MS,
                        maxBytes = RulesTrust.MAX_PACKAGE_BYTES,
                    ),
                )
            } catch (e: RulesTooLargeException) {
                return RulesFetchResult.Failed("too_large")
            } catch (e: IOException) {
                return RulesFetchResult.Failed("network")
            } catch (e: Exception) {
                return RulesFetchResult.Failed("network")
            }
            if (response.statusCode in 300..399) {
                if (redirects >= RulesTrust.MAX_REDIRECTS) {
                    return RulesFetchResult.Failed("too_many_redirects")
                }
                val location = response.location?.trim().orEmpty()
                if (location.isEmpty()) return RulesFetchResult.Failed("bad_redirect")
                val next = resolveAllowedRedirect(current, location, allowedHost)
                    ?: return RulesFetchResult.Failed("redirect_blocked")
                current = next
                redirects++
                continue
            }
            if (response.statusCode != 200) {
                return RulesFetchResult.Failed("http_${response.statusCode}")
            }
            val body = response.body ?: return RulesFetchResult.Failed("empty_body")
            if (body.size > RulesTrust.MAX_PACKAGE_BYTES) {
                return RulesFetchResult.Failed("too_large")
            }
            val text = decodeUtf8Strict(body) ?: return RulesFetchResult.Failed("bad_utf8")
            if (!body.contentEquals(text.toByteArray(Charsets.UTF_8))) {
                return RulesFetchResult.Failed("bad_utf8")
            }
            packageText = text
            break
        }

        val verified = when (val verify = verifier.verify(packageText, bundled)) {
            is RulesVerifyResult.Error -> return RulesFetchResult.Failed(verify.reason)
            is RulesVerifyResult.Ok -> verify.packageData
        }
        val packageBytes = packageText.toByteArray(Charsets.UTF_8)
        val packageHash = RulesPackageCrypto.sha256Hex(packageBytes)
        val installed = prefs.getLong(KEY_INSTALLED_VERSION, 0L)
        val bundledFloor = effectiveBundledVersion()
        if (verified.packageVersion < bundledFloor) {
            return RulesFetchResult.Failed("rollback_bundled")
        }
        if (verified.packageVersion == bundledFloor) {
            return RulesFetchResult.Failed("not_newer_bundled")
        }
        if (verified.packageVersion < installed) {
            return RulesFetchResult.Failed("rollback")
        }
        if (verified.packageVersion == installed) {
            if (cachedValid) return RulesFetchResult.Failed("not_newer")
            val storedRules = prefs.getString(KEY_INSTALLED_RULES_SHA256, null)
            val storedPackage = prefs.getString(KEY_INSTALLED_PACKAGE_SHA256, null)
            if (storedRules == null || storedPackage == null) {
                return RulesFetchResult.Failed("same_version_unverified")
            }
            if (storedRules != verified.rulesSha256 || storedPackage != packageHash) {
                return RulesFetchResult.Failed("same_version_mismatch")
            }
            // Та же версия и то же содержимое при целом кэше — не обновление;
            // восстановление пишется только если файл отсутствует/повреждён.
            val cacheIntact = runCatching {
                file.isFile && file.length() <= RulesTrust.MAX_PACKAGE_BYTES &&
                    RulesPackageCrypto.sha256Hex(file.readBytes()) == storedPackage
            }.getOrDefault(false)
            if (cacheIntact) return RulesFetchResult.Failed("not_newer")
        }
        return writeAndActivate(packageText, verified, packageHash)
    }

    private fun writeAndActivate(
        packageText: String,
        verified: VerifiedRulesPackage,
        packageHash: String,
    ): RulesFetchResult {
        val bytes = packageText.toByteArray(Charsets.UTF_8)
        if (bytes.size > RulesTrust.MAX_PACKAGE_BYTES) return RulesFetchResult.Failed("too_large")
        return try {
            cleanupTemp()
            FileOutputStream(tempFile).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (!backupExistingTarget()) {
                cleanupTemp()
                return RulesFetchResult.Failed("write_failed")
            }
            val pendingEditor = prefs.edit()
                .putLong(KEY_PENDING_VERSION, verified.packageVersion)
                .putString(KEY_PENDING_RULES_SHA256, verified.rulesSha256)
                .putString(KEY_PENDING_PACKAGE_SHA256, packageHash)
            if (!commitEditor(pendingEditor)) {
                cleanupTemp()
                cleanupBackup()
                return RulesFetchResult.Failed("meta_failed")
            }
            if (!tempFile.renameTo(file)) {
                cleanupTemp()
                cleanupBackup()
                clearPendingMetadata()
                return RulesFetchResult.Failed("write_failed")
            }
            val activation = prefs.edit()
                .putLong(KEY_INSTALLED_VERSION, verified.packageVersion)
                .putString(KEY_INSTALLED_RULES_SHA256, verified.rulesSha256)
                .putString(KEY_INSTALLED_PACKAGE_SHA256, packageHash)
                .putLong(KEY_LAST_FETCH, clock())
                .remove(KEY_PENDING_VERSION)
                .remove(KEY_PENDING_RULES_SHA256)
                .remove(KEY_PENDING_PACKAGE_SHA256)
            if (commitEditor(activation)) {
                cleanupBackup()
                return RulesFetchResult.Updated(verified.packageVersion)
            }
            // Сбой активации после замены файла: откатываем файл к прежней
            // копии, чтобы отказ операции и следующее чтение были согласованы.
            val restored = if (backupFile.isFile) {
                restoreBackupToTarget()
            } else {
                deleteUnconfirmedTarget()
            }
            if (restored) {
                cleanupTemp()
                cleanupBackup()
                clearPendingMetadata()
            } else {
                // Неподтверждённый файл остался: pending сохраняем, чтобы
                // следующее чтение не применило его и откат можно было повторить.
                Log.w(TAG, "Rules rollback failed; keeping pending metadata")
            }
            RulesFetchResult.Failed("meta_failed")
        } catch (e: Exception) {
            runCatching {
                recoverPendingOnStartup()
            }
            cleanupTemp()
            Log.w(TAG, "Rules cache write failed: ${e.javaClass.simpleName}")
            RulesFetchResult.Failed("write_failed")
        }
    }

    private fun backupExistingTarget(): Boolean {
        cleanupBackup()
        if (!file.exists() || !file.isFile) return true
        return try {
            FileInputStream(file).use { input ->
                FileOutputStream(backupFile).use { out ->
                    input.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
            true
        } catch (e: Exception) {
            cleanupBackup()
            false
        }
    }

    private fun restoreBackupToTarget(): Boolean {
        if (!backupFile.isFile) return false
        return try {
            cleanupTemp()
            FileInputStream(backupFile).use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
            if (!tempFile.renameTo(file)) {
                cleanupTemp()
                false
            } else {
                true
            }
        } catch (e: Exception) {
            cleanupTemp()
            false
        }
    }

    private fun clearPendingMetadata() {
        val editor = prefs.edit()
            .remove(KEY_PENDING_VERSION)
            .remove(KEY_PENDING_RULES_SHA256)
            .remove(KEY_PENDING_PACKAGE_SHA256)
        if (!commitEditor(editor)) {
            Log.w(TAG, "Rules pending metadata cleanup failed")
        }
    }

    private fun recoverPendingOnStartup(): Boolean {
        if (!prefs.contains(KEY_PENDING_PACKAGE_SHA256)) {
            cleanupBackup()
            return true
        }
        val pendingPackageHash = prefs.getString(KEY_PENDING_PACKAGE_SHA256, null)
        val targetExists = file.exists()
        val targetHash = runCatching {
            if (file.isFile) RulesPackageCrypto.sha256Hex(file.readBytes()) else null
        }.getOrNull()
        if (targetExists && targetHash == null) {
            Log.w(TAG, "Rules pending target is unreadable")
            return false
        }
        if (pendingPackageHash != null && targetHash == pendingPackageHash) {
            // Файл заменён, но активация метаданных не подтверждена: откат.
            if (backupFile.isFile) {
                if (!restoreBackupToTarget()) {
                    Log.w(TAG, "Rules rollback restore failed")
                    // Оставляем backup/pending для следующей попытки восстановления
                    // и не применяем неподтверждённую копию.
                    return false
                }
            } else {
                if (!deleteUnconfirmedTarget()) {
                    Log.w(TAG, "Rules rollback delete failed")
                    // Пока неподтверждённый файл существует, pending сохраняется:
                    // следующий запуск повторит восстановление.
                    return false
                }
            }
        }
        cleanupTemp()
        cleanupBackup()
        clearPendingMetadata()
        return true
    }

    /**
     * Удаляет неподтверждённый target и подтверждает фактическое отсутствие
     * файла. При false/исключении/оставшемся файле возвращает false.
     */
    private fun deleteUnconfirmedTarget(): Boolean {
        return try {
            if (!file.exists()) return true
            val deleted = deleteTargetFile(file)
            if (!deleted) {
                Log.w(TAG, "Rules unconfirmed target delete returned false")
                return false
            }
            if (file.exists()) {
                Log.w(TAG, "Rules unconfirmed target still exists after delete")
                return false
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Rules unconfirmed target delete failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun cleanupTemp() {
        runCatching { if (tempFile.exists() && tempFile.isFile) tempFile.delete() }
    }

    private fun cleanupBackup() {
        runCatching { if (backupFile.exists() && backupFile.isFile) backupFile.delete() }
    }

    private fun markCacheInvalid() {
        commitEditor(prefs.edit().remove(KEY_LAST_FETCH))
    }

    private fun isAllowedSourceUrl(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        return try {
            val parsed = URL(url)
            parsed.protocol.equals("https", ignoreCase = true) &&
                !parsed.host.isNullOrBlank() &&
                parsed.userInfo == null &&
                (parsed.port == -1 || parsed.port == 443)
        } catch (e: Exception) {
            false
        }
    }

    private fun resolveAllowedRedirect(base: String, location: String, allowedHost: String): String? {
        val next = try {
            URL(URL(base), location)
        } catch (e: Exception) {
            return null
        }
        if (!next.protocol.equals("https", ignoreCase = true)) return null
        if (!next.host.equals(allowedHost, ignoreCase = true)) return null
        if (!next.userInfo.isNullOrEmpty()) return null
        if (next.port != -1 && next.port != 443) return null
        return next.toString()
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val TAG = "RemoteRules"
        const val FILE_NAME = "rules_remote.json"
        const val PREFS = "remote_rules"
        const val KEY_LAST_FETCH = "last_fetch"
        const val KEY_INSTALLED_VERSION = "installed_version"
        const val KEY_INSTALLED_RULES_SHA256 = "installed_rules_sha256"
        const val KEY_INSTALLED_PACKAGE_SHA256 = "installed_package_sha256"
        const val KEY_PENDING_VERSION = "pending_version"
        const val KEY_PENDING_RULES_SHA256 = "pending_rules_sha256"
        const val KEY_PENDING_PACKAGE_SHA256 = "pending_package_sha256"
        const val MIN_INTERVAL_MS = 12 * 60 * 60 * 1000L
    }
}
