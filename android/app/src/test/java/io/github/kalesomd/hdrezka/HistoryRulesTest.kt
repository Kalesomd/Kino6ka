package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRulesTest {

    @Test
    fun resumeThresholdIsExactly15Seconds() {
        assertFalse(HistoryRules.isResumable(14, 1000, false))
        assertTrue(HistoryRules.isResumable(15, 1000, false))
        assertFalse(HistoryRules.isResumable(15, 1000, true))
    }

    @Test
    fun finishedThresholdIsExactly95Percent() {
        assertFalse(HistoryRules.isFinished(949, 1000, false))
        assertTrue(HistoryRules.isFinished(950, 1000, false))
        assertTrue(HistoryRules.isFinished(951, 1000, false))
        assertTrue(HistoryRules.isFinished(1, 1000, true))
        assertFalse(HistoryRules.isFinished(900, 1000, false))
        assertFalse(HistoryRules.isFinished(900, 0, false))
        assertTrue(HistoryRules.isResumable(949, 1000, false))
        assertFalse(HistoryRules.isResumable(950, 1000, false))
        assertEquals(94, HistoryRules.progressPercent(949, 1000))
        assertEquals(95, HistoryRules.progressPercent(950, 1000))
    }

    @Test
    fun unknownDurationDoesNotDivideByZero() {
        assertTrue(HistoryRules.isResumable(15, 0, false))
        assertFalse(HistoryRules.isResumable(1000, 0, true))
        assertFalse(HistoryRules.isFinished(1000, 0, false))
        assertEquals(0, HistoryRules.progressPercent(1000, 0))
    }

    @Test
    fun earlyUnknownDurationEventIsIgnoredButZeroNeverCreatesHistory() {
        assertFalse(HistoryRules.shouldSave(0, 0, false))
        assertFalse(HistoryRules.shouldSave(0, 0, true))
        assertFalse(HistoryRules.shouldSave(4, 0, false))
        assertTrue(HistoryRules.shouldSave(5, 0, false))
        assertTrue(HistoryRules.shouldSave(1, 1000, false))
        assertFalse(HistoryRules.shouldSave(1006, 1000, false))
    }

    @Test
    fun filmSeasonEpisodeAreNormalizedToEmpty() {
        assertEquals("", HistoryRules.normalizeSeason("films", "1"))
        assertEquals("", HistoryRules.normalizeEpisode("films", "2"))
        assertEquals("1", HistoryRules.normalizeSeason("series", " 1 "))
        assertEquals("2", HistoryRules.normalizeEpisode("series", "2"))
    }

    @Test
    fun categoryNamesValidation() {
        val existing = listOf("Драмы")
        assertEquals(CategoryNameError.EMPTY, CategoryNameValidator.validate("   ", existing))
        assertEquals(CategoryNameError.TOO_LONG, CategoryNameValidator.validate("a".repeat(41), existing))
        assertEquals(CategoryNameError.RESERVED, CategoryNameValidator.validate(" все ", existing))
        assertEquals(CategoryNameError.RESERVED, CategoryNameValidator.validate("Без категории", existing))
        assertEquals(CategoryNameError.DUPLICATE, CategoryNameValidator.validate("драмы", existing))
        assertNull(CategoryNameValidator.validate("  Моё   кино ", existing))
        assertEquals("Моё кино", CategoryNameValidator.normalize("  Моё   кино "))
        assertNull(CategoryNameValidator.validate("a".repeat(40), existing))
    }
}
