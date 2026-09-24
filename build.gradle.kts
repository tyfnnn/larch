// Declared once with `apply false` so every subproject resolves these plugins from one
// classloader scope; otherwise sibling modules load the Kotlin plugin twice.
plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidKmpLibrary) apply false
}
