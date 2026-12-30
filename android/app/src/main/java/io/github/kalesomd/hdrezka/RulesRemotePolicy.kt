package io.github.kalesomd.hdrezka

/**
 * Политика удалённых правил (этап 6): удалённый подписанный пакет может
 * менять только безопасные для отображения/рекламы/селекторов секции
 * (pages, keepAlways, css, adBlock, resume), но не критические разрешения
 * навигации и не источник обновлений. Проверяется до сохранения/применения.
 */
object RulesRemotePolicy {
    data class Critical(
        val startUrl: String,
        val mirrors: List<String>,
        val allowedHosts: List<String>,
        val remoteRulesUrl: String,
    )

    fun criticalOf(rules: Rules): Critical = Critical(
        startUrl = rules.startUrl,
        mirrors = rules.mirrors,
        allowedHosts = rules.allowedHosts,
        remoteRulesUrl = rules.remoteRulesUrl,
    )

    /** Возвращает имя запрещённого к изменению критического поля или null. */
    fun validateCritical(bundled: Critical, remote: Critical): String? {
        if (remote.startUrl != bundled.startUrl) return "startUrl"
        if (remote.mirrors != bundled.mirrors) return "mirrors"
        if (remote.allowedHosts != bundled.allowedHosts) return "allowedHosts"
        if (remote.remoteRulesUrl != bundled.remoteRulesUrl) return "remoteRules.url"
        return null
    }
}
