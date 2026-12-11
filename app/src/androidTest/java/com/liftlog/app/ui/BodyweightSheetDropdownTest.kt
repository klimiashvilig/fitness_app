package com.liftlog.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.liftlog.app.AppContainer
import com.liftlog.app.MainActivity
import com.liftlog.app.data.db.TestDatabaseHarness
import com.liftlog.app.domain.model.BodyweightMeasurement
import com.liftlog.app.domain.model.POUNDS_PER_KILOGRAM
import com.liftlog.app.domain.model.WeightUnit
import com.liftlog.app.ui.bodyweight.daysInMonth
import com.liftlog.app.ui.bodyweight.localDateParts
import com.liftlog.app.ui.bodyweight.localDateTimeToUtcMillis
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumentation coverage for the bodyweight add/edit sheet's new input controls: the
 * in-field kg/lb unit selector (typed text is CONVERTED on a unit switch, never reset), the
 * year/month/day dropdowns (an impossible date can never be built; the day clamps when the
 * month shrinks), and the typed HH:mm time field (unchanged). Runs through the real app on
 * the isolated harness database; every persisted assertion re-reads the repository.
 */
@RunWith(AndroidJUnit4::class)
class BodyweightSheetDropdownTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    companion object {
        private lateinit var harness: TestDatabaseHarness

        @BeforeClass
        @JvmStatic
        fun setUpIsolatedContainer() {
            val app = liftLogAppUnderTest()
            harness = TestDatabaseHarness.forContext("bodyweight_sheet_dropdowns")
            app.replaceContainerForTesting(AppContainer(app, harness.databaseName, harness.keyProvider()))
        }

