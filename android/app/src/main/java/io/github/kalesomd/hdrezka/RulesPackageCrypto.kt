package io.github.kalesomd.hdrezka

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Locale

/**
 * Криптография подписанного пакета правил без Android-зависимостей:
 * используется только JCA, доступный на minSdk 24 (KeyFactory RSA,
 * X509EncodedKeySpec, SHA256withRSA, SHA-256). Hex-кодирование собственное,
 * чтобы не зависеть от android.util.Base64/java.util.Base64 (API 26+).
 */
object RulesPackageCrypto {
    fun signingPayload(packageVersion: Long, rulesBytes: ByteArray): ByteArray {
        val prefix = (RulesTrust.SIGNING_DOMAIN + "\n" + packageVersion + "\n")
            .toByteArray(Charsets.US_ASCII)
        return prefix + rulesBytes
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .toHex()

    fun hexEncode(bytes: ByteArray): String = bytes.toHex()

    fun hexDecode(hex: String): ByteArray? {
        val value = hex.trim()
        if (value.length % 2 != 0) return null
        val out = ByteArray(value.length / 2)
        for (i in out.indices) {
            val hi = hexDigit(value[i * 2])
            val lo = hexDigit(value[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun verify(
        publicKeyHex: String,
        packageVersion: Long,
        rulesBytes: ByteArray,
        expectedRulesSha256: String,
        signatureHex: String,
    ): Boolean {
        if (packageVersion <= 0L) return false
        if (!expectedRulesSha256.matches(Regex("[0-9a-fA-F]{64}"))) return false
        val actualHash = sha256Hex(rulesBytes)
        if (actualHash != expectedRulesSha256.lowercase(Locale.ROOT)) return false
        val keyBytes = hexDecode(publicKeyHex) ?: return false
        val signatureBytes = hexDecode(signatureHex) ?: return false
        return try {
            val key = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(key)
            verifier.update(signingPayload(packageVersion, rulesBytes))
            verifier.verify(signatureBytes)
        } catch (e: Exception) {
            false
        }
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (byte in this) {
            val v = byte.toInt() and 0xff
            out.append("0123456789abcdef"[v ushr 4])
            out.append("0123456789abcdef"[v and 0x0f])
        }
        return out.toString()
    }
}
