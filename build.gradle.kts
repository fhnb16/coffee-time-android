buildscript {
    dependencies {
        // Align AGP built-in Kotlin and the Compose compiler.
        classpath(libs.kgp)
    }
}
plugins {
    alias(libs.plugins.android) apply false
    alias(libs.plugins.compose) apply false
}
