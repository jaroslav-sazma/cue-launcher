// The protocol between the phone launcher and the watch launcher over the Wear Data Layer: its
// paths, its version and the messages they exchange, in plain Kotlin on the JVM so both sides — and
// their tests — share one definition. The search for a place's fix lives here too, as the phone
// holds the watch's fix to the cut-off its own search uses.
plugins {
    // By id, without a version, as in :engine: KGP is on the root build's classpath already.
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.serialization)
    id("com.android.lint")
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
}

dependencies {
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.kotlinx.coroutines.test)
}
