package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorManagerTest {

    private val saved = mutableListOf<String>()

    private fun manager(
        mode: Int = SettingsStore.MIRROR_AUTO_STARTUP,
        last: String? = null,
    ) = MirrorManager(
        startUrl = "https://main.example/",
        mirrors = listOf(
            "https://m1.example/",
            "https://m2.example/",
            "https://m3.example/",
        ),
        allowedHosts = listOf("main.example", "m1.example", "m2.example", "m3.example"),
        mirrorMode = { mode },
        lastMirror = { last },
        saveLastMirror = { saved.add(it) },
    )

    @Test
    fun initialUsesLastWorkingMirror() {
        val url = manager(last = "https://m2.example").initialUrl()
        assertEquals("https://m2.example/", url)
    }

    @Test
    fun unknownLastMirrorFallsBackToStart() {
        val url = manager(last = "https://evil.example").initialUrl()
        assertEquals("https://main.example/", url)
    }

    @Test
    fun candidatesKeepOrderAndDeduplicate() {
        val origins = manager(last = "https://m1.example").candidates()
        assertEquals(
            listOf(
                "https://main.example",
                "https://m1.example",
                "https://m2.example",
                "https://m3.example",
            ),
            origins,
        )
    }

    @Test
    fun autoSwitchTriesAtMostTwoMirrors() {
        val manager = manager()
        manager.beginStartup()
        manager.initialUrl()

        val first = manager.autoSwitch("https://main.example/", loggedIn = false)
        assertEquals("https://m1.example/", first)

        val second = manager.autoSwitch("https://m1.example/", loggedIn = false)
        assertEquals("https://m2.example/", second)

        val third = manager.autoSwitch("https://m2.example/", loggedIn = false)
        assertNull(third)
    }

    @Test
    fun autoSwitchIsDisabledInAskMode() {
        val manager = manager(mode = SettingsStore.MIRROR_ASK)
        manager.beginStartup()
        manager.initialUrl()
        assertNull(manager.autoSwitch("https://main.example/", loggedIn = false))
    }

    @Test
    fun autoSwitchIsDisabledWhenLoggedIn() {
        val manager = manager()
        manager.beginStartup()
        manager.initialUrl()
        assertNull(manager.autoSwitch("https://main.example/", loggedIn = true))
    }

    @Test
    fun autoSwitchDoesNotRunAfterSuccessfulStart() {
        val manager = manager()
        manager.beginStartup()
        manager.initialUrl()
        manager.onSuccess("https://main.example/")
        assertNull(manager.autoSwitch("https://main.example/", loggedIn = false))
    }

    @Test
    fun remapKeepsPathAndQuery() {
        val manager = manager()
        val url = manager.remap(
            "https://main.example/films/x.html?q=1",
            "https://m1.example",
        )
        assertEquals("https://m1.example/films/x.html?q=1", url)
    }

    @Test
    fun successRemembersOriginWithoutTrailingSlash() {
        val manager = manager()
        manager.beginStartup()
        manager.onSuccess("https://m2.example/films/x.html")
        assertEquals(listOf("https://m2.example"), saved)
        assertTrue(!manager.startupPending)
    }

    @Test
    fun joinBuildsRootUrl() {
        assertEquals("https://m1.example/", manager().join("https://m1.example", "/"))
    }
}
