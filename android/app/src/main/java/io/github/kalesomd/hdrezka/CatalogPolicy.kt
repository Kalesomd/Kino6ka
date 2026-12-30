package io.github.kalesomd.hdrezka

import java.util.Locale

/**
 * Плотность каталога (FR-16). Значение «Как на сайте» — 0; иначе 3..7 колонок.
 * На узком экране запрошенное число ограничивается ближайшим безопасным по
 * фактической ширине в dp, но исходный выбор пользователя не меняется.
 */
object CatalogDensity {
    const val AS_SITE = 0
    const val MIN_COLUMNS = 3
    const val MAX_COLUMNS = 7
    const val MIN_CARD_WIDTH_DP = 96
    const val PAGE_SIDE_MARGIN_DP = 40

    val VALUES = intArrayOf(AS_SITE, 3, 4, 5, 6, 7)

    fun sanitize(value: Int): Int = if (value in VALUES) value else AS_SITE

    fun maxSafeColumns(widthDp: Int): Int {
        val usable = widthDp - PAGE_SIDE_MARGIN_DP
        if (usable <= 0) return MIN_COLUMNS
        return (usable / MIN_CARD_WIDTH_DP).coerceIn(MIN_COLUMNS, MAX_COLUMNS)
    }

    fun effectiveColumns(requested: Int, widthDp: Int): Int {
        val safe = sanitize(requested)
        if (safe == AS_SITE) return AS_SITE
        return minOf(safe, maxSafeColumns(widthDp)).coerceAtLeast(MIN_COLUMNS)
    }

    fun isClamped(requested: Int, widthDp: Int): Boolean {
        val safe = sanitize(requested)
        return safe != AS_SITE && effectiveColumns(safe, widthDp) != safe
    }
}

/**
 * Разбор и построение подтверждённых маршрутов каталога сайта (FR-16).
 * Сайт поддерживает:
 *  - сортировку `?filter=last|popular|soon|watching` и пагинацию `/series/page/N/`;
 *  - «лучшие» с жанром и годом в пути `/series/best/<genre>/<year>/` (и пагинацией).
 * Жанр/год и filter одновременно сайт не сочетает; третий параметр не выдумываем.
 */
object CatalogFilters {
    private val FILTER_LABELS = mapOf(
        "last" to "Последние поступления",
        "popular" to "Популярные",
        "soon" to "В ожидании",
        "watching" to "Сейчас смотрят",
    )
    private val GENRE_LABELS = mapOf(
        "action" to "Боевики",
        "comedy" to "Комедии",
        "drama" to "Драмы",
        "thriller" to "Триллеры",
        "horror" to "Ужасы",
        "fiction" to "Фантастика",
        "fantasy" to "Фэнтези",
        "adventures" to "Приключения",
        "detective" to "Детективы",
        "crime" to "Криминал",
        "military" to "Военные",
        "family" to "Семейные",
        "romance" to "Романтические",
        "melodrama" to "Мелодрамы",
        "western" to "Вестерны",
        "biographical" to "Биографические",
        "historical" to "Исторические",
        "documentary" to "Документальные",
        "musical" to "Мюзиклы",
        "sport" to "Спортивные",
        "kids" to "Детские",
        "russian" to "Русские",
        "foreign" to "Зарубежные",
        "arthouse" to "Арт-хаус",
    )
    private val GENRE_SLUG = Regex("^[a-z0-9][a-z0-9_-]{0,39}$")
    private val YEAR = Regex("^(19|20)\\d{2}$")
    private val PAGE = Regex("^[1-9]\\d{0,5}$")

    data class Info(
        val kind: String,
        val filter: String?,
        val genre: String?,
        val year: String?,
        val page: Int?,
        val isBest: Boolean,
    ) {
        fun summary(): String {
            val parts = ArrayList<String>()
            parts.add(kindLabel(kind))
            if (!filter.isNullOrEmpty()) parts.add(FILTER_LABELS[filter] ?: filter)
            if (isBest) parts.add("Лучшие")
            if (!genre.isNullOrEmpty()) parts.add(GENRE_LABELS[genre] ?: genre)
            if (!year.isNullOrEmpty()) parts.add(year)
            if (page != null && page > 1) parts.add("стр. $page")
            return parts.joinToString(" · ")
        }
    }

