package io.github.kalesomd.hdrezka

import android.util.Log
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Мост JS → Kotlin через WebMessageListener (FR-10, пригодится и для FR-4).
 * Разрешён только origin сайта; сообщения другого формата игнорируются.
 */
class WebBridge(
    private val webView: WebView,
    origins: Set<String>,
    private val onPlaybackChanged: (Boolean) -> Unit,
) {
    private val allowedOrigins = origins

    fun install(): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false
        return try {
            WebViewCompat.addWebMessageListener(webView, HOST_OBJECT, allowedOrigins) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                val data = message.data ?: return@addWebMessageListener
                handleMessage(data)
            }
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "addWebMessageListener failed", e)
            false
        }
    }

    private fun handleMessage(data: String) {
        val json = runCatching { JSONObject(data) }.getOrNull() ?: return
        if (json.optString("type") != "playback") return
        val playing = json.optBoolean("playing", false)
        webView.post { onPlaybackChanged(playing) }
    }

    private companion object {
        const val TAG = "WebBridge"
        const val HOST_OBJECT = "tvHost"
    }
}
