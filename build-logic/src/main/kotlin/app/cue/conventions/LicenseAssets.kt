package app.cue.conventions

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

// An app has to hand its users the license texts (Apache-2.0 §4, MPL-2.0 §3.2), so LICENSE, NOTICE
// and LICENSES/ go into assets/licenses/. They stay in the repository root, where GitHub and readers
// look for them; adding the root itself as an asset directory would package the whole repository.
abstract class LicenseAssets : DefaultTask() {

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val texts: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val target = output.get().asFile
        target.deleteRecursively()
        val licenses = target.resolve("licenses").apply { mkdirs() }
        texts.files.forEach { it.copyTo(licenses.resolve(it.name)) }
    }
}
