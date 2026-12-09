package io.github.kalesomd.hdrezka

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ResumeEntry(
    val url: String,
    val title: String,
    val contentId: String?,
    val kind: String,
    val season: String?,
    val episode: String?,
    val translator: String?,
    val subtitle: String?,
    val time: Int,
    val duration: Int,
    val updatedAt: Long,
    val finished: Boolean,
) {
    val isResumable: Boolean
        get() = !finished &&
            time >= MIN_RESUME_SECONDS &&
            (duration <= 0 || time.toDouble() / duration < FINISHED_RATIO)

    fun toJson(): JSONObject = JSONObject()
        .put("url", url)
        .put("title", title)
        .put("content_id", contentId ?: "")
        .put("kind", kind)
        .put("season", season ?: "")
        .put("episode", episode ?: "")
        .put("translator", translator ?: "")
        .put("subtitle", subtitle ?: "")
        .put("time", time)
        .put("duration", duration)

    companion object {
        const val MIN_RESUME_SECONDS = 15
        const val FINISHED_RATIO = 0.95
    }
}

/**
 * История воспроизведения (FR-4): последние 10 записей в SharedPreferences.
 * Ключ — URL + сезон + серия; переводчик/субтитры обновляются в той же записи.
 */
class ResumeStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(entry: ResumeEntry) {
        val key = entryKey(entry)
        val entries = read().filterNot { entryKey(it) == key }.toMutableList()
        entries.add(0, entry)
        write(entries.take(MAX_ENTRIES))
    }

    fun latest(): ResumeEntry? = all().firstOrNull { it.isResumable }

    fun all(): List<ResumeEntry> =
        read().sortedByDescending { it.updatedAt }.filter { it.url.isNotEmpty() }

    fun clear() {
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    private fun entryKey(entry: ResumeEntry): String =
        "${entry.url}|${entry.season.orEmpty()}|${entry.episode.orEmpty()}"

    private fun read(): MutableList<ResumeEntry> {
        val raw = prefs.getString(KEY_ENTRIES, null) ?: return mutableListOf()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return mutableListOf()
        val result = mutableListOf<ResumeEntry>()
        for (i in 0 until array.length()) {
            val json = array.optJSONObject(i) ?: continue
            val url = json.optString("url").substringBefore('#')
            if (url.isEmpty()) continue
            result.add(
                ResumeEntry(
                    url = url,
                    title = json.optString("title"),
                    contentId = json.optString("content_id").takeIf { it.isNotEmpty() },
                    kind = json.optString("kind"),
                    season = json.optString("season").takeIf { it.isNotEmpty() },
                    episode = json.optString("episode").takeIf { it.isNotEmpty() },
                    translator = json.optString("translator").takeIf { it.isNotEmpty() },
                    subtitle = json.optString("subtitle").takeIf { it.isNotEmpty() },
                    time = json.optInt("time", 0),
                    duration = json.optInt("duration", 0),
                    updatedAt = json.optLong("updated_at", 0),
                    finished = json.optBoolean("finished", false),
                ),
            )
        }
        return result
    }

    private fun write(entries: List<ResumeEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                entry.toJson()
                    .put("updated_at", entry.updatedAt)
                    .put("finished", entry.finished),
            )
        }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "hdrezka_resume"
        const val KEY_ENTRIES = "resume_entries"
        const val MAX_ENTRIES = 10
    }
}
