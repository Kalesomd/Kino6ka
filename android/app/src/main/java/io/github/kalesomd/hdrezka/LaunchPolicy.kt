package io.github.kalesomd.hdrezka

object StartDestination {
    const val LEGACY = "legacy"
    const val HOME = "home"
    const val SEARCH = "search"
    const val HISTORY = "history"
    const val FAVORITES = "favorites"
    const val LAST_PAGE = "last_page"

    val ALL = listOf(LEGACY, HOME, SEARCH, HISTORY, FAVORITES, LAST_PAGE)

    fun sanitize(value: String?): String =
        value?.trim()?.takeIf { it in ALL } ?: LEGACY

    fun next(current: String): String {
        val safe = sanitize(current)
        val index = ALL.indexOf(safe)
        return ALL[(index + 1) % ALL.size]
    }
}

enum class LaunchAction {
    RESTORE_STATE,
    RESUME,
    HOME_WITH_PROMPT,
    HOME,
    SEARCH,
    HISTORY,
    FAVORITES,
    LAST_ROUTE,
}

data class LaunchContext(
    val startSetting: String,
    val resumeEnabled: Boolean,
    val autoplayResume: Boolean,
    val hasResumableResume: Boolean,
    val hasValidLastRoute: Boolean,
)

/** Чистая функция выбора холодного старта (FR-13). */
object LaunchPolicy {
    fun decide(savedStateRestorable: Boolean, context: LaunchContext): LaunchAction {
        if (savedStateRestorable) return LaunchAction.RESTORE_STATE
        return when (StartDestination.sanitize(context.startSetting)) {
            StartDestination.HOME -> LaunchAction.HOME
            StartDestination.SEARCH -> LaunchAction.SEARCH
            StartDestination.HISTORY -> if (context.resumeEnabled) LaunchAction.HISTORY else LaunchAction.HOME
            StartDestination.FAVORITES -> LaunchAction.FAVORITES
            StartDestination.LAST_PAGE -> if (context.hasValidLastRoute) LaunchAction.LAST_ROUTE else LaunchAction.HOME
            else -> {
                if (context.resumeEnabled && context.hasResumableResume) {
                    if (context.autoplayResume) LaunchAction.RESUME else LaunchAction.HOME_WITH_PROMPT
                } else {
                    LaunchAction.HOME
                }
            }
        }
    }
}
