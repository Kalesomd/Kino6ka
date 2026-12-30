package io.github.kalesomd.hdrezka

import java.util.Locale

/**
 * Чистые правила выбора качества (FR-20). Не знает о WebView/Android:
 * принимает подтверждённый список плеера и решает, нужно ли применить
 * предпочтение и какой один вариант выбрать.
 */
object QualityRules {
    const val PREF_AUTO = "auto"
    const val PREF_BEST = "best"

    /** Подтверждённые на сайте числовые уровни (без выдуманных 2K/4K/Ultra). */
    val CONFIRMED_LEVELS = listOf(360, 480, 720, 1080)

    enum class ActionKind { KEEP_SITE, APPLY }
    enum class Message { NONE, LIST_UNAVAILABLE, LIST_FORMAT, UNKNOWN_ORDER }

    data class Option(
        val index: Int,
        val label: String,
        val premium: Boolean = false,
    ) {
        val level: Int? get() = parseLevel(label)
    }

    data class Decision(
        val kind: ActionKind,
        val target: Option? = null,
        val reason: String = "",
        val message: Message = Message.NONE,
    )

    fun normalizeLabel(raw: String?): String =
        raw.orEmpty().replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()

    fun sanitizePreference(raw: String?): String {
        val value = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (value == PREF_AUTO || value == PREF_BEST) return value
        val level = value.toIntOrNull()
        return if (level != null && level in CONFIRMED_LEVELS) level.toString() else PREF_AUTO
    }

    fun preferenceLevel(preference: String?): Int? {
        val safe = sanitizePreference(preference)
        return if (safe == PREF_AUTO || safe == PREF_BEST) null else safe.toIntOrNull()
    }

    /** Только точный подтверждённый числовой уровень вида `720p`; `1080p Ultra` — неизвестен. */
    fun parseLevel(label: String?): Int? {
        val text = normalizeLabel(label)
        val match = Regex("^(\\d{3,4})p$", RegexOption.IGNORE_CASE).matchEntire(text) ?: return null
        val level = match.groupValues[1].toIntOrNull() ?: return null
        return level.takeIf { it in 240..4320 }
    }

    fun select(
        preference: String?,
        options: List<Option>,
        validList: Boolean = true,
    ): Decision {
        val safePref = sanitizePreference(preference)
        if (safePref == PREF_AUTO) {
            return Decision(ActionKind.KEEP_SITE, reason = "auto")
        }
        if (!validList) {
            return Decision(ActionKind.KEEP_SITE, reason = "unsupported_format", message = Message.LIST_FORMAT)
        }
        if (options.isEmpty()) {
            return Decision(ActionKind.KEEP_SITE, reason = "empty_list", message = Message.LIST_UNAVAILABLE)
        }
        val candidates = options.filter { !it.premium && it.label.isNotBlank() }
        if (candidates.isEmpty()) {
            return Decision(ActionKind.KEEP_SITE, reason = "no_confirmed_levels", message = Message.UNKNOWN_ORDER)
        }
        val unknownCandidates = candidates.filter { it.level == null }
        if (safePref == PREF_BEST) {
            if (unknownCandidates.isNotEmpty()) {
                return Decision(ActionKind.KEEP_SITE, reason = "unknown_order", message = Message.UNKNOWN_ORDER)
            }
            val best = candidates.maxByOrNull { it.level ?: -1 } ?: return Decision(
                ActionKind.KEEP_SITE, reason = "empty_list", message = Message.LIST_UNAVAILABLE,
            )
            return Decision(ActionKind.APPLY, target = best, reason = "best")
        }
        val wantedLevel = preferenceLevel(safePref) ?: return Decision(ActionKind.KEEP_SITE, reason = "auto")
        val exact = candidates.firstOrNull { it.level == wantedLevel }
        if (exact != null) {
            return Decision(ActionKind.APPLY, target = exact, reason = "exact")
        }
        if (unknownCandidates.isNotEmpty()) {
            // Нельзя надёжно определить «не выше желаемого»/минимум при неизвестных именах.
            return Decision(ActionKind.KEEP_SITE, reason = "unknown_order", message = Message.UNKNOWN_ORDER)
        }
        val known = candidates.mapNotNull { option -> option.level?.let { option to it } }
        if (known.isEmpty()) {
            return Decision(ActionKind.KEEP_SITE, reason = "empty_list", message = Message.LIST_UNAVAILABLE)
        }
        val below = known.filter { it.second <= wantedLevel }.maxByOrNull { it.second }
        return if (below != null) {
            Decision(ActionKind.APPLY, target = below.first, reason = "nearest_below")
        } else {
            val minimum = known.minByOrNull { it.second }!!.first
            Decision(ActionKind.APPLY, target = minimum, reason = "minimum")
        }
    }
}
