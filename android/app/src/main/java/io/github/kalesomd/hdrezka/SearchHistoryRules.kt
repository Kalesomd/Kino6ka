package io.github.kalesomd.hdrezka

import java.util.Locale

/**
 * Чистые правила истории поиска (FR-15): обрезка краёв, схлопывание пробелов,
 * ограничение 120 Unicode-символами без разрыва суррогатной пары, ключ без
 * учёта регистра. Исходный регистр сохраняется для показа.
 */
object SearchHistoryRules {
    const val MAX_QUERIES = 20
    const val MAX_LENGTH_CODE_POINTS = 120

    private val WHITESPACE = Regex("\\s+")

    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val collapsed = raw.trim().replace(WHITESPACE, " ")
        if (collapsed.isEmpty()) return null
        val limited = if (collapsed.codePointCount(0, collapsed.length) <= MAX_LENGTH_CODE_POINTS) {
            collapsed
        } else {
            val end = collapsed.offsetByCodePoints(0, MAX_LENGTH_CODE_POINTS)
            collapsed.substring(0, end)
        }
        return limited.trimEnd().ifEmpty { null }
    }

    fun key(raw: String?): String {
        val display = normalize(raw) ?: return ""
        return display.lowercase(Locale.ROOT)
    }
}
