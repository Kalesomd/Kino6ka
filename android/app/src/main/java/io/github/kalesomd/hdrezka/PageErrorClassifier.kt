package io.github.kalesomd.hdrezka

import java.util.Locale

enum class PageErrorKind {
    OFFLINE,
    DNS,
    TLS,
    TIMEOUT,
    CONNECT,
    HTTP_403,
    HTTP_404,
    HTTP_5XX,
    HTTP_OTHER,
    BROWSER_CHECK,
    INCOMPLETE_LOAD,
    OTHER,
}

enum class PageContext { HOME, SEARCH, CATALOG, TITLE, OTHER }

data class PageErrorInfo(
    val kind: PageErrorKind,
    val httpCode: Int?,
    val context: PageContext,
)

/**
 * Классификация ошибок основного документа (FR-17): сеть/DNS/TLS/timeout,
 * HTTP 403/404/5xx, проверочная страница HTTP 200, незавершённая загрузка
 * выдачи/каталога и пустая выдача.
 */
object PageErrorClassifier {

    // Значения WebViewClient.ERROR_* (константы одинаковы на всех версиях).
    const val ERROR_HOST_LOOKUP = -2
    const val ERROR_UNSUPPORTED_AUTH_SCHEME = -3
    const val ERROR_AUTHENTICATION = -4
    const val ERROR_PROXY_AUTHENTICATION = -5
    const val ERROR_CONNECT = -6
    const val ERROR_IO = -7
    const val ERROR_TIMEOUT = -8
    const val ERROR_REDIRECT_LOOP = -9
    const val ERROR_UNSUPPORTED_SCHEME = -10
    const val ERROR_FAILED_SSL_HANDSHAKE = -11
    const val ERROR_BAD_URL = -12
    const val ERROR_FILE = -13
    const val ERROR_FILE_NOT_FOUND = -14
    const val ERROR_TOO_MANY_REQUESTS = -15
    const val ERROR_UNSAFE_RESOURCE = -16

    private val CHALLENGE_MARKERS = listOf(
        "проверяем, что вы не бот",
        "проверка браузера",
        "проверочная страница",
        "checking your browser",
        "just a moment",
        "ddos-guard",
        "verify you are human",
        "attention required",
        "captcha",
        "anubis_challenge",
        "anubis_version",
        "cf-challenge",
        "challenge-platform",
        "доступ ограничен",
    )

    fun contextFor(url: String?, allowedHosts: Collection<String>): PageContext {
        val parsed = UrlPolicy.parseAllowedUrl(url, allowedHosts) ?: return PageContext.OTHER
        val path = parsed.rawPath
        if (path == "/" || path.isEmpty()) return PageContext.HOME
        if (path == "/search" || path.startsWith("/search/")) return PageContext.SEARCH
        if (UrlPolicy.isTitlePath(path)) return PageContext.TITLE
        if (UrlPolicy.isCatalogPath(path)) return PageContext.CATALOG
        return PageContext.OTHER
    }

    fun fromWebViewError(errorCode: Int, online: Boolean): PageErrorKind {
        val networkLike = errorCode == ERROR_HOST_LOOKUP ||
            errorCode == ERROR_CONNECT ||
            errorCode == ERROR_TIMEOUT ||
            errorCode == ERROR_IO ||
            errorCode == ERROR_UNKNOWN_MINUS_ONE
        if (!online && networkLike) return PageErrorKind.OFFLINE
        return when (errorCode) {
            ERROR_HOST_LOOKUP -> PageErrorKind.DNS
            ERROR_CONNECT, ERROR_IO -> PageErrorKind.CONNECT
            ERROR_TIMEOUT -> PageErrorKind.TIMEOUT
            ERROR_FAILED_SSL_HANDSHAKE,
            ERROR_UNSUPPORTED_AUTH_SCHEME,
            ERROR_AUTHENTICATION,
            -> PageErrorKind.TLS
            else -> PageErrorKind.OTHER
        }
    }

    const val ERROR_UNKNOWN_MINUS_ONE = -1

    fun fromHttpStatus(status: Int): PageErrorKind = when {
        status == 403 -> PageErrorKind.HTTP_403
        status == 404 -> PageErrorKind.HTTP_404
        status in 500..599 -> PageErrorKind.HTTP_5XX
        status >= 400 -> PageErrorKind.HTTP_OTHER
        else -> PageErrorKind.OTHER
    }

    fun isRetryableForAutoSwitch(kind: PageErrorKind): Boolean = when (kind) {
        PageErrorKind.DNS,
        PageErrorKind.TIMEOUT,
        PageErrorKind.HTTP_5XX,
        -> true
        else -> false
    }

    /**
     * Проверка текста/заголовка на проверочную страницу (HTTP 200).
     * Не считается доказательством рабочей страницы.
     */
    fun isChallengeDocument(title: String?, bodyText: String?, html: String? = null): Boolean {
        val haystack = buildString {
            if (!title.isNullOrEmpty()) append(title).append('\n')
            if (!bodyText.isNullOrEmpty()) append(bodyText).append('\n')
            if (!html.isNullOrEmpty()) append(html.take(32_768))
        }.lowercase(Locale.ROOT)
        if (haystack.isBlank()) return false
        return CHALLENGE_MARKERS.any { haystack.contains(it) }
    }

    /** Состояние пустой выдачи/результатов сайта по видимому тексту (без запроса в лог). */
    fun isEmptyResultText(text: String?): Boolean {
        val lower = text.orEmpty().lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        return lower.contains("не удалось ничего найти") ||
            lower.contains("ничего не можем найти") ||
            lower.contains("ничего не найдено")
    }
}
