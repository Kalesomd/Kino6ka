package io.github.kalesomd.hdrezka

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockerPatternsTest {

    private val patterns = listOf(
        "[?&]auid=",
        "[?&]adwuid=",
        "[?&]dmpguid=",
        "/assets/pack/",
        "/js/lib\\.js\\?gfp=",
        "/j/andt\\.js(?:[?#]|$)",
        "^https?://(?:[a-z0-9-]+\\.)?get2\\.fun/point/\\?method=video_link2(?:&|$)",
    )
    private val hosts = listOf(
        "franecki.net",
        "getter.fun",
        "bashirian.biz",
        "godsave.lgbt",
        "reichelcormier.bid",
        "an.dittolytics.com",
    )
    private val blocker = AdBlocker(hosts, patterns.map { Regex(it, RegexOption.IGNORE_CASE) })

    @Test
    fun blocksRotatingAdLoaderDomainsByUrlPatternNotHostName() {
        assertTrue(
            blocker.isBlocked(
                "ad2the.net",
                "https://ad2the.net/js/lib.js?gfp=abc123&no_dmp=1",
            ),
        )
        assertTrue(
            blocker.isBlocked(
                "franeski.net",
                "https://franeski.net/js/lib.js?gfp=abc123&no_dmp=1",
            ),
        )
        assertTrue(
            blocker.isBlocked(
                "franecki.net",
                "https://franecki.net/js/lib.js?gfp=abc123",
            ),
        )
    }

    @Test
    fun blocksConfirmedAdHostsAndVastAssets() {
        assertTrue(
            blocker.isBlocked(
                "franecki.net",
                "https://franecki.net/assets/vendor/49ae0420d7a42849fd13a5e3ae4fc009.xml?v=3.0",
            ),
        )
        assertTrue(blocker.isBlocked("getter.fun", "https://getter.fun/"))
        assertTrue(
            blocker.isBlocked(
                "an.dittolytics.com",
                "https://an.dittolytics.com/api",
            ),
        )
        assertTrue(blocker.isBlocked("hdrezka-home.tv", "https://hdrezka-home.tv/j/andt.js"))
    }

    @Test
    fun blocksKnownAdQueryParamsAndPaths() {
        assertTrue(blocker.isBlocked("random.example", "https://random.example/a?auid=1"))
        assertTrue(blocker.isBlocked("random.example", "https://random.example/a?x=1&adwuid=2"))
        assertTrue(blocker.isBlocked("random.example", "https://random.example/a?dmpguid=3"))
        assertTrue(blocker.isBlocked("random.example", "https://random.example/assets/pack/x.js"))
        assertTrue(blocker.isBlocked("random.example", "https://random.example/j/andt.js?v=1"))
        assertTrue(
            blocker.isBlocked(
                "get2.fun",
                "https://get2.fun/point/?method=video_link2&xl=abc",
            ),
        )
        assertTrue(
            blocker.isBlocked(
                "sub.get2.fun",
                "https://sub.get2.fun/point/?method=video_link2&xl=abc",
            ),
        )
    }

    @Test
    fun similarRequiredRequestsPass() {
        assertFalse(
            blocker.isBlocked(
                "static.hdrezka.ac",
                "https://static.hdrezka.ac/i/2026/12/29/poster.jpg",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "stream.voidboost.one",
                "https://stream.voidboost.one/abc/3/5/0/1/2/2/77p0a.mp4:hls:manifest.m3u8",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "hdrezka-home.tv",
                "https://hdrezka-home.tv/templates/hdrezka/js/playerjs63.js?v=1",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "hdrezka-home.tv",
                "https://hdrezka-home.tv/templates/hdrezka/js/ads.js",
            ),
        )
        assertFalse(blocker.isBlocked("hdrezka-home.tv", "https://hdrezka-home.tv/login/"))
        assertFalse(
            blocker.isBlocked(
                "hdrezka-home.tv",
                "https://hdrezka-home.tv/registration/",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "cdn.example",
                "https://cdn.example/js/lib.js?v=2",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "cdn.example",
                "https://cdn.example/js/lib.js?gfp_extra=1",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "cdn.example",
                "https://cdn.example/assets/packages/x.js",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "hdrezka-home.tv",
                "https://hdrezka-home.tv/j/andt.js.map",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "cdn.example",
                "https://cdn.example/a?x=auid_extra=1",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "cdn.example",
                "https://cdn.example/a?xadwuid=1",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "get2.fun",
                "https://get2.fun/point/?method=video_link",
            ),
        )
        assertFalse(
            blocker.isBlocked(
                "get2.fun",
                "https://get2.fun/other?method=video_link2",
            ),
        )
        assertFalse(blocker.isBlocked("notfranecki.net", "https://notfranecki.net/x.js"))
    }
}
