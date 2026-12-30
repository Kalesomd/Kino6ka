package io.github.kalesomd.hdrezka

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.FrameLayout

@RunWith(AndroidJUnit4::class)
class Stage6RulesPackageInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun assetText(): String =
        context.assets.open("rules.json").bufferedReader().use { it.readText() }

    @Test
    fun bundledRulesStrictParsePinAndAdBlockMatrices() {
        val text = assetText()
        val bundled = Rules.parse(text, strict = true)
        assertEquals(RulesIntegrity.canonicalSha256(text), bundled.remoteRulesSha256)
        assertEquals(
            "https://raw.githubusercontent.com/Kalesomd/Kino6ka/main/android/app/src/main/assets/rules-package.json",
            bundled.remoteRulesUrl,
        )
        assertEquals(5, bundled.allowedHosts.size)
        assertTrue(bundled.adBlock.hideSelectors.contains("#b-post__prem_holder"))
        assertTrue(
            bundled.adBlock.blockUrlPatterns.any {
                it.containsMatchIn("https://get2.fun/point/?method=video_link2&xl=abc")
            },
        )

        val blocker = AdBlocker(bundled.adBlock)
        fun blocked(url: String): Boolean = blocker.isBlocked(android.net.Uri.parse(url))
        // Подтверждённые live рекламные запросы/хосты и ротация через URL-шаблон.
        assertTrue(blocked("https://franecki.net/js/lib.js?gfp=abc"))
        assertTrue(blocked("https://franeski.net/js/lib.js?gfp=abc&no_dmp=1"))
        assertTrue(blocked("https://ad2the.net/js/lib.js?gfp=abc&no_dmp=1"))
        assertTrue(
            blocked(
                "https://franecki.net/assets/vendor/49ae0420d7a42849fd13a5e3ae4fc009.xml?v=3.0",
            ),
        )
        assertTrue(blocked("https://getter.fun/"))
        assertTrue(blocked("https://an.dittolytics.com/api"))
        assertTrue(blocked("https://hdrezka-home.tv/j/andt.js"))
        assertTrue(blocked("https://random.example/x?auid=1"))
        assertTrue(blocked("https://random.example/x?adwuid=1"))
        assertTrue(blocked("https://random.example/x?dmpguid=1"))
        assertTrue(blocked("https://random.example/assets/pack/x.js"))
        assertTrue(blocked("https://get2.fun/point/?method=video_link2&xl=abc"))

        // Необходимые запросы похожих форм проходят.
        assertFalse(blocked("https://hdrezka-home.tv/"))
        assertFalse(blocked("https://hdrezka-home.tv/films/fiction/981-matrica-1999-latest.html"))
        assertFalse(blocked("https://hdrezka-home.tv/login/"))
        assertFalse(blocked("https://hdrezka-home.tv/registration/"))
        assertFalse(blocked("https://hdrezka-home.tv/templates/hdrezka/js/playerjs63.js?v=1"))
        assertFalse(blocked("https://hdrezka-home.tv/templates/hdrezka/js/ads.js"))
        assertFalse(blocked("https://static.hdrezka.ac/i/2026/12/29/poster.jpg"))
        assertFalse(blocked("https://stream.voidboost.one/abc/hls/manifest.m3u8"))
        assertFalse(blocked("https://notfranecki.net/x.js"))
        assertFalse(blocked("https://cdn.example/js/lib.js?v=2"))
        assertFalse(blocked("https://cdn.example/assets/packages/x.js"))
        assertFalse(blocked("https://hdrezka-home.tv/j/andt.js.map"))
        assertFalse(blocked("https://get2.fun/other?method=video_link2"))
        assertFalse(blocked("https://get2.fun/point/?method=video_link"))
    }

    @Test
    fun webViewConfiguratorBlocksAdSubresourceButKeepsMainAndRequiredResources() {
        val rules = Rules.parse(assetText(), strict = true)
        val blocker = AdBlocker(rules.adBlock)
        val out = HashMap<String, Boolean>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val web = WebView(context)
            val container = FrameLayout(context)
            try {
                WebViewConfigurator(web, container, rules, blocker).configure()
                val client = web.webViewClient
                fun request(url: String, main: Boolean) = object : WebResourceRequest {
                    override fun getUrl(): Uri = Uri.parse(url)
                    override fun isForMainFrame(): Boolean = main
                    override fun isRedirect(): Boolean = false
                    override fun hasGesture(): Boolean = false
                    override fun getMethod(): String = "GET"
                    override fun getRequestHeaders(): MutableMap<String, String> = HashMap()
                }
                val adUrl = "https://ad2the.net/js/lib.js?gfp=abc&no_dmp=1"
                out["ad"] = client.shouldInterceptRequest(web, request(adUrl, false)) != null
                out["main"] = client.shouldInterceptRequest(web, request(adUrl, true)) != null
                out["poster"] = client.shouldInterceptRequest(
                    web,
                    request("https://static.hdrezka.ac/i/2026/12/29/poster.jpg", false),
                ) != null
                out["video"] = client.shouldInterceptRequest(
                    web,
                    request("https://stream.voidboost.one/abc/hls/manifest.m3u8", false),
                ) != null
                out["login"] = client.shouldInterceptRequest(
                    web,
                    request("https://hdrezka-home.tv/login/", true),
                ) != null
            } finally {
                web.destroy()
            }
        }
        assertEquals(true, out["ad"])
        assertEquals(false, out["main"])
        assertEquals(false, out["poster"])
        assertEquals(false, out["video"])
        assertEquals(false, out["login"])
    }

    @Test
    fun verifierAcceptsValidSignedPackageAndAppliesMutableRules() {
        val bundled = Rules.parse(assetText(), strict = true)
        val key = Stage6RulesTestSupport.newKeyPair()
        val modified = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            val ad = obj.getJSONObject("adBlock")
            val arr = ad.getJSONArray("hideSelectors")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("#stage6-test-marker")
            ad.put("hideSelectors", JSONArray(list))
        }
        val text = Stage6RulesTestSupport.packageText(modified, 2L, key)
        val verifier = RulesPackageVerifier(key.publicHex)
        val result = verifier.verify(text, bundled)
        assertTrue(result.toString(), result is RulesVerifyResult.Ok)
        val pkg = (result as RulesVerifyResult.Ok).packageData
        assertEquals(2L, pkg.packageVersion)
        assertEquals(modified, pkg.rulesText)
        assertEquals(RulesPackageCrypto.sha256Hex(modified.toByteArray()), pkg.rulesSha256)
        assertTrue(pkg.rules.adBlock.hideSelectors.contains("#stage6-test-marker"))
        assertEquals(bundled.allowedHosts, pkg.rules.allowedHosts)

        // Production public key не принимает тестовую подпись.
        val prod = RulesPackageVerifier().verify(text, bundled)
        assertTrue(prod is RulesVerifyResult.Error)
        assertEquals("bad_signature_or_hash", (prod as RulesVerifyResult.Error).reason)
    }

    @Test
    fun verifierRejectsTamperedSignatureHashVersionAndStructure() {
        val bundled = Rules.parse(assetText(), strict = true)
        val key = Stage6RulesTestSupport.newKeyPair()
        val modified = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            obj.getJSONObject("adBlock").put("player", JSONObject().put("strategy", "skip"))
        }
        val verifier = RulesPackageVerifier(key.publicHex)
        fun reason(pkg: String): String {
            val r = verifier.verify(pkg, bundled)
            assertTrue("expected error but got $r", r is RulesVerifyResult.Error)
            return (r as RulesVerifyResult.Error).reason
        }

        assertEquals(
            "bad_signature_or_hash",
            reason(
                Stage6RulesTestSupport.packageText(
                    modified, 2L, key, signedVersion = 1L,
                ),
            ),
        )
        assertEquals(
            "bad_signature_or_hash",
            reason(
                Stage6RulesTestSupport.packageText(
                    modified, 2L, key,
                    signedRulesBytes = modified.toByteArray(Charsets.UTF_8) + byteArrayOf(' '.code.toByte()),
                ),
            ),
        )
        assertEquals(
            "bad_signature_or_hash",
            reason(
                Stage6RulesTestSupport.packageText(
                    modified, 2L, key, shaOverride = "0".repeat(64),
                ),
            ),
        )
        assertEquals(
            "bad_signature_or_hash",
            reason(
                Stage6RulesTestSupport.packageText(
                    modified, 2L, key, signatureOverride = "00".repeat(256),
                ),
            ),
        )
        assertEquals("bad_package_json", reason("not json"))
        val valid = Stage6RulesTestSupport.packageText(modified, 2L, key)
        assertEquals(
            "unknown_package_field",
            reason(JSONObject(valid).put("extra", 1).toString()),
        )
        assertEquals(
            "bad_format",
            reason(JSONObject(valid).put("format", "other").toString()),
        )
        assertEquals(
            "bad_format_version",
            reason(JSONObject(valid).put("formatVersion", 2).toString()),
        )
        assertEquals(
            "bad_version",
            reason(JSONObject(valid).put("packageVersion", 0).toString()),
        )
        assertEquals(
            "bad_rules_hex",
            reason(JSONObject(valid).put("rulesHex", "zz").toString()),
        )

        // Неподдерживаемая схема signed-пакета отклоняется до сохранения.
        val schema2 = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            obj.put("schemaVersion", 2)
        }
        assertEquals(
            "unsupported_schema",
            reason(Stage6RulesTestSupport.packageText(schema2, 2L, key)),
        )
        // Повреждённый JSON самих правил (hex валиден, подпись валидна).
        val brokenRules = "{not-json"
        assertEquals(
            "bad_rules_json",
            reason(Stage6RulesTestSupport.packageText(brokenRules, 2L, key)),
        )
        // Некорректный regex страницы/рекламы отклоняется строгим разбором.
        val badRegex = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            obj.getJSONObject("pages").getJSONObject("home").put("match", "[")
        }
        assertEquals(
            "bad_page_regex",
            reason(Stage6RulesTestSupport.packageText(badRegex, 2L, key)),
        )
        val badAdRegex = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            val ad = obj.getJSONObject("adBlock")
            val arr = ad.getJSONArray("blockUrlPatterns")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("[")
            ad.put("blockUrlPatterns", JSONArray(list))
        }
        assertEquals(
            "bad_adblock_regex",
            reason(Stage6RulesTestSupport.packageText(badAdRegex, 2L, key)),
        )
    }

    @Test
    fun verifierRejectsCriticalFieldChangesAndMissingSelfPin() {
        val bundled = Rules.parse(assetText(), strict = true)
        val key = Stage6RulesTestSupport.newKeyPair()
        val verifier = RulesPackageVerifier(key.publicHex)

        fun reasonFor(rulesText: String): String {
            val pkg = Stage6RulesTestSupport.packageText(rulesText, 2L, key)
            val r = verifier.verify(pkg, bundled)
            assertTrue("expected error but got $r", r is RulesVerifyResult.Error)
            return (r as RulesVerifyResult.Error).reason
        }

        val evilHosts = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            val arr = obj.getJSONArray("allowedHosts")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("evil.example")
            obj.put("allowedHosts", JSONArray(list))
        }
        assertEquals("critical_field:allowedHosts", reasonFor(evilHosts))

        val evilMirrors = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            val arr = obj.getJSONArray("mirrors")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("https://evil.example/")
            obj.put("mirrors", JSONArray(list))
        }
        assertEquals("critical_field:mirrors", reasonFor(evilMirrors))

        val evilStart = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            obj.put("startUrl", "https://evil.example/")
        }
        assertEquals("critical_field:startUrl", reasonFor(evilStart))

        val evilRemote = Stage6RulesTestSupport.modifiedRulesText(assetText()) { obj ->
            obj.getJSONObject("remoteRules").put("url", "https://evil.example/rules-package.json")
        }
        assertEquals("critical_field:remoteRules.url", reasonFor(evilRemote))

        val noPinUpdate = Stage6RulesTestSupport.modifiedRulesText(assetText(), selfPin = false) { obj ->
            val ad = obj.getJSONObject("adBlock")
            val arr = ad.getJSONArray("hideSelectors")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("#stage6-marker-without-pin")
            ad.put("hideSelectors", JSONArray(list))
        }
        assertEquals("pin_mismatch", reasonFor(noPinUpdate))
    }
}
