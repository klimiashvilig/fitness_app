package com.liftlog.app.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom-bar unsaved-changes gate holder: dirtiness of the attached editor decides the
 * prompt, and a detach can only ever clear its OWN registration — a stale editor can never
 * survive its composition or clobber a newer one.
 */
class UnsavedEditorGateTest {

    @Test
    fun noRegistrationIsNeverDirty() {
        val guard = UnsavedEditorGuard()
        assertFalse(guard.hasDirtyEditor)
    }

    @Test
    fun attachedDirtyEditorBlocksTheTabSwitch() {
        val guard = UnsavedEditorGuard()
        val registration = UnsavedEditorGuard.Registration()
        registration.isDirty = true
        guard.attach(registration)
        assertTrue(guard.hasDirtyEditor)
    }

    @Test
    fun attachedCleanEditorNeverBlocks() {
        val guard = UnsavedEditorGuard()
        val registration = UnsavedEditorGuard.Registration()
        guard.attach(registration)
        assertFalse(guard.hasDirtyEditor)
        // The editor recomposes with a dirty draft: the SAME registration flips live.
        registration.isDirty = true
        assertTrue(guard.hasDirtyEditor)
        // A save closes the editor: the flag flips back without re-registering.
        registration.isDirty = false
        assertFalse(guard.hasDirtyEditor)
    }

    @Test
    fun detachOnEditorDisposalClearsTheGate() {
        val guard = UnsavedEditorGuard()
        val registration = UnsavedEditorGuard.Registration().apply { isDirty = true }
        guard.attach(registration)
        guard.detach(registration)
        assertFalse("A disposed editor must never keep the gate dirty", guard.hasDirtyEditor)
    }

    @Test
    fun aStaleDetachCannotClearANewerRegistration() {
        val guard = UnsavedEditorGuard()
        val stale = UnsavedEditorGuard.Registration().apply { isDirty = true }
        val current = UnsavedEditorGuard.Registration().apply { isDirty = false }
        guard.attach(stale)
        // A newer editor attaches (e.g. during a transition) before the stale one disposes.
        guard.attach(current)
        guard.detach(stale)
        assertFalse("The stale editor's detach must not clear the newer registration", guard.hasDirtyEditor)
        current.isDirty = true
        assertTrue("The newer editor is the one the gate reports", guard.hasDirtyEditor)
    }
}