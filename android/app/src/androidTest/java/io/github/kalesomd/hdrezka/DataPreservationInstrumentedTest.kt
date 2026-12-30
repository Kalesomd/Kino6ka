package io.github.kalesomd.hdrezka

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import android.webkit.WebViewClient
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DataPreservationInstrumentedTest {
    private lateinit var context: Context
    private lateinit var store: LibraryStore
    private val dbName = "stage2_preserve_${System.nanoTime()}.db"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)
        store = LibraryStore(context, dbName)
    }

    @After
    fun tearDown() {
        runCatching { store.close() }
        context.deleteDatabase(dbName)
    }

    @Test
    fun cacheClearPreservesWebStorage() {
        val mainHandler = Handler(Looper.getMainLooper())
        val pageLoaded = CountDownLatch(1)
        val webRef = arrayOfNulls<WebView>(1)
        mainHandler.post {
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = object : android.webkit.WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    pageLoaded.countDown()
                }
            }
            web.loadDataWithBaseURL(
                "https://hdrezka-home.tv/",
                "<!doctype html><html><body>storage</body></html>",
                "text/html",
                "UTF-8",
                null,
            )
            webRef[0] = web
        }
        assertTrue(pageLoaded.await(10, TimeUnit.SECONDS))

        fun eval(script: String): String {
            val latch = CountDownLatch(1)
            val result = arrayOf("")
            mainHandler.post {
                webRef[0]?.evaluateJavascript(script) { value ->
                    result[0] = value ?: "null"
                    latch.countDown()
                }
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            return result[0]
        }

        assertEquals("\"keep\"", eval("localStorage.setItem('stage2_test','keep'); localStorage.getItem('stage2_test');"))
        val cleared = CountDownLatch(1)
        mainHandler.post {
            webRef[0]?.clearCache(true)
            cleared.countDown()
        }
        assertTrue(cleared.await(5, TimeUnit.SECONDS))
        assertEquals("\"keep\"", eval("localStorage.getItem('stage2_test');"))
        eval("localStorage.removeItem('stage2_test');")
        mainHandler.post { webRef[0]?.destroy() }
    }

    @Test
    fun cacheClearPreservesSettingsLibraryRulesUpdateFileAndCookie() {
        // Тестовые данные: настройки, библиотека, правила, файл обновления.
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.LAST_PAGE
        settings.lastRoute = "/films?page=2"
        settings.seekStepSeconds = 30

        val meta = CardMeta("films", "/films/action/770-nachalo-2010.html", "770", "Начало", 2010, null)
        store.toggleFavorite(meta, 100)
        store.saveProgress(meta, null, null, "1", "Дубляж", "", 100, 1000, false, 110)

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val updateControl = File(updatesDir, "control-test.apk").apply { writeBytes(ByteArray(128) { 7 }) }
        val rulesFile = File(context.filesDir, "rules_remote.json").apply { writeText("{\"schemaVersion\":1}") }

        // Тестовая cookie без реального аккаунта.
        val cookieValue = "stage2_test_cookie=1"
        val cookieLatch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setCookie("https://hdrezka-home.tv/", cookieValue)
            CookieManager.getInstance().flush()
            cookieLatch.countDown()
        }
        assertTrue(cookieLatch.await(5, TimeUnit.SECONDS))

        val posterDir = File(context.cacheDir, PosterCache.DIRECTORY_NAME)
        val poster = PosterCache(posterDir)
        val bmp = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val bytes = ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        assertNotNull(poster.storeThumbnail("https://static.hdrezka.ac/p/test.jpg", bytes))
        assertTrue(poster.fileCount() > 0)

        // Очистка кэша: WebView.clearCache(true) + только управляемые миниатюры.
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            val webView = WebView(context)
            runCatching { webView.clearCache(true) }
            webView.destroy()
            latch.countDown()
        }
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertTrue(CacheManager(poster, store).clearThumbnails())

        assertEquals(0, poster.fileCount())
        // Cookie, настройки, библиотека, правила и updates сохранены.
        val c = CookieManager.getInstance().getCookie("https://hdrezka-home.tv/")
        assertNotNull(c)
        assertTrue(c!!.contains(cookieValue))
        assertEquals(StartDestination.LAST_PAGE, settings.startDestination)
        assertEquals("/films?page=2", settings.lastRoute)
        assertEquals(30, settings.seekStepSeconds)
        assertEquals(1, store.countAllFavorites())
        assertEquals(1, store.countHistory())
        assertTrue(rulesFile.exists())
        assertTrue(updateControl.exists())
        assertEquals(128, updateControl.length())

        // Внешние файлы в Downloads/HDRezka не входят в управляемый кэш.
        val external = File(context.getExternalFilesDir(null), "stage2_external_control.txt")
        external.writeText("external")
        assertTrue(external.exists())
        assertFalse(posterDir.listFiles()?.any { it.name == "stage2_external_control.txt" } == true)
        external.delete()
        rulesFile.delete()
        updateControl.delete()
    }
}
