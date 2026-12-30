package io.github.kalesomd.hdrezka

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

const val MAX_HISTORY_ENTRIES = 100
const val MAX_CATEGORY_NAME_LENGTH = 40
const val POSTER_CACHE_LIMIT_BYTES = 50L * 1024 * 1024
const val POSTER_MAX_BYTES = 4 * 1024 * 1024
const val POSTER_MAX_DIMENSION = 4096
const val POSTER_THUMB_MAX_SIDE = 360
const val POSTER_TIMEOUT_CONNECT_MS = 8_000
const val POSTER_TIMEOUT_READ_MS = 15_000
const val POSTER_MAX_REDIRECTS = 3
const val RESUME_MAX_ATTEMPTS = 3

enum class FavoriteFilterType { ALL, UNCATEGORIZED, CATEGORY }

object TitlePolicy {
    private val CHECK_MARKERS = listOf(
        "проверяем, что вы не бот",
        "проверка браузера",
        "checking your browser",
        "just a moment",
        "ddos-guard",
        "attention required",
        "access denied",
        "403 forbidden",
        "404 not found",
    )

    fun sanitize(raw: String?): String =
        raw.orEmpty().trim().replace(Regex("\\s+"), " ").take(200)

    fun isUnsafe(raw: String?): Boolean {
        val text = sanitize(raw).lowercase(Locale.ROOT)
        if (text.isEmpty()) return false
        return CHECK_MARKERS.any { text.contains(it) }
    }
}

data class CardMeta(
    val kind: String,
    val path: String,
    val contentId: String?,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
) {
    val cardKey: String
        get() = UrlPolicy.cardKey(kind, contentId, path)
}

