plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.kotlin.plugin.serialization)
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

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
}