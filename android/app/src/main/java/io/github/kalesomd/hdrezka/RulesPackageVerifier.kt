package io.github.kalesomd.hdrezka

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Locale

data class VerifiedRulesPackage(
    val packageVersion: Long,
    val rulesText: String,
    val rulesSha256: String,
    val rules: Rules,
)

sealed class RulesVerifyResult {
    data class Ok(val packageData: VerifiedRulesPackage) : RulesVerifyResult()
    data class Error(val reason: String) : RulesVerifyResult()
}

/**
 * Проверка подписанного пакета правил до сохранения/применения:
 * формат/версия пакета, hex/размер, SHA-256 точных байт rules.json,
 * SHA256withRSA подпись (точные байты rules + packageVersion), строгий разбор
 * схемы rules.json, политика критических полей и самосогласованный pin.
 */
class RulesPackageVerifier(
    private val publicKeyHex: String = RulesTrust.REMOTE_PUBLIC_KEY_HEX,
) {
    fun verify(text: String, bundled: Rules): RulesVerifyResult {
        if (text.toByteArray(Charsets.UTF_8).size > RulesTrust.MAX_PACKAGE_BYTES) {
            return RulesVerifyResult.Error("package_too_large")
        }
        val root = try {
            JSONObject(text)
        } catch (e: Exception) {
            return RulesVerifyResult.Error("bad_package_json")
        }
        val allowedKeys = setOf(
            "format", "formatVersion", "packageVersion", "rulesSha256", "rulesHex", "signature",
        )
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in allowedKeys) {
                return RulesVerifyResult.Error("unknown_package_field")
            }
        }
        if (root.opt("format") !is String ||
            root.optString("format") != RulesTrust.PACKAGE_FORMAT
        ) {
            return RulesVerifyResult.Error("bad_format")
        }
        val formatVersion = root.opt("formatVersion")
        if (formatVersion !is Number ||
            formatVersion.toDouble() != RulesTrust.PACKAGE_FORMAT_VERSION.toDouble()
        ) {
            return RulesVerifyResult.Error("bad_format_version")
        }
        val versionValue = root.opt("packageVersion")
        if (versionValue !is Number) return RulesVerifyResult.Error("bad_version")
        val versionDouble = versionValue.toDouble()
        if (!versionDouble.isFinite() || versionDouble != Math.floor(versionDouble)) {
            return RulesVerifyResult.Error("bad_version")
        }
        val packageVersion = versionValue.toLong()
        if (packageVersion <= 0L) return RulesVerifyResult.Error("bad_version")

        val rulesSha = (root.opt("rulesSha256") as? String)
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?: return RulesVerifyResult.Error("bad_hash")
        if (!rulesSha.matches(Regex("[0-9a-f]{64}"))) {
            return RulesVerifyResult.Error("bad_hash")
        }
        val rulesHex = root.opt("rulesHex") as? String
            ?: return RulesVerifyResult.Error("bad_rules_hex")
        if (rulesHex.isEmpty() || rulesHex.length > RulesTrust.MAX_RULES_BYTES * 2) {
            return RulesVerifyResult.Error("rules_too_large")
        }
        val rulesBytes = RulesPackageCrypto.hexDecode(rulesHex)
            ?: return RulesVerifyResult.Error("bad_rules_hex")
        if (rulesBytes.isEmpty() || rulesBytes.size > RulesTrust.MAX_RULES_BYTES) {
            return RulesVerifyResult.Error("rules_too_large")
        }
        val signatureHex = root.opt("signature") as? String
            ?: return RulesVerifyResult.Error("bad_signature")
        if (signatureHex.isEmpty() || signatureHex.length > 2048 || signatureHex.length % 2 != 0) {
            return RulesVerifyResult.Error("bad_signature")
        }
        if (!RulesPackageCrypto.verify(
                publicKeyHex = publicKeyHex,
                packageVersion = packageVersion,
                rulesBytes = rulesBytes,
                expectedRulesSha256 = rulesSha,
                signatureHex = signatureHex,
            )
        ) {
            return RulesVerifyResult.Error("bad_signature_or_hash")
        }
        val rulesText = decodeUtf8Strict(rulesBytes)
            ?: return RulesVerifyResult.Error("bad_rules_utf8")
        if (!rulesText.toByteArray(Charsets.UTF_8).contentEquals(rulesBytes)) {
            return RulesVerifyResult.Error("bad_rules_utf8")
        }
        val remoteRules = try {
            Rules.parse(rulesText, strict = true)
        } catch (e: RulesParseException) {
            return RulesVerifyResult.Error(e.code)
        } catch (e: Exception) {
            return RulesVerifyResult.Error("bad_rules_schema")
        }
        val criticalProblem = RulesRemotePolicy.validateCritical(
            RulesRemotePolicy.criticalOf(bundled),
            RulesRemotePolicy.criticalOf(remoteRules),
        )
        if (criticalProblem != null) {
            return RulesVerifyResult.Error("critical_field:$criticalProblem")
        }
        if (remoteRules.remoteRulesSha256 != RulesIntegrity.canonicalSha256(rulesText)) {
            return RulesVerifyResult.Error("pin_mismatch")
        }
        return RulesVerifyResult.Ok(
            VerifiedRulesPackage(
                packageVersion = packageVersion,
                rulesText = rulesText,
                rulesSha256 = rulesSha,
                rules = remoteRules,
            ),
        )
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: Exception) {
        null
    }
}
