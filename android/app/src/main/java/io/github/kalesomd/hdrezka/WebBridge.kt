package io.github.kalesomd.hdrezka

import android.net.Uri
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
    private val onCardMeta: (JSONObject) -> Unit,
    private val onResumeStatus: (JSONObject) -> Unit,
    private val onUserPlay: (JSONObject) -> Unit,
    private val onFocusMenu: () -> Unit,
    private val onPlayerMenu: () -> Unit,
    private val onSeekDialog: () -> Unit,
    private val onSubtitlesMenu: () -> Unit,
    private val onPrepareSubtitles: () -> Unit,
    private val onEditableFocus: (Boolean) -> Unit,
    private val onDiagnostic: (JSONObject) -> Unit = {},
    private val onMainEnded: (JSONObject) -> Unit = {},
    private val onEpisodeTransition: (JSONObject) -> Unit = {},
    private val onPlayerAction: (JSONObject) -> Unit = {},
) {
    private val allowedOrigins = origins
        .map { it.trim().trimEnd('/').lowercase() }
        .toSet()

    /**
     * Fallback для старых WebView без WEB_MESSAGE_LISTENER: сообщения
     * приходят через window.prompt('__tvHost:{...}'). Принимаем только
     * главный документ с разрешённым https-origin; чужие prompt-сообщения
     * с нашим префиксом проглатываем без показа диалога.
     */
    fun handlePrompt(message: String?, sourceUrl: String?): Boolean {
        if (message == null || !message.startsWith(PROMPT_PREFIX)) return false
        val origin = originOf(sourceUrl)
        if (origin == null || origin !in allowedOrigins) {
            Log.w(TAG, "Blocked host prompt from untrusted origin")
            return true
        }
        handleMessage(message.substring(PROMPT_PREFIX.length))
        return true
    }

    private fun originOf(url: String?): String? {
        if (url.isNullOrEmpty()) return null
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase() ?: return null
        val port = uri.port
        val portPart = if (port > 0 && port != 443 && port != 80) ":$port" else ""
        return "$scheme://$host$portPart"
    }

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
            "mainEnded" -> webView.post { onMainEnded(json) }
            "episodeTransition" -> webView.post { onEpisodeTransition(json) }
            "playerAction" -> webView.post { onPlayerAction(json) }
            "cardMeta" -> webView.post { onCardMeta(json) }
            "resumeStatus" -> webView.post { onResumeStatus(json) }
            "userPlay" -> webView.post { onUserPlay(json) }
            "focusMenu" -> webView.post { onFocusMenu() }
            "playerMenu" -> webView.post { onPlayerMenu() }
            "seekDialog" -> webView.post { onSeekDialog() }
            "subtitlesMenu" -> webView.post { onSubtitlesMenu() }
            "prepareSubtitles" -> webView.post { onPrepareSubtitles() }
            "editable" -> {
                val value = json.optBoolean("value", false)
                webView.post { onEditableFocus(value) }
            }
            "diagnostic" -> webView.post { onDiagnostic(json) }
        }
    }

    private companion object {
        const val TAG = "WebBridge"
        const val HOST_OBJECT = "tvHost"
        const val PROMPT_PREFIX = "__tvHost:"
    }
}
