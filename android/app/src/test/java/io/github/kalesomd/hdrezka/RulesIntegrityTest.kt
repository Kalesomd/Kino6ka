package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File

class RulesIntegrityTest {

    private fun bundledRules(): String =
        File("src/main/assets/rules.json").readText(Charsets.UTF_8)

    @Test
    fun bundledRulesShaMatchesCanonicalPin() {
        val text = bundledRules()
        val pin = Regex("\"sha256\"\\s*:\\s*\"([0-9a-f]{64})\"")
            .find(text)
            ?.groupValues
            ?.get(1)
        assertEquals(pin, RulesIntegrity.canonicalSha256(text))
    }

    @Test
    fun changingContentBreaksPin() {
        val text = bundledRules()
        val pin = RulesIntegrity.canonicalSha256(text)
        val changed = text.replace("\"hdrezka-home.tv\"", "\"evil.example\"")
        assertNotEquals(pin, RulesIntegrity.canonicalSha256(changed))
    }

    @Test
    fun changingShaFieldAloneDoesNotChangeCanonicalHash() {
        val text = bundledRules()
        val empty = text.replace(
            Regex("\"sha256\"\\s*:\\s*\"[0-9a-f]+\""),
            "\"sha256\": \"\"",
        )
        assertEquals(RulesIntegrity.canonicalSha256(text), RulesIntegrity.canonicalSha256(empty))
    }
}
