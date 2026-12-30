package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlPolicyTest {
    private val hosts = listOf("hdrezka-home.tv", "hdrezka.ag")

    @Test
    fun acceptsOnlyExactAllowedHttpsHosts() {
        assertNotNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/action/770-nachalo-2010.html", hosts))
        assertNotNull(UrlPolicy.parseAllowedUrl("https://HDREZKA.AG/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("http://hdrezka-home.tv/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://sub.hdrezka-home.tv/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://evil.example/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://user:pass@hdrezka-home.tv/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv:8443/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("//hdrezka-home.tv/films/770-x.html", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("javascript:alert(1)", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("file:///etc/passwd", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("data:text/html,hi", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("intent://hdrezka-home.tv/#Intent;end", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/770-x.html\n", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/../secret", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/%2e%2e/secret", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/%2fsecret", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/a%00b", hosts))
        assertNull(UrlPolicy.parseAllowedUrl("https://hdrezka-home.tv/films/a%25b", hosts))
    }

    @Test
    fun titleRegexMatchesRulesAndOptionalGenre() {
        // Проверяем примеры напрямую, не завися от assets в JVM.
        assertTrue(UrlPolicy.isTitlePath("/films/770-nachalo-2010.html"))
        assertTrue(UrlPolicy.isTitlePath("/films/action/770-nachalo-2010.html/"))
        assertTrue(UrlPolicy.isTitlePath("/series/drama/646-vo-vse-tyazhkie-2008-latest.html"))
        assertFalse(UrlPolicy.isTitlePath("/films/"))
        assertFalse(UrlPolicy.isTitlePath("/series/"))
        assertFalse(UrlPolicy.isTitlePath("/search/?q=x"))
        assertEquals("770", UrlPolicy.extractPathContentId("/films/action/770-nachalo-2010.html"))
        assertEquals("646", UrlPolicy.extractPathContentId("/series/drama/646-vo-vse-tyazhkie-2008-latest.html/"))
    }

    @Test
    fun cardKeyPrefersVerifiedIdAndSurvivesMirrorChange() {
        val path1 = "/films/action/770-nachalo-2010.html"
        val path2 = "/films/action/770-nachalo-2010.html/"
        assertEquals(UrlPolicy.idKey("films", "770"), UrlPolicy.cardKey("films", "770", path1))
        assertEquals(UrlPolicy.pathKey("films", path1), UrlPolicy.cardKey("films", null, path2))
        assertEquals(UrlPolicy.cardKey("films", null, path1), UrlPolicy.cardKey("films", null, path2))
        assertTrue(
            UrlPolicy.sameTitlePage(
                "https://hdrezka-home.tv$path1#t:100-s:1-e:2?utm_source=x",
                "https://hdrezka.ag$path2?ysclid=1",
                hosts,
            ),
        )
        assertFalse(
            UrlPolicy.sameTitlePage(
                "https://hdrezka-home.tv/films/action/770-a.html",
                "https://hdrezka.ag/films/action/771-b.html",
                hosts,
            ),
        )
    }

    @Test
    fun resolvesOnlySafeRelativeRoutesOnAllowedOrigin() {
        val origin = "https://hdrezka-home.tv"
        assertEquals(
            "https://hdrezka-home.tv/films/action/770-nachalo-2010.html",
            UrlPolicy.resolveRelative(origin, "/films/action/770-nachalo-2010.html", hosts),
        )
        assertNull(UrlPolicy.resolveRelative("http://hdrezka-home.tv", "/films/770-x.html", hosts))
        assertNull(UrlPolicy.resolveRelative("https://evil.example", "/films/770-x.html", hosts))
        assertNull(UrlPolicy.resolveRelative(origin, "//evil.example/films/770-x.html", hosts))
        assertNull(UrlPolicy.resolveRelative(origin, "/films/%2e%2e/770-x.html", hosts))
        assertNull(UrlPolicy.resolveRelative(origin, "javascript:alert(1)", hosts))
        assertNull(UrlPolicy.resolveRelative(origin, "/films/770-x.html?q=%2e%2e", hosts))
        assertNull(UrlPolicy.resolveRelative(origin, "/films/770-x.html#t:1", hosts))
        assertEquals("page=2", UrlPolicy.sanitizeRouteQuery("page=2&q=secret"))
        assertEquals(
            "https://hdrezka-home.tv/films?page=2",
            UrlPolicy.resolveRelative(origin, "/films?page=2&q=ignored", hosts),
        )
    }

    @Test
    fun lastRoutePolicyExcludesSearchAndCardsWhenResumeDisabled() {
        val card = "https://hdrezka-home.tv/films/action/770-nachalo-2010.html?utm=1"
        val catalog = "https://hdrezka-home.tv/films?page=2&q=secret"
        assertEquals(
            "/films/action/770-nachalo-2010.html",
            UrlPolicy.safeRouteFromUrl(card, hosts, resumeEnabled = true),
        )
        assertNull(UrlPolicy.safeRouteFromUrl(card, hosts, resumeEnabled = false))
        assertEquals("/films?page=2", UrlPolicy.safeRouteFromUrl(catalog, hosts, resumeEnabled = true))
        assertNull(UrlPolicy.safeRouteFromUrl("https://hdrezka-home.tv/search/?q=matrix", hosts, true))
        assertNull(UrlPolicy.safeRouteFromUrl("https://hdrezka-home.tv/login/", hosts, true))
        assertNull(UrlPolicy.safeRouteFromUrl("https://hdrezka-home.tv/check", hosts, true))
        assertEquals("/", UrlPolicy.safeRouteFromUrl("https://hdrezka-home.tv/", hosts, true))
        assertNull(UrlPolicy.safeRouteFromUrl("https://evil.example/films", hosts, true))
    }


    @Test
    fun searchRoutesKeepQueryAndNeverBecomeLastRoute() {
        val search = "https://hdrezka-home.tv/search/?do=search&subaction=search&q=%D0%BC%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0"
        assertEquals(
            "/search/?do=search&subaction=search&q=%D0%BC%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0",
            UrlPolicy.safeSearchRouteFromUrl(search, hosts),
        )
        assertNull(UrlPolicy.safeRouteFromUrl(search, hosts, true))
        assertNull(UrlPolicy.safeRouteFromUrl(search, hosts, false))
        assertEquals(
            "матрица",
            UrlPolicy.readSearchQuery(search, hosts),
        )
        assertNull(UrlPolicy.safeSearchRouteFromUrl("https://hdrezka-home.tv/films/", hosts))
        assertNull(UrlPolicy.safeSearchRouteFromUrl("https://hdrezka-home.tv/search/?q=%2e%2e", hosts))
        assertEquals(
            "https://hdrezka-home.tv/search/?do=search&subaction=search&q=Matrix+1999",
            UrlPolicy.resolveSearchRelative(
                "https://hdrezka-home.tv",
                "/search/?do=search&subaction=search&q=Matrix+1999",
                hosts,
            ),
        )
        assertEquals(
            "https://hdrezka-home.tv/search/?q=x",
            UrlPolicy.resolveSearchRelative(
                "https://hdrezka-home.tv",
                "/search/?q=x&next=javascript:alert(1)",
                hosts,
            ),
        )
        assertNull(
            UrlPolicy.resolveSearchRelative(
                "https://hdrezka-home.tv",
                "/search/?q=%2e%2e",
                hosts,
            ),
        )
        assertEquals(
            "do=search&subaction=search&q=Matrix&page=2",
            UrlPolicy.sanitizeSearchQuery("do=search&subaction=search&q=Matrix&page=2&evil=1"),
        )
        assertEquals("q=ok", UrlPolicy.sanitizeSearchQuery("q=ok&page=%2e%2e"))
        assertNull(UrlPolicy.sanitizeSearchQuery("q=%2e%2e"))
    }

    @Test
    fun manualMirrorRemapPreservesSafePathAndQueryAndRejectsServiceUrls() {
        assertEquals(
            "https://hdrezka.ag/search/?do=search&subaction=search&q=%D0%BC%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0",
            UrlPolicy.safeMirrorRemap(
                "https://hdrezka-home.tv/search/?do=search&subaction=search&q=%D0%BC%D0%B0%D1%82%D1%80%D0%B8%D1%86%D0%B0#frag",
                "https://hdrezka.ag",
                hosts,
            ),
        )
        assertEquals(
            "https://hdrezka.ag/films/fiction/981-matrica-1999-latest.html",
            UrlPolicy.safeMirrorRemap(
                "https://hdrezka-home.tv/films/fiction/981-matrica-1999-latest.html?utm=1#t:10",
                "https://hdrezka.ag",
                hosts,
            ),
        )
        assertEquals(
            "https://hdrezka.ag/series/page/2/?filter=popular",
            UrlPolicy.safeMirrorRemap(
                "https://hdrezka-home.tv/series/page/2/?filter=popular&q=secret",
                "https://hdrezka.ag",
                hosts,
            ),
        )
        assertEquals(
            "https://hdrezka.ag/series/best/action/2024/",
            UrlPolicy.safeMirrorRemap(
                "https://hdrezka-home.tv/series/best/action/2024/",
                "https://hdrezka.ag",
                hosts,
            ),
        )
        assertEquals(
            "https://hdrezka.ag/",
            UrlPolicy.safeMirrorRemap("https://hdrezka-home.tv/", "https://hdrezka.ag", hosts),
        )
        assertNull(
            UrlPolicy.safeMirrorRemap("https://hdrezka-home.tv/index.php?do=lostpassword", "https://hdrezka.ag", hosts),
        )
        assertNull(
            UrlPolicy.safeMirrorRemap("https://hdrezka-home.tv/login/", "https://hdrezka.ag", hosts),
        )
        assertNull(
            UrlPolicy.safeMirrorRemap("https://hdrezka-home.tv/films/", "http://hdrezka.ag", hosts),
        )
        assertNull(
            UrlPolicy.safeMirrorRemap("https://hdrezka-home.tv/films/", "https://evil.example", hosts),
        )
    }

    @Test
    fun posterUrlIsStrictHttpsWithoutCredentialsOrPrivateHosts() {
        assertNotNull(UrlPolicy.validatePosterUrl("https://static.hdrezka.ac/i/2025/3/22/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("http://static.hdrezka.ac/i/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("https://user:pass@static.hdrezka.ac/i/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("https://static.hdrezka.ac:8443/i/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("https://127.0.0.1/i/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("https://localhost/i/poster.jpg"))
        assertNull(UrlPolicy.validatePosterUrl("javascript:alert(1)"))
        assertNull(UrlPolicy.validatePosterUrl("data:image/png;base64,AAAA"))
        assertNull(UrlPolicy.validatePosterUrl("https://static.hdrezka.ac/i/%2e%2e/secret.jpg"))
    }
}
