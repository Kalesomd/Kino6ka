package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreferenceRulesTest {

    private fun q(index: Int, label: String, premium: Boolean = false) =
        QualityRules.Option(index, label, premium)

    @Test
    fun qualityPreferenceSanitizationAndConfirmedLevels() {
        assertEquals(listOf(360, 480, 720, 1080), QualityRules.CONFIRMED_LEVELS)
        assertEquals(QualityRules.PREF_AUTO, QualityRules.sanitizePreference(null))
        assertEquals(QualityRules.PREF_AUTO, QualityRules.sanitizePreference("4k"))
        assertEquals(QualityRules.PREF_BEST, QualityRules.sanitizePreference(" BEST "))
        assertEquals("720", QualityRules.sanitizePreference("720"))
        assertNull(QualityRules.parseLevel("1080p Ultra"))
        assertEquals(1080, QualityRules.parseLevel("1080p"))
        assertEquals(480, QualityRules.parseLevel("480P"))
        assertNull(QualityRules.parseLevel("Ultra"))
        assertNull(QualityRules.parseLevel("144p"))
        assertNull(QualityRules.parseLevel("9999p"))
    }

    @Test
    fun qualitySelectionExactFallbackBestAndUnknownSafety() {
        val options = listOf(
            q(0, "360p"), q(1, "480p"), q(2, "720p"), q(3, "1080p"),
        )
        assertEquals(
            QualityRules.ActionKind.KEEP_SITE,
            QualityRules.select("auto", options).kind,
        )
        assertEquals("720", QualityRules.select("720", options).target?.label?.removeSuffix("p"))
        assertEquals("exact", QualityRules.select("480", options).reason)
        // Точного 1080 нет среди ниже/выше — берём ближайший не выше.
        val no1080 = options.filter { it.label != "1080p" }
        assertEquals("720p", QualityRules.select("1080", no1080).target?.label)
        assertEquals("nearest_below", QualityRules.select("1080", no1080).reason)
        // Если все доступные выше желаемого — минимальный доступный.
        val highOnly = listOf(q(0, "720p"), q(1, "1080p"))
        assertEquals("720p", QualityRules.select("480", highOnly).target?.label)
        assertEquals("minimum", QualityRules.select("480", highOnly).reason)
        assertEquals("1080p", QualityRules.select(QualityRules.PREF_BEST, options).target?.label)
        assertEquals("best", QualityRules.select(QualityRules.PREF_BEST, options).reason)

        // Premium-вариант не выбирается автоматически, но не ломает выбор известных.
        val premiumList = options + q(4, "1080p Ultra", premium = true)
        assertEquals("1080p", QualityRules.select(QualityRules.PREF_BEST, premiumList).target?.label)
        assertEquals("exact", QualityRules.select("1080", premiumList).reason)

        // Неизвестное не-premium имя: порядок не выдумываем, остаёмся на выборе сайта.
        val unknown = options + q(4, "Ultra")
        val bestUnknown = QualityRules.select(QualityRules.PREF_BEST, unknown)
        assertEquals(QualityRules.ActionKind.KEEP_SITE, bestUnknown.kind)
        assertEquals(QualityRules.Message.UNKNOWN_ORDER, bestUnknown.message)
        val numericUnknown = QualityRules.select("1080", listOf(q(0, "720p"), q(1, "Ultra")))
        assertEquals(QualityRules.ActionKind.KEEP_SITE, numericUnknown.kind)
        assertEquals(QualityRules.Message.UNKNOWN_ORDER, numericUnknown.message)
        // Точное известное имя находится даже при наличии неизвестного.
        assertEquals("720p", QualityRules.select("720", listOf(q(0, "720p"), q(1, "Ultra"))).target?.label)

        assertEquals(QualityRules.Message.LIST_UNAVAILABLE, QualityRules.select("720", emptyList()).message)
        assertEquals(
            QualityRules.Message.LIST_FORMAT,
            QualityRules.select(QualityRules.PREF_BEST, options, validList = false).message,
        )
        assertEquals(
            QualityRules.Message.UNKNOWN_ORDER,
            QualityRules.select(QualityRules.PREF_BEST, listOf(q(0, "1080p", premium = true))).message,
        )
    }

    @Test
    fun subtitlePreferencePriorityAndMissingTracks() {
        val tracks = listOf(
            SubtitleRules.Track("pjs:русский", "Русский", "ru", "playerjs"),
            SubtitleRules.Track("pjs:english", "English", "en", "playerjs"),
            SubtitleRules.Track("native:en:sdh", "SDH", "en", "native"),
        )
        // Автоприменение выключено — выбор сайта не меняем.
        assertEquals(
            SubtitleRules.Action.SITE,
            SubtitleRules.decide(false, true, "pjs:english", "ru", tracks).action,
        )
        // Явное выключение — приоритет над всем.
        val off = SubtitleRules.decide(true, true, "pjs:english", "ru", tracks)
        assertEquals(SubtitleRules.Action.OFF, off.action)
        // Сохранённая дорожка материала.
        val saved = SubtitleRules.decide(true, false, "pjs:english", "ru", tracks)
        assertEquals(SubtitleRules.Action.SELECT, saved.action)
        assertEquals("pjs:english", saved.track?.id)
        // Язык по умолчанию, если сохранённой дорожки нет.
        val byDefault = SubtitleRules.decide(true, false, "", "ru", tracks)
        assertEquals(SubtitleRules.Action.SELECT, byDefault.action)
        assertEquals("pjs:русский", byDefault.track?.id)
        // Сохранённой дорожки нет: допускается точный язык по умолчанию.
        val missingSavedDefault = SubtitleRules.decide(true, false, "pjs:missing", "en", tracks)
        assertEquals(SubtitleRules.Action.SELECT, missingSavedDefault.action)
        assertEquals("en", missingSavedDefault.track?.language)
        assertEquals(
            SubtitleRules.Notice.DEFAULT_USED_AFTER_SAVED_MISSING,
            missingSavedDefault.notice,
        )
        // Сохранённой дорожки нет и языка по умолчанию нет — выключаем, не подменяем по номеру.
        val missingSaved = SubtitleRules.decide(true, false, "pjs:missing", "off", tracks)
        assertEquals(SubtitleRules.Action.OFF, missingSaved.action)
        assertEquals(SubtitleRules.Notice.SAVED_TRACK_UNAVAILABLE, missingSaved.notice)
        // Язык по умолчанию недоступен — остаётся выбор сайта с сообщением.
        val missingDefault = SubtitleRules.decide(true, false, "", "uk", tracks)
        assertEquals(SubtitleRules.Action.SITE, missingDefault.action)
        assertEquals(SubtitleRules.Notice.DEFAULT_LANGUAGE_UNAVAILABLE, missingDefault.notice)
        // Язык по умолчанию off и сохранённой дорожки нет — не вмешиваемся.
        assertEquals(SubtitleRules.Action.SITE, SubtitleRules.decide(true, false, "", "off", tracks).action)
        // Пустой список дорожек при сохранённой дорожке — выключение, не ложный выбор.
        assertEquals(SubtitleRules.Action.OFF, SubtitleRules.decide(true, false, "pjs:ru", "off", emptyList()).action)
        assertEquals("off", SubtitleRules.sanitizeLanguage("bad"))
        assertEquals("uk", SubtitleRules.sanitizeLanguage(" UK "))
    }

    @Test
    fun subtitleStyleRulesForBothLayersAndSanitization() {
        assertEquals(listOf(75, 100, 125, 150), SubtitleStyleRules.SCALES)
        assertEquals(100, SubtitleStyleRules.sanitizeScale(7))
        assertEquals("site", SubtitleStyleRules.sanitizeBackground(null))
        assertEquals("dark", SubtitleStyleRules.sanitizeBackground(" DARK "))
        assertEquals("none", SubtitleStyleRules.sanitizeBackground("none"))
        val site = SubtitleStyleRules.style("site")
        assertEquals("rgba(0, 0, 0, 0.7)", site.backgroundColor)
        assertEquals("#ffffff", site.foregroundColor)
        val light = SubtitleStyleRules.style("light")
        assertEquals("#111111", light.foregroundColor)
        assertEquals(17.5f, SubtitleStyleRules.layerFontPx(14f, 125), 0.01f)
        assertEquals(14f, SubtitleStyleRules.layerFontPx(Float.NaN, 100), 0.01f)
        assertEquals(10.5f, SubtitleStyleRules.layerFontPx(14f, 75), 0.01f)
    }

    @Test
    fun materialPreferenceSanitization() {
        assertEquals("/films/x/1-a.html", MaterialPreferenceRules.sanitizePath("/films/x/1-a.html"))
        assertNull(MaterialPreferenceRules.sanitizePath("https://hdrezka-home.tv/films/x/1-a.html"))
        assertNull(MaterialPreferenceRules.sanitizePath("/films/x/1-a.html?q=1"))
        assertEquals("565", MaterialPreferenceRules.sanitizeTranslatorId("565"))
        assertNull(MaterialPreferenceRules.sanitizeTranslatorId("12 3"))
        assertEquals("TVShows", MaterialPreferenceRules.sanitizeLabel("  TVShows  "))
        assertEquals(120, MaterialPreferenceRules.sanitizeLabel("x".repeat(200)).length)
        assertEquals("pjs:english", MaterialPreferenceRules.sanitizeSubtitleId("pjs:english"))
        assertNull(MaterialPreferenceRules.sanitizeSubtitleId("a\nb"))
        assertNull(MaterialPreferenceRules.sanitizeSubtitleId("x".repeat(181)))
        assertEquals("", MaterialPreferenceRules.sanitizeLanguage("74"))
        assertTrue(MaterialPreferenceRules.MAX_ENTRIES == 200)
        assertFalse(MaterialPreferenceRules.sanitizeLabel("  ").isNotEmpty())
    }
}
