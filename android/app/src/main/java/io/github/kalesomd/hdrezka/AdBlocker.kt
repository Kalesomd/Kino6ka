package io.github.kalesomd.hdrezka

import android.net.Uri

/**
 * Слой L1 (FR-3): блокировка рекламных запросов по хосту и шаблону URL.
 * Списки приходят из rules.json, поэтому правятся без пересборки APK.
 */
class AdBlocker(
    private val blockHosts: List<String>,
    private val blockUrlPatterns: List<Regex>,
) {
    constructor(rule: AdBlockRule) : this(rule.blockHosts, rule.blockUrlPatterns)

    fun isBlocked(uri: Uri): Boolean = isBlocked(uri.host.orEmpty(), uri.toString())

    /**
     * Хост блокируется вместе с поддоменами: `franecki.net` покрывает
     * `cdn.franecki.net`. Шаблоны проверяются по полному URL.
     */
    fun isBlocked(host: String, url: String): Boolean {
        val normalized = host.trim().lowercase()
        if (normalized.isNotEmpty() && blockHosts.any { normalized == it || normalized.endsWith(".$it") }) {
            return true
        }
        return blockUrlPatterns.any { it.containsMatchIn(url) }
    }
}
