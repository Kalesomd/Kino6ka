package io.github.kalesomd.hdrezka

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class LibraryStoreInstrumentedTest {

    private lateinit var context: Context
    private lateinit var store: LibraryStore
    private var dbName = "stage2_test_${System.nanoTime()}.db"

    private fun meta(
        path: String = "/films/action/770-nachalo-2010.html",
        title: String = "Начало",
        id: String? = "770",
        kind: String = "films",
        year: Int? = 2010,
        poster: String? = "https://static.hdrezka.ac/p/770.jpg",
    ) = CardMeta(kind, path, id, title, year, poster)

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)
        store = LibraryStore(context, dbName)
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        runCatching { store.close() }
        context.deleteDatabase(dbName)
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun favoritesCategoriesAndUndoKeepDataSeparateFromHistory() {
        val first = store.toggleFavorite(meta(), now = 100)!!
        assertTrue(first.added)
        assertEquals(1, store.countAllFavorites())
        val second = store.toggleFavorite(meta(), now = 101)!!
        assertFalse(second.added)
        assertEquals(0, store.countAllFavorites())

        val cat = store.createCategory("  Мои   фильмы ", 102)
        assertEquals("Мои фильмы", cat.name)
        val added = store.toggleFavorite(meta(), now = 103)!!
        assertTrue(store.setFavoriteCategory(added.card.key, cat.id))
        assertEquals(1, store.getCategories().first { it.id == cat.id }.count)
        assertTrue(store.isFavoriteForMeta(meta()))

        // Противоречивые и служебные имена отклоняются.
        val errors = listOf(
            runCatching { store.createCategory("все", 104) }.exceptionOrNull(),
            runCatching { store.createCategory("мои ФИЛЬМЫ", 105) }.exceptionOrNull(),
            runCatching { store.createCategory("", 106) }.exceptionOrNull(),
            runCatching { store.createCategory("x".repeat(41), 107) }.exceptionOrNull(),
        )
        assertTrue(errors.all { it is IllegalArgumentException })

        val renamed = store.renameCategory(cat.id, "Драмы", 108)
        assertEquals("Драмы", renamed.name)
        val del = store.deleteCategory(cat.id)
        assertEquals(1, del)
        assertEquals(0, store.deleteCategory(0)) // несуществующая — 0, без падения
        assertEquals(1, store.countFavorites(FavoriteFilterType.UNCATEGORIZED))
        assertEquals(0, store.getCategories().size)

        // История не затрагивается удалением из избранного.
        store.saveProgress(meta(), null, null, "1", "Дубляж", "", 100, 1000, false, 110)
        assertEquals(1, store.countHistory())
        val removal = store.removeFavorite(added.card.key)!!
        assertEquals(0, store.countAllFavorites())
        assertEquals(1, store.countHistory())
        assertTrue(store.restoreFavorite(removal) != null)
        assertEquals(1, store.countAllFavorites())

        // Очистка избранного сохраняет пустые категории и историю.
        val emptyCat = store.createCategory("Пустая", 120)
        assertEquals(1, store.clearFavorites())
        assertEquals(0, store.countAllFavorites())
        assertEquals(1, store.getCategories().count { it.id == emptyCat.id })
        assertEquals(1, store.countHistory())
        val afterClear = store.saveProgress(meta(), null, null, "2", "Дубляж", "", 200, 1000, false, 130)!!
        assertEquals(200, afterClear.timeSec)
    }

    @Test
    fun identityLinksPathToIdAndPreservesCategoriesAndEpisodes() {
        val series = CardMeta(
            kind = "series",
            path = "/series/drama/646-vo-vse-tyazhkie-2008-latest.html",
            contentId = null,
            title = "Во все тяжкие",
            year = 2008,
            posterUrl = "https://static.hdrezka.ac/p/646.jpg",
        )
        val cat = store.createCategory("Сериалы", 10)
        val fav = store.toggleFavorite(series, 20)!!
        assertTrue(store.setFavoriteCategory(fav.card.key, cat.id))
        store.saveProgress(series, "1", "1", "5", "Дубляж", "", 100, 3000, false, 30)
        store.saveProgress(series, "1", "2", "5", "Дубляж", "", 150, 3000, false, 31)
        val pathKey = UrlPolicy.pathKey("series", series.path)
        assertEquals(pathKey, fav.card.key)

        // Появился подтверждённый ID: карточка связывается, категория и обе серии сохраняются.
        val withId = series.copy(contentId = "646", title = "Во все тяжкие (ID)")
        val updated = store.upsertCard(withId, 40)!!
        assertEquals(UrlPolicy.idKey("series", "646"), updated.key)
        val favs = store.listFavorites(FavoriteFilterType.CATEGORY, cat.id)
        assertEquals(1, favs.size)
        assertEquals(updated.key, favs[0].card.key)
        assertEquals("Сериалы", favs[0].categoryName)
        assertEquals(2, store.listHistory().size)
        assertTrue(store.listHistory().all { it.cardKey == updated.key })
        assertEquals("Во все тяжкие (ID)", updated.title)

        // Другой ID на том же пути не объединяется вслепую и не меняет ключ.
        val conflict = store.upsertCard(withId.copy(contentId = "999"), 50)!!
        assertEquals(updated.key, conflict.key)
        assertTrue(store.listHistory().all { it.cardKey == updated.key })
        // Одинаковые названия с разными ID — разные записи.
        val other = store.upsertCard(
            meta(path = "/films/action/771-other.html", title = "Начало", id = "771"),
            60,
        )!!
        assertEquals(UrlPolicy.idKey("films", "771"), other.key)
        store.toggleFavorite(meta(path = "/films/action/771-other.html", title = "Начало", id = "771"), 61)
        assertEquals(2, store.countAllFavorites())

        // Неполные метаданные не затирают название/год/постер.
        val partial = store.upsertCard(CardMeta("series", series.path, "646", "", null, null), 70)!!
        assertEquals("Во все тяжкие (ID)", partial.title)
        assertEquals(2008, partial.year)
        assertNotNull(partial.posterUrl)
    }

    @Test
    fun historyThresholdsUniquenessAndLimit100() {
        val film1 = meta(path = "/films/action/770-nachalo-2010.html", id = "770", title = "Начало")
        val film2 = meta(path = "/films/action/771-matrix.html", id = "771", title = "Матрица")
        val series = CardMeta("series", "/series/drama/646-x.html", "646", "Сериал", 2008, null)

        assertNull(store.saveProgress(film1, null, null, "1", "Дубляж", "", 0, 1000, false, 100))
        assertNull(store.saveProgress(film1, null, null, "1", "Дубляж", "", 4, 0, false, 101))
        val e1 = store.saveProgress(film1, null, null, "1", "Дубляж", "", 14, 1000, false, 103)!!
        assertFalse(e1.isResumable)
        val e2 = store.saveProgress(film1, null, null, "1", "Дубляж", "", 15, 1000, false, 104)!!
        assertTrue(e2.isResumable)
        val finished = store.saveProgress(film1, null, null, "1", "Дубляж", "", 950, 1000, false, 105)!!
        assertTrue(finished.finished)
        assertFalse(finished.isResumable)
        val ended = store.saveProgress(film1, null, null, "1", "Дубляж", "", 900, 1000, true, 106)!!
        assertTrue(ended.finished)
        val unknown = store.saveProgress(film2, null, null, "1", "Дубляж", "", 20, 0, false, 110)!!
        assertTrue(unknown.isResumable)
        assertEquals(2, store.countHistory())

        // Один фильм с разными season/episode нормализуется в одну запись.
        store.saveProgress(film1, "1", "2", "2", "Оригинал", "ru|Русский", 300, 1000, false, 120)
        val filmEntries = store.listHistory().filter { it.cardKey == e1.cardKey }
        assertEquals(1, filmEntries.size)
        assertEquals("", filmEntries[0].season)
        assertEquals("", filmEntries[0].episode)
        assertEquals(300, filmEntries[0].timeSec)

        // Сериал: две серии независимы, смена озвучки обновляет ту же запись.
        store.saveProgress(series, "1", "1", "5", "Дубляж", "", 100, 1000, false, 130)
        store.saveProgress(series, "1", "2", "5", "Дубляж", "", 200, 1000, false, 131)
        val updatedVoice = store.saveProgress(series, "1", "1", "6", "Оригинал", "en|English", 120, 1000, false, 132)!!
        assertEquals("6", updatedVoice.translator)
        assertEquals("Оригинал", updatedVoice.translatorName)
        assertEquals("en|English", updatedVoice.subtitle)
        assertEquals(2, store.listHistory().count { it.cardKey == UrlPolicy.idKey("series", "646") })

        // Лимит 100: 101-я запись вытесняет только самую старую позицию,
        // не затрагивая избранное и другие серии.
        store.toggleFavorite(series, 140)
        val extra = CardMeta("series", "/series/drama/900-long.html", "900", "Длинный", 2020, null)
        for (i in 1..101) {
            store.saveProgress(extra, "1", i.toString(), "1", "Дубляж", "", 100+i, 2000, false, 1000L + i)
        }
        assertEquals(MAX_HISTORY_ENTRIES, store.countHistory())
        assertTrue(store.listHistory().any { it.cardKey == UrlPolicy.idKey("series", "900") && it.episode == "101" })
        assertFalse(store.listHistory().any { it.cardKey == e1.cardKey })
        assertEquals(1, store.countAllFavorites())
    }

    @Test
    fun latestResumableSkipsFinishedAndKeepsFourIndependentEntries() {
        val filmA = meta(path = "/films/action/770-a.html", id = "770", title = "Первый")
        val filmB = meta(path = "/films/action/771-b.html", id = "771", title = "Второй")
        val series = CardMeta("series", "/series/drama/646-x.html", "646", "Сериал", 2008, null)
        store.saveProgress(filmA, null, null, "1", "Дубляж", "", 100, 1000, false, 100)
        store.saveProgress(filmB, null, null, "1", "Дубляж", "", 950, 1000, false, 200)
        // Самая свежая запись завершена; «Продолжить» выбирает следующую подходящую.
        assertEquals(UrlPolicy.idKey("films", "770"), store.latestResumable()!!.cardKey)
        store.saveProgress(series, "1", "1", "5", "Дубляж", "", 100, 1000, false, 300)
        store.saveProgress(series, "1", "2", "5", "Дубляж", "", 100, 1000, false, 400)
        assertEquals(4, store.countHistory())
        val latest = store.latestResumable()!!
        assertEquals(UrlPolicy.idKey("series", "646"), latest.cardKey)
        assertEquals("2", latest.episode)
        // 94,9% ещё продолжается, ровно 95% уже завершено.
        val almost = store.saveProgress(filmB, null, null, "1", "Дубляж", "", 949, 1000, false, 500)!!
        assertTrue(almost.isResumable)
        assertFalse(almost.finished)
        val exact = store.saveProgress(filmB, null, null, "1", "Дубляж", "", 950, 1000, false, 600)!!
        assertFalse(exact.isResumable)
        assertTrue(exact.finished)
        val later = store.saveProgress(filmB, null, null, "1", "Дубляж", "", 951, 1000, false, 700)!!
        assertTrue(later.finished)
        assertEquals(4, store.countHistory())
        // Неизвестная длительность не делится на ноль и остаётся пригодной.
        val unknown = store.saveProgress(filmA, null, null, "1", "Дубляж", "", 15, 0, false, 800)!!
        assertTrue(unknown.isResumable)
        assertFalse(unknown.finished)
        assertEquals(UrlPolicy.idKey("films", "770"), store.latestResumable()!!.cardKey)
    }

    @Test
    fun legacyImportIsAtomicDocumentedAndNeverResurrectsDeletedHistory() {
        val entries = listOf(
            LegacyResumeItem(0, "https://hdrezka-home.tv/films/action/770-a.html", "Начало", "770", "films", "/films/action/770-a.html", null, null, "1", "", 100, 1000, 500, false),
            LegacyResumeItem(1, "https://hdrezka.ag/films/action/770-a.html", "Начало", "770", "films", "/films/action/770-a.html", null, null, "2", "ru|Русский", 200, 1000, 600, false),
            LegacyResumeItem(2, "https://hdrezka-home.tv/series/drama/646-x.html", "Сериал", "646", "series", "/series/drama/646-x.html", "1", "1", "5", "", 50, 1000, 400, true),
            LegacyResumeItem(3, "https://hdrezka-home.tv/films/action/770-a.html", "Начало", "770", "films", "/films/action/770-a.html", null, null, "3", "", 250, 1000, 600, false),
        )
        val failed = AtomicBoolean(false)
        val thrown = runCatching {
            store.importLegacyEntries(entries, 0, keepSource = false, now = 1L, onBeforeCommit = {
                failed.set(true)
                throw RuntimeException("simulated failure")
            })
        }.exceptionOrNull()
        assertNotNull(thrown)
        assertEquals(0, store.countHistory())
        assertNull(store.getMeta(LibraryStore.META_IMPORT_STATE))

        val outcome = store.importLegacyEntries(entries, 0, keepSource = false, now = 2L)
        assertEquals(4, outcome.imported)
        assertFalse(outcome.alreadyDone)
        assertEquals(2, store.countHistory())
        val film = store.findHistoryByKey(UrlPolicy.idKey("films", "770"), "", "")!!
        // Более свежий (600 > 500) побеждает; равные даты 600 у idx1 и idx3
        // сохраняют стабильный порядок — остаётся первый встреченный (idx1).
        assertEquals(200, film.timeSec)
        assertEquals("2", film.translator)
        assertEquals("ru|Русский", film.subtitle)
        assertEquals(600L, film.updatedAt)
        val series = store.findHistoryByKey(UrlPolicy.idKey("series", "646"), "1", "1")!!
        assertEquals(50, series.timeSec)
        assertTrue(series.finished)

        val again = store.importLegacyEntries(entries, 0, keepSource = false, now = 3L)
        assertTrue(again.alreadyDone)
        assertEquals(2, store.countHistory())

        // Удалённая история не возвращается ни повторным импортом, ни очисткой.
        store.clearHistory()
        assertEquals(0, store.countHistory())
        store.importLegacyEntries(entries, 0, keepSource = false, now = 4L)
        assertEquals(0, store.countHistory())
    }

    @Test
    fun migrationOrchestrationHandlesValidBrokenPartialAndCrashCleanup() {
        val prefs = context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE)
        val migration = LegacyMigration(context, store)
        val hosts = listOf("hdrezka-home.tv", "hdrezka.ag")

        // Настройки не должны теряться.
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.FAVORITES
        settings.seekStepSeconds = 30

        val raw = """
            [
              {"url":"https://hdrezka-home.tv/films/action/770-a.html","title":"Начало","content_id":"770","kind":"films","time":100,"duration":1000,"updated_at":111,"finished":false},
              {"url":"https://hdrezka.ag/series/drama/646-x.html","title":"Сериал","content_id":"646","kind":"series","season":"1","episode":"2","translator":"5","subtitle":"ru|Русский","time":200,"duration":3000,"updated_at":222,"finished":true},
              {"url":"https://hdrezka-home.tv/films/action/771-b.html","title":"Второй","content_id":"771","kind":"films","time":300,"duration":2000,"updated_at":333,"finished":false}
            ]
        """.trimIndent()
        prefs.edit().putString(LibraryStore.KEY_LEGACY, raw).commit()
        val out = migration.migrate(hosts)
        assertTrue(out is MigrationOutcome.Imported)
        assertEquals(3, store.countHistory())
        assertFalse(prefs.contains(LibraryStore.KEY_LEGACY))
        assertEquals(StartDestination.FAVORITES, settings.startDestination)
        assertEquals(30, settings.seekStepSeconds)
        assertTrue(migration.migrate(hosts) is MigrationOutcome.AlreadyDone)
        assertEquals(3, store.countHistory())

        // Сбой между фиксацией транзакции и удалением ключа: повтор не дублирует.
        prefs.edit().putString(LibraryStore.KEY_LEGACY, raw).commit()
        store.setMeta(LibraryStore.META_IMPORT_STATE, LibraryStore.IMPORT_STATE_DONE)
        store.setMeta(LibraryStore.META_SOURCE_KEPT, "0")
        assertTrue(migration.migrate(hosts) is MigrationOutcome.AlreadyDone)
        assertFalse(prefs.contains(LibraryStore.KEY_LEGACY))
        assertEquals(3, store.countHistory())

        // Битый JSON: исходник сохранён, приложение не падает.
        prefs.edit().putString(LibraryStore.KEY_LEGACY, "{broken").commit()
        store.setMeta(LibraryStore.META_IMPORT_STATE, "")
        assertEquals(MigrationOutcome.ParseError, migration.migrate(hosts))
        assertTrue(prefs.contains(LibraryStore.KEY_LEGACY))
        assertTrue(migration.clearLegacyRemainder())
        assertFalse(prefs.contains(LibraryStore.KEY_LEGACY))

        // Частичный перенос: один испорченный элемент, исходник остаётся,
        // повтор безопасен, удалённая запись не возвращается.
        context.deleteDatabase(dbName)
        store.close()
        store = LibraryStore(context, dbName)
        store.setMeta(LibraryStore.META_IMPORT_STATE, "")
        val partial = """
            [
              {"url":"javascript:alert(1)","title":"bad"},
              {"url":"https://hdrezka-home.tv/films/action/771-b.html","title":"Второй","content_id":"771","kind":"films","time":300,"duration":2000,"updated_at":333,"finished":false}
            ]
        """.trimIndent()
        prefs.edit().putString(LibraryStore.KEY_LEGACY, partial).commit()
        val partialOut = migration.migrate(hosts)
        assertTrue(partialOut is MigrationOutcome.Imported)
        assertTrue((partialOut as MigrationOutcome.Imported).keptSource)
        assertEquals(1, store.countHistory())
        assertTrue(prefs.contains(LibraryStore.KEY_LEGACY))
        store.clearHistory()
        assertTrue(migration.migrate(hosts) is MigrationOutcome.AlreadyDone)
        assertEquals(0, store.countHistory())
        assertTrue(migration.clearLegacyRemainder())
        assertFalse(prefs.contains(LibraryStore.KEY_LEGACY))
    }

    @Test
    fun parseErrorAllowsRetryAfterSourceFixWithoutDuplicates() {
        val prefs = context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE)
        val hosts = listOf("hdrezka-home.tv", "hdrezka.ag")
        val broken = "{broken json"
        prefs.edit().putString(LibraryStore.KEY_LEGACY, broken).commit()

        val first = LegacyMigration(context, store).migrate(hosts)
        assertEquals(MigrationOutcome.ParseError, first)
        assertEquals(0, store.countHistory())
        assertEquals(LibraryStore.IMPORT_STATE_PARSE_ERROR, store.getMeta(LibraryStore.META_IMPORT_STATE))
        assertEquals(broken, prefs.getString(LibraryStore.KEY_LEGACY, null))

        // Повтор при всё ещё битом источнике безопасен: исходник на месте, дублей нет.
        val second = LegacyMigration(context, store).migrate(hosts)
        assertEquals(MigrationOutcome.ParseError, second)
        assertEquals(0, store.countHistory())
        assertEquals(broken, prefs.getString(LibraryStore.KEY_LEGACY, null))

        // Данные исправлены (дубль с другого зеркала + серия); повторный перенос
        // должен пройти, сохранить исходник до проверки и затем удалить его.
        val fixed = """
            [
              {"url":"https://hdrezka-home.tv/films/action/770-nachalo-2010.html","title":"Начало","content_id":"770","kind":"films","time":100,"duration":1000,"updated_at":111,"finished":false},
              {"url":"https://hdrezka.ag/films/action/770-nachalo-2010.html","title":"Начало","content_id":"770","kind":"films","time":200,"duration":1000,"updated_at":222,"finished":false},
              {"url":"https://hdrezka-home.tv/series/drama/646-x.html","title":"Сериал","content_id":"646","kind":"series","season":"1","episode":"2","translator":"5","subtitle":"ru|Русский","time":300,"duration":3000,"updated_at":333,"finished":false}
            ]
        """.trimIndent()
        prefs.edit().putString(LibraryStore.KEY_LEGACY, fixed).commit()

        val retry = LegacyMigration(context, store).migrate(hosts)
        assertTrue(retry is MigrationOutcome.Imported)
        retry as MigrationOutcome.Imported
        assertEquals(3, retry.count)
        assertEquals(0, retry.skipped)
        assertFalse(retry.keptSource)
        assertEquals(2, store.countHistory())
        val film = store.findHistoryByKey(UrlPolicy.idKey("films", "770"), "", "")!!
        assertEquals(200, film.timeSec)
        assertEquals(222L, film.updatedAt)
        val series = store.findHistoryByKey(UrlPolicy.idKey("series", "646"), "1", "2")!!
        assertEquals(300, series.timeSec)
        assertEquals("5", series.translator)
        assertEquals("ru|Русский", series.subtitle)
        assertEquals(LibraryStore.IMPORT_STATE_DONE, store.getMeta(LibraryStore.META_IMPORT_STATE))
        assertFalse(prefs.contains(LibraryStore.KEY_LEGACY))

        // Повторный запуск после успеха не создаёт дублей и ничего не импортирует.
        val afterSuccess = LegacyMigration(context, store).migrate(hosts)
        assertTrue(afterSuccess is MigrationOutcome.AlreadyDone)
        assertEquals(2, store.countHistory())
    }

    @Test
    fun posterCacheLimitsDecodeAndClearOnlyItsFiles() {
        val root = File(context.cacheDir, "stage2_poster_${System.nanoTime()}").apply { mkdirs() }
        val dir = File(root, "thumbs").apply { mkdirs() }
        val sibling = File(root, "keep.txt").apply { writeText("keep") }
        val cache = PosterCache(dir, limitBytes = 500_000L)

        val bitmap = Bitmap.createBitmap(800, 1200, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.RED)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        val bytes = out.toByteArray()
        val stored = cache.storeThumbnail("https://static.hdrezka.ac/p/1.jpg", bytes)
        assertNotNull(stored)
        assertTrue(stored!!.width <= POSTER_THUMB_MAX_SIDE && stored.height <= POSTER_THUMB_MAX_SIDE)
        val file = cache.fileFor("https://static.hdrezka.ac/p/1.jpg")
        assertTrue(file.exists())
        assertEquals(1, cache.fileCount())

        // Повреждённый файл не считается валидным, новые данные не пишутся.
        assertNull(cache.storeThumbnail("https://static.hdrezka.ac/p/bad.jpg", byteArrayOf(1, 2, 3)))
        assertNull(cache.load("http://static.hdrezka.ac/p/1.jpg"))
        assertNull(cache.load("https://127.0.0.1/p.jpg"))

        // Лимит: старые файлы вытесняются, новые остаются.
        val dummyOld = File(dir, "old.thumb").apply { writeBytes(ByteArray(600_000)); setLastModified(10_000L) }
        val stored2 = cache.storeThumbnail("https://static.hdrezka.ac/p/2.jpg", bytes)
        assertNotNull(stored2)
        assertTrue(cache.sizeBytes() <= 500_000L)
        assertFalse(dummyOld.exists())

        // Очистка удаляет только собственный каталог миниатюр.
        assertTrue(cache.clear())
        assertEquals(0, cache.fileCount())
        assertTrue(sibling.exists())
        assertTrue(cache.clear()) // повторная очистка безопасна
        root.deleteRecursively()
    }
}
