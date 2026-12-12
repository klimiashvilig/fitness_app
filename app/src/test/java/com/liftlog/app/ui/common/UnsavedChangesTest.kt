package com.liftlog.app.ui.common

import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.exerciselibrary.ExerciseEditorUiState
import com.liftlog.app.ui.routines.RoutineEditorUiState
import com.liftlog.app.ui.routines.RoutineSlotUi
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure dirtiness comparison behind the unsaved-changes guard: only a REAL difference from
 * the loaded snapshot counts — retyping the same value or adding then removing a slot reads
 * as clean.
 */
class UnsavedChangesTest {

    private val slot = RoutineSlotUi(
        routineExerciseId = "re-1",
        exerciseId = "ex-1",
        exerciseName = "Bench Press",
        isBuiltIn = false,
        isArchived = false,
        measurementMode = MeasurementMode.REPS,
        targetSets = 3,
        defaultRepMin = 6,
        defaultRepMax = 8,
        defaultDurationMin = null,
        defaultDurationMax = null,
        defaultRestSeconds = null,
        noWeights = false,
        baseAllowsWeight = true,
    )

    private fun routineState(
        name: String = "Push",
        description: String = "",
        slots: List<RoutineSlotUi> = listOf(slot),
    ) = RoutineEditorUiState(
        isLoading = false,
        routineId = "r-1",
        name = name,
        description = description,
        slots = slots,
    )

    @Test
    fun noSnapshotMeansNotDirty() {
        assertFalse(isRoutineDraftDirty(null, routineDraftOf(routineState())))
        assertFalse(isExerciseDraftDirty(null, exerciseDraftOf(ExerciseEditorUiState(isLoading = false))))
    }

    @Test
    fun unchangedDraftIsNotDirty() {
        val initial = routineDraftOf(routineState())
        assertFalse(isRoutineDraftDirty(initial, routineDraftOf(routineState())))
    }

    @Test
    fun nameAndDescriptionChangesAreDirty() {
        val initial = routineDraftOf(routineState())
        assertTrue(isRoutineDraftDirty(initial, routineDraftOf(routineState(name = "Push day"))))
        assertTrue(isRoutineDraftDirty(initial, routineDraftOf(routineState(description = "note"))))
    }

    @Test
    fun retypeTheSameNameReadsAsClean() {
        val initial = routineDraftOf(routineState())
        val edited = routineDraftOf(routineState(name = "Pushi"))
        assertTrue(isRoutineDraftDirty(initial, edited))
        // Back to the original value after an edit: clean against the baseline again.
        assertFalse(isRoutineDraftDirty(initial, routineDraftOf(routineState(name = "Push"))))
    }

    @Test
    fun addingThenRemovingTheSameSlotReadsAsClean() {
        val initial = routineDraftOf(routineState())
        val added = routineDraftOf(routineState(slots = listOf(slot, slot.copy(exerciseId = "ex-2"))))
        assertTrue(isRoutineDraftDirty(initial, added))
        assertFalse(isRoutineDraftDirty(initial, routineDraftOf(routineState())))
    }

    @Test
    fun slotFieldChangesAreDirty() {
        val initial = routineDraftOf(routineState())
        assertTrue(
            isRoutineDraftDirty(
                initial,
                routineDraftOf(routineState(slots = listOf(slot.copy(targetSets = 4)))),
            ),
        )
        assertTrue(
            isRoutineDraftDirty(
                initial,
                routineDraftOf(routineState(slots = listOf(slot.copy(defaultRepMin = 5)))),
            ),
        )
        assertTrue(
            isRoutineDraftDirty(
                initial,
                routineDraftOf(routineState(slots = listOf(slot.copy(noWeights = true)))),
            ),
        )
    }

    @Test
    fun slotOrderChangeIsDirty() {
        val second = slot.copy(routineExerciseId = "re-2", exerciseId = "ex-2", exerciseName = "Squat")
        val initial = routineDraftOf(routineState(slots = listOf(slot, second)))
        assertTrue(
            isRoutineDraftDirty(
                initial,
                routineDraftOf(routineState(slots = listOf(second, slot))),
            ),
        )
    }

    @Test
    fun exerciseDraftRules() {
        val base = ExerciseEditorUiState(isLoading = false, name = "Row", equipment = "Barbell")
        val initial = exerciseDraftOf(base)
        assertFalse(isExerciseDraftDirty(initial, exerciseDraftOf(base)))
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(name = "Rows")),
            ),
        )
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(defaultRepMinText = "5")),
            ),
        )
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(isArchived = true)),
            ),
        )
        // Retyping the same name reads as clean.
        assertFalse(
            isExerciseDraftDirty(initial, exerciseDraftOf(base.copy(name = "Row"))),
        )
    }

    @Test
    fun exerciseEnumChangesAreDirty() {
        val base = ExerciseEditorUiState(isLoading = false, name = "Hold")
        val initial = exerciseDraftOf(base)
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(measurementMode = MeasurementMode.DURATION)),
            ),
        )
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(loadMode = LoadMode.BODYWEIGHT_ONLY)),
            ),
        )
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(category = ExerciseCategory.LEGS)),
            ),
        )
        assertTrue(
            isExerciseDraftDirty(
                initial,
                exerciseDraftOf(base.copy(weightConvention = WeightConvention.PER_ITEM)),
            ),
        )
    }
}