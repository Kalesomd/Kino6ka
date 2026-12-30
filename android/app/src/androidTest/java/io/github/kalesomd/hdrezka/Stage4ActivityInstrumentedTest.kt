package io.github.kalesomd.hdrezka

import android.content.Context
import android.view.View
import android.webkit.WebView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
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

/**
 * Инструментальные проверки FR-18/FR-19 на Activity с изолированным тестовым
 * документом (управляемое <video>, DOM серий/сезонов/переводов). Дедлайны
 * таймера для тестов ускоряются записью в hdrezka_settings; системное время
 * устройства не меняется.
 */
@RunWith(AndroidJUnit4::class)
class Stage4ActivityInstrumentedTest {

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

    private fun writeTimerPrefs(mode: String, minutes: Int, deadlineMs: Long, path: String) {
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit()
            .putString("sleep_timer_mode", mode)
            .putInt("sleep_timer_minutes", minutes)
            .putLong("sleep_timer_deadline_ms", deadlineMs)
            .putString("sleep_timer_path", path)
            .apply()
    }

    private fun loadSynthetic(scenario: ActivityScenario<MainActivity>, url: String = PAGE_URL, html: String = SERIES_HTML) {
        scenario.onActivity { activity ->
            val web = activity.findViewById<WebView>(R.id.web_view)
            web.stopLoading()
            web.loadDataWithBaseURL(url, html, "text/html", "UTF-8", null)
        }
    }

    private fun waitFor(scenario: ActivityScenario<MainActivity>, timeoutMs: Long = 9000, predicate: (MainActivity) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            var ok = false
            scenario.onActivity { activity -> ok = predicate(activity) }
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("Condition not met in time")
    }

    private fun waitForLibrary(scenario: ActivityScenario<MainActivity>) {
        waitFor(scenario) { getPrivate(it, "libraryReady") == true }
    }

    @Volatile
    private var testShimActive = false

