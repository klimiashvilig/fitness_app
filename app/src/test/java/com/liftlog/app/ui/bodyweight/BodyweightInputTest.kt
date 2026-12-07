package com.liftlog.app.ui.bodyweight

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM coverage for the bodyweight entry boundary (Task 5, `LIFTLOG_TASK5_PROMPT.md` §4):
 * positive-finite weight parsing, strict local date/time parsing, exact local→UTC instant
 * conversion, and the documented daylight-saving resolution.
 *
 * The DST tests pin the standard `java.util.Calendar` semantics this app relies on
 * (America/Los_Angeles, 2026 transitions): a nonexistent local time (spring-forward gap)
 * resolves forward by the gap length, and a local time occurring twice (fall-back overlap)
 * resolves to the second (standard-time) occurrence. Android's libcore ships the same
 * `java.util.Calendar` semantics as the JDK.
 */
class BodyweightInputTest {

    private val pacific = TimeZone.getTimeZone("America/Los_Angeles")

    // ---- weight parsing ----

    @Test
    fun weightParsesPositiveFiniteValues() {
        assertEquals(82.5, (parseBodyweightWeightText("82.5") as BodyweightWeightParse.Valid).value, 0.0)
        assertEquals(70.0, (parseBodyweightWeightText(" 70 ") as BodyweightWeightParse.Valid).value, 0.0)
        assertEquals(0.1, (parseBodyweightWeightText("0.1") as BodyweightWeightParse.Valid).value, 0.0)
    }

    @Test
    fun weightRejectsZeroNegativeAndNonFinite() {
        assertTrue(parseBodyweightWeightText("0") is BodyweightWeightParse.Invalid)
        assertTrue(parseBodyweightWeightText("-3") is BodyweightWeightParse.Invalid)
        assertTrue(parseBodyweightWeightText("NaN") is BodyweightWeightParse.Invalid)
        assertTrue(parseBodyweightWeightText("Infinity") is BodyweightWeightParse.Invalid)
        assertTrue(parseBodyweightWeightText("abc") is BodyweightWeightParse.Invalid)
    }

    @Test
    fun emptyWeightIsExplicitlyEmpty() {
        assertEquals(BodyweightWeightParse.Empty, parseBodyweightWeightText("  "))
    }

    // ---- local date/time conversion ----

    @Test
    fun localDateTimeConvertsToTheExactInstant() {
        val millis = requireNotNull(localDateTimeToUtcMillis("2026-12-06", "07:30", pacific))
        // PST (UTC-8) in December: 07:30 local = 15:30 UTC.
        assertEquals("2026-12-06T15:30:00Z", java.time.Instant.ofEpochMilli(millis).toString())
        // Round trip: the stored instant formats back to the same local text.
        assertEquals("2026-12-06", formatLocalDateText(millis, pacific))
        assertEquals("07:30", formatLocalTimeText(millis, pacific))
    }

    @Test
    fun irregularTimesArePreservedToTheMinute() {
        val millis = requireNotNull(localDateTimeToUtcMillis("2026-03-15", "23:59", pacific))
        assertEquals(0L, millis % 60_000) // whole minutes; seconds/millis are never invented
    }

    @Test
    fun malformedInputIsRejected() {
        assertNull(localDateTimeToUtcMillis("2026-12-6", "07:30", pacific)) // not zero-padded
        assertNull(localDateTimeToUtcMillis("2026-12-06", "7:30", pacific))
        assertNull(localDateTimeToUtcMillis("2026-12-06", "24:00", pacific)) // hour out of range
        assertNull(localDateTimeToUtcMillis("2026-12-06", "07:60", pacific)) // minute out of range
        assertNull(localDateTimeToUtcMillis("", "07:30", pacific))
        assertNull(localDateTimeToUtcMillis("2026-12-06", "", pacific))
    }

    @Test
    fun invalidCalendarDatesAreRejectedNotRolledOver() {
        // February 30 must be rejected — a lenient calendar would roll it to March 2.
        assertNull(localDateTimeToUtcMillis("2026-02-30", "07:30", pacific))
        assertNull(localDateTimeToUtcMillis("2026-13-01", "07:30", pacific))
    }

    @Test
    fun dstGapResolvesForwardByTheGapLength() {
        // 2026-03-08 02:30 does not exist in America/Los_Angeles (02:00 → 03:00 jump).
        // Documented behavior: the instant the clock jumps to (03:30 PDT) is stored.
        val millis = requireNotNull(localDateTimeToUtcMillis("2026-03-08", "02:30", pacific))
        assertEquals("2026-03-08T10:30:00Z", java.time.Instant.ofEpochMilli(millis).toString())
        // The stored instant is a real local time: it formats back to 03:30, not 02:30.
        assertEquals("03:30", formatLocalTimeText(millis, pacific))
    }

    @Test
    fun dstOverlapResolvesToTheSecondOccurrence() {
        // 2026-11-01 01:30 occurs twice in America/Los_Angeles (PDT then PST).
        // Documented behavior: the second (standard-time, PST = UTC-8) occurrence is stored.
        val millis = requireNotNull(localDateTimeToUtcMillis("2026-11-01", "01:30", pacific))
        assertEquals("2026-11-01T09:30:00Z", java.time.Instant.ofEpochMilli(millis).toString())
    }

    @Test
    fun inputFormattingRoundTripsTheStoredInstant() {
        val instant = requireNotNull(localDateTimeToUtcMillis("2026-07-04", "18:45", pacific))
        assertEquals("2026-07-04", formatLocalDateText(instant, pacific))
        assertEquals("18:45", formatLocalTimeText(instant, pacific))
    }

    // ---- input rendering ----

    @Test
    fun storedWeightRendersWithoutTrailingZero() {
        assertEquals("82", formatBodyweightForInput(82.0))
        assertEquals("82.5", formatBodyweightForInput(82.5))
        assertEquals("82.35", formatBodyweightForInput(82.35))
    }

}