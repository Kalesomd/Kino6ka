package io.github.kalesomd.hdrezka

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeEntryTest {

    private fun entry(time: Int, duration: Int, finished: Boolean = false) = ResumeEntry(
        url = "https://hdrezka-home.tv/films/action/770-nachalo-2010.html",
        title = "Начало",
        contentId = "770",
        kind = "films",
        season = null,
        episode = null,
        translator = "56",
        subtitle = null,
        time = time,
        duration = duration,
        updatedAt = 0L,
        finished = finished,
    )

    @Test
    fun midFilmIsResumable() {
        assertTrue(entry(time = 600, duration = 8886).isResumable)
    }

    @Test
    fun shortWatchIsNotResumable() {
        assertFalse(entry(time = 10, duration = 8886).isResumable)
    }

    @Test
    fun nearlyFinishedIsNotResumable() {
        assertFalse(entry(time = 8800, duration = 8886).isResumable)
    }

    @Test
    fun finishedFlagIsNotResumable() {
        assertFalse(entry(time = 600, duration = 8886, finished = true).isResumable)
    }

    @Test
    fun liveStreamWithoutDurationIsResumable() {
        assertTrue(entry(time = 120, duration = 0).isResumable)
    }
}
