package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.LiftLogApp
import kotlinx.coroutines.cancel

/**
 * Shared helpers for the Task 3 Compose UI tests.
 *
 * Isolation model: each UI test class replaces the [LiftLogApp] container in its
 * `@BeforeClass` (which runs before the activity-launching rule of the first test) with an
 * [com.liftlog.app.AppContainer] backed by a [com.liftlog.app.data.db.TestDatabaseHarness]
 * database + key material. The production database is never opened by UI tests, and tests
 * never assume pre-existing rows (unique-name markers + repository-level assertions).
 */

/**
 * Waits until [text] is present in the semantics tree (DB-backed lists load async). The
 * generous default covers cold-start on slow emulators (API 24 first DB open + schema
 * creation + catalog seeding + list composition measured > 10 s under swiftshader).
 */
internal fun ComposeTestRule.awaitText(text: String, timeoutMillis: Long = 30_000) {
    waitUntil(timeoutMillis = timeoutMillis) {
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
}

/** Same generous-timeout [waitUntil] for arbitrary conditions (default 30 s). */
internal fun ComposeTestRule.awaitCondition(timeoutMillis: Long = 30_000, condition: () -> Boolean) {
    waitUntil(timeoutMillis = timeoutMillis) { condition() }
}

/**
 * Scrolls the tagged lazy container until [text] is actually DISPLAYED, using the container's
 * scroll semantics. [scrollToText] cannot be used for targets below the fold: a composed-but-
 * clipped node satisfies its text query, so it stops scrolling before the node is reachable —
 * the scroll-semantics path guarantees the item is scrolled into the viewport.
 */
internal fun ComposeTestRule.scrollListToText(text: String, containerTag: String) {
    awaitCondition {
        onAllNodesWithTag(containerTag).fetchSemanticsNodes().isNotEmpty()
    }
    onNodeWithTag(containerTag).performScrollToNode(hasText(text))
    onNodeWithText(text).assertIsDisplayed()
}

/**
 * Waits until some node tagged [tag] carries a [SemanticsProperties.ContentDescription]
 * containing [substring]. Asserting a status label directly after a repository-state wait
 * races recomposition: the data can be committed before the label re-renders, so UI-label
 * assertions after data waits must poll the label itself.
 */
internal fun ComposeTestRule.awaitContentDescriptionContains(
    tag: String,
    substring: String,
    timeoutMillis: Long = 30_000,
) {
    waitUntil(timeoutMillis = timeoutMillis) {
        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() &&
            runCatching {
                onNodeWithTag(tag).fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription]
                    .any { it.contains(substring) }
            }.getOrDefault(false)
    }
}

/**
 * Focus-safe, verified field replacement: click (focus) → clear → type → verify the field's
 * [SemanticsProperties.EditableText] actually equals [text], retrying on mismatch.
 *
 * Why verified: on the slow API 24 emulator, injected keys can be silently dropped by
 * transient "inactive InputConnection" races (sheet animations / IME settling), which made
 * unverified typing flaky. Retrying until the value is confirmed keeps the tests honest on
 * both emulators. Passing "" clears the field (verified empty).
 */
internal fun ComposeTestRule.setFieldText(tag: String, text: String, attempts: Int = 6) {
    var lastValue: String? = null
    repeat(attempts) {
        // Transient IME/animation races can throw or silently drop injected keys on slow
        // emulators; every attempt is self-verifying and retried.
        runCatching {
            // A field can also be missing entirely for a moment on a cold first screen:
            // the top bar composes before the scrollable content (seen on the exercise
            // editor's first test of a class). Wait for the node instead of burning the
            // whole attempt budget instantly on not-found exceptions.
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag(tag).performClick()
            onNodeWithTag(tag).performTextClearance()
            if (text.isNotEmpty()) {
                onNodeWithTag(tag).performTextInput(text)
            }
            waitUntil(timeoutMillis = 3_000) {
                lastValue = onNodeWithTag(tag).fetchSemanticsNode()
                    .config[SemanticsProperties.EditableText].text
                lastValue == text
            }
        }
        if (lastValue == text) return
    }
    throw AssertionError("Field '$tag' never reached '$text' (last observed: '$lastValue')")
}

