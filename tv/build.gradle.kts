import java.util.Properties

// The TV launcher. It shares the applicationId with the phone launcher but ships as its own APK, and
// its minSdk sits at Android TV 14, the floor of the TVs it targets.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.metro)
    alias(libs.plugins.ksp)
    alias(libs.plugins.licensee)
    alias(libs.plugins.baselineprofile)
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
    id("cue.manifest-verify")
    id("cue.license-assets")
}

android {
    namespace = "app.cue.launcher.tv"
    compileSdk = 37
    // Parity with :app — Compose 1.13, and therefore material3 1.5, requires minor API 37.1.
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "app.cue.launcher"
        minSdk = 34
        targetSdk = 37
        // Play requires unique version codes across every artifact of app.cue.launcher; the phone
        // counts from 1, the TV module owns the 100000 range.
        versionCode = 100003
        versionName = "1.1.0"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Stored, the bundled fonts are mmapped; compressed, nearly 4 MB of Google Sans Flex would be
    // inflated on the first text measurement of a cold start, on this SoC class a visible cost.
    androidResources {
        noCompress += "ttf"
    }

    // As in :app: the signing key never enters the repository, keystore.properties (gitignored)
    // points at it, and without that file the release build stays unsigned.
    val keystoreProperties = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use(::load)
    }

    signingConfigs {
        if (keystoreProperties.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // ".tv.debug", not ":app"'s ".debug": with a shared suffix a plain installDebug on a
            // phone would overwrite the phone launcher's debug build with the TV one.
            applicationIdSuffix = ".tv.debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Same reason as in :app: the encrypted dependency blob would stand between an APK and a rebuild.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    // As in :app: no baseline, and the same security checks promoted from warnings.
    lint {
        abortOnError = true
        error += setOf(
            "UnsafeImplicitIntentLaunch",
            "UnsafeIntentLaunch",
            "MutableImplicitPendingIntent",
            "UnspecifiedRegisterReceiverFlag",
            "TrustAllX509TrustManager",
            "SetJavaScriptEnabled",
            "DataExtractionRules",
            "AppBundleLocaleChanges",
        )
    }
}

// As in :app: the profile is produced on demand with `./gradlew :tv:generateBaselineProfile` and
// committed, so it reaches the APK even for someone who never runs the benchmark.
// src/main/baselineProfiles adds by hand what no journey reaches, the home switch's service.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

// As in :app: the baseline profile plugin creates nonMinifiedRelease and benchmarkRelease with
// initWith(release) after buildTypes.configureEach has run, so a signingConfig set there is lost
// and they would carry the real key — installable over the release launcher on a real TV, which
// the connected task then uninstalls. The variant API runs after the plugin.
androidComponents {
    onVariants { variant ->
        if (variant.buildType in setOf("nonMinifiedRelease", "benchmarkRelease")) {
            variant.signingConfig.from(android.signingConfigs.getByName("debug"))
        }
    }
}

// The News cache's schema is exported into tv/schemas/ and committed, as :app does with its own.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// The token contract test, the Continue text test, the phone channel's test of the bridge's L2CAP
// vectors, the license list's test and the Continue database's migration test read these straight
// from the repository, outside the test classpath; without declaring them, a change to only
// tokens.json, a translation or an exported schema would leave the tests UP-TO-DATE.
val testedRepositoryFiles = listOf("fixtures/bridge/l2cap.json", "LICENSE", "NOTICE", "LICENSES")
    .map(rootProject::file) +
    listOf(
        "src/main/AndroidManifest.xml",
        "src/main/res/values/colors.xml",
        "src/main/res/values/strings.xml",
        "src/main/res/values-cs/strings.xml",
        "schemas/app.cue.launcher.tv.continuewatching.ContinueDatabase",
    ).map(::file)

tasks.withType<Test>().configureEach {
    inputs.files(testedRepositoryFiles)
        .withPropertyName("testedRepositoryFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// The merged manifest, which the source manifest test cannot see: what a library adds to start itself
// at process start, a boot receiver it leaves enabled, or a component it exports to any app. Each of
// them fails `check` until it is removed in AndroidManifest.xml or allowlisted here once it is known
// to stay inert. The boot paths are declared disabled: WorkManager's, which it enables while the News
// job is scheduled (background-audit.sh --tv holds it), and HelperBootReceiver, enabled only while
// YouTube's switch is on in the main profile. The helper's provider is exported behind DUMP, so it
// needs no entry here; DUMP can be granted to an app that asks for it, and the provider's own check of
// the shell's uid is what admits the helper alone. The home switch's accessibility service is exported
// behind BIND_ACCESSIBILITY_SERVICE, which only the system holds.
mergedManifest {
    allowedProviders.add("androidx.startup.InitializationProvider")
    allowedInitializers.addAll(
        "androidx.lifecycle.ProcessLifecycleInitializer",
        "androidx.profileinstaller.ProfileInstallerInitializer",
    )
    checkComponents = true
    // The home screen's entry is the only component any app may start.
    allowedExported.add("app.cue.launcher.tv.HomeActivity")
}

// Same allowlist as :app's, which holds exactly the licenses whose texts are in LICENSES/ and so in
// the TV launcher's list of licenses too; allowing another means adding its text to LICENSES/,
// NOTICE and both apps' LicenseNotice.
licensee {
    allow("Apache-2.0")
    allow("MIT")
    allow("BSD-3-Clause")
    allowUrl("https://opensource.org/license/mit") {
        because("MIT")
    }
    unusedAction(app.cash.licensee.UnusedAction.IGNORE)
}

dependencies {
    implementation(project(":designsystem"))
    // Scenes are scenarios: the format, its reader and validator, and the engine's evaluation rules.
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.datastore)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.zxing.core)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.sqlite.jdbc)

    baselineProfile(project(":baselineprofile:tv"))
}
