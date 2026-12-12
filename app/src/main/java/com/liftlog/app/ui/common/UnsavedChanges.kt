package com.liftlog.app.ui.common

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.liftlog.app.domain.model.ExerciseCategory
import com.liftlog.app.domain.model.LoadMode
import com.liftlog.app.domain.model.MeasurementMode
import com.liftlog.app.domain.model.WeightConvention
import com.liftlog.app.ui.exerciselibrary.ExerciseEditorUiState
import com.liftlog.app.ui.routines.RoutineEditorUiState
import com.liftlog.app.ui.routines.RoutineSlotUi

/**
 * The unsaved-changes guard shared by the routine and exercise editors: a PURE comparison of
 * the on-screen draft against the snapshot taken when the editor finished loading (create mode:
 * the blank draft). Editing a field and retyping the original value, or adding then removing a
 * slot, reads as NOT dirty — only a real difference from the loaded state does.
 */

/** The routine draft fields that participate in dirtiness (slot order = list position). */
data class RoutineDraft(
    val name: String,
    val description: String,
    val slots: List<RoutineSlotDraft>,
)

/** One slot's editable fields: everything the slot's tune sheet can change, plus identity. */
data class RoutineSlotDraft(
    val exerciseId: String,
    val targetSets: Int,
    val defaultRepMin: Int?,
    val defaultRepMax: Int?,
    val defaultDurationMin: Int?,
    val defaultDurationMax: Int?,
    val defaultRestSeconds: Int?,
    val noWeights: Boolean,
)

/** Extracts the comparable draft from the routine editor state. */
fun routineDraftOf(state: RoutineEditorUiState): RoutineDraft = RoutineDraft(
    name = state.name,
    description = state.description,
    slots = state.slots.map { slot: RoutineSlotUi ->
        RoutineSlotDraft(
            exerciseId = slot.exerciseId,
            targetSets = slot.targetSets,
            defaultRepMin = slot.defaultRepMin,
            defaultRepMax = slot.defaultRepMax,
            defaultDurationMin = slot.defaultDurationMin,
            defaultDurationMax = slot.defaultDurationMax,
            defaultRestSeconds = slot.defaultRestSeconds,
            noWeights = slot.noWeights,
        )
    },
)

/** Dirty when a loaded snapshot exists and the current draft differs from it. */
fun isRoutineDraftDirty(initial: RoutineDraft?, current: RoutineDraft): Boolean =
    initial != null && initial != current

/** The exercise draft fields that participate in dirtiness. */
data class ExerciseDraft(
    val name: String,
    val category: ExerciseCategory,
    val equipment: String,
    val loadMode: LoadMode,
    val measurementMode: MeasurementMode,
    val weightConvention: WeightConvention,
    val defaultRepMinText: String,
    val defaultRepMaxText: String,
    val defaultDurationMinText: String,
    val defaultDurationMaxText: String,
    val isArchived: Boolean,
)

/** Extracts the comparable draft from the exercise editor state. */
fun exerciseDraftOf(state: ExerciseEditorUiState): ExerciseDraft = ExerciseDraft(
    name = state.name,
    category = state.category,
    equipment = state.equipment,
    loadMode = state.loadMode,
    measurementMode = state.measurementMode,
    weightConvention = state.weightConvention,
    defaultRepMinText = state.defaultRepMinText,
    defaultRepMaxText = state.defaultRepMaxText,
    defaultDurationMinText = state.defaultDurationMinText,
    defaultDurationMaxText = state.defaultDurationMaxText,
    isArchived = state.isArchived,
)

/** Dirty when a loaded snapshot exists and the current draft differs from it. */
fun isExerciseDraftDirty(initial: ExerciseDraft?, current: ExerciseDraft): Boolean =
    initial != null && initial != current

/**
 * The confirmation shown before any editor exit while the draft is dirty. "Keep editing" is
 * the dismiss action (also bound to the dialog's outside-tap/system-back dismissal); "Discard"
 * leaves without saving.
 */
@Composable
fun UnsavedChangesDialog(
    onKeepEditing: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Discard changes?") },
        text = { Text("You have unsaved changes.") },
        confirmButton = {
            TextButton(onClick = onDiscard) { Text("Discard") }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing) { Text("Keep editing") }
        },
    )
}