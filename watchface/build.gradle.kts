// The watch face :watch pushes as its default: Watch Face Format, no code, only the manifest and
// resources. Its package has to be <marketplace>.watchfacepush.<name>, so each :watch variant gets
// a face built under its own application id.
import com.android.build.api.artifact.SingleArtifact
import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    id("cue.watchface")
}

// A face installed on a watch is only ever updated by an APK signed with the key it was installed
// with; any other key makes the system skip the update silently and the face freezes at its old
// version. So the release key lives beside the app's (keystore.properties), and the debug key is
// generated once outside build/, where `clean` cannot replace it with a new one.
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val releaseFaceKey: String? = keystoreProperties.getProperty("watchFaceStoreFile")?.takeIf { it.isNotBlank() }
val debugFaceKeystore: File = layout.projectDirectory.file("debug-face.jks").asFile

abstract class DebugFaceKey : DefaultTask() {

    @get:Internal
    abstract val keystore: Property<File>

    @get:Internal
    abstract val keytool: Property<String>

    @get:Inject
    abstract val exec: ExecOperations

    // Deliberately no declared output: Gradle may delete a task's outputs before it runs again,
    // and this file must outlive every build.
    @TaskAction
    fun generate() {
        val file = keystore.get()
        if (file.exists()) return
        exec.exec {
            commandLine(
                keytool.get(), "-genkeypair", "-keystore", file.absolutePath, "-storepass", "android",
                "-keypass", "android", "-alias", "face", "-keyalg", "RSA", "-keysize", "2048",
                "-validity", "10000", "-dname", "CN=Cue watch face debug",
            )
        }
    }
}

val debugFaceKey = tasks.register<DebugFaceKey>("debugFaceKey") {
    keystore.set(debugFaceKeystore)
    keytool.set(File(System.getProperty("java.home"), "bin/keytool").absolutePath)
}
val debugKeyTasks = listOf("Debug", "Verify", "Calibrate").flatMap { listOf("validateSigning$it", "package$it") }
tasks.named { it in debugKeyTasks }.configureEach {
    dependsOn(debugFaceKey)
}

android {
    namespace = "app.cue.launcher.watchfacepush.cue"
    // The face has no code, so its platform only has to be one CI installs anyway.
    compileSdk = 37
    compileSdkMinor = 1

    // The ids repeat :watch's on purpose: the validator in :watch fails the build on any face whose
    // package is not that variant's <application id>.watchfacepush.<name>, which reading :watch's
    // configuration from here could not do better. versionCode is the face's own, independent of
    // :watch's, and goes up whenever the face changes.
    defaultConfig {
        applicationId = "app.cue.launcher.watchfacepush.cue"
        minSdk = 37
        targetSdk = 37
        versionCode = 3
        versionName = "3"
        manifestPlaceholders["faceLabel"] = "@string/face_name"
    }

    signingConfigs {
        create("faceDebug") {
            storeFile = debugFaceKeystore
            storePassword = "android"
            keyAlias = "face"
            keyPassword = "android"
        }
        if (releaseFaceKey != null) {
            create("faceRelease") {
                storeFile = rootProject.file(releaseFaceKey)
                storePassword = keystoreProperties.getProperty("watchFaceStorePassword")
                keyAlias = keystoreProperties.getProperty("watchFaceKeyAlias")
                keyPassword = keystoreProperties.getProperty("watchFaceKeyPassword")
            }
        }
    }

    buildTypes {
        // The validator rejects any dex ("APK contains files that are not allowed"); R8 with no keep
        // rule drops the R classes and the Kotlin standard library AGP's built-in Kotlin adds, the
        // only code there is. Resource shrinking stays off: no code references the face.
        debug {
            isDebuggable = false
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("faceDebug")
        }
        release {
            isMinifyEnabled = true
            signingConfig = signingConfigs.findByName("faceRelease")
        }
        // Two faces installed by hand under ids of their own (design/README.md); :watch never packs
        // them. verify freezes the time and every readout to the reference renders', calibrate
        // prints the accelerometer angles the tilt reads.
        create("verify") {
            initWith(getByName("debug"))
            manifestPlaceholders["faceLabel"] = "Cue: Watch verify"
        }
        create("calibrate") {
            initWith(getByName("debug"))
            manifestPlaceholders["faceLabel"] = "Cue: Watch calibrate"
        }
    }

    packaging {
        resources.excludes += "kotlin/**"
    }

    // The face's resources are read through raw/watchface.xml, which lint does not follow, and the
    // face never stands on Play on its own: :watch carries it, so the standalone flag is :watch's.
    lint {
        abortOnError = true
        disable += setOf("UnusedResources", "NotShrinkingResources", "WearStandaloneAppFlag")
    }
}

val watchFaceApkUsage: Usage = objects.named("cue-watchface-apk")
val watchFaceVariantAttribute: Attribute<String> = Attribute.of("app.cue.watchface.variant", String::class.java)

val watchFaceApkConfigurations = listOf("debug", "release").associateWith { buildType ->
    configurations.create("watchFaceApk${buildType.replaceFirstChar(Char::uppercase)}") {
        isCanBeConsumed = true
        isCanBeResolved = false
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, watchFaceApkUsage)
            attribute(watchFaceVariantAttribute, buildType)
        }
    }
}

androidComponents {
    onVariants { variant ->
        when (variant.buildType) {
            "debug" -> variant.applicationId.set("app.cue.launcher.debug.watchfacepush.cue")
            "verify" -> variant.applicationId.set("app.cue.launcher.debug.watchface.verify")
            "calibrate" -> variant.applicationId.set("app.cue.launcher.debug.watchface.calibrate")
        }
        val configuration = watchFaceApkConfigurations[variant.buildType.orEmpty()] ?: return@onVariants
        configuration.outgoing.artifact(variant.artifacts.get(SingleArtifact.APK))
    }
}
