package io.github.kalesomd.hdrezka

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream

/**
 * Безопасная настройка WebView, клиенты и полноэкранное видео.
 */
class WebViewConfigurator(
    private val webView: WebView,
    private val fullscreenContainer: FrameLayout,
    rules: Rules,
    private val adBlocker: AdBlocker,
) {
    private val navigationGuard = NavigationGuard(rules.allowedHosts)

    var onPageStarted: ((String) -> Unit)? = null
    var onPageFinished: ((String) -> Unit)? = null
    var onPageError: ((WebResourceError, String) -> Unit)? = null
    var onHttpError: ((Int, String) -> Unit)? = null
    var onSslError: ((String) -> Unit)? = null
    var jsPromptHandler: ((String, String?) -> Boolean)? = null

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var startedMainFrameUrl: String? = null
    private var pendingMainFrameHttpError: Pair<Int, String>? = null

    val isFullscreen: Boolean get() = customView != null

    @SuppressLint("SetJavaScriptEnabled")
    fun configure() {
        webView.setBackgroundColor(Color.BLACK)
        webView.overScrollMode = View.OVER_SCROLL_NEVER
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true

            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)

            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT

            userAgentString = "$userAgentString HDrezkaTV/${BuildConfig.VERSION_NAME}"
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false)

        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                // L1: реклама по доменам и шаблонам URL из rules.json.
                // Документ основного фрейма не трогаем — навигация уже под guard'ом.
                if (request.isForMainFrame) return null
                if (!adBlocker.isBlocked(request.url)) return null

                if (BuildConfig.DEBUG) Log.d(TAG, "Blocked ad request")
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    ByteArrayInputStream(ByteArray(0)),
                )
            }

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                // Этап 1: ограничиваем только навигацию основного фрейма.
                // iframe-ы (плеер, CDN) начнём фильтровать на этапе 4,
                // когда будут известны домены из анализа сайта.
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                if (url == "about:blank") return false
                return !navigationGuard.isAllowed(url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                startedMainFrameUrl = url
                onPageStarted?.invoke(url)
                val pending = pendingMainFrameHttpError
                pendingMainFrameHttpError = null
                if (pending != null && pending.second == url) {
                    onHttpError?.invoke(pending.first, pending.second)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (BuildConfig.DEBUG) {
                    val history = view.copyBackForwardList()
                    Log.d(
                        TAG,
                        "onPageFinished ${redactUrl(url)} bfl=${history.size} index=${history.currentIndex} canGoBack=${view.canGoBack()}",
                    )
                }
                startedMainFrameUrl = null
                val pending = pendingMainFrameHttpError
                pendingMainFrameHttpError = null
                if (pending != null && pending.second == url) {
                    onHttpError?.invoke(pending.first, pending.second)
                }
                onPageFinished?.invoke(url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                Log.w(
                    TAG,
                    "Main frame error ${error.errorCode}: ${error.description} (${redactUrl(request.url.toString())})",
                )
                onPageError?.invoke(error, request.url.toString())
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: android.webkit.SslErrorHandler,
                error: android.net.http.SslError,
            ) {
                // Проверку сертификата не обходим: отменяем и показываем ошибку TLS.
                handler.cancel()
                val url = error.url ?: view.url ?: return
                Log.w(TAG, "Main frame TLS error (${redactUrl(url)})")
                onSslError?.invoke(url)
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                errorResponse: WebResourceResponse,
            ) {
                if (!request.isForMainFrame) return
                if (errorResponse.statusCode < 400) return
                val url = request.url.toString()
                Log.w(
                    TAG,
                    "Main frame HTTP ${errorResponse.statusCode} (${redactUrl(url)})",
                )
                // На части версий WebView onReceivedHttpError приходит раньше
                // onPageStarted того же документа. Придерживаем ошибку до старта
                // страницы, иначе обработчик старта сбросит состояние ошибки.
                if (startedMainFrameUrl == url) {
                    onHttpError?.invoke(errorResponse.statusCode, url)
                } else {
                    pendingMainFrameHttpError = errorResponse.statusCode to url
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                // Не пишем консоль страницы (в URL/сообщениях может быть поисковый запрос).
                return true
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?,
            ): Boolean = false

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                showFullscreen(view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?,
            ): Boolean {
                val prompt = message ?: return false
                val handled = jsPromptHandler?.invoke(prompt, url) == true
                if (!handled) return false
                result?.confirm("")
                return true
            }
        }
    }

    private fun redactUrl(url: String): String = url.substringBefore('?').substringBefore('#')

    fun exitFullscreen() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        webView.visibility = View.VISIBLE
        customView = null

        val callback = customViewCallback
        customViewCallback = null
        callback?.onCustomViewHidden()
    }

    private fun showFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }

        customView = view
        customViewCallback = callback
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        fullscreenContainer.visibility = View.VISIBLE
        webView.visibility = View.INVISIBLE
    }

    private companion object {
        const val TAG = "WebViewConfigurator"
    }
}
