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
class WebViewJsInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun cardMetaProgressAndResumeBehaveInWebView() {
        val web = createPageWebView()
        try {
            val script = context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
            eval(
                web,
                """
                (function(){
                  var v=document.getElementById('v');
                  var fake=100;
                  Object.defineProperty(v,'duration',{configurable:true,get:function(){return 1000;}});
                  Object.defineProperty(v,'readyState',{configurable:true,get:function(){return 4;}});
                  Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return fake;},set:function(x){fake=Number(x)||0;}});
                  Object.defineProperty(v,'paused',{configurable:true,get:function(){return false;}});
                  Object.defineProperty(v,'ended',{configurable:true,get:function(){return false;}});
                  window.__getFakeTime=function(){return fake;};
                  window.__setFakeTime=function(x){fake=x;};
                  v.play=function(){return Promise.resolve();};
                  v.pause=function(){};
                  window.CDNPlayer={api:function(cmd,val){ if(cmd==='seek'){fake=Number(val)||0;} return Promise.resolve(); }};
                  window.__messages=[];
                  window.tvHost={postMessage:function(text){
                    try{ window.__messages.push(JSON.parse(text)); }catch(e){}
                  }};
                  window.__tvPageToken=7;
                  var translators=document.querySelectorAll('.b-translator__item');
                  for(var i=0;i<translators.length;i++){
                    translators[i].addEventListener('click',function(){
                      for(var j=0;j<translators.length;j++) translators[j].classList.remove('active');
                      this.classList.add('active');
                    });
                  }
                  var episodes=document.querySelectorAll('.b-simple_episode__item');
                  for(var k=0;k<episodes.length;k++){
                    episodes[k].addEventListener('click',function(){
                      for(var j=0;j<episodes.length;j++) episodes[j].classList.remove('active');
                      this.classList.add('active');
                    });
                  }
                })()
                """.trimIndent(),
            )
            eval(
                web,
                "window.__tvSettings={titleFocus:'#player',resume:{contentId:'[data-post_id]',translator:'.b-translator__item[data-translator_id]',episode:'.b-simple_episode__item[data-season_id][data-episode_id]',seasonAttr:'data-season_id',episodeAttr:'data-episode_id',translatorAttr:'data-translator_id'}};\n$script",
            )
            // Метаданные должны уйти без <video> (проверяем на странице с video, но без запуска потока).
            val meta = waitForMessage(web, "cardMeta", 5000)!!
            assertEquals("Начало", meta.getString("title"))
            assertEquals("770", meta.getString("content_id"))
            assertEquals("films", meta.getString("kind"))
            assertEquals(2010, meta.getInt("year"))
            assertEquals("https://static.hdrezka.ac/poster.jpg", meta.getString("poster"))
            assertEquals("1", meta.getString("translator"))
            assertEquals("Дубляж", meta.getString("translator_name"))
            assertEquals(7L, meta.getLong("pageToken"))
            assertEquals("/films/action/770-nachalo-2010.html", locationPath(web))

            // Прогресс содержит озвучку и pageToken.
            eval(web, "window.__setFakeTime(123); window.__tvSendProgress(true);")
            val progress = waitForMessage(web, "progress", 3000)!!
            assertEquals(123, progress.getInt("time"))
            assertEquals("Дубляж", progress.getString("translator_name"))
            assertEquals(7L, progress.getLong("pageToken"))

            // Отсутствующая озвучка: позиция не применяется к чужой серии/озвучке.
            eval(web, "window.__setFakeTime(100); window.__tvResume({url:'https://hdrezka-home.tv/films/action/770-nachalo-2010.html',title:'Начало',time:2530,season:'1',episode:'2',translator:'999',subtitle:''},3);")
            val failed = waitForMessage(web, "resumeStatus", 9000)!!
            assertFalse(failed.getBoolean("ok"))
            assertEquals("missing_translator", failed.getString("reason"))
            assertEquals(100.0, evalNumber(web, "window.__getFakeTime()"), 0.01)

            // Успешное продолжение: перевод и серия переключаются, цель 42:10−3=42:07.
            eval(
                web,
                "window.__tvResume({url:'https://hdrezka-home.tv/films/action/770-nachalo-2010.html',title:'Начало',time:2530,season:'1',episode:'2',translator:'2',subtitle:''},3);",
            )
            val okStatus = waitForMessage(web, "resumeStatus", 9000) { it.optBoolean("ok") }!!
            assertTrue(okStatus.getBoolean("ok"))
            assertEquals(2527.0, evalNumber(web, "window.__getFakeTime()"), 2.0)
            assertEquals("2", evalString(web, "(document.querySelector('.b-translator__item.active')||{getAttribute:function(){return '';}}).getAttribute('data-translator_id')"))
            assertEquals("2", evalString(web, "(document.querySelector('.b-simple_episode__item.active')||{getAttribute:function(){return '';}}).getAttribute('data-episode_id')"))

            // «Смотреть сначала» сбрасывает позицию.
            eval(web, "window.__setFakeTime(500); window.__tvStartOver();")
            Thread.sleep(400)
            assertEquals(0.0, evalNumber(web, "window.__getFakeTime()"), 0.01)
        } finally {
            instrumentation.runOnMainSync { web.destroy() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun cardMetaWorksWithoutVideoElement() {
        val web = createPageWebView(includeVideo = false)
        try {
            val script = context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
            eval(
                web,
                """
                (function(){
                  window.__messages=[];
                  window.tvHost={postMessage:function(text){
                    try{ window.__messages.push(JSON.parse(text)); }catch(e){}
                  }};
                  window.__tvPageToken=3;
                })()
                """.trimIndent(),
            )
            eval(
                web,
                "window.__tvSettings={titleFocus:'#player',resume:{contentId:'[data-post_id]',translator:'.b-translator__item[data-translator_id]',episode:'.b-simple_episode__item[data-season_id][data-episode_id]',seasonAttr:'data-season_id',episodeAttr:'data-episode_id',translatorAttr:'data-translator_id'}};\n$script",
            )
            val meta = waitForMessage(web, "cardMeta", 5000)!!
            assertEquals("Начало", meta.getString("title"))
            assertEquals("770", meta.getString("content_id"))
            assertEquals("films", meta.getString("kind"))
            assertEquals(2010, meta.getInt("year"))
            assertEquals("https://static.hdrezka.ac/poster.jpg", meta.getString("poster"))
            assertEquals(0L, evalNumber(web, "document.getElementsByTagName('video').length").toLong())
        } finally {
            instrumentation.runOnMainSync { web.destroy() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun resumeAppliesAllRewindsAndRejectsForeignPage() {
        val web = createPageWebView(includeVideo = true)
        try {
            val script = context.assets.open("tvkeys.js").bufferedReader().use { it.readText() }
            eval(
                web,
                """
                (function(){
                  var v=document.getElementById('v');
                  var fake=100;
                  Object.defineProperty(v,'duration',{configurable:true,get:function(){return 1000;}});
                  Object.defineProperty(v,'readyState',{configurable:true,get:function(){return 4;}});
                  Object.defineProperty(v,'currentTime',{configurable:true,get:function(){return fake;},set:function(x){fake=Number(x)||0;}});
                  Object.defineProperty(v,'paused',{configurable:true,get:function(){return false;}});
                  Object.defineProperty(v,'ended',{configurable:true,get:function(){return false;}});
                  window.__getFakeTime=function(){return fake;};
                  window.__setFakeTime=function(x){fake=x;};
                  v.play=function(){return Promise.resolve();};
                  v.pause=function(){};
                  window.CDNPlayer={api:function(cmd,val){ if(cmd==='seek'){fake=Number(val)||0;} return Promise.resolve(); }};
                  window.__messages=[];
                  window.tvHost={postMessage:function(text){
                    try{ window.__messages.push(JSON.parse(text)); }catch(e){}
                  }};
                  window.__tvPageToken=11;
                })()
                """.trimIndent(),
            )
            eval(
                web,
                "window.__tvSettings={titleFocus:'#player',resume:{contentId:'[data-post_id]',translator:'.b-translator__item[data-translator_id]',episode:'.b-simple_episode__item[data-season_id][data-episode_id]',seasonAttr:'data-season_id',episodeAttr:'data-episode_id',translatorAttr:'data-translator_id'}};\n$script",
            )
            // Чужая карточка: tvResume возвращает false и позицию не меняет.
            val foreign = eval(
                web,
                "String(window.__tvResume({url:'https://hdrezka-home.tv/films/action/999-other.html',title:'Чужой',time:2530,translator:'1',subtitle:''},3))",
            )
            assertEquals("\"false\"", foreign)
            Thread.sleep(300)
            assertEquals(100.0, evalNumber(web, "window.__getFakeTime()"), 0.01)

            // Разные откаты; URL другого разрешённого зеркала с тем же путём.
            for (rewind in listOf(0, 3, 5, 10)) {
                eval(web, "window.__messages=[]; window.__setFakeTime(100);")
                eval(
                    web,
                    "window.__tvResume({url:'https://hdrezka.ag/films/action/770-nachalo-2010.html',title:'Начало',time:2530,season:'',episode:'',translator:'1',subtitle:''},$rewind);",
                )
                val status = waitForMessage(web, "resumeStatus", 9000) { it.optBoolean("ok") }!!
                assertTrue(status.getBoolean("ok"))
                val expected = (2530 - rewind).toDouble()
                assertEquals(expected, status.optDouble("target", -1.0), 0.01)
                assertEquals(expected, evalNumber(web, "window.__getFakeTime()"), 2.0)
            }
        } finally {
            instrumentation.runOnMainSync { web.destroy() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPageWebView(includeVideo: Boolean = true): WebView {
        var web: WebView? = null
        val loaded = CountDownLatch(1)
        instrumentation.runOnMainSync {
            val w = WebView(context)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    loaded.countDown()
                }
            }
            val html = """
                <!doctype html><html><head>
                <meta property="og:image" content="https://static.hdrezka.ac/poster.jpg">
                <title>Начало</title></head><body>
                <div data-post_id="770"></div>
                <div class="b-post__title">  Начало </div>
                <div class="b-post__info"><a href="/year/2010/">2010</a></div>
                <div class="b-post__infotable_left"><img class="b-sidecover" src="/poster.jpg"></div>
                <div class="b-translator__item active" data-translator_id="1">Дубляж</div>
                <div class="b-translator__item" data-translator_id="2">Оригинал</div>
                <div class="b-simple_episode__item active" data-season_id="1" data-episode_id="1">Серия 1</div>
                <div class="b-simple_episode__item" data-season_id="1" data-episode_id="2">Серия 2</div>
                ${if (includeVideo) "<div id=\"cdnplayer\"><video id=\"v\"></video></div>" else ""}
                </body></html>
            """.trimIndent()
            w.loadDataWithBaseURL(
                "https://hdrezka-home.tv/films/action/770-nachalo-2010.html",
                html,
                "text/html",
                "UTF-8",
                null,
            )
            web = w
        }
        assertTrue("WebView page did not finish", loaded.await(10, TimeUnit.SECONDS))
        return web!!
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

    private fun locationPath(web: WebView): String {
        val raw = eval(web, "location.pathname")
        return raw.trim('"')
    }

    private fun waitForMessage(
        web: WebView,
        type: String,
        timeoutMs: Long,
        predicate: (JSONObject) -> Boolean = { true },
    ): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val raw = eval(web, "window.__messages")
            if (raw.startsWith("[")) {
                val array = runCatching { JSONArray(raw) }.getOrNull()
                if (array != null) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        if (obj.optString("type") == type && predicate(obj)) return obj
                    }
                }
            }
            Thread.sleep(120)
        }
        return null
    }
}
