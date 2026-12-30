package io.github.kalesomd.hdrezka

import java.util.Locale

/** Подтверждённая DOM-соседством целью автоперехода (FR-19). */
enum class AutoNextTargetKind { SAME_SEASON, NEXT_SEASON }

data class AutoNextTarget(
    val kind: AutoNextTargetKind,
    val season: String,
    val episode: String,
    val label: String = "",
)

enum class AutoNextAction {
    NEXT_EPISODE,
    NEXT_SEASON,
    STOP_TIMER,
    STOP_SAVE_FAILED,
    STOP_DISABLED,
    STOP_NO_NEXT,
    STOP_ALREADY_HANDLED,
    STOP_BUSY,
}

/**
 * Чистая логика автоперехода: приоритет таймера, независимые настройки,
 * запрет перехода при ошибке сохранения и дедупликация одного завершения.
 */
object AutoNextRules {
    private val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,32}$")

    fun safeId(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        return value.takeIf { SAFE_ID.matches(it) }
    }

    /** Ключ одного завершения серии: путь страницы + сезон + серия + перевод. */
    fun endedKey(
        path: String?,
        season: String?,
        episode: String?,
        translator: String?,
    ): String? {
        val safePath = path?.trim().orEmpty()
        if (safePath.isEmpty() || safePath.length > 512) return null
        val safeSeason = safeId(season) ?: return null
        val safeEpisode = safeId(episode) ?: return null
        val safeTranslator = translator?.trim().orEmpty().take(64)
        return "$safePath|$safeSeason|$safeEpisode|$safeTranslator"
    }

    /**
     * Ключ завершения полнометражного/неэпизодического основного видео
     * (фильм, мультфильм, документальный фильм и т.п.): серия/сезон не
     * требуются. Тип определяется отсутствием подтверждённой активной серии,
     * а не названием карточки.
     */
    fun nonEpisodicEndedKey(path: String?, translator: String?): String? {
        val safePath = path?.trim().orEmpty()
        if (safePath.isEmpty() || safePath.length > 512) return null
        val safeTranslator = translator?.trim().orEmpty().take(64)
        return "$safePath|#main|$safeTranslator"
    }

    /**
     * Подтверждение сохранения завершённой серии/фильма перед автопереходом:
     * запись должна существовать, относиться к тому же материалу, сезону и
     * серии и иметь состояние finished. Null/несовпадение/ошибка — не успех.
     */
    fun isConfirmedFinishedRecord(
        record: HistoryRecord?,
        kind: String,
        path: String,
        season: String?,
        episode: String?,
    ): Boolean {
        val safeRecord = record ?: return false
        val safeKind = kind.trim().lowercase(Locale.ROOT)
        val safePath = path.trim()
        if (safeKind.isEmpty() || safePath.isEmpty()) return false
        if (safeRecord.kind != safeKind || safeRecord.path != safePath) return false
        val expectedSeason = HistoryRules.seasonKey(
            HistoryRules.normalizeSeason(safeKind, season),
        )
        val expectedEpisode = HistoryRules.episodeKey(
            HistoryRules.normalizeEpisode(safeKind, episode),
        )
        if (HistoryRules.seasonKey(safeRecord.season) != expectedSeason) return false
        if (HistoryRules.episodeKey(safeRecord.episode) != expectedEpisode) return false
        return safeRecord.finished
    }


    /**
     * Является ли завершившееся основное видео эпизодическим: только при
     * подтверждённой активной серии (сезон+серия из DOM) и не для раздела
     * films. Полнометражные страницы других разделов (cartoons, animation,
     * documentaries) без активной серии тоже считаются неэпизодическими;
     * тип не выводится из названия карточки.
     */
    fun isEpisodicEnded(
        kind: String?,
        season: String?,
        episode: String?,
        jsEpisodic: Boolean = true,
    ): Boolean {
        val safeKind = kind?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (safeKind.isEmpty() || safeKind == "films") return false
        if (!jsEpisodic) return false
        return safeId(season) != null && safeId(episode) != null
    }

    fun parseTarget(jsonSeason: String?, jsonEpisode: String?, jsonKind: String?, label: String = ""): AutoNextTarget? {
        val season = safeId(jsonSeason) ?: return null
        val episode = safeId(jsonEpisode) ?: return null
        val kind = when (jsonKind?.trim()?.lowercase()) {
            "episode", "same_season" -> AutoNextTargetKind.SAME_SEASON
            "season", "next_season" -> AutoNextTargetKind.NEXT_SEASON
            else -> return null
        }
        return AutoNextTarget(kind = kind, season = season, episode = episode, label = label.take(80))
    }

    fun decide(
        timerStop: Boolean,
        saveFailed: Boolean,
        alreadyHandled: Boolean,
        inFlight: Boolean,
        autoNextEpisode: Boolean,
        autoNextSeason: Boolean,
        target: AutoNextTarget?,
    ): AutoNextAction {
        if (alreadyHandled) return AutoNextAction.STOP_ALREADY_HANDLED
        if (inFlight) return AutoNextAction.STOP_BUSY
        if (timerStop) return AutoNextAction.STOP_TIMER
        if (saveFailed) return AutoNextAction.STOP_SAVE_FAILED
        val safeTarget = target ?: return AutoNextAction.STOP_NO_NEXT
        return when (safeTarget.kind) {
            AutoNextTargetKind.SAME_SEASON ->
                if (autoNextEpisode) AutoNextAction.NEXT_EPISODE else AutoNextAction.STOP_DISABLED
            AutoNextTargetKind.NEXT_SEASON ->
                if (autoNextSeason) AutoNextAction.NEXT_SEASON else AutoNextAction.STOP_DISABLED
        }
    }
}
