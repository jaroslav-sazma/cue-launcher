// The scenario engine and the scenario model it evaluates, in plain Kotlin on the JVM without the
// Android SDK, so the TV launcher can share them with the phone — and with them the bridge's X25519,
// HKDF and ChaCha20-Poly1305, which the TV's channel to the phone reuses. The packages stay those of
// :app.
plugins {
    // By id, without a version: KGP is on the root build's classpath already (build.gradle.kts), and
    // Gradle refuses a versioned request for a plugin loaded there.
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.metro)
    // Android lint for a JVM module, run as :engine:lint with lint's default severities. An app's
    // lint does not look at these sources: it sees only engine.jar, through its bytecode checks.
    id("com.android.lint")
    `java-test-fixtures`
    id("cue.jvm-target")
    id("cue.detekt")
    id("cue.junit5")
}

// The model's classes sit in :app's composable signatures. Compose takes the stability of a class from
// another module from what its compiler recorded there, and counts a class it recorded nothing for as
// unstable — so the compiler runs here too, with :app's configuration, and infers what it did in :app.
composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("app/compose-stability.conf"))
}

detekt {
    source.from("src/testFixtures/kotlin")
}

// The vault tests read the shared vectors, and the license reflow test the license texts, straight
// from the repository, outside the test classpath; without declaring them, a change to only those
// files would leave the tests UP-TO-DATE.
tasks.withType<Test>().configureEach {
    inputs.files(listOf("fixtures/vault", "LICENSE", "NOTICE", "LICENSES").map(rootProject::file))
        .withPropertyName("testedRepositoryFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    // api: Flow and the JSON types sit in the engine's and the model's public signatures.
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    // The watch's replay reaches back as far as the protocol's shown form takes it to (WatchReplay.kt):
    // one constant, inlined, so nothing of :wearcontract is needed at run time, nor by the TV.
    compileOnly(project(":wearcontract"))
    // The Compose compiler insists on the runtime being on the classpath of every compilation, though
    // nothing here is composable and nothing of it is needed at run time.
    listOf("compileOnly", "testFixturesCompileOnly", "testCompileOnly").forEach { configuration ->
        configuration(platform(libs.compose.bom))
        configuration(libs.compose.runtime)
    }

    testFixturesImplementation(platform(libs.junit5.bom))
    testFixturesImplementation(libs.junit5.api)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
