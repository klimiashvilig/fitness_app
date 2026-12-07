package com.liftlog.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.platform.app.InstrumentationRegistry
import com.liftlog.app.LiftLogApp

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

/** The test container wired into the running app (replaced per UI test class). */
internal fun liftLogAppUnderTest(): LiftLogApp =
    InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as LiftLogApp