package io.github.kalesomd.hdrezka

import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchPolicyTest {

    private fun decide(
        setting: String,
        resumeEnabled: Boolean = true,
        autoplay: Boolean = true,
        hasResume: Boolean = true,
        hasRoute: Boolean = true,
        saved: Boolean = false,
    ) = LaunchPolicy.decide(
        savedStateRestorable = saved,
        context = LaunchContext(
            startSetting = setting,
            resumeEnabled = resumeEnabled,
            autoplayResume = autoplay,
            hasResumableResume = hasResume,
            hasValidLastRoute = hasRoute,
        ),
    )

    @Test
    fun restoredStateHasHighestPriority() {
        assertEquals(LaunchAction.RESTORE_STATE, decide(StartDestination.HOME, saved = true))
        assertEquals(LaunchAction.RESTORE_STATE, decide(StartDestination.HISTORY, saved = true))
    }

    @Test
    fun legacyBehavesLike1033() {
        assertEquals(LaunchAction.RESUME, decide(StartDestination.LEGACY))
        assertEquals(LaunchAction.HOME_WITH_PROMPT, decide(StartDestination.LEGACY, autoplay = false))
        assertEquals(LaunchAction.HOME, decide(StartDestination.LEGACY, hasResume = false))
        assertEquals(LaunchAction.HOME, decide(StartDestination.LEGACY, resumeEnabled = false))
        assertEquals(LaunchAction.HOME, decide("unknown", hasResume = false))
        assertEquals(StartDestination.LEGACY, StartDestination.sanitize("broken"))
    }

    @Test
    fun explicitSectionsOverrideResumeAndPrompt() {
        assertEquals(LaunchAction.HOME, decide(StartDestination.HOME))
        assertEquals(LaunchAction.HOME, decide(StartDestination.HOME, autoplay = false))
        assertEquals(LaunchAction.SEARCH, decide(StartDestination.SEARCH))
        assertEquals(LaunchAction.HISTORY, decide(StartDestination.HISTORY))
        assertEquals(LaunchAction.FAVORITES, decide(StartDestination.FAVORITES))
        assertEquals(LaunchAction.LAST_ROUTE, decide(StartDestination.LAST_PAGE))
        assertEquals(LaunchAction.HOME, decide(StartDestination.LAST_PAGE, hasRoute = false))
    }

    @Test
    fun historyFallsBackHomeWhenResumeDisabledButKeepsSetting() {
        assertEquals(LaunchAction.HOME, decide(StartDestination.HISTORY, resumeEnabled = false))
        assertEquals(StartDestination.HISTORY, StartDestination.sanitize(StartDestination.HISTORY))
    }

    @Test
    fun cycleOrderIsStable() {
        val visited = ArrayList<String>()
        var current = StartDestination.LEGACY
        repeat(StartDestination.ALL.size) {
            visited.add(current)
            current = StartDestination.next(current)
        }
        assertEquals(StartDestination.ALL, visited)
        assertEquals(StartDestination.LEGACY, current)
    }
}
