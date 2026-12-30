package io.github.kalesomd.hdrezka

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

@RunWith(AndroidJUnit4::class)
class Stage6RemoteRulesInstrumentedTest {

    private lateinit var context: Context
    private lateinit var server: Stage6RulesTestSupport.MiniRulesServer
    private lateinit var dir: File
    private lateinit var prefs: SharedPreferences
    private lateinit var key: Stage6RulesTestSupport.TestKeyPair
    private lateinit var baseRulesText: String
    private lateinit var bundled: Rules
    private var now = 1_800_000_000_000L

    private val sourceUrl = "https://rules.example/rules-package.json"
    private val packagePath = "/rules-package.json"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        server = Stage6RulesTestSupport.MiniRulesServer().also { it.start() }
        dir = File(context.cacheDir, "stage6_rules_test").apply {
            deleteRecursively()
            mkdirs()
        }
        prefs = context.getSharedPreferences("remote_rules", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        key = Stage6RulesTestSupport.newKeyPair()
        baseRulesText = context.assets.open("rules.json").bufferedReader().use { it.readText() }
        bundled = Rules.parse(baseRulesText, strict = true).withRemoteRulesSource(sourceUrl)
    }

    @After
    fun tearDown() {
        server.stop()
        dir.deleteRecursively()
        prefs.edit().clear().commit()
    }

    private fun rulesText(
        marker: String,
        mutate: (org.json.JSONObject) -> Unit = {},
    ): String = Stage6RulesTestSupport.modifiedRulesText(baseRulesText) { obj ->
        obj.getJSONObject("remoteRules").put("url", sourceUrl)
        val ad = obj.getJSONObject("adBlock")
        val arr = ad.getJSONArray("hideSelectors")
        val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
        list.add(marker)
        ad.put("hideSelectors", JSONArray(list))
        mutate(obj)
    }

    private fun bundledFor(marker: String): Rules {
        val text = Stage6RulesTestSupport.modifiedRulesText(baseRulesText) { obj ->
            obj.getJSONObject("remoteRules").put("url", sourceUrl)
            val ad = obj.getJSONObject("adBlock")
            val arr = ad.getJSONArray("hideSelectors")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add(marker)
            ad.put("hideSelectors", JSONArray(list))
        }
        return Rules.parse(text, strict = true).withRemoteRulesSource(sourceUrl)
    }

    private fun setPackage(
        path: String = packagePath,
        rulesText: String,
        version: Long,
        signedVersion: Long = version,
        signedRulesText: String? = null,
    ) {
        val bytes = rulesText.toByteArray(Charsets.UTF_8)
        val signedBytes = (signedRulesText ?: rulesText).toByteArray(Charsets.UTF_8)
        val pkg = Stage6RulesTestSupport.packageText(
            rulesText = rulesText,
            version = version,
            key = key,
            signedVersion = signedVersion,
            signedRulesBytes = if (signedRulesText == null) bytes else signedBytes,
        )
        server.set(path, Stage6RulesTestSupport.ServerResponse(200, pkg.toByteArray(Charsets.UTF_8)))
    }

    private fun newRemote(
        transport: RulesTransport = Stage6RulesTestSupport.SocketRulesTransport(server.port),
        storageDir: File = dir,
        bundledVersion: Long = RulesTrust.BUNDLED_RULES_VERSION,
        commitEditor: ((SharedPreferences.Editor) -> Boolean)? = null,
        deleteTargetFile: ((File) -> Boolean)? = null,
    ): RemoteRules = RemoteRules(
        context = context,
        transport = transport,
        verifier = RulesPackageVerifier(key.publicHex),
        clock = { now },
        runner = { it.run() },
        storageDir = storageDir,
        bundledRulesVersion = bundledVersion,
        commitEditor = commitEditor ?: { it.commit() },
        deleteTargetFile = deleteTargetFile ?: { it.delete() },
    )

    private fun fetch(remote: RemoteRules, rules: Rules = bundled): RulesFetchResult {
        var out: RulesFetchResult? = null
        remote.fetchAsync(rules) { out = it }
        assertNotNull("fetch result callback", out)
        return out!!
    }

