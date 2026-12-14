package com.liftlog.app.ui.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reload-time buffer reconciliation rule: a preserved buffer wins ONLY while the field has
 * an uncommitted edit; otherwise the stored rendering always shows. Includes the reconciliation
 * (a buffer equal to storage retires the marker) and the invalid-text rule (an uncommitted
 * unparsable buffer is preserved with its place, never silently replaced).
 */
class TextBufferMergeTest {

    @Test
    fun noPreservedBufferAlwaysShowsTheStoredText() {
        val resolved = resolveSetFieldText(null, hasUncommittedEdit = true, storedText = "80")
        assertEquals("80", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun blankPreservedWithoutEditShowsTheStoredText() {
        // The reported bug: a preserved BLANK buffer used to shadow a programmatic write.
        val resolved = resolveSetFieldText("", hasUncommittedEdit = false, storedText = "80")
        assertEquals("80", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun stalePreservedWithoutEditShowsTheStoredText() {
        val resolved = resolveSetFieldText("60", hasUncommittedEdit = false, storedText = "80")
        assertEquals("80", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun uncommittedEditWinsOverTheStoredText() {
        val resolved = resolveSetFieldText("7", hasUncommittedEdit = true, storedText = "80")
        assertEquals("7", resolved.text)
        assertTrue("A differing uncommitted buffer survives the reload", resolved.stillUncommitted)
    }

    @Test
    fun uncommittedInvalidTextIsPreservedNeverReplaced() {
        val resolved = resolveSetFieldText("abc", hasUncommittedEdit = true, storedText = "80")
        assertEquals("abc", resolved.text)
        assertTrue(resolved.stillUncommitted)
    }

    @Test
    fun editCommittedToStorageRetiresTheMarkerAndShowsTheStoredText() {
        // The commit path persists 80 and reloads with the same text in the buffer: the marker
        // is reconciled away so a LATER programmatic change is not shadowed by the buffer.
        val resolved = resolveSetFieldText("80", hasUncommittedEdit = true, storedText = "80")
        assertEquals("80", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun committedEditFollowsAChangedStoredValue() {
        // After the reconciliation above the field carries no marker, so a programmatic write
        // shows immediately.
        val resolved = resolveSetFieldText("80", hasUncommittedEdit = false, storedText = "90")
        assertEquals("90", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun clearedBufferEqualToEmptyStorageRetiresTheMarker() {
        val resolved = resolveSetFieldText("", hasUncommittedEdit = true, storedText = "")
        assertEquals("", resolved.text)
        assertFalse(resolved.stillUncommitted)
    }

    @Test
    fun clearedBufferWithStoredValueKeepsTheUserClear() {
        // An uncommitted clear is an edit: the empty buffer must not be re-filled from storage.
        val resolved = resolveSetFieldText("", hasUncommittedEdit = true, storedText = "80")
        assertEquals("", resolved.text)
        assertTrue(resolved.stillUncommitted)
    }
}