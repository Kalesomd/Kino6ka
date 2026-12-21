package io.github.kalesomd.hdrezka

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationGuardTest {

    private val guard = NavigationGuard(listOf("hdrezka-home.tv", "hdrezka.ag"))

    @Test
    fun allowsExactHosts() {
        assertTrue(guard.isAllowed("https://hdrezka-home.tv/films/x.html"))
        assertTrue(guard.isAllowed("https://HDREZKA.AG/search/?q=test"))
    }

    @Test
    fun blocksSubdomains() {
        assertFalse(guard.isAllowed("https://evil.hdrezka-home.tv/"))
        assertFalse(guard.isAllowed("https://www.hdrezka.ag/"))
    }

    @Test
    fun blocksLookalikeHosts() {
        assertFalse(guard.isAllowed("https://not-hdrezka-home.tv/"))
        assertFalse(guard.isAllowed("https://hdrezka-home.tv.evil.example/"))
    }

    @Test
    fun blocksNonHttpAndCredentials() {
        assertFalse(guard.isAllowed("javascript:alert(1)"))
        assertFalse(guard.isAllowed("file:///etc/hosts"))
        assertFalse(guard.isAllowed("https://user@hdrezka-home.tv/"))
        assertFalse(guard.isAllowed("not a url"))
    }
}
