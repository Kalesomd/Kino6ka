package io.github.kalesomd.hdrezka

import android.content.Context

sealed class MigrationOutcome {
    data object NoLegacy : MigrationOutcome()
    data object AlreadyDone : MigrationOutcome()
    data class Imported(val count: Int, val skipped: Int, val keptSource: Boolean) : MigrationOutcome()
    data object ParseError : MigrationOutcome()
    data class Failed(val message: String) : MigrationOutcome()
}

/**
 * Атомарная миграция hdrezka_resume/resume_entries (1.0.33) в SQLite.
 * Исходник удаляется только после подтверждённой транзакции и проверки чтением;
 * отметка в meta защищает от повторного импорта при сбое между commit и очисткой.
 */
class LegacyMigration(
    context: Context,
    private val store: LibraryStore,
) {
    private val prefs = context.applicationContext
        .getSharedPreferences(LibraryStore.PREFS_LEGACY, Context.MODE_PRIVATE)

    fun migrate(allowedHosts: Collection<String>): MigrationOutcome {
        val hadKey = prefs.contains(LibraryStore.KEY_LEGACY)
        val raw = prefs.getString(LibraryStore.KEY_LEGACY, null)
        val state = runCatching { store.getMeta(LibraryStore.META_IMPORT_STATE) }.getOrNull()

        if (state == LibraryStore.IMPORT_STATE_DONE) {
            if (!hadKey) return MigrationOutcome.AlreadyDone
            val kept = store.getMeta(LibraryStore.META_SOURCE_KEPT) == "1"
            if (!kept) {
                runCatching { prefs.edit().remove(LibraryStore.KEY_LEGACY).commit() }
            }
            return MigrationOutcome.AlreadyDone
        }
        if (!hadKey && raw == null) {
            runCatching {
                store.importLegacyEntries(emptyList(), 0, keepSource = false, now = System.currentTimeMillis())
            }
            return MigrationOutcome.NoLegacy
        }
        val plan = LegacyResumeImporter.parse(raw, allowedHosts)
        if (plan.parseError) {
            // state=parse_error не блокирует повтор: исходник остаётся в prefs,
            // и после исправления данных следующий migrate() снова разберёт JSON.
            if (state != LibraryStore.IMPORT_STATE_PARSE_ERROR) {
                runCatching { store.setMeta(LibraryStore.META_IMPORT_STATE, LibraryStore.IMPORT_STATE_PARSE_ERROR) }
            }
            return MigrationOutcome.ParseError
        }
        val keepSource = plan.skipped > 0
        return try {
            val outcome = store.importLegacyEntries(
                entries = plan.entries,
                skipped = plan.skipped,
                keepSource = keepSource,
                now = System.currentTimeMillis(),
            )
            if (outcome.alreadyDone) {
                return MigrationOutcome.AlreadyDone
            }
            if (!keepSource) {
                // Если commit() не удался, meta уже done и повторного импорта не будет;
                // старый ключ попробуем убрать при следующем запуске/очистке истории.
                runCatching { prefs.edit().remove(LibraryStore.KEY_LEGACY).commit() }
            }
            MigrationOutcome.Imported(outcome.imported, outcome.skipped, keepSource)
        } catch (e: Exception) {
            MigrationOutcome.Failed(e.message ?: "Не удалось перенести старую историю")
        }
    }

    /** Явная очистка старых остатков при подтверждённой очистке истории. */
    fun clearLegacyRemainder(): Boolean {
        var ok = true
        try {
            ok = prefs.edit().remove(LibraryStore.KEY_LEGACY).commit()
        } catch (e: Exception) {
            ok = false
        }
        runCatching {
            store.setMeta(LibraryStore.META_SOURCE_KEPT, "0")
            if (store.getMeta(LibraryStore.META_IMPORT_STATE) != LibraryStore.IMPORT_STATE_DONE) {
                store.setMeta(LibraryStore.META_IMPORT_STATE, LibraryStore.IMPORT_STATE_DONE)
            }
        }
        return ok
    }
}
