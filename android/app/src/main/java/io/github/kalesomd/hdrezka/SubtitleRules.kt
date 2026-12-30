package io.github.kalesomd.hdrezka

import java.util.Locale

/** Чистые правила субтитров и их оформления (FR-21). */
object SubtitleRules {
    const val LANG_OFF = "off"
    val LANGUAGES = listOf("off", "ru", "uk", "en")

    enum class Action { SITE, OFF, SELECT }
    enum class Notice { NONE, SAVED_TRACK_UNAVAILABLE, DEFAULT_LANGUAGE_UNAVAILABLE, DEFAULT_USED_AFTER_SAVED_MISSING }

    data class Track(
        val id: String,
        val label: String,
        val language: String = "",
        val source: String = "playerjs",
    )

    data class Decision(
        val action: Action,
        val track: Track? = null,
        val notice: Notice = Notice.NONE,
    )

    fun sanitizeLanguage(raw: String?): String {
        val value = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (value in LANGUAGES) value else LANG_OFF
    }

    fun decide(
        autoApply: Boolean,
        explicitOff: Boolean,
        savedTrackId: String?,
        defaultLanguage: String?,
        tracks: List<Track>,
    ): Decision {
        if (!autoApply) return Decision(Action.SITE)
        if (explicitOff) return Decision(Action.OFF)
        val safeDefault = sanitizeLanguage(defaultLanguage)
        val savedId = savedTrackId?.trim().orEmpty()
        if (savedId.isNotEmpty()) {
            val saved = tracks.firstOrNull { it.id == savedId }
            if (saved != null) return Decision(Action.SELECT, saved)
            if (safeDefault != LANG_OFF) {
                val byDefault = tracks.firstOrNull { it.language == safeDefault && it.language.isNotEmpty() }
                if (byDefault != null) {
                    return Decision(Action.SELECT, byDefault, Notice.DEFAULT_USED_AFTER_SAVED_MISSING)
                }
            }
            return Decision(Action.OFF, notice = Notice.SAVED_TRACK_UNAVAILABLE)
        }
        if (safeDefault == LANG_OFF) return Decision(Action.SITE)
        val byDefault = tracks.firstOrNull { it.language == safeDefault && it.language.isNotEmpty() }
        return if (byDefault != null) {
            Decision(Action.SELECT, byDefault)
        } else {
            Decision(Action.SITE, notice = Notice.DEFAULT_LANGUAGE_UNAVAILABLE)
        }
    }
}

/** Цвета/фон и масштаб субтитров для обоих слоёв (нативные cues и DOM PlayerJS). */
object SubtitleStyleRules {
    val SCALES = listOf(75, 100, 125, 150)
    val BACKGROUNDS = listOf("site", "dark", "light", "none")

    data class Style(
        val backgroundColor: String,
        val foregroundColor: String,
        val textShadow: String,
    )

    fun sanitizeScale(raw: Int): Int = if (raw in SCALES) raw else 100

    fun sanitizeBackground(raw: String?): String {
        val value = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (value in BACKGROUNDS) value else "site"
    }

    fun style(mode: String?): Style = when (sanitizeBackground(mode)) {
        "dark" -> Style("rgba(0, 0, 0, 0.9)", "#ffffff", "none")
        "light" -> Style("rgba(255, 255, 255, 0.92)", "#111111", "none")
        "none" -> Style("transparent", "#ffffff", "0 0 4px rgba(0, 0, 0, 0.95)")
        else -> Style("rgba(0, 0, 0, 0.7)", "#ffffff", "none")
    }

    fun layerFontPx(basePx: Float, scalePercent: Int): Float {
        val safeBase = if (basePx.isFinite() && basePx > 0f) basePx else 14f
        return safeBase * sanitizeScale(scalePercent) / 100f
    }
}
