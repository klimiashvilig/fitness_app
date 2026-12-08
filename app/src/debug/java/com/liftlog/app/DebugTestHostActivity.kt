package com.liftlog.app

import androidx.activity.ComponentActivity

/**
 * Debug-build-only host activity for Compose instrumentation tests that need to inject
 * their own content: unlike [MainActivity] it never calls `setContent`, so the
 * `createAndroidComposeRule<DebugTestHostActivity>()` rule can compose into it, and unlike
 * an activity declared in the test APK it runs in the app's process (the project has no
 * `ui-test-manifest` dependency — Task 3 record). Declared in `src/debug/AndroidManifest.xml`,
 * so it exists only in the debug variant that instrumentation runs against and never ships in
 * release. Not exported; never launched outside tests.
 */
class DebugTestHostActivity : ComponentActivity()