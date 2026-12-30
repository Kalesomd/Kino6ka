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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Изолированный тестовый документ с управляемым <video> и DOM серий сайта:
 * проверяет FR-18/FR-19 (порядок серий, границу сезона, подавление site autoswitch,
 * дедупликацию ended, sleep-stop и сохранение/отказ перевода).
 */
@RunWith(AndroidJUnit4::class)
class Stage4WebViewInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @SuppressLint("SetJavaScriptEnabled")
    private fun loadSeriesPage(): WebView {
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
                SERIES_HTML,
                "text/html",
                "UTF-8",
                null,
            )
            web = w
        }
        assertTrue("page load", loaded.await(10, TimeUnit.SECONDS))
        eval(web!!, SETUP_JS)
        val script = context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
        eval(web!!, "window.__tvSettings=$TV_CONFIG;window.__tvPageToken=21;\n$script")
        return web!!
    }

    private fun destroy(web: WebView) {
        instrumentation.runOnMainSync { web.destroy() }
    }

    @Test
    fun episodeOrderNextPrevSeasonBoundaryAndSiteDomClick() {
        val web = loadSeriesPage()
        try {
            val initial = evalString(web, "JSON.stringify(window.__tvPlaybackSnapshot())")
            val initObj = JSONObject(initial)
            assertEquals("1", initObj.getJSONObject("current").getString("season"))
            assertEquals("1", initObj.getJSONObject("current").getString("episode"))
            assertEquals("56", initObj.getJSONObject("current").getString("translator"))
            assertEquals("episode", initObj.getJSONObject("nextEpisode").getString("kind"))
            assertEquals("2", initObj.getJSONObject("nextEpisode").getString("episode"))
            assertTrue(initObj.isNull("prevEpisode"))
            // playerInfo расширен данными серий для нативного меню плеера.
            val info = JSONObject(evalString(web, "JSON.stringify(window.__tvPlayerInfo())"))
            assertEquals("2", info.getJSONObject("nextEpisode").getString("episode"))

            // Ручной переход следующей серии: ровно один клик сайта, перевод сохранён.
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'r1',mode:'next',autoplay:true});")
            val r1 = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "r1" }!!
            assertTrue(r1.getString("reason"), r1.getBoolean("ok"))
            assertEquals("switched", r1.getString("reason"))
            assertTrue(r1.getBoolean("translatorPreserved"))
            assertEquals(1, evalNumber(web, "window.__episodeClicks").toInt())
            assertEquals("2", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals("56", evalString(web, "document.querySelector('.b-translator__item.active').getAttribute('data-translator_id')"))
            assertEquals(false, evalString(web, "String(window.__videoState.paused)").toBoolean())

            // S01E03 -> следующий — первая серия сезона 2 (граница сезона по DOM сайта).
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'r2',mode:'next',autoplay:true});")
            val r2 = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "r2" }!!
            assertTrue(r2.getString("reason"), r2.getBoolean("ok"))
            val atEndOfSeason = JSONObject(evalString(web, "JSON.stringify(window.__tvPlaybackSnapshot())"))
            assertEquals("3", atEndOfSeason.getJSONObject("current").getString("episode"))
            assertEquals("season", atEndOfSeason.getJSONObject("nextEpisode").getString("kind"))
            assertEquals("2", atEndOfSeason.getJSONObject("nextEpisode").getString("season"))
            assertEquals("1", atEndOfSeason.getJSONObject("nextEpisode").getString("episode"))
            assertEquals("2", atEndOfSeason.getJSONObject("prevEpisode").getString("episode"))

            // Переход через границу сезона вручную.
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'r3',mode:'next',autoplay:true});")
            val r3 = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "r3" }!!
            assertTrue(r3.getString("reason"), r3.getBoolean("ok"))
            assertEquals("2", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-season_id')"))
            assertEquals("1", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
            assertEquals("2", JSONObject(evalString(web, "JSON.stringify(window.__tvPlaybackSnapshot())")).getJSONObject("current").getString("season"))

            // Последняя серия последнего сезона: следующей цели нет (без угадывания).
            assertTrue(evalString(web, "String(window.__tvPlaybackSnapshot().nextEpisode)") == "null")
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'r4',mode:'next'});")
            val r4 = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "r4" }!!
            assertFalse(r4.getBoolean("ok"))
            assertEquals("no_target", r4.getString("reason"))

            // Предыдущая через границу сезона ведёт на последнюю серию сезона 1.
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'r5',mode:'prev',autoplay:true});")
            val r5 = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "r5" }!!
            assertTrue(r5.getString("reason"), r5.getBoolean("ok"))
            assertEquals("1", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-season_id')"))
            assertEquals("3", evalString(web, "document.querySelector('.b-simple_episode__item.active').getAttribute('data-episode_id')"))
        } finally {
            destroy(web)
        }
    }

    @Test
    fun mainEndedIsMainOnlyDeduplicatedAndSiteAutoNextIsSuppressed() {
        val web = loadSeriesPage()
        try {
            // Собственный оверлей/переход сайта подавлены после инъекции tvkeys.
            eval(web, "window.sof.tv.playNextEpisode();")
            assertEquals(0, evalNumber(web, "window.__siteNextCalls").toInt())
            eval(web, "var d=document.createElement('div');d.id='play-next-episode';document.body.appendChild(d);")
            Thread.sleep(150)
            assertEquals(0, evalNumber(web, "document.querySelectorAll('#play-next-episode').length").toInt())
            assertTrue(evalNumber(web, "window.__siteCancelCalls") >= 1.0)

            // ended от трейлера/постороннего видео игнорируется.
            eval(web, "window.__setEnded(document.getElementById('tv'), true);")
            Thread.sleep(250)
            assertEquals(0, countMessages(web, "mainEnded"))
            // ended основного видео отправляет mainEnded с подтверждённой следующей серией.
            eval(web, "window.__endMain();")
            val ended = waitForMessage(web, "mainEnded", 5000)!!
            assertEquals("1", ended.getString("season"))
            assertEquals("1", ended.getString("episode"))
            assertTrue(ended.getBoolean("episodic"))
            assertEquals("episode", ended.getJSONObject("next").getString("kind"))
            assertEquals("2", ended.getJSONObject("next").getString("episode"))
            assertEquals(1, countMessages(web, "mainEnded"))
            // Повторный ended до нового play не создаёт второе событие.
            eval(web, "document.getElementById('v').dispatchEvent(new Event('ended'));")
            Thread.sleep(250)
            assertEquals(1, countMessages(web, "mainEnded"))
            // После нового воспроизведения завершение снова учитывается.
            eval(web, "window.__resetMainForNextEnded();")
            eval(web, "window.__endMain();")
            waitForCondition(3000) { countMessages(web, "mainEnded") == 2 }
            assertEquals(2, countMessages(web, "mainEnded"))

            // Смена перевода при переходе: безопасный отказ без переноса позиции.
            eval(web, "window.__changeTranslatorOnClick=true;")
            eval(web, "window.__tvRequestEpisodeTransition({requestId:'tr',mode:'next',autoplay:true});")
            val tr = waitForMessage(web, "episodeTransition", 6000) { it.optString("requestId") == "tr" }!!
            assertFalse(tr.getBoolean("ok"))
            assertEquals("translator_changed", tr.getString("reason"))
            assertFalse(tr.optBoolean("translatorPreserved", false))
            // Старая позиция не была применена к новой серии (клик сбросил поток в 0).
            assertEquals(0.0, evalNumber(web, "window.__videoState.time"), 0.01)
        } finally {
            destroy(web)
        }
    }

    @Test
    fun sleepStopPausesMainVideoBlocksAutoPlayAndClearsOnUserPlay() {
        val web = loadSeriesPage()
        try {
            assertEquals(false, evalString(web, "String(window.__videoState.paused)").toBoolean())
            // Трейлер не является основным видео и не останавливает сон-стоп.
            eval(web, "window.__videoState.paused=false; window.__tvSleepStop();")
            // Наш fake video paused уже true из-за sleepStop.
            assertTrue(evalString(web, "String(window.__videoState.paused)").toBoolean())
            assertTrue(evalString(web, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
            // Автоматическая попытка play после истечения таймера снова ставится на паузу.
            eval(web, "window.__videoState.paused=false; document.getElementById('v').dispatchEvent(new Event('play'));")
            assertTrue(evalString(web, "String(window.__videoState.paused)").toBoolean())
            // Явное пользовательское действие play снимает блокировку.
            eval(web, "window.__tvMedia('play');")
            assertFalse(evalString(web, "String(window.__videoState.paused)").toBoolean())
            assertFalse(evalString(web, "String(window.__tvPlaybackSnapshot().sleepStopPending)").toBoolean())
            // Остановка не затрагивает трейлер и не отправляет ложный mainEnded.
            val before = countMessages(web, "mainEnded")
            eval(web, "window.__setEnded(document.getElementById('tv'), true); document.getElementById('tv').dispatchEvent(new Event('ended'));")
            Thread.sleep(200)
            assertEquals(before, countMessages(web, "mainEnded"))
        } finally {
            destroy(web)
        }
    }

    private fun countMessages(web: WebView, type: String): Int {
        val raw = evalString(
            web,
            "(function(){var n=0;for(var i=0;i<(window.__messages||[]).length;i++){if(window.__messages[i].type==='$type')n++;}return String(n);})()",
        )
        return raw.trim().toIntOrNull() ?: 0
    }

    private fun waitForMessage(
        web: WebView,
        type: String,
        timeoutMs: Long,
        predicate: (JSONObject) -> Boolean = { true },
    ): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val raw = evalString(
                web,
                "(function(){var out=[];var list=window.__messages||[];for(var i=0;i<list.length;i++){if(list[i].type==='$type')out.push(list[i]);}return JSON.stringify(out);})()",
            )
            val arr = runCatching { JSONArray(raw) }.getOrNull()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (predicate(obj)) return obj
                }
            }
            Thread.sleep(80)
        }
        val all = evalString(web, "JSON.stringify(window.__messages||[])")
        throw AssertionError("Message $type not found; all=$all")
    }

    private fun waitForCondition(timeoutMs: Long, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(80)
        }
        throw AssertionError("Condition not met")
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
            "{titleFocus:'#player',resume:{contentId:'[data-post_id]'," +
                "translator:'.b-translator__item[data-translator_id]'," +
                "episode:'.b-simple_episode__item[data-season_id][data-episode_id]'," +
                "video:'#cdnplayer video',seasonAttr:'data-season_id'," +
                "episodeAttr:'data-episode_id',translatorAttr:'data-translator_id'}}"

        const val SERIES_HTML = """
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
            <div id="trailer"><video id="tv"></video></div>
            </body></html>
        """

        const val SETUP_JS = """
            (function(){
              window.__messages=[];
              window.tvHost={postMessage:function(text){
                try{ window.__messages.push(JSON.parse(text)); }catch(e){}
              }};
              var v=document.getElementById('v');
              var state={time:10,dur:1000,paused:false,ended:false};
              window.__videoState=state;
              Object.defineProperty(v,'duration',{configurable:true,get:function(){return state.dur;}});
              Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return state.time;},
                set:function(x){state.time=Number(x)||0;}});
              Object.defineProperty(v,'paused',{configurable:true,get:function(){return state.paused;}});
              Object.defineProperty(v,'ended',{configurable:true,get:function(){return state.ended;}});
              Object.defineProperty(v,'readyState',{configurable:true,get:function(){return 4;}});
              v.play=function(){state.paused=false;state.ended=false;v.dispatchEvent(new Event('play'));return Promise.resolve();};
              v.pause=function(){state.paused=true;v.dispatchEvent(new Event('pause'));};
              var tv=document.getElementById('tv');
              Object.defineProperty(tv,'ended',{configurable:true,get:function(){return !!tv.__ended;}});
              Object.defineProperty(tv,'paused',{configurable:true,get:function(){return true;}});
              window.__setEnded=function(el,val){el.__ended=!!val;};
              window.__endMain=function(){
                state.time=state.dur; state.ended=true; state.paused=true;
                v.dispatchEvent(new Event('ended'));
              };
              window.__resetMainForNextEnded=function(){
                state.time=0; state.ended=false; state.paused=false;
                v.dispatchEvent(new Event('play'));
              };
              window.CDNPlayer={api:function(cmd){
                if(cmd==='play'){v.play();}
                if(cmd==='pause'){v.pause();}
                return true;
              }};
              window.__episodeClicks=0;
              window.__changeTranslatorOnClick=false;
              window.__siteNextCalls=0;
              window.__siteCancelCalls=0;
              window.sof={tv:{
                playNextEpisode:function(){window.__siteNextCalls++;},
                cancelNextEpisode:function(){
                  window.__siteCancelCalls++;
                  ['play-next-episode','play-next-episode-loader','player-ne-fix-styles'].forEach(function(id){
                    var e=document.getElementById(id); if(e&&e.parentNode)e.parentNode.removeChild(e);
                  });
                }
              }};
              document.getElementById('simple-episodes-tabs').addEventListener('click',function(e){
                var el=e.target;
                while(el&&el!==this&&!(el.classList&&el.classList.contains('b-simple_episode__item')))el=el.parentElement;
                if(!el||el===this)return;
                window.__episodeClicks++;
                var all=document.querySelectorAll('.b-simple_episode__item');
                for(var i=0;i<all.length;i++)all[i].classList.remove('active');
                el.classList.add('active');
                state.time=0; state.paused=true; state.ended=false;
                if(window.__changeTranslatorOnClick){
                  var trs=document.querySelectorAll('.b-translator__item');
                  for(var j=0;j<trs.length;j++)trs[j].classList.remove('active');
                  document.querySelector('.b-translator__item[data-translator_id="80"]').classList.add('active');
                }
              });
            })()
        """
    }
}
