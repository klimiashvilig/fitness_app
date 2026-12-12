package com.liftlog.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The copy-previous-weight rules: the previous same-kind source set, the four-condition
 * visibility rule for the contextual action, and the add-set weight prefill.
 */
class SetWeightCopyTest {

    private fun set(id: String, warmup: Boolean = false, weightKg: Double? = null) = SetEntry(
        setId = id,
        sessionExerciseId = "se",
        setNumber = 1,
        weightKg = weightKg,
        actualReps = null,
        targetRepMin = null,
        targetRepMax = null,
        isWarmup = warmup,
        isCompleted = false,
        rir = null,
        createdAt = 0L,
        updatedAt = 0L,
    )

    private fun warmup(id: String, weightKg: Double? = null) = set(id, warmup = true, weightKg = weightKg)

    @Test
    fun firstSetOfEachBlockHasNoSource() {
        // A warm-up is the first set of its block.
        assertNull(previousSameKindSet(listOf(warmup("w1"), warmup("w2")), 0) { it.isWarmup })
        // The first WORKING set never copies from a warm-up.
        assertNull(
            previousSameKindSet(listOf(warmup("w1", 40.0), set("s1", weightKg = 100.0)), 1) {
                it.isWarmup
            },
        )
        // A single working set: no predecessor at all.
        assertNull(previousSameKindSet(listOf(set("s1", weightKg = 100.0)), 0) { it.isWarmup })
    }

    @Test
    fun previousSetOfTheSameKindIsTheSource() {
        val sets = listOf(
            warmup("w1", 40.0),
            warmup("w2", 60.0),
            set("s1", weightKg = 100.0),
            set("s2", weightKg = 100.0),
        )
        assertEquals("w1", previousSameKindSet(sets, 1) { it.isWarmup }?.setId)
        assertNull(previousSameKindSet(sets, 2) { it.isWarmup })
        assertEquals("s1", previousSameKindSet(sets, 3) { it.isWarmup }?.setId)
    }

    @Test
    fun outOfRangeIndexHasNoSource() {
        assertNull(previousSameKindSet(listOf(set("s1")), 5) { it.isWarmup })
        assertNull(previousSameKindSet(emptyList<SetEntry>(), 0) { it.isWarmup })
    }

    @Test
    fun copyActionRequiresAllFourConditions() {
        // All conditions met → the stored weight is copied.
        assertEquals(
            100.0,
            copyPreviousWeightKg(
                allowsWeight = true,
                setWeightEmpty = true,
                previousWeightKg = 100.0,
                editorEditable = true,
            ),
        )
        // No weights → never.
        assertNull(
            copyPreviousWeightKg(false, true, 100.0, true),
        )
        // Filled row → never (the action must not appear on filled rows).
        assertNull(
            copyPreviousWeightKg(true, false, 100.0, true),
        )
        // No stored weight on the source → never.
        assertNull(
            copyPreviousWeightKg(true, true, null, true),
        )
        // Locked editor → never.
        assertNull(
            copyPreviousWeightKg(true, true, 100.0, false),
        )
    }

    @Test
    fun appendedWorkingSetPrefillsThePreviousWorkingWeight() {
        val previous = set("s1", weightKg = 49.8952)
        assertEquals(
            49.8952,
            appendedSetWeightKg(LoadMode.EXTERNAL_WEIGHT, previous),
        )
        // Bodyweight plus load still records external weight → prefill applies.
        assertEquals(49.8952, appendedSetWeightKg(LoadMode.BODYWEIGHT_PLUS_LOAD, previous))
        // No-weights exercises never prefill a weight.
        assertNull(appendedSetWeightKg(LoadMode.NO_EXTERNAL_LOAD, previous))
        assertNull(appendedSetWeightKg(LoadMode.BODYWEIGHT_ONLY, previous))
        // Nothing appended after: no source.
        assertNull(appendedSetWeightKg(LoadMode.EXTERNAL_WEIGHT, null))
    }
}