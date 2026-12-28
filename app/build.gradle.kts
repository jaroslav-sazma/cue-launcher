import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.metro)
    alias(libs.plugins.ksp)
    alias(libs.plugins.licensee)
    alias(libs.plugins.android.screenshot)
    alias(libs.plugins.baselineprofile)
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
    id("cue.manifest-verify")
    id("cue.license-assets")
    id("cue.dependency-floors")
    id("cue.screenshot-verify")
}

android {
    namespace = "app.cue.launcher"
    compileSdk = 37
    // Compose 1.13, and therefore material3 1.5, requires minor API 37.1.
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "app.cue.launcher"
        minSdk = 37
        targetSdk = 37
        versionCode = 23
        versionName = "1.5.2"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Stored, the bundled fonts are mmapped; compressed, they would be inflated on the first text
    // measurement of a cold start.
    androidResources {
        noCompress += "ttf"
    }

    // The HA blueprint is packaged straight from the repository rather than copied into assets:
    // a copy would sooner or later drift away from HA_EVENT_ACTION and the manifest, and that is
    // the worst kind of bug to debug. HaEventContractTest guards the match.
    sourceSets.getByName("main").assets.directories.add(rootProject.file("ha").path)

    // The screenshot plugin needs this flag twice: in gradle.properties, which it reads when it is
    // applied, and here at module level, from which AGP creates the screenshotTest variant.
    experimentalProperties["android.experimental.enableScreenshotTest"] = true

    // The signing key never enters the repository. keystore.properties in the repository root
    // (gitignored) points at it; without that file the release build stays unsigned, which is what
    // CI and every other clone get.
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
            // Installs next to the release app instead of over it, so a phone that runs the release
            // launcher every day keeps it and its data. The namespace, and with it every class name,
            // stays app.cue.launcher. HA events reach the release app only: both blueprints address
            // the package app.cue.launcher, and that is a public contract.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // AGP would otherwise embed the dependency list in the APK as a blob encrypted with Google's key:
    // nobody else can read it, and it stands between a published APK and a rebuild from the same tag.
    // The bundle keeps it, which is where Play reads it from.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    // The app switches its language at runtime (Settings → Language, locales_config.xml). With
    // language splits Play would install only the device's language, and switching to Czech on an
    // English phone would show English strings.
    bundle {
        language {
            enableSplit = false
        }
    }

    // No baseline file on purpose: a finding is fixed or suppressed at the line with a reason, never
    // hidden in bulk. The security checks below are promoted from warnings so they cannot slip in.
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

// Opt-in compiler metrics for recomposition audits: `./gradlew assembleDebug -PcomposeReports`
// writes stability/skippability reports into app/build/compose_reports/.
composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
    if (project.hasProperty("composeReports")) {
        reportsDestination = layout.buildDirectory.dir("compose_reports")
        metricsDestination = layout.buildDirectory.dir("compose_reports")
    }
}

// The profile is not generated on every build: it is produced on demand with
// `./gradlew :app:generateBaselineProfile` and committed, so it reaches the APK even for someone
// who never runs the benchmark. src/main/baselineProfiles adds by hand what no journey reaches — the
// watch link, the notification listener and the manifest receivers, and what they run on.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

// Room exports the schema into app/schemas/, which is committed — the basis for migrations from
// the moment the first version reaches a user's device.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// The contract tests read these straight from the repository, outside the test classpath; without
// declaring them, a change to only the README or the issue form would leave the tests UP-TO-DATE.
val testedRepositoryFiles = listOf(
    ".github/ISSUE_TEMPLATE", "README.md", "LICENSE", "NOTICE", "LICENSES", "ha", "fixtures/scenarios",
    "fixtures/baselineprofile", "fixtures/bridge", "fixtures/vault", "fixtures/reader", "docs/bridge-protocol.md",
    "designsystem/src/main/kotlin", "designsystem/src/main/assets",
).map(rootProject::file) + listOf(
    "build.gradle.kts", "schemas", "src/main/AndroidManifest.xml", "src/main/kotlin", "src/main/assets", "src/benchmark",
    "src/main/res/values/strings.xml", "src/main/res/values-cs/strings.xml",
).map(::file)

