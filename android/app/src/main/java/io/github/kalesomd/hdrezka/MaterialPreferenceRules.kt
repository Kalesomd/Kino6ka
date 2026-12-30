package io.github.kalesomd.hdrezka

import java.util.Locale

/** Санитизация и лимит локальных предпочтений озвучки/субтитров материала. */
object MaterialPreferenceRules {
    const val MAX_ENTRIES = 200
    const val MAX_LABEL_LENGTH = 120
    const val MAX_TRACK_ID_LENGTH = 180
    private val SAFE_TRANSLATOR_ID = Regex("^[A-Za-z0-9_-]{1,32}$")
    private val SAFE_LANGUAGE = Regex("^[a-z]{2,3}$")

    fun sanitizePath(raw: String?): String? = UrlPolicy.canonicalTitlePath(raw?.trim())

    fun sanitizeTranslatorId(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        return value.takeIf { SAFE_TRANSLATOR_ID.matches(it) }
    }

    fun sanitizeLabel(raw: String?): String =
        TranslatorRules.readableLabel(raw).take(MAX_LABEL_LENGTH)

    fun sanitizeSubtitleId(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.length > MAX_TRACK_ID_LENGTH) return null
        if (value.any { it.code < 0x20 || it.code == 0x7f }) return null
        return value
    }

    fun sanitizeLanguage(raw: String?): String {
        val value = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (SAFE_LANGUAGE.matches(value)) value else ""
    }
}
