pluginManagement {
    // The convention plugins the modules share: cue.detekt, cue.junit5, cue.jvm-target and
    // cue.manifest-verify.
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

// JDK toolchain resolver (foojay): Gradle uses it to fetch JVM 21 for the daemon and the
// toolchains, which gradle/gradle-daemon-jvm.properties requires — JDK 21 gives parity with CI
// and detekt 1.23.8 does not run on JVM 25. The version catalog is not available in settings,
// so this version is written out here.
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Cue"

include(":app")

// The platform-neutral design system core, shared with the TV module.
include(":designsystem")

// The scenario engine and the scenario model it evaluates: plain Kotlin on the JVM, no Android SDK.
include(":engine")

// The TV launcher: its own APK under the same applicationId, minSdk 34 for Android TV 14.
include(":tv")

// The watch launcher: a Wear OS 7 APK under the same applicationId, paired with the phone over the
// Data Layer; it evaluates nothing, it draws what the phone sends and forwards taps.
include(":watch")

// The watch face the watch launcher pushes as its default: Watch Face Format, resources only.
include(":watchface")

// The phone↔watch protocol over the Data Layer, plain Kotlin on the JVM like :engine.
include(":wearcontract")

// Macrobenchmark and baseline profile generators, one per launcher. Purely test modules: each links
// into no variant of its launcher, it only measures it and produces the profile for it.
include(":baselineprofile:app")
include(":baselineprofile:tv")
include(":baselineprofile:watch")
