package io.github.kalesomd.hdrezka

import android.content.Context
import android.util.Log
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject

/**
 * Слой L3 (FR-2/FR-3): фильтрация интерфейса и скрытие рекламных блоков.
 *
 * Скрипт внедряется в момент создания документа (document start), поэтому
 * лишние блоки не успевают мигнуть. Вся конфигурация (allow-list «оставить»,
 * hide-селекторы, стратегия плеера) приходит из rules.json.
 */
class UiFilter(context: Context, private val rules: Rules) {

    private val applicationContext = context.applicationContext

    private val source: String by lazy {
        applicationContext.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
    }

    /** Полный скрипт: конфигурация + код фильтра. */
    val script: String by lazy {
        "window.__tvFilterConfig=" + configJson() + ";\n" + source
    }

    /**
     * Регистрирует фильтр на все хосты сайта. Если WebView старый, вернёт false —
     * тогда MainActivity внедряет скрипт в onPageStarted/onPageFinished.
     */
    fun register(webView: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return try {
            WebViewCompat.addDocumentStartJavaScript(webView, script, originRules())
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "addDocumentStartJavaScript failed", e)
            false
        }
    }

    fun inject(webView: WebView) {
        webView.evaluateJavascript(script, null)
    }

    private fun originRules(): Set<String> =
        rules.allowedHosts.map { "https://$it" }.toSet()

    private fun configJson(): String {
        val pages = JSONArray()
        for ((name, page) in rules.pages) {
            pages.put(
                JSONObject()
                    .put("name", name)
                    .put("match", page.match.pattern)
                    .put("keep", JSONArray(page.keep)),
            )
        }

        val adBlock = JSONObject()
            .put("hide", JSONArray(rules.adBlock.hideSelectors))
            .put("playerStrategy", rules.adBlock.playerStrategy)

        return JSONObject()
            .put("pages", pages)
            .put("keepAlways", JSONArray(rules.keepAlways))
            .put("css", JSONArray(rules.css))
            .put("adBlock", adBlock)
            .toString()
    }

    private companion object {
        const val TAG = "UiFilter"
        const val ASSET_NAME = "uifilter.js"
    }
}
