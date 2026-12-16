package app.cue.conventions.watchface

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

enum class FaceKind { LIVE, VERIFY }

@CacheableTask
abstract class GenerateWatchFace : DefaultTask() {

    @get:Internal
    abstract val design: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val designFiles: ConfigurableFileCollection

    @get:Input
    abstract val kind: Property<FaceKind>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val root = design.get().asFile
        val target = output.get().asFile.apply { deleteRecursively() }
        val model = WatchFaceDesign.load(root)
        val raw = target.resolve("raw/watchface.xml").apply { parentFile.mkdirs() }
        val fonts = target.resolve("font").apply { mkdirs() }
        val ttfs = root.resolve("fonts").listFiles { file -> file.extension == "ttf" }.orEmpty()
        val face = WatchFaceXml(model, if (kind.get() == FaceKind.VERIFY) Sources.VERIFY else Sources.LIVE)
        raw.writeText(face.render())

        val images = IMAGE_DIRECTORIES.flatMap { root.resolve(it).listFiles { file -> file.extension == "png" }.orEmpty().toList() }
        val byName = images.groupBy { it.nameWithoutExtension }
        byName.filterValues { it.size > 1 }.keys.firstOrNull()?.let { error("two design images are named $it") }
        val drawables = target.resolve("drawable-nodpi").apply { mkdirs() }
        face.resources.forEach { name ->
            val source = byName[name]?.single() ?: error("watchface.xml draws $name, which the design does not have")
            val crop = face.crops[name]
            if (crop == null) source.copyTo(drawables.resolve(source.name)) else cut(source, crop, drawables.resolve(source.name))
        }
        ttfs.forEach { it.copyTo(fonts.resolve(it.name)) }
    }

    companion object {
        val IMAGE_DIRECTORIES = listOf("layers", "masks", "digits", "hands", "icons")
        val INPUTS = listOf("*.json", "fonts/*.ttf") + IMAGE_DIRECTORIES.map { "$it/*.png" }

        fun cut(source: File, crop: Crop, target: File) {
            val image = ImageIO.read(source)
            require(image.width == crop.sourceWidth && image.height == crop.sourceHeight) {
                "${source.name} is ${image.width} x ${image.height}, but the scene draws it ${crop.sourceWidth} x ${crop.sourceHeight}"
            }
            val cut = IIOImage(image.getSubimage(crop.left, crop.top, crop.width, crop.height), null, null)
            val writer = ImageIO.getImageWritersByFormatName("png").asSequence().firstOrNull() ?: error("no PNG writer")
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = BEST_COMPRESSION
            }
            try {
                target.outputStream().use { out ->
                    MemoryCacheImageOutputStream(out).use { stream ->
                        writer.output = stream
                        writer.write(null, cut, param)
                    }
                }
            } finally {
                writer.dispose()
            }
        }

        private const val BEST_COMPRESSION = 0f
    }
}
