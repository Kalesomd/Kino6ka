package io.github.kalesomd.hdrezka

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MaterialPreferenceStoreInstrumentedTest {

    private lateinit var context: Context
    private val dbName = "stage5_prefs_test.db"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun materialPreferencesPersistPerCanonicalPathAndRespectLimit() {
        val store = LibraryStore(context, dbName)
        try {
            val path = "/series/drama/646-x.html"
            assertTrue(store.saveTranslatorPreference(path, "565", "TVShows", now = 10L))
            var prefs = store.getMaterialPreferences(path)
            assertNotNull(prefs)
            assertEquals("565", prefs!!.translatorId)
            assertEquals("TVShows", prefs.translatorLabel)
            assertFalse(prefs.subtitleExplicitOff)

            // Выбор субтитров сохраняется, не затирая озвучку.
            assertTrue(
                store.saveSubtitlePreference(
                    path, "pjs:english", "English", "en", explicitOff = false, now = 20L,
                ),
            )
            prefs = store.getMaterialPreferences(path)!!
            assertEquals("565", prefs.translatorId)
            assertEquals("pjs:english", prefs.subtitleId)
            assertEquals("English", prefs.subtitleLabel)
            assertEquals("en", prefs.subtitleLanguage)
            assertFalse(prefs.subtitleExplicitOff)

            // Явное «Выключено» сохраняется для материала.
            assertTrue(
                store.saveSubtitlePreference(
                    path, null, null, null, explicitOff = true, now = 30L,
                ),
            )
            prefs = store.getMaterialPreferences(path)!!
            assertTrue(prefs.subtitleExplicitOff)
            assertEquals("", prefs.subtitleId)
            assertEquals("565", prefs.translatorId)

            // Зеркало/хост не входит в ключ: тот же канонический путь.
            assertTrue(store.saveTranslatorPreference(" /series/drama/646-x.html ", "56", "Дубляж", 40L))
            assertEquals("56", store.getMaterialPreferences(path)!!.translatorId)
            assertFalse(store.saveTranslatorPreference("https://host/series/drama/646-x.html", "1", "X", 50L))
            assertFalse(store.saveSubtitlePreference(path, "", "", "", explicitOff = false, now = 60L))
            assertNull(store.getMaterialPreferences("/series/other/999.html"))

            // Лимит 200: 201-я запись вытесняет самую старую по updated_at.
            for (i in 0 until 205) {
                val p = "/films/test/${1000 + i}-film.html"
                assertTrue(store.saveTranslatorPreference(p, "56", "Дубляж", now = 1000L + i))
            }
            assertEquals(MaterialPreferenceRules.MAX_ENTRIES, store.countMaterialPreferences())
            assertNull(store.getMaterialPreferences("/films/test/1000-film.html"))
            assertNotNull(store.getMaterialPreferences("/films/test/1204-film.html"))

            // Очистка истории удаляет и предпочтения материалов.
            assertTrue(store.clearHistory() >= 0)
            assertEquals(0, store.countMaterialPreferences())
            assertNull(store.getMaterialPreferences(path))
        } finally {
            store.close()
        }
    }

    @Test
    fun migrationFromV2PreservesLibraryAndCreatesPreferencesTable() {
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            old.execSQL(
                """
                CREATE TABLE cards (
                    card_key TEXT PRIMARY KEY NOT NULL,
                    kind TEXT NOT NULL,
                    content_id TEXT,
                    path TEXT NOT NULL,
                    title TEXT NOT NULL DEFAULT '',
                    year INTEGER,
                    poster_url TEXT,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            old.execSQL(
                """
                CREATE TABLE history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    card_key TEXT NOT NULL,
                    season TEXT NOT NULL DEFAULT '',
                    episode TEXT NOT NULL DEFAULT '',
                    translator TEXT NOT NULL DEFAULT '',
                    translator_name TEXT NOT NULL DEFAULT '',
                    subtitle TEXT NOT NULL DEFAULT '',
                    time_sec INTEGER NOT NULL DEFAULT 0,
                    duration_sec INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    finished INTEGER NOT NULL DEFAULT 0,
                    UNIQUE(card_key, season, episode)
                )
                """.trimIndent(),
            )
            old.execSQL(
                """
                CREATE TABLE search_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    query_key TEXT NOT NULL UNIQUE,
                    query_text TEXT NOT NULL,
                    used_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            old.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            old.insertOrThrow(
                "cards", null,
                ContentValues().apply {
                    put("card_key", "card:series:id:646")
                    put("kind", "series")
                    put("content_id", "646")
                    put("path", "/series/drama/646-x.html")
                    put("title", "Сериал")
                    put("year", 2020)
                    put("poster_url", "https://static.hdrezka.ac/poster.jpg")
                    put("created_at", 1L)
                    put("updated_at", 2L)
                },
            )
            old.insertOrThrow(
                "history", null,
                ContentValues().apply {
                    put("card_key", "card:series:id:646")
                    put("season", "1")
                    put("episode", "2")
                    put("translator", "565")
                    put("translator_name", "TVShows")
                    put("subtitle", "ru|Русский")
                    put("time_sec", 300)
                    put("duration_sec", 3000)
                    put("updated_at", 3L)
                    put("finished", 0)
                },
            )
            old.insertOrThrow(
                "search_history", null,
                ContentValues().apply {
                    put("query_key", "matrix")
                    put("query_text", "Матрица")
                    put("used_at", 4L)
                },
            )
            old.insertOrThrow(
                "meta", null,
                ContentValues().apply {
                    put("key", "legacy_import_state")
                    put("value", "done")
                },
            )
            old.version = 2
        } finally {
            old.close()
        }

        val store = LibraryStore(context, dbName)
        try {
            assertEquals(3, store.readableDatabase.version)
            val history = store.listHistory()
            assertEquals(1, history.size)
            assertEquals("/series/drama/646-x.html", history[0].path)
            assertEquals("1", history[0].season)
            assertEquals("2", history[0].episode)
            assertEquals(300, history[0].timeSec)
            assertEquals("done", store.getMeta("legacy_import_state"))
            assertTrue(store.saveTranslatorPreference("/series/drama/646-x.html", "238", "Оригинал", 99L))
            assertEquals(
                "238",
                store.getMaterialPreferences("/series/drama/646-x.html")!!.translatorId,
            )
            // История/поиск/мета не пострадали после записи новой таблицы.
            assertEquals(1, store.listHistory().size)
        } finally {
            store.close()
        }
    }
}
