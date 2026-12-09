// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    repositories {
        google()
    }
    dependencies {
        // Pin R8 9.6.1 to fix non-deterministic R8 output in R8 9.5.29 (AGP 9.5.3)
        // that broke F-Droid reproducibility.
        // Remove this override after upgrading AGP to a version bundling R8 9.6.1+.
        classpath("com.android.tools:r8:9.6.1")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}