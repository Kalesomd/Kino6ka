package io.github.kalesomd.hdrezka

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsStoreInstrumentedTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun catalogDensityDefaultsPersistsAndSanitizes() {
        val fresh = SettingsStore(context)
        assertEquals(CatalogDensity.AS_SITE, fresh.catalogColumns)
        fresh.catalogColumns = 5
        val reopened = SettingsStore(context)
        assertEquals(5, reopened.catalogColumns)
        reopened.catalogColumns = 7
        assertEquals(7, SettingsStore(context).catalogColumns)
        reopened.catalogColumns = 2
        assertEquals(0, SettingsStore(context).catalogColumns)
        // Остальные настройки не сбрасываются при изменении плотности.
        fresh.seekStepSeconds = 30
        fresh.catalogColumns = 4
        assertEquals(30, SettingsStore(context).seekStepSeconds)
        assertEquals(4, SettingsStore(context).catalogColumns)
    }

    @Test
    fun autoNextAndSleepTimerSettingsDefaultPersistAndSanitize() {
        val fresh = SettingsStore(context)
        assertFalse(fresh.autoNextEpisode)
        assertFalse(fresh.autoNextSeason)
        assertFalse(fresh.sleepTimerState().active)
        fresh.autoNextEpisode = true
        assertFalse(SettingsStore(context).autoNextSeason)
        fresh.autoNextSeason = true
        fresh.resumeEnabled = false
        fresh.autoplayResume = false
        val reopened = SettingsStore(context)
        assertTrue(reopened.autoNextEpisode)
        assertTrue(reopened.autoNextSeason)
        assertFalse(reopened.resumeEnabled)
        assertFalse(reopened.autoplayResume)

        val now = 5_000_000L
        // Каждый пресет сохраняется с корректным абсолютным дедлайном.
        for (preset in SleepTimerRules.PRESET_MINUTES) {
            assertTrue(reopened.setSleepTimerMinutes(preset, now, "/series/test/100-test-series.html"))
            val presetState = SettingsStore(context).sleepTimerState()
            assertEquals(preset, presetState.minutes)
            assertEquals(now + preset * 60_000L, presetState.deadlineMs)
        }
        assertTrue(reopened.setSleepTimerMinutes(10, now, "/series/test/100-test-series.html"))
        val minutes = SettingsStore(context).sleepTimerState()
        assertEquals(SleepTimerRules.MODE_MINUTES, minutes.mode)
        assertEquals(10, minutes.minutes)
        assertEquals(now + 10 * 60_000L, minutes.deadlineMs)
        assertEquals("/series/test/100-test-series.html", minutes.path)
        // Недопустимый пресет/путь не перезаписывает активный таймер.
        assertFalse(reopened.setSleepTimerMinutes(7, now, "/series/test/100-test-series.html"))
        assertFalse(reopened.setSleepTimerMinutes(5, now, "https://evil/x"))
        assertEquals(10, SettingsStore(context).sleepTimerState().minutes)
        // Режим «до конца» заменяет минутный таймер.
        assertTrue(reopened.setSleepTimerEnd("/series/test/100-test-series.html"))
        val end = SettingsStore(context).sleepTimerState()
        assertEquals(SleepTimerRules.MODE_END, end.mode)
        assertEquals(0L, end.deadlineMs)
        reopened.clearSleepTimer()
        assertFalse(SettingsStore(context).sleepTimerState().active)
    }

    @Test
    fun startDestinationDefaultsHomeForFreshInstallAndPersistsLegacy() {
        val fresh = SettingsStore(context)
        assertEquals(StartDestination.HOME, fresh.startDestination)
        fresh.startDestination = StartDestination.LEGACY
        assertEquals(StartDestination.LEGACY, SettingsStore(context).startDestination)
        fresh.startDestination = "broken"
        assertEquals(StartDestination.LEGACY, SettingsStore(context).startDestination)
    }

    @Test
    fun playbackPreferencesDefaultsPersistAndSanitize() {
        val fresh = SettingsStore(context)
        assertEquals("auto", fresh.qualityPreference)
        assertTrue(fresh.subtitleAutoApply)
        assertEquals("off", fresh.subtitleDefaultLanguage)
        assertEquals("site", fresh.subtitleBackground)

        fresh.qualityPreference = "best"
        fresh.subtitleAutoApply = false
        fresh.subtitleDefaultLanguage = "ru"
        fresh.subtitleBackground = "light"
        val reopened = SettingsStore(context)
        assertEquals("best", reopened.qualityPreference)
        assertFalse(reopened.subtitleAutoApply)
        assertEquals("ru", reopened.subtitleDefaultLanguage)
        assertEquals("light", reopened.subtitleBackground)

        reopened.qualityPreference = "1080"
        assertEquals("1080", SettingsStore(context).qualityPreference)
        reopened.qualityPreference = "4k"
        assertEquals("auto", SettingsStore(context).qualityPreference)
        reopened.subtitleDefaultLanguage = "xx"
        assertEquals("off", SettingsStore(context).subtitleDefaultLanguage)
        reopened.subtitleBackground = "rainbow"
        assertEquals("site", SettingsStore(context).subtitleBackground)
    }
}
