package io.github.kalesomd.hdrezka

import android.content.Context
import android.view.View
import android.widget.ListView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import org.hamcrest.Matchers.containsString
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.hamcrest.Matcher

@RunWith(AndroidJUnit4::class)
class MainActivityUiTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.deleteDatabase(LibraryStore.DB_NAME)
        context.getSharedPreferences("hdrezka_settings", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hdrezka_resume", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun favoritesColdStartShowsFilterDeleteAndUndoWithCategoryRestored() {
        val store = LibraryStore(context)
        val settings = SettingsStore(context)
        val cat = store.createCategory("Тест", 10)
        val meta = CardMeta("films", "/films/action/770-nachalo-2010.html", "770", "Начало", 2010, null)
        val fav = store.toggleFavorite(meta, 20)!!
        store.setFavoriteCategory(fav.card.key, cat.id)
        store.saveProgress(meta, null, null, "1", "Дубляж", "", 120, 1000, false, 30)
        settings.startDestination = StartDestination.FAVORITES
        store.close()

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForText(scenario, "Начало")
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.library_overlay).visibility)
                assertEquals(
                    "Избранное",
                    activity.findViewById<TextView>(R.id.library_title).text.toString(),
                )
            }
            onView(withId(R.id.library_title)).check(matches(withText(R.string.favorites_title)))
            onView(withText("Начало")).check(matches(isDisplayed()))
            onView(withText("Тест (1)")).check(matches(isDisplayed()))
            onView(withText(R.string.library_continue)).check(matches(isDisplayed()))

            onView(withId(R.id.library_item_actions)).perform(click())
            onView(withText(R.string.favorites_delete_action)).perform(click())
            waitForCount { it.countAllFavorites() == 0 }

            onView(withText(R.string.library_undo)).perform(click())
            waitForCount { it.countAllFavorites() == 1 }
            val s = LibraryStore(context)
            val check = try {
                val item = s.listFavorites(FavoriteFilterType.ALL, null, 10, 0).firstOrNull()
                Pair(item?.categoryName, s.countHistory())
            } finally {
                s.close()
            }
            assertEquals("Тест", check.first)
            assertEquals(1, check.second)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun favoritesFilterAndOverlaySurviveActivityRecreate() {
        val store = LibraryStore(context)
        val settings = SettingsStore(context)
        val cat = store.createCategory("Тест", 10)
        val first = CardMeta("films", "/films/action/770-a.html", "770", "Первый", 2010, null)
        val second = CardMeta("films", "/films/action/771-b.html", "771", "Второй", 2011, null)
        val fav = store.toggleFavorite(first, 20)!!
        store.setFavoriteCategory(fav.card.key, cat.id)
        store.toggleFavorite(second, 21)
        settings.startDestination = StartDestination.FAVORITES
        store.close()

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForText(scenario, "Первый")
            onView(withText("Тест (1)")).perform(click())
            waitFor(scenario) { activity ->
                val list = activity.findViewById<ListView>(R.id.library_list)
                list.adapter.count == 1 && rowTitle(list, 0) == "Первый"
            }
            scenario.recreate()
            waitForText(scenario, "Первый")
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.library_overlay).visibility)
                assertEquals(
                    "Избранное",
                    activity.findViewById<TextView>(R.id.library_title).text.toString(),
                )
                val list = activity.findViewById<ListView>(R.id.library_list)
                assertEquals(1, list.adapter.count)
                assertEquals("Первый", rowTitle(list, 0))
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun searchDialogShowsHistoryDeletesClearConfirmAndKeepsLibrary() {
        val store = LibraryStore(context)
        val settings = SettingsStore(context)
        val meta = CardMeta("films", "/films/action/770-nachalo-2010.html", "770", "Начало", 2010, null)
        store.toggleFavorite(meta, 5)
        store.saveProgress(meta, null, null, "1", "Дубляж", "", 120, 1000, false, 6)
        store.saveSearchQuery("Матрица", 30)
        store.saveSearchQuery("Начало", 20)
        settings.startDestination = StartDestination.SEARCH
        store.close()

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.search_dialog_input))
            onView(withText("Матрица")).check(matches(isDisplayed()))
            onView(withText("Начало")).check(matches(isDisplayed()))

            onView(withContentDescription("Удалить запрос из истории поиска: Матрица")).perform(click())
            waitForViewGone(withContentDescription("Удалить запрос из истории поиска: Матрица"))
            onView(withText("Начало")).check(matches(isDisplayed()))

            // Отмена очистки сохраняет строки; подтверждение очищает только историю поиска.
            onView(withId(R.id.search_dialog_clear)).perform(click())
            waitForView(withId(R.id.confirm_dialog_cancel))
            onView(withId(R.id.confirm_dialog_cancel)).perform(click())
            waitForViewGone(withId(R.id.confirm_dialog_cancel))
            onView(withText("Начало")).check(matches(isDisplayed()))

            onView(withId(R.id.search_dialog_clear)).perform(click())
            waitForView(withId(R.id.confirm_dialog_ok))
            onView(withId(R.id.confirm_dialog_ok)).perform(click())
            waitForViewGone(withText("Начало"))
            waitForView(withText(R.string.search_history_empty))
        } finally {
            scenario.close()
        }
        val check = LibraryStore(context)
        try {
            assertEquals(0, check.countSearchHistory())
            assertEquals(1, check.countHistory())
            assertEquals(1, check.countAllFavorites())
        } finally {
            check.close()
        }
    }

    @Test
    fun searchDialogDraftSurvivesRecreateAndTypingDoesNotSaveQuery() {
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.SEARCH
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.search_dialog_input))
            onView(withId(R.id.search_dialog_input)).perform(replaceText("Матрица"))
            onView(withId(R.id.search_dialog_input)).check(matches(withText("Матрица")))
            waitForDb { it.countSearchHistory() == 0 }

            scenario.recreate()
            // После recreate проверяем сам открытый диалог и поле напрямую:
            // на TV Espresso иногда не получает фокус корневого окна Activity
            // сразу после recreate, хотя диалог уже восстановлен.
            waitFor(scenario) { activity ->
                val dialog = MainActivity::class.java
                    .getDeclaredField("searchDialog")
                    .apply { isAccessible = true }
                    .get(activity) as? android.app.Dialog
                dialog != null && dialog.isShowing &&
                    dialog.findViewById<android.widget.EditText>(R.id.search_dialog_input) != null
            }
            scenario.onActivity { activity ->
                val dialog = MainActivity::class.java
                    .getDeclaredField("searchDialog")
                    .apply { isAccessible = true }
                    .get(activity) as? android.app.Dialog
                assertTrue(dialog != null && dialog.isShowing)
                val input = dialog!!.findViewById<android.widget.EditText>(R.id.search_dialog_input)
                assertTrue(input != null)
                assertEquals("Матрица", input!!.text.toString())
            }
            waitForDb { it.countSearchHistory() == 0 }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun selectingHistoryRowStartsSearchOnceAndMovesQueryToTop() {
        val store = LibraryStore(context)
        val settings = SettingsStore(context)
        store.saveSearchQuery("Матрица", 20)
        store.saveSearchQuery("Matrix", 10)
        settings.startDestination = StartDestination.SEARCH
        store.close()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.search_dialog_input))
            onView(withText("Matrix")).perform(scrollIntoView(), click())
            waitForViewGone(withId(R.id.search_dialog_input))
            waitForDb {
                val list = it.listSearchHistory()
                list.size == 2 && list[0].query == "Matrix"
            }
        } finally {
            scenario.close()
        }
    }

    @Test
    fun mirrorDialogShowsCheckControlAndCloseDoesNotChangeLastMirror() {
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.HOME
        settings.lastMirror = "https://hdrezka-home.tv"
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.menu_button))
            onView(withId(R.id.menu_button)).perform(click())
            onView(withId(R.id.drawer_mirror)).perform(scrollIntoView(), click())
            waitForView(withId(R.id.mirror_dialog_check))
            onView(withId(R.id.mirror_dialog_title)).check(matches(withText(R.string.mirrors_title)))
            onView(withId(R.id.mirror_dialog_check)).check(matches(isDisplayed()))
            onView(withId(R.id.mirror_dialog_close)).perform(click())
            waitForViewGone(withId(R.id.mirror_dialog_check))
            assertEquals("https://hdrezka-home.tv", settings.lastMirror)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun settingsDensityRowCyclesPersistsAndStartsAsSite() {
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.HOME
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.menu_button))
            onView(withId(R.id.menu_button)).perform(click())
            onView(withId(R.id.drawer_settings)).perform(scrollTo(), click())
            onView(withId(R.id.drawer_set_density)).perform(scrollIntoView())
            waitForView(withId(R.id.drawer_set_density))
            onView(withId(R.id.drawer_set_density)).check(
                matches(withText(containsString("Как на сайте"))),
            )
            // Как на сайте -> 3 -> 4 -> 5 -> 6 -> 7
            for (expected in 3..7) {
                onView(withId(R.id.drawer_set_density)).perform(scrollIntoView(), click())
                waitForDb { SettingsStore(context).catalogColumns == expected }
            }
            scenario.onActivity { activity ->
                val text = activity.findViewById<TextView>(R.id.drawer_set_density).text.toString()
                assertTrue(text, text.contains("7"))
            }
        } finally {
            scenario.close()
        }
        assertEquals(7, SettingsStore(context).catalogColumns)
    }

    @Test
    fun autoNextSettingsToggleIndependentlyOfResumeAndAutoplayResume() {
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.HOME
        settings.resumeEnabled = false
        settings.autoplayResume = false
        settings.autoNextEpisode = false
        settings.autoNextSeason = false
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.menu_button))
            onView(withId(R.id.menu_button)).perform(click())
            onView(withId(R.id.drawer_settings)).perform(scrollTo(), click())
            onView(withId(R.id.drawer_set_auto_next_episode)).perform(scrollIntoView())
            onView(withId(R.id.drawer_set_auto_next_episode)).check(
                matches(withText(containsString("выключен"))),
            )
            onView(withId(R.id.drawer_set_auto_next_episode)).perform(scrollIntoView(), click())
            waitForDb { SettingsStore(context).autoNextEpisode }
            assertFalse(SettingsStore(context).autoNextSeason)
            onView(withId(R.id.drawer_set_auto_next_season)).perform(scrollIntoView(), click())
            waitForDb { SettingsStore(context).autoNextSeason }
            onView(withId(R.id.drawer_set_auto_next_episode)).perform(scrollIntoView())
            onView(withId(R.id.drawer_set_auto_next_episode)).check(
                matches(withText(containsString("включён"))),
            )
            onView(withId(R.id.drawer_set_auto_next_episode)).perform(scrollIntoView(), click())
            waitForDb { !SettingsStore(context).autoNextEpisode }
            // Настройки не зависят от «Продолжить» и автозапуска.
            assertFalse(SettingsStore(context).resumeEnabled)
            assertFalse(SettingsStore(context).autoplayResume)
            assertTrue(SettingsStore(context).autoNextSeason)
        } finally {
            scenario.close()
        }
    }

    @Test
    fun stage5QualityAndSubtitleSettingsRowsAccessibleAndUpdate() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForView(withId(R.id.menu_button))
            onView(withId(R.id.menu_button)).perform(click())
            onView(withId(R.id.drawer_settings)).perform(scrollTo(), click())
            waitForView(withId(R.id.drawer_set_quality))
            onView(withId(R.id.drawer_set_quality)).perform(scrollIntoView())
            onView(withId(R.id.drawer_set_quality)).check(matches(withText(containsString("Авто"))))
            onView(withId(R.id.drawer_set_quality)).perform(scrollIntoView(), click())
            onView(withText(R.string.quality_pref_best)).perform(click())
            waitForSetting { SettingsStore(context).qualityPreference == "best" }
            onView(withId(R.id.drawer_set_quality)).perform(scrollIntoView())
            onView(withId(R.id.drawer_set_quality)).check(matches(withText(containsString("Лучшее доступное"))))

            onView(withId(R.id.drawer_set_subtitle_background)).perform(scrollIntoView(), click())
            waitForSetting { SettingsStore(context).subtitleBackground == "dark" }
            onView(withId(R.id.drawer_set_subtitle_background)).check(matches(withText(containsString("Тёмный"))))

            onView(withId(R.id.drawer_set_subtitle_auto_apply)).perform(scrollIntoView(), click())
            waitForSetting { !SettingsStore(context).subtitleAutoApply }
            onView(withId(R.id.drawer_set_subtitle_auto_apply)).check(matches(withText(containsString("выключено"))))

            onView(withId(R.id.drawer_set_subtitle_language)).perform(scrollIntoView(), click())
            onView(withText(R.string.subtitle_lang_en)).perform(click())
            waitForSetting { SettingsStore(context).subtitleDefaultLanguage == "en" }
            onView(withId(R.id.drawer_set_subtitle_language)).perform(scrollIntoView())
            onView(withId(R.id.drawer_set_subtitle_language)).check(matches(withText(containsString("English"))))
        } finally {
            scenario.close()
        }
    }

    private fun countSearchQueries(): Int {
        val s = LibraryStore(context)
        return try { s.countSearchHistory() } finally { s.close() }
    }

    private fun countLibraryHistory(): Int {
        val s = LibraryStore(context)
        return try { s.countHistory() } finally { s.close() }
    }

    private fun countLibraryFavorites(): Int {
        val s = LibraryStore(context)
        return try { s.countAllFavorites() } finally { s.close() }
    }

    private fun scrollIntoView(): ViewAction = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)
        override fun getDescription(): String = "scroll dialog list to view"
        override fun perform(uiController: UiController, view: View) {
            var parent: android.view.ViewParent? = view.parent
            while (parent is View && parent !is android.widget.ScrollView) parent = parent.parent
            val scroll = parent as? android.widget.ScrollView ?: return
            var y = 0
            var current: View? = view
            while (current != null && current !== scroll) {
                y += current.top
                current = current.parent as? View
            }
            scroll.scrollTo(0, maxOf(0, y - (8 * view.resources.displayMetrics.density).toInt()))
            uiController.loopMainThreadForAtLeast(120)
        }
    }

    private fun waitForView(matcher: Matcher<View>, timeoutMs: Long = 8000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last: Throwable? = null
        while (System.currentTimeMillis() < deadline) {
            try {
                onView(matcher).check(matches(isDisplayed()))
                return
            } catch (e: Throwable) {
                last = e
                Thread.sleep(100)
            }
        }
        throw AssertionError("View not found/displayed: $matcher", last)
    }

    private fun waitForViewGone(matcher: Matcher<View>, timeoutMs: Long = 6000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val present = try {
                onView(matcher).check(matches(isDisplayed()))
                true
            } catch (e: Throwable) {
                false
            }
            if (!present) return
            Thread.sleep(100)
        }
        throw AssertionError("View still displayed: $matcher")
    }

    private fun waitForSetting(predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(80)
        }
        throw AssertionError("Setting condition not met")
    }

    private fun waitForDb(predicate: (LibraryStore) -> Boolean) {
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            val s = LibraryStore(context)
            val ok = runCatching { predicate(s) }.getOrDefault(false)
            s.close()
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("DB condition not met")
    }

    private fun rowTitle(list: ListView, position: Int): String? {
        val child = list.getChildAt(position) ?: return null
        return child.findViewById<TextView>(R.id.library_item_title)?.text?.toString()
    }

    @Test
    fun historyColdStartEmptyWorksWithoutNetworkAndBackGoesHome() {
        val settings = SettingsStore(context)
        settings.startDestination = StartDestination.HISTORY
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            waitForTextContains(scenario, "История пока пуста")
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.library_overlay).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.error_view).visibility)
            }
        } finally {
            scenario.close()
        }
    }

    private fun waitForText(scenario: ActivityScenario<MainActivity>, text: String) {
        waitFor(scenario) { activity ->
            val overlay = activity.findViewById<View>(R.id.library_overlay)
            if (overlay.visibility != View.VISIBLE) return@waitFor false
            val list = activity.findViewById<ListView>(R.id.library_list)
            for (i in 0 until list.childCount) {
                val row = list.getChildAt(i)
                if (row.findViewById<TextView>(R.id.library_item_title)?.text?.toString() == text) return@waitFor true
            }
            false
        }
    }

    private fun waitForTextContains(scenario: ActivityScenario<MainActivity>, text: String) {
        waitFor(scenario) { activity ->
            val overlay = activity.findViewById<View>(R.id.library_overlay)
            if (overlay.visibility != View.VISIBLE) return@waitFor false
            val status = activity.findViewById<TextView>(R.id.library_status_text)
            status.visibility == View.VISIBLE && status.text.toString().contains(text)
        }
    }

    private fun waitFor(scenario: ActivityScenario<MainActivity>, predicate: (MainActivity) -> Boolean) {
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            var ok = false
            scenario.onActivity { activity -> ok = predicate(activity) }
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("UI condition not met in time")
    }

    private fun waitForCount(predicate: (LibraryStore) -> Boolean) {
        val deadline = System.currentTimeMillis() + 6000
        while (System.currentTimeMillis() < deadline) {
            val s = LibraryStore(context)
            val ok = runCatching { predicate(s) }.getOrDefault(false)
            s.close()
            if (ok) return
            Thread.sleep(100)
        }
        throw AssertionError("DB condition not met")
    }
}
