package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackControlRulesTest {

    @Test
    fun sleepTimerPresetsDeadlinesRemainingAndWallClockJumps() {
        assertEquals(listOf(5, 10, 15, 30, 45, 60, 90), SleepTimerRules.PRESET_MINUTES)
        for (minutes in SleepTimerRules.PRESET_MINUTES) {
            val now = 1_000_000L
            val deadline = SleepTimerRules.deadlineFor(minutes, now)
            assertEquals(now + minutes * 60_000L, deadline)
            assertEquals((minutes * 60).toLong(), SleepTimerRules.remainingSeconds(deadline, now))
            assertEquals("10:00", SleepTimerRules.formatRemaining(600))
            assertFalse(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, deadline - 1))
            assertTrue(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, deadline))
            assertTrue(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, deadline + 1))
        }
        assertEquals("1:30:00", SleepTimerRules.formatRemaining(5400))
        assertEquals("00:09", SleepTimerRules.formatRemaining(9))
        assertEquals("00:00", SleepTimerRules.formatRemaining(0))

        // Повторная установка заменяет дедлайн, выключение — сбрасывает состояние.
        val now = 5_000_000L
        val first = SleepTimerRules.sanitizeState(
            SleepTimerRules.MODE_MINUTES, 15, SleepTimerRules.deadlineFor(15, now), "/series/test.html",
        )
        val replaced = SleepTimerRules.sanitizeState(
            SleepTimerRules.MODE_MINUTES, 5, SleepTimerRules.deadlineFor(5, now), "/series/test.html",
        )
        assertTrue(first.deadlineMs > replaced.deadlineMs)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_OFF, 5, 123L, "/series/test.html").active)
        assertTrue(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_END, 5, 123L, "/series/test.html").active)

        // Смена системного времени: вперёд — раньше истечение, назад — позже.
        val deadline = SleepTimerRules.deadlineFor(10, now)
        assertFalse(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, now))
        assertTrue(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, now + 11 * 60_000L))
        assertFalse(SleepTimerRules.isExpired(SleepTimerRules.MODE_MINUTES, deadline, now - 60 * 60_000L))
        assertEquals(3600L + 600L, SleepTimerRules.remainingSeconds(deadline, now - 60 * 60_000L))
    }

    @Test
    fun sleepTimerRejectsInvalidValuesAndPaths() {
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 0, 1000L, "/x.html").active)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 7, 1000L, "/x.html").active)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 5, 0L, "/x.html").active)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 5, 1000L, "https://host/x.html").active)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 5, 1000L, "//evil/x.html").active)
        assertFalse(SleepTimerRules.sanitizeState(SleepTimerRules.MODE_MINUTES, 5, 1000L, "/x.html?q=1").active)
        assertFalse(SleepTimerRules.sanitizeState("bad", 5, 1000L, "/x.html").active)
        assertEquals(SleepTimerRules.MODE_OFF, SleepTimerRules.sanitizeMode(null))
        assertEquals(SleepTimerRules.MODE_OFF, SleepTimerRules.sanitizeMode("unknown"))
        assertEquals(SleepTimerRules.MODE_END, SleepTimerRules.sanitizeMode(" END "))
    }

    @Test
    fun timerHasPriorityAtEndedAndEndModeIsOnlyForEnded() {
        val now = 1000L
        assertTrue(SleepTimerRules.shouldStopOnEnded(SleepTimerRules.MODE_END, 0L, now))
        assertFalse(SleepTimerRules.shouldStopOnEnded(SleepTimerRules.MODE_MINUTES, now + 1, now))
        assertTrue(SleepTimerRules.shouldStopOnEnded(SleepTimerRules.MODE_MINUTES, now, now))
        assertFalse(SleepTimerRules.shouldStopOnEnded(SleepTimerRules.MODE_OFF, 0L, now))
    }

    @Test
    fun autoNextDecisionsRespectTimerSaveFailureSettingsAndSeasonBoundary() {
        val same = AutoNextTarget(AutoNextTargetKind.SAME_SEASON, "1", "3", "Серия 3")
        val nextSeason = AutoNextTarget(AutoNextTargetKind.NEXT_SEASON, "2", "1", "Серия 1")
        fun decide(
            timerStop: Boolean = false,
            saveFailed: Boolean = false,
            handled: Boolean = false,
            inFlight: Boolean = false,
            ep: Boolean = true,
            season: Boolean = false,
            target: AutoNextTarget? = same,
        ) = AutoNextRules.decide(timerStop, saveFailed, handled, inFlight, ep, season, target)
        assertEquals(AutoNextAction.NEXT_EPISODE, decide())
        assertEquals(AutoNextAction.STOP_DISABLED, decide(ep = false))
        assertEquals(AutoNextAction.STOP_TIMER, decide(timerStop = true))
        assertEquals(AutoNextAction.STOP_SAVE_FAILED, decide(saveFailed = true))
        assertEquals(AutoNextAction.STOP_ALREADY_HANDLED, decide(handled = true))
        assertEquals(AutoNextAction.STOP_BUSY, decide(inFlight = true))
        assertEquals(AutoNextAction.STOP_NO_NEXT, decide(target = null))
        // Граница сезона: отдельная настройка, эпизодная на неё не влияет.
        assertEquals(AutoNextAction.STOP_DISABLED, decide(ep = true, season = false, target = nextSeason))
        assertEquals(AutoNextAction.NEXT_SEASON, decide(ep = false, season = true, target = nextSeason))
        assertEquals(AutoNextAction.NEXT_SEASON, decide(ep = true, season = true, target = nextSeason))
    }

    @Test
    fun nonEpisodicClassificationAndConfirmedFinishedRecord() {
        assertFalse(AutoNextRules.isEpisodicEnded("films", "1", "1", true))
        assertFalse(AutoNextRules.isEpisodicEnded("cartoons", "", "", true))
        assertFalse(AutoNextRules.isEpisodicEnded("animation", "1", "", true))
        assertFalse(AutoNextRules.isEpisodicEnded("documentaries", "", "", true))
        assertFalse(AutoNextRules.isEpisodicEnded("series", "1", "2", false))
        assertFalse(AutoNextRules.isEpisodicEnded("series", "../1", "2", true))
        assertTrue(AutoNextRules.isEpisodicEnded("series", "1", "2", true))
        assertTrue(AutoNextRules.isEpisodicEnded("documentaries", "2", "1", true))
        assertEquals("/films/x/1-a.html|#main|56", AutoNextRules.nonEpisodicEndedKey("/films/x/1-a.html", "56"))
        assertNull(AutoNextRules.nonEpisodicEndedKey(null, ""))
        assertNull(AutoNextRules.nonEpisodicEndedKey("", ""))

        fun record(
            kind: String = "series",
            path: String = "/series/x.html",
            season: String = "1",
            episode: String = "2",
            finished: Boolean = true,
        ) = HistoryRecord(
            id = 1L,
            cardKey = "card:$kind:id:1",
            kind = kind,
            path = path,
            contentId = "1",
            title = "Тест",
            year = 2020,
            posterUrl = null,
            season = season,
            episode = episode,
            translator = "56",
            translatorName = "Дубляж",
            subtitle = "",
            timeSec = 100,
            durationSec = 100,
            updatedAt = 1L,
            finished = finished,
        )
        val confirmed = record()
        assertTrue(AutoNextRules.isConfirmedFinishedRecord(confirmed, "series", "/series/x.html", "1", "2"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(null, "series", "/series/x.html", "1", "2"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(confirmed.copy(finished = false), "series", "/series/x.html", "1", "2"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(confirmed, "series", "/series/other.html", "1", "2"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(confirmed, "films", "/series/x.html", "1", "2"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(confirmed, "series", "/series/x.html", "1", "3"))
        assertFalse(AutoNextRules.isConfirmedFinishedRecord(confirmed, "series", "/series/x.html", "2", "2"))
        val film = record(kind = "films", path = "/films/x/1-a.html", season = "", episode = "")
        assertTrue(AutoNextRules.isConfirmedFinishedRecord(film, "films", "/films/x/1-a.html", "", ""))
    }

    @Test
    fun autoNextKeysTargetsAndValidation() {
        assertEquals("/series/x.html|1|2|56", AutoNextRules.endedKey("/series/x.html", "1", "2", "56"))
        assertNull(AutoNextRules.endedKey("/series/x.html", "", "2", "56"))
        assertNull(AutoNextRules.endedKey(null, "1", "2", "56"))
        assertNull(AutoNextRules.safeId("../1"))
        assertEquals("12", AutoNextRules.safeId(" 12 "))
        val t = AutoNextRules.parseTarget("2", "1", "season", "Серия 1")
        assertNotNull(t)
        assertEquals(AutoNextTargetKind.NEXT_SEASON, t!!.kind)
        assertEquals(AutoNextTargetKind.SAME_SEASON, AutoNextRules.parseTarget("1", "3", "episode")!!.kind)
        assertNull(AutoNextRules.parseTarget("x y", "3", "episode"))
        assertNull(AutoNextRules.parseTarget("1", "3", "guess"))
    }
}
