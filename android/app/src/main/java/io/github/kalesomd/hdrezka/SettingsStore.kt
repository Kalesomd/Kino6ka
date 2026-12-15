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

    /** Последнее рабочее зеркало в виде scheme://host. */
    var lastMirror: String?
        get() = prefs.getString(KEY_LAST_MIRROR, null)?.takeIf { it.isNotEmpty() }
        set(value) {
            prefs.edit().putString(KEY_LAST_MIRROR, value).apply()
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
        private const val KEY_MIRROR_MODE = "mirror_mode"
        private const val KEY_RESUME_ENABLED = "resume_enabled"
        private const val KEY_AUTOPLAY_RESUME = "autoplay_resume"
        private const val KEY_CURSOR_CONTROL = "cursor_control"
        private const val KEY_LAST_MIRROR = "last_mirror"
    }
}
