package io.github.kalesomd.hdrezka

import android.view.KeyEvent
import android.webkit.WebView

/**
 * Кнопки пульта и D-pad. Навигация по элементам страницы и управление плеером
 * делегируются JavaScript-скрипту assets/tvkeys.js.
 */
class TvKeyMapper(
    private val webView: WebView,
    private val settings: SettingsStore,
    private val onShowKeyboard: () -> Unit = {},
    private val onUserPlay: () -> Unit = {},
) {

    fun handle(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> navigate("up")
            KeyEvent.KEYCODE_DPAD_DOWN -> navigate("down")
            KeyEvent.KEYCODE_DPAD_LEFT -> navigate("left")
            KeyEvent.KEYCODE_DPAD_RIGHT -> navigate("right")

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            -> {
                if (event.repeatCount == 0) activate()
                true
            }

            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_HEADSETHOOK,
            -> {
                if (event.repeatCount == 0) togglePlayback()
                true
            }

            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (event.repeatCount == 0) play()
                true
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (event.repeatCount == 0) pause()
                true
            }

            KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (event.repeatCount == 0) stop()
                true
            }

            // Повторы (удержание) перематывают дальше — это ожидаемо для FF/RW.
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            -> {
                seek(settings.seekStepSeconds)
                true
            }

            KeyEvent.KEYCODE_MEDIA_REWIND,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            -> {
                seek(-settings.seekStepSeconds)
                true
            }

            else -> false
        }
    }

    fun togglePlayback() {
        onUserPlay()
        evaluateMedia("toggle")
    }

    fun play() {
        onUserPlay()
        evaluateMedia("play")
    }

    fun pause() {
        evaluateMedia("pause")
    }

    fun stop() {
        evaluateMedia("stop")
    }

    fun seek(seconds: Int) {
        evaluate("if(window.__tvMedia)window.__tvMedia('seek',$seconds);")
    }

    private fun evaluateMedia(action: String) {
        evaluate("if(window.__tvMedia)window.__tvMedia('$action');")
    }

    private fun navigate(direction: String): Boolean {
        evaluate("if(window.__tvNav)window.__tvNav('$direction');")
        return true
    }

    private fun activate(): Boolean {
        webView.evaluateJavascript("(window.__tvActivate && window.__tvActivate()) || 'none'") { result ->
            val value = result.orEmpty()
            when {
                value.contains("editable") -> onShowKeyboard()
                value.contains("fullscreen") -> sendKey(KeyEvent.KEYCODE_F)
            }
        }
        return true
    }

    private fun sendKey(keyCode: Int) {
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun evaluate(script: String) {
        webView.evaluateJavascript("(function(){try{$script}catch(e){}})()", null)
    }
}