    private fun kindLabel(kind: String): String = when (kind) {
        "films" -> "Фильмы"
        "series" -> "Сериалы"
        "cartoons" -> "Мультфильмы"
        "animation" -> "Аниме"
        "documentaries" -> "Документальные"
        else -> kind
    }

    fun parse(url: String?, allowedHosts: Collection<String>): Info? {
        val parsed = UrlPolicy.parseAllowedUrl(url, allowedHosts) ?: return null
        val path = parsed.rawPath
        if (UrlPolicy.isTitlePath(path) || !UrlPolicy.isCatalogPath(path)) return null
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        val kind = segments.firstOrNull()?.takeIf { it in UrlPolicy.KINDS } ?: return null
        var filter: String? = null
        var page: Int? = null
        parsed.query?.let { query ->
            for (part in query.split('&')) {
                if (part.isEmpty()) continue
                val key = part.substringBefore('=').lowercase(Locale.ROOT)
                val value = part.substringAfter('=', "")
                if (key == "filter" && value.matches(Regex("^[a-z]{1,20}$"))) {
                    filter = value.lowercase(Locale.ROOT)
                } else if (key == "page" && PAGE.matches(value)) {
                    page = value.toIntOrNull()
                }
            }
        }
        var isBest = false
        var genre: String? = null
        var year: String? = null
        val rest = segments.drop(1).toMutableList()
        if (rest.isNotEmpty() && rest.last() == "" ) rest.removeAt(rest.lastIndex)
        // Пагинация каталога: /<kind>/page/N/ или /<kind>/best/.../page/N/.
        val pageIndex = rest.indexOf("page")
        if (pageIndex >= 0 && pageIndex == rest.lastIndex - 1) {
            val pageValue = rest[pageIndex + 1]
            if (PAGE.matches(pageValue)) page = pageValue.toIntOrNull()
            while (rest.size > pageIndex) rest.removeAt(rest.lastIndex)
        }
        if (rest.firstOrNull() == "best") {
            isBest = true
            val tail = rest.drop(1)
            for (part in tail) {
                when {
                    YEAR.matches(part) -> year = part
                    GENRE_SLUG.matches(part) -> genre = part
                    else -> return null
                }
            }
        } else if (rest.isNotEmpty()) {
            return null
        }
        return Info(kind, filter, genre, year, page, isBest)
    }

    /** Полный сброс фильтров: базовый каталог выбранного раздела на текущем origin. */
    fun resetUrl(url: String?, origin: String, allowedHosts: Collection<String>): String? {
        val info = parse(url, allowedHosts) ?: return null
        return buildUrl(origin, info.kind, filter = null, genre = null, year = null, page = null, allowedHosts = allowedHosts)
    }

    /**
     * Строит подтверждённый URL каталога. Непроверенные значения отклоняются.
     * filter не сочетается с genre/year (сайт их не поддерживает).
     */
    fun buildUrl(
        origin: String,
        kind: String,
        filter: String? = null,
        genre: String? = null,
        year: String? = null,
        page: Int? = null,
        allowedHosts: Collection<String>,
    ): String? {
        if (kind !in UrlPolicy.KINDS) return null
        val cleanFilter = filter?.takeIf { it.isNotEmpty() }
        if (cleanFilter != null && (cleanFilter !in FILTER_LABELS || genre != null || year != null)) return null
        val cleanGenre = genre?.takeIf { it.isNotEmpty() }
        val cleanYear = year?.takeIf { it.isNotEmpty() }
        if (cleanGenre != null && !GENRE_SLUG.matches(cleanGenre)) return null
        if (cleanYear != null && !YEAR.matches(cleanYear)) return null
        val cleanPage = page?.takeIf { it > 1 }
        if (cleanPage != null && cleanPage > 99999) return null
        val path = if (cleanGenre != null || cleanYear != null) {
            "/$kind/best/" + (cleanGenre?.let { "$it/" }.orEmpty()) + (cleanYear?.let { "$it/" }.orEmpty())
        } else {
            "/$kind/"
        }
        val withPage = if (cleanPage != null) path + "page/$cleanPage/" else path
        val built = origin.trimEnd('/') + withPage + (cleanFilter?.let { "?filter=$it" }.orEmpty())
        return UrlPolicy.parseAllowedUrl(built, allowedHosts)?.raw
    }
}
