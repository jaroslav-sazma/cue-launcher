// AGP 9 compiles Kotlin itself and ships KGP 2.2.10. The Kotlin that Metro needs (see `kotlin` in
// libs.versions.toml) is pulled in by raising KGP/KSP through classpath dependencies.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
        classpath(libs.ksp.gradle.plugin)
    }
}

// Plugins are only declared here; they are applied in the modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // :baselineprofile:app and :baselineprofile:tv are com.android.test modules. The baseline
    // profile plugin is applied on both sides: in :app and :tv it builds the profile consumer, in
    // the test modules the producer.
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.metro) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.licensee) apply false
    alias(libs.plugins.android.screenshot) apply false
}

// The convention plugins are an included build, which `test` does not reach on its own; their tests,
// the watch face generator's among them, run with everyone else's.
tasks.register("test") {
    dependsOn(gradle.includedBuild("build-logic").task(":test"))
}
