package io.github.kalesomd.hdrezka

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RulesTransportTest {

    private val transport = UrlConnectionRulesTransport()

    @Test
    fun transportRejectsPlainHttpBadUrlAndUserInfo() {
        assertThrows(IOException::class.java) {
            transport.execute(RulesHttpRequest("http://rules.example/p.json", 1000, 1000, 1024))
        }
        assertThrows(IOException::class.java) {
            transport.execute(RulesHttpRequest("https://user:pass@rules.example/p.json", 1000, 1000, 1024))
        }
        assertThrows(IOException::class.java) {
            transport.execute(RulesHttpRequest("not-a-url", 1000, 1000, 1024))
        }
    }
}
