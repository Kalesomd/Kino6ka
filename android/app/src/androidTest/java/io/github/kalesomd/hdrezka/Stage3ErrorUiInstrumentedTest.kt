package io.github.kalesomd.hdrezka

import android.app.Dialog
import android.content.Context
import android.view.View
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Изолированная подмена основного документа с пометкой «тестовый ответ»:
 * проверяет классификацию и UI ошибок/пустой выдачи без обхода TLS/NavigationGuard.
 * HTTP-коды доставляются через тот же обработчик WebViewConfigurator/Activity.
 */
@RunWith(AndroidJUnit4::class)
class Stage3ErrorUiInstrumentedTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
        SettingsStore(context).startDestination = StartDestination.HOME
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun loadSynthetic(scenario: ActivityScenario<MainActivity>, url: String, html: String) {
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.stopLoading()
            web.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null)
        }
    }

    private fun waitFor(scenario: ActivityScenario<MainActivity>, timeoutMs: Long = 15000, predicate: (MainActivity) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            var ok = false
            scenario.onActivity { activity -> ok = predicate(activity) }
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("Condition not met in time")
    }

    private fun setPrivate(activity: MainActivity, name: String, value: Any?) {
        val field = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
        field.set(activity, value)
    }

    private fun getPrivate(activity: MainActivity, name: String): Any? {
        val field = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
        return field.get(activity)
    }

    private fun searchDialogInput(activity: MainActivity): EditText? {
        val field = MainActivity::class.java.getDeclaredField("searchDialog").apply { isAccessible = true }
        val dialog = field.get(activity) as? Dialog ?: return null
        return dialog.findViewById(R.id.search_dialog_input)
    }

    private fun invoke(activity: MainActivity, name: String, vararg args: Any?) {
        val method = MainActivity::class.java.declaredMethods.firstOrNull {
            it.name == name && it.parameterTypes.size == args.size
        } ?: throw AssertionError("Method not found: $name")
        method.isAccessible = true
        method.invoke(activity, *args)
    }

    @Test
    fun httpErrorsAndTimeoutShowDistinctContextTextsAndRetryButtons() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            val normal = "<html><head><title>HDrezka тестовый ответ</title></head><body>" +
                "<div id=\"top-head\"></div><div class=\"b-content\"></div><p>Тестовый ответ</p></body></html>"
            loadSynthetic(scenario, "https://hdrezka-home.tv/films/action/770-test.html", normal)
            waitFor(scenario) { activity ->
                activity.findViewById<View>(R.id.error_view).visibility != View.VISIBLE
            }
            Thread.sleep(500)

            val searchUrl = "https://hdrezka-home.tv/search/?do=search&subaction=search&q=test"
            scenario.onActivity { activity ->
                invoke(activity, "onHttpStatusError", 403, searchUrl)
                val view = activity.findViewById<View>(R.id.error_view)
                assertEquals(View.VISIBLE, view.visibility)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("Поиск."))
                assertTrue(text, text.contains("HTTP 403"))
                assertTrue(text, text.contains("Запрос сохранён"))
                for (id in listOf(R.id.error_retry, R.id.error_back, R.id.error_mirrors)) {
                    assertEquals(View.VISIBLE, activity.findViewById<Button>(id).visibility)
                }
            }

            // Retry открывает именно поисковую цель с query, а не about:blank/предыдущую страницу.
            scenario.onActivity { activity ->
                activity.findViewById<Button>(R.id.error_retry).performClick()
            }
            waitFor(scenario) { activity ->
                val url = activity.findViewById<WebView>(R.id.web_view).url.orEmpty()
                url.contains("/search/") && url.contains("q=test")
            }

            val catalogUrl = "https://hdrezka-home.tv/series/best/action/2024/"
            scenario.onActivity { activity ->
                invoke(activity, "onHttpStatusError", 503, catalogUrl)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("Каталог."))
                assertTrue(text, text.contains("HTTP 503"))
                assertTrue(text, text.contains("Фильтры сохранены"))
            }

            val titleUrl = "https://hdrezka-home.tv/films/action/770-test.html"
            scenario.onActivity { activity ->
                invoke(activity, "onHttpStatusError", 404, titleUrl)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("Карточка."))
                assertTrue(text, text.contains("HTTP 404"))
            }

            scenario.onActivity { activity ->
                invoke(activity, "onWebError", PageErrorClassifier.ERROR_TIMEOUT, searchUrl)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("таймаут"))
                assertTrue(text, text.contains("Поиск."))
            }

            scenario.onActivity { activity ->
                invoke(activity, "onWebError", PageErrorClassifier.ERROR_FAILED_SSL_HANDSHAKE, titleUrl)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("TLS"))
                assertTrue(text, text.contains("Карточка."))
            }

            scenario.onActivity { activity ->
                invoke(activity, "onWebError", PageErrorClassifier.ERROR_HOST_LOOKUP, catalogUrl)
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text, text.contains("DNS"))
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun syntheticChallengePageIsNotTreatedAsSuccess() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            val html = "<!doctype html><html><head><title>Проверяем, что вы не бот! — тестовый ответ</title>" +
                "<script id=\"anubis_challenge\" type=\"application/json\">{}</script></head>" +
                "<body><p>Тестовый ответ: загрузка проверочной страницы</p></body></html>"
            loadSynthetic(scenario, "https://hdrezka-home.tv/series/", html)
            waitFor(scenario, timeoutMs = 9000) { activity ->
                val view = activity.findViewById<View>(R.id.error_view)
                if (view.visibility != View.VISIBLE) return@waitFor false
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                text.contains("проверка в браузере") && text.contains("Каталог.")
            }
            scenario.onActivity { activity ->
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                assertTrue(text.contains("Требуется проверка в браузере"))
                assertTrue(text.contains("Проверочная страница") || text.contains("проверочную страницу"))
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun pendingSearchQuerySurvivesActivityRecreate() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            loadSynthetic(
                scenario,
                "https://hdrezka-home.tv/",
                "<html><head><title>HDrezka тестовый ответ</title></head><body>" +
                    "<div id=\"top-head\"></div><div class=\"b-content\"></div>тестовый ответ</body></html>",
            )
            Thread.sleep(1000)
            scenario.onActivity { activity ->
                setPrivate(activity, "pendingSearchQuery", "Матрица")
            }
            scenario.recreate()
            Thread.sleep(700)
            scenario.onActivity { activity ->
                assertEquals("Матрица", getPrivate(activity, "pendingSearchQuery"))
            }
        } finally {
            scenario.close()
        }
    }

    private fun evalJs(scenario: ActivityScenario<MainActivity>, js: String): String {
        val latch = CountDownLatch(1)
        var out = "null"
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.evaluateJavascript(js) { value ->
                out = value ?: "null"
                latch.countDown()
            }
        }
        assertTrue("JS evaluation timeout", latch.await(5, TimeUnit.SECONDS))
        return out
    }

    private fun mirrorManager(activity: MainActivity): MirrorManager =
        getPrivate(activity, "mirrorManager") as MirrorManager

    @Test
    fun foreverLoadingSearchAndCatalogShowErrorAndRetryExactTarget() {
        SettingsStore(context).mirrorMode = SettingsStore.MIRROR_AUTO_STARTUP
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            val searchUrl = "https://hdrezka-home.tv/search/?do=search&subaction=search&q=%D0%BC%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0"
            val searchHtml = "<!doctype html><html><head><title>Поиск по сайту — тестовый ответ</title></head><body>" +
                "<div class=\"b-content\"><div class=\"b-content__htitle\">Результаты поиска</div>" +
                "<div class=\"b-content__inline_items\"></div></div></body></html>"

            scenario.onActivity { activity ->
                // Даже при включённом автостартовом режиме незавершённая загрузка не должна
                // запускать автоматическую смену зеркала.
                mirrorManager(activity).beginStartup()
            }
            loadSynthetic(scenario, searchUrl, searchHtml)
            waitFor(scenario, timeoutMs = 8000) { activity ->
                val view = activity.findViewById<View>(R.id.error_view)
                if (view.visibility != View.VISIBLE) return@waitFor false
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                text.contains("не завершила загрузку") && text.contains("Поиск.") &&
                    text.contains("Запрос сохранён")
            }
            scenario.onActivity { activity ->
                for (id in listOf(R.id.error_retry, R.id.error_back, R.id.error_mirrors)) {
                    assertEquals(View.VISIBLE, activity.findViewById<Button>(id).visibility)
                }
                assertEquals(searchUrl, getPrivate(activity, "failedTargetUrl"))
                assertEquals(searchUrl, getPrivate(activity, "currentPageUrl"))
            }
            // «Повторить» открывает именно поисковую цель с query.
            scenario.onActivity { activity ->
                activity.findViewById<Button>(R.id.error_retry).performClick()
            }
            waitFor(scenario) { activity ->
                val url = activity.findViewById<WebView>(R.id.web_view).url.orEmpty()
                url.contains("/search/") && url.contains("q=") && !url.startsWith("about:")
            }

            val catalogUrl = "https://hdrezka-home.tv/series/best/action/2024/page/2/"
            val catalogHtml = "<!doctype html><html><head><title>Каталог — тестовый ответ</title></head><body>" +
                "<div class=\"b-content\"><div class=\"b-content__inline_items\"></div></div></body></html>"
            loadSynthetic(scenario, catalogUrl, catalogHtml)
            waitFor(scenario, timeoutMs = 8000) { activity ->
                val view = activity.findViewById<View>(R.id.error_view)
                if (view.visibility != View.VISIBLE) return@waitFor false
                val text = activity.findViewById<TextView>(R.id.error_text).text.toString()
                text.contains("не завершила загрузку") && text.contains("Каталог.") &&
                    text.contains("Фильтры сохранены")
            }
            scenario.onActivity { activity ->
                assertEquals(catalogUrl, getPrivate(activity, "failedTargetUrl"))
                assertEquals(catalogUrl, getPrivate(activity, "currentPageUrl"))
            }
            scenario.onActivity { activity ->
                activity.findViewById<Button>(R.id.error_retry).performClick()
            }
            waitFor(scenario) { activity ->
                val url = activity.findViewById<WebView>(R.id.web_view).url.orEmpty()
                url.contains("/series/best/action/2024/page/2/") && !url.startsWith("about:")
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun lateCardsAndLateEmptyResultWithinDeadlineResolveWithoutError() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            val searchUrl = "https://hdrezka-home.tv/search/?do=search&subaction=search&q=latecards"
            val searchLoading = "<!doctype html><html><head><title>Поиск — тестовый ответ</title></head><body>" +
                "<div class=\"b-content\"><div class=\"b-content__htitle\">Результаты поиска</div>" +
                "<div class=\"b-content__inline_items\"></div></div></body></html>"
            loadSynthetic(scenario, searchUrl, searchLoading)
            Thread.sleep(250)
            val initialSearch = evalJs(scenario, "window.__tvClassifyPage && window.__tvClassifyPage()")
            assertTrue("initial classification: $initialSearch", initialSearch.contains("search_loading"))
            evalJs(
                scenario,
                "(function(){var c=document.querySelector('.b-content');var d=document.createElement('div');" +
                    "d.className='b-content__inline_item';d.textContent='late card';c.appendChild(d);return true;})()",
            )
            Thread.sleep(2600)
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.error_view).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.empty_view).visibility)
                assertEquals(false, getPrivate(activity, "pageHadError"))
            }

            val catalogUrl = "https://hdrezka-home.tv/series/best/action/2024/"
            val catalogLoading = "<!doctype html><html><head><title>Каталог — тестовый ответ</title></head><body>" +
                "<div class=\"b-content\"><div class=\"b-content__inline_items\"></div></div></body></html>"
            loadSynthetic(scenario, catalogUrl, catalogLoading)
            Thread.sleep(250)
            val initialCatalog = evalJs(scenario, "window.__tvClassifyPage && window.__tvClassifyPage()")
            assertTrue("initial classification: $initialCatalog", initialCatalog.contains("catalog_loading"))
            evalJs(
                scenario,
                "(function(){var c=document.querySelector('.b-content');var d=document.createElement('div');" +
                    "d.textContent='Ничего не можем найти по данному запросу';c.appendChild(d);return true;})()",
            )
            waitFor(scenario) { activity ->
                val view = activity.findViewById<View>(R.id.empty_view)
                if (view.visibility != View.VISIBLE) return@waitFor false
                val text = activity.findViewById<TextView>(R.id.empty_text).text.toString()
                text.contains("Сериалы") && text.contains("2024") && text.contains("Ничего не найдено")
            }
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.error_view).visibility)
                assertEquals(false, getPrivate(activity, "pageHadError"))
            }
            Thread.sleep(1600)
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.empty_view).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.error_view).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun syntheticEmptySearchShowsQueryAndPrefillsEditDialog() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            Thread.sleep(900)
            val url = "https://hdrezka-home.tv/search/?do=search&subaction=search&q=%D1%82%D0%B5%D1%81%D1%82"
            val html = "<!doctype html><html><head><title>Поиск по сайту — тестовый ответ</title></head><body>" +
                "<div class=\"b-content\"><div class=\"b-content__htitle\">Результаты поиска «тест»</div>" +
                "<div class=\"b-content__inline_items\"></div>" +
                "<div>Нам не удалось ничего найти.</div></div></body></html>"
            loadSynthetic(scenario, url, html)
            waitFor(scenario) { activity ->
                val view = activity.findViewById<View>(R.id.empty_view)
                if (view.visibility != View.VISIBLE) return@waitFor false
                val text = activity.findViewById<TextView>(R.id.empty_text).text.toString()
                text.contains("тест") && text.contains("ничего не найдено")
            }
            scenario.onActivity { activity ->
                activity.findViewById<Button>(R.id.empty_primary).performClick()
            }
            waitFor(scenario) { activity ->
                val input = searchDialogInput(activity)
                input != null && input.text.toString() == "тест"
            }
            scenario.onActivity { activity ->
                val input = searchDialogInput(activity)
                assertNotNull(input)
                assertEquals("тест", input!!.text.toString())
            }
        } finally {
            scenario.close()
        }
    }
}
