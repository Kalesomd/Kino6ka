package io.github.kalesomd.hdrezka

import java.util.Locale

data class CacheSnapshot(
    val thumbBytes: Long,
    val thumbCount: Int,
    val thumbLimitBytes: Long,
    val historyCount: Int,
    val favoritesCount: Int,
    val categoriesCount: Int,
)

/**
 * Управление только собственным кэшем обложек и счётчиками библиотеки (FR-14).
 * WebView-кэш очищается штатным WebView.clearCache(true) в MainActivity.
 */
class CacheManager(
    private val posterCache: PosterCache,
    private val store: LibraryStore,
) {
    fun snapshot(): CacheSnapshot = CacheSnapshot(
        thumbBytes = posterCache.sizeBytes(),
        thumbCount = posterCache.fileCount(),
        thumbLimitBytes = POSTER_CACHE_LIMIT_BYTES,
        historyCount = store.countHistory(),
        favoritesCount = store.countAllFavorites(),
        categoriesCount = store.getCategories().size,
    )

    fun clearThumbnails(): Boolean = posterCache.clear()

    companion object {
        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            if (safe < 1024L) return "$safe Б"
            val kb = safe / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.1f КБ", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f МБ", mb)
            return String.format(Locale.US, "%.2f ГБ", mb / 1024.0)
        }
    }
}
