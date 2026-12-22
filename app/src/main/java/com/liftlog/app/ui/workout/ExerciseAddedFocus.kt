package com.liftlog.app.ui.workout

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay

/** How long the handler waits for the added row to land in state, and the poll interval. */
private const val FOCUS_ROW_WAIT_MILLIS = 5_000L
private const val FOCUS_ROW_POLL_MILLIS = 50L

/**
 * One-shot focus choreography after an exercise is added to a live workout: the list scrolls
 * to the new card, and the card focuses its FIRST input (weight, the reps dropdown, or
 * duration — whichever the exercise offers first; see [ExerciseSummaryView]) once composed.
 * Focusing the new input is what clears the previous field's focus — the row itself owns the
 * whole focus hand-off, so no separate clear can race it. The added row lands in state only
 * after the mutation's reload, so the handler waits for it to appear before scrolling; if it
 * never appears (the exercise was removed meanwhile) the target is consumed without
 * scrolling. Exercise rows sit one slot below the session header. The new card reports back
 * through its own focus callback, which consumes [pendingExerciseId] on the screen.
 */
@Composable
fun ExerciseAddedFocusHandler(
    pendingExerciseId: String?,
    currentExercises: () -> List<WorkoutExerciseUi>,
    listState: LazyListState,
    onFocused: (String) -> Unit,
) {
    LaunchedEffect(pendingExerciseId) {
        val id = pendingExerciseId ?: return@LaunchedEffect
        var waitedMillis = 0L
        while (
            currentExercises().none { it.sessionExerciseId == id } &&
            waitedMillis < FOCUS_ROW_WAIT_MILLIS
        ) {
            delay(FOCUS_ROW_POLL_MILLIS)
            waitedMillis += FOCUS_ROW_POLL_MILLIS
        }
        val index = currentExercises().indexOfFirst { it.sessionExerciseId == id }
        if (index >= 0) {
            listState.animateScrollToItem(index + 1)
            // The new card consumes the target once its first input takes focus.
        } else {
            onFocused(id)
        }
    }
}