// The platform-neutral core of the design system — tokens, contrast, type, motion, glyphs and the
// theme — shared by the phone launcher and the TV module. minSdk sits at the TV floor, below the
// phone's, so nothing in here may lean on an API newer than 34.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
}

android {
    namespace = "app.cue.launcher.designsystem"
    compileSdk = 37
    // Parity with :app — Compose 1.13, and therefore material3 1.5, requires minor API 37.1.
    compileSdkMinor = 1

    defaultConfig {
        minSdk = 34
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    // api, not implementation: Compose types sit in this module's public signatures.
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
}