data class CardRecord(
    val key: String,
    val kind: String,
    val contentId: String?,
    val path: String,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class CategoryRecord(
    val id: Long,
    val name: String,
    val sortOrder: Int,
    val count: Int = 0,
)

data class FavoriteRecord(
    val card: CardRecord,
    val addedAt: Long,
    val categoryId: Long?,
    val categoryName: String?,
)

data class HistoryRecord(
    val id: Long,
    val cardKey: String,
    val kind: String,
    val path: String,
    val contentId: String?,
    val title: String,
    val year: Int?,
    val posterUrl: String?,
    val season: String,
    val episode: String,
    val translator: String,
    val translatorName: String,
    val subtitle: String,
    val timeSec: Int,
    val durationSec: Int,
    val updatedAt: Long,
    val finished: Boolean,
) {
    val isResumable: Boolean
        get() = HistoryRules.isResumable(timeSec, durationSec, finished)

    val historyKey: String
        get() = "$cardKey|${HistoryRules.seasonKey(season)}|${HistoryRules.episodeKey(episode)}"

    fun toResumeJson(url: String): JSONObject = JSONObject()
        .put("url", url)
        .put("title", title)
        .put("content_id", contentId.orEmpty())
        .put("kind", kind)
        .put("season", season)
        .put("episode", episode)
        .put("translator", translator)
        .put("translator_name", translatorName)
        .put("subtitle", subtitle)
        .put("time", timeSec)
        .put("duration", durationSec)
        .put("finished", finished)
}

object HistoryRules {
    const val MIN_RESUME_SECONDS = 15
    const val FINISHED_RATIO = 0.95
    const val EARLY_UNKNOWN_DURATION_SECONDS = 5

    fun seasonKey(value: String?): String = value?.trim().orEmpty()
    fun episodeKey(value: String?): String = value?.trim().orEmpty()

    fun normalizeSeason(kind: String, value: String?): String {
        if (kind == "films") return ""
        return seasonKey(value)
    }

    fun normalizeEpisode(kind: String, value: String?): String {
        if (kind == "films") return ""
        return episodeKey(value)
    }

    fun isEpisodicKind(kind: String): Boolean = kind != "films"

    fun isFinished(timeSec: Int, durationSec: Int, ended: Boolean): Boolean {
        if (ended) return true
        if (durationSec <= 0 || timeSec <= 0) return false
        return timeSec.toLong() * 100L >= durationSec.toLong() * 95L
    }

    fun isResumable(timeSec: Int, durationSec: Int, finished: Boolean): Boolean {
        if (finished) return false
        if (timeSec < MIN_RESUME_SECONDS) return false
        if (durationSec <= 0) return true
        return timeSec.toLong() * 100L < durationSec.toLong() * 95L
    }

    /** Не создаёт историю из нулевого/подготовительного события. */
    fun shouldSave(timeSec: Int, durationSec: Int, ended: Boolean): Boolean {
        if (timeSec <= 0) return false
        if (durationSec > 0 && timeSec > durationSec + 5) return false
        if (timeSec < EARLY_UNKNOWN_DURATION_SECONDS && durationSec == 0 && !ended) return false
        return true
    }

    fun progressPercent(timeSec: Int, durationSec: Int): Int {
        if (durationSec <= 0) return 0
        return ((timeSec.coerceAtLeast(0).toLong() * 100L) / durationSec).coerceIn(0L, 100L).toInt()
    }
}

enum class CategoryNameError { EMPTY, TOO_LONG, INVALID_CHARS, RESERVED, DUPLICATE }

object CategoryNameValidator {
    private val RESERVED = setOf("все", "без категории", "all", "uncategorized")
    private val WHITESPACE = Regex("\\s+")

    fun normalize(raw: String): String = raw.trim().replace(WHITESPACE, " ")

    /** Возвращает код ошибки или null, если имя допустимо. Текст ошибки — в ресурсах UI. */
    fun validate(raw: String, existingNames: Collection<String>): CategoryNameError? {
        val name = normalize(raw)
        if (name.isEmpty()) return CategoryNameError.EMPTY
        if (name.length > MAX_CATEGORY_NAME_LENGTH) return CategoryNameError.TOO_LONG
        if (name.any { it.code < 0x20 || it.code == 0x7f }) return CategoryNameError.INVALID_CHARS
        val key = name.lowercase(Locale.ROOT)
        if (key in RESERVED) return CategoryNameError.RESERVED
        if (existingNames.any { normalize(it).lowercase(Locale.ROOT) == key }) {
            return CategoryNameError.DUPLICATE
        }
        return null
    }

    fun nameKey(raw: String): String = normalize(raw).lowercase(Locale.ROOT)
}

data class LegacyResumeItem(
    val index: Int,
    val url: String,
    val title: String,
    val contentId: String?,
    val kind: String,
    val path: String,
    val season: String?,
    val episode: String?,
    val translator: String?,
    val subtitle: String?,
    val time: Int,
    val duration: Int,
    val updatedAt: Long,
    val finished: Boolean,
)

data class LegacyImportPlan(
    val entries: List<LegacyResumeItem>,
    val skipped: Int,
    val parseError: Boolean,
    val rawPresent: Boolean,
    val totalElements: Int,
)

object LegacyResumeImporter {
    fun parse(raw: String?, allowedHosts: Collection<String>): LegacyImportPlan {
        if (raw == null) {
            return LegacyImportPlan(emptyList(), 0, parseError = false, rawPresent = false, totalElements = 0)
        }
        if (raw.isBlank()) {
            return LegacyImportPlan(emptyList(), 0, parseError = false, rawPresent = true, totalElements = 0)
        }
        val array = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return LegacyImportPlan(emptyList(), 0, parseError = true, rawPresent = true, totalElements = 0)
        }
        val entries = ArrayList<LegacyResumeItem>()
        var skipped = 0
        val total = array.length()
        for (i in 0 until total) {
            val json = array.optJSONObject(i)
            if (json == null) {
                skipped++
                continue
            }
            val item = parseItem(json, i, allowedHosts)
            if (item == null) skipped++ else entries.add(item)
        }
        return LegacyImportPlan(entries, skipped, parseError = false, rawPresent = true, totalElements = total)
    }

    private fun parseItem(json: JSONObject, index: Int, allowedHosts: Collection<String>): LegacyResumeItem? {
        val rawUrl = json.optString("url", "").trim()
        if (rawUrl.isEmpty()) return null
        val url = runCatching { UrlPolicy.parseAllowedUrl(rawUrl, allowedHosts) }.getOrNull() ?: return null
        val path = UrlPolicy.canonicalTitlePath(url.path) ?: return null
        val pathKind = UrlPolicy.kindFromPath(path) ?: return null
        val rawKind = json.optString("kind", "").trim().lowercase(Locale.ROOT)
        if (rawKind.isNotEmpty() && rawKind in UrlPolicy.KINDS && rawKind != pathKind) return null
        val kind = pathKind
        val rawTime = json.optInt("time", 0)
        val rawDuration = json.optInt("duration", 0)
        if (rawTime < 0 || rawDuration < 0) return null
        val contentId = json.optString("content_id", "").trim().takeIf { UrlPolicy.isValidContentId(it) }
        val title = json.optString("title", "").trim().take(200)
        val season = json.optString("season", "").trim().takeIf { it.isNotEmpty() }
        val episode = json.optString("episode", "").trim().takeIf { it.isNotEmpty() }
        val translator = json.optString("translator", "").trim().takeIf { it.isNotEmpty() }
        val subtitle = json.optString("subtitle", "").trim().takeIf { it.isNotEmpty() }
        return LegacyResumeItem(
            index = index,
            url = url.raw,
            title = title,
            contentId = contentId,
            kind = kind,
            path = path,
            season = season,
            episode = episode,
            translator = translator,
            subtitle = subtitle,
            time = rawTime,
            duration = rawDuration,
            updatedAt = json.optLong("updated_at", 0L),
            finished = json.optBoolean("finished", false),
        )
    }
}
