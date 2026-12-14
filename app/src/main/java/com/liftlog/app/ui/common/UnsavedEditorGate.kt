package com.liftlog.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Shell-level gate for unsaved EDITOR changes when the bottom bar switches tabs.
 *
 * Each editor registers while it is composed: [Registration.isDirty] mirrors the editor's
 * existing dirtiness computation (the same pure comparison the top-bar/system-back guard
 * uses) and is refreshed on every recomposition, so the value read on a tab tap is always
 * current. Registration is tied to the editor's composition lifecycle: [detach] runs from
 * the editor's DisposableEffect disposal, and only ever clears ITS OWN registration, so a
 * stale registration can never survive the editor or clobber a newer one.
 */
class UnsavedEditorGuard {

    /** One editor's live dirtiness flag; owned by the editor's composition. */
    class Registration {
        @Volatile
        var isDirty: Boolean = false
    }

    private var attached: Registration? = null

    /** True while the currently registered editor holds unsaved changes. */
    val hasDirtyEditor: Boolean get() = attached?.isDirty == true

    fun attach(registration: Registration) {
        attached = registration
    }

    /** Removes [registration] — only if it is still the attached one (never a newer editor). */
    fun detach(registration: Registration) {
        if (attached === registration) attached = null
    }
}

/** Provided by the app shell so editors can register their dirtiness with the tab gate. */
val LocalUnsavedEditorGuard = staticCompositionLocalOf<UnsavedEditorGuard> {
    error("No UnsavedEditorGuard provided by the app shell")
}

/**
 * Editor side of the gate: registers [isDirty] for as long as the editor is composed.
 * The flag is a plain field write during composition — the guard reads it on a tab tap,
 * never recomposes on it — while attach/detach keep the registration bound to this
 * composition.
 */
@Composable
fun TrackUnsavedEditorChanges(isDirty: Boolean) {
    val guard = LocalUnsavedEditorGuard.current
    val registration = remember { UnsavedEditorGuard.Registration() }
    registration.isDirty = isDirty
    DisposableEffect(registration) {
        guard.attach(registration)
        onDispose { guard.detach(registration) }
    }
}