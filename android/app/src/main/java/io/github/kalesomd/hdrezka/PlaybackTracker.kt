package io.github.kalesomd.hdrezka

import org.json.JSONObject

/**
 * Приём прогресса из tvkeys.js (FR-4). Событие приходит не чаще раза в 5 с,
 * а также сразу при паузе/завершении и при уходе приложения в фон.
 */
class PlaybackTracker(private val store: ResumeStore) {

    fun onProgress(json: JSONObject) {
        val url = json.optString("url").substringBefore('#')
        if (!url.startsWith("https://")) return

        val time = json.optInt("time", 0).coerceAtLeast(0)
        val duration = json.optInt("duration", 0).coerceAtLeast(0)
        val ended = json.optBoolean("ended", false)
        if (time < MIN_TIME_TO_SAVE && duration == 0 && !ended) return
        if (duration > 0 && time > duration + 5) return

        val title = json.optString("title").take(MAX_TITLE_LENGTH)
        val entry = ResumeEntry(
            url = url,
            title = title,
            contentId = json.optString("content_id").takeIf { it.isNotEmpty() },
            kind = json.optString("kind"),
            season = json.optString("season").takeIf { it.isNotEmpty() },
            episode = json.optString("episode").takeIf { it.isNotEmpty() },
            translator = json.optString("translator").takeIf { it.isNotEmpty() },
            subtitle = json.optString("subtitle").takeIf { it.isNotEmpty() },
            time = time,
            duration = duration,
            updatedAt = System.currentTimeMillis(),
            finished = ended ||
                (duration > 0 && time.toDouble() / duration >= ResumeEntry.FINISHED_RATIO),
        )
        store.save(entry)
    }

    private companion object {
        const val MIN_TIME_TO_SAVE = 5
        const val MAX_TITLE_LENGTH = 120
    }
}
