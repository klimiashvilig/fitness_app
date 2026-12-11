package com.liftlog.app.ui.workout

/**
 * Option list for the reps dropdown: every whole value from 0 to 100 ascending, PLUS the
 * currently stored value when it lies outside that range — a stored rep count is never hidden
 * by the option list. No duplicates. The UI additionally offers an explicit "clear" choice.
 */
internal fun repsOptions(current: Int?): List<Int> {
    val options = (0..100).toMutableList()
    if (current != null && current !in 0..100) options.add(current)
    return options
}