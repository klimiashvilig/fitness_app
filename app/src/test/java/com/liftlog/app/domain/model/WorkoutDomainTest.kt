package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Task 4 pure domain rules (plan §7): prefill semantics, finish-summary counting, duration
 * handling, and target-range resolution. Pure Kotlin, so these are covered without Android.
 */
class WorkoutDomainTest {

    @Test
    fun prefillFillsOnlyBlankFieldsAndNeverTouchesResults() {
        val existing = listOf(
            set(setId = "s1", setNumber = 1, weightKg = 80.0, actualReps = 5, targetMin = 6, targetMax = 8),
            set(setId = "s2", setNumber = 2, weightKg = null),
            set(setId = "s3", setNumber = 3, weightKg = 60.0, isCompleted = true),
        )
        val previous = listOf(
            set(setId = "p1", setNumber = 1, weightKg = 70.0, actualReps = 8, targetMin = 5, targetMax = 6),
            set(setId = "p2", setNumber = 2, weightKg = 72.5, targetMin = 5, targetMax = 6, isWarmup = true),
            set(setId = "p3", setNumber = 3, weightKg = 75.0, isCompleted = true),
            set(setId = "p4", setNumber = 4, weightKg = 77.5, isWarmup = true, isCompleted = true),
        )

        var counter = 0
        val result = prefillSets(
            sessionExerciseId = "se-1",
            existing = existing,
            previous = previous,
            newId = { "new-${++counter}" },
        )

        assertEquals(4, result.size)
        // Set 1 already had a weight -> untouched, and its target range is not overwritten.
        assertEquals(80.0, result[0].weightKg!!, 0.0)
        assertEquals(6, result[0].targetRepMin)
        assertEquals(8, result[0].targetRepMax)
        // Set 2 was empty -> weight carried over as a suggestion.
        assertEquals(72.5, result[1].weightKg!!, 0.0)
        assertEquals(5, result[1].targetRepMin)
        assertEquals(6, result[1].targetRepMax)
        // Results are never copied forward: reps and RIR stay as they are.
        assertEquals(5, result[0].actualReps)
        assertNull(result[0].rir)
        // A previously completed set stays completed; nothing new becomes complete.
        assertTrue(result[2].isCompleted)
        assertTrue(result.none { it.setId == "p3" })
        // The extra previous set is appended as an independent, incomplete row with a fresh id.
        assertEquals("new-1", result[3].setId)
        assertEquals(4, result[3].setNumber)
        assertEquals(77.5, result[3].weightKg!!, 0.0)
        assertEquals(false, result[3].isCompleted)
        assertNull(result[3].actualReps)
        assertTrue(result[3].isWarmup) // structure carries over; results do not
        assertEquals("se-1", result[3].sessionExerciseId)
        // Existing ids are preserved so edits stay on the same rows.
        assertEquals(listOf("s1", "s2", "s3"), result.take(3).map { it.setId })
    }

    @Test
    fun prefillOnAnEmptyExerciseAppendsTheWholePreviousStructure() {
        val previous = listOf(
            set(setId = "p1", setNumber = 1, weightKg = 20.0, isWarmup = true),
            set(setId = "p2", setNumber = 2, weightKg = 40.0),
        )
        val result = prefillSets("se-1", emptyList(), previous, newId = { "new" })
        assertEquals(2, result.size)
        assertEquals(listOf(1, 2), result.map { it.setNumber })
        assertTrue(result.none { it.isCompleted })
        assertTrue(result.all { it.sessionExerciseId == "se-1" })
    }

    @Test
    fun prefillNeverCopiesRepsOrCompletionIntoExistingSets() {
        val existing = listOf(set(setId = "s1", setNumber = 1, weightKg = null, actualReps = null))
        val previous = listOf(
            set(setId = "p1", setNumber = 1, weightKg = 100.0, actualReps = 12, isCompleted = true, rir = 1),
        )
        val result = prefillSets("se-1", existing, previous, newId = { "x" })
        assertEquals(100.0, result[0].weightKg!!, 0.0)
        assertNull("Reps must not be copied into a new workout", result[0].actualReps)
        assertNull("RIR must not be copied", result[0].rir)
        assertEquals(false, result[0].isCompleted)
    }

    @Test
    fun summaryCountsCompletedAndIncompleteSetsSeparately() {
        val sets = listOf(
            set(setId = "1", isCompleted = true),
            set(setId = "2", isCompleted = true),
            set(setId = "3", isCompleted = false),
        )
        val counts = SetCounts.of(sets)
        assertEquals(3, counts.total)
        assertEquals(2, counts.completed)
        assertEquals(1, counts.incomplete)
        assertEquals(0, SetCounts.of(emptyList()).total)
    }

    @Test
    fun durationIsNullWhenUnfinishedOrInvalid() {
        assertNull(sessionDurationMillis(1_000, null))
        assertEquals(3_600_000L, sessionDurationMillis(1_000, 3_601_000))
        assertEquals(0L, sessionDurationMillis(1_000, 1_000))
        // Invalid stored timestamps must yield no duration rather than a negative one.
        assertNull(sessionDurationMillis(5_000, 1_000))
    }

    @Test
    fun summaryCarriesSessionIdentityAndCounts() {
        val session = WorkoutSession(
            sessionId = "s-1",
            routineId = "r-1",
            routineNameSnapshot = "Push Day",
            sessionName = "Push Day",
            startedAt = 1_000,
            completedAt = 100_000,
            notes = null,
            createdAt = 1_000,
            updatedAt = 100_000,
        )
        val exercises = listOf(
            SessionExercise("se-1", "s-1", "ex-1", 1, null),
            SessionExercise("se-2", "s-1", "ex-2", 2, null),
        )
        val sets = listOf(
            set(setId = "1", isCompleted = true),
            set(setId = "2", isCompleted = false),
        )
        val summary = WorkoutSummary.of(session, exercises, sets)
        assertEquals("Push Day", summary.sessionName)
        assertEquals(99_000L, summary.durationMillis)
        assertEquals(2, summary.exerciseCount)
        assertEquals(1, summary.setCounts.completed)
        assertEquals(1, summary.setCounts.incomplete)
    }

    @Test
    fun targetRangeResolutionPrefersTheOverrideThenTheExerciseDefault() {
        assertEquals(6 to 8, resolveTargetRepRange(6, 8, 3, 5))
        // Half-specified override still counts as an override (the repository rejects it later).
        assertEquals(6 to null, resolveTargetRepRange(6, null, 3, 5))
        assertEquals(3 to 5, resolveTargetRepRange(null, null, 3, 5))
        assertEquals(null to null, resolveTargetRepRange(null, null, null, null))
    }

    @Test
    fun historySummaryIsExplicitAboutRepsWeightAndTarget() {
        val withEverything = set(
            setId = "1",
            weightKg = 70.0,
            actualReps = 6,
            targetMin = 6,
            targetMax = 8,
            isWarmup = true,
        )
        assertEquals("6 reps · 70 kg · target 6–8 · warm-up", withEverything.historySummary())
        val empty = set(setId = "2", weightKg = null, actualReps = null)
        assertNull(empty.historySummary())
        val repsOnly = set(setId = "3", weightKg = null, actualReps = 12)
        assertEquals("12 reps", repsOnly.historySummary())
    }

    private fun set(
        setId: String,
        setNumber: Int = 1,
        weightKg: Double? = null,
        actualReps: Int? = null,
        targetMin: Int? = null,
        targetMax: Int? = null,
        isWarmup: Boolean = false,
        isCompleted: Boolean = false,
        rir: Int? = null,
    ) = SetEntry(
        setId = setId,
        sessionExerciseId = "se-1",
        setNumber = setNumber,
        weightKg = weightKg,
        actualReps = actualReps,
        targetRepMin = targetMin,
        targetRepMax = targetMax,
        isWarmup = isWarmup,
        isCompleted = isCompleted,
        rir = rir,
        createdAt = 0L,
        updatedAt = 0L,
    )
}