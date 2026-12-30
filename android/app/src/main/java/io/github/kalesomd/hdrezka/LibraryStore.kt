package io.github.kalesomd.hdrezka

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import java.util.Locale

data class FavoriteRemoval(
    val cardKey: String,
    val addedAt: Long,
    val categoryId: Long?,
    val categoryName: String?,
)

data class FavoriteToggleResult(
    val added: Boolean,
    val card: CardRecord,
    val favorite: FavoriteRecord?,
    val removed: FavoriteRemoval?,
)

data class LegacyImportOutcome(
    val imported: Int,
    val skipped: Int,
    val alreadyDone: Boolean,
    val keptSource: Boolean,
)

data class SearchQueryRecord(
    val queryKey: String,
    val query: String,
    val usedAt: Long,
)

data class MaterialPreferences(
    val path: String,
    val translatorId: String = "",
    val translatorLabel: String = "",
    val subtitleId: String = "",
    val subtitleLabel: String = "",
    val subtitleLanguage: String = "",
    val subtitleExplicitOff: Boolean = false,
    val updatedAt: Long = 0L,
)

/**
 * Локальная библиотека (FR-11..FR-14): SQLiteOpenHelper, транзакции,
 * параметризованные запросы и индексы. Все методы синхронизированы;
 * вызывающая сторона обязана выполнять их вне главного потока.
 */
