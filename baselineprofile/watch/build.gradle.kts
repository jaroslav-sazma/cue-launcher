// Instrumentation module with no application of its own: it generates the baseline profile for
// :watch and measures its cold start and the stack's scrolling. Nothing from here is linked into the
// release APK.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
    id("cue.jvm-target")
}

android {
    namespace = "app.cue.launcher.watchbaselineprofile"
    compileSdk = 37
    // Parity with :watch — a different minor would mean a different android.jar against the same device.
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 37
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The library treats an emulator as an untrusted device and refuses to run otherwise.
        // Absolute numbers from it mean nothing — only before/after comparisons do.
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    // The module under measurement. From it the plugin derives nonMinifiedRelease (profile
    // collection) and benchmarkRelease (measurement), both carrying the seed of src/benchmark.
    targetProjectPath = ":watch"
}

baselineProfile {
    // Profile and benchmark run on a connected device rather than a Gradle Managed Device: the
    // AVD is started by hand and GMD would download its own images all over again.
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
