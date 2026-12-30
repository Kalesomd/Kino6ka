package io.github.kalesomd.hdrezka

import android.content.Context
import android.view.View
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class Stage5ActivityInstrumentedTest {

    private lateinit var context: Context
    @Volatile
    private var testShimActive = false

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.deleteDatabase("stage5_activity_test.db")
        resetPrefs()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.deleteDatabase("stage5_activity_test.db")
        resetPrefs()
    }

    private fun resetPrefs() {
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
        SettingsStore(context).startDestination = StartDestination.HOME
    }

    private fun loadSynthetic(
        scenario: ActivityScenario<MainActivity>,
        url: String = PAGE_URL,
        html: String = ACTIVITY_HTML,
    ) {
        // Помечаем текущий документ, чтобы waitForTvKeys не принял старую
        // страницу за новую при повторной загрузке того же URL.
        val marked = CountDownLatch(1)
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.evaluateJavascript(
                "(function(){window.__tvTestStale=true;return '1';})()",
            ) { marked.countDown() }
        }
        assertTrue("stale marker timeout", marked.await(3, TimeUnit.SECONDS))
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.stopLoading()
            web.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null)
        }
    }

    private fun waitFor(
        scenario: ActivityScenario<MainActivity>,
        timeoutMs: Long = 9000,
        predicate: (MainActivity) -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drainTestMessages(scenario)
            var ok = false
            scenario.onActivity { activity -> ok = predicate(activity) }
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("Condition not met in time")
    }

    private fun waitForJs(
        scenario: ActivityScenario<MainActivity>,
        timeoutMs: Long = 9000,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drainTestMessages(scenario)
            if (condition()) return
            Thread.sleep(100)
        }
        throw AssertionError("JS/DB condition not met in time")
    }

    private fun waitForLibrary(scenario: ActivityScenario<MainActivity>) {
        waitFor(scenario) { getPrivate(it, "libraryReady") == true }
    }

    private fun waitForNoPendingActions(scenario: ActivityScenario<MainActivity>) {
        waitFor(scenario, 6000) { activity ->
            val pending = getPrivate(activity, "pendingPlayerActions") as? Map<*, *>
            pending != null && pending.isEmpty()
        }
    }

    private fun waitForTvKeys(
        scenario: ActivityScenario<MainActivity>,
        expectedPath: String = PATH,
        expectedTitle: String = "Тестовый сериал",
    ) {
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val value = evalRaw(
                scenario,
                "String(!window.__tvTestStale && location.pathname==='$expectedPath' && " +
                    "document.title==='$expectedTitle' && " +
                    "typeof window.__tvPlayerInfo === 'function' && typeof window.__tvSetSubtitleChoice === 'function')",
            )
            if (value.contains("true")) {
                val shim = evalRaw(
                    scenario,
                    "(function(){if(window.tvHost&&typeof window.tvHost.postMessage==='function')return 'real';" +
                        "window.__testMessages=[];window.tvHost={postMessage:function(text){try{window.__testMessages.push(JSON.parse(text));}catch(e){}}};" +
                        "return 'shim';})()",
                )
                testShimActive = shim.contains("shim")
                return
            }
            Thread.sleep(100)
        }
        throw AssertionError("tvkeys.js not ready in WebView")
    }

    private fun evalRaw(scenario: ActivityScenario<MainActivity>, js: String): String {
        val latch = CountDownLatch(1)
        var out = "null"
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.evaluateJavascript(js) { value ->
                out = value ?: "null"
                latch.countDown()
            }
        }
        assertTrue("JS evaluation timeout", latch.await(6, TimeUnit.SECONDS))
        return out
    }

    private fun drainTestMessages(scenario: ActivityScenario<MainActivity>) {
        if (!testShimActive) return
        val raw = evalRaw(
            scenario,
            "(function(){var m=window.__testMessages||[];window.__testMessages=[];return JSON.stringify(m);})()",
        )
        val decoded = runCatching { JSONArray("[$raw]").getString(0) }.getOrNull() ?: return
        val arr = runCatching { JSONArray(decoded) }.getOrNull() ?: return
        if (arr.length() == 0) return
        val messages = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { messages.add(it) }
        scenario.onActivity { activity ->
            for (msg in messages) {
                val method = when (msg.optString("type")) {
                    "mainEnded" -> "onMainEndedMessage"
                    "episodeTransition" -> "onEpisodeTransitionMessage"
                    "progress" -> "onProgressMessage"
                    "cardMeta" -> "onCardMetaMessage"
                    "userPlay" -> "onUserPlayMessage"
                    "playerAction" -> "onPlayerActionMessage"
                    "resumeStatus" -> "onResumeStatusMessage"
                    else -> null
                } ?: continue
                val target = MainActivity::class.java.declaredMethods.firstOrNull {
                    it.name == method && it.parameterTypes.size == 1
                } ?: continue
                target.isAccessible = true
                target.invoke(activity, msg)
            }
        }
    }

    private fun evalJs(scenario: ActivityScenario<MainActivity>, js: String): String {
        val out = evalRaw(scenario, js)
        drainTestMessages(scenario)
        return out
    }

    private fun evalString(scenario: ActivityScenario<MainActivity>, js: String): String {
        val raw = evalRaw(scenario, js)
        drainTestMessages(scenario)
        val decoded = runCatching { JSONArray("[$raw]").getString(0) }.getOrNull()
        return if (decoded != null) decoded else raw.trim('"')
    }

    private fun evalNumber(scenario: ActivityScenario<MainActivity>, js: String): Double =
        evalRaw(scenario, js).trim().toDoubleOrNull() ?: Double.NaN

    private fun getPrivate(activity: MainActivity, name: String): Any? {
        val field = MainActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
        return field.get(activity)
    }

    private fun invoke(activity: MainActivity, name: String, vararg args: Any?) {
        val method = MainActivity::class.java.declaredMethods.firstOrNull {
            it.name == name && it.parameterTypes.size == args.size
        } ?: throw AssertionError("Method not found: $name/${args.size}")
        method.isAccessible = true
        method.invoke(activity, *args)
    }

    private fun prefs(): MaterialPreferences? {
        val store = LibraryStore(context)
        return try {
            store.getMaterialPreferences(PATH)
        } finally {
            store.close()
        }
    }

    private fun waitForPrefs(
        scenario: ActivityScenario<MainActivity>,
        timeoutMs: Long = 5000,
        predicate: (MaterialPreferences?) -> Boolean,
    ): MaterialPreferences? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drainTestMessages(scenario)
            val value = prefs()
            if (predicate(value)) return value
            Thread.sleep(100)
        }
        return null
    }

    private fun activeTranslatorSummary(scenario: ActivityScenario<MainActivity>): String =
        evalString(
            scenario,
            "String((function(){var els=document.querySelectorAll('.b-translator__item.active,.b-translator__item.act');" +
                "if(els.length!==1)return 'COUNT:'+els.length;" +
                "var e=els[0];return (e.getAttribute('data-translator_id')||'')+'|'+" +
                "((e.innerText||'').replace(/\\s+/g,' ').trim());})())",
        )

    @Test
    fun qualityPreferenceAppliesOnceAfterListAndPreservesPause() {
        SettingsStore(context).qualityPreference = "720"
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            waitForJs(scenario, 8000) {
                evalString(scenario, "String(CDNPlayer.api('quality'))") == "720p"
            }
            waitForJs(scenario, 5000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 30.0) <= 2.0
            }
            assertEquals("720p", evalString(scenario, "String(CDNPlayer.api('quality'))"))
            assertEquals(1.0, evalNumber(scenario, "Number(window.__state.qualityChanges)"), 0.1)
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            // Через несколько секунд предпочтение не применяется повторно (нет цикла).
            Thread.sleep(1200)
            assertEquals(1.0, evalNumber(scenario, "Number(window.__state.qualityChanges)"), 0.1)
            assertEquals("720", SettingsStore(context).qualityPreference)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun manualQualityChoiceConfirmsActualStateWithoutChangingPreference() {
        SettingsStore(context).qualityPreference = "auto"
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            scenario.onActivity { activity ->
                invoke(activity, "chooseQuality", 2, "720p")
            }
            waitForJs(scenario, 6000) {
                evalString(scenario, "String(CDNPlayer.api('quality'))") == "720p"
            }
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean()
            }
            assertEquals("720p", evalString(scenario, "String(CDNPlayer.api('quality'))"))
            assertEquals(30.0, evalNumber(scenario, "Number(window.__state.time)"), 2.0)
            assertEquals("auto", SettingsStore(context).qualityPreference)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun translatorPreferenceSavedPerCanonicalPathAndAppliedAcrossMirror() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            evalJs(scenario, "window.__state.time=300;window.__state.paused=true;")
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "56", "Дубляж")
            }
            val saved = waitForPrefs(scenario, 5000) { it != null && it.translatorId == "56" }
            assertNotNull(saved)
            assertEquals("Дубляж", saved!!.translatorLabel)
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(document.querySelector('.b-translator__item.active').getAttribute('data-translator_id'))") == "56"
            }
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 300.0) <= 2.5
            }
            assertEquals("1", evalString(scenario, "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))"))

            // Другое зеркало, тот же канонический путь: сохранённая озвучка применяется.
            loadSynthetic(scenario, "https://hdrezka.fi/series/test/100-test-series.html")
            waitForTvKeys(scenario)
            waitForJs(scenario, 3000) {
                evalString(scenario, "String(!!document.querySelector('.b-translator__item.active'))") == "true"
            }
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(document.querySelector('.b-translator__item.active').getAttribute('data-translator_id'))") == "56"
            }
            // После переключения на сохранённую озвучку предпочтение не потеряно.
            assertEquals("56", waitForPrefs(scenario, 3000) { it?.translatorId == "56" }?.translatorId)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun missingTranslatorPreferenceKeepsSiteChoiceAndDoesNotMovePosition() {
        val store = LibraryStore(context)
        try {
            store.saveTranslatorPreference(PATH, "999", "Недоступная", 10L)
        } finally {
            store.close()
        }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            Thread.sleep(1800)
            assertEquals("565", evalString(scenario, "String(document.querySelector('.b-translator__item.active').getAttribute('data-translator_id'))"))
            assertEquals(30.0, evalNumber(scenario, "Number(window.__state.time)"), 0.5)
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            // Недоступное предпочтение не перезаписано молча.
            assertEquals("999", prefs()?.translatorId)

            // Ручной выбор отсутствующего перевода не перезаписывает сохранённое предпочтение.
            val store2 = LibraryStore(context)
            try {
                store2.saveTranslatorPreference(PATH, "56", "Дубляж", 20L)
            } finally {
                store2.close()
            }
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "999", "Недоступная")
            }
            Thread.sleep(700)
            assertEquals("56", prefs()?.translatorId)
            assertEquals("565", evalString(scenario, "String(document.querySelector('.b-translator__item.active').getAttribute('data-translator_id'))"))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun duplicateTranslatorIdManualSwitchBothDirectionsSavesSelectedPair() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, html = duplicateTranslatorHtml())
            waitForTvKeys(scenario)
            // В DOM действительно два разных элемента с одним data-translator_id=80.
            assertEquals(
                2.0,
                evalNumber(
                    scenario,
                    "document.querySelectorAll('.b-translator__item[data-translator_id=\"80\"]').length",
                ),
                0.0,
            )
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            evalJs(scenario, "window.__state.time=300;window.__state.paused=true;window.__state.ended=false;")

            // Первый активен → выбираем второй.
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "80", "Гоблин (реж. версия)")
            }
            val savedSecond = waitForPrefs(scenario, 5000) {
                it?.translatorId == "80" && it.translatorLabel == "Гоблин (реж. версия)"
            }
            assertNotNull(savedSecond)
            assertEquals("80", savedSecond!!.translatorId)
            assertEquals("Гоблин (реж. версия)", savedSecond.translatorLabel)
            waitForJs(scenario, 5000) {
                activeTranslatorSummary(scenario) == "80|Гоблин (реж. версия)"
            }
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 300.0) <= 2.5
            }
            assertEquals(
                "2",
                evalString(
                    scenario,
                    "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))",
                ),
            )

            // Второй активен → выбираем первый: результат симметричен.
            evalJs(scenario, "window.__state.time=240;window.__state.paused=true;window.__state.ended=false;")
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "80", "Гоблин")
            }
            val savedFirst = waitForPrefs(scenario, 5000) {
                it?.translatorId == "80" && it.translatorLabel == "Гоблин"
            }
            assertNotNull(savedFirst)
            assertEquals("Гоблин", savedFirst!!.translatorLabel)
            waitForJs(scenario, 5000) {
                activeTranslatorSummary(scenario) == "80|Гоблин"
            }
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 240.0) <= 2.5
            }
            assertEquals(
                "2",
                evalString(
                    scenario,
                    "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))",
                ),
            )
        } finally {
            scenario.close()
        }
    }

    @Test
    fun duplicateTranslatorIdSavedSecondAppliedWhenSiteActivatesFirstAcrossMirror() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, html = duplicateTranslatorHtml())
            waitForTvKeys(scenario)
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "80", "Гоблин (реж. версия)")
            }
            assertNotNull(
                waitForPrefs(scenario, 5000) {
                    it?.translatorId == "80" && it.translatorLabel == "Гоблин (реж. версия)"
                },
            )
            waitForJs(scenario, 5000) {
                activeTranslatorSummary(scenario) == "80|Гоблин (реж. версия)"
            }

            // Другое зеркало: сайт снова активирует первый вариант с тем же ID=80.
            loadSynthetic(
                scenario,
                url = "https://hdrezka.fi/series/test/100-test-series.html",
                html = duplicateTranslatorHtml(),
            )
            waitForTvKeys(scenario)
            waitForJs(scenario, 7000) {
                activeTranslatorSummary(scenario) == "80|Гоблин (реж. версия)"
            }
            assertTrue(
                evalNumber(scenario, "Number(window.__translatorSwitchCount)") >= 1.0,
            )
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 30.0) <= 2.5
            }
            assertEquals(
                "2",
                evalString(
                    scenario,
                    "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))",
                ),
            )
            assertNotNull(
                waitForPrefs(scenario, 2000) {
                    it?.translatorId == "80" && it.translatorLabel == "Гоблин (реж. версия)"
                },
            )
        } finally {
            scenario.close()
        }
    }

    @Test
    fun duplicateTranslatorIdSavedVariantMissingDoesNotMatchOtherSameId() {
        val store = LibraryStore(context)
        try {
            store.saveTranslatorPreference(PATH, "80", "Гоблин (реж. версия)", 10L)
        } finally {
            store.close()
        }
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            // В DOM остался только другой вариант с тем же ID=80.
            loadSynthetic(scenario, html = duplicateTranslatorHtml(includeSecond = false))
            waitForTvKeys(scenario)
            assertEquals(
                1.0,
                evalNumber(
                    scenario,
                    "document.querySelectorAll('.b-translator__item[data-translator_id=\"80\"]').length",
                ),
                0.0,
            )
            Thread.sleep(1800)
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            assertEquals(0.0, evalNumber(scenario, "Number(window.__translatorSwitchCount)"), 0.0)
            assertEquals(30.0, evalNumber(scenario, "Number(window.__state.time)"), 0.5)
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            assertEquals(
                "2",
                evalString(
                    scenario,
                    "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))",
                ),
            )
            val still = prefs()
            assertEquals("80", still?.translatorId)
            assertEquals("Гоблин (реж. версия)", still?.translatorLabel)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun duplicateTranslatorIdSiteDoesNotSwitchDoesNotSaveOrOverwritePreference() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, html = duplicateTranslatorHtml())
            waitForTvKeys(scenario)
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            evalJs(
                scenario,
                "window.__state.time=300;window.__state.paused=true;window.__state.ended=false;" +
                    "window.__translatorIgnoreClick=true;",
            )
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "80", "Гоблин (реж. версия)")
            }
            waitForJs(scenario, 3000) {
                evalString(scenario, "String(window.__translatorClickStarted)") == "true"
            }
            Thread.sleep(1400)
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            assertEquals(0.0, evalNumber(scenario, "Number(window.__translatorSwitchCount)"), 0.0)
            assertEquals(300.0, evalNumber(scenario, "Number(window.__state.time)"), 0.5)
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            assertNull(prefs())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun duplicateTranslatorIdStaleResponseAfterPageChangeNotSaved() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, html = duplicateTranslatorHtml())
            waitForTvKeys(scenario)
            evalJs(
                scenario,
                "window.__state.time=300;window.__state.paused=true;window.__state.ended=false;" +
                    "window.__translatorClickDelayMs=800;",
            )
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "80", "Гоблин (реж. версия)")
            }
            waitForJs(scenario, 3000) {
                evalString(scenario, "String(window.__translatorClickStarted)") == "true"
            }
            // Страница меняется до подтверждения переключения.
            loadSynthetic(
                scenario,
                url = "https://hdrezka.fi/series/test/100-test-series.html",
                html = duplicateTranslatorHtml(),
            )
            waitForTvKeys(scenario)
            Thread.sleep(1600)
            assertNull(prefs())
            assertEquals("80|Гоблин", activeTranslatorSummary(scenario))
            assertEquals(30.0, evalNumber(scenario, "Number(window.__state.time)"), 0.5)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun uniqueTranslatorIdStillWorksInDuplicateDomAndPreservesPlayback() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, html = duplicateTranslatorHtml())
            waitForTvKeys(scenario)
            evalJs(scenario, "window.__state.time=300;window.__state.paused=true;window.__state.ended=false;")
            scenario.onActivity { activity ->
                invoke(activity, "chooseTranslator", "56", "Дубляж")
            }
            val saved = waitForPrefs(scenario, 5000) {
                it?.translatorId == "56" && it.translatorLabel == "Дубляж"
            }
            assertNotNull(saved)
            waitForJs(scenario, 5000) {
                activeTranslatorSummary(scenario) == "56|Дубляж"
            }
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(window.__state.paused)").toBoolean() &&
                    Math.abs(evalNumber(scenario, "Number(window.__state.time)") - 300.0) <= 2.5
            }
            assertEquals(
                "2",
                evalString(
                    scenario,
                    "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))",
                ),
            )
        } finally {
            scenario.close()
        }
    }

    @Test
    fun subtitleChoiceSavedAppliedOffClearsBothLayersAndPersists() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            scenario.onActivity { activity ->
                val token = getPrivate(activity, "pageToken") as Long
                invoke(
                    activity, "chooseSubtitle",
                    JSONObject()
                        .put("mode", "track")
                        .put("id", "pjs:english")
                        .put("source", "playerjs")
                        .put("label", "English")
                        .put("language", "en"),
                    PATH, token,
                )
            }
            val saved = waitForPrefs(scenario, 6000) { it?.subtitleId == "pjs:english" }
            assertNotNull(saved)
            assertEquals("English", saved!!.subtitleLabel)
            assertEquals("en", saved.subtitleLanguage)
            assertFalse(saved.subtitleExplicitOff)
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(CDNPlayer.api('subtitle'))") == "English"
            }
            // Возврат на тот же материал (другое зеркало) применяет сохранённую дорожку.
            loadSynthetic(scenario, "https://hdrezka.fi/series/test/100-test-series.html")
            waitForTvKeys(scenario)
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(CDNPlayer.api('subtitle'))") == "English"
            }
            waitForNoPendingActions(scenario)
            assertEquals(
                "null",
                evalString(scenario, "String(document.getElementById('pjs_cdnplayer_subtitle').getAttribute('data-tv-sub-off'))"),
            )

            // Ручное «Выключено»: сохраняется для материала и убирает оба слоя.
            evalJs(scenario, "window.__nativeTracks[0].mode='showing';")
            scenario.onActivity { activity ->
                val token = getPrivate(activity, "pageToken") as Long
                invoke(activity, "chooseSubtitle", JSONObject().put("mode", "off"), PATH, token)
            }
            val off = waitForPrefs(scenario, 6000) { it?.subtitleExplicitOff == true }
            assertNotNull(off)
            assertEquals("", off!!.subtitleId)
            waitForJs(scenario, 4000) {
                evalString(scenario, "String(CDNPlayer.api('subtitle'))") == "откл."
            }
            assertEquals("disabled", evalString(scenario, "String(window.__nativeTracks[0].mode)"))
            assertEquals(
                "1",
                evalString(scenario, "String(document.getElementById('pjs_cdnplayer_subtitle').getAttribute('data-tv-sub-off'))"),
            )
            // Повторный возврат сохраняет именно «Выключено», а не выбор сайта (Русский).
            loadSynthetic(scenario, "https://hdrezka.ag/series/test/100-test-series.html")
            waitForTvKeys(scenario)
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(CDNPlayer.api('subtitle'))") == "откл."
            }
            assertEquals(
                "1",
                evalString(scenario, "String(document.getElementById('pjs_cdnplayer_subtitle').getAttribute('data-tv-sub-off'))"),
            )
            assertEquals("disabled", evalString(scenario, "String(window.__nativeTracks[0].mode)"))
            assertTrue(prefs()?.subtitleExplicitOff == true)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun subtitleDefaultLanguageAutoApplyAndOffControl() {
        SettingsStore(context).subtitleDefaultLanguage = "en"
        SettingsStore(context).subtitleAutoApply = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(CDNPlayer.api('subtitle'))") == "English"
            }
            assertTrue(prefs() == null || prefs()?.subtitleId.isNullOrEmpty())

            // Автоприменение выключено: выбор сайта (Русский) не меняется.
            SettingsStore(context).subtitleAutoApply = false
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            Thread.sleep(1600)
            assertEquals("Русский", evalString(scenario, "String(CDNPlayer.api('subtitle'))"))
            // Явный выбор пользователя при выключенном автоприменении всё равно сохраняется.
            scenario.onActivity { activity ->
                val token = getPrivate(activity, "pageToken") as Long
                invoke(
                    activity, "chooseSubtitle",
                    JSONObject()
                        .put("mode", "track")
                        .put("id", "pjs:українська")
                        .put("source", "playerjs")
                        .put("label", "Українська")
                        .put("language", "uk"),
                    PATH, token,
                )
            }
            Thread.sleep(800)
            assertEquals("uk", waitForPrefs(scenario, 4000) { it?.subtitleLanguage == "uk" }?.subtitleLanguage)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun preferencesApplyAfterEpisodeTransitionIdentityConfirmed() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).qualityPreference = "720"
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(CDNPlayer.api('quality'))") == "720p"
            }
            waitForNoPendingActions(scenario)
            // Переход на S01E02: новая серия сначала подтверждается, затем к ней
            // применяется предпочтение качества (720p), не запуская лишних циклов.
            scenario.onActivity { activity ->
                invoke(activity, "requestEpisodeTransitionFromNative", "next", null, true)
            }
            waitForJs(scenario, 6000) {
                evalString(scenario, "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))") == "2"
            }
            waitForJs(scenario, 7000) {
                evalString(scenario, "String(CDNPlayer.api('quality'))") == "720p"
            }
            waitForNoPendingActions(scenario)
            assertEquals("2", evalString(scenario, "String(document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id'))"))
            assertEquals("720p", evalString(scenario, "String(CDNPlayer.api('quality'))"))
            assertTrue(evalNumber(scenario, "Number(window.__state.qualityChanges)") >= 1.0)
            assertEquals(false, evalString(scenario, "String(window.__state.paused)").toBoolean())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun subtitleStylesAppliedFromSettingsToCueAndDomLayer() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            scenario.onActivity { activity ->
                val settings = SettingsStore(context)
                settings.subtitleScale = 125
                settings.subtitleBackground = "light"
                invoke(activity, "applyJsSettings")
            }
            waitForJs(scenario, 3000) {
                val css = evalString(scenario, "String(document.getElementById('__tv_cue_style').textContent)")
                css.contains("125%")
            }
            val css = evalString(scenario, "String(document.getElementById('__tv_cue_style').textContent)")
            assertTrue(css, css.contains("video::cue{font-size:125%!important;"))
            assertTrue(css, css.contains("background-color:rgba(255, 255, 255, 0.92)!important;"))
            assertTrue(css, css.contains("#pjs_cdnplayer_subtitle{font-size:17.5px!important;}"))
            assertEquals(
                "17.5px",
                evalString(scenario, "getComputedStyle(document.getElementById('pjs_cdnplayer_subtitle')).fontSize"),
            )
            assertEquals(
                "rgba(255, 255, 255, 0.92)",
                evalString(scenario, "getComputedStyle(document.querySelector('#pjs_cdnplayer_subtitle span')).backgroundColor"),
            )
        } finally {
            scenario.close()
        }
    }

    private companion object {
        const val PAGE_URL = "https://hdrezka-home.tv/series/test/100-test-series.html"
        const val PATH = "/series/test/100-test-series.html"

        fun duplicateTranslatorHtml(includeSecond: Boolean = true): String {
            var html = ACTIVITY_HTML.replace(
                "<div class=\"b-translator__item active\" data-translator_id=\"565\">TVShows</div>",
                "<div class=\"b-translator__item active\" data-translator_id=\"80\">Гоблин</div>",
            )
            val second = if (includeSecond) {
                "<div class=\"b-translator__item\" data-translator_id=\"80\">Гоблин   (реж.\nверсия)</div>"
            } else {
                ""
            }
            html = html.replace(
                "<div class=\"b-translator__item\" data-translator_id=\"56\">Дубляж</div>",
                second + "<div class=\"b-translator__item\" data-translator_id=\"56\">Дубляж</div>",
            )
            html = html.replace(
                "<li class=\"b-simple_episode__item active\" data-season_id=\"1\" data-episode_id=\"1\">Серия 1</li>",
                "<li class=\"b-simple_episode__item\" data-season_id=\"1\" data-episode_id=\"1\">Серия 1</li>",
            ).replace(
                "<li class=\"b-simple_episode__item\" data-season_id=\"1\" data-episode_id=\"2\">Серия 2</li>",
                "<li class=\"b-simple_episode__item active\" data-season_id=\"1\" data-episode_id=\"2\">Серия 2</li>",
            )
            return html
        }

        val ACTIVITY_HTML = """
            <!doctype html><html><head><title>Тестовый сериал</title>
            <meta property="og:image" content="https://static.hdrezka.ac/poster.jpg">
            <style>
              #player { position: relative; width: 640px; height: 360px; }
              #fakeGear { width: 36px; height: 36px; background: #333; display: block; }
              #subItems > div { width: 200px; height: 30px; }
            </style></head><body>
            <div class="b-content__main">
            <div data-post_id="100"></div>
            <div class="b-post__title">Тестовый сериал</div>
            <div class="b-post__info"><a href="/year/2020/">2020</a></div>
            <div class="b-translator__item active" data-translator_id="565">TVShows</div>
            <div class="b-translator__item" data-translator_id="56">Дубляж</div>
            <div class="b-simple_season__item active" data-tab_id="1">Сезон 1</div>
            <div id="simple-episodes-tabs"><ul id="simple-episodes-list-1" class="b-simple_episodes__list">
              <li class="b-simple_episode__item active" data-season_id="1" data-episode_id="1">Серия 1</li>
              <li class="b-simple_episode__item" data-season_id="1" data-episode_id="2">Серия 2</li>
            </ul></div>
            <div id="player">
              <div id="cdnplayer"><div id="oframecdnplayer">
                <video id="v"></video>
                <div id="pjs_cdnplayer_subtitle" style="position:absolute;width:100%;padding-left:10%;padding-right:10%;left:0px;color:rgb(255,255,255);text-align:center;display:block;bottom:90px;font-size:14px;"><span style="background-color:rgba(0, 0, 0, 0.7);color:#ffffff;padding:5px 10px;">Русский субтитр</span></div>
              </div></div>
              <div id="fakeGear" data-tv-control="1" data-tv-gear="1">⚙</div>
              <div id="cdnplayer_settings" style="display:none;visibility:hidden;position:relative;">
                <div id="subtitleRow" data-tv-control="1" style="display:block;width:200px;height:30px;cursor:pointer;">Субтитры <span id="activeSubLabel">Русский</span></div>
                <div id="subItems" style="display:none;">
                  <div f2id="0">Субтитры Параметры</div>
                  <div f2id="1" class="pjs-cdnplayer-active-menu">Русский</div>
                  <div f2id="2">Українська</div>
                  <div f2id="3">English</div>
                  <div f2id="4">откл.</div>
                </div>
              </div>
            </div>
            </div>
            <script>
            (function(){
              window.__messages=[];
              var v=document.getElementById('v');
              var state={time:30,dur:1000,paused:true,ended:false,ready:4,qualityChanges:0};
              window.__state=state;
              Object.defineProperty(v,'duration',{configurable:true,get:function(){return state.dur;}});
              Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return state.time;},set:function(x){state.time=Number(x)||0;}});
              Object.defineProperty(v,'paused',{configurable:true,get:function(){return state.paused;}});
              Object.defineProperty(v,'ended',{configurable:true,get:function(){return state.ended;}});
              Object.defineProperty(v,'readyState',{configurable:true,get:function(){return state.ready;}});
              v.play=function(){state.paused=false;state.ended=false;v.dispatchEvent(new Event('play'));return Promise.resolve();};
              v.pause=function(){state.paused=true;v.dispatchEvent(new Event('pause'));};
              var nativeTracks=[{kind:'subtitles',label:'Deutsch',language:'de',mode:'disabled'}];
              window.__nativeTracks=nativeTracks;
              Object.defineProperty(v,'textTracks',{configurable:true,value:nativeTracks});
              var qualitiesRaw=[
                '360p','480p','720p','1080p',
                '<span class="pjs-prem-quality">1080p Ultra<img src=""></span>'
              ];
              window.__qualitiesRaw=qualitiesRaw;
              var qIndex=1;
              var pjsSubtitles=['Русский','Українська','English'];
              var pjsActiveSub='Русский';
              window.__pjsSubtitlesDisabled=false;
              window.CDNPlayer={api:function(cmd,val){
                if(cmd==='qualities') return window.__qualitiesRaw;
                if(cmd==='quality'){
                  if(arguments.length>=2){
                    if(typeof val==='number' && val>=0 && val<qualitiesRaw.length){
                      qIndex=val; state.qualityChanges++;
                      state.time=0; state.paused=false; state.ended=false; state.ready=0;
                      window.setTimeout(function(){ state.ready=4; },80);
                    }
                    return;
                  }
                  return (qIndex>=0&&qIndex<qualitiesRaw.length)?qualitiesRaw[qIndex]:'';
                }
                if(cmd==='subtitles'){ return window.__pjsSubtitlesDisabled?undefined:pjsSubtitles.slice(); }
                if(cmd==='subtitle'){ return window.__pjsSubtitlesDisabled?undefined:pjsActiveSub; }
                if(cmd==='seek'){ state.time=Number(val)||0; return true; }
                if(cmd==='play'){ state.paused=false; return true; }
                if(cmd==='pause'){ state.paused=true; return true; }
                return undefined;
              }};
              var settings=document.getElementById('cdnplayer_settings');
              var subItems=document.getElementById('subItems');
              function hideSettings(){settings.style.display='none';settings.style.visibility='hidden';subItems.style.display='none';}
              function showSettings(){settings.style.display='block';settings.style.visibility='visible';}
              document.getElementById('fakeGear').addEventListener('click',function(){
                if(settings.style.visibility==='visible') hideSettings(); else showSettings();
              });
              document.getElementById('subtitleRow').addEventListener('click',function(){ subItems.style.display='block'; });
              var items=subItems.querySelectorAll('[f2id]');
              for(var i=0;i<items.length;i++){
                items[i].addEventListener('click',function(){
                  var label=(this.innerText||'').trim();
                  if(label==='Параметры'||label.indexOf('Субтитры Параметры')===0)return;
                  for(var j=0;j<items.length;j++)items[j].classList.remove('pjs-cdnplayer-active-menu');
                  this.classList.add('pjs-cdnplayer-active-menu');
                  document.getElementById('activeSubLabel').innerText=label;
                  var layer=document.getElementById('pjs_cdnplayer_subtitle');
                  if(label==='откл.'){
                    pjsActiveSub='откл.'; layer.innerHTML='';
                  } else {
                    pjsActiveSub=label; layer.innerHTML='';
                    var sp=document.createElement('span');
                    sp.setAttribute('style','background-color:rgba(0, 0, 0, 0.7);color:#ffffff;padding:5px 10px;');
                    sp.textContent=label+' субтитр'; layer.appendChild(sp);
                  }
                  hideSettings();
                });
              }
              var translators=document.querySelectorAll('.b-translator__item');
              window.__translatorSwitchCount=0;
              window.__translatorClickStarted=false;
              window.__translatorClickDelayMs=150;
              window.__translatorIgnoreClick=false;
              for(var t=0;t<translators.length;t++){
                translators[t].addEventListener('click',function(){
                  var el=this;
                  window.__translatorClickStarted=true;
                  if(window.__translatorIgnoreClick) return;
                  if(el.classList.contains('active')) return;
                  for(var x=0;x<translators.length;x++)translators[x].classList.add('disabled');
                  var target=el;
                  var delay=Number(window.__translatorClickDelayMs)||150;
                  window.setTimeout(function(){
                    window.__translatorSwitchCount++;
                    for(var x2=0;x2<translators.length;x2++){
                      translators[x2].classList.remove('disabled'); translators[x2].classList.remove('active');
                    }
                    target.classList.add('active');
                    state.time=0; state.paused=false; state.ended=false;
                  },delay);
                });
              }
              var episodes=document.querySelectorAll('.b-simple_episode__item');
              for(var e=0;e<episodes.length;e++){
                episodes[e].addEventListener('click',function(){
                  for(var k=0;k<episodes.length;k++)episodes[k].classList.remove('active');
                  this.classList.add('active');
                  qIndex=1; state.qualityChanges=0;
                  state.time=0; state.paused=false; state.ended=false;
                });
              }
            })();
            </script>
            </body></html>
        """
    }
}
