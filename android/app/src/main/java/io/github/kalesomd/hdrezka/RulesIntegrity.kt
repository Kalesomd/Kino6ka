package io.github.kalesomd.hdrezka

import java.security.MessageDigest

/**
 * Целостность удалённых правил: SHA-256 считается по каноническому тексту,
 * в котором значение remoteRules.sha256 нормализовано в пустую строку.
 * Это позволяет хранить пин-хеш прямо в rules.json, не создавая
 * самоссылающийся хеш; подменённый удалённый файл не совпадёт с пин-хешем
 * встроенной копии.
 */
object RulesIntegrity {
    private val shaValue = Regex(
        "(\"remoteRules\"\\s*:\\s*\\{[^{}]*?\"sha256\"\\s*:\\s*)\"[^\"]*\"",
    )

    fun canonicalText(text: String): String =
        shaValue.replace(text) { match -> match.groupValues[1] + "\"\"" }

    fun canonicalSha256(text: String): String =
        sha256Hex(canonicalText(text).toByteArray(Charsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