    private fun writePendingWithoutBackup(rulesText: String, version: Long): ByteArray {
        val pkgText = Stage6RulesTestSupport.packageText(rulesText, version, key)
        val pkgBytes = pkgText.toByteArray(Charsets.UTF_8)
        File(dir, "rules_remote.json").writeBytes(pkgBytes)
        prefs.edit()
            .putLong("pending_version", version)
            .putString("pending_package_sha256", RulesPackageCrypto.sha256Hex(pkgBytes))
            .putString("pending_rules_sha256", RulesPackageCrypto.sha256Hex(rulesText.toByteArray()))
            .commit()
        return pkgBytes
    }

    @Test
    fun successfulSignedUpdatePersistsAppliesOnRestartAndHonors12HourLimit() {
        setPackage(rulesText = rulesText("#stage6-marker-v2"), version = 2L)
        val remote0 = newRemote()
        assertNull(remote0.loadCached(bundled))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remote0))

        assertEquals(2L, prefs.getLong("installed_version", 0L))
        assertEquals(now, prefs.getLong("last_fetch", 0L))
        val cacheFile = File(dir, "rules_remote.json")
        assertTrue(cacheFile.exists())

        // «Перезапуск»: новый экземпляр читает и проверяет кэш заново.
        val remote1 = newRemote()
        val cached = remote1.loadCached(bundled)
        assertNotNull(cached)
        assertTrue(cached!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(bundled.allowedHosts, cached.allowedHosts)
        assertEquals(2L, remote1.cachedVersion())
        assertTrue(remote1.cachedAt() > 0L)

        // Не чаще раза в 12 часов: свежая версия не скачивается и не применяется.
        setPackage(rulesText = rulesText("#stage6-marker-v3"), version = 3L)
        val requestsBefore = server.requests.size
        assertEquals(RulesFetchResult.Skipped("throttled"), fetch(remote1))
        assertEquals(requestsBefore, server.requests.size)
        val remote2 = newRemote()
        assertTrue(remote2.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))

        // По истечении 12 часов обновление снова разрешено.
        now += 12 * 60 * 60 * 1000L
        assertEquals(RulesFetchResult.Updated(3L), fetch(remote1))
        val remote3 = newRemote()
        assertTrue(remote3.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
        assertEquals(3L, remote3.cachedVersion())
    }

    @Test
    fun sameHostRedirectIsFollowed() {
        setPackage(path = "/final.json", rulesText = rulesText("#stage6-marker-v2"), version = 2L)
        server.set(
            packagePath,
            Stage6RulesTestSupport.ServerResponse(
                302,
                headers = listOf("Location: /final.json"),
            ),
        )
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        assertTrue(server.requests.contains("/final.json"))
    }

    @Test
    fun crossHostRedirectIsBlockedBeforeEvilRequest() {
        server.set(
            packagePath,
            Stage6RulesTestSupport.ServerResponse(
                302,
                headers = listOf("Location: https://evil.example/rules-package.json"),
            ),
        )
        val transport = Stage6RulesTestSupport.SocketRulesTransport(server.port)
        val remote = newRemote(transport)
        assertEquals(RulesFetchResult.Failed("redirect_blocked"), fetch(remote))
        assertFalse(transport.requested.any { it.contains("evil.example") })
        assertFalse(File(dir, "rules_remote.json").exists())
    }

    @Test
    fun rollbackToOlderVersionAndSameVersionAreRejectedWhileKeepingCache() {
        setPackage(rulesText = rulesText("#stage6-marker-v3"), version = 3L)
        assertEquals(RulesFetchResult.Updated(3L), fetch(newRemote()))
        now += 12 * 60 * 60 * 1000L

        // Тот же пакет при целом кэше — не обновление, даже без loadCached.
        val freshWithIntactCache = newRemote()
        assertEquals(RulesFetchResult.Failed("not_newer"), fetch(freshWithIntactCache))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))

        // Более старая версия (2 < 3) отклоняется.
        setPackage(rulesText = rulesText("#stage6-marker-v2"), version = 2L)
        val remoteV3 = newRemote()
        assertTrue(remoteV3.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
        assertEquals(RulesFetchResult.Failed("rollback"), fetch(remoteV3))
        val afterRollback = newRemote()
        assertTrue(afterRollback.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))

        // Повторная та же версия при валидном кэше не перезаписывает.
        setPackage(rulesText = rulesText("#stage6-marker-v3b"), version = 3L)
        assertEquals(RulesFetchResult.Failed("not_newer"), fetch(remoteV3))
        val afterSame = newRemote()
        assertTrue(afterSame.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
    }

    @Test
    fun networkTimeoutHttpErrorTooLargeAndTooManyRedirectsKeepLastVerifiedCache() {
        setPackage(rulesText = rulesText("#stage6-marker-v2"), version = 2L)
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        val lastFetch = prefs.getLong("last_fetch", 0L)
        now += 12 * 60 * 60 * 1000L

        // HTTP 500 не обновляет last_fetch и не портит кэш.
        server.set(packagePath, Stage6RulesTestSupport.ServerResponse(500, "err".toByteArray()))
        val remote500 = newRemote()
        assertTrue(remote500.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(RulesFetchResult.Failed("http_500"), fetch(remote500))
        assertEquals(lastFetch, prefs.getLong("last_fetch", 0L))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))

        // Таймаут/ошибка сети.
        val timeoutTransport = object : RulesTransport {
            override fun execute(request: RulesHttpRequest): RulesHttpResponse {
                throw SocketTimeoutException("timeout")
            }
        }
        val remoteTimeout = newRemote(timeoutTransport)
        assertTrue(remoteTimeout.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(RulesFetchResult.Failed("network"), fetch(remoteTimeout))
        assertEquals(lastFetch, prefs.getLong("last_fetch", 0L))

        // Слишком большое тело.
        val big = ByteArray(RulesTrust.MAX_PACKAGE_BYTES + 10) { 'x'.code.toByte() }
        server.set(packagePath, Stage6RulesTestSupport.ServerResponse(200, big))
        val remoteBig = newRemote()
        assertTrue(remoteBig.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(RulesFetchResult.Failed("too_large"), fetch(remoteBig))
        assertTrue(remoteBig.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))

        // Слишком много редиректов.
        server.set(
            packagePath,
            Stage6RulesTestSupport.ServerResponse(
                302,
                headers = listOf("Location: https://rules.example/rules-package.json"),
            ),
        )
        val remoteLoop = newRemote()
        assertTrue(remoteLoop.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(RulesFetchResult.Failed("too_many_redirects"), fetch(remoteLoop))

        // Успешный повтор после ошибок на том же времени (last_fetch не сдвинут).
        setPackage(rulesText = rulesText("#stage6-marker-v3"), version = 3L)
        val remoteOk = newRemote()
        remoteOk.loadCached(bundled)
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteOk))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
    }

    @Test
    fun invalidPackagesAreRejectedBeforeSaveOrApply() {
        val cases = ArrayList<Pair<String, String>>()
        // 1) неверная подпись (версия в подписи не совпадает с version пакета).
        val goodV2 = rulesText("#stage6-marker-v2")
        cases.add("bad_signature_or_hash" to Stage6RulesTestSupport.packageText(
            goodV2, 2L, key, signedVersion = 1L,
        ))
        // 2) неподдерживаемая схема.
        val schema2 = rulesText("#stage6-marker-schema2") { obj -> obj.put("schemaVersion", 2) }
        cases.add("unsupported_schema" to Stage6RulesTestSupport.packageText(schema2, 2L, key))
        // 3) повреждённый JSON правил.
        cases.add("bad_rules_json" to Stage6RulesTestSupport.packageText("{broken", 2L, key))
        // 4) запрещённое изменение allowedHosts.
        val evilHosts = rulesText("#stage6-marker-evil") { obj ->
            val arr = obj.getJSONArray("allowedHosts")
            val list = (0 until arr.length()).map { arr.getString(it) }.toMutableList()
            list.add("evil.example")
            obj.put("allowedHosts", JSONArray(list))
        }
        cases.add("critical_field:allowedHosts" to Stage6RulesTestSupport.packageText(evilHosts, 2L, key))
        // 5) неверный формат пакета.
        cases.add("bad_format" to org.json.JSONObject(
            Stage6RulesTestSupport.packageText(goodV2, 2L, key),
        ).put("format", "bad").toString())

        for ((expected, packageText) in cases) {
            server.set(packagePath, Stage6RulesTestSupport.ServerResponse(200, packageText.toByteArray()))
            val remote = newRemote()
            assertNull(remote.loadCached(bundled))
            assertEquals(expected, (fetch(remote) as RulesFetchResult.Failed).reason)
            assertFalse("cache must not be saved for $expected", File(dir, "rules_remote.json").exists())
            assertEquals(0L, prefs.getLong("installed_version", 0L))
            assertEquals(0L, prefs.getLong("last_fetch", 0L))
        }
    }

    @Test
    fun writeFailureIncompleteTempAndCorruptCacheRecoverWithoutLosingLastCopy() {
        // Ставим проверенную v2.
        setPackage(rulesText = rulesText("#stage6-marker-v2"), version = 2L)
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))

        // Сбой записи: путь временного файла занят каталогом, старая копия цела.
        val tempPath = File(dir, "rules_remote.json.tmp")
        assertTrue(tempPath.mkdirs())
        now += 12 * 60 * 60 * 1000L
        setPackage(rulesText = rulesText("#stage6-marker-v3"), version = 3L)
        val remoteFailWrite = newRemote()
        assertTrue(remoteFailWrite.loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertEquals(RulesFetchResult.Failed("write_failed"), fetch(remoteFailWrite))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v2"))
        assertTrue(tempPath.delete())
        // После освобождения пути запись проходит (last_fetch не сдвинулся при сбое).
        val remoteRecover = newRemote()
        remoteRecover.loadCached(bundled)
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteRecover))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))

        // Незавершённая временная запись не мешает загрузке основной копии.
        tempPath.writeText("{partial")
        val remotePartial = newRemote()
        val cachedPartial = remotePartial.loadCached(bundled)
        assertNotNull(cachedPartial)
        assertTrue(cachedPartial!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
        assertFalse(tempPath.exists())

        // Повреждённый основной кэш: откат на встроенные, next launch перекачивает ту же v3.
        File(dir, "rules_remote.json").writeText("{corrupted-cache")
        val remoteCorrupt = newRemote()
        assertNull(remoteCorrupt.loadCached(bundled))
        setPackage(rulesText = rulesText("#stage6-marker-v3"), version = 3L)
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteCorrupt))
        val recovered = newRemote().loadCached(bundled)
        assertNotNull(recovered)
        assertTrue(recovered!!.adBlock.hideSelectors.contains("#stage6-marker-v3"))
    }

    @Test
    fun bundledVersionFloorRejectsOldCacheAndServerRollbackThenAcceptsNewer() {
        // APK A: встроенная версия 1, принят удалённый пакет v2.
        val bundledV1 = bundledFor("#builtin-v1")
        setPackage(rulesText = rulesText("#remote-v2"), version = 2L)
        val remoteA = newRemote(bundledVersion = 1L)
        assertNull(remoteA.loadCached(bundledV1))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remoteA, bundledV1))
        val selectedA = newRemote(bundledVersion = 1L).loadCached(bundledV1) ?: bundledV1
        assertTrue(selectedA.adBlock.hideSelectors.contains("#remote-v2"))
        assertFalse(selectedA.adBlock.hideSelectors.contains("#builtin-v1"))

        // APK B: встроенная версия 3, в данных остался подписанный кэш v2.
        val bundledV3 = bundledFor("#builtin-v3")
        val remoteB = newRemote(bundledVersion = 3L)
        assertNull(remoteB.loadCached(bundledV3))
        val selectedB = remoteB.loadCached(bundledV3) ?: bundledV3
        assertTrue(selectedB.adBlock.hideSelectors.contains("#builtin-v3"))
        assertFalse(selectedB.adBlock.hideSelectors.contains("#remote-v2"))

        // Сервер снова предлагает v2 → отказ без изменения файла/prefs.
        val fileBefore = File(dir, "rules_remote.json").readBytes()
        val installedBefore = prefs.getLong("installed_version", 0L)
        val pkgHashBefore = prefs.getString("installed_package_sha256", null)
        now += 12 * 60 * 60 * 1000L
        assertEquals(RulesFetchResult.Failed("rollback_bundled"), fetch(remoteB, bundledV3))
        assertTrue(File(dir, "rules_remote.json").readBytes().contentEquals(fileBefore))
        assertEquals(installedBefore, prefs.getLong("installed_version", 0L))
        assertEquals(pkgHashBefore, prefs.getString("installed_package_sha256", null))
        assertNull(newRemote(bundledVersion = 3L).loadCached(bundledV3))

        // Версия, равная встроенной, тоже не перекрывает встроенные правила.
        setPackage(rulesText = rulesText("#remote-v3"), version = 3L)
        assertEquals(RulesFetchResult.Failed("not_newer_bundled"), fetch(remoteB, bundledV3))
        assertNull(newRemote(bundledVersion = 3L).loadCached(bundledV3))

        // Сервер предлагает подписанный v4 → принят и применяется при следующем запуске.
        setPackage(rulesText = rulesText("#remote-v4"), version = 4L)
        assertEquals(RulesFetchResult.Updated(4L), fetch(remoteB, bundledV3))
        val selectedBAfter = newRemote(bundledVersion = 3L).loadCached(bundledV3) ?: bundledV3
        assertTrue(selectedBAfter.adBlock.hideSelectors.contains("#remote-v4"))
        assertFalse(selectedBAfter.adBlock.hideSelectors.contains("#builtin-v3"))
        assertEquals(4L, prefs.getLong("installed_version", 0L))
        val remoteBReloaded = newRemote(bundledVersion = 3L)
        assertNotNull(remoteBReloaded.loadCached(bundledV3))
        assertEquals(4L, remoteBReloaded.cachedVersion())
    }

    @Test
    fun corruptCacheSameVersionRestoresOnlyWithMatchingAcceptedHashes() {
        setPackage(rulesText = rulesText("#remote-v2"), version = 2L)
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        val v2Bytes = File(dir, "rules_remote.json").readBytes()
        val storedPackageHash = prefs.getString("installed_package_sha256", null)
        val storedRulesHash = prefs.getString("installed_rules_sha256", null)
        assertNotNull(storedPackageHash)
        assertNotNull(storedRulesHash)

        // Отсутствующий кэш + повтор того же пакета v2 (те же байты) → восстановление.
        assertTrue(File(dir, "rules_remote.json").delete())
        now += 12 * 60 * 60 * 1000L
        val remoteMissing = newRemote()
        assertNull(remoteMissing.loadCached(bundled))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remoteMissing))
        assertTrue(File(dir, "rules_remote.json").readBytes().contentEquals(v2Bytes))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#remote-v2"))

        // Повреждённый кэш + повтор того же пакета v2 (те же байты) → восстановление.
        File(dir, "rules_remote.json").writeText("{corrupted")
        now += 12 * 60 * 60 * 1000L
        val remoteCorrupt = newRemote()
        assertNull(remoteCorrupt.loadCached(bundled))
        assertEquals(RulesFetchResult.Updated(2L), fetch(remoteCorrupt))
        assertTrue(File(dir, "rules_remote.json").readBytes().contentEquals(v2Bytes))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#remote-v2"))

        // Повреждённый кэш + другое подписанное содержимое под той же v2 → отказ.
        File(dir, "rules_remote.json").writeText("{corrupted2")
        now += 12 * 60 * 60 * 1000L
        setPackage(rulesText = rulesText("#remote-v2-other"), version = 2L)
        val remoteMismatch = newRemote()
        assertNull(remoteMismatch.loadCached(bundled))
        assertEquals(RulesFetchResult.Failed("same_version_mismatch"), fetch(remoteMismatch))
        assertEquals(storedPackageHash, prefs.getString("installed_package_sha256", null))
        assertEquals(storedRulesHash, prefs.getString("installed_rules_sha256", null))
        assertTrue(File(dir, "rules_remote.json").readText().contains("corrupted2"))
        assertFalse(File(dir, "rules_remote.json").readText().contains("remote-v2-other"))

        // Без сохранённых хешей same-version пакет не считается подтверждённым.
        File(dir, "rules_remote.json").writeText("{corrupted3")
        prefs.edit().remove("installed_package_sha256").remove("installed_rules_sha256").commit()
        setPackage(rulesText = rulesText("#remote-v2"), version = 2L)
        val remoteNoHash = newRemote()
        assertNull(remoteNoHash.loadCached(bundled))
        assertEquals(RulesFetchResult.Failed("same_version_unverified"), fetch(remoteNoHash))

        // Более новая версия после этого принимается.
        setPackage(rulesText = rulesText("#remote-v3"), version = 3L)
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteNoHash))
        assertTrue(newRemote().loadCached(bundled)!!.adBlock.hideSelectors.contains("#remote-v3"))
    }

    @Test
    fun metadataCommitFailureAfterFileReplaceRollsBackAndKeepsFailureConsistent() {
        setPackage(rulesText = rulesText("#remote-v2"), version = 2L)
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        val v2Bytes = File(dir, "rules_remote.json").readBytes()
        val storedPkgHash = prefs.getString("installed_package_sha256", null)
        val storedRulesHash = prefs.getString("installed_rules_sha256", null)
        now += 12 * 60 * 60 * 1000L
        setPackage(rulesText = rulesText("#remote-v3"), version = 3L)

        var commits = 0
        val failingCommit = { editor: SharedPreferences.Editor ->
            commits++
            if (commits == 2) false else editor.commit()
        }
        val remoteFail = newRemote(commitEditor = failingCommit)
        assertTrue(remoteFail.loadCached(bundled)!!.adBlock.hideSelectors.contains("#remote-v2"))
        // 1-й commit — pending перед rename, 2-й — активация после rename (сбой).
        assertEquals(RulesFetchResult.Failed("meta_failed"), fetch(remoteFail))
        assertTrue("pending commit must have happened", commits >= 2)
        // После отказа новая копия НЕ применяется: файл откатан к v2, prefs прежние.
        assertEquals(2L, prefs.getLong("installed_version", 0L))
        assertEquals(storedPkgHash, prefs.getString("installed_package_sha256", null))
        assertEquals(storedRulesHash, prefs.getString("installed_rules_sha256", null))
        assertFalse(prefs.contains("pending_package_sha256"))
        assertEquals(null, prefs.getString("pending_package_sha256", null))
        assertTrue(File(dir, "rules_remote.json").readBytes().contentEquals(v2Bytes))
        assertFalse(File(dir, "rules_remote.json.bak").exists())
        val after = newRemote().loadCached(bundled)
        assertNotNull(after)
        assertTrue(after!!.adBlock.hideSelectors.contains("#remote-v2"))
        assertFalse(after.adBlock.hideSelectors.contains("#remote-v3"))

        // Следующая нормальная попытка принимает v3 и согласованно применяет.
        val remoteOk = newRemote()
        remoteOk.loadCached(bundled)
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteOk))
        val applied = newRemote().loadCached(bundled)
        assertNotNull(applied)
        assertTrue(applied!!.adBlock.hideSelectors.contains("#remote-v3"))
        assertEquals(3L, prefs.getLong("installed_version", 0L))
    }

    @Test
    fun pendingMarkerAfterCrashRollsBackUnconfirmedReplacementOnStartup() {
        setPackage(rulesText = rulesText("#remote-v2"), version = 2L)
        assertEquals(RulesFetchResult.Updated(2L), fetch(newRemote()))
        val v2Bytes = File(dir, "rules_remote.json").readBytes()
        val v3Text = rulesText("#remote-v3")
        val v3Package = Stage6RulesTestSupport.packageText(v3Text, 3L, key)
        val v3Bytes = v3Package.toByteArray(Charsets.UTF_8)
        // Имитируем аварийное завершение после rename, но до активации метаданных.
        File(dir, "rules_remote.json.bak").writeBytes(v2Bytes)
        File(dir, "rules_remote.json").writeBytes(v3Bytes)
        prefs.edit()
            .putLong("pending_version", 3L)
            .putString("pending_package_sha256", RulesPackageCrypto.sha256Hex(v3Bytes))
            .putString("pending_rules_sha256", RulesPackageCrypto.sha256Hex(v3Text.toByteArray()))
            .commit()
        val remote = newRemote()
        val loaded = remote.loadCached(bundled)
        assertNotNull(loaded)
        assertTrue(loaded!!.adBlock.hideSelectors.contains("#remote-v2"))
        assertFalse(loaded.adBlock.hideSelectors.contains("#remote-v3"))
        assertTrue(File(dir, "rules_remote.json").readBytes().contentEquals(v2Bytes))
        assertFalse(File(dir, "rules_remote.json.bak").exists())
        assertFalse(prefs.contains("pending_package_sha256"))
        assertEquals(2L, prefs.getLong("installed_version", 0L))
    }

    @Test
    fun firstUpdateActivationCommitFailureDeleteSuccessClearsPendingAndUsesBuiltin() {
        setPackage(rulesText = rulesText("#t122-first-v2"), version = 2L)
        var commits = 0
        val failingCommit = { editor: SharedPreferences.Editor ->
            commits++
            if (commits == 2) false else editor.commit()
        }
        val remote = newRemote(commitEditor = failingCommit)
        assertNull(remote.loadCached(bundled))
        assertEquals(RulesFetchResult.Failed("meta_failed"), fetch(remote))
        assertTrue("pending and activation commits attempted", commits >= 2)

        val target = File(dir, "rules_remote.json")
        assertFalse("target must be deleted", target.exists())
        assertFalse("pending_version cleared", prefs.contains("pending_version"))
        assertFalse("pending_package cleared", prefs.contains("pending_package_sha256"))
        assertFalse("pending_rules cleared", prefs.contains("pending_rules_sha256"))
        assertFalse("backup absent", File(dir, "rules_remote.json.bak").exists())
        assertEquals(0L, prefs.getLong("installed_version", 0L))
        assertEquals(0L, prefs.getLong("last_fetch", 0L))

        val next = newRemote()
        val loaded = next.loadCached(bundled)
        assertNull("builtin rules must be used", loaded)
        val selected = loaded ?: bundled
        assertSame(bundled, selected)
        assertFalse(selected.adBlock.hideSelectors.contains("#t122-first-v2"))
    }

    @Test
    fun firstUpdateActivationCommitFailureDeleteFailureKeepsPendingAndBlocksCacheAndFetch() {
        val deleteModes = listOf<Pair<String, (File) -> Boolean>>(
            "false" to { _ -> false },
            "throws" to { _ -> throw IOException("simulated delete failure") },
            "still_exists" to { _ -> true },
        )
        for ((name, deleteOp) in deleteModes) {
            dir.listFiles()?.forEach { it.deleteRecursively() }
            prefs.edit().clear().commit()
            val remoteMarker = "#t122-del-$name"
            setPackage(rulesText = rulesText(remoteMarker), version = 2L)
            var commits = 0
            val failingCommit = { editor: SharedPreferences.Editor ->
                commits++
                if (commits == 2) false else editor.commit()
            }
            val remote = newRemote(commitEditor = failingCommit, deleteTargetFile = deleteOp)
            assertNull(name, remote.loadCached(bundled))
            assertEquals(name, RulesFetchResult.Failed("meta_failed"), fetch(remote))

            val target = File(dir, "rules_remote.json")
            assertTrue("$name: unconfirmed target remains", target.isFile)
            val unconfirmedBytes = target.readBytes()
            assertTrue("$name: pending preserved", prefs.contains("pending_package_sha256"))
            assertTrue("$name: pending version preserved", prefs.contains("pending_version"))
            assertEquals("$name: installed_version", 0L, prefs.getLong("installed_version", 0L))
            assertEquals("$name: last_fetch", 0L, prefs.getLong("last_fetch", 0L))

            val next = newRemote(deleteTargetFile = deleteOp)
            val loaded = next.loadCached(bundled)
            assertNull("$name: loadCached hides unconfirmed target", loaded)
            val selected = loaded ?: bundled
            assertSame("$name: builtin fallback", bundled, selected)
            assertFalse(selected.adBlock.hideSelectors.contains(remoteMarker))
            assertTrue("$name: file unchanged", target.readBytes().contentEquals(unconfirmedBytes))
            assertTrue("$name: pending preserved after load", prefs.contains("pending_package_sha256"))

            setPackage(rulesText = rulesText("#t122-next-v3"), version = 3L)
            val requestsBefore = server.requests.size
            val remoteFetch = newRemote(deleteTargetFile = deleteOp)
            assertNull("$name: load before fetch", remoteFetch.loadCached(bundled))
            assertEquals(
                name,
                RulesFetchResult.Failed("recovery_failed"),
                fetch(remoteFetch),
            )
            assertEquals("$name: no network bypass", requestsBefore, server.requests.size)
            assertTrue("$name: target still unchanged", target.readBytes().contentEquals(unconfirmedBytes))
            assertTrue("$name: pending still preserved", prefs.contains("pending_package_sha256"))
            assertEquals(0L, prefs.getLong("installed_version", 0L))
        }
    }

    @Test
    fun pendingDeleteFailureRecoversOnLaterLaunchThenAcceptsNewUpdate() {
        setPackage(rulesText = rulesText("#t122-late-v2"), version = 2L)
        var commits = 0
        val failingCommit = { editor: SharedPreferences.Editor ->
            commits++
            if (commits == 2) false else editor.commit()
        }
        val remoteFail = newRemote(commitEditor = failingCommit, deleteTargetFile = { false })
        assertNull(remoteFail.loadCached(bundled))
        assertEquals(RulesFetchResult.Failed("meta_failed"), fetch(remoteFail))
        val target = File(dir, "rules_remote.json")
        assertTrue("unconfirmed target remains", target.isFile)
        assertTrue(prefs.contains("pending_package_sha256"))
        assertEquals(0L, prefs.getLong("installed_version", 0L))

        // Следующий запуск: удаление теперь возможно, pending очищается.
        val next = newRemote()
        val loaded = next.loadCached(bundled)
        assertNull("builtin rules after late delete", loaded)
        val selected = loaded ?: bundled
        assertSame(bundled, selected)
        assertFalse(selected.adBlock.hideSelectors.contains("#t122-late-v2"))
        assertFalse("target removed", target.exists())
        assertFalse("pending cleared", prefs.contains("pending_package_sha256"))
        assertEquals(0L, prefs.getLong("installed_version", 0L))

        // После восстановления новое подписанное обновление устанавливается.
        setPackage(rulesText = rulesText("#t122-late-v3"), version = 3L)
        val remoteNew = newRemote()
        assertNull(remoteNew.loadCached(bundled))
        assertEquals(RulesFetchResult.Updated(3L), fetch(remoteNew))
        val applied = newRemote().loadCached(bundled)
        assertNotNull(applied)
        assertTrue(applied!!.adBlock.hideSelectors.contains("#t122-late-v3"))
        assertFalse(applied.adBlock.hideSelectors.contains("#t122-late-v2"))
        assertEquals(3L, prefs.getLong("installed_version", 0L))
    }

    @Test
    fun pendingCrashWithoutBackupDeletesOnStartupWhenPossible() {
        val text = rulesText("#t122-crash-v2")
        val pkgBytes = writePendingWithoutBackup(text, 2L)
        val target = File(dir, "rules_remote.json")
        assertTrue(target.readBytes().contentEquals(pkgBytes))
        assertFalse(File(dir, "rules_remote.json.bak").exists())

        val remote = newRemote()
        val loaded = remote.loadCached(bundled)
        assertNull("unconfirmed package must not be loaded", loaded)
        val selected = loaded ?: bundled
        assertSame(bundled, selected)
        assertFalse(selected.adBlock.hideSelectors.contains("#t122-crash-v2"))
        assertFalse("target deleted", target.exists())
        assertFalse("pending cleared", prefs.contains("pending_package_sha256"))
        assertEquals(0L, prefs.getLong("installed_version", 0L))
    }

    @Test
    fun pendingCrashWithoutBackupKeepsPendingWhenDeletionFails() {
        val text = rulesText("#t122-crash-v3")
        val pkgBytes = writePendingWithoutBackup(text, 3L)
        val target = File(dir, "rules_remote.json")
        val deleteFail = { _: File -> false }

        val remote = newRemote(deleteTargetFile = deleteFail)
        val loaded = remote.loadCached(bundled)
        assertNull("unconfirmed package must not be loaded", loaded)
        val selected = loaded ?: bundled
        assertSame(bundled, selected)
        assertFalse(selected.adBlock.hideSelectors.contains("#t122-crash-v3"))
        assertTrue("target remains", target.isFile)
        assertTrue("target bytes intact", target.readBytes().contentEquals(pkgBytes))
        assertTrue("pending preserved", prefs.contains("pending_package_sha256"))
        assertEquals(0L, prefs.getLong("installed_version", 0L))

        // Новая загрузка не обходит незавершённое восстановление.
        setPackage(rulesText = rulesText("#t122-after-crash-v3"), version = 3L)
        val requestsBefore = server.requests.size
        val remoteFetch = newRemote(deleteTargetFile = deleteFail)
        assertNull(remoteFetch.loadCached(bundled))
        assertEquals(RulesFetchResult.Failed("recovery_failed"), fetch(remoteFetch))
        assertEquals(requestsBefore, server.requests.size)
        assertTrue("target still remains", target.readBytes().contentEquals(pkgBytes))
        assertTrue("pending still preserved", prefs.contains("pending_package_sha256"))
        assertEquals(0L, prefs.getLong("installed_version", 0L))
    }

    @Test
    fun invalidOrPlainHttpSourceIsRejectedWithoutNetwork() {
        val transport = Stage6RulesTestSupport.SocketRulesTransport(server.port)
        val remote = newRemote(transport)
        val httpSource = "http://rules.example/rules-package.json"
        val insecureBundled = bundled.withRemoteRulesSource(httpSource)
        assertEquals(RulesFetchResult.Skipped("invalid_source"), fetch(remote, insecureBundled))
        assertTrue(transport.requested.isEmpty())
        assertTrue(server.requests.isEmpty())
    }
}
