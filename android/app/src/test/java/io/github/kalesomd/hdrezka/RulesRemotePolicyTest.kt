package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulesRemotePolicyTest {

    private val bundled = RulesRemotePolicy.Critical(
        startUrl = "https://hdrezka-home.tv/",
        mirrors = listOf("https://hdrezka.ag/", "https://hdrezka.fi/"),
        allowedHosts = listOf("hdrezka-home.tv", "hdrezka.ag", "hdrezka.fi"),
        remoteRulesUrl = "https://raw.githubusercontent.com/Kalesomd/Kino6ka/main/android/app/src/main/assets/rules-package.json",
    )

    @Test
    fun mutableSectionsDoNotRequireCriticalEquality() {
        assertNull(RulesRemotePolicy.validateCritical(bundled, bundled.copy()))
    }

    @Test
    fun criticalNavigationAndSourceChangesAreRejected() {
        assertEquals(
            "startUrl",
            RulesRemotePolicy.validateCritical(bundled, bundled.copy(startUrl = "https://evil.example/")),
        )
        assertEquals(
            "mirrors",
            RulesRemotePolicy.validateCritical(
                bundled,
                bundled.copy(mirrors = bundled.mirrors + "https://evil.example/"),
            ),
        )
        assertEquals(
            "allowedHosts",
            RulesRemotePolicy.validateCritical(
                bundled,
                bundled.copy(allowedHosts = bundled.allowedHosts + "evil.example"),
            ),
        )
        assertEquals(
            "allowedHosts",
            RulesRemotePolicy.validateCritical(
                bundled,
                bundled.copy(allowedHosts = bundled.allowedHosts - "hdrezka.fi"),
            ),
        )
        assertEquals(
            "remoteRules.url",
            RulesRemotePolicy.validateCritical(
                bundled,
                bundled.copy(remoteRulesUrl = "https://evil.example/rules-package.json"),
            ),
        )
    }
}
