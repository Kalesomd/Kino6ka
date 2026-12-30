package io.github.kalesomd.hdrezka

import java.util.Locale

/**
 * Чистые правила таймера сна (FR-18). Время передаётся параметром, чтобы
 * проверять истечение/смену системного времени без изменения часов устройства.
 */
object SleepTimerRules {
    const val MODE_OFF = "off"
    const val MODE_MINUTES = "minutes"
    const val MODE_END = "end"

    const val MINUTE_MS = 60_000L

    val PRESET_MINUTES = listOf(5, 10, 15, 30, 45, 60, 90)

    data class TimerState(
        val mode: String = MODE_OFF,
        val minutes: Int = 0,
        val deadlineMs: Long = 0L,
        val path: String? = null,
    ) {
        val active: Boolean get() = mode != MODE_OFF
    }

    fun sanitizeMode(raw: String?): String {
        val value = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when (value) {
            MODE_MINUTES, MODE_END -> value
            else -> MODE_OFF
        }
    }

    fun sanitizeMinutes(value: Int): Int = if (value in PRESET_MINUTES) value else 0

    fun sanitizePath(raw: String?): String? {
        val path = raw?.trim().orEmpty()
        if (path.isEmpty() || path.length > 512) return null
        if (!path.startsWith("/") || path.startsWith("//")) return null
        if (path.contains('?') || path.contains('#')) return null
        return path
    }

    fun sanitizeState(
        mode: String?,
        minutes: Int,
        deadlineMs: Long,
        path: String?,
    ): TimerState {
        val safeMode = sanitizeMode(mode)
        if (safeMode == MODE_OFF) return TimerState()
        val safePath = sanitizePath(path) ?: return TimerState()
        if (safeMode == MODE_END) {
            return TimerState(mode = MODE_END, minutes = 0, deadlineMs = 0L, path = safePath)
        }
        val safeMinutes = sanitizeMinutes(minutes)
        if (safeMinutes == 0 || deadlineMs <= 0L) return TimerState()
        return TimerState(
            mode = MODE_MINUTES,
            minutes = safeMinutes,
            deadlineMs = deadlineMs,
            path = safePath,
        )
    }

    fun deadlineFor(minutes: Int, nowMs: Long): Long {
        val safe = sanitizeMinutes(minutes)
        if (safe == 0) return 0L
        val base = if (nowMs < 0L) 0L else nowMs
        return base + safe.toLong() * MINUTE_MS
    }

    fun isExpired(mode: String?, deadlineMs: Long, nowMs: Long): Boolean {
        if (sanitizeMode(mode) != MODE_MINUTES) return false
        if (deadlineMs <= 0L) return false
        return nowMs >= deadlineMs
    }

    /** Остаток в секундах с округлением вверх: сразу после установки видно полное время. */
    fun remainingSeconds(deadlineMs: Long, nowMs: Long): Long {
        if (deadlineMs <= 0L) return 0L
        val remaining = deadlineMs - nowMs
        if (remaining <= 0L) return 0L
        return (remaining + 999L) / 1000L
    }

    fun formatRemaining(seconds: Long): String {
        val safe = if (seconds < 0L) 0L else seconds
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, secs)
        }
    }

    /**
     * Должен ли таймер остановить основное видео и запретить автопереход
     * в момент ended/проверки. Режим «до конца» срабатывает только на ended;
     * минутный — если дедлайн уже достигнут.
     */
    fun shouldStopOnEnded(mode: String?, deadlineMs: Long, nowMs: Long): Boolean {
        val safeMode = sanitizeMode(mode)
        if (safeMode == MODE_END) return true
        return safeMode == MODE_MINUTES && deadlineMs > 0L && nowMs >= deadlineMs
    }
}
