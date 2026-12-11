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
    private val onFullscreenToggle: () -> Unit,
    private val onFullscreenState: (Boolean) -> Unit,
    private val onProgress: (JSONObject) -> Unit,
    private val onFocusMenu: () -> Unit,
    private val onPlayerMenu: () -> Unit,
    private val onSeekDialog: () -> Unit,
    private val onSubtitlesMenu: () -> Unit,
    private val onPrepareSubtitles: () -> Unit,
    private val onEditableFocus: (Boolean) -> Unit,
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
        when (json.optString("type")) {
            "playback" -> {
                val playing = json.optBoolean("playing", false)
                webView.post { onPlaybackChanged(playing) }
            }
            "fullscreen" -> webView.post { onFullscreenToggle() }
            "fullscreenState" -> {
                val fullscreen = json.optBoolean("fullscreen", false)
                webView.post { onFullscreenState(fullscreen) }
            }
            "progress" -> webView.post { onProgress(json) }
            "focusMenu" -> webView.post { onFocusMenu() }
            "playerMenu" -> webView.post { onPlayerMenu() }
            "seekDialog" -> webView.post { onSeekDialog() }
            "subtitlesMenu" -> webView.post { onSubtitlesMenu() }
            "prepareSubtitles" -> webView.post { onPrepareSubtitles() }
            "editable" -> {
                val value = json.optBoolean("value", false)
                webView.post { onEditableFocus(value) }
            }
        }
    }

    private companion object {
        const val TAG = "WebBridge"
        const val HOST_OBJECT = "tvHost"
    }
}
