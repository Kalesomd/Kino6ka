package io.github.kalesomd.hdrezka

import java.net.URI

/**
 * Белый список доменов: всё, что не входит в него, не открывается в основном фрейме.
 * Сравнение только по точному хосту (без поддоменов): поддомен разрешённого
 * зеркала не становится доверенным автоматически.
 */
class NavigationGuard(allowedHosts: List<String>) {

    private val allowedHosts = allowedHosts
        .map { it.trim().lowercase().trim('.') }
        .filter { it.isNotEmpty() }

    fun isAllowed(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase()?.trim('.') ?: return false
        return allowedHosts.any { host == it }
    }
}
