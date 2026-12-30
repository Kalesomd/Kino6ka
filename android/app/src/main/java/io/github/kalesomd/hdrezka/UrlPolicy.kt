package io.github.kalesomd.hdrezka

import java.net.URI
import java.util.Locale

/**
 * Чистая проверка и нормализация адресов/маршрутов (FR-4, FR-11, FR-13, FR-14).
 * Никаких обращений к Android: используется и в приложении, и в JVM-тестах.
 */
object UrlPolicy {

    private val TITLE_PATH = Regex(
        "^/(films|series|cartoons|animation|documentaries)/(?:.*/)?\\d+-[^/]+\\.html$",
    )
    private val CATALOG_PATH = Regex(
        "^/(films|series|cartoons|animation|documentaries)(/.*)?$",
    )
    private val SAFE_CONTENT_ID = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val PATH_ID = Regex("/(\\d+)-[^/]+\\.html$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val QUERY_PARAM = Regex("^[A-Za-z0-9_.~-]{1,40}$")
    private val QUERY_VALUE = Regex("^[A-Za-z0-9_.~%-]{0,120}$")

    private val SAFE_ROUTE_QUERY_KEYS = setOf(
        "page", "sort", "genre", "year", "type", "status", "filter", "order", "country",
    )
    private val SEARCH_QUERY_KEYS = setOf("do", "subaction", "q", "page")

    val KINDS = setOf("films", "series", "cartoons", "animation", "documentaries")

    data class ParsedUrl(
        val scheme: String,
        val host: String,
        val path: String,
        val rawPath: String,
        val query: String?,
        val raw: String,
    )

    fun normalizeAllowedHosts(hosts: Collection<String>): Set<String> =
        hosts.map { it.trim().lowercase(Locale.ROOT).trim('.') }
            .filter { it.isNotEmpty() }
            .toSet()

    /** Строгая проверка адреса страницы сайта: только https и точный хост из allow-list. */
    fun parseAllowedUrl(
        raw: String?,
        allowedHosts: Collection<String>,
        allowEmptyPath: Boolean = false,
    ): ParsedUrl? {
        if (raw == null) return null
        if (raw != raw.trim()) return null
        val text = raw
        if (text.isEmpty() || text.length > 2048) return null
        if (text.any { it.code <= 0x20 || it.code == 0x7f }) return null
        if (text.contains('\\')) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https") return null
        if (uri.rawUserInfo != null || uri.userInfo != null) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (host.isEmpty()) return null
        val allowed = normalizeAllowedHosts(allowedHosts)
        if (host !in allowed) return null
        val port = uri.port
        if (port != -1 && port != 443) return null
        val rawPath = uri.rawPath ?: return null
        if (rawPath.isEmpty() && !allowEmptyPath) return null
        if (rawPath.isNotEmpty() && !isSafeRawPath(rawPath)) return null
        val query = uri.rawQuery
        if (query != null && !isSafeRawQuery(query)) return null
        return ParsedUrl(
            scheme = scheme,
            host = host,
            path = uri.path ?: rawPath,
            rawPath = rawPath,
            query = query,
            raw = text,
        )
    }

    fun isAllowedPageUrl(raw: String?, allowedHosts: Collection<String>): Boolean =
        parseAllowedUrl(raw, allowedHosts) != null

    fun kindFromPath(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        val first = path.trim('/').substringBefore('/')
        return first.takeIf { it in KINDS }
    }

    fun canonicalTitlePath(path: String?): String? {
        if (path.isNullOrEmpty()) return null
        val trimmed = path.trimEnd('/')
        if (!isSafeRawPath(trimmed)) return null
        if (!TITLE_PATH.matches(trimmed)) return null
        return trimmed
    }

    fun isTitlePath(path: String?): Boolean = canonicalTitlePath(path) != null

    fun isCatalogPath(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        val trimmed = path.trimEnd('/').ifEmpty { "/" }
        if (!isSafeRawPath(trimmed)) return false
        if (TITLE_PATH.matches(trimmed)) return false
        return CATALOG_PATH.matches(trimmed)
    }

    /** Извлекает числовой id из пути карточки; используется как справочная проверка и в тестах. */
    fun extractPathContentId(path: String?): String? {
        val canonical = canonicalTitlePath(path) ?: return null
        return PATH_ID.find(canonical)?.groupValues?.getOrNull(1)
    }

    fun isValidContentId(id: String?): Boolean {
        if (id.isNullOrBlank()) return false
        return SAFE_CONTENT_ID.matches(id.trim())
    }

    fun idKey(kind: String, contentId: String): String = "card:$kind:id:${contentId.trim()}"

    fun pathKey(kind: String, path: String): String {
        val canonical = canonicalTitlePath(path)
            ?: throw IllegalArgumentException("Not a title path")
        return "card:$kind:path:$canonical"
    }

    /** Ключ карточки: вид + подтверждённый ID, иначе вид + канонический путь. */
    fun cardKey(kind: String, contentId: String?, path: String): String {
        val canonical = canonicalTitlePath(path)
            ?: throw IllegalArgumentException("Not a title path")
        val safeKind = kind.trim().lowercase(Locale.ROOT).takeIf { it in KINDS }
            ?: kindFromPath(canonical)
            ?: throw IllegalArgumentException("Not a content kind")
        val safeId = contentId?.trim()?.takeIf { isValidContentId(it) }
        return if (safeId != null) idKey(safeKind, safeId) else pathKey(safeKind, canonical)
    }

    /** Совпадение карточки по пути, независимо от разрешённого зеркала, query и fragment. */
    fun sameTitlePage(first: String?, second: String?, allowedHosts: Collection<String>): Boolean {
        val a = parseAllowedUrl(first, allowedHosts)?.path?.let { canonicalTitlePath(it) } ?: return false
        val b = parseAllowedUrl(second, allowedHosts)?.path?.let { canonicalTitlePath(it) } ?: return false
        return a == b
    }

    fun sameRelativeCardPath(firstUrl: String?, relativePath: String?, allowedHosts: Collection<String>): Boolean {
        val a = parseAllowedUrl(firstUrl, allowedHosts)?.path?.let { canonicalTitlePath(it) } ?: return false
        val b = canonicalTitlePath(relativePath) ?: return false
        return a == b
    }

    /** Строит URL карточки/маршрута на допустимом HTTPS-зеркале. */
    fun resolveRelative(
        originOrUrl: String?,
        relativePath: String?,
        allowedHosts: Collection<String>,
    ): String? {
        if (originOrUrl.isNullOrBlank() || relativePath.isNullOrBlank()) return null
        val originText = originOrUrl.trim()
        val originUri = runCatching { URI(originText) }.getOrNull() ?: return null
        if (!originUri.scheme.equals("https", ignoreCase = true)) return null
        if (originUri.rawUserInfo != null || originUri.userInfo != null) return null
        val host = originUri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (host !in normalizeAllowedHosts(allowedHosts)) return null
        val port = originUri.port
        if (port != -1 && port != 443) return null
        val rawRelative = relativePath.trim()
        if (!rawRelative.startsWith("/") || rawRelative.startsWith("//")) return null
        if (rawRelative.any { it.code <= 0x20 || it.code == 0x7f } || rawRelative.contains('\\')) return null
        if (rawRelative.contains('#')) return null
        val split = rawRelative.split('?', limit = 2)
        val rawPath = split[0]
        if (!isSafeRawPath(rawPath)) return null
        val rawQuery = split.getOrNull(1)
        val query = if (rawQuery != null) {
            if (!isSafeRawQuery(rawQuery)) return null
            sanitizeRouteQuery(rawQuery) ?: return null
        } else ""
        val built = "https://$host$rawPath" + if (query.isNotEmpty()) "?$query" else ""
        return parseAllowedUrl(built, allowedHosts)?.raw
    }

    fun isSearchPath(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        if (path == "/search" || path == "/search/") return true
        return Regex("^/search/page/\\d+/$").matches(path)
    }

    /**
     * Безопасный относительный маршрут поиска с подтверждёнными параметрами
     * сайта (do, subaction, q, page). Личный запрос хранится только в этом
     * маршруте/истории поиска и не попадает в «Последнюю страницу».
     */
    fun safeSearchRouteFromUrl(rawUrl: String?, allowedHosts: Collection<String>): String? {
        val parsed = parseAllowedUrl(rawUrl, allowedHosts) ?: return null
        if (!isSearchPath(parsed.rawPath)) return null
        val safeQuery = sanitizeSearchQuery(parsed.query ?: "") ?: return null
        return parsed.rawPath + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
    }

    fun resolveSearchRelative(
        originOrUrl: String?,
        relativeRoute: String?,
        allowedHosts: Collection<String>,
    ): String? {
        val base = originBase(originOrUrl, allowedHosts) ?: return null
        if (relativeRoute.isNullOrBlank()) return null
        val route = relativeRoute.trim()
        if (!route.startsWith("/search") || route.startsWith("//")) return null
        if (route.any { it.code <= 0x20 || it.code == 0x7f } || route.contains('\\')) return null
        if (route.contains('#')) return null
        val split = route.split('?', limit = 2)
        val path = split[0]
        if (!isSearchPath(path)) return null
        val rawQuery = split.getOrNull(1)
        val safeQuery = if (rawQuery != null) {
            if (!isSafeRawQuery(rawQuery)) return null
            sanitizeSearchQuery(rawQuery) ?: return null
        } else ""
        val built = base + path + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
        return parseAllowedUrl(built, allowedHosts)?.raw
    }

    /** Оставляет подтверждённые параметры поиска; null — при небезопасном query. */
    fun sanitizeSearchQuery(query: String?): String? {
        if (query.isNullOrEmpty()) return ""
        val pairs = ArrayList<String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val key = part.substringBefore('=').lowercase(Locale.ROOT)
            val value = part.substringAfter('=', "")
            if (!QUERY_PARAM.matches(key)) return null
            if (key !in SEARCH_QUERY_KEYS) continue
            if (key == "q") {
                if (value.isEmpty() || value.length > 512) continue
                if (!isSafeQueryValue(value, allowEmpty = false)) return null
            } else if (key == "page") {
                if (!Regex("^[1-9]\\d{0,5}$").matches(value)) continue
            } else {
                if (value.isEmpty()) continue
                if (!QUERY_VALUE.matches(value)) return null
                if (!validPercentEncoding(value) || ambiguousEncoding(value)) return null
            }
            pairs.add("$key=$value")
        }
        return pairs.joinToString("&")
    }

