package io.github.kalesomd.hdrezka

import java.util.Locale

/**
 * Правила сопоставления озвучки (FR-20). Сайт может присваивать разным
 * вариантам один технический data-translator_id (например, «Гоблин» и
 * «Гоблин (реж. версия)» имеют id=80), поэтому вариант определяется парой
 * ID + нормализованное читаемое название, а не одним ID.
 */
object TranslatorRules {
    private val SPACES = Regex("[\\s\\u00A0\\u2007\\u202F]+")

    enum class MatchKind { EXACT_PAIR, LEGACY_UNIQUE_ID, MISSING, AMBIGUOUS }

    data class Option(
        val id: String,
        val label: String,
        val active: Boolean = false,
        val disabled: Boolean = false,
    )

    data class Match(val kind: MatchKind, val option: Option? = null)

    /** Читаемое название без лишних пробелов (исходный регистр сохраняется). */
    fun readableLabel(raw: String?): String =
        raw.orEmpty().replace(SPACES, " ").trim()

    /** Ключ сравнения: пробелы схлопнуты, регистр не важен, частичные совпадения запрещены. */
    fun normalizeLabel(raw: String?): String =
        readableLabel(raw).lowercase(Locale.ROOT)

    fun sameVariant(
        firstId: String?,
        firstLabel: String?,
        secondId: String?,
        secondLabel: String?,
    ): Boolean {
        val aId = firstId?.trim().orEmpty()
        val bId = secondId?.trim().orEmpty()
        if (aId.isEmpty() || aId != bId) return false
        val aLabel = normalizeLabel(firstLabel)
        val bLabel = normalizeLabel(secondLabel)
        return aLabel.isNotEmpty() && aLabel == bLabel
    }

    /**
     * Найти сохранённый вариант в текущем списке.
     * - сохранённое название не пусто: только точная пара ID + название;
     * - старое сохранённое название пусто: допустим только уникальный ID
     *   (если с тем же ID есть несколько вариантов — не угадываем);
     * - чужое/частичное название совпадением не считается.
     */
    fun resolve(savedId: String?, savedLabel: String?, options: List<Option>): Match {
        val id = savedId?.trim().orEmpty()
        if (id.isEmpty()) return Match(MatchKind.MISSING)
        val wantedLabel = normalizeLabel(savedLabel)
        if (wantedLabel.isNotEmpty()) {
            val exact = options.filter { option ->
                option.id.trim() == id && normalizeLabel(option.label) == wantedLabel
            }
            return when (exact.size) {
                1 -> Match(MatchKind.EXACT_PAIR, exact[0])
                0 -> Match(MatchKind.MISSING)
                else -> Match(MatchKind.AMBIGUOUS)
            }
        }
        val byId = options.filter { it.id.trim() == id && normalizeLabel(it.label).isNotEmpty() }
        return when (byId.size) {
            1 -> Match(MatchKind.LEGACY_UNIQUE_ID, byId[0])
            0 -> Match(MatchKind.MISSING)
            else -> Match(MatchKind.AMBIGUOUS)
        }
    }

    /**
     * Подтверждение выбранного варианта по ответу JS-моста: должен совпасть
     * и ID, и нормализованное читаемое название (для пустого старого названия
     * достаточно непустого подтверждения, т.к. JS уже проверил уникальность ID).
     */
    fun confirmsSelection(
        requestedId: String?,
        requestedLabel: String?,
        confirmedId: String?,
        confirmedLabel: String?,
    ): Boolean {
        val reqId = requestedId?.trim().orEmpty()
        val gotId = confirmedId?.trim().orEmpty()
        if (reqId.isEmpty() || reqId != gotId) return false
        val reqLabel = normalizeLabel(requestedLabel)
        val gotLabel = normalizeLabel(confirmedLabel)
        if (reqLabel.isNotEmpty()) return gotLabel.isNotEmpty() && reqLabel == gotLabel
        return gotLabel.isNotEmpty()
    }
}
