package io.github.kalesomd.hdrezka

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Настройки приложения (FR-9). Хранятся в SharedPreferences, применяются
 * без перезапуска. Недопустимые значения заменяются значением по умолчанию.
 */
class SettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // На ТВ управление курсором включено по умолчанию; на тач-устройствах
    // (магнитолы/планшеты) — выключено, пока пользователь не включит вручную.
    private val defaultCursorControl: Boolean by lazy {
        val pm = appContext.packageManager
        val uiMode = appContext.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature("android.hardware.type.television") ||
            uiMode == Configuration.UI_MODE_TYPE_TELEVISION
    }

    var seekStepSeconds: Int
        get() = prefs.getInt(KEY_SEEK_STEP, DEFAULT_SEEK_STEP)
            .takeIf { it in SEEK_STEPS } ?: DEFAULT_SEEK_STEP
        set(value) {
            val safe = if (value in SEEK_STEPS) value else DEFAULT_SEEK_STEP
            prefs.edit().putInt(KEY_SEEK_STEP, safe).apply()
        }

    var resumeRewindSeconds: Int
        get() = prefs.getInt(KEY_RESUME_REWIND, DEFAULT_RESUME_REWIND)
            .takeIf { it in REWIND_STEPS } ?: DEFAULT_RESUME_REWIND
        set(value) {
            val safe = if (value in REWIND_STEPS) value else DEFAULT_RESUME_REWIND
            prefs.edit().putInt(KEY_RESUME_REWIND, safe).apply()
        }

    var subtitleScale: Int
        get() = prefs.getInt(KEY_SUBTITLE_SCALE, DEFAULT_SUBTITLE_SCALE)
            .takeIf { it in SUBTITLE_SCALES } ?: DEFAULT_SUBTITLE_SCALE
        set(value) {
            val safe = if (value in SUBTITLE_SCALES) value else DEFAULT_SUBTITLE_SCALE
            prefs.edit().putInt(KEY_SUBTITLE_SCALE, safe).apply()
        }

    /** Фон субтитров: site/dark/light/none (FR-21), общий для native и DOM слоя. */
    var subtitleBackground: String
        get() = SubtitleStyleRules.sanitizeBackground(prefs.getString(KEY_SUBTITLE_BACKGROUND, "site"))
        set(value) {
            prefs.edit().putString(KEY_SUBTITLE_BACKGROUND, SubtitleStyleRules.sanitizeBackground(value)).apply()
        }

    /** Автоматически применять сохранённую дорожку/язык по умолчанию при открытии (FR-21). */
    var subtitleAutoApply: Boolean
        get() = prefs.getBoolean(KEY_SUBTITLE_AUTO_APPLY, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SUBTITLE_AUTO_APPLY, value).apply()
        }

    /** Язык субтитров по умолчанию: off/ru/uk/en; off — не выбирать язык автоматически. */
    var subtitleDefaultLanguage: String
        get() = SubtitleRules.sanitizeLanguage(prefs.getString(KEY_SUBTITLE_DEFAULT_LANGUAGE, SubtitleRules.LANG_OFF))
        set(value) {
            prefs.edit().putString(KEY_SUBTITLE_DEFAULT_LANGUAGE, SubtitleRules.sanitizeLanguage(value)).apply()
        }

    /** Предпочтение качества (FR-20): auto/best/360/480/720/1080. */
    var qualityPreference: String
        get() = QualityRules.sanitizePreference(prefs.getString(KEY_QUALITY_PREFERENCE, QualityRules.PREF_AUTO))
        set(value) {
            prefs.edit().putString(KEY_QUALITY_PREFERENCE, QualityRules.sanitizePreference(value)).apply()
        }

    /** 0 — спрашивать, 1 — автоматически при стартовом отказе. */
    var mirrorMode: Int
        get() = prefs.getInt(KEY_MIRROR_MODE, MIRROR_ASK)
            .takeIf { it == MIRROR_ASK || it == MIRROR_AUTO_STARTUP } ?: MIRROR_ASK
        set(value) {
            val safe = if (value == MIRROR_AUTO_STARTUP) MIRROR_AUTO_STARTUP else MIRROR_ASK
            prefs.edit().putInt(KEY_MIRROR_MODE, safe).apply()
        }

    /** Функция «Продолжить просмотр»: сохранение прогресса, подсказка и автозапуск. */
    var resumeEnabled: Boolean
        get() = prefs.getBoolean(KEY_RESUME_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_RESUME_ENABLED, value).apply()
        }

    var autoplayResume: Boolean
        get() = prefs.getBoolean(KEY_AUTOPLAY_RESUME, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTOPLAY_RESUME, value).apply()
        }

    /** Управление курсором: D-pad двигает курсор мыши, OK кликает в нём. */
    var cursorControl: Boolean
        get() = if (prefs.contains(KEY_CURSOR_CONTROL)) {
            prefs.getBoolean(KEY_CURSOR_CONTROL, false)
        } else {
            defaultCursorControl
        }
        set(value) {
            prefs.edit().putBoolean(KEY_CURSOR_CONTROL, value).apply()
        }

    /** Плотность каталога (FR-16): 0 — «Как на сайте», иначе 3..7 колонок. */
    var catalogColumns: Int
        get() = CatalogDensity.sanitize(prefs.getInt(KEY_CATALOG_COLUMNS, CatalogDensity.AS_SITE))
        set(value) {
            prefs.edit().putInt(KEY_CATALOG_COLUMNS, CatalogDensity.sanitize(value)).apply()
        }

    /** Последнее рабочее зеркало в виде scheme://host. */
    var lastMirror: String?
        get() = prefs.getString(KEY_LAST_MIRROR, null)?.takeIf { it.isNotEmpty() }
        set(value) {
            prefs.edit().putString(KEY_LAST_MIRROR, value).apply()
        }

    /** Режим холодного старта (FR-13): постоянные ID, по умолчанию «Как раньше». */
    var startDestination: String
        get() = StartDestination.sanitize(prefs.getString(KEY_START_DESTINATION, StartDestination.LEGACY))
        set(value) {
            prefs.edit().putString(KEY_START_DESTINATION, StartDestination.sanitize(value)).apply()
        }

    /** Автопереход к следующей серии текущего сезона (FR-19), по умолчанию выключен. */
    var autoNextEpisode: Boolean
        get() = prefs.getBoolean(KEY_AUTO_NEXT_EPISODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_NEXT_EPISODE, value).apply()
        }

    /** Автопереход через границу сезона (FR-19), отдельная настройка, по умолчанию выключен. */
    var autoNextSeason: Boolean
        get() = prefs.getBoolean(KEY_AUTO_NEXT_SEASON, false)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_NEXT_SEASON, value).apply()
        }

    /** Состояние таймера сна (FR-18); некорректные значения считаются выключенными. */
    fun sleepTimerState(): SleepTimerRules.TimerState =
        SleepTimerRules.sanitizeState(
            mode = prefs.getString(KEY_SLEEP_TIMER_MODE, SleepTimerRules.MODE_OFF),
            minutes = prefs.getInt(KEY_SLEEP_TIMER_MINUTES, 0),
            deadlineMs = prefs.getLong(KEY_SLEEP_TIMER_DEADLINE_MS, 0L),
            path = prefs.getString(KEY_SLEEP_TIMER_PATH, null),
        )

    /** Устанавливает минутный таймер атомарно; возвращает false, если значения недопустимы. */
    fun setSleepTimerMinutes(minutes: Int, nowMs: Long, path: String?): Boolean {
        val safeMinutes = SleepTimerRules.sanitizeMinutes(minutes)
        val safePath = SleepTimerRules.sanitizePath(path) ?: return false
        if (safeMinutes == 0) return false
        val deadline = SleepTimerRules.deadlineFor(safeMinutes, nowMs)
        if (deadline <= 0L) return false
        prefs.edit()
            .putString(KEY_SLEEP_TIMER_MODE, SleepTimerRules.MODE_MINUTES)
            .putInt(KEY_SLEEP_TIMER_MINUTES, safeMinutes)
            .putLong(KEY_SLEEP_TIMER_DEADLINE_MS, deadline)
            .putString(KEY_SLEEP_TIMER_PATH, safePath)
            .apply()
        return true
    }

    /** Включает режим «до конца фильма/серии» для указанной карточки. */
    fun setSleepTimerEnd(path: String?): Boolean {
        val safePath = SleepTimerRules.sanitizePath(path) ?: return false
        prefs.edit()
            .putString(KEY_SLEEP_TIMER_MODE, SleepTimerRules.MODE_END)
            .putInt(KEY_SLEEP_TIMER_MINUTES, 0)
            .putLong(KEY_SLEEP_TIMER_DEADLINE_MS, 0L)
            .putString(KEY_SLEEP_TIMER_PATH, safePath)
            .apply()
        return true
    }

    fun clearSleepTimer() {
        prefs.edit()
            .remove(KEY_SLEEP_TIMER_MODE)
            .remove(KEY_SLEEP_TIMER_MINUTES)
            .remove(KEY_SLEEP_TIMER_DEADLINE_MS)
            .remove(KEY_SLEEP_TIMER_PATH)
            .apply()
    }

    /** Безопасный относительный маршрут последней страницы; хранится отдельно от кэша. */
    var lastRoute: String?
        get() = prefs.getString(KEY_LAST_ROUTE, null)
            ?.trim()
            ?.takeIf { it.startsWith("/") && !it.startsWith("//") && it.length <= 512 && !it.contains('#') }
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_LAST_ROUTE).apply()
            } else {
                prefs.edit().putString(KEY_LAST_ROUTE, value).apply()
            }
        }

    companion object {
        val SEEK_STEPS = intArrayOf(10, 30, 60)
        val REWIND_STEPS = intArrayOf(0, 3, 5, 10)
        val SUBTITLE_SCALES = intArrayOf(75, 100, 125, 150)

        const val MIRROR_ASK = 0
        const val MIRROR_AUTO_STARTUP = 1

        const val DEFAULT_SEEK_STEP = 10
        const val DEFAULT_RESUME_REWIND = 3
        const val DEFAULT_SUBTITLE_SCALE = 100

        private const val PREFS_NAME = "hdrezka_settings"
        private const val KEY_SEEK_STEP = "seek_step"
        private const val KEY_RESUME_REWIND = "resume_rewind"
        private const val KEY_SUBTITLE_SCALE = "subtitle_scale"
        private const val KEY_SUBTITLE_BACKGROUND = "subtitle_background"
        private const val KEY_SUBTITLE_AUTO_APPLY = "subtitle_auto_apply"
        private const val KEY_SUBTITLE_DEFAULT_LANGUAGE = "subtitle_default_language"
        private const val KEY_QUALITY_PREFERENCE = "quality_preference"
        private const val KEY_MIRROR_MODE = "mirror_mode"
        private const val KEY_RESUME_ENABLED = "resume_enabled"
        private const val KEY_AUTOPLAY_RESUME = "autoplay_resume"
        private const val KEY_CURSOR_CONTROL = "cursor_control"
        private const val KEY_LAST_MIRROR = "last_mirror"
        private const val KEY_CATALOG_COLUMNS = "catalog_columns"
        private const val KEY_START_DESTINATION = "start_destination"
        private const val KEY_LAST_ROUTE = "last_route_relative"
        private const val KEY_AUTO_NEXT_EPISODE = "auto_next_episode"
        private const val KEY_AUTO_NEXT_SEASON = "auto_next_season"
        private const val KEY_SLEEP_TIMER_MODE = "sleep_timer_mode"
        private const val KEY_SLEEP_TIMER_MINUTES = "sleep_timer_minutes"
        private const val KEY_SLEEP_TIMER_DEADLINE_MS = "sleep_timer_deadline_ms"
        private const val KEY_SLEEP_TIMER_PATH = "sleep_timer_path"
    }
}
