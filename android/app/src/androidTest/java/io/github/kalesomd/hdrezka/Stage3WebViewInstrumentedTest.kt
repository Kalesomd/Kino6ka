package io.github.kalesomd.hdrezka

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class Stage3WebViewInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val script: String by lazy {
        context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun loadPage(url: String, html: String, settings: String = "{}"): WebView {
        var web: WebView? = null
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val w = WebView(context)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    loaded.countDown()
                }
            }
            w.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(454, android.view.View.MeasureSpec.EXACTLY),
            )
            w.layout(0, 0, 800, 454)
            w.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null)
            web = w
        }
        assertTrue("WebView page did not finish", loaded.await(10, TimeUnit.SECONDS))
        val w = web!!
        eval(
            w,
            "window.__messages=[];window.tvHost={postMessage:function(t){try{window.__messages.push(JSON.parse(t));}catch(e){}}};" +
                "window.__tvSettings=$settings;\n$script",
        )
        return w
    }

    private fun destroy(web: WebView) {
        instrumentation.runOnMainSync { web.destroy() }
    }

    private fun eval(web: WebView, js: String): String {
        val latch = CountDownLatch(1)
        var out = "null"
        instrumentation.runOnMainSync {
            web.evaluateJavascript(js) { value ->
                out = value ?: "null"
                latch.countDown()
            }
        }
        latch.await(10, TimeUnit.SECONDS)
        return out
    }

    private fun evalString(web: WebView, js: String): String {
        val raw = eval(web, js)
        if (raw == "null" || raw == "undefined") return ""
        return runCatching { JSONArray("[$raw]").getString(0) }.getOrDefault(raw.trim('"'))
    }

    private fun evalNumber(web: WebView, js: String): Double =
        eval(web, js).toDoubleOrNull() ?: Double.NaN

    private fun evalBool(web: WebView, js: String): Boolean = eval(web, js).trim() == "true"

    @Test
    fun classifyPageDetectsChallengeEmptySearchCatalogAndNormalPages() {
        val searchHtml = """
            <!doctype html><html><head><title>Поиск по сайту</title></head><body>
            <div class="b-content">
              <div class="b-content__htitle">Результаты поиска «zzzz»</div>
              <div class="b-content__inline_items"><div class="b-content__inline_item">card</div></div>
            </div></body></html>
        """.trimIndent()
        var web = loadPage("https://hdrezka-home.tv/search/?do=search&subaction=search&q=zzzz", searchHtml)
        try {
            assertEquals("search_results", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }

        val emptySearch = """
            <!doctype html><html><head><title>Поиск по сайту</title></head><body>
            <div class="b-content">
              <div class="b-content__htitle">Результаты поиска «zzzz»</div>
              <div class="b-content__inline_items"></div>
              <div>Информация. Нам не удалось ничего найти.</div>
            </div></body></html>
        """.trimIndent()
        web = loadPage("https://hdrezka-home.tv/search/?do=search&subaction=search&q=zzzz", emptySearch)
        try {
            assertEquals("search_empty", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }

        val emptyCatalog = """
            <!doctype html><html><head><title>Каталог</title></head><body>
            <div class="b-content"><div class="b-content__inline_items"></div>
            <div>Ничего не можем найти по данному запросу</div></div></body></html>
        """.trimIndent()
        web = loadPage("https://hdrezka-home.tv/series/best/action/2024/page/999/", emptyCatalog)
        try {
            assertEquals("catalog_empty", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }

        val challenge = """
            <!doctype html><html><head><title>Проверяем, что вы не бот!</title>
            <script id="anubis_challenge" type="application/json">{}</script></head>
            <body><p>Загрузка...</p></body></html>
        """.trimIndent()
        web = loadPage("https://hdrezka-home.tv/", challenge)
        try {
            assertEquals("challenge_pending", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }

        val titlePage = """
            <!doctype html><html><head><title>Начало</title></head><body>
            <div class="b-content__main"><div id="player"></div></div></body></html>
        """.trimIndent()
        web = loadPage("https://hdrezka-home.tv/films/action/770-nachalo-2010.html", titlePage)
        try {
            assertEquals("ok", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun classifyPageReturnsLoadingForSearchAndCatalogUntilMarkersAppear() {
        val searchLoading = """
            <!doctype html><html><head><title>Поиск по сайту — тестовый ответ</title></head><body>
            <div class="b-content"><div class="b-content__htitle">Результаты поиска</div>
            <div class="b-content__inline_items"></div></div></body></html>
        """.trimIndent()
        var web = loadPage("https://hdrezka-home.tv/search/?do=search&subaction=search&q=late", searchLoading)
        try {
            assertEquals("search_loading", evalString(web, "window.__tvClassifyPage()"))
            eval(
                web,
                "(function(){var c=document.querySelector('.b-content');var d=document.createElement('div');" +
                    "d.className='b-content__inline_item';d.textContent='card';c.appendChild(d);})()",
            )
            assertEquals("search_results", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }

        val catalogLoading = """
            <!doctype html><html><head><title>Каталог — тестовый ответ</title></head><body>
            <div class="b-content"><div class="b-content__inline_items"></div></div></body></html>
        """.trimIndent()
        web = loadPage("https://hdrezka-home.tv/series/best/action/2024/", catalogLoading)
        try {
            assertEquals("catalog_loading", evalString(web, "window.__tvClassifyPage()"))
            eval(
                web,
                "(function(){var c=document.querySelector('.b-content');var d=document.createElement('div');" +
                    "d.textContent='Ничего не можем найти по данному запросу';c.appendChild(d);})()",
            )
            assertEquals("catalog_empty", evalString(web, "window.__tvClassifyPage()"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun densityAppliesOnlyToHomeAndCatalogAndPreservesFocusWithFallback() {
        fun cardsHtml(count: Int): String = (1..count).joinToString("") { i ->
            "<div class=\"b-content__inline_item\"><div class=\"b-content__inline_item-cover\">" +
                "<a href=\"/films/action/$i-x.html\"><img src=\"https://static.hdrezka.ac/p/$i.jpg\"></a></div>" +
                "<div class=\"b-content__inline_item-link\"><a href=\"/films/action/$i-x.html\">Очень длинное название фильма номер $i</a></div></div>"
        }
        val home = """
            <!doctype html><html><head><title>HDrezka</title><style>
            .b-content__inline_item{display:inline-block;width:174px;height:300px;margin:0 0 20px 16px}
            .b-content__inline_item-cover img{width:166px;height:250px}
            </style></head><body>
            <div class="b-content">
              <div class="b-newest_slider__list"><div class="b-content__inline_item">carousel</div></div>
              <div class="b-content__inline_items">${cardsHtml(12)}<div class="b-navigation"><a href="/page/2/">2</a></div></div>
            </div></body></html>
        """.trimIndent()
        var web = loadPage(
            "https://hdrezka-home.tv/",
            home,
            "{catalogColumns:5,catalogColumnsEffective:5,cursorControl:false}",
        )
        try {
            assertTrue(evalBool(web, "document.documentElement.classList.contains('tv-density-on')"))
            assertEquals(5.0, evalNumber(web, "Number(document.getElementById('__tv_density_style').getAttribute('data-cols'))"), 0.01)
            assertTrue(evalString(web, "document.getElementById('__tv_density_style').textContent").contains("repeat(5,minmax(0,1fr))"))
            assertTrue(
                evalString(web, "getComputedStyle(document.querySelector('.b-content__inline_items')).display") == "grid",
            )
            // Карусель не затронута правилом плотности.
            assertFalse(
                evalString(web, "getComputedStyle(document.querySelector('.b-newest_slider__list')).display") == "grid",
            )
            assertTrue(
                "scrollWidth=" + evalNumber(web, "document.documentElement.scrollWidth") +
                    " innerWidth=" + evalNumber(web, "window.innerWidth"),
                evalBool(web, "document.documentElement.scrollWidth <= window.innerWidth + 1"),
            )

            // Смена настройки на лету сохраняет фокус на карточке.
            eval(
                web,
                "var a=document.querySelector('.b-content__inline_items .b-content__inline_item a');" +
                    "a.focus(); window.scrollTo(0, 120); window.__tvApplySettings({catalogColumns:3,catalogColumnsEffective:3,cursorControl:false});",
            )
            Thread.sleep(250)
            assertEquals(3.0, evalNumber(web, "Number(document.getElementById('__tv_density_style').getAttribute('data-cols'))"), 0.01)
            assertTrue(
                evalBool(web, "document.activeElement === document.querySelector('.b-content__inline_items .b-content__inline_item a')"),
            )
            assertTrue(
                evalBool(web, "(function(){var r=document.querySelector('.b-content__inline_items .b-content__inline_item').getBoundingClientRect();return r.top < window.innerHeight && r.bottom > 0;})()"),
            )
        } finally {
            destroy(web)
        }

        // Поиск не получает плотность каталога, даже если селекторы совпадают.
        web = loadPage(
            "https://hdrezka-home.tv/search/?do=search&subaction=search&q=x",
            home,
            "{catalogColumns:5,catalogColumnsEffective:5,cursorControl:false}",
        )
        try {
            assertFalse(evalBool(web, "document.documentElement.classList.contains('tv-density-on')"))
            assertTrue(evalBool(web, "document.getElementById('__tv_density_style') === null"))
        } finally {
            destroy(web)
        }

        // Карточка фильма не получает плотность.
        web = loadPage(
            "https://hdrezka-home.tv/films/action/770-nachalo-2010.html",
            "<html><body><div class=\"b-content__inline_items\">${cardsHtml(2)}</div></body></html>",
            "{catalogColumns:4,catalogColumnsEffective:4,cursorControl:false}",
        )
        try {
            assertTrue(evalBool(web, "document.getElementById('__tv_density_style') === null"))
        } finally {
            destroy(web)
        }

        // Изменившийся DOM: штатная вёрстка, без падения и с диагностикой.
        val changedCatalog = """
            <!doctype html><html><head><title>Каталог</title></head><body>
            <div class="b-content"><div class="new-grid-name"><div class="new-card">card</div></div></div>
            </body></html>
        """.trimIndent()
        web = loadPage(
            "https://hdrezka-home.tv/series/",
            changedCatalog,
            "{catalogColumns:5,catalogColumnsEffective:5,cursorControl:false}",
        )
        try {
            assertTrue(evalBool(web, "document.getElementById('__tv_density_style') === null"))
            val messages = evalString(web, "JSON.stringify(window.__messages)")
            assertTrue(messages.contains("\"diagnostic\""))
            assertTrue(messages.contains("\"selector_miss\""))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun searchHintsRestoreIsStructuredSafeAndDoesNotStoreHtml() {
        val html = """
            <!doctype html><html><head><title>HDrezka</title></head><body>
            <form id="search"><input id="search-field" value="Поиск фильмов и сериалов" data-default="Поиск фильмов и сериалов">
            <button class="b-search__submit" type="button"></button>
            <div id="search-results"></div></form></body></html>
        """.trimIndent()
        val web = loadPage(
            "https://hdrezka-home.tv/",
            html,
            "{catalogColumns:0,cursorControl:true}",
        )
        try {
            // Вредоносные/чужие ссылки и HTML-текст не попадают в DOM.
            val ok = evalBool(
                web,
                "window.__tvRestoreSearchHints({" +
                    "origin:location.origin,path:location.pathname,q:'Матрица',ts:Date.now()," +
                    "items:[" +
                    "{href:'https://hdrezka-home.tv/films/981-matrica.html',text:'Матрица (The Matrix, 1999)'}," +
                    "{href:'javascript:alert(1)',text:'bad'}," +
                    "{href:'https://evil.example/x',text:'evil'}," +
                    "{href:'https://hdrezka-home.tv/films/982.html',text:'<img src=x onerror=alert(1)>'}" +
                    "]})",
            )
            assertTrue(ok)
            assertEquals("Матрица", evalString(web, "document.getElementById('search-field').value"))
            assertEquals(2.0, evalNumber(web, "document.querySelectorAll('#search-results li a').length"), 0.01)
            assertTrue(eval(web, "document.querySelectorAll('#search-results img').length").trim() == "0")
            assertEquals(
                "https://hdrezka-home.tv/films/981-matrica.html",
                evalString(web, "document.querySelector('#search-results li a').getAttribute('href')"),
            )
            assertTrue(
                evalString(web, "document.querySelectorAll('#search-results li a')[1].textContent")
                    .contains("<img src=x onerror=alert(1)>"),
            )

            // Просроченное/чужое состояние не восстанавливается.
            assertFalse(
                evalBool(
                    web,
                    "window.__tvRestoreSearchHints({origin:'https://evil.example',path:location.pathname,q:'x',ts:Date.now(),items:[{href:'https://evil.example/x',text:'x'}]})",
                ),
            )

            // Сохранение живых подсказок не пишет HTML в sessionStorage.
            eval(
                web,
                "var res=document.getElementById('search-results');" +
                    "res.innerHTML='<ul class=\"b-search__section_list\"><li><a href=\"https://hdrezka-home.tv/films/981-matrica.html\"><span class=\"enty\">Матрица</span></a></li></ul>';" +
                    "var input=document.getElementById('search-field'); input.value='матр';" +
                    "input.dispatchEvent(new Event('input',{bubbles:true}));",
            )
            Thread.sleep(200)
            val stored = evalString(
                web,
                "(function(){for(var i=0;i<sessionStorage.length;i++){var k=sessionStorage.key(i);if(k.indexOf('tv:search:v2:')===0)return sessionStorage.getItem(k);}return '';})()",
            )
            assertTrue(stored.isNotEmpty())
            assertTrue(stored.contains("\"items\""))
            assertFalse(stored.contains("\"html\""))
            assertFalse(stored.contains("<div"))
            assertFalse(stored.contains("<ul"))
            assertTrue(stored.contains("матрица") || stored.contains("матр"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun tvSearchTransmitsExactUnicodeWithoutDoubleEncoding() {
        val html = """
            <!doctype html><html><head><title>HDrezka</title></head><body>
            <form id="search" action="/search/" method="get">
            <input type="hidden" name="do" value="search">
            <input type="hidden" name="subaction" value="search">
            <input type="text" id="search-field" name="q" value="Поиск фильмов и сериалов">
            <button type="submit" class="b-search__submit">Найти</button>
            </form>
            <script>
            document.getElementById('search').addEventListener('submit', function(e){
              e.preventDefault();
              window.__submitted = {
                value: document.getElementById('search-field').value,
                q: new URLSearchParams(new FormData(this)).get('q'),
                query: new URLSearchParams(new FormData(this)).toString()
              };
            });
            </script></body></html>
        """.trimIndent()
        val web = loadPage("https://hdrezka-home.tv/", html)
        try {
            val query = "Матрица: Перезагрузка / Matrix & \"Ёж\""
            assertTrue(evalBool(web, "window.__tvSearch(${JSONObject.quote(query)})"))
            val submitted = evalString(web, "JSON.stringify(window.__submitted)")
            val obj = JSONObject(submitted)
            assertEquals(query, obj.getString("value"))
            assertEquals(query, obj.getString("q"))
            val queryString = obj.getString("query")
            assertFalse(queryString.contains("%25D0"))
            assertFalse(queryString.contains("%25D0%25"))
            assertTrue(queryString.contains("q=%D0%9C%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0"))
            val qRaw = Regex("(?:^|&)q=([^&]*)").find(queryString)?.groupValues?.getOrNull(1).orEmpty()
            assertEquals(query, java.net.URLDecoder.decode(qRaw, "UTF-8"))
        } finally {
            destroy(web)
        }
    }
}
