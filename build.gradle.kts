// Top-level build file. Plugins are declared here (apply false) so every module shares one version.
// AGP 9 has built-in Kotlin: there is no org.jetbrains.kotlin.android plugin any more, and the Kotlin
// Gradle plugin version is aligned to the version of the Compose compiler plugin declared below.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