class LibraryStore(
    context: Context,
    dbName: String = DB_NAME,
) : SQLiteOpenHelper(
    context.applicationContext,
    dbName,
    null,
    DB_VERSION,
    KeepDatabaseErrorHandler,
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createSchemaV1(db)
        createSchemaV2(db)
        createSchemaV3(db)
    }

    private fun createSchemaV1(db: SQLiteDatabase) {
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
    }

    private fun createSchemaV2(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE search_history (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                query_key TEXT NOT NULL UNIQUE,
                query_text TEXT NOT NULL,
                used_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_search_history_used ON search_history(used_at DESC, id DESC)")
    }

    private fun createSchemaV3(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE material_preferences (
                path TEXT PRIMARY KEY NOT NULL,
                translator_id TEXT NOT NULL DEFAULT '',
                translator_label TEXT NOT NULL DEFAULT '',
                subtitle_id TEXT NOT NULL DEFAULT '',
                subtitle_label TEXT NOT NULL DEFAULT '',
                subtitle_language TEXT NOT NULL DEFAULT '',
                subtitle_explicit_off INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_material_preferences_updated ON material_preferences(updated_at DESC)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Последовательные миграции без удаления БД: v1 -> v2 добавляет таблицу
        // истории поиска, v2 -> v3 — только material_preferences; существующие
        // cards/favorites/history/search_history/meta сохраняются.
        if (oldVersion < 1) createSchemaV1(db)
        if (oldVersion < 2) createSchemaV2(db)
        if (oldVersion < 3) createSchemaV3(db)
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw SQLiteException("Database downgrade is not supported: $oldVersion -> $newVersion")
    }

    /* ---------- Служебные данные ---------- */

    @Synchronized
    fun getMeta(key: String): String? =
        readableDatabase.query("meta", arrayOf("value"), "key=?", arrayOf(key), null, null, null).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    @Synchronized
    fun setMeta(key: String, value: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            putMeta(db, key, value)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun putMeta(db: SQLiteDatabase, key: String, value: String) {
        val values = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        db.insertWithOnConflict("meta", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /* ---------- Карточки ---------- */

    private fun normalizeMeta(meta: CardMeta): CardMeta? {
        val kind = meta.kind.trim().lowercase(Locale.ROOT).takeIf { it in UrlPolicy.KINDS } ?: return null
        val path = UrlPolicy.canonicalTitlePath(meta.path) ?: return null
        if (UrlPolicy.kindFromPath(path) != kind) return null
        val id = meta.contentId?.trim()?.takeIf { UrlPolicy.isValidContentId(it) }
        val title = TitlePolicy.sanitize(meta.title).let { if (TitlePolicy.isUnsafe(it)) "" else it }
        val year = meta.year?.takeIf { it in 1800..2200 }
        val poster = UrlPolicy.validatePosterUrl(meta.posterUrl)
        return CardMeta(kind = kind, path = path, contentId = id, title = title, year = year, posterUrl = poster)
    }

    @Synchronized
    fun findCardForMeta(meta: CardMeta): CardRecord? {
        val clean = normalizeMeta(meta) ?: return null
        val db = readableDatabase
        val byPath = queryCardByPath(db, clean.kind, clean.path)
        if (byPath != null) return byPath
        val byId = clean.contentId?.let { queryCardByContentId(db, clean.kind, it) }
        // Тот же ID на другом пути — противоречие, а не та же карточка.
        return byId?.takeIf { it.path == clean.path }
    }

    @Synchronized
    fun getCard(cardKey: String): CardRecord? = queryCardByKey(readableDatabase, cardKey)

    @Synchronized
    fun upsertCard(meta: CardMeta, now: Long = System.currentTimeMillis()): CardRecord? {
        val clean = normalizeMeta(meta) ?: return null
        val db = writableDatabase
        db.beginTransaction()
        try {
            val card = upsertCardDb(db, clean, now)
            db.setTransactionSuccessful()
            return card
        } finally {
            db.endTransaction()
        }
    }

    private fun upsertCardDb(db: SQLiteDatabase, clean: CardMeta, now: Long): CardRecord? {
        val byPath = queryCardByPath(db, clean.kind, clean.path)
        val byId = clean.contentId?.let { queryCardByContentId(db, clean.kind, it) }

        if (byId != null && byPath != null && byId.key != byPath.key) {
            // Конфликт: один ID и путь уже принадлежат разным карточкам.
            // Не объединяем вслепую; работаем с карточкой пути, ID не перезаписываем.
            updateCardMetadata(db, byPath.key, clean.copy(contentId = null), now)
            return queryCardByKey(db, byPath.key)
        }
        if (byId != null) {
            if (byId.path != clean.path) {
                // Тот же ID на другом пути — противоречие; не объединяем.
                val pathKey = UrlPolicy.pathKey(clean.kind, clean.path)
                val existingPath = queryCardByKey(db, pathKey)
                if (existingPath != null) {
                    updateCardMetadata(db, pathKey, clean.copy(contentId = null), now)
                    return queryCardByKey(db, pathKey)
                }
                insertCard(db, pathKey, clean.copy(contentId = null), now)
                return queryCardByKey(db, pathKey)
            }
            updateCardMetadata(db, byId.key, clean, now)
            return queryCardByKey(db, byId.key)
        }
        if (byPath != null) {
            val existingId = byPath.contentId
            val incomingId = clean.contentId
            if (existingId != null && incomingId != null && existingId != incomingId) {
                // Противоречащий ID для того же пути: оставляем прежнюю карточку без объединения.
                return byPath
            }
            if (existingId == null && incomingId != null) {
                // Появление подтверждённого ID после записи по пути: связываем транзакционно.
                val newKey = UrlPolicy.idKey(clean.kind, incomingId)
                val values = ContentValues().apply {
                    put("card_key", newKey)
                    put("content_id", incomingId)
                    if (clean.title.isNotEmpty()) put("title", clean.title)
                    clean.year?.let { put("year", it) }
                    clean.posterUrl?.let { put("poster_url", it) }
                    put("updated_at", now)
                }
                db.update("cards", values, "card_key=?", arrayOf(byPath.key))
                // Страховка, если внешние ключи не включены на нестандартной сборке.
                val childFav = ContentValues().apply { put("card_key", newKey) }
                db.update("favorites", childFav, "card_key=?", arrayOf(byPath.key))
                db.update("history", childFav, "card_key=?", arrayOf(byPath.key))
                return queryCardByKey(db, newKey)
            }
            updateCardMetadata(db, byPath.key, clean, now)
            return queryCardByKey(db, byPath.key)
        }
        val key = clean.contentId?.let { UrlPolicy.idKey(clean.kind, it) }
            ?: UrlPolicy.pathKey(clean.kind, clean.path)
        insertCard(db, key, clean, now)
        return queryCardByKey(db, key)
    }

    private fun insertCard(db: SQLiteDatabase, key: String, meta: CardMeta, now: Long) {
        val values = ContentValues().apply {
            put("card_key", key)
            put("kind", meta.kind)
            meta.contentId?.let { put("content_id", it) }
            put("path", meta.path)
            put("title", meta.title)
            meta.year?.let { put("year", it) }
            meta.posterUrl?.let { put("poster_url", it) }
            put("created_at", now)
            put("updated_at", now)
        }
        db.insertOrThrow("cards", null, values)
    }

    private fun updateCardMetadata(db: SQLiteDatabase, key: String, meta: CardMeta, now: Long) {
        val values = ContentValues().apply {
            if (meta.title.isNotEmpty()) put("title", meta.title)
            meta.year?.let { put("year", it) }
            meta.posterUrl?.let { put("poster_url", it) }
            put("updated_at", now)
        }
        db.update("cards", values, "card_key=?", arrayOf(key))
    }

    private fun queryCardByKey(db: SQLiteDatabase, key: String): CardRecord? =
        queryOneCard(db, "card_key=?", arrayOf(key))

    private fun queryCardByPath(db: SQLiteDatabase, kind: String, path: String): CardRecord? =
        queryOneCard(db, "kind=? AND path=?", arrayOf(kind, path))

    private fun queryCardByContentId(db: SQLiteDatabase, kind: String, contentId: String): CardRecord? =
        queryOneCard(db, "kind=? AND content_id=?", arrayOf(kind, contentId))

    private fun queryOneCard(db: SQLiteDatabase, where: String, args: Array<String>): CardRecord? =
        db.query(
            "cards",
            arrayOf("card_key", "kind", "content_id", "path", "title", "year", "poster_url", "created_at", "updated_at"),
            where,
            args,
            null,
            null,
            null,
            "1",
        ).use { c -> if (c.moveToFirst()) readCard(c) else null }

    private fun readCard(c: Cursor): CardRecord = CardRecord(
        key = c.getString(0),
        kind = c.getString(1),
        contentId = if (c.isNull(2)) null else c.getString(2),
        path = c.getString(3),
        title = c.getString(4),
        year = if (c.isNull(5)) null else c.getInt(5),
        posterUrl = if (c.isNull(6)) null else c.getString(6),
        createdAt = c.getLong(7),
        updatedAt = c.getLong(8),
    )

    /* ---------- Избранное и категории ---------- */

    @Synchronized
    fun isFavoriteForMeta(meta: CardMeta): Boolean {
        val card = findCardForMeta(meta) ?: return false
        return readableDatabase.query(
            "favorites",
            arrayOf("card_key"),
            "card_key=?",
            arrayOf(card.key),
            null,
            null,
            null,
            "1",
        ).use { it.moveToFirst() }
    }

    @Synchronized
    fun toggleFavorite(meta: CardMeta, now: Long = System.currentTimeMillis()): FavoriteToggleResult? {
        val clean = normalizeMeta(meta) ?: return null
        if (clean.title.isEmpty() || TitlePolicy.isUnsafe(clean.title)) return null
        val db = writableDatabase
        db.beginTransaction()
        try {
            val card = upsertCardDb(db, clean, now) ?: return null
            val existing = queryFavorite(db, card.key)
            if (existing != null) {
                val removed = FavoriteRemoval(card.key, existing.addedAt, existing.categoryId, existing.categoryName)
                db.delete("favorites", "card_key=?", arrayOf(card.key))
                db.setTransactionSuccessful()
                return FavoriteToggleResult(added = false, card = card, favorite = null, removed = removed)
            }
            val values = ContentValues().apply {
                put("card_key", card.key)
                put("added_at", now)
                putNull("category_id")
            }
            db.insertOrThrow("favorites", null, values)
            val favorite = FavoriteRecord(card, now, null, null)
            db.setTransactionSuccessful()
            return FavoriteToggleResult(added = true, card = card, favorite = favorite, removed = null)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun removeFavorite(cardKey: String): FavoriteRemoval? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = queryFavorite(db, cardKey) ?: return null
            db.delete("favorites", "card_key=?", arrayOf(cardKey))
            db.setTransactionSuccessful()
            return FavoriteRemoval(cardKey, existing.addedAt, existing.categoryId, existing.categoryName)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun restoreFavorite(removal: FavoriteRemoval): FavoriteRecord? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val card = queryCardByKey(db, removal.cardKey) ?: return null
            val categoryId = removal.categoryId?.takeIf { categoryExists(db, it) }
            val values = ContentValues().apply {
                put("card_key", removal.cardKey)
                put("added_at", removal.addedAt)
                if (categoryId != null) put("category_id", categoryId) else putNull("category_id")
            }
            db.insertWithOnConflict("favorites", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            val favorite = queryFavorite(db, removal.cardKey)
            db.setTransactionSuccessful()
            return favorite ?: FavoriteRecord(card, removal.addedAt, categoryId, null)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun setFavoriteCategory(cardKey: String, categoryId: Long?): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (categoryId != null && !categoryExists(db, categoryId)) return false
            val values = ContentValues().apply {
                if (categoryId != null) put("category_id", categoryId) else putNull("category_id")
            }
            val updated = db.update("favorites", values, "card_key=?", arrayOf(cardKey))
            db.setTransactionSuccessful()
            return updated > 0
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun listFavorites(
        filter: FavoriteFilterType,
        categoryId: Long? = null,
        limit: Int = 60,
        offset: Int = 0,
    ): List<FavoriteRecord> {
        val db = readableDatabase
        val where: String
        val args: Array<String>
        when (filter) {
            FavoriteFilterType.ALL -> {
                where = "1=1"; args = emptyArray()
            }
            FavoriteFilterType.UNCATEGORIZED -> {
                where = "f.category_id IS NULL"; args = emptyArray()
            }
            FavoriteFilterType.CATEGORY -> {
                where = "f.category_id=?"; args = arrayOf((categoryId ?: -1L).toString())
            }
        }
        val sql = """
            SELECT c.card_key, c.kind, c.content_id, c.path, c.title, c.year, c.poster_url,
                   c.created_at, c.updated_at, f.added_at, f.category_id, cat.name
            FROM favorites f
            JOIN cards c ON c.card_key = f.card_key
            LEFT JOIN favorite_categories cat ON cat.id = f.category_id
            WHERE $where
            ORDER BY f.added_at DESC, f.card_key ASC
            LIMIT ? OFFSET ?
        """.trimIndent()
        val result = ArrayList<FavoriteRecord>()
        db.rawQuery(sql, args + arrayOf(limit.coerceAtLeast(0).toString(), offset.coerceAtLeast(0).toString())).use { c ->
            while (c.moveToNext()) {
                val card = CardRecord(
                    key = c.getString(0),
                    kind = c.getString(1),
                    contentId = if (c.isNull(2)) null else c.getString(2),
                    path = c.getString(3),
                    title = c.getString(4),
                    year = if (c.isNull(5)) null else c.getInt(5),
                    posterUrl = if (c.isNull(6)) null else c.getString(6),
                    createdAt = c.getLong(7),
                    updatedAt = c.getLong(8),
                )
                result.add(
                    FavoriteRecord(
                        card = card,
                        addedAt = c.getLong(9),
                        categoryId = if (c.isNull(10)) null else c.getLong(10),
                        categoryName = if (c.isNull(11)) null else c.getString(11),
                    ),
                )
            }
        }
        return result
    }

    @Synchronized
    fun countFavorites(filter: FavoriteFilterType, categoryId: Long? = null): Int {
        val db = readableDatabase
        val where: String
        val args: Array<String>
        when (filter) {
            FavoriteFilterType.ALL -> { where = "1=1"; args = emptyArray() }
            FavoriteFilterType.UNCATEGORIZED -> { where = "category_id IS NULL"; args = emptyArray() }
            FavoriteFilterType.CATEGORY -> { where = "category_id=?"; args = arrayOf((categoryId ?: -1L).toString()) }
        }
        return db.rawQuery("SELECT COUNT(*) FROM favorites WHERE $where", args).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    @Synchronized
    fun countAllFavorites(): Int = countFavorites(FavoriteFilterType.ALL)

    @Synchronized
    fun clearFavorites(): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.delete("favorites", null, null)
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getCategories(): List<CategoryRecord> {
        val result = ArrayList<CategoryRecord>()
        val sql = """
            SELECT c.id, c.name, c.sort_order, COUNT(f.card_key)
            FROM favorite_categories c
            LEFT JOIN favorites f ON f.category_id = c.id
            GROUP BY c.id, c.name, c.sort_order
            ORDER BY c.sort_order ASC, c.id ASC
        """.trimIndent()
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                result.add(CategoryRecord(c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3)))
            }
        }
        return result
    }

    @Synchronized
    fun createCategory(rawName: String, now: Long = System.currentTimeMillis()): CategoryRecord {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existing = categoryNames(db)
            CategoryNameValidator.validate(rawName, existing)?.let { throw IllegalArgumentException(it.name) }
            val name = CategoryNameValidator.normalize(rawName)
            val order = db.rawQuery("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM favorite_categories", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            val values = ContentValues().apply {
                put("name", name)
                put("name_key", CategoryNameValidator.nameKey(name))
                put("sort_order", order)
                put("created_at", now)
                put("updated_at", now)
            }
            val id = db.insertOrThrow("favorite_categories", null, values)
            db.setTransactionSuccessful()
            return CategoryRecord(id, name, order, 0)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun renameCategory(id: Long, rawName: String, now: Long = System.currentTimeMillis()): CategoryRecord {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = queryCategory(db, id) ?: throw IllegalArgumentException("Категория не найдена")
            val existing = categoryNames(db).filter { findCategoryIdByName(db, it) != id }
            CategoryNameValidator.validate(rawName, existing)?.let { throw IllegalArgumentException(it.name) }
            val name = CategoryNameValidator.normalize(rawName)
            val values = ContentValues().apply {
                put("name", name)
                put("name_key", CategoryNameValidator.nameKey(name))
                put("updated_at", now)
            }
            db.update("favorite_categories", values, "id=?", arrayOf(id.toString()))
            val count = countFavorites(FavoriteFilterType.CATEGORY, id)
            db.setTransactionSuccessful()
            return CategoryRecord(id, name, current.sortOrder, count)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun deleteCategory(id: Long): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val moved = ContentValues().apply { putNull("category_id") }
            val count = db.update("favorites", moved, "category_id=?", arrayOf(id.toString()))
            db.delete("favorite_categories", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun getCategory(id: Long): CategoryRecord? = queryCategory(readableDatabase, id)

    private fun queryCategory(db: SQLiteDatabase, id: Long): CategoryRecord? =
        db.query(
            "favorite_categories",
            arrayOf("id", "name", "sort_order"),
            "id=?",
            arrayOf(id.toString()),
            null,
            null,
            null,
            "1",
        ).use { c ->
            if (c.moveToFirst()) CategoryRecord(c.getLong(0), c.getString(1), c.getInt(2)) else null
        }

    private fun categoryExists(db: SQLiteDatabase, id: Long): Boolean =
        db.query("favorite_categories", arrayOf("id"), "id=?", arrayOf(id.toString()), null, null, null, "1")
            .use { it.moveToFirst() }

    private fun categoryNames(db: SQLiteDatabase): List<String> {
        val names = ArrayList<String>()
        db.rawQuery("SELECT name FROM favorite_categories ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) names.add(c.getString(0))
        }
        return names
    }

    private fun findCategoryIdByName(db: SQLiteDatabase, name: String): Long? =
        db.query(
            "favorite_categories",
            arrayOf("id"),
            "name_key=?",
            arrayOf(CategoryNameValidator.nameKey(name)),
            null,
            null,
            null,
            "1",
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    private fun queryFavorite(db: SQLiteDatabase, cardKey: String): FavoriteRecord? {
        val sql = """
            SELECT c.card_key, c.kind, c.content_id, c.path, c.title, c.year, c.poster_url,
                   c.created_at, c.updated_at, f.added_at, f.category_id, cat.name
            FROM favorites f
            JOIN cards c ON c.card_key = f.card_key
            LEFT JOIN favorite_categories cat ON cat.id = f.category_id
            WHERE f.card_key = ?
            LIMIT 1
        """.trimIndent()
        return db.rawQuery(sql, arrayOf(cardKey)).use { c ->
            if (!c.moveToFirst()) return null
            val card = CardRecord(
                key = c.getString(0),
                kind = c.getString(1),
                contentId = if (c.isNull(2)) null else c.getString(2),
                path = c.getString(3),
                title = c.getString(4),
                year = if (c.isNull(5)) null else c.getInt(5),
                posterUrl = if (c.isNull(6)) null else c.getString(6),
                createdAt = c.getLong(7),
                updatedAt = c.getLong(8),
            )
            FavoriteRecord(
                card = card,
                addedAt = c.getLong(9),
                categoryId = if (c.isNull(10)) null else c.getLong(10),
                categoryName = if (c.isNull(11)) null else c.getString(11),
            )
        }
    }

    /* ---------- История ---------- */

    @Synchronized
    fun saveProgress(
        meta: CardMeta,
        season: String?,
        episode: String?,
        translator: String?,
        translatorName: String?,
        subtitle: String?,
        timeSec: Int,
        durationSec: Int,
        ended: Boolean,
        now: Long = System.currentTimeMillis(),
    ): HistoryRecord? {
        if (TitlePolicy.isUnsafe(meta.title)) return null
        val clean = normalizeMeta(meta) ?: return null
        val safeTime = timeSec.coerceAtLeast(0)
        val safeDuration = durationSec.coerceAtLeast(0)
        if (!HistoryRules.shouldSave(safeTime, safeDuration, ended)) return null
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingCard = queryCardByPath(db, clean.kind, clean.path)
                ?: clean.contentId?.let { queryCardByContentId(db, clean.kind, it) }
                    ?.takeIf { it.path == clean.path }
            if (clean.title.isEmpty() && existingCard == null) return null
            val card = upsertCardDb(db, clean, now) ?: return null
            if (card.title.isBlank()) {
                // Не создаём запись без названия, если карточка ранее не имела его.
                return null
            }
            val normSeason = HistoryRules.normalizeSeason(card.kind, season)
            val normEpisode = HistoryRules.normalizeEpisode(card.kind, episode)
            val existing = queryHistoryByKey(db, card.key, normSeason, normEpisode)
            val finished = HistoryRules.isFinished(safeTime, safeDuration, ended)
            val inTranslator = translator.orEmpty().trim().take(120)
            val inTranslatorName = translatorName.orEmpty().trim().take(120)
            val inSubtitle = subtitle.orEmpty().trim().take(120)
            if (existing == null) {
                val values = ContentValues().apply {
                    put("card_key", card.key)
                    put("season", normSeason)
                    put("episode", normEpisode)
                    put("translator", inTranslator)
                    put("translator_name", inTranslatorName)
                    put("subtitle", inSubtitle)
                    put("time_sec", safeTime)
                    put("duration_sec", safeDuration)
                    put("updated_at", now)
                    put("finished", if (finished) 1 else 0)
                }
                db.insertOrThrow("history", null, values)
            } else {
                val sameTranslator = inTranslator.isNotEmpty() && inTranslator == existing.translator
                val outTranslator = if (inTranslator.isNotEmpty()) inTranslator else existing.translator
                val outTranslatorName = when {
                    inTranslator.isEmpty() -> existing.translatorName
                    inTranslatorName.isNotEmpty() -> inTranslatorName
                    sameTranslator -> existing.translatorName
                    else -> ""
                }
                val values = ContentValues().apply {
                    put("translator", outTranslator)
                    put("translator_name", outTranslatorName)
                    put("subtitle", inSubtitle)
                    put("time_sec", safeTime)
                    put("duration_sec", safeDuration)
                    put("updated_at", now)
                    put("finished", if (finished) 1 else 0)
                }
                db.update("history", values, "id=?", arrayOf(existing.id.toString()))
            }
            trimHistory(db)
            val saved = queryHistoryByKey(db, card.key, normSeason, normEpisode)
                ?: throw SQLiteException("History write verification failed")
            db.setTransactionSuccessful()
            return saved
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun listHistory(limit: Int = MAX_HISTORY_ENTRIES, offset: Int = 0): List<HistoryRecord> {
        val sql = historySelect() + " ORDER BY h.updated_at DESC, h.id ASC LIMIT ? OFFSET ?"
        val result = ArrayList<HistoryRecord>()
        readableDatabase.rawQuery(
            sql,
            arrayOf(limit.coerceAtLeast(0).toString(), offset.coerceAtLeast(0).toString()),
        ).use { c ->
            while (c.moveToNext()) result.add(readHistory(c))
        }
        return result
    }

    @Synchronized
    fun countHistory(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM history", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    @Synchronized
    fun latestResumable(): HistoryRecord? = queryLatestResumable(readableDatabase, null)

    @Synchronized
    fun latestResumableForCard(cardKey: String): HistoryRecord? =
        queryLatestResumable(readableDatabase, cardKey)

    private fun queryLatestResumable(db: SQLiteDatabase, cardKey: String?): HistoryRecord? {
        val cardClause = if (cardKey != null) " AND h.card_key = ?" else ""
        val sql = historySelect() +
            " WHERE h.finished = 0 AND h.time_sec >= ${HistoryRules.MIN_RESUME_SECONDS}" +
            " AND (h.duration_sec <= 0 OR h.time_sec * 100 < h.duration_sec * 95)" +
            cardClause +
            " ORDER BY h.updated_at DESC, h.id ASC LIMIT 1"
        val args = if (cardKey != null) arrayOf(cardKey) else null
        return db.rawQuery(sql, args).use { c ->
            if (c.moveToFirst()) readHistory(c) else null
        }
    }

    @Synchronized
    fun findHistoryByKey(cardKey: String, season: String, episode: String): HistoryRecord? =
        queryHistoryByKey(readableDatabase, cardKey, season, episode)

    @Synchronized
    fun deleteHistory(id: Long): HistoryRecord? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val record = queryHistoryById(db, id) ?: return null
            db.delete("history", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
            return record
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun restoreHistory(record: HistoryRecord): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (!cardExists(db, record.cardKey)) return false
            val values = ContentValues().apply {
                put("id", record.id)
                put("card_key", record.cardKey)
                put("season", HistoryRules.seasonKey(record.season))
                put("episode", HistoryRules.episodeKey(record.episode))
                put("translator", record.translator)
                put("translator_name", record.translatorName)
                put("subtitle", record.subtitle)
                put("time_sec", record.timeSec)
                put("duration_sec", record.durationSec)
                put("updated_at", record.updatedAt)
                put("finished", if (record.finished) 1 else 0)
            }
            db.insertWithOnConflict("history", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            trimHistory(db)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun resetHistoryEntry(id: Long): HistoryRecord? = deleteHistory(id)

    @Synchronized
    fun clearHistory(): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.delete("history", null, null)
            db.delete("material_preferences", null, null)
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    /* ---------- Предпочтения озвучки/субтитров материала (FR-20/FR-21) ---------- */

    @Synchronized
    fun getMaterialPreferences(path: String?): MaterialPreferences? {
        val safePath = MaterialPreferenceRules.sanitizePath(path) ?: return null
        return readableDatabase.rawQuery(
            "SELECT path, translator_id, translator_label, subtitle_id, subtitle_label, " +
                "subtitle_language, subtitle_explicit_off, updated_at FROM material_preferences WHERE path = ? LIMIT 1",
            arrayOf(safePath),
        ).use { c ->
            if (!c.moveToFirst()) return null
            MaterialPreferences(
                path = c.getString(0),
                translatorId = c.getString(1),
                translatorLabel = c.getString(2),
                subtitleId = c.getString(3),
                subtitleLabel = c.getString(4),
                subtitleLanguage = c.getString(5),
                subtitleExplicitOff = c.getInt(6) != 0,
                updatedAt = c.getLong(7),
            )
        }
    }

    @Synchronized
    fun saveTranslatorPreference(
        path: String?,
        translatorId: String?,
        translatorLabel: String?,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val safePath = MaterialPreferenceRules.sanitizePath(path) ?: return false
        val safeId = MaterialPreferenceRules.sanitizeTranslatorId(translatorId) ?: return false
        val safeLabel = MaterialPreferenceRules.sanitizeLabel(translatorLabel)
        if (safeLabel.isEmpty()) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("translator_id", safeId)
                put("translator_label", safeLabel)
                put("updated_at", now)
            }
            val updated = db.update("material_preferences", values, "path = ?", arrayOf(safePath))
            if (updated == 0) {
                values.put("path", safePath)
                db.insertOrThrow("material_preferences", null, values)
            }
            trimMaterialPreferences(db)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun saveSubtitlePreference(
        path: String?,
        trackId: String?,
        trackLabel: String?,
        language: String?,
        explicitOff: Boolean,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        val safePath = MaterialPreferenceRules.sanitizePath(path) ?: return false
        val safeId = if (explicitOff) "" else MaterialPreferenceRules.sanitizeSubtitleId(trackId) ?: return false
        val safeLabel = if (explicitOff) "" else MaterialPreferenceRules.sanitizeLabel(trackLabel)
        if (!explicitOff && safeLabel.isEmpty()) return false
        val safeLanguage = if (explicitOff) "" else MaterialPreferenceRules.sanitizeLanguage(language)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("subtitle_id", safeId)
                put("subtitle_label", safeLabel)
                put("subtitle_language", safeLanguage)
                put("subtitle_explicit_off", if (explicitOff) 1 else 0)
                put("updated_at", now)
            }
            val updated = db.update("material_preferences", values, "path = ?", arrayOf(safePath))
            if (updated == 0) {
                values.put("path", safePath)
                db.insertOrThrow("material_preferences", null, values)
            }
            trimMaterialPreferences(db)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    private fun trimMaterialPreferences(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM material_preferences WHERE path NOT IN (" +
                "SELECT path FROM material_preferences ORDER BY updated_at DESC, path ASC LIMIT " +
                MaterialPreferenceRules.MAX_ENTRIES + ")",
        )
    }

    @Synchronized
    fun countMaterialPreferences(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM material_preferences", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    @Synchronized
    fun clearMaterialPreferences(): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.delete("material_preferences", null, null)
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    private fun historySelect(): String = """
        SELECT h.id, h.card_key, c.kind, c.path, c.content_id, c.title, c.year, c.poster_url,
               h.season, h.episode, h.translator, h.translator_name, h.subtitle,
               h.time_sec, h.duration_sec, h.updated_at, h.finished
        FROM history h
        JOIN cards c ON c.card_key = h.card_key
    """.trimIndent()

    private fun queryHistoryById(db: SQLiteDatabase, id: Long): HistoryRecord? =
        db.rawQuery(historySelect() + " WHERE h.id = ? LIMIT 1", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) readHistory(c) else null
        }

    private fun queryHistoryByKey(db: SQLiteDatabase, cardKey: String, season: String, episode: String): HistoryRecord? =
        db.rawQuery(
            historySelect() + " WHERE h.card_key = ? AND h.season = ? AND h.episode = ? LIMIT 1",
            arrayOf(cardKey, season, episode),
        ).use { c -> if (c.moveToFirst()) readHistory(c) else null }

    private fun readHistory(c: Cursor): HistoryRecord = HistoryRecord(
        id = c.getLong(0),
        cardKey = c.getString(1),
        kind = c.getString(2),
        path = c.getString(3),
        contentId = if (c.isNull(4)) null else c.getString(4),
        title = c.getString(5),
        year = if (c.isNull(6)) null else c.getInt(6),
        posterUrl = if (c.isNull(7)) null else c.getString(7),
        season = c.getString(8),
        episode = c.getString(9),
        translator = c.getString(10),
        translatorName = c.getString(11),
        subtitle = c.getString(12),
        timeSec = c.getInt(13),
        durationSec = c.getInt(14),
        updatedAt = c.getLong(15),
        finished = c.getInt(16) != 0,
    )

    private fun trimHistory(db: SQLiteDatabase) {
        val count = db.rawQuery("SELECT COUNT(*) FROM history", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        val excess = count - MAX_HISTORY_ENTRIES
        if (excess <= 0) return
        db.execSQL(
            "DELETE FROM history WHERE id IN (" +
                "SELECT id FROM history ORDER BY updated_at ASC, id DESC LIMIT $excess)",
        )
    }

    private fun cardExists(db: SQLiteDatabase, key: String): Boolean =
        db.query("cards", arrayOf("card_key"), "card_key=?", arrayOf(key), null, null, null, "1")
            .use { it.moveToFirst() }

    /* ---------- История поиска (FR-15) ---------- */

    @Synchronized
    fun saveSearchQuery(raw: String, now: Long = System.currentTimeMillis()): SearchQueryRecord? {
        val display = SearchHistoryRules.normalize(raw) ?: return null
        val key = SearchHistoryRules.key(display)
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Удаляем прежнюю строку и вставляем заново: id растёт, поэтому
            // повторный запрос с тем же временем всё равно оказывается выше.
            db.delete("search_history", "query_key=?", arrayOf(key))
            val values = ContentValues().apply {
                put("query_key", key)
                put("query_text", display)
                put("used_at", now)
            }
            db.insertOrThrow("search_history", null, values)
            trimSearchHistory(db)
            db.setTransactionSuccessful()
            return SearchQueryRecord(key, display, now)
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun listSearchHistory(limit: Int = SearchHistoryRules.MAX_QUERIES): List<SearchQueryRecord> {
        val result = ArrayList<SearchQueryRecord>()
        readableDatabase.rawQuery(
            "SELECT query_key, query_text, used_at FROM search_history " +
                "ORDER BY used_at DESC, id DESC LIMIT ?",
            arrayOf(limit.coerceIn(0, SearchHistoryRules.MAX_QUERIES).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                result.add(SearchQueryRecord(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return result
    }

    @Synchronized
    fun deleteSearchQuery(queryKey: String): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val deleted = db.delete("search_history", "query_key=?", arrayOf(queryKey))
            db.setTransactionSuccessful()
            return deleted > 0
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun clearSearchHistory(): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val count = db.delete("search_history", null, null)
            db.setTransactionSuccessful()
            return count
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun countSearchHistory(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM search_history", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }

    private fun trimSearchHistory(db: SQLiteDatabase) {
        db.execSQL(
            "DELETE FROM search_history WHERE id NOT IN (" +
                "SELECT id FROM search_history ORDER BY used_at DESC, id DESC LIMIT ${SearchHistoryRules.MAX_QUERIES})",
        )
    }

    /* ---------- Миграция старого JSON ---------- */

    /**
     * Импортирует разобранные записи старого JSON одной транзакцией вместе с
     * отметкой meta. Хук onBeforeCommit используется только в тестах для
     * имитации сбоя между записью и фиксацией.
     */
    @Synchronized
    internal fun importLegacyEntries(
        entries: List<LegacyResumeItem>,
        skipped: Int,
        keepSource: Boolean,
        now: Long,
        onBeforeCommit: (() -> Unit)? = null,
    ): LegacyImportOutcome {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (getMetaInternal(db, META_IMPORT_STATE) == IMPORT_STATE_DONE) {
                db.setTransactionSuccessful()
                return LegacyImportOutcome(0, skipped, alreadyDone = true, keptSource = keepSource)
            }
            val expected = LinkedHashMap<String, Triple<String, String, String>>()
            for (entry in entries) {
                val meta = CardMeta(
                    kind = entry.kind,
                    path = entry.path,
                    contentId = entry.contentId,
                    title = entry.title,
                    year = null,
                    posterUrl = null,
                )
                val card = upsertCardDb(db, meta, now) ?: throw SQLiteException("Legacy card rejected")
                val season = HistoryRules.normalizeSeason(card.kind, entry.season)
                val episode = HistoryRules.normalizeEpisode(card.kind, entry.episode)
                val existing = queryHistoryByKey(db, card.key, season, episode)
                val finished = HistoryRules.isFinished(entry.time, entry.duration, entry.finished)
                if (existing == null) {
                    val values = ContentValues().apply {
                        put("card_key", card.key)
                        put("season", season)
                        put("episode", episode)
                        put("translator", entry.translator.orEmpty())
                        put("translator_name", "")
                        put("subtitle", entry.subtitle.orEmpty())
                        put("time_sec", entry.time)
                        put("duration_sec", entry.duration)
                        put("updated_at", entry.updatedAt)
                        put("finished", if (finished) 1 else 0)
                    }
                    db.insertOrThrow("history", null, values)
                } else {
                    val newer = entry.updatedAt > existing.updatedAt
                    if (newer || entry.updatedAt == existing.updatedAt) {
                        val chosenTime = if (newer) entry.time else existing.timeSec
                        val chosenDuration = if (newer) entry.duration else existing.durationSec
                        val chosenFinished = if (newer) finished else existing.finished
                        val mergedTranslator = if (newer) {
                            entry.translator.orEmpty().ifEmpty { existing.translator }
                        } else existing.translator
                        val mergedSubtitle = if (newer) {
                            entry.subtitle.orEmpty().ifEmpty { existing.subtitle }
                        } else existing.subtitle
                        val chosenUpdated = if (newer) entry.updatedAt else existing.updatedAt
                        val values = ContentValues().apply {
                            put("translator", mergedTranslator)
                            put("translator_name", existing.translatorName)
                            put("subtitle", mergedSubtitle)
                            put("time_sec", chosenTime)
                            put("duration_sec", chosenDuration)
                            put("updated_at", chosenUpdated)
                            put("finished", if (chosenFinished) 1 else 0)
                        }
                        db.update("history", values, "id=?", arrayOf(existing.id.toString()))
                    }
                }
                expected[card.key + "|" + season + "|" + episode] = Triple(card.key, season, episode)
                // Проверка чтением после каждого шага: запись должна существовать.
                if (queryHistoryByKey(db, card.key, season, episode) == null) {
                    throw SQLiteException("Legacy history verification failed")
                }
            }
            trimHistory(db)
            val expectedKeys = expected.values.distinct()
            val verifiedCount = expectedKeys.count { (key, season, episode) ->
                queryHistoryByKey(db, key, season, episode) != null
            }
            if (verifiedCount < expectedKeys.size) {
                throw SQLiteException("Legacy import read-back verification failed")
            }
            onBeforeCommit?.invoke()
            putMeta(db, META_IMPORT_STATE, IMPORT_STATE_DONE)
            putMeta(db, META_IMPORT_COUNT, entries.size.toString())
            putMeta(db, META_IMPORT_SKIPPED, skipped.toString())
            putMeta(db, META_SOURCE_KEPT, if (keepSource) "1" else "0")
            db.setTransactionSuccessful()
            return LegacyImportOutcome(entries.size, skipped, alreadyDone = false, keptSource = keepSource)
        } finally {
            db.endTransaction()
        }
    }

    private fun getMetaInternal(db: SQLiteDatabase, key: String): String? =
        db.query("meta", arrayOf("value"), "key=?", arrayOf(key), null, null, null, "1").use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private object KeepDatabaseErrorHandler : DatabaseErrorHandler {
        override fun onCorruption(dbObj: SQLiteDatabase) {
            // Не удаляем файл БД автоматически: ошибка показывается пользователю,
            // данные остаются для диагностики и повторной попытки.
            Log.e("LibraryStore", "SQLite corruption reported; keeping database file")
        }
    }

    companion object {
        const val DB_NAME = "hdrezka_library.db"
        const val DB_VERSION = 3
        const val META_IMPORT_STATE = "legacy_import_state"
        const val META_IMPORT_COUNT = "legacy_import_count"
        const val META_IMPORT_SKIPPED = "legacy_import_skipped"
        const val META_SOURCE_KEPT = "legacy_source_kept"
        const val IMPORT_STATE_DONE = "done"
        const val IMPORT_STATE_PARSE_ERROR = "parse_error"
        const val PREFS_LEGACY = "hdrezka_resume"
        const val KEY_LEGACY = "resume_entries"
    }
}