/**
 * Selects a dropdown option: opens the [LiftLogDropdown] field ([fieldTag]), scrolls the menu
 * (`"${fieldTag}_menu"`) until the option tagged `"$'{fieldTag}_option_$'{optionKey}"` is
 * laid out, and clicks it. Dropdown menus can be long (rep counts, calendar years), so the
 * scroll is mandatory, not opportunistic — items outside the menu's visible area report an
 * empty rect and cannot be clicked reliably.
 */
internal fun ComposeTestRule.selectDropdownOption(fieldTag: String, optionKey: String) {
    val optionTag = "${fieldTag}_option_$optionKey"
    val menuTag = "${fieldTag}_menu"

    // Open the menu; each field click TOGGLES it, so stop as soon as it is up.
    var open = false
    repeat(4) {
        if (open) return@repeat
        onNodeWithTag(fieldTag).performClick()
        runCatching { waitUntil(2_000) { onAllNodes(hasTestTag(menuTag)).fetchSemanticsNodes().isNotEmpty() } }
        open = onAllNodes(hasTestTag(menuTag)).fetchSemanticsNodes().isNotEmpty()
    }
    check(open) { "Dropdown menu '$menuTag' never opened" }

    // Scroll the option into the menu's visible area, then verify it has a real rect.
    onNodeWithTag(menuTag).performScrollToNode(hasTestTag(optionTag))
    waitForIdle()
    val bounds = onAllNodes(hasTestTag(optionTag)).fetchSemanticsNodes().firstOrNull()?.boundsInWindow
    check(bounds != null && !bounds.isEmpty) { "Option '$optionKey' never got a visible rect in menu '$menuTag'" }
    onNodeWithTag(optionTag).performClick()
    waitForIdle()
}

/**
 * Scrolls the screen's primary scrollable container until [text] is composed.
 *
 * [containerTag] selects the list container explicitly (testTag on the screen's LazyColumn)
 * when the screen has more than one scrollable — e.g. the exercise editor's category/type
 * chip rows are also scrollable, and an untagged `hasScrollAction()` query is ambiguous
 * there. Omit it only on single-scrollable screens (Settings, Train, routine editor).
 */
internal fun ComposeTestRule.scrollToText(text: String, containerTag: String? = null) {
    repeat(8) {
        if (onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()) return
        val container = if (containerTag != null) {
            onNodeWithTag(containerTag)
        } else {
            onNode(hasScrollAction())
        }
        container.performTouchInput { swipeUp() }
        waitForIdle()
    }
    onNodeWithText(text).assertIsDisplayed()
}

/**
 * Scrolls the scrollable tagged [containerTag] until the node tagged [tag] is actually
 * displayed — not merely composed. Content inside a non-lazy scrollable (the slot-defaults
 * sheet's Column) is composed even when clipped outside the viewport, and composed-but-clipped
 * nodes cannot receive taps, so presence checks are not enough on small screens.
 */
internal fun ComposeTestRule.scrollUntilVisible(tag: String, containerTag: String, swipes: Int = 8) {
    repeat(swipes) {
        if (runCatching { onNodeWithTag(tag).assertIsDisplayed() }.isSuccess) return
        onNodeWithTag(containerTag).performTouchInput { swipeUp() }
        waitForIdle()
    }
    onNodeWithTag(tag).assertIsDisplayed()
}

/**
 * Chooses an exercise in an OPEN picker sheet: types [query] into the search field, scrolls
 * the picker list until the row whose text is exactly [rowText] is visible, then taps it. The
 * scroll matters: the result list is lazy and capped — a row further down the list is not
 * composed until it is scrolled into view, and a tap on a non-composed row is lost.
 */