        @AfterClass
        @JvmStatic
        fun tearDownIsolatedContainer() {
            harness.cleanup()
        }
    }

    @Before
    fun resetWorkspace() {
        runBlocking {
            bodyweightRepository().getMeasurements()
                .forEach { bodyweightRepository().deleteMeasurement(it.measurementId) }
            settingsRepository().setWeightUnit(WeightUnit.KG)
        }
    }

    @After
    fun resetWeightUnit() {
        // The unit selector tests switch the app-wide preference — restore kilograms so no
        // later test class inherits pounds.
        runBlocking { settingsRepository().setWeightUnit(WeightUnit.KG) }
    }

    @Test
    fun savingChosenYearMonthDayAndTimeStoresThatLocalInstant() {
        openAddSheet()
        composeRule.setFieldText("bodyweight_weight_input", "82.5")
        composeRule.selectDropdownOption("bodyweight_year", "2025")
        composeRule.selectDropdownOption("bodyweight_month", "2")
        // February 2025 has exactly 28 days — day 29 is not even offered.
        composeRule.onNodeWithTag("bodyweight_day_option_29").assertDoesNotExist()
        composeRule.selectDropdownOption("bodyweight_day", "28")
        composeRule.setFieldText("bodyweight_time_input", "07:15")
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val stored = runBlocking { bodyweightRepository().getMeasurements() }.single()
        assertEquals(82.5, stored.weightKg, 0.0)
        assertEquals(
            requireNotNull(localDateTimeToUtcMillis("2025-02-28", "07:15")),
            stored.measuredAt,
        )
    }

    @Test
    fun shrinkingTheMonthClampsAnOverflowingDay() {
        openAddSheet()
        composeRule.setFieldText("bodyweight_weight_input", "80")
        // March always has 31 days: day 31 is selectable, then February must clamp it.
        composeRule.selectDropdownOption("bodyweight_month", "3")
        composeRule.selectDropdownOption("bodyweight_day", "31")
        composeRule.selectDropdownOption("bodyweight_month", "2")
        composeRule.setFieldText("bodyweight_time_input", "06:30")
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val stored = runBlocking { bodyweightRepository().getMeasurements() }.single()
        val (year, month, day) = localDateParts(stored.measuredAt)
        assertEquals(2, month)
        // The kept year is whatever the sheet defaulted to (today's local year).
        assertEquals(year, currentLocalYear())
        assertEquals(daysInMonth(year, 2), day)
    }

    @Test
    fun editingPreselectsTheStoredDateAndAnUnchangedSaveKeepsTheInstant() {
        val originalInstant = requireNotNull(localDateTimeToUtcMillis("2025-11-20", "06:00"))
        val seeded = runBlocking {
            bodyweightRepository().saveMeasurement(
                BodyweightMeasurement("", originalInstant, 80.0, null, "seed", 0L, 0L),
            )
        }
        composeRule.onNodeWithText("Progress").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_edit_0")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.scrollUntilVisible("bodyweight_edit_0", "progress_list")
        composeRule.onNodeWithTag("bodyweight_edit_0").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isNotEmpty()
        }
        // The dropdowns are preselected from the stored instant's LOCAL y/m/d.
        composeRule.awaitCondition {
            dropdownShows("bodyweight_year", "2025") &&
                dropdownShows("bodyweight_month", "Nov") &&
                dropdownShows("bodyweight_day", "20")
        }
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        composeRule.awaitCondition {
            runBlocking { bodyweightRepository().getMeasurement(seeded.measurementId) }
                ?.weightKg == 80.0
        }
        val edited = runBlocking { bodyweightRepository().getMeasurement(seeded.measurementId) }!!
        assertEquals("An unchanged save keeps the stored instant", originalInstant, edited.measuredAt)
        assertEquals(seeded.measurementId, edited.measurementId)
    }

    @Test
    fun unitSelectorDeclaresTheTypedUnitAndNeverConvertsTheDigits() {
        openAddSheet()
        // Switch to pounds FIRST, then type 180 lb: storage is the exact canonical kilogram
        // value of the number typed UNDER the lb selector.
        composeRule.onNodeWithTag("bodyweight_weight_unit").performClick()
        composeRule.onNodeWithTag("bodyweight_weight_unit_option_lb").performClick()
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("bodyweight_weight_unit").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .any { it.text.startsWith("lb") }
        }
        composeRule.setFieldText("bodyweight_weight_input", "180")
        composeRule.setFieldText("bodyweight_time_input", "07:00")
        composeRule.onNodeWithTag("bodyweight_save").performClick()

        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_row_0")).fetchSemanticsNodes().isNotEmpty()
        }
        val stored = runBlocking { bodyweightRepository().getMeasurements() }.single()
        val expectedKg = 180.0 / POUNDS_PER_KILOGRAM
        assertEquals(expectedKg, stored.weightKg, 1e-6)

        // The selector DECLARES the unit of the typed number; flipping it NEVER converts the
        // digits: with "70" typed under kg, flipping to lb leaves the field showing "70" —
        // the number now declares itself as 70 lb.
        openAddSheet(navigateToProgress = false)
        composeRule.onNodeWithTag("bodyweight_weight_unit").performClick()
        composeRule.onNodeWithTag("bodyweight_weight_unit_option_kg").performClick()
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("bodyweight_weight_unit").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .any { it.text.startsWith("kg") }
        }
        composeRule.setFieldText("bodyweight_weight_input", "70")
        composeRule.onNodeWithTag("bodyweight_weight_unit").performClick()
        composeRule.onNodeWithTag("bodyweight_weight_unit_option_lb").performClick()
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("bodyweight_weight_unit").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .any { it.text.startsWith("lb") }
        }
        assertEquals("70", fieldText("bodyweight_weight_input"))
        // Flipping back leaves the digits untouched as well.
        composeRule.onNodeWithTag("bodyweight_weight_unit").performClick()
        composeRule.onNodeWithTag("bodyweight_weight_unit_option_kg").performClick()
        composeRule.awaitCondition {
            composeRule.onNodeWithTag("bodyweight_weight_unit").fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text]
                .any { it.text.startsWith("kg") }
        }
        assertEquals("70", fieldText("bodyweight_weight_input"))
    }

    // ---- helpers ----

    private fun bodyweightRepository() = liftLogAppUnderTest().container.bodyweightRepository

    private fun settingsRepository() = liftLogAppUnderTest().container.settingsRepository

    private fun openAddSheet(navigateToProgress: Boolean = true) {
        if (navigateToProgress) {
            composeRule.onNodeWithText("Progress").performClick()
        }
        composeRule.scrollUntilVisible("bodyweight_add", "progress_list")
        composeRule.onNodeWithTag("bodyweight_add").performClick()
        composeRule.awaitCondition {
            composeRule.onAllNodes(hasTestTag("bodyweight_editor")).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("bodyweight_editor").assertIsDisplayed()
    }

    private fun currentLocalYear(): Int {
        val calendar = Calendar.getInstance(TimeZone.getDefault())
        return calendar.get(Calendar.YEAR)
    }

    private fun fieldText(tag: String): String =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text

    /** Read-only dropdowns still expose their selected value through editable-text semantics. */
    private fun dropdownShows(tag: String, expected: String): Boolean =
        runCatching {
            composeRule.onNodeWithTag(tag).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.EditableText].text == expected
        }.getOrDefault(false)

}