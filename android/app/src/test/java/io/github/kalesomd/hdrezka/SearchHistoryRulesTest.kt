package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryRulesTest {

    @Test
    fun normalizesWhitespaceAndKeepsCaseForDisplay() {
        assertEquals("Матрица", SearchHistoryRules.normalize("  Матрица  "))
        assertEquals("Матрица 1999", SearchHistoryRules.normalize("Матрица\t\n1999"))
        assertEquals("matrix", SearchHistoryRules.normalize("  matrix "))
        assertEquals(SearchHistoryRules.key("Матрица"), SearchHistoryRules.key("  матрица  "))
        assertEquals(SearchHistoryRules.key("Matrix"), SearchHistoryRules.key("MATRIX"))
        assertNull(SearchHistoryRules.normalize("   \t\n "))
        assertNull(SearchHistoryRules.normalize(""))
        assertNull(SearchHistoryRules.normalize(null))
    }

    @Test
    fun limitsTo120UnicodeCodePointsWithoutSplittingSurrogatePair() {
        val exact = "ж".repeat(120)
        assertEquals(120, SearchHistoryRules.normalize(exact)!!.length)
        val longer = "ж".repeat(130)
        assertEquals(120, SearchHistoryRules.normalize(longer)!!.length)

        val emoji = "\uD83D\uDE00"
        val text = "a" + emoji.repeat(130)
        val limited = SearchHistoryRules.normalize(text)!!
        assertEquals(120, limited.codePointCount(0, limited.length))
        // Суррогатная пара не разорвана: последний code point — валидный emoji.
        assertEquals(0x1F600, limited.codePointBefore(limited.length))
        assertEquals(131, text.codePointCount(0, text.length))
    }

    @Test
    fun separateRulesForCatalogDensityAndFilterRoutes() {
        assertEquals(0, CatalogDensity.sanitize(0))
        assertEquals(0, CatalogDensity.sanitize(2))
        assertEquals(0, CatalogDensity.sanitize(8))
        assertEquals(5, CatalogDensity.sanitize(5))
        assertEquals(7, CatalogDensity.maxSafeColumns(960))
        for (columns in 3..7) {
            assertEquals(columns, CatalogDensity.effectiveColumns(columns, 960))
        }
        // 800x454 @ 240dpi ≈ 533dp: сайт сам показывает 5 колонок;
        // 6/7 не помещаются без потери читаемости и заменяются на 5.
        assertEquals(5, CatalogDensity.maxSafeColumns(533))
        assertEquals(3, CatalogDensity.effectiveColumns(3, 533))
        assertEquals(4, CatalogDensity.effectiveColumns(4, 533))
        assertEquals(5, CatalogDensity.effectiveColumns(5, 533))
        assertEquals(5, CatalogDensity.effectiveColumns(6, 533))
        assertEquals(5, CatalogDensity.effectiveColumns(7, 533))
        assertTrue(CatalogDensity.isClamped(7, 533))
        assertTrue(CatalogDensity.isClamped(6, 533))
        assertFalse(CatalogDensity.isClamped(5, 533))
        assertFalse(CatalogDensity.isClamped(0, 300))
    }

    @Test
    fun parsesRealCatalogRoutesAndBuildsSafeReset() {
        val hosts = listOf("hdrezka-home.tv")
        val popular = CatalogFilters.parse("https://hdrezka-home.tv/series/?filter=popular", hosts)
        assertNotNull(popular)
        assertEquals("series", popular!!.kind)
        assertEquals("popular", popular.filter)
        assertEquals(1, popular.page ?: 1)
        assertTrue(popular.summary().contains("Популярные"))

        val page = CatalogFilters.parse("https://hdrezka-home.tv/series/page/2/?filter=popular", hosts)!!
        assertEquals(2, page.page)
        assertEquals("popular", page.filter)

        val best = CatalogFilters.parse("https://hdrezka-home.tv/series/best/action/2024/page/3/", hosts)!!
        assertEquals("action", best.genre)
        assertEquals("2024", best.year)
        assertEquals(3, best.page)
        assertTrue(best.isBest)

        assertEquals(
            "https://hdrezka-home.tv/series/?filter=popular",
            CatalogFilters.buildUrl(
                "https://hdrezka-home.tv", "series", filter = "popular", allowedHosts = hosts,
            ),
        )
        assertEquals(
            "https://hdrezka-home.tv/series/best/action/2024/page/2/",
            CatalogFilters.buildUrl(
                "https://hdrezka-home.tv", "series", genre = "action", year = "2024", page = 2,
                allowedHosts = hosts,
            ),
        )
        assertNull(
            CatalogFilters.buildUrl(
                "https://hdrezka-home.tv", "series", filter = "popular", genre = "action",
                allowedHosts = hosts,
            ),
        )
        assertNull(
            CatalogFilters.buildUrl(
                "https://hdrezka-home.tv", "series", filter = "bad", allowedHosts = hosts,
            ),
        )
        assertEquals(
            "https://hdrezka-home.tv/series/",
            CatalogFilters.resetUrl("https://hdrezka-home.tv/series/best/action/2024/", "https://hdrezka-home.tv", hosts),
        )
        assertEquals(
            "https://hdrezka-home.tv/series/",
            CatalogFilters.resetUrl("https://hdrezka-home.tv/series/page/2/?filter=popular", "https://hdrezka-home.tv", hosts),
        )
        assertNull(CatalogFilters.parse("https://hdrezka-home.tv/search/?q=test", hosts))
        assertNull(CatalogFilters.parse("https://evil.example/series/", hosts))
    }

    @Test
    fun classifiesErrorsContextsAndChallengePages() {
        assertTrue(PageErrorClassifier.fromWebViewError(PageErrorClassifier.ERROR_HOST_LOOKUP, true) == PageErrorKind.DNS)
        assertTrue(PageErrorClassifier.fromWebViewError(PageErrorClassifier.ERROR_HOST_LOOKUP, false) == PageErrorKind.OFFLINE)
        assertTrue(PageErrorClassifier.fromWebViewError(PageErrorClassifier.ERROR_TIMEOUT, true) == PageErrorKind.TIMEOUT)
        assertTrue(PageErrorClassifier.fromWebViewError(PageErrorClassifier.ERROR_FAILED_SSL_HANDSHAKE, true) == PageErrorKind.TLS)
        assertTrue(PageErrorClassifier.fromWebViewError(PageErrorClassifier.ERROR_CONNECT, true) == PageErrorKind.CONNECT)
        assertTrue(PageErrorClassifier.fromHttpStatus(403) == PageErrorKind.HTTP_403)
        assertTrue(PageErrorClassifier.fromHttpStatus(404) == PageErrorKind.HTTP_404)
        assertTrue(PageErrorClassifier.fromHttpStatus(502) == PageErrorKind.HTTP_5XX)
        assertTrue(PageErrorClassifier.fromHttpStatus(418) == PageErrorKind.HTTP_OTHER)
        assertFalse(PageErrorClassifier.isRetryableForAutoSwitch(PageErrorKind.HTTP_403))
        assertFalse(PageErrorClassifier.isRetryableForAutoSwitch(PageErrorKind.BROWSER_CHECK))
        assertFalse(PageErrorClassifier.isRetryableForAutoSwitch(PageErrorKind.INCOMPLETE_LOAD))
        assertTrue(PageErrorClassifier.isRetryableForAutoSwitch(PageErrorKind.DNS))
        assertTrue(PageErrorClassifier.isRetryableForAutoSwitch(PageErrorKind.HTTP_5XX))

        val hosts = listOf("hdrezka-home.tv")
        assertEquals(PageContext.HOME, PageErrorClassifier.contextFor("https://hdrezka-home.tv/", hosts))
        assertEquals(PageContext.SEARCH, PageErrorClassifier.contextFor("https://hdrezka-home.tv/search/?q=x", hosts))
        assertEquals(PageContext.CATALOG, PageErrorClassifier.contextFor("https://hdrezka-home.tv/series/best/action/", hosts))
        assertEquals(
            PageContext.TITLE,
            PageErrorClassifier.contextFor("https://hdrezka-home.tv/films/action/981-matrica-1999-latest.html", hosts),
        )
        assertTrue(PageErrorClassifier.isChallengeDocument("Проверяем, что вы не бот!", "Загрузка..."))
        assertTrue(PageErrorClassifier.isChallengeDocument(null, "Just a moment..."))
        assertFalse(PageErrorClassifier.isChallengeDocument("HDrezka", "Смотреть онлайн"))
        assertTrue(PageErrorClassifier.isEmptyResultText("Нам не удалось ничего найти. Нет ли грамматических ошибок?"))
        assertTrue(PageErrorClassifier.isEmptyResultText("Ничего не можем найти по данному запросу"))
        assertFalse(PageErrorClassifier.isEmptyResultText("Матрица"))
    }
}
