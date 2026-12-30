package io.github.kalesomd.hdrezka

import org.json.JSONObject

/**
 * Приём и нормализация прогресса из tvkeys.js (FR-4).
 * Вызывается вне главного потока; проверка pageToken/актуальности страницы
 * выполняется в MainActivity до вызова.
 */
class PlaybackTracker(private val store: LibraryStore) {

    fun onProgress(
        json: JSONObject,
        allowedHosts: Collection<String>,
        currentMeta: CardMeta? = null,
        now: Long = System.currentTimeMillis(),
    ): HistoryRecord? {
        val rawUrl = json.optString("url", "")
        val parsed = UrlPolicy.parseAllowedUrl(rawUrl, allowedHosts) ?: return null
        val path = UrlPolicy.canonicalTitlePath(parsed.path) ?: return null
        val pathKind = UrlPolicy.kindFromPath(path) ?: return null
        val rawKind = json.optString("kind", "").trim().lowercase()
        if (rawKind.isNotEmpty() && rawKind in UrlPolicy.KINDS && rawKind != pathKind) return null
        val kind = pathKind
        val title = TitlePolicy.sanitize(json.optString("title", "")).ifEmpty {
            TitlePolicy.sanitize(currentMeta?.title)
        }
        if (TitlePolicy.isUnsafe(title)) return null
        val contentId = json.optString("content_id", "").trim()
            .takeIf { UrlPolicy.isValidContentId(it) }
            ?: currentMeta?.contentId
        val poster = UrlPolicy.validatePosterUrl(json.optString("poster", ""))
            ?: currentMeta?.posterUrl
        val year = parseYear(json) ?: currentMeta?.year
        if (title.isEmpty() && currentMeta?.title.isNullOrEmpty()) {
            // Название придёт в cardMeta; запись без названия не создаём.
            return null
        }
        val time = json.optInt("time", 0).coerceAtLeast(0)
        val duration = json.optInt("duration", 0).coerceAtLeast(0)
        val ended = json.optBoolean("ended", false)
        if (!HistoryRules.shouldSave(time, duration, ended)) return null
        val translator = json.optString("translator", "").trim().takeIf { it.isNotEmpty() }
        val translatorName = json.optString("translator_name", "").trim().takeIf { it.isNotEmpty() }
        val subtitle = json.optString("subtitle", "").trim()
        val meta = CardMeta(
            kind = kind,
            path = path,
            contentId = contentId,
            title = title,
            year = year,
            posterUrl = poster,
        )
        return store.saveProgress(
            meta = meta,
            season = json.optString("season", ""),
            episode = json.optString("episode", ""),
            translator = translator,
            translatorName = translatorName,
            subtitle = subtitle,
            timeSec = time,
            durationSec = duration,
            ended = ended,
            now = now,
        )
    }

    private fun parseYear(json: JSONObject): Int? {
        if (!json.has("year") || json.isNull("year")) return null
        val year = json.optInt("year", 0)
        return year.takeIf { it in 1800..2200 }
    }
}
