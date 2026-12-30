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
class Stage5WebViewInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @SuppressLint("SetJavaScriptEnabled")
    private fun loadPage(): WebView {
        var web: WebView? = null
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val w = WebView(context)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (view != null) loaded.countDown()
                }
            }
            w.loadDataWithBaseURL(
                "https://hdrezka-home.tv/series/test/100-test-series.html",
                PAGE_HTML,
                "text/html",
                "UTF-8",
                null,
            )
            web = w
        }
        assertTrue("page load", loaded.await(10, TimeUnit.SECONDS))
        eval(web!!, SETUP_JS)
        val script = context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
        eval(web!!, "window.__tvSettings=$TV_CONFIG;window.__tvPageToken=31;\n$script")
        return web!!
    }

    private fun destroy(web: WebView) {
        instrumentation.runOnMainSync { web.destroy() }
    }

    @Test
    fun playerInfoReportsRealOptionsAndAllTracks() {
        val web = loadPage()
        try {
            val info = JSONObject(evalString(web, "JSON.stringify(window.__tvPlayerInfo())"))
            assertEquals("480p", info.getString("quality"))
            assertTrue(info.getBoolean("qualitiesValid"))
            val qualities: JSONArray = info.getJSONArray("qualities")
            assertEquals(5, qualities.length())
            assertEquals("360p", qualities.getJSONObject(0).getString("label"))
            assertEquals("1080p Ultra", qualities.getJSONObject(4).getString("label"))
            assertTrue(qualities.getJSONObject(4).getBoolean("premium"))
            assertTrue(qualities.getJSONObject(1).getBoolean("active"))

            val translators: JSONArray = info.getJSONArray("translators")
            assertEquals(4, translators.length())
            assertEquals("TVShows", translators.getJSONObject(0).getString("label"))
            assertEquals("565", translators.getJSONObject(0).getString("id"))
            assertTrue(translators.getJSONObject(0).getBoolean("active"))
            assertEquals("Дубляж", translators.getJSONObject(1).getString("label"))
            assertFalse(translators.getJSONObject(1).getBoolean("active"))
            assertEquals("80", translators.getJSONObject(2).getString("id"))
            assertEquals("Гоблин", translators.getJSONObject(2).getString("label"))
            assertEquals("80", translators.getJSONObject(3).getString("id"))
            assertEquals("Гоблин (реж. версия)", translators.getJSONObject(3).getString("label"))

            // API PlayerJS (Русский/Українська/English) + нативная дорожка Deutsch.
            val subs: JSONArray = info.getJSONArray("subtitles")
            assertEquals(4, subs.length())
            val byId = HashMap<String, JSONObject>()
            for (i in 0 until subs.length()) {
                val item = subs.getJSONObject(i)
                byId[item.getString("id")] = item
            }
            assertEquals("ru", byId["pjs:русский"]!!.getString("language"))
            assertTrue(byId["pjs:русский"]!!.getBoolean("active"))
            assertEquals("uk", byId["pjs:українська"]!!.getString("language"))
            assertEquals("en", byId["pjs:english"]!!.getString("language"))
            val native = byId["native:de:deutsch"]!!
            assertEquals("native", native.getString("source"))
            assertEquals("de", native.getString("language"))
            assertFalse(native.getBoolean("active"))
            assertFalse(info.getBoolean("subtitleOff"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun qualityChangeConfirmsPreservesTimePauseEpisodeAndTranslator() {
        val web = loadPage()
        try {
            // S01E02, перевод 565, пауза на 300 c.
            eval(
                web,
                "(function(){var eps=document.querySelectorAll('.b-simple_episode__item');" +
                    "eps[0].classList.remove('active');eps[1].classList.add('active');" +
                    "window.__state.time=300;window.__state.paused=true;window.__state.ended=false;" +
                    "return true;})()",
            )
            assertTrue(evalString(web, "String(window.__tvSetQualityByIndex(2,'720p','q1',false))").contains("true"))
            val result = waitForAction(web, "quality", "q1", 6000)!!
            assertTrue(result.toString(), result.getBoolean("ok"))
            assertEquals("confirmed", result.getString("reason"))
            assertEquals("720p", result.getString("actual"))
            assertTrue(result.getBoolean("position"))
            assertTrue(result.getBoolean("paused"))
            assertEquals("2", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals("565", evalString(web, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            assertEquals("720p", evalString(web, "String(CDNPlayer.api('quality'))"))
            assertEquals(300.0, evalNumber(web, "window.__state.time"), 2.0)
            assertEquals(true, evalString(web, "String(window.__state.paused)").toBoolean())
            assertEquals(1.0, evalNumber(web, "window.__state.qualityChanges"), 0.1)

            // Точное повторное применение того же качества не перезапускает поток.
            assertTrue(evalString(web, "String(window.__tvSetQualityByIndex(2,'720p','q2',false))").contains("true"))
            val again = waitForAction(web, "quality", "q2", 4000)!!
            assertTrue(again.getBoolean("ok"))
            assertEquals("already_selected", again.getString("reason"))
            assertEquals(1.0, evalNumber(web, "window.__state.qualityChanges"), 0.1)
            assertEquals(300.0, evalNumber(web, "window.__state.time"), 2.0)

            // Играющее видео остаётся играющим после подтверждения.
            eval(web, "window.__state.paused=false; window.__state.time=120;")
            assertTrue(evalString(web, "String(window.__tvSetQualityByIndex(3,'1080p','q3',true))").contains("true"))
            val playing = waitForAction(web, "quality", "q3", 6000)!!
            assertTrue(playing.toString(), playing.getBoolean("ok"))
            assertEquals("1080p", playing.getString("actual"))
            assertEquals(120.0, evalNumber(web, "window.__state.time"), 2.0)
            assertEquals(false, evalString(web, "String(window.__state.paused)").toBoolean())
        } finally {
            destroy(web)
        }
    }

    @Test
    fun translatorChangeConfirmsPreservesPositionAndRejectsMissing() {
        val web = loadPage()
        try {
            eval(web, "window.__state.time=300; window.__state.paused=true; window.__state.ended=false;")
            assertTrue(evalString(web, "String(window.__tvSetTranslatorById('56','tr1',false))").contains("true"))
            val result = waitForAction(web, "translator", "tr1", 6000)!!
            assertTrue(result.toString(), result.getBoolean("ok"))
            assertEquals("switched", result.getString("reason"))
            assertEquals("56", result.getString("translatorId"))
            assertEquals("Дубляж", result.getString("label"))
            assertTrue(result.getBoolean("episodePreserved"))
            assertTrue(result.getBoolean("position"))
            assertEquals("56", evalString(web, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            assertEquals("1", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals(300.0, evalNumber(web, "window.__state.time"), 2.0)
            assertEquals(true, evalString(web, "String(window.__state.paused)").toBoolean())

            // Отсутствующий перевод: безопасный отказ, позиция/активный перевод не меняются.
            eval(web, "window.__state.time=222; window.__state.paused=true;")
            assertFalse(evalString(web, "String(window.__tvSetTranslatorById('999','tr2',false))").contains("true"))
            val missing = waitForAction(web, "translator", "tr2", 3000)!!
            assertFalse(missing.getBoolean("ok"))
            assertEquals("missing_translator", missing.getString("reason"))
            assertEquals("56", evalString(web, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            assertEquals(222.0, evalNumber(web, "window.__state.time"), 0.5)
        } finally {
            destroy(web)
        }
    }

    @Test
    fun subtitleMenuListsAllTracksOffClearsLayersAndSelectsEnglish() {
        val web = loadPage()
        try {
            // Выбор английской дорожки через меню PlayerJS.
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetSubtitleChoice({mode:'track',source:'playerjs',id:'pjs:english',label:'English',language:'en'},'s1',false))",
                ).contains("true"),
            )
            val en = waitForAction(web, "subtitle", "s1", 6000)!!
            assertTrue(en.toString(), en.getBoolean("ok"))
            assertEquals("selected", en.getString("reason"))
            assertEquals("pjs:english", en.getString("activeId"))
            assertEquals("English", en.getString("activeLabel"))
            assertEquals("en", en.getString("language"))
            assertFalse(en.getBoolean("off"))
            assertEquals("English", evalString(web, "String(CDNPlayer.api('subtitle'))"))
            assertTrue(
                evalString(web, "String(document.getElementById('pjs_cdnplayer_subtitle').getAttribute('data-tv-sub-off'))") == "null",
            )
            assertTrue(evalString(web, "String(document.querySelector('#subItems .pjs-cdnplayer-active-menu').innerText)") == "English")

            // «Выключено» убирает DOM-слой и отключает нативную дорожку.
            eval(
                web,
                "(function(){window.__nativeTracks[0].mode='showing';" +
                    "var l=document.getElementById('pjs_cdnplayer_subtitle');l.innerHTML='<span>Текст</span>';return true;})()",
            )
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetSubtitleChoice({mode:'off'},'s2',false))",
                ).contains("true"),
            )
            val off = waitForAction(web, "subtitle", "s2", 6000)!!
            assertTrue(off.toString(), off.getBoolean("ok"))
            assertEquals("off", off.getString("reason"))
            assertTrue(off.getBoolean("off"))
            assertEquals("", off.getString("activeId"))
            assertEquals("откл.", evalString(web, "String(CDNPlayer.api('subtitle'))"))
            assertEquals("disabled", evalString(web, "String(window.__nativeTracks[0].mode)"))
            assertEquals(
                "1",
                evalString(web, "String(document.getElementById('pjs_cdnplayer_subtitle').getAttribute('data-tv-sub-off'))"),
            )
            assertEquals("", evalString(web, "String(document.getElementById('pjs_cdnplayer_subtitle').innerText)"))

            // Нативная дорожка выбирается по устойчивому ID, а не по номеру.
            eval(web, "window.__state.paused=true;")
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetSubtitleChoice({mode:'track',source:'native',id:'native:de:deutsch',label:'Deutsch',language:'de'},'s3',false))",
                ).contains("true"),
            )
            val nativeRes = waitForAction(web, "subtitle", "s3", 6000)!!
            assertTrue(nativeRes.toString(), nativeRes.getBoolean("ok"))
            assertEquals("native:de:deutsch", nativeRes.getString("activeId"))
            assertEquals("showing", evalString(web, "String(window.__nativeTracks[0].mode)"))
            assertEquals("откл.", evalString(web, "String(CDNPlayer.api('subtitle'))"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun subtitleMenuDomFallbackListsAllLanguagesWhenApiGettersUnavailable() {
        val web = loadPage()
        try {
            eval(
                web,
                "(function(){window.__nativeTracks.length=0;" +
                    "window.__pjsSubtitlesDisabled=true;return true;})()",
            )
            assertTrue(evalString(web, "String(window.__tvCollectSubtitles('c1'))").contains("true"))
            val collected = waitForAction(web, "collectSubtitles", "c1", 6000)!!
            assertTrue(collected.toString(), collected.getBoolean("ok"))
            val tracks = collected.getJSONArray("tracks")
            assertEquals(3, tracks.length())
            val labels = (0 until tracks.length()).map { tracks.getJSONObject(it).getString("label") }.toSet()
            assertEquals(setOf("Русский", "Українська", "English"), labels)
            val active = (0 until tracks.length()).map { tracks.getJSONObject(it) }
                .first { it.getBoolean("active") }
            assertEquals("Русский", active.getString("label"))
            assertFalse(collected.getBoolean("off"))

            // Отсутствие строки субтитров (и дорожек) не даёт ложных вариантов.
            eval(
                web,
                "(function(){var row=document.getElementById('subtitleRow');if(row&&row.parentNode)row.parentNode.removeChild(row);return true;})()",
            )
            assertTrue(evalString(web, "String(window.__tvCollectSubtitles('c2'))").contains("true"))
            val empty = waitForAction(web, "collectSubtitles", "c2", 6000)!!
            assertTrue(empty.getBoolean("ok"))
            assertEquals(0, empty.getJSONArray("tracks").length())
            assertTrue(empty.getBoolean("off"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun subtitleStylesApplyToBothLayersAndSurviveRecreateAndFullscreen() {
        val web = loadPage()
        try {
            assertTrue(
                evalString(
                    web,
                    "(function(){window.__tvApplySettings({subtitleScale:125,subtitleBackground:'light'});return true;})()",
                ).contains("true"),
            )
            val css = evalString(web, "String(document.getElementById('__tv_cue_style').textContent)")
            assertTrue(css, css.contains("video::cue{font-size:125%!important;background-color:rgba(255, 255, 255, 0.92)!important;color:#111111!important;"))
            assertTrue(css, css.contains("#pjs_cdnplayer_subtitle{font-size:17.5px!important;}"))
            assertTrue(css, css.contains("#pjs_cdnplayer_subtitle span"))
            assertFalse(css, css.contains(".tv-show"))
            assertFalse(css, css.contains("#player{"))
            // Проверяем фактический computed style DOM-слоя и его span.
            assertEquals("17.5px", evalString(web, "getComputedStyle(document.getElementById('pjs_cdnplayer_subtitle')).fontSize"))
            assertEquals(
                "rgba(255, 255, 255, 0.92)",
                evalString(web, "getComputedStyle(document.querySelector('#pjs_cdnplayer_subtitle span')).backgroundColor"),
            )
            assertEquals(
                "rgb(17, 17, 17)",
                evalString(web, "getComputedStyle(document.querySelector('#pjs_cdnplayer_subtitle span')).color"),
            )
            // Другой элемент плеера не изменил размер.
            assertEquals("36px", evalString(web, "getComputedStyle(document.getElementById('fakeGear')).width"))

            // Пересоздание DOM-слоя (новый элемент с inline font-size:14px).
            eval(
                web,
                "(function(){var old=document.getElementById('pjs_cdnplayer_subtitle');" +
                    "var n=document.createElement('div');n.id='pjs_cdnplayer_subtitle';" +
                    "n.setAttribute('style','position:absolute;bottom:90px;font-size:14px;');" +
                    "n.innerHTML='<span>Новый</span>';old.parentNode.replaceChild(n,old);return true;})()",
            )
            assertEquals("17.5px", evalString(web, "getComputedStyle(document.getElementById('pjs_cdnplayer_subtitle')).fontSize"))
            assertEquals(
                "rgba(255, 255, 255, 0.92)",
                evalString(web, "getComputedStyle(document.querySelector('#pjs_cdnplayer_subtitle span')).backgroundColor"),
            )
            // Fullscreenchange не сбрасывает стили; смена фона применяется сразу.
            eval(web, "document.dispatchEvent(new Event('fullscreenchange')); window.__tvApplySettings({subtitleScale:150,subtitleBackground:'dark'});")
            val css2 = evalString(web, "String(document.getElementById('__tv_cue_style').textContent)")
            assertTrue(css2, css2.contains("font-size:150%!important;background-color:rgba(0, 0, 0, 0.9)!important;"))
            assertEquals("21px", evalString(web, "getComputedStyle(document.getElementById('pjs_cdnplayer_subtitle')).fontSize"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun duplicateTranslatorIdUsesPairAndRejectsWrongOrAmbiguousVariant() {
        val web = loadPage()
        try {
            // В DOM два разных элемента с одним data-translator_id=80.
            assertEquals(
                2.0,
                evalNumber(
                    web,
                    "document.querySelectorAll('.b-translator__item[data-translator_id=\"80\"]').length",
                ),
                0.0,
            )
            // Делаем активным первый вариант с ID 80.
            eval(
                web,
                "(function(){var ts=document.querySelectorAll('.b-translator__item');" +
                    "for(var i=0;i<ts.length;i++)ts[i].classList.remove('active');" +
                    "ts[2].classList.add('active');window.__state.time=120;window.__state.paused=true;return true;})()",
            )
            assertEquals(
                "80|Гоблин",
                evalString(
                    web,
                    "String((function(){var t=document.querySelector('.b-translator__item.active');" +
                        "return (t.getAttribute('data-translator_id')||'')+'|'+((t.innerText||'').replace(/\\s+/g,' ').trim());})())",
                ),
            )

            // Первый активен, выбираем второй по паре ID+название.
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetTranslatorById('80','dup1',false,'Гоблин (реж. версия)'))",
                ).contains("true"),
            )
            val second = waitForAction(web, "translator", "dup1", 6000)!!
            assertTrue(second.toString(), second.getBoolean("ok"))
            assertEquals("switched", second.getString("reason"))
            assertEquals("80", second.getString("translatorId"))
            assertEquals("Гоблин (реж. версия)", second.getString("label"))
            assertEquals(true, second.getBoolean("position"))
            assertEquals(true, second.getBoolean("paused"))
            assertEquals(
                "80|Гоблин (реж. версия)",
                evalString(
                    web,
                    "String((function(){var ts=document.querySelectorAll('.b-translator__item.active');" +
                        "if(ts.length!==1)return 'COUNT:'+ts.length;var t=ts[0];" +
                        "return (t.getAttribute('data-translator_id')||'')+'|'+((t.innerText||'').replace(/\\s+/g,' ').trim());})())",
                ),
            )
            assertEquals(120.0, evalNumber(web, "window.__state.time"), 2.0)

            // Второй уже активен: повторное применение — already_active.
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetTranslatorById('80','dup2',false,'Гоблин (реж. версия)'))",
                ).contains("true"),
            )
            val again = waitForAction(web, "translator", "dup2", 3000)!!
            assertTrue(again.toString(), again.getBoolean("ok"))
            assertEquals("already_active", again.getString("reason"))
            assertEquals("Гоблин (реж. версия)", again.getString("label"))

            // Старая запись без названия при дубле ID не угадывает вариант.
            eval(
                web,
                "(function(){var ts=document.querySelectorAll('.b-translator__item');" +
                    "for(var i=0;i<ts.length;i++)ts[i].classList.remove('active');" +
                    "ts[2].classList.add('active');return true;})()",
            )
            assertFalse(
                evalString(
                    web,
                    "String(window.__tvSetTranslatorById('80','dup3',false))",
                ).contains("true"),
            )
            val ambiguous = waitForAction(web, "translator", "dup3", 3000)!!
            assertFalse(ambiguous.getBoolean("ok"))
            assertEquals("translator_ambiguous", ambiguous.getString("reason"))

            // Сайт не переключил активный элемент — успех не подтверждается.
            eval(web, "window.__translatorIgnoreClick=true;window.__state.time=200;window.__state.paused=true;")
            assertTrue(
                evalString(
                    web,
                    "String(window.__tvSetTranslatorById('80','dup4',false,'Гоблин (реж. версия)'))",
                ).contains("true"),
            )
            val ignored = waitForAction(web, "translator", "dup4", 4000)!!
            assertFalse(ignored.getBoolean("ok"))
            assertEquals("switch_failed", ignored.getString("reason"))
            assertEquals(
                "80|Гоблин",
                evalString(
                    web,
                    "String((function(){var ts=document.querySelectorAll('.b-translator__item.active');" +
                        "if(ts.length!==1)return 'COUNT:'+ts.length;var t=ts[0];" +
                        "return (t.getAttribute('data-translator_id')||'')+'|'+((t.innerText||'').replace(/\\s+/g,' ').trim());})())",
                ),
            )
            assertEquals(200.0, evalNumber(web, "window.__state.time"), 0.5)
        } finally {
            destroy(web)
        }
    }

    @Test
    fun qualityCancellationIsStaleAndUnsupportedFormatKeepsSiteChoice() {
        val web = loadPage()
        try {
            // Не даём потоку подтвердиться и отменяем операцию (таймер/страница).
            eval(web, "window.__state.qualitiesHang=true;")
            assertTrue(evalString(web, "String(window.__tvSetQualityByIndex(2,'720p','qamb',false))").contains("true"))
            eval(web, "window.__tvCancelPlayerActions('sleep_stop');")
            val cancelled = waitForAction(web, "quality", "qamb", 3000)!!
            assertFalse(cancelled.getBoolean("ok"))
            assertEquals("sleep_stop", cancelled.getString("reason"))
            assertEquals("480p", evalString(web, "String(CDNPlayer.api('quality'))"))

            // Неизвестный формат API -> qualitiesValid=false, options пуст, состояние не ломается.
            eval(web, "window.__qualitiesRaw={bad:true};")
            val info = JSONObject(evalString(web, "JSON.stringify(window.__tvPlayerInfo())"))
            assertFalse(info.getBoolean("qualitiesValid"))
            assertEquals(0, info.getJSONArray("qualities").length())
            assertEquals("480p", info.getString("quality"))
            assertEquals(false, evalString(web, "String(window.__tvSetQualityByIndex(0,'360p','qbad',false))").contains("true"))
            val bad = waitForAction(web, "quality", "qbad", 3000)!!
            assertFalse(bad.getBoolean("ok"))
            assertEquals("quality_unavailable", bad.getString("reason"))
            assertEquals("480p", evalString(web, "String(CDNPlayer.api('quality'))"))
        } finally {
            destroy(web)
        }
    }

    private fun waitForAction(
        web: WebView,
        action: String,
        requestId: String,
        timeoutMs: Long,
    ): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val raw = evalString(
                web,
                "(function(){var out=null;var list=window.__messages||[];" +
                    "for(var i=0;i<list.length;i++){var m=list[i];" +
                    "if(m.type==='playerAction'&&m.action==='$action'&&m.requestId==='$requestId')out=m;}" +
                    "return JSON.stringify(out);})()",
            )
            val parsed = runCatching { JSONObject(raw) }.getOrNull()
            if (parsed != null && parsed.length() > 0) return parsed
            Thread.sleep(80)
        }
        val all = evalString(web, "JSON.stringify(window.__messages||[])")
        throw AssertionError("Action $action/$requestId not found; all=$all")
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
        assertTrue("JS evaluation timeout", latch.await(8, TimeUnit.SECONDS))
        return out
    }

    private fun evalString(web: WebView, js: String): String {
        val raw = eval(web, js)
        val decoded = runCatching { JSONArray("[$raw]").getString(0) }.getOrNull()
        return if (decoded != null) decoded else raw.trim('"')
    }

    private fun evalNumber(web: WebView, js: String): Double =
        eval(web, js).trim().toDoubleOrNull() ?: Double.NaN

    private companion object {
        const val TV_CONFIG =
            "{titleFocus:'#player',subtitleScale:100,subtitleBackground:'site'," +
                "resume:{contentId:'[data-post_id]',translator:'.b-translator__item[data-translator_id]'," +
                "episode:'.b-simple_episode__item[data-season_id][data-episode_id]'," +
                "video:'#cdnplayer video',seasonAttr:'data-season_id'," +
                "episodeAttr:'data-episode_id',translatorAttr:'data-translator_id'}}"

        const val PAGE_HTML = """
            <!doctype html><html><head><title>Тестовый сериал</title>
            <meta property="og:image" content="https://static.hdrezka.ac/poster.jpg">
            <style>
              #player { position: relative; width: 640px; height: 360px; }
              #fakeGear { width: 36px; height: 36px; background: #333; display: block; }
              #subItems > div { width: 200px; height: 30px; }
            </style></head><body>
            <div data-post_id="100"></div>
            <div class="b-post__title">Тестовый сериал</div>
            <div class="b-translator__item active" data-translator_id="565">TVShows</div>
            <div class="b-translator__item" data-translator_id="56">Дубляж</div>
            <div class="b-translator__item" data-translator_id="80">Гоблин</div>
            <div class="b-translator__item" data-translator_id="80">Гоблин   (реж.
версия)</div>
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
            </body></html>
        """

        const val SETUP_JS = """
            (function(){
              window.__messages=[];
              window.tvHost={postMessage:function(text){
                try{ window.__messages.push(JSON.parse(text)); }catch(e){}
              }};
              var v=document.getElementById('v');
              var state={time:30,dur:1000,paused:true,ended:false,ready:4,qualityChanges:0,qualitiesHang:false};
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
                    if(typeof val==='number' && val>=0 && val<qualitiesRaw.length && !state.qualitiesHang){
                      qIndex=val; state.qualityChanges++;
                      state.time=0; state.paused=false; state.ended=false; state.ready=0;
                      window.setTimeout(function(){ state.ready=4; },80);
                    }
                    return;
                  }
                  if(qIndex<0||qIndex>=qualitiesRaw.length) return '';
                  return qualitiesRaw[qIndex];
                }
                if(cmd==='subtitles'){
                  if(window.__pjsSubtitlesDisabled) return undefined;
                  return pjsSubtitles.slice();
                }
                if(cmd==='subtitle'){
                  if(window.__pjsSubtitlesDisabled) return undefined;
                  return pjsActiveSub;
                }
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
              document.getElementById('subtitleRow').addEventListener('click',function(){
                subItems.style.display='block';
              });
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
                    pjsActiveSub=label;
                    layer.innerHTML='';
                    var sp=document.createElement('span');
                    sp.setAttribute('style','background-color:rgba(0, 0, 0, 0.7);color:#ffffff;padding:5px 10px;');
                    sp.textContent=label+' субтитр';
                    layer.appendChild(sp);
                  }
                  hideSettings();
                });
              }

              var translators=document.querySelectorAll('.b-translator__item');
              window.__translatorSwitchCount=0;
              window.__translatorIgnoreClick=false;
              for(var t=0;t<translators.length;t++){
                translators[t].addEventListener('click',function(){
                  var el=this;
                  if(window.__translatorIgnoreClick) return;
                  if(el.classList.contains('active')) return;
                  for(var x=0;x<translators.length;x++)translators[x].classList.add('disabled');
                  var target=el;
                  window.setTimeout(function(){
                    window.__translatorSwitchCount++;
                    for(var x=0;x<translators.length;x++){
                      translators[x].classList.remove('disabled');
                      translators[x].classList.remove('active');
                    }
                    target.classList.add('active');
                    state.time=0; state.paused=false; state.ended=false;
                  },150);
                });
              }
              var episodes=document.querySelectorAll('.b-simple_episode__item');
              for(var e=0;e<episodes.length;e++){
                episodes[e].addEventListener('click',function(){
                  for(var k=0;k<episodes.length;k++)episodes[k].classList.remove('active');
                  this.classList.add('active');
                  state.time=0; state.paused=false; state.ended=false;
                });
              }
            })()
        """
    }
}
