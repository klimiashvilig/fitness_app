// Top-level build file. Plugin versions are managed in gradle/libs.versions.toml
// (all versions sourced from ARCHITECTURE.md §2, approved Stack A).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.plugin.compose) apply false
    alias(libs.plugins.kotlin.plugin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}