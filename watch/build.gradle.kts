import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Properties
import javax.inject.Inject

// The watch launcher. It shares the applicationId with the phone launcher and ships as the Wear
// track of the same Play listing; it is not standalone, every scenario lives on the phone.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.metro)
    alias(libs.plugins.licensee)
    alias(libs.plugins.baselineprofile)
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
    id("cue.manifest-verify")
    id("cue.license-assets")
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

android {
    namespace = "app.cue.launcher.watch"
    compileSdk = 37
    // Wear Compose 1.8 requires minor API 37.2, which only this module compiles against.
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "app.cue.launcher"
        minSdk = 37
        targetSdk = 37
        // Play requires unique version codes across every artifact of app.cue.launcher; the phone
        // counts from 1, the TV owns the 100000 range, the watch the 200000 range.
        versionCode = 200006
        versionName = "1.0.5"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (!keystoreProperties.getProperty("storeFile").isNullOrBlank()) {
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
            // ".debug", the phone's own suffix, unlike :tv: the Data Layer connects only an app with
            // the same package and signing key on both nodes, so the debug watch app pairs with the
            // phone's debug launcher.
            applicationIdSuffix = ".debug"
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

    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }

    // The glyph font (designsystem's mdi.ttf, 1.3 MB) is read through a typeface each process opens
    // anew, the widget's renders included; stored, it is mapped as it lies in the APK rather than
    // inflated into memory first.
    androidResources {
        noCompress += "ttf"
    }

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

// As in :app and :tv: the profile is produced on demand with `./gradlew :watch:generateBaselineProfile`
// and committed, so it reaches the APK even for someone who never runs the benchmark.
// src/main/baselineProfiles adds by hand what no journey reaches — the widget's render, the Data
// Layer listener and what they run on.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}

// The journeys run against the benchmark builds' made-up phone, whose classes no release app has, so
// they leave the generated profiles once copied. Trap: the plugin's own filter {} (1.5.0) leaves the
// startup profile as it is, and merges that into the baseline profile it saves.
// Locals only, as the configuration cache cannot store a reference to the script.
tasks.matching { it.name == "copyReleaseBaselineProfileIntoSrc" }.configureEach {
    val benchmarkRule = Regex("Lapp/cue/launcher/watch/(benchmark/|DebugHooks[;$]|BenchmarkSeedReceiver[;$])")
    val profiles = listOf("baseline-prof.txt", "startup-prof.txt")
        .map { layout.projectDirectory.file("src/release/generated/baselineProfiles/$it").asFile }
    doLast {
        profiles.filter { it.exists() }.forEach { profile ->
            val kept = profile.readLines().filterNot { benchmarkRule.containsMatchIn(it) }
            profile.writeText(kept.joinToString("\n", postfix = "\n"))
        }
    }
}

// WatchFaceTokensContractTest reads the face's design straight from the repository.
tasks.withType<Test>().configureEach {
    inputs.files(rootProject.fileTree("watchface/design") { include("*.json") })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("watchFaceDesign")
}

// The widget service is exported behind BIND_TILE_PROVIDER, which only the system holds. The Data
// Layer listener has to be exported without a permission for Google Play services to bind it; its
// binder admits Play services' uid alone. The benchmark builds' seed receiver is kept out of the
// release by the source sets below, the debug build's preview receiver by its own; the release's
// verifyReleaseMergedManifest holds both out before packaging.
mergedManifest {
    forbiddenInRelease.addAll(
        "app.cue.launcher.watch.BenchmarkSeedReceiver",
        "app.cue.launcher.watch.WidgetPreviewReceiver",
    )
    allowedProviders.add("androidx.startup.InitializationProvider")
    allowedInitializers.addAll(
        "androidx.lifecycle.ProcessLifecycleInitializer",
        "androidx.profileinstaller.ProfileInstallerInitializer",
    )
    checkComponents = true
    allowedExported.addAll(
        "app.cue.launcher.watch.MainActivity",
        "app.cue.launcher.watch.datalayer.WatchListenerService",
    )
}

// The phone's allowlist, plus Google Play services' client libraries, pinned one by one with the
// ones they bring, so a bump that changes any of them fails here first; LicenseNoticesTest in :app
// holds this list identical to the phone's.
licensee {
    allow("Apache-2.0")
    allow("MIT")
    allow("BSD-3-Clause")
    allowUrl("https://opensource.org/license/mit") {
        because("MIT")
    }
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

// The default watch face. Each variant packs the :watchface APK built for its own application id
// into assets/default_watchface.apk and the validator's token for that id into a string resource,
// which the manifest's DEFAULT_WATCHFACE_VALIDATION_TOKEN meta-data points to; the validator also
// rejects a face whose package is not <application id>.watchfacepush.<name>. A release face without
// its key (keystore.properties has none, as on CI) is neither built nor packed: the token stays
// empty and the system installs no face. A signed app with an unsigned face fails when it is
// packaged, since the face key of a published app can never change afterwards; compiling, tests and
// lint do not, so a build of the phone or TV launcher never waits for the face's key.
abstract class DefaultWatchFace : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val faceApk: ConfigurableFileCollection

    @get:Classpath
    abstract val validator: ConfigurableFileCollection

    @get:Input
    abstract val validatorSha256: Property<String>

    @get:Input
    abstract val marketplacePackage: Property<String>

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @get:OutputDirectory
    abstract val res: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun generate() {
        assets.get().asFile.apply { deleteRecursively(); mkdirs() }
        val apk = faceApk.asFileTree.matching { include("*.apk") }.files.singleOrNull()
        val token = if (apk != null) {
            validate(apk)
        } else {
            logger.warn("The watch face has no signing key, so this build carries no default face.")
            ""
        }
        res.file("values/default_watchface.xml").get().asFile.apply {
            parentFile.mkdirs()
            writeText(
                "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n" +
                    "    <string name=\"default_watchface_token\" translatable=\"false\">$token</string>\n" +
                    "</resources>\n",
            )
        }
    }

    // The validator runs as a plain JVM program in the same build that reads the signing keys, so its
    // jar is held to a checksum checked against Google Maven's: a validator update has to restate it.
    private fun checkValidator() {
        val jar = validator.files.singleOrNull() ?: throw GradleException("Expected one validator jar: ${validator.files}")
        val actual = MessageDigest.getInstance("SHA-256").digest(jar.readBytes())
            .joinToString("") { byte -> "%02x".format(byte) }
        if (actual != validatorSha256.get()) {
            throw GradleException(
                "${jar.name} has SHA-256 $actual, not the expected ${validatorSha256.get()}: check it " +
                    "against Google Maven and update watchFaceValidatorSha256 in gradle/libs.versions.toml.",
            )
        }
    }

    private fun validate(apk: File): String {
        checkValidator()
        val output = ByteArrayOutputStream()
        val result = exec.javaexec {
            classpath = validator
            mainClass.set("com.google.android.wearable.watchface.validator.cli.DwfValidation")
            args("--apk_path=${apk.absolutePath}", "--package_name=${marketplacePackage.get()}")
            standardOutput = output
            errorOutput = output
            isIgnoreExitValue = true
        }
        val log = output.toString()
        val token = Regex("generated token: (\\S+)").find(log)?.groupValues?.get(1)
        if (result.exitValue != 0 || token == null) {
            throw GradleException("The watch face did not validate (exit ${result.exitValue}):\n$log")
        }
        apk.copyTo(assets.file("default_watchface.apk").get().asFile, overwrite = true)
        return token
    }
}

abstract class RequireWatchFaceKey : DefaultTask() {

    @get:Input
    abstract val faceSigned: Property<Boolean>

    @get:Input
    abstract val appSigned: Property<Boolean>

    @TaskAction
    fun verify() {
        if (appSigned.get() && !faceSigned.get()) {
            throw GradleException(
                "keystore.properties signs the watch app but not its default face: add watchFaceStoreFile, " +
                    "watchFaceStorePassword, watchFaceKeyAlias and watchFaceKeyPassword (CONTRIBUTING.md).",
            )
        }
    }
}

val watchFaceApkUsage: Usage = objects.named("cue-watchface-apk")
val watchFaceVariantAttribute: Attribute<String> = Attribute.of("app.cue.watchface.variant", String::class.java)
val watchFaceValidator: Configuration = configurations.create("watchFaceValidator") {
    isCanBeConsumed = false
    isTransitive = false
}
val watchFaceApks = listOf("debug", "release").associateWith { buildType ->
    configurations.create("watchFace${buildType.replaceFirstChar(Char::uppercase)}") {
        isCanBeConsumed = false
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, watchFaceApkUsage)
            attribute(watchFaceVariantAttribute, buildType)
        }
    }
}
val releaseFaceSigned = !keystoreProperties.getProperty("watchFaceStoreFile").isNullOrBlank()
val releaseAppSigned = !keystoreProperties.getProperty("storeFile").isNullOrBlank()

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val release = variant.buildType == "release"
        // The baseline profile plugin derives nonMinifiedRelease and benchmarkRelease from release and
        // copies src/release into them, so the release twin of DebugHooks lives in src/releaseHooks
        // and only release gets it; the two benchmark builds get src/benchmark instead, with the seed
        // the journeys need, and the debug key, as in :app, so they never install over a release app.
        // They carry no default face.
        val benchmark = variant.buildType in setOf("nonMinifiedRelease", "benchmarkRelease")
        if (release) variant.sources.kotlin?.addStaticSourceDirectory("src/releaseHooks/kotlin")
        if (benchmark) {
            variant.signingConfig.from(android.signingConfigs.getByName("debug"))
            variant.sources.kotlin?.addStaticSourceDirectory("src/benchmark/kotlin")
            variant.sources.manifests.addStaticManifestFile("src/benchmark/AndroidManifest.xml")
        }
        val task = tasks.register<DefaultWatchFace>("generate${name}DefaultWatchFace") {
            val face = watchFaceApks[variant.buildType.orEmpty()]
            if (face != null && (!release || releaseFaceSigned)) faceApk.from(face)
            validator.from(watchFaceValidator)
            validatorSha256.set(libs.versions.watchFaceValidatorSha256)
            marketplacePackage.set(variant.applicationId)
            assets.set(layout.buildDirectory.dir("generated/defaultWatchFace/$name/assets"))
            res.set(layout.buildDirectory.dir("generated/defaultWatchFace/$name/res"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(task, DefaultWatchFace::assets)
        variant.sources.res?.addGeneratedSourceDirectory(task, DefaultWatchFace::res)
        if (release) {
            val requireKey = tasks.register<RequireWatchFaceKey>("require${name}WatchFaceKey") {
                faceSigned.set(releaseFaceSigned)
                appSigned.set(releaseAppSigned)
            }
            tasks.named { it == "package$name" || it == "package${name}Bundle" }.configureEach {
                dependsOn(requireKey)
            }
        }
    }
}

dependencies {
    watchFaceValidator(libs.watchface.validator.push.cli)
    watchFaceApks.values.forEach { add(it.name, project(":watchface")) }
    implementation(project(":designsystem"))
    implementation(project(":wearcontract"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.glance.wear)
    implementation(libs.glance.wear.core)
    implementation(libs.compose.remote.creation.compose)
    implementation(libs.compose.remote.creation)
    implementation(libs.compose.remote.core)
    implementation(libs.wear.compose.remote.material3)
    // The fragment Play services bring is raised, see the catalog.
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.wear.remote.interactions)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.profileinstaller)
    debugImplementation(libs.compose.remote.player.view)
    baselineProfile(project(":baselineprofile:watch"))

    testImplementation(libs.kotlinx.coroutines.test)
}