    private fun waitForTvKeys(
        scenario: ActivityScenario<MainActivity>,
        expectedPath: String = PATH,
        expectedTitle: String = "Тестовый сериал",
    ) {
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            val value = evalRaw(
                scenario,
                "String(location.pathname==='$expectedPath' && document.title==='$expectedTitle' && typeof window.__tvRequestEpisodeTransition === 'function' && typeof window.__tvPlaybackSnapshot === 'function')",
            )
            if (value.contains("true")) {
                // На WebView < 84 (API 28) нет WebMessageListener: в синтетическом
                // документе loadDataWithBaseURL onJsPrompt сообщает about:blank и
                // штатный origin-guard его отклоняет. Для теста ставим локальный
                // шим tvHost и пересылаем сообщения в те же приватные обработчики
                // MainActivity; реальный мост проверяется на живом сайте API 28.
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

    private fun waitForJsContains(scenario: ActivityScenario<MainActivity>, js: String, needle: String, timeoutMs: Long = 6000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val value = evalString(scenario, js)
            if (value.contains(needle)) return
            Thread.sleep(100)
        }
        throw AssertionError("JS condition '$js' did not contain '$needle'")
    }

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

    private fun history(season: String, episode: String): HistoryRecord? {
        val store = LibraryStore(context)
        return try {
            store.findHistoryByKey("card:series:id:100", season, episode)
        } finally {
            store.close()
        }
    }

    private fun waitForHistory(season: String, episode: String, timeoutMs: Long = 5000): HistoryRecord? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val record = history(season, episode)
            if (record != null) return record
            Thread.sleep(100)
        }
        return null
    }

    private fun filmHistory(): HistoryRecord? {
        val store = LibraryStore(context)
        return try {
            store.findHistoryByKey("card:films:id:200", "", "")
        } finally {
            store.close()
        }
    }

    private fun waitForFilmHistory(timeoutMs: Long = 5000): HistoryRecord? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val record = filmHistory()
            if (record != null) return record
            Thread.sleep(100)
        }
        return null
    }

    private fun saveSeriesHistory(
        season: String,
        episode: String,
        time: Int,
        duration: Int,
        ended: Boolean = false,
    ): HistoryRecord? {
        val store = LibraryStore(context)
        return try {
            store.saveProgress(
                meta = CardMeta(
                    kind = "series",
                    path = PATH,
                    contentId = "100",
                    title = "Тестовый сериал",
                    year = 2020,
                    posterUrl = "https://static.hdrezka.ac/poster.jpg",
                ),
                season = season,
                episode = episode,
                translator = "56",
                translatorName = "Дубляж",
                subtitle = "",
                timeSec = time,
                durationSec = duration,
                ended = ended,
            )
        } finally {
            store.close()
        }
    }

    private fun historyCount(): Int {
        val store = LibraryStore(context)
        return try {
            store.countHistory()
        } finally {
            store.close()
        }
    }

    private fun installFailHistoryTriggers() {
        val store = LibraryStore(context)
        try {
            val db = store.writableDatabase
            db.execSQL("DROP TRIGGER IF EXISTS test_fail_history_update")
            db.execSQL("DROP TRIGGER IF EXISTS test_fail_history_insert")
            db.execSQL(
                "CREATE TRIGGER test_fail_history_update BEFORE UPDATE ON history " +
                    "BEGIN SELECT RAISE(ABORT, 'test_save_failure'); END",
            )
            db.execSQL(
                "CREATE TRIGGER test_fail_history_insert BEFORE INSERT ON history " +
                    "BEGIN SELECT RAISE(ABORT, 'test_save_failure'); END",
            )
        } finally {
            store.close()
        }
    }

    private fun dropFailHistoryTriggers() {
        val store = LibraryStore(context)
        try {
            val db = store.writableDatabase
            db.execSQL("DROP TRIGGER IF EXISTS test_fail_history_update")
            db.execSQL("DROP TRIGGER IF EXISTS test_fail_history_insert")
        } finally {
            store.close()
        }
    }

    private fun postHostMessage(scenario: ActivityScenario<MainActivity>, payload: JSONObject) {
        val text = JSONObject.quote(payload.toString())
        evalRaw(
            scenario,
            "(function(){try{if(window.tvHost&&typeof window.tvHost.postMessage==='function'){" +
                "window.tvHost.postMessage($text);return 'sent';}return 'no';}catch(e){return 'err';}})()",
        )
        drainTestMessages(scenario)
    }

    @Test
    fun timerDeadlinePausesMainVideoBadgeVisibleAndClears() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            evalJs(scenario, "window.__setPaused(false);")
            val deadline = System.currentTimeMillis() + 1800L
            writeTimerPrefs(SleepTimerRules.MODE_MINUTES, 5, deadline, PATH)
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", PAGE_URL, true, true)
                val badge = activity.findViewById<TextView>(R.id.sleep_timer_badge)
                assertEquals(View.VISIBLE, badge.visibility)
                assertTrue(badge.text.toString(), badge.text.toString().contains("5 мин"))
                assertTrue(badge.text.toString(), Regex("\\d{2}:\\d{2}").containsMatchIn(badge.text.toString()))
            }
            assertTrue(SettingsStore(context).sleepTimerState().active)
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            waitFor(scenario) {
                activity -> activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.GONE
            }
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            assertEquals(true, evalString(scenario, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
            // Автозапуск после истечения снова ставится на паузу, пока пользователь явно не нажал play.
            evalJs(scenario, "window.__state.paused=false; document.getElementById('v').dispatchEvent(new Event('play'));")
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            // Явное действие пользователя снимает sleep-stop.
            evalJs(scenario, "window.__tvMedia('play');")
            assertEquals(false, evalString(scenario, "String(window.__state.paused)").toBoolean())
            assertEquals(false, evalString(scenario, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun timerEndOfItemBlocksAutoNextAndClearsTimer() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).autoNextSeason = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            assertTrue(SettingsStore(context).setSleepTimerEnd(PATH))
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", PAGE_URL, true, true)
            }
            assertTrue(evalString(scenario, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean() == false)
            waitFor(scenario) { (it.findViewById<View>(R.id.sleep_timer_badge)).visibility == View.VISIBLE }
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            Thread.sleep(900)
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("1", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            val rec = waitForHistory("1", "1")
            assertNotNull(rec)
            assertTrue(rec!!.finished)
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun autoNextDisabledByDefaultSavesFinishedWithoutSwitch() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            assertFalse(SettingsStore(context).autoNextEpisode)
            assertFalse(SettingsStore(context).autoNextSeason)
            evalJs(scenario, "window.__endMain();")
            val rec = waitForHistory("1", "1")
            assertNotNull(rec)
            assertTrue(rec!!.finished)
            assertEquals("1", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertNull(history("1", "2"))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun autoNextEpisodeSwitchesOncePreservesTranslatorAndCreatesEpisodeHistory() {
        SettingsStore(context).autoNextEpisode = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            evalJs(scenario, "window.__endMain();")
            waitForJsContains(
                scenario,
                "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')",
                "2",
                8000,
            )
            assertEquals(1, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("56", evalString(scenario, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            waitForJsContains(scenario, "String(window.__state.paused)", "false", 6000)
            assertEquals(false, evalString(scenario, "String(window.__state.paused)").toBoolean())
            val first = waitForHistory("1", "1")
            assertNotNull(first)
            assertTrue(first!!.finished)
            assertEquals("series", first.kind)
            assertEquals(PATH, first.path)
            assertEquals("1", first.season)
            assertEquals("1", first.episode)
            // Новая серия получает собственную запись только после прогресса.
            Thread.sleep(600)
            assertNull(history("1", "2"))
            evalJs(scenario, "window.__state.time=120; window.__tvSendProgress(true);")
            val second = waitForHistory("1", "2")
            assertNotNull(second)
            assertFalse(second!!.finished)
            assertEquals(120, second.timeSec)
            assertEquals("56", second.translator)
            // Повторные/запоздавшие ended не дают второго перехода.
            Thread.sleep(1200)
            assertEquals(1, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("2", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun seasonBoundaryRequiresSeparateSetting() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).autoNextSeason = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            // Ставим последнюю серию первого сезона (S01E03).
            evalJs(
                scenario,
                "(function(){var eps=document.querySelectorAll('.b-simple_episode__item');" +
                    "for(var i=0;i<eps.length;i++){eps[i].classList.remove('active');" +
                    "if(eps[i].getAttribute('data-season_id')==='1'&&eps[i].getAttribute('data-episode_id')==='3')eps[i].classList.add('active');}" +
                    "window.__tvSendCardMeta(true);return true;})()",
            )
            waitForJsContains(
                scenario,
                "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')",
                "3",
                3000,
            )
            Thread.sleep(300)
            evalJs(scenario, "window.__endMain();")
            Thread.sleep(1200)
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("3", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertNotNull(waitForHistory("1", "3"))
            // Включаем отдельную настройку сезона и повторяем завершение после явного перезапуска.
            SettingsStore(context).autoNextSeason = true
            evalJs(scenario, "window.__tvStartOver();")
            Thread.sleep(700)
            evalJs(scenario, "window.__endMain();")
            waitForJsContains(
                scenario,
                "(document.querySelector('.b-simple_episode__item.active')||{getAttribute:function(){return '';}}).getAttribute('data-season_id')",
                "2",
                8000,
            )
            assertEquals(1, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("1", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun timerExpiresWhileStoppedAndReappliesAfterResume() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            // На паузе таймер всё равно идёт по дедлайну; после HOME/возврата
            // авто-возобновление WebView не должно запустить видео.
            evalJs(scenario, "window.__setPaused(true);")
            val deadline = System.currentTimeMillis() + 1500L
            writeTimerPrefs(SleepTimerRules.MODE_MINUTES, 5, deadline, PATH)
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", PAGE_URL, true, true)
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            Thread.sleep(2300)
            // Пока процесс жив, нативный опрос должен сработать даже в фоне.
            waitFor(scenario, 4000) { !SettingsStore(context).sleepTimerState().active }
            scenario.moveToState(Lifecycle.State.RESUMED)
            Thread.sleep(900)
            assertFalse(SettingsStore(context).sleepTimerState().active)
            evalJs(scenario, "window.__state.paused=false; document.getElementById('v').dispatchEvent(new Event('play'));")
            assertEquals(true, evalString(scenario, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun activityRecreatePreservesDeadlineAndBadgeUntilExpiry() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            val deadline = System.currentTimeMillis() + 3500L
            writeTimerPrefs(SleepTimerRules.MODE_MINUTES, 5, deadline, PATH)
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", PAGE_URL, true, true)
                assertEquals(
                    deadline,
                    SettingsStore(context).sleepTimerState().deadlineMs,
                )
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            scenario.recreate()
            assertTrue(SettingsStore(context).sleepTimerState().active)
            assertEquals(deadline, SettingsStore(context).sleepTimerState().deadlineMs)
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            waitFor(scenario, 6000) { !SettingsStore(context).sleepTimerState().active }
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun timerSurvivesSameTitleMirrorLoadAndClearsOnOtherPage() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            val deadline = System.currentTimeMillis() + 60_000L
            writeTimerPrefs(SleepTimerRules.MODE_MINUTES, 5, deadline, PATH)
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", PAGE_URL, true, true)
            }
            assertTrue(SettingsStore(context).sleepTimerState().active)
            // Другое зеркало с тем же каноническим путём (как после ручной смены зеркала).
            loadSynthetic(scenario, "https://hdrezka.fi/series/test/100-test-series.html", SERIES_HTML)
            waitForTvKeys(scenario)
            assertTrue(SettingsStore(context).sleepTimerState().active)
            assertEquals(deadline, SettingsStore(context).sleepTimerState().deadlineMs)
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            // Переход на другую карточку отменяет таймер и убирает индикатор.
            loadSynthetic(
                scenario,
                "https://hdrezka-home.tv/series/test/101-other-series.html",
                SERIES_HTML,
            )
            waitFor(scenario, 6000) { !SettingsStore(context).sleepTimerState().active }
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun expiredDeadlineIsAppliedWhenTitlePageLoads() {
        // Имитация холодного старта на ту же карточку с уже просроченным дедлайном.
        SettingsStore(context).startDestination = StartDestination.LAST_PAGE
        SettingsStore(context).lastRoute = PATH
        writeTimerPrefs(
            SleepTimerRules.MODE_MINUTES,
            5,
            System.currentTimeMillis() - 1000L,
            PATH,
        )
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            Thread.sleep(700)
            assertEquals(true, evalString(scenario, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun filmSleepTimerEndClearsOnMainEndedAndDuplicateIsIgnored() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).autoNextSeason = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, FILM_URL, FILM_HTML)
            waitForTvKeys(scenario, FILM_PATH, FILM_TITLE)
            assertTrue(SettingsStore(context).setSleepTimerEnd(FILM_PATH))
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", FILM_URL, true, true)
            }
            waitFor(scenario) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.VISIBLE
            }
            assertTrue(SettingsStore(context).sleepTimerState().active)
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            waitFor(scenario, 3000) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.GONE
            }
            assertEquals(true, evalString(scenario, "String(window.__state.ended)").toBoolean())
            assertEquals(true, evalString(scenario, "String(window.__state.paused)").toBoolean())
            // Существующее сохранение прогресса фильма (через progress/ended) сохранено.
            val rec = waitForFilmHistory()
            assertNotNull(rec)
            assertTrue(rec!!.finished)
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())

            // Повторный ended того же завершённого видео и запоздалая доставка
            // mainEnded не должны снимать новый таймер или менять состояние.
            assertTrue(SettingsStore(context).setSleepTimerEnd(FILM_PATH))
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", FILM_URL, true, true)
            }
            waitFor(scenario) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.VISIBLE
            }
            evalJs(scenario, "window.__endMain();")
            Thread.sleep(400)
            assertTrue(SettingsStore(context).sleepTimerState().active)
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            val pageToken = evalString(scenario, "String(window.__tvPageToken || 0)").toLongOrNull() ?: 0L
            val duplicate = JSONObject()
                .put("type", "mainEnded")
                .put("url", FILM_URL)
                .put("title", FILM_TITLE)
                .put("content_id", "200")
                .put("kind", "films")
                .put("season", "")
                .put("episode", "")
                .put("translator", "")
                .put("time", 3500)
                .put("duration", 3500)
                .put("ended", true)
                .put("mainVideo", true)
                .put("episodic", false)
                .put("sleepStopped", false)
                .put("pageToken", pageToken)
            postHostMessage(scenario, duplicate)
            Thread.sleep(600)
            assertTrue(SettingsStore(context).sleepTimerState().active)
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun trailerEndedDoesNotClearFilmSleepTimer() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, FILM_URL, FILM_HTML)
            waitForTvKeys(scenario, FILM_PATH, FILM_TITLE)
            assertTrue(SettingsStore(context).setSleepTimerEnd(FILM_PATH))
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", FILM_URL, true, true)
            }
            waitFor(scenario) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.VISIBLE
            }
            evalJs(scenario, "window.__endTrailer();")
            Thread.sleep(600)
            assertTrue(SettingsStore(context).sleepTimerState().active)
            assertEquals(false, evalString(scenario, "String(window.__state.ended)").toBoolean())
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
            // Завершение именно основного видео снимает таймер.
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.sleep_timer_badge).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun featureLengthDocumentaryWithoutEpisodesClearsEndTimer() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario, DOCUMENTARY_URL, FILM_HTML)
            waitForTvKeys(scenario, DOCUMENTARY_PATH, FILM_TITLE)
            assertTrue(SettingsStore(context).setSleepTimerEnd(DOCUMENTARY_PATH))
            scenario.onActivity { activity ->
                invoke(activity, "reconcileSleepTimerWithPage", DOCUMENTARY_URL, true, true)
            }
            waitFor(scenario) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.VISIBLE
            }
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 5000) { !SettingsStore(context).sleepTimerState().active }
            waitFor(scenario, 3000) { activity ->
                activity.findViewById<View>(R.id.sleep_timer_badge).visibility == View.GONE
            }
            assertEquals(true, evalString(scenario, "String(window.__state.ended)").toBoolean())
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun autoNextStopsWhenSaveReturnsNullAndPreservesRecord() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).resumeEnabled = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            val before = saveSeriesHistory("1", "1", 100, 3500)
            assertNotNull(before)
            assertFalse(before!!.finished)
            // time=0 при ended: PlaybackTracker.onProgress возвращает null (shouldSave=false).
            evalJs(scenario, "window.__endMainAt(0);")
            waitFor(scenario, 5000) { activity ->
                getPrivate(activity, "handledEndedKey") != null &&
                    getPrivate(activity, "endedProcessingKey") == null
            }
            Thread.sleep(500)
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("1", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            val after = history("1", "1")
            assertNotNull(after)
            assertFalse(after!!.finished)
            assertEquals(100, after.timeSec)
            assertNull(history("1", "2"))
        } finally {
            scenario.close()
        }
    }

    @Test
    fun autoNextStopsWhenSaveThrowsAndPreservesOldRecord() {
        SettingsStore(context).autoNextEpisode = true
        SettingsStore(context).resumeEnabled = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            val before = saveSeriesHistory("1", "1", 100, 3500)
            assertNotNull(before)
            installFailHistoryTriggers()
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 5000) { activity ->
                getPrivate(activity, "handledEndedKey") != null &&
                    getPrivate(activity, "endedProcessingKey") == null &&
                    getPrivate(activity, "libraryDbErrorShown") == true
            }
            Thread.sleep(500)
            assertEquals(0, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("1", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            val after = history("1", "1")
            assertNotNull(after)
            assertFalse(after!!.finished)
            assertEquals(100, after.timeSec)
            assertNull(history("1", "2"))
        } finally {
            dropFailHistoryTriggers()
            scenario.close()
        }
    }

    @Test
    fun autoNextWorksWithoutHistoryWhenResumeDisabled() {
        SettingsStore(context).resumeEnabled = false
        SettingsStore(context).autoNextEpisode = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            evalJs(scenario, "window.__endMain();")
            waitForJsContains(
                scenario,
                "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')",
                "2",
                8000,
            )
            assertEquals(1, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("56", evalString(scenario, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            Thread.sleep(400)
            assertNull(history("1", "1"))
            assertNull(history("1", "2"))
            assertEquals(0, historyCount())
            // Последующий прогресс новой серии при resumeEnabled=false тоже не создаёт историю.
            evalJs(scenario, "window.__state.time=120; window.__tvSendProgress(true);")
            Thread.sleep(500)
            assertNull(history("1", "2"))
            assertEquals(0, historyCount())
        } finally {
            scenario.close()
        }
    }

    @Test
    fun lateSaveResultOfPreviousEpisodeDoesNotStartTransition() {
        SettingsStore(context).autoNextEpisode = true
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForLibrary(scenario)
            loadSynthetic(scenario)
            waitForTvKeys(scenario)
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            var executor: java.util.concurrent.ExecutorService? = null
            scenario.onActivity { activity ->
                val ex = getPrivate(activity, "libraryExecutor") as java.util.concurrent.ExecutorService
                executor = ex
                ex.execute {
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            }
            assertNotNull(executor)
            assertTrue(started.await(2, TimeUnit.SECONDS))
            evalJs(scenario, "window.__endMain();")
            waitFor(scenario, 3000) { getPrivate(it, "endedProcessingKey") != null }
            // Пока сохранение старой серии заблокировано, пользователь вручную
            // переключается на S01E02; identity эпизода меняется.
            evalJs(
                scenario,
                "(function(){var item=document.querySelector('.b-simple_episode__item[data-season_id=\"1\"][data-episode_id=\"2\"]');" +
                    "if(item)item.click();window.__tvSendCardMeta(true);return !!item;})()",
            )
            waitFor(scenario, 3000) { activity ->
                val key = getPrivate(activity, "currentPlaybackIdentityKey") as? String
                key != null && key.endsWith("|1|2|56")
            }
            release.countDown()
            val first = waitForHistory("1", "1", 6000)
            assertNotNull(first)
            assertTrue(first!!.finished)
            Thread.sleep(700)
            // Запоздалый результат сохранения S01E01 не должен запускать переход.
            assertEquals(1, evalString(scenario, "String(window.__episodeClicks)").toInt())
            assertEquals("2", evalString(scenario, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals(false, getPrivateFromScenario(scenario, "autoNextInFlight"))
            assertNull(getPrivateFromScenario(scenario, "handledEndedKey"))
            assertNull(history("1", "3"))
        } finally {
            scenario.close()
        }
    }

    private fun getPrivateFromScenario(scenario: ActivityScenario<MainActivity>, name: String): Any? {
        var value: Any? = null
        scenario.onActivity { activity -> value = getPrivate(activity, name) }
        return value
    }

    private companion object {
        const val PAGE_URL = "https://hdrezka-home.tv/series/test/100-test-series.html"
        const val PATH = "/series/test/100-test-series.html"
        const val FILM_URL = "https://hdrezka-home.tv/films/test/200-test-film.html"
        const val FILM_PATH = "/films/test/200-test-film.html"
        const val DOCUMENTARY_URL = "https://hdrezka-home.tv/documentaries/test/201-test-doc.html"
        const val DOCUMENTARY_PATH = "/documentaries/test/201-test-doc.html"
        const val FILM_TITLE = "Матрица"

        val SERIES_HTML = """
            <!doctype html><html><head><title>Тестовый сериал</title>
            <meta property="og:image" content="https://static.hdrezka.ac/poster.jpg"></head><body>
            <div data-post_id="100"></div>
            <div class="b-post__title">Тестовый сериал</div>
            <div class="b-post__info"><a href="/year/2020/">2020</a></div>
            <div class="b-translator__item active" data-translator_id="56">Дубляж</div>
            <div class="b-translator__item" data-translator_id="80">Гоблин</div>
            <div class="b-simple_season__item active" data-tab_id="1">Сезон 1</div>
            <div class="b-simple_season__item" data-tab_id="2">Сезон 2</div>
            <div id="simple-episodes-tabs">
              <ul id="simple-episodes-list-1" class="b-simple_episodes__list">
                <li class="b-simple_episode__item active" data-season_id="1" data-episode_id="1">Серия 1</li>
                <li class="b-simple_episode__item" data-season_id="1" data-episode_id="2">Серия 2</li>
                <li class="b-simple_episode__item" data-season_id="1" data-episode_id="3">Серия 3</li>
              </ul>
              <ul id="simple-episodes-list-2" class="b-simple_episodes__list">
                <li class="b-simple_episode__item" data-season_id="2" data-episode_id="1">Серия 1</li>
              </ul>
            </div>
            <div id="player"><div id="cdnplayer"><video id="v"></video></div></div>
            <script>
            (function(){
              var v=document.getElementById('v');
              var state={time:10,dur:3500,paused:true,ended:false};
              window.__state=state;
              Object.defineProperty(v,'duration',{configurable:true,get:function(){return state.dur;}});
              Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return state.time;},set:function(x){state.time=Number(x)||0;}});
              Object.defineProperty(v,'paused',{configurable:true,get:function(){return state.paused;}});
              Object.defineProperty(v,'ended',{configurable:true,get:function(){return state.ended;}});
              Object.defineProperty(v,'readyState',{configurable:true,get:function(){return 4;}});
              v.play=function(){state.paused=false;state.ended=false;v.dispatchEvent(new Event('play'));return Promise.resolve();};
              v.pause=function(){state.paused=true;v.dispatchEvent(new Event('pause'));};
              window.__setPaused=function(p){state.paused=!!p;};
              window.__endMain=function(){
                state.time=state.dur;state.ended=true;state.paused=true;
                v.dispatchEvent(new Event('ended'));
              };
              window.__endMainAt=function(t){
                state.time=Number(t)||0;state.ended=true;state.paused=true;
                v.dispatchEvent(new Event('ended'));
              };
              window.CDNPlayer={api:function(cmd){
                if(cmd==='play'){v.play();}
                if(cmd==='pause'){v.pause();}
                return true;
              }};
              window.__episodeClicks=0;
              document.getElementById('simple-episodes-tabs').addEventListener('click',function(e){
                var el=e.target;
                while(el&&el!==this&&!(el.classList&&el.classList.contains('b-simple_episode__item')))el=el.parentElement;
                if(!el||el===this)return;
                window.__episodeClicks++;
                var all=document.querySelectorAll('.b-simple_episode__item');
                for(var i=0;i<all.length;i++)all[i].classList.remove('active');
                el.classList.add('active');
                state.time=0;state.ended=false;state.paused=true;
              });
            })();
            </script>
            </body></html>
        """

        val FILM_HTML = """
            <!doctype html><html><head><title>Матрица</title>
            <meta property="og:image" content="https://static.hdrezka.ac/poster.jpg"></head><body>
            <div data-post_id="200"></div>
            <div class="b-post__title">Матрица</div>
            <div class="b-post__info"><a href="/year/1999/">1999</a></div>
            <div id="player"><div id="cdnplayer"><video id="v"></video></div></div>
            <div id="trailer"><video id="tv"></video></div>
            <script>
            (function(){
              var v=document.getElementById('v');
              var state={time:10,dur:3500,paused:true,ended:false};
              window.__state=state;
              Object.defineProperty(v,'duration',{configurable:true,get:function(){return state.dur;}});
              Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return state.time;},set:function(x){state.time=Number(x)||0;}});
              Object.defineProperty(v,'paused',{configurable:true,get:function(){return state.paused;}});
              Object.defineProperty(v,'ended',{configurable:true,get:function(){return state.ended;}});
              Object.defineProperty(v,'readyState',{configurable:true,get:function(){return 4;}});
              v.play=function(){state.paused=false;state.ended=false;v.dispatchEvent(new Event('play'));return Promise.resolve();};
              v.pause=function(){state.paused=true;v.dispatchEvent(new Event('pause'));};
              window.__setPaused=function(p){state.paused=!!p;};
              window.__endMain=function(){
                state.time=state.dur;state.ended=true;state.paused=true;
                v.dispatchEvent(new Event('ended'));
              };
              var tv=document.getElementById('tv');
              Object.defineProperty(tv,'ended',{configurable:true,get:function(){return !!tv.__ended;}});
              Object.defineProperty(tv,'paused',{configurable:true,get:function(){return true;}});
              window.__endTrailer=function(){tv.__ended=true;tv.dispatchEvent(new Event('ended'));};
              window.CDNPlayer={api:function(cmd){
                if(cmd==='play'){v.play();}
                if(cmd==='pause'){v.pause();}
                return true;
              }};
              window.__episodeClicks=0;
            })();
            </script>
            </body></html>
        """
    }
}
