package io.github.kalesomd.hdrezka

/**
 * Доверие к удалённому пакету правил (этап 6).
 *
 * Закрытый ключ подписи хранится только вне репозитория/APK; здесь находится
 * публичный ключ RSA (X.509 SubjectPublicKeyInfo, hex), которым проверяются
 * подписанные пакеты. Пакет подписывает точные байты rules.json и версию
 * packageVersion алгоритмом SHA256withRSA (PKCS#1 v1.5), доступным с API 24.
 */
object RulesTrust {
    const val PACKAGE_FORMAT = "hdrezka-rules-package"
    const val PACKAGE_FORMAT_VERSION = 1
    const val SIGNING_DOMAIN = "HDREZKA-RULES-PACKAGE-V1"

    /** Версия встроенных правил для защиты от отката к удалённой версии ниже встроенной. */
    const val BUNDLED_RULES_VERSION = 1L

    const val MAX_PACKAGE_BYTES = 256 * 1024
    const val MAX_RULES_BYTES = 128 * 1024
    const val MAX_REDIRECTS = 3
    const val CONNECT_TIMEOUT_MS = 10_000
    const val READ_TIMEOUT_MS = 15_000

    /** Публичный ключ RSA-2048 (SubjectPublicKeyInfo DER, hex). Не является секретом. */
    const val REMOTE_PUBLIC_KEY_HEX =
        "30820122300d06092a864886f70d01010105000382010f003082010a0282010100" +
            "c3a3e93f6a1fdd224fb0b600f9dcbaba40309806e09c6a07da968a9f4c37d5f2" +
            "c2cfc56c1c17100ced90ae94a512e825e28df9dd4ddd3637ada81c83ac36ca6f" +
            "d3148236b68c06b439bad1977e04642b296ea6641614cdf1897fa3ff1a42a141" +
            "f3b305acf14d3f853ab1a8ed992502d1f4ad073cc882f2e66c0b4f665565927a" +
            "e9fb991dae50d0b05664aab95277d614cf8bf82268a1ff84700e433d45455c78" +
            "4a00eba8077adcecb1a8cf2150f0f10da347a7f4e7304168f14a25be6f7d61f9" +
            "8bfd5c96d5083c6d75ec12f09c6b0ab790f2965da728492fae69a1e90a5dbe7a" +
            "6fbd8d836b9ad85040bcb06b3a799cfa3ecaa539a3b460491b0dd61f072bc92f" +
            "0203010001"
}
