package io.github.kalesomd.hdrezka

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Проверка рабочего ключа подписи на финальной сборке:
 * используется обычный RulesPackageVerifier()/RemoteRules с встроенным
 * публичным ключом RulesTrust (без подмены тестовым ключом).
 * В androidTest assets лежат только подписанные пакеты (без закрытого ключа).
 */
@RunWith(AndroidJUnit4::class)
class Stage6WorkingKeyInstrumentedTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val testContext = instrumentation.context
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences
    private lateinit var bundled: Rules
    private var now = 1_820_000_000_000L

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "stage6_working_key_test").apply {
            deleteRecursively()
            mkdirs()
        }
        prefs = context.getSharedPreferences("remote_rules", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        bundled = Rules.load(context)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
        prefs.edit().clear().commit()
    }

    private fun fixture(name: String): String =
        testContext.assets.open(name).bufferedReader().use { it.readText() }

    private fun localTransport(packageText: String): RulesTransport = object : RulesTransport {
        override fun execute(request: RulesHttpRequest): RulesHttpResponse =
            RulesHttpResponse(200, body = packageText.toByteArray(Charsets.UTF_8))
    }

    private fun newRemote(transport: RulesTransport): RemoteRules = RemoteRules(
        context = context,
        transport = transport,
        // verifier по умолчанию: RulesPackageVerifier() с RulesTrust.REMOTE_PUBLIC_KEY_HEX
        clock = { now },
        runner = { it.run() },
        storageDir = dir,
    )

    private fun fetch(remote: RemoteRules): RulesFetchResult {
        var out: RulesFetchResult? = null
        remote.fetchAsync(bundled) { out = it }
        assertNotNull(out)
        return out!!
    }

    @Test
    fun workingKeyPackageIsAcceptedVerifiedAndAppliedOnRestart() {
        val pkgText = fixture("stage6_working_package_v2.json")
        val pkgBytes = pkgText.toByteArray(Charsets.UTF_8)
        assertEquals(
            "34dafc90a29fabcb19a8f19cb2eb44b718e2c133cea80b675c2268f580c7afc1",
            RulesPackageCrypto.sha256Hex(pkgBytes),
        )
        assertEquals(
            "97863c8e4d394c86d6874da4471891dd3404098682f1f652aca694a860f249d9",
            JSONObject(pkgText).getString("rulesSha256"),
        )
        val verified = RulesPackageVerifier().verify(pkgText, bundled)
        assertTrue(verified.toString(), verified is RulesVerifyResult.Ok)
        val pkg = (verified as RulesVerifyResult.Ok).packageData
        assertEquals(2L, pkg.packageVersion)
        assertTrue(pkg.rules.adBlock.hideSelectors.contains("#working-key-marker"))
        assertEquals(bundled.allowedHosts, pkg.rules.allowedHosts)

        // Обычный RemoteRules с публичным ключом из APK (без подмены).
        val remote = newRemote(localTransport(pkgText))
        assertNull(remote.loadCached(bundled))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remote))
        assertEquals(2L, prefs.getLong("installed_version", 0L))

        // «Перезапуск»: новое правило применяется после повторного чтения кэша.
        val afterRestart = newRemote(localTransport(pkgText))
        val applied = afterRestart.loadCached(bundled)
        assertNotNull(applied)
        assertTrue(applied!!.adBlock.hideSelectors.contains("#working-key-marker"))
        assertFalse(bundled.adBlock.hideSelectors.contains("#working-key-marker"))
        assertEquals(2L, afterRestart.cachedVersion())
    }

    @Test
    fun workingKeyCriticalAndTamperedPackagesAreRejectedAndCachePreserved() {
        val pkgText = fixture("stage6_working_package_v2.json")
        val remote = newRemote(localTransport(pkgText))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remote))
        val v2Applied = newRemote(localTransport(pkgText))
        assertTrue(v2Applied.loadCached(bundled)!!.adBlock.hideSelectors.contains("#working-key-marker"))

        // Подписанный рабочим ключом пакет с изменением критического поля
        // (allowedHosts += evil.example) должен быть отклонён политикой.
        now += 12 * 60 * 60 * 1000L
        val criticalText = fixture("stage6_working_critical_v3.json")
        val criticalVerify = RulesPackageVerifier().verify(criticalText, bundled)
        assertTrue(criticalVerify is RulesVerifyResult.Error)
        assertEquals("critical_field:allowedHosts", (criticalVerify as RulesVerifyResult.Error).reason)
        val criticalRemote = newRemote(localTransport(criticalText))
        criticalRemote.loadCached(bundled)
        assertEquals(RulesFetchResult.Failed("critical_field:allowedHosts"), fetch(criticalRemote))
        assertTrue(newRemote(localTransport(pkgText)).loadCached(bundled)!!
            .adBlock.hideSelectors.contains("#working-key-marker"))
        assertEquals(2L, prefs.getLong("installed_version", 0L))

        // Подмена байта правил после подписи.
        val tamperedByte = JSONObject(pkgText).apply {
            val hex = getString("rulesHex")
            val first = if (hex[0] == '0') '1' else '0'
            put("rulesHex", first + hex.substring(1))
        }.toString()
        val badByte = RulesPackageVerifier().verify(tamperedByte, bundled)
        assertTrue(badByte is RulesVerifyResult.Error)
        assertEquals("bad_signature_or_hash", (badByte as RulesVerifyResult.Error).reason)
        val tamperedByteRemote = newRemote(localTransport(tamperedByte))
        tamperedByteRemote.loadCached(bundled)
        assertEquals(RulesFetchResult.Failed("bad_signature_or_hash"), fetch(tamperedByteRemote))

        // Подмена версии пакета после подписи (2 → 3).
        val tamperedVersion = JSONObject(pkgText).put("packageVersion", 3).toString()
        val badVersion = RulesPackageVerifier().verify(tamperedVersion, bundled)
        assertTrue(badVersion is RulesVerifyResult.Error)
        assertEquals("bad_signature_or_hash", (badVersion as RulesVerifyResult.Error).reason)
        val tamperedRemote = newRemote(localTransport(tamperedVersion))
        tamperedRemote.loadCached(bundled)
        assertEquals(RulesFetchResult.Failed("bad_signature_or_hash"), fetch(tamperedRemote))
        assertTrue(newRemote(localTransport(pkgText)).loadCached(bundled)!!
            .adBlock.hideSelectors.contains("#working-key-marker"))
    }
}
