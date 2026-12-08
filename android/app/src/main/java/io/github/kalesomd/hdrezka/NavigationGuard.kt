package io.github.kalesomd.hdrezka

import android.net.Uri
import android.util.Log

/**
 * Белый список доменов: всё, что не входит в него, не открывается в основном фрейме.
 */
class NavigationGuard(allowedHosts: List<String>) {

    private val allowedHosts = allowedHosts
        .map { it.trim().lowercase().trim('.') }
        .filter { it.isNotEmpty() }

    fun isAllowed(url: String): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return block(url, "unparsable")

        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return block(url, "scheme=$scheme")

        val host = uri.host?.lowercase() ?: return block(url, "no host")

        val allowed = allowedHosts.any { allowedHost -> host == allowedHost || host.endsWith(".$allowedHost") }
        if (!allowed) return block(url, "host=$host")

        return true
    }

    private fun block(url: String, reason: String): Boolean {
        Log.w(TAG, "Blocked navigation ($reason): $url")
        return false
    }

    private companion object {
        const val TAG = "NavigationGuard"
    }
}
