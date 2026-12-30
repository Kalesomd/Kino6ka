package io.github.kalesomd.hdrezka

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
class SearchHistoryStoreInstrumentedTest {

    private lateinit var context: Context
    private val suffix = System.nanoTime()
    private val upgradeDb = "stage3_upgrade_$suffix.db"
    private val freshDb = "stage3_fresh_$suffix.db"
    private val brokenDb = "stage3_broken_$suffix.db"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        listOf(upgradeDb, freshDb, brokenDb).forEach { context.deleteDatabase(it) }
    }

    @After
    fun tearDown() {
        listOf(upgradeDb, freshDb, brokenDb).forEach { context.deleteDatabase(it) }
    }

    private fun createV1Database(name: String, withBadSearchTable: Boolean = false) {
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null)
        try {
            db.execSQL(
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
            db.execSQL("CREATE UNIQUE INDEX idx_cards_kind_path ON cards(kind, path)")
            db.execSQL(
                "CREATE UNIQUE INDEX idx_cards_kind_content_id ON cards(kind, content_id) " +
                    "WHERE content_id IS NOT NULL AND content_id != ''",
            )
            db.execSQL(
                """
                CREATE TABLE favorite_categories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    name_key TEXT NOT NULL UNIQUE,
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE favorites (
                    card_key TEXT PRIMARY KEY NOT NULL
                        REFERENCES cards(card_key) ON UPDATE CASCADE ON DELETE CASCADE,
                    added_at INTEGER NOT NULL,
                    category_id INTEGER REFERENCES favorite_categories(id) ON DELETE SET NULL
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX idx_favorites_category ON favorites(category_id, added_at DESC)")
            db.execSQL("CREATE INDEX idx_favorites_added ON favorites(added_at DESC)")
            db.execSQL(
                """
                CREATE TABLE history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    card_key TEXT NOT NULL REFERENCES cards(card_key) ON UPDATE CASCADE ON DELETE CASCADE,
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
            db.execSQL("CREATE INDEX idx_history_updated ON history(updated_at DESC, id ASC)")
            db.execSQL("CREATE INDEX idx_history_card ON history(card_key, updated_at DESC)")
            db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)")
            if (withBadSearchTable) {
                // Имитация неполной/повреждённой БД v1: имя будущей таблицы уже занято.
                db.execSQL("CREATE TABLE search_history (broken TEXT)")
            }
            db.version = 1
        } finally {
            db.close()
        }
    }

    private fun seedV1Data(name: String) {
        val db = SQLiteDatabase.openDatabase(
            context.getDatabasePath(name).path,
            null,
            SQLiteDatabase.OPEN_READWRITE,
        )
        try {
            db.execSQL(
                "INSERT INTO cards VALUES " +
                    "('card:films:id:770','films','770','/films/action/770-nachalo-2010.html','Начало',2010,NULL,100,200)," +
                    "('card:series:id:646','series','646','/series/drama/646-x.html','Сериал',2008,'https://static.hdrezka.ac/p/646.jpg',110,210)",
            )
            db.execSQL(
                "INSERT INTO favorite_categories VALUES (1,'Сериалы','сериалы',0,120,130)",
            )
            db.execSQL(
                "INSERT INTO favorites VALUES ('card:series:id:646',140,1)",
            )
            db.execSQL(
                "INSERT INTO history VALUES (1,'card:series:id:646','1','2','5','Дубляж','ru|Русский',321,3000,150,0)",
            )
            db.execSQL("INSERT INTO meta VALUES ('legacy_import_state','done'),('legacy_import_count','1')")
        } finally {
            db.close()
        }
    }

    private fun schemaSnapshot(db: SQLiteDatabase): List<String> {
        val out = ArrayList<String>()
        db.rawQuery(
            "SELECT type, name, tbl_name, sql FROM sqlite_master " +
                "WHERE name NOT LIKE 'sqlite_%' ORDER BY type, name",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    listOf(
                        c.getString(0),
                        c.getString(1),
                        c.getString(2),
                        (c.getString(3) ?: "").replace(Regex("\\s+"), " ").trim(),
                    ).joinToString("|"),
                )
            }
        }
        return out
    }

    @Test
    fun upgradesRealV1DatabasePreservingAllDataAndMatchesFreshV2Schema() {
        createV1Database(upgradeDb)
        seedV1Data(upgradeDb)

        val store = LibraryStore(context, upgradeDb)
        try {
            assertEquals(3, store.readableDatabase.version)
            assertTrue(store.listSearchHistory().isEmpty())
            assertEquals(0, store.countMaterialPreferences())
            // Все прежние таблицы и данные на месте без изменения ключей/счётчиков.
            val favs = store.listFavorites(FavoriteFilterType.CATEGORY, 1)
            assertEquals(1, favs.size)
            assertEquals("card:series:id:646", favs[0].card.key)
            assertEquals("Сериал", favs[0].card.title)
            assertEquals(140L, favs[0].addedAt)
            assertEquals("Сериалы", favs[0].categoryName)
            val categories = store.getCategories()
            assertEquals(1, categories.size)
            assertEquals("сериалы", CategoryNameValidator.nameKey(categories[0].name))
            val history = store.listHistory()
            assertEquals(1, history.size)
            assertEquals("1", history[0].season)
            assertEquals("2", history[0].episode)
            assertEquals(321, history[0].timeSec)
            assertEquals(3000, history[0].durationSec)
            assertEquals(150L, history[0].updatedAt)
            assertEquals("done", store.getMeta("legacy_import_state"))
            assertEquals("1", store.getMeta("legacy_import_count"))
            assertNotNull(store.getCard("card:films:id:770"))
            assertEquals("Начало", store.getCard("card:films:id:770")!!.title)

            // Повторный старт безопасен и не дублирует данные.
            val saved = store.saveSearchQuery("  Матрица  ", 500)
            assertNotNull(saved)
            assertEquals(1, store.countSearchHistory())
            assertEquals("матрица", store.saveSearchQuery("  матрица ", 501)!!.query)
        } finally {
            store.close()
        }

        val reopened = LibraryStore(context, upgradeDb)
        try {
            assertEquals(3, reopened.readableDatabase.version)
            assertEquals(1, reopened.countSearchHistory())
            assertEquals("матрица", reopened.listSearchHistory()[0].query)
            assertEquals(1, reopened.countHistory())
            assertEquals(1, reopened.countAllFavorites())
            assertEquals(1, reopened.getCategories().size)
            assertEquals("done", reopened.getMeta("legacy_import_state"))
            assertEquals(210L, reopened.listFavorites(FavoriteFilterType.ALL).single().card.updatedAt)
        } finally {
            reopened.close()
        }

        // Чистая установка даёт ту же схему v2.
        val fresh = LibraryStore(context, freshDb)
        try {
            assertEquals(3, fresh.readableDatabase.version)
            fresh.readableDatabase.version
        } finally {
            fresh.close()
        }

        val upgradedRaw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(upgradeDb).path,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        val freshRaw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(freshDb).path,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        try {
            assertEquals(3, upgradedRaw.version)
            assertEquals(3, freshRaw.version)
            assertEquals(schemaSnapshot(freshRaw), schemaSnapshot(upgradedRaw))
            assertTrue(schemaSnapshot(upgradedRaw).any { it.contains("|search_history|") })
            assertTrue(schemaSnapshot(upgradedRaw).any { it.contains("|idx_search_history_used|") })
            assertTrue(schemaSnapshot(upgradedRaw).any { it.contains("|material_preferences|") })
        } finally {
            upgradedRaw.close()
            freshRaw.close()
        }
    }

    @Test
    fun searchHistoryNormalizesTrimsTo20DeletesAndClearsSeparately() {
        val store = LibraryStore(context, freshDb)
        try {
            assertNull(store.saveSearchQuery("   ", 1))
            assertNull(store.saveSearchQuery("", 2))
            assertNull(store.listSearchHistory().firstOrNull())

            val filmMeta = CardMeta("films", "/films/action/770-nachalo-2010.html", "770", "Начало", 2010, null)
            store.toggleFavorite(filmMeta, 10)
            store.saveProgress(filmMeta, null, null, "1", "Дубляж", "", 100, 1000, false, 11)

            for (i in 1..21) {
                val saved = store.saveSearchQuery("Запрос $i", 1000L + i)
                assertNotNull(saved)
            }
            val list = store.listSearchHistory()
            assertEquals(20, list.size)
            assertEquals("Запрос 21", list[0].query)
            assertEquals("Запрос 2", list[19].query)
            assertFalse(list.any { it.query == "Запрос 1" })
            assertEquals(20, store.countSearchHistory())

            // Повтор старого запроса в другом регистре/с пробелами перемещает наверх,
            // не создаёт дубль и сохраняет последний введённый регистр для показа.
            val repeated = store.saveSearchQuery("  зАПРОС   10  ", 2000)!!
            assertEquals("зАПРОС 10", repeated.query)
            val afterRepeat = store.listSearchHistory()
            assertEquals(20, afterRepeat.size)
            assertEquals("зАПРОС 10", afterRepeat[0].query)
            assertEquals(1, afterRepeat.count { it.queryKey == SearchHistoryRules.key("Запрос 10") })

            // Длина 120 code points.
            val long = store.saveSearchQuery("ж".repeat(130), 2001)!!
            assertEquals(120, long.query.length)

            // Удаление одного запроса не трогает остальные и историю просмотров/избранное.
            val target = afterRepeat[1]
            assertTrue(store.deleteSearchQuery(target.queryKey))
            assertFalse(store.deleteSearchQuery("missing-key"))
            assertEquals(19, store.countSearchHistory())
            assertEquals(1, store.countHistory())
            assertEquals(1, store.countAllFavorites())

            // Очистка истории поиска не очищает историю просмотров/избранное.
            assertEquals(19, store.clearSearchHistory())
            assertEquals(0, store.countSearchHistory())
            assertEquals(1, store.countHistory())
            assertEquals(1, store.countAllFavorites())
        } finally {
            store.close()
        }
    }

    @Test
    fun failedMigrationKeepsDatabaseFileAndRetryWorksAfterRepair() {
        createV1Database(brokenDb, withBadSearchTable = true)
        seedV1Data(brokenDb)
        val file = context.getDatabasePath(brokenDb)
        assertTrue(file.exists())

        val first = LibraryStore(context, brokenDb)
        val failure = runCatching { first.listSearchHistory() }.exceptionOrNull()
        assertNotNull("Неполная БД должна давать ошибку, а не молча удаляться", failure)
        runCatching { first.close() }
        assertTrue("БД не должна удаляться при ошибке миграции", file.exists())
        assertTrue(file.length() > 0)

        // Владелец/повтор исправляет неполную таблицу вручную; данные v1 целы.
        val raw = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            assertEquals(1, raw.version)
            raw.execSQL("DROP TABLE search_history")
        } finally {
            raw.close()
        }

        val retry = LibraryStore(context, brokenDb)
        try {
            assertEquals(3, retry.readableDatabase.version)
            assertEquals(0, retry.countSearchHistory())
            assertEquals(0, retry.countMaterialPreferences())
            assertEquals(1, retry.countHistory())
            assertEquals(1, retry.countAllFavorites())
            assertEquals("Сериал", retry.listFavorites(FavoriteFilterType.ALL).single().card.title)
        } finally {
            retry.close()
        }
    }

    @Test
    fun corruptDatabaseReportsErrorWithoutAutomaticDeletion() {
        val file = context.getDatabasePath(brokenDb)
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(512) { 0x5A })
        val store = LibraryStore(context, brokenDb)
        val failure = runCatching { store.listSearchHistory() }.exceptionOrNull()
        assertNotNull(failure)
        runCatching { store.close() }
        assertTrue(file.exists())
        assertEquals(512, file.length())
    }
}
