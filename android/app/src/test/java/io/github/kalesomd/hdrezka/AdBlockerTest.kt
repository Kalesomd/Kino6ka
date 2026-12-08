package io.github.kalesomd.hdrezka

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerTest {

    private val blocker = AdBlocker(
        blockHosts = listOf("franecki.net", "an.dittolytics.com"),
        blockUrlPatterns = listOf(Regex("[?&]auid="), Regex("/assets/pack/")),
    )

    @Test
    fun blocksExactHost() {
        assertTrue(blocker.isBlocked("franecki.net", "https://franecki.net/js/lib.js"))
    }

    @Test
    fun blocksSubdomain() {
        assertTrue(blocker.isBlocked("cdn.franecki.net", "https://cdn.franecki.net/x.js"))
    }

    @Test
    fun hostMatchIsCaseInsensitive() {
        assertTrue(blocker.isBlocked("FranEcki.NET", "https://franecki.net/x.js"))
    }

    @Test
    fun doesNotBlockLookalikeHost() {
        assertFalse(blocker.isBlocked("notfranecki.net", "https://notfranecki.net/x.js"))
    }

    @Test
    fun doesNotBlockSiteHost() {
        assertFalse(blocker.isBlocked("hdrezka-home.tv", "https://hdrezka-home.tv/"))
    }

    @Test
    fun blocksByUrlPatternRegardlessOfHost() {
        val url = "https://random-ads.example/r/?auid=123&p=456"
        assertTrue(blocker.isBlocked("random-ads.example", url))
    }

    @Test
    fun blocksByPathPattern() {
        val url = "https://random-ads.example/assets/pack/abc.js?x=1"
        assertTrue(blocker.isBlocked("random-ads.example", url))
    }

    @Test
    fun allowsRegularCdnRequest() {
        val url = "https://static.hdrezka.ac/i/2026/9/13/poster.jpg"
        assertFalse(blocker.isBlocked("static.hdrezka.ac", url))
    }
}
