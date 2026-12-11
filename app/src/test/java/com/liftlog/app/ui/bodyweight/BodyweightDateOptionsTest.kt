package com.liftlog.app.ui.bodyweight

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bodyweight sheet's date dropdown helpers: month lengths (incl. leap years), day
 * clamping, the year option span, and the y/m/d → instant overload delegating to the exact
 * same validation and DST semantics as the validated `yyyy-MM-dd` string path.
 */
class BodyweightDateOptionsTest {

    @Test
    fun monthLengthsFollowTheGregorianRulesIncludingLeapYears() {
        assertEquals(29, daysInMonth(2024, 2)) // divisible by 4 → leap
        assertEquals(29, daysInMonth(2000, 2)) // divisible by 400 → leap
        assertEquals(28, daysInMonth(2100, 2)) // divisible by 100, not 400 → common
        assertEquals(28, daysInMonth(2023, 2))
        assertEquals(31, daysInMonth(2025, 1))
        assertEquals(30, daysInMonth(2025, 4))
    }

    @Test
    fun clampDayPullsAnOverflowingDayIntoTheNewMonth() {
        assertEquals(28, clampDay(2025, 2, 31)) // Mar 31 → Feb 28
        assertEquals(29, clampDay(2024, 2, 31)) // leap year → Feb 29
        assertEquals(30, clampDay(2025, 4, 31))
        assertEquals(15, clampDay(2025, 2, 15)) // already valid: untouched
        assertEquals(1, clampDay(2025, 2, 0)) // never below 1
    }

    @Test
    fun yearSpanIsTwentyYearsDescendingPlusAnOutsideSelectedYear() {
        val span = yearOptions(2026, 2020)
        assertEquals(2026, span.first())
        assertEquals(2006, span.last())
        assertEquals(21, span.size)
        assertTrue(span == span.sortedDescending())

        // An old record's year outside the span is still offered, list stays ordered.
        val withOld = yearOptions(2026, 1998)
        assertEquals(1998, withOld.last()) // descending list: an older year sits at the end
        assertEquals(22, withOld.size)
        assertEquals(withOld, withOld.sortedDescending())
        // A future year is offered above the current year.
        val withFuture = yearOptions(2026, 2027)
        assertEquals(2027, withFuture.first())
        assertEquals(22, withFuture.size)
    }

    @Test
    fun dropdownOverloadProducesTheSameInstantAsTheDateStringPath() {
        val tz = TimeZone.getTimeZone("UTC")
        val fromParts = localDateTimeToUtcMillis(2026, 12, 6, "07:30", tz)
        val fromText = localDateTimeToUtcMillis("2026-12-06", "07:30", tz)
        assertEquals(fromText, fromParts)

        // DST semantics are the delegated function's: a spring-forward gap time resolves
        // exactly as the typed-field path documents (2026-03-29 02:30 does not exist in Europe/Berlin).
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        assertEquals(
            localDateTimeToUtcMillis("2026-03-29", "02:30", berlin),
            localDateTimeToUtcMillis(2026, 3, 29, "02:30", berlin),
        )
    }

    @Test
    fun dropdownOverloadStillRejectsBadTimeAndImpossibleDate() {
        val tz = TimeZone.getTimeZone("UTC")
        assertNull(localDateTimeToUtcMillis(2025, 2, 30, "07:30", tz)) // February 30
        assertNull(localDateTimeToUtcMillis(2025, 13, 1, "07:30", tz)) // month 13
        assertNull(localDateTimeToUtcMillis(2025, 6, 1, "25:00", tz)) // bad time
        assertNull(localDateTimeToUtcMillis(2025, 6, 1, "nonsense", tz))
    }

    @Test
    fun localDatePartsReadsYearMonthDayFromAnInstant() {
        val tz = TimeZone.getTimeZone("UTC")
        val instant = requireNotNull(localDateTimeToUtcMillis("2026-12-06", "07:30", tz))
        assertEquals(Triple(2026, 12, 6), localDateParts(instant, tz))
    }
}