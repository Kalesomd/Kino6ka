package io.github.kalesomd.hdrezka

import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebResourceError
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var rules: Rules
    private lateinit var settings: SettingsStore
    private lateinit var webView: WebView
    private lateinit var errorView: View
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var configurator: WebViewConfigurator
    private lateinit var keyMapper: TvKeyMapper
    private lateinit var uiFilter: UiFilter
    private var documentStartFilter = false

    private var pageHadError = false
    private var retryResetPending = false
    private var lastBackPressAt = 0L
    private var settingsDialog: AlertDialog? = null

    private val tvKeysJs: String by lazy {
        val source = assets.open(TV_KEYS_ASSET).bufferedReader().use { it.readText() }
        "window.__tvSettings=${jsSettings()};window.__tvKeysSource=true;\n$source"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rules = Rules.load(this)
        settings = SettingsStore(this)

        setContentView(R.layout.activity_main)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        webView = findViewById(R.id.web_view)
        errorView = findViewById(R.id.error_view)
        fullscreenContainer = findViewById(R.id.fullscreen_container)

        keyMapper = TvKeyMapper(webView, settings) { showKeyboard() }
        val adBlocker = AdBlocker(rules.adBlock)
        configurator = WebViewConfigurator(webView, fullscreenContainer, rules, adBlocker)
        uiFilter = UiFilter(this, rules)
        documentStartFilter = uiFilter.register(webView)

        configurator.onPageStarted = {
            pageHadError = false
            hideError()
            if (!documentStartFilter) uiFilter.inject(webView)
        }
        configurator.onPageError = { error -> onPageError(error) }
        configurator.onPageFinished = { url ->
            if (!pageHadError) hideError()
            if (retryResetPending && url != ABOUT_BLANK) {
                retryResetPending = false
                // Промежуточный about:blank нужен, чтобы WebView пересчитал
                // масштаб страницы после ошибки сети; его запись в истории убираем.
                webView.clearHistory()
            }
            if (!documentStartFilter) uiFilter.inject(webView)
            webView.evaluateJavascript(tvKeysJs, null)
            applyJsSettings()
        }
        configurator.configure()

        findViewById<Button>(R.id.error_retry).setOnClickListener {
            hideError()
            val target = webView.url ?: rules.startUrl
            retryResetPending = true
            webView.loadUrl(ABOUT_BLANK)
            webView.post { webView.loadUrl(target) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // canGoBack() на некоторых WebView (эмулятор Android TV, Chrome 91)
                // возвращает false при непустой истории, поэтому смотрим индекс.
                val historyIndex = webView.copyBackForwardList().currentIndex

                when {
                    configurator.isFullscreen -> configurator.exitFullscreen()
                    // Нативный goBack() на некоторых WebView не срабатывает,
                    // а history.back() в странице — срабатывает.
                    historyIndex > 0 -> webView.evaluateJavascript("history.back()", null)
                    !isStartPage() -> webView.loadUrl(rules.startUrl)
                    else -> confirmExit()
                }
            }
        })

        if (savedInstanceState == null) {
            webView.loadUrl(rules.startUrl)
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (errorView.isVisible) return super.dispatchKeyEvent(event)
        // Диалог настроек — отдельное окно, его кнопки обрабатывает он сам.
        if (settingsDialog?.isShowing == true) return super.dispatchKeyEvent(event)

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU,
                KeyEvent.KEYCODE_INFO,
                KeyEvent.KEYCODE_SETTINGS,
                -> {
                    showSettings()
                    return true
                }
            }
        }

        if (configurator.isFullscreen && event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount == 0) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER,
                    -> {
                        keyMapper.togglePlayback()
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        keyMapper.seek(-settings.seekStepSeconds)
                        return true
                    }

                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        keyMapper.seek(settings.seekStepSeconds)
                        return true
                    }

                    // В полноэкранном видео стрелки вверх/вниз не листают страницу.
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    -> return true
                }
            } else if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
                return true
            }
        }

        if (keyMapper.handle(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        if (configurator.isFullscreen) configurator.exitFullscreen()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
        super.onDestroy()
    }

    private fun onPageError(error: WebResourceError) {
        pageHadError = true
        errorView.visibility = View.VISIBLE
        findViewById<TextView>(R.id.error_text).text = getString(R.string.error_load_failed)
        findViewById<Button>(R.id.error_retry).requestFocus()
    }

    private fun hideError() {
        errorView.visibility = View.GONE
    }

    private fun isStartPage(): Boolean {
        val current = webView.url ?: return true
        val currentUri = Uri.parse(current)
        val startUri = Uri.parse(rules.startUrl)
        val sameHost = currentUri.host.equals(startUri.host, ignoreCase = true)
        return sameHost && (currentUri.path.isNullOrEmpty() || currentUri.path == "/")
    }

    private fun confirmExit() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressAt < EXIT_CONFIRM_TIMEOUT_MS) {
            finish()
        } else {
            lastBackPressAt = now
            Toast.makeText(this, R.string.exit_hint, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSettings() {
        if (settingsDialog?.isShowing == true) return
        settingsDialog = SettingsDialog.show(
            activity = this,
            settings = settings,
            onChange = { applyJsSettings() },
            onCreated = { settingsDialog = it },
        )
    }

    private fun applyJsSettings() {
        webView.evaluateJavascript(
            "if(window.__tvApplySettings)window.__tvApplySettings(${jsSettings()});",
            null,
        )
    }

    private fun jsSettings(): String = JSONObject()
        .put("seekStep", settings.seekStepSeconds)
        .put("subtitleScale", settings.subtitleScale)
        .put("titleFocus", rules.pages["title"]?.focus ?: DEFAULT_TITLE_FOCUS)
        .toString()

    private fun showKeyboard() {
        webView.requestFocus()
        getSystemService(InputMethodManager::class.java)
            ?.showSoftInput(webView, 0)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private companion object {
        const val TV_KEYS_ASSET = "tvkeys.js"
        const val ABOUT_BLANK = "about:blank"
        const val DEFAULT_TITLE_FOCUS = "#player"
        const val EXIT_CONFIRM_TIMEOUT_MS = 2_000L
    }
}