tasks.withType<Test>().matching { it.name.endsWith("UnitTest") }.configureEach {
    inputs.files(testedRepositoryFiles)
        .withPropertyName("testedRepositoryFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

// The providers and androidx.startup initializers of the merged manifest known to be inert;
// cue.manifest-verify fails `check` on any other that is not the app's own. Each export without a
// permission is an entry another app must reach, AndroidManifest.xml says why; the debug build's
// PreviewActivity, which Android Studio starts from the shell to run a preview on a device, is the
// one a library brings, and the release must never carry it, the bridge's adb fixtures, the reader's
// probe, the backup's export probe or the benchmark builds' reader seed.
mergedManifest {
    forbiddenInRelease.addAll(
        "androidx.compose.ui.tooling.PreviewActivity",
        "app.cue.launcher.debug.bridge.BridgeFixtureReceiver",
        "app.cue.launcher.debug.bridge.BridgeFixtureReplyReceiver",
        "app.cue.launcher.debug.reader.ReaderProbeReceiver",
        "app.cue.launcher.debug.backup.BackupExportProbeReceiver",
        "app.cue.launcher.benchmark.ReaderBenchmarkSeedReceiver",
    )
    allowedProviders.add("androidx.startup.InitializationProvider")
    allowedInitializers.addAll(
        "androidx.lifecycle.ProcessLifecycleInitializer",
        "androidx.profileinstaller.ProfileInstallerInitializer",
    )
    checkComponents = true
    allowedExported.addAll(
        "app.cue.launcher.MainActivity",
        "app.cue.launcher.feature.reader.ReaderActivity",
        "app.cue.launcher.system.bridge.ProcessTextActivity",
        "app.cue.launcher.system.watch.WatchOpenActivity",
        "app.cue.launcher.system.watch.WatchLinkService",
        "app.cue.launcher.system.BluetoothDisconnectReceiver",
        "app.cue.launcher.system.watch.WatchBluetoothReceiver",
        "app.cue.launcher.system.HaEventReceiver",
        "androidx.compose.ui.tooling.PreviewActivity",
    )
}

// Allows exactly the licenses whose texts are in LICENSES/. A dependency that brings another one
// fails `check`; allowing it means adding its text to LICENSES/, NOTICE and LicenseNotice too.
// SLF4J names MIT only by a URL Licensee does not map to the SPDX id, hence allowUrl; MIT stays
// allowed for the next dependency that names it properly, so its warning while unused is silenced.
licensee {
    allow("Apache-2.0")
    allow("MIT")
    // CameraX's camera-core names it beside Apache-2.0 for the libyuv in its native library.
    allow("BSD-3-Clause")
    allowUrl("https://opensource.org/license/mit") {
        because("MIT")
    }
    // Google Play services' client libraries for the Data Layer to the watch, under the Android SDK
    // terms rather than a license in LICENSES/: pinned one by one with the ones they bring, so a bump
    // that changes any of them fails here first. :watch has the same list, which LicenseNoticesTest
    // holds identical.
    listOf(
        "play-services-wearable" to libs.versions.playServicesWearable.get(),
        "play-services-base" to "18.5.0",
        "play-services-basement" to "18.10.0",
        "play-services-tasks" to "18.2.0",
    ).forEach { (artifact, version) ->
        allowDependency("com.google.android.gms", artifact, version) {
            because("Android SDK terms; linked under the additional permission in NOTICE")
        }
    }
    unusedAction(app.cash.licensee.UnusedAction.IGNORE)
}

androidComponents {
    // The baseline profile plugin creates nonMinifiedRelease and benchmarkRelease with initWith(release)
    // after buildTypes.configureEach has run, so a signingConfig set there is lost and they carry the
    // real key: installable over the release app on the daily phone, which the connected task
    // uninstalls after the run. The variant API runs after the plugin. The two get src/benchmark too, the
    // reader's seed for the journey, with the journey's made-up feeds as assets; release never does.
    onVariants { variant ->
        if (variant.buildType in setOf("nonMinifiedRelease", "benchmarkRelease")) {
            variant.signingConfig.from(android.signingConfigs.getByName("debug"))
            variant.sources.kotlin?.addStaticSourceDirectory("src/benchmark/kotlin")
            variant.sources.manifests.addStaticManifestFile("src/benchmark/AndroidManifest.xml")
            variant.sources.assets?.addStaticSourceDirectory(rootProject.file("fixtures/reader/journey").path)
        }
    }
}

// The reader journey runs against the benchmark builds' seed, which no release app has, so it leaves
// the generated profiles once copied. Trap: the plugin's own filter {} (1.5.0) leaves the startup
// profile as it is, and merges that into the baseline profile it saves. Locals only, as the
// configuration cache cannot store a reference to the script.
tasks.matching { it.name == "copyReleaseBaselineProfileIntoSrc" }.configureEach {
    val benchmarkRule = Regex("Lapp/cue/launcher/benchmark/")
    val profiles = listOf("baseline-prof.txt", "startup-prof.txt")
        .map { layout.projectDirectory.file("src/release/generated/baselineProfiles/$it").asFile }
    doLast {
        profiles.filter { it.exists() }.forEach { profile ->
            val kept = profile.readLines().filterNot { benchmarkRule.containsMatchIn(it) }
            profile.writeText(kept.joinToString("\n", postfix = "\n"))
        }
    }
}

// Each floor stays only until verifyReleaseDependencyFloors reports that the libraries bringing the
// module ask for its fixed release themselves.
dependencyFloors {
    // From CameraX. R8 keeps only its ListenableFuture, so the affected collections never shipped.
    floor("com.google.guava:guava", "33.7.2-android", because = "GHSA-xxph-c9ww-hj94")
}

dependencies {
    implementation(project(":designsystem"))
    implementation(project(":engine"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    // The reader's website tabs, in its own process; every call behind WebViewFeature.
    implementation(libs.androidx.webkit)
    // The reader's article images only, in its own process, over the reader's own HTTP client.
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.websockets)
    // The scanner of a TV's pairing code: CameraX for the preview and the frames, ZXing to read them.
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.compose)
    implementation(libs.zxing.core)
    // The Data Layer to the watch launcher; the fragment it brings is raised, see the catalog.
    implementation(project(":wearcontract"))
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.wear.remote.interactions)
    implementation(libs.androidx.fragment)
    // On devices without Play Store the profile is only converted to its AOT form by
    // ProfileInstaller on first start.
    implementation(libs.androidx.profileinstaller)
    debugImplementation(libs.compose.ui.tooling)

    baselineProfile(project(":baselineprofile:app"))

    screenshotTestImplementation(platform(libs.compose.bom))
    screenshotTestImplementation(libs.compose.ui.tooling)
    screenshotTestImplementation(libs.screenshot.validation.api)

    testImplementation(testFixtures(project(":engine")))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    // The reader's parsers and its database's SQL, run on the JVM: android.jar has neither an
    // XmlPullParser nor an SQLite there.
    testImplementation(libs.kxml2)
    testImplementation(libs.sqlite.jdbc)
}
