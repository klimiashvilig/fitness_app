plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.kotlin.plugin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.liftlog.app"
    compileSdk = 37
    // Compose UI 1.13.1 (BOM 2026.12.00) requires compiling against Android API 37.1+;
    // AGP build error directed ≥ 37.1, e.g. 37.2. compileSdkMinor is the AGP 9 DSL for
    // SDK minor versions. Recorded as a Task 1 build-driven refinement (plan §30 history);
    // minSdk/targetSdk are unaffected.
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.liftlog.app" // approved D3 (2026-12-05)
        minSdk = 24 // approved D1 = Option A / Stack A (2026-12-05); do not target API 23
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // Release hardening (minify + resource shrinking + verified keep rules) and proper
            // release signing are configured in Task 8 together with the verified release build
            // (ARCHITECTURE.md §15). Debug signing is NOT applied to release builds.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true // About screen shows versionName from BuildConfig
    }

    // Room schema export is configured via the KSP arg below (app/schemas/... is committed).
    // The exported schemas are also bundled into the instrumentation-test APK as assets so
    // schema-contract tests can verify the committed JSON against the runtime schema.
    sourceSets {
        getByName("androidTest") {
            assets.srcDirs("$projectDir/schemas")
        }
    }
}

// Room annotation processing via version-independent KSP (risk R1 — first consumer verified here).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Task 6 — charts (ARCHITECTURE.md §8; approved Vico compose-android 3.4.0, minSdk 24 verified
    // from the artifact). Wrapped behind ui/components chart adapters — library details never leak
    // into domain analytics.
    implementation(libs.vico.compose.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    // Task 2 — persistence foundation (ARCHITECTURE.md §5 schema, §9 SQLCipher/Keystore).
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx) // RoomDatabase.withTransaction for repository transactions
    implementation(libs.androidx.sqlite) // documented SQLCipher pairing (official README)
    implementation(libs.sqlcipher.android)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Task 7 — MigrationTestHelper (v1 → v2 chain test). Test-only; never in the app APK.
    androidTestImplementation(libs.androidx.room.testing)

    // Instrumentation stack (test-only; minSdk 21 AARs — compatible with the app's minSdk 24).
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    // Task 3 — Compose UI tests (BOM-managed; test-only). The BOM platform is re-declared
    // here because the androidTest configuration does not inherit the implementation-level
    // constraint (AGP 9 resolution check during Task 3).
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
}