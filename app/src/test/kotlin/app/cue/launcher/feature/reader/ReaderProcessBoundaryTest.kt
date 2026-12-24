package app.cue.launcher.feature.reader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// The reader runs in a process of its own, so the line between it and the launcher is held by this
// rule rather than by a module: Room and DataStore assume a single process, and the launcher's graph
// is never built in the reader's.
class ReaderProcessBoundaryTest {

    @Test
    fun `the reader imports nothing of the launcher`() {
        val sources = readerSources()
        assertTrue(sources.size >= MIN_READER_SOURCES) { "the reader's packages were not found: $sources" }

        val offenders = sources.flatMap { file ->
            launcherImports(file)
                .filterNot { it.startsWith(LAUNCHER) && allowedInReader(it.removePrefix(LAUNCHER)) }
                .filterNot { file.name in FACADE_FILES && it in FACADE_IMPORTS }
                .map { "${file.name}: $it" }
        }

        assertTrue(offenders.isEmpty()) { "The reader reaches into the launcher: $offenders" }
    }

    @Test
    fun `the reader never names the launcher's database, settings or graph`() {
        val offenders = readerSources().filter { file ->
            val text = file.readText()
            FORBIDDEN_NAMES.any { it in text }
        }

        assertTrue(offenders.isEmpty()) { "The reader names the launcher's state: ${offenders.map { it.name }}" }
    }

    @Test
    fun `the launcher knows the reader only through ReaderLink`() {
        val offenders = launcherSources().flatMap { file ->
            launcherImports(file)
                .filter { import -> READER_PACKAGES.any { import.startsWith("$LAUNCHER$it.") } }
                .filterNot { it == READER_LINK || isEngine(it) }
                .map { "${file.name}: $it" }
        }

        assertTrue(offenders.isEmpty()) { "The launcher reaches past ReaderLink: $offenders" }
    }

    @Test
    fun `an engine import is known by its package and what it declares, not by its file's name`() {
        assertTrue(isEngine("app.cue.launcher.data.reader.ReaderLimits"))
        assertTrue(isEngine("app.cue.launcher.data.reader.ReaderAddressResult"))
        assertTrue(isEngine("app.cue.launcher.data.scenario.checkReaderConfig"))
        assertFalse(isEngine("app.cue.launcher.data.reader.ReaderFiles"))
        assertFalse(isEngine("app.cue.launcher.data.reader.ReaderUrlForm"))
    }

    // ReaderLink shares the reader's package but lives in the launcher's process, and the bridge's
    // provider shares it the other way round; a reference across would run in the wrong process.
    @Test
    fun `what runs in the reader's process never names ReaderLink`() {
        val sources = readerProcessSources()
        assertTrue(sources.size >= MIN_READER_SOURCES) { "the reader's process sources were not found: $sources" }

        val offenders = sources.filter { file -> READER_LINK_NAME.containsMatchIn(file.readText()) }

        assertTrue(offenders.isEmpty()) { "The reader's process reaches ReaderLink: ${offenders.map { it.name }}" }
    }

    @Test
    fun `the shared design system holds no launcher state`() {
        val sources = File(SOURCE_ROOT, "designsystem").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(sources.isNotEmpty()) { "the design system's sources were not found" }

        val offenders = sources.flatMap { file ->
            val text = file.readText()
            STATE_PACKAGES.filter { "$LAUNCHER$it." in text }.map { "${file.name}: $it" }
        }

        assertTrue(offenders.isEmpty()) { "The design system reaches into launcher state: $offenders" }
    }

    // The reader's rules and backup model that :engine holds in the reader's package (ReaderAddress,
    // ReaderConfig, ReaderLimits) are plain Kotlin without state, shared by both sides: the backup's
    // checks have to be the reader's own. The app has that package too, so an import counts as the
    // engine's when one of :engine's files in its package declares the name, whatever file it is in.
    private fun isEngine(import: String): Boolean =
        import.substringAfterLast('.') in ENGINE_DECLARATIONS[import.substringBeforeLast('.')].orEmpty()

    private fun readerProcessSources(): List<File> = readerSources().filter { it.name !in FACADE_FILES }

    private fun allowedInReader(name: String): Boolean =
        name in GENERATED || READER_PACKAGES.any { name.startsWith("$it.") } || name.startsWith("designsystem.")

    private fun launcherImports(file: File): List<String> = file.readLines()
        .filter { it.startsWith("import $LAUNCHER") }
        .map { it.removePrefix("import ").substringBefore(" as ").trim() }

    private fun readerSources(): List<File> = READER_PACKAGES
        .map { File(SOURCE_ROOT, it.replace('.', '/')) }
        .flatMap { dir -> dir.walkTopDown().filter { it.extension == "kt" } }

    private fun launcherSources(): List<File> {
        val reader = readerSources().toSet()
        return SOURCE_ROOT.walkTopDown().filter { it.extension == "kt" && it !in reader }.toList()
    }

    private companion object {

        const val LAUNCHER = "app.cue.launcher."

        const val READER_LINK = "app.cue.launcher.system.reader.ReaderLink"

        const val MIN_READER_SOURCES = 4

        val READER_PACKAGES = listOf("feature.reader", "data.reader", "system.reader")

        // ReaderLink runs in the launcher's process and switches the reader's component as the
        // launcher switches its other gated ones.
        val FACADE_FILES = setOf("ReaderLink.kt")

        val FACADE_IMPORTS = setOf(
            "app.cue.launcher.system.isGatedComponentEnabled",
            "app.cue.launcher.system.setGatedComponentEnabled",
            "app.cue.launcher.system.ReaderBackupLink",
            "app.cue.launcher.system.ReaderExport",
            "app.cue.launcher.system.ReaderOpened",
        )

        // Constants the build generates, with no state behind them.
        val GENERATED = setOf("R", "BuildConfig")

        val READER_LINK_NAME = Regex("""\bReaderLink\b""")

        val STATE_PACKAGES = listOf("di", "data", "system")

        val FORBIDDEN_NAMES = listOf("cue.db", "settings.json", "CueDatabase", "CueApplication", "AppGraph")

        val REPO_ROOT: File = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "fixtures/scenarios").isDirectory }

        val SOURCE_ROOT: File = REPO_ROOT.resolve("app/src/main/kotlin/app/cue/launcher")

        val ENGINE_ROOT: File = REPO_ROOT.resolve("engine/src/main/kotlin")

        val DECLARATION = Regex(
            """^(?:(?:public|data|sealed|enum|value|abstract|open|annotation|inline|const|fun)\s+)*""" +
                """(?:class|object|interface|fun|val|var|typealias)\s+(?:<[^>]*>\s+)?(?:[\w.<>?, ]+\.)?(\w+)""",
            RegexOption.MULTILINE,
        )

        // Package by package, from the directories under engine/src/main/kotlin.
        val ENGINE_DECLARATIONS: Map<String, Set<String>> by lazy {
            ENGINE_ROOT.walkTopDown().filter { it.isDirectory }.associate { dir ->
                val names = dir.listFiles { file -> file.extension == "kt" }.orEmpty()
                    .flatMap { file -> DECLARATION.findAll(file.readText()).map { it.groupValues[1] } }
                dir.relativeTo(ENGINE_ROOT).path.replace(File.separatorChar, '.') to names.toSet()
            }
        }
    }
}