    /** Достаёт q из проверенного поискового URL (для показа пустой выдачи). */
    fun readSearchQuery(rawUrl: String?, allowedHosts: Collection<String>): String? {
        val parsed = parseAllowedUrl(rawUrl, allowedHosts) ?: return null
        if (!isSearchPath(parsed.rawPath)) return null
        val query = parsed.query ?: return null
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val key = part.substringBefore('=').lowercase(Locale.ROOT)
            if (key != "q") continue
            val raw = part.substringAfter('=', "")
            if (raw.isEmpty()) return null
            val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull() ?: return null
            return SearchHistoryRules.normalize(decoded)
        }
        return null
    }

    /**
     * Ручной перенос пути/query на выбранное зеркало (FR-8): только проверенный
     * source, без фрагментов и служебных URL (логин, index.php и т.п.).
     * Для поиска сохраняется q; для каталога — только безопасные параметры.
     */
    fun safeMirrorRemap(sourceUrl: String?, origin: String, allowedHosts: Collection<String>): String? {
        val source = parseAllowedUrl(sourceUrl, allowedHosts) ?: return null
        val base = originBase(origin, allowedHosts) ?: return null
        val path = source.rawPath
        val rawQuery = source.query
        val built = when {
            path == "/" -> {
                val safeQuery = sanitizeRouteQuery(rawQuery ?: "") ?: return null
                base + "/" + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
            }
            canonicalTitlePath(path) != null -> {
                val safeQuery = sanitizeRouteQuery(rawQuery ?: "") ?: return null
                base + path + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
            }
            isSearchPath(path) -> {
                val safeQuery = sanitizeSearchQuery(rawQuery ?: "") ?: return null
                base + path + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
            }
            isCatalogPath(path) -> {
                val safeQuery = sanitizeRouteQuery(rawQuery ?: "") ?: return null
                base + path + if (safeQuery.isNotEmpty()) "?$safeQuery" else ""
            }
            else -> null
        } ?: return null
        return parseAllowedUrl(built, allowedHosts)?.raw
    }

    private fun originBase(originOrUrl: String?, allowedHosts: Collection<String>): String? {
        if (originOrUrl.isNullOrBlank()) return null
        val text = originOrUrl.trim()
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.userInfo != null) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (host !in normalizeAllowedHosts(allowedHosts)) return null
        val port = uri.port
        if (port != -1 && port != 443) return null
        val rawPath = uri.rawPath ?: ""
        if (rawPath.isNotEmpty() && rawPath != "/") return null
        if (rawPath == "/" && uri.rawQuery != null) return null
        if (rawPath == "/" && uri.rawFragment != null) return null
        return "https://$host"
    }

    /**
     * Безопасный относительный маршрут для «Последней страницы»:
     * только главная, каталог или карточка; поиск/аккаунт/служебные URL исключены.
     * Для карточек при выключенной истории маршрут запрещён.
     */
    fun safeRouteFromUrl(
        rawUrl: String?,
        allowedHosts: Collection<String>,
        resumeEnabled: Boolean,
    ): String? {
        val parsed = parseAllowedUrl(rawUrl, allowedHosts) ?: return null
        val rawPath = parsed.rawPath
        val titlePath = canonicalTitlePath(rawPath)
        if (titlePath != null) {
            if (!resumeEnabled) return null
            return titlePath
        }
        val catalogPath = rawPath.trimEnd('/').ifEmpty { "/" }
        if (catalogPath != "/" && !isCatalogPath(catalogPath)) return null
        if (parsed.query != null) {
            val safeQuery = sanitizeRouteQuery(parsed.query) ?: return null
            return if (safeQuery.isEmpty()) catalogPath else "$catalogPath?$safeQuery"
        }
        return catalogPath
    }

    /** Оставляет только известные безопасные параметры каталога; null — если query недопустим. */
    fun sanitizeRouteQuery(query: String?): String? {
        if (query.isNullOrEmpty()) return ""
        val pairs = ArrayList<String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val key = part.substringBefore('=')
            val value = part.substringAfter('=', "")
            if (!QUERY_PARAM.matches(key)) return null
            val lowerKey = key.lowercase(Locale.ROOT)
            if (lowerKey !in SAFE_ROUTE_QUERY_KEYS) continue
            if (value.isNotEmpty()) {
                if (!QUERY_VALUE.matches(value)) return null
                if (!validPercentEncoding(value) || ambiguousEncoding(value)) return null
            }
            pairs.add(if (value.isEmpty()) key else "$key=$value")
        }
        return pairs.joinToString("&")
    }

    /**
     * Проверка HTTPS-URL постера. Хост может быть CDN сайта, но без cookies,
     * credentials, нестандартного порта, IP/literal и опасных схем.
     */
    fun validatePosterUrl(raw: String?): String? {
        if (raw == null) return null
        if (raw != raw.trim()) return null
        val text = raw
        if (text.isEmpty() || text.length > 2048) return null
        if (text.any { it.code <= 0x20 || it.code == 0x7f } || text.contains('\\')) return null
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.userInfo != null) return null
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (host.isEmpty() || host == "localhost") return null
        if (!host.contains('.') || IPV4.matches(host) || host.contains(':')) return null
        val port = uri.port
        if (port != -1 && port != 443) return null
        val rawPath = uri.rawPath ?: return null
        if (rawPath.isEmpty() || !isSafeRawPath(rawPath)) return null
        val query = uri.rawQuery
        if (query != null && !isSafeRawQuery(query)) return null
        val built = "https://$host$rawPath" + if (query != null) "?$query" else ""
        return built
    }

    private fun isSafeRawPath(rawPath: String): Boolean {
        if (!rawPath.startsWith("/") || rawPath.startsWith("//")) return false
        if (rawPath.any { it.code <= 0x20 || it.code == 0x7f }) return false
        if (rawPath.contains('\\')) return false
        if (!validPercentEncoding(rawPath)) return false
        val decoded = runCatching { URI(rawPath).path }.getOrNull() ?: return false
        if (decoded.contains('\\')) return false
        if (decoded.any { it.code <= 0x1f || it.code == 0x7f }) return false
        val segments = decoded.split('/')
        if (segments.any { it == "." || it == ".." }) return false
        if (decoded.contains("//")) return false
        return true
    }

    private fun isSafeRawQuery(query: String): Boolean {
        if (query.length > 512) return false
        if (query.any { it.code <= 0x20 || it.code == 0x7f }) return false
        if (query.contains('\\')) return false
        if (!validPercentEncoding(query)) return false
        return !ambiguousEncoding(query)
    }

    private fun isSafeQueryValue(value: String, allowEmpty: Boolean): Boolean {
        if (value.isEmpty()) return allowEmpty
        if (value.length > 512) return false
        if (value.any { it.code <= 0x20 || it.code == 0x7f }) return false
        if (value.contains('\\') || value.contains('#')) return false
        if (!validPercentEncoding(value) || ambiguousEncoding(value)) return false
        return true
    }

    private fun validPercentEncoding(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '%') {
                if (i + 2 >= text.length) return false
                val h1 = Character.digit(text[i + 1], 16)
                val h2 = Character.digit(text[i + 2], 16)
                if (h1 < 0 || h2 < 0) return false
                val value = (h1 shl 4) or h2
                if (value <= 0x1f || value == 0x7f) return false
                if (value == 0x2f || value == 0x5c || value == 0x2e || value == 0x25) return false
                i += 3
            } else {
                i++
            }
        }
        return true
    }

    private fun ambiguousEncoding(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return lower.contains("%2f") || lower.contains("%5c") || lower.contains("%2e") ||
            lower.contains("%25") || lower.contains("%00")
    }
}
