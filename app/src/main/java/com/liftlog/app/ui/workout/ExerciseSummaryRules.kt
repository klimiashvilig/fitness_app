package com.liftlog.app.ui.workout

import com.liftlog.app.domain.model.SetOutcome
import com.liftlog.app.domain.model.WeightUnit

/**
 * The exercise-level ("All N sets") summary rules: what one shared row shows for an
 * exercise's WORKING sets, and when the individual set rows must open by default.
 *
 * A channel is UNIFORM when every working set agrees on its buffer value (an empty buffer
 * counts as a value — "all empty" is uniform and empty), and MIXED otherwise; the weight
 * channel also counts the entered/display unit, so sets stored in different units are mixed.
 * Warm-ups are never part of the summary: they are ramped entries, not shared values.
 * Pure Kotlin → JVM-unit-testable.
 */

/** A summary channel: one shared value when every working set agrees, else MIXED. */
data class ChannelSummary(val state: ChannelState, val value: String?)

enum class ChannelState { UNIFORM, MIXED }

/** A target range shared by every working set (null bounds stay null). */
data class SummaryTarget(val min: Int?, val max: Int?)

/** The exercise-level picture of one exercise's working sets. */
data class WorkingSetSummary(
    val workingSetCount: Int,
    val loggedCount: Int,
    val completedCount: Int,
    val failedCount: Int,
    /** Shared weight buffer text; UNIFORM with null value = every working set empty. */
    val weight: ChannelSummary,
    /** The shared unit of the weight digits; null when the weight channel is MIXED. */
    val weightUnit: WeightUnit?,
    /** Shared reps buffer text. */
    val reps: ChannelSummary,
    /** Shared duration buffer text (plain integer seconds). */
    val duration: ChannelSummary,
    /** Rep target range when every working set shares one (else null). */
    val commonRepTarget: SummaryTarget?,
    /** Duration target range when every working set shares one (else null). */
    val commonDurationTarget: SummaryTarget?,
)

/**
 * Summarizes the WORKING sets of [sets] (warm-ups are excluded — they never belong to the
 * exercise-level row). [sets] may be the exercise's full set list; the warm-up block is
 * filtered out here so every caller gets the same rule.
 */
fun summarizeWorkingSets(sets: List<WorkoutSetUi>): WorkingSetSummary {
    val working = sets.filter { !it.isWarmup }
    val weightPairs = working.map { it.weightText to it.displayUnit }
    val weightUniform = weightPairs.all { it == weightPairs.firstOrNull() }
    val weight = channelOf(working.map { it.weightText }, weightUniform)
    val reps = channelOf(working.map { it.repsText }, working.map { it.repsText }.all { it == working.firstOrNull()?.repsText })
    val duration = channelOf(working.map { it.durationText }, working.map { it.durationText }.all { it == working.firstOrNull()?.durationText })
    val logged = working.count { it.outcome != SetOutcome.NOT_LOGGED }
    val completed = working.count { it.outcome == SetOutcome.COMPLETED }
    val failed = working.count { it.outcome == SetOutcome.FAILED }
    return WorkingSetSummary(
        workingSetCount = working.size,
        loggedCount = logged,
        completedCount = completed,
        failedCount = failed,
        weight = weight,
        weightUnit = if (weight.state == ChannelState.UNIFORM && weightPairs.isNotEmpty()) {
            weightPairs.first().second
        } else {
            null
        },
        reps = reps,
        duration = duration,
        commonRepTarget = commonTarget(working.map { it.targetRepMin to it.targetRepMax }),
        commonDurationTarget = commonTarget(working.map { it.targetDurationMinSeconds to it.targetDurationMaxSeconds }),
    )
}

private fun channelOf(values: List<String>, uniform: Boolean): ChannelSummary =
    if (uniform) {
        val first = values.firstOrNull()
        ChannelSummary(ChannelState.UNIFORM, first?.takeIf { it.isNotBlank() })
    } else {
        ChannelSummary(ChannelState.MIXED, null)
    }

/** The shared (min, max) target when every entry agrees on a REAL target, else null. */
private fun commonTarget(entries: List<Pair<Int?, Int?>>): SummaryTarget? {
    val first = entries.firstOrNull() ?: return null
    if (first.first == null && first.second == null) return null
    return if (entries.all { it == first }) SummaryTarget(first.first, first.second) else null
}

/**
 * Whether the individual set rows must open by default: false when every SHOWN channel is
 * UNIFORM (nothing is hidden), true when any shown channel is MIXED — a mixed session,
 * including a completed session being edited, never opens with data hidden. Shown channels
 * follow the exercise's recorded/allowed channels ([showsWeight]/[showsReps]/[showsDuration]).
 */
fun initialSetsExpanded(
    sets: List<WorkoutSetUi>,
    showsWeight: Boolean,
    showsReps: Boolean,
    showsDuration: Boolean,
): Boolean {
    val summary = summarizeWorkingSets(sets)
    if (showsWeight && summary.weight.state == ChannelState.MIXED) return true
    if (showsReps && summary.reps.state == ChannelState.MIXED) return true
    if (showsDuration && summary.duration.state == ChannelState.MIXED) return true
    return false
}

/**
 * The aggregate status line of the summary row: "3 of 3 sets logged", with the failed count
 * appended when sets fell below target. The icon category never relies on color alone.
 */
fun summaryStatusText(summary: WorkingSetSummary): String = buildString {
    append("${summary.loggedCount} of ${summary.workingSetCount} sets logged")
    if (summary.failedCount > 0) append(" · ${summary.failedCount} below target")
}

/**
 * The icon category of the aggregate status line: NOT_LOGGED / ALL_MET / SOME_FAILED. A set
 * below target wins over "not logged", so failed sets are never presented as merely empty.
 */
enum class SummaryStatusIcon { NOT_LOGGED, ALL_MET, SOME_FAILED }

fun summaryStatusIcon(summary: WorkingSetSummary): SummaryStatusIcon = when {
    summary.failedCount > 0 -> SummaryStatusIcon.SOME_FAILED
    summary.loggedCount < summary.workingSetCount -> SummaryStatusIcon.NOT_LOGGED
    else -> SummaryStatusIcon.ALL_MET
}

/** The common-target text ("Target 8–12 reps" / "Target 8+ reps"), or null when there is none. */
fun formatCommonRepTarget(target: SummaryTarget?): String? = when {
    target == null -> null
    target.min != null && target.max != null -> "Target ${target.min}–${target.max} reps"
    target.min != null -> "Target ${target.min}+ reps"
    else -> null
}

/** The common duration-target text ("Target 60–90 s"), or null when there is none. */
fun formatCommonDurationTarget(target: SummaryTarget?): String? = when {
    target == null -> null
    target.min != null && target.max != null -> "Target ${target.min}–${target.max} s"
    target.min != null -> "Target ${target.min}+ s"
    else -> null
}