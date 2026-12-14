package com.liftlog.app.ui.workout

/**
 * The set-field text buffers a reload must reconcile: one entry per editable numeric field of
 * a set row. Each uncommitted-edit marker in the ViewModel is a (setId, field) pair naming one
 * such buffer.
 */
internal enum class SetTextField {
    WEIGHT,
    REPS,
    DURATION,
    TARGET_MIN,
    TARGET_MAX,
    TARGET_DURATION_MIN,
    TARGET_DURATION_MAX,
    RIR,
}

/**
 * The outcome of reconciling one field buffer against the freshly rendered stored value:
 * [text] is what the field must show, and [stillUncommitted] tells the caller whether the
 * buffer still carries an edit that storage has not adopted (so the marker survives this
 * reload). Pure function → JVM-unit-testable.
 */
internal data class ResolvedTextBuffer(val text: String, val stillUncommitted: Boolean)

/**
 * Decides the text a set-field buffer shows after a reload, at the ROOT rather than per call
 * site: a preserved buffer wins ONLY while the user has an uncommitted edit in that field
 * (including invalid typed text, which keeps its place and inline error and is never silently
 * replaced); otherwise the buffer is ALWAYS re-rendered from the stored value in the row's own
 * unit, so any programmatic or external change shows immediately.
 *
 * Reconciliation: when a preserved buffer already equals the stored rendering, nothing is
 * uncommitted anymore — the marker is cleared ([ResolvedTextBuffer.stillUncommitted] is
 * false) even though the edit was typed, so a LATER programmatic change is not shadowed by a
 * buffer whose value the database has already adopted.
 */
internal fun resolveSetFieldText(
    preserved: String?,
    hasUncommittedEdit: Boolean,
    storedText: String,
): ResolvedTextBuffer {
    if (preserved == null) return ResolvedTextBuffer(storedText, false)
    val text = if (hasUncommittedEdit) preserved else storedText
    return ResolvedTextBuffer(
        text = text,
        stillUncommitted = hasUncommittedEdit && preserved != storedText,
    )
}