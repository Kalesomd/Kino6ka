package io.github.kalesomd.hdrezka

import java.net.URI

/**
 * Логика зеркал (FR-8): стартовый адрес, список запасных, «последнее рабочее»,
 * автоматическая смена только при стартовом отказе (максимум 2 попытки)
 * и только если пользователь не авторизован.
 */
class MirrorManager(
    private val startUrl: String,
    private val mirrors: List<String>,
    private val allowedHosts: List<String>,
    private val mirrorMode: () -> Int,
    private val lastMirror: () -> String?,
    private val saveLastMirror: (String) -> Unit,
) {
    private val triedHosts = mutableSetOf<String>()
    private var autoSwitches = 0

    var startupPending = false
        private set

    fun beginStartup() {
        startupPending = true
        triedHosts.clear()
        autoSwitches = 0
    }

    fun cancelStartup() {
        startupPending = false
    }

    fun initialUrl(): String {
        val last = lastMirror()
            ?.let { originOf(it) }
            ?.takeIf { isAllowedOrigin(it) }
        val url = join(last ?: originOf(startUrl), "/")
        rememberAttempt(url)
        return url
    }

    fun rememberAttempt(url: String) {
        hostOf(url)?.let { triedHosts.add(it) }
    }

    fun onSuccess(url: String) {
        if (!isAllowed(url)) return
        startupPending = false
        saveLastMirror(originOf(url))
    }

    /**
     * Возвращает следующий URL для автоматической смены зеркала или null,
     * если смена запрещена (режим «спрашивать», вход, лимит попыток).
     */
    fun autoSwitch(failedUrl: String, loggedIn: Boolean): String? {
        if (!startupPending || loggedIn) return null
        if (mirrorMode() != SettingsStore.MIRROR_AUTO_STARTUP) return null
        if (autoSwitches >= MAX_AUTO_SWITCHES) return null

        val next = candidateOrigins().firstOrNull { hostOf(it) !in triedHosts } ?: return null
        autoSwitches++
        rememberAttempt(next)
        return remap(failedUrl, next)
    }

    fun candidates(): List<String> = candidateOrigins()

    fun remap(url: String, origin: String): String {
        val source = runCatching { URI(url) }.getOrNull()
        val path = source?.path?.takeIf { it.isNotEmpty() } ?: "/"
        val query = source?.rawQuery.orEmpty()
        return origin.trimEnd('/') + path + if (query.isNotEmpty()) "?$query" else ""
    }

    fun join(origin: String, path: String): String =
        origin.trimEnd('/') + "/" + path.trimStart('/')

    fun isAllowed(url: String): Boolean {
        val host = hostOf(url) ?: return false
        return allowedHosts.any { it == host }
    }

    fun originOf(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return ""
        val scheme = uri.scheme ?: "https"
        val host = uri.host ?: return ""
        val port = uri.port
        return if (port > 0 && port != 443) "$scheme://$host:$port" else "$scheme://$host"
    }

    private fun candidateOrigins(): List<String> {
        val origins = ArrayList<String>()
        fun add(url: String?) {
            if (url.isNullOrEmpty()) return
            val origin = originOf(url)
            if (origin.isEmpty()) return
            if (origins.any { hostOf(it) == hostOf(origin) }) return
            origins.add(origin)
        }
        add(startUrl)
        mirrors.forEach(::add)
        add(lastMirror())
        return origins.filter { isAllowedOrigin(it) }
    }

    private fun isAllowedOrigin(origin: String): Boolean {
        val host = hostOf(origin) ?: return false
        return allowedHosts.any { it == host }
    }

    private fun hostOf(url: String): String? =
        runCatching { URI(url).host?.lowercase() }.getOrNull()

    private companion object {
        const val MAX_AUTO_SWITCHES = 2
    }
}
