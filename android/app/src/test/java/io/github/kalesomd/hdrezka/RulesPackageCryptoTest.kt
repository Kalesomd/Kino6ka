package io.github.kalesomd.hdrezka

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

class RulesPackageCryptoTest {

    private val keyPair = KeyPairGenerator.getInstance("RSA").apply {
        initialize(2048)
    }.generateKeyPair()

    private fun sign(version: Long, rules: ByteArray): String {
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(RulesPackageCrypto.signingPayload(version, rules))
        return RulesPackageCrypto.hexEncode(signer.sign())
    }

    @Test
    fun signatureCoversExactRulesBytesAndPackageVersion() {
        val rules = "{\"rules\":\"v2\"}".toByteArray(Charsets.UTF_8)
        val hash = RulesPackageCrypto.sha256Hex(rules)
        val publicHex = RulesPackageCrypto.hexEncode(keyPair.public.encoded)
        val sig = sign(2L, rules)
        assertTrue(RulesPackageCrypto.verify(publicHex, 2L, rules, hash, sig))

        val changedRules = rules.copyOf().also { it[it.size - 2] = 'X'.code.toByte() }
        assertFalse(RulesPackageCrypto.verify(publicHex, 2L, changedRules, hash, sig))
        assertFalse(
            RulesPackageCrypto.verify(
                publicHex, 3L, rules, hash, sig,
            ),
        )
        assertFalse(
            RulesPackageCrypto.verify(
                publicHex, 2L, rules, RulesPackageCrypto.sha256Hex(changedRules), sig,
            ),
        )
        assertFalse(
            RulesPackageCrypto.verify(
                publicHex, 2L, rules, hash, RulesPackageCrypto.hexEncode(ByteArray(256) { 1 }),
            ),
        )
        assertFalse(RulesPackageCrypto.verify("zz", 2L, rules, hash, sig))
        assertFalse(RulesPackageCrypto.verify(publicHex, 0L, rules, hash, sig))
    }

    @Test
    fun hexCodecRoundTripsAndRejectsOddOrInvalid() {
        val bytes = ByteArray(256) { (it * 17).toByte() }
        val hex = RulesPackageCrypto.hexEncode(bytes)
        assertArrayEquals(bytes, RulesPackageCrypto.hexDecode(hex))
        assertNull(RulesPackageCrypto.hexDecode("abc"))
        assertNull(RulesPackageCrypto.hexDecode("zz"))
        assertNull(RulesPackageCrypto.hexDecode("0g"))
        assertEquals(64, RulesPackageCrypto.sha256Hex("x".toByteArray()).length)
    }

    @Test
    fun embeddedPublicKeyIsValidRsaKey() {
        val der = RulesPackageCrypto.hexDecode(RulesTrust.REMOTE_PUBLIC_KEY_HEX)
        assertNotNull(der)
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der!!))
        assertEquals("RSA", key.algorithm)
        assertEquals(2048, (key as java.security.interfaces.RSAPublicKey).modulus.bitLength())
        assertNotNull(Signature.getInstance("SHA256withRSA"))
    }
}
