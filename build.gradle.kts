// Root build file: plugins are declared once and applied per module (issue #2).
// AGP 9 provides built-in Kotlin; org.jetbrains.kotlin.android is deliberately absent.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ktlint) apply false
}