internal fun ComposeTestRule.pickExerciseFromOpenPicker(query: String, rowText: String) {
    setFieldText("picker_search", query)
    awaitCondition {
        onAllNodes(hasTestTag("picker_list")).fetchSemanticsNodes().isNotEmpty()
    }
    onNodeWithTag("picker_list").performScrollToNode(hasText(rowText))
    onNodeWithText(rowText).performClick()
}

/**
 * Confirms the "Set up exercise" step the live-workout picker shows after a pick (or after
 * creating a custom exercise). [setCount] chooses the dropdown option; the setup sheet then
 * confirms with its current targets and the sheet leaves the tree.
 */
internal fun ComposeTestRule.confirmExerciseSetup(setCount: String? = null) {
    awaitCondition {
        onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isNotEmpty()
    }
    if (setCount != null) {
        selectDropdownOption("setup_sets", setCount)
    }
    onNodeWithTag("setup_confirm").performClick()
    awaitCondition {
        onAllNodesWithTag("setup_confirm").fetchSemanticsNodes().isEmpty()
    }
}

/**
 * Confirms the workout-name dialog the Train screen shows before starting an empty workout
 * (or the live workout's rename dialog — same field and confirm tag). [name] replaces the
 * field text when given; confirming without typing leaves whatever the dialog was prefilled
 * with (blank for start, the current name for rename).
 */
internal fun ComposeTestRule.confirmWorkoutNameDialog(name: String? = null) {
    awaitCondition {
        onAllNodesWithTag("workout_name_confirm").fetchSemanticsNodes().isNotEmpty()
    }
    if (name != null) {
        setFieldText("workout_name_input", name)
    }
    onNodeWithTag("workout_name_confirm").performClick()
}

/**
 * Opens the individual set rows of exercise [exerciseIndex]: an exercise whose working-set
 * channels are uniform opens in the exercise-level SUMMARY view, where the per-set controls
 * do not exist yet, so per-set tests tap "Show individual sets" first. A no-op when the rows
 * are already composed (a mixed session opens expanded by default).
 */
internal fun ComposeTestRule.expandSets(exerciseIndex: Int) {
    val toggleTag = "exercise_toggle_sets_$exerciseIndex"
    awaitCondition {
        onAllNodesWithTag(toggleTag).fetchSemanticsNodes().isNotEmpty()
    }
    if (onAllNodesWithTag("set_row_${exerciseIndex}_0").fetchSemanticsNodes().isEmpty()) {
        scrollUntilVisible(toggleTag, "workout_list")
        onNodeWithTag(toggleTag).performClick()
        awaitCondition {
            onAllNodesWithTag("set_row_${exerciseIndex}_0").fetchSemanticsNodes().isNotEmpty()
        }
    }
}

/** The test container wired into the running app (replaced per UI test class). */
internal fun liftLogAppUnderTest(): LiftLogApp =
    InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as LiftLogApp
/**
 * Registry for ViewModels constructed MANUALLY by a test (instead of through a
 * ViewModelProvider). The Android framework only clears provider-managed ViewModels —
 * a manually constructed [androidx.lifecycle.ViewModel] is never cleared, so its
 * `viewModelScope` coroutines (debounced weight commits, `load`/`reload` database reads,
 * exit-lock polling) keep running after the test ends and even after the test class's
 * harness database is deleted in `@AfterClass`. An orphaned coroutine then queries a
 * deleted database file and the resulting uncaught exception is attributed to whatever
 * LATER test class happens to be running (surfaced in Task 6 as a spurious
 * "no such table: exercises" failure in Task6UiTest after Task 5 classes ran first).
 *
 * Every manually constructed ViewModel must be created through [create] and released from
 * an `@After` method via [releaseAll], which cancels its scope while its harness database
 * is still alive.
 */
internal class ManualViewModelRegistry {
    private val viewModels = mutableListOf<androidx.lifecycle.ViewModel>()

    fun <T : androidx.lifecycle.ViewModel> create(factory: () -> T): T =
        factory().also { viewModels += it }

    fun releaseAll() {
        viewModels.forEach { it.viewModelScope.cancel() }
        viewModels.clear()
    }
}
