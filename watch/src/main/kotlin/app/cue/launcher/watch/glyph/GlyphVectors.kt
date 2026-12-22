package app.cue.launcher.watch.glyph

import android.content.Context
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathIterator
import android.graphics.Typeface
import android.os.Process
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.unit.Dp
import app.cue.launcher.designsystem.R
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.glyph.MDI_INDEX_ASSET
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// MDI glyphs as vectors, for the widget and the app alike: a widget cannot use a font at all (the
// host ignores fontFamily), so each glyph is traced once from the bundled font into path data,
// which the widget writes into its document as a RemoteImageVector and the app draws as an Icon.
// The size is the vector's own: a widget's icon takes it, a size modifier on it would be dropped.
object GlyphVectors {

    private val outlines = HashMap<String, Outline>()
    private val vectors = HashMap<VectorKey, ImageVector>()
    private val resolved = ConcurrentHashMap<Lookup, Resolved>()
    private var glyphs: GlyphIndex? = null
    private var typeface: Typeface? = null

    // The app's tracing goes on a thread of its own at background priority, from the start on: the
    // launch animation, drawn by the system UI meanwhile, keeps the watch's cores first.
    val tracing: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            }, "CueGlyphs").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    // What firstOf answered before, without waiting; Pending while it never has.
    fun cachedOf(names: List<String>, size: Dp): Glyph =
        resolved[Lookup(names, size, false)]?.let { Glyph.Ready(it.vector) } ?: Glyph.Pending

    // A lookup already answered, a missing glyph included, returns on the caller's thread; only a
    // trace goes to the tracing one.
    suspend fun traced(context: Context, names: List<String>, size: Dp): ImageVector? =
        answeredOr(cachedOf(names, size)) { withContext(tracing) { firstOf(context, names, size) } }

    internal suspend fun answeredOr(cached: Glyph, trace: suspend () -> ImageVector?): ImageVector? =
        if (cached is Glyph.Ready) cached.vector else trace()

    // The first of the names the font has, or null when it has none of them. The vector is built once
    // for each size and kept: a list item that scrolls back into view finds the same instance. Trap:
    // the place screen and the widget ask on their own threads while the tracing thread may hold the
    // lock, so a lookup already answered never waits for it.
    fun firstOf(
        context: Context,
        names: List<String>,
        size: Dp = Tokens.Watch.glyph,
        forHost: Boolean = false,
    ): ImageVector? {
        val lookup = Lookup(names, size, forHost)
        resolved[lookup]?.let { return it.vector }
        val vector = synchronized(this) {
            names.firstNotNullOfOrNull { outlineOf(context, it) }?.let { outline ->
                vectors.getOrPut(VectorKey(outline.name, size, forHost)) { vectorOf(outline, size, forHost) }
            }
        }
        resolved[lookup] = Resolved(vector)
        return vector
    }

    private fun outlineOf(context: Context, name: String): Outline? = outlines[name]
        ?: index(context).glyphOf(name)?.let { glyph -> trace(name, glyph, font(context)).also { outlines[name] = it } }

    private fun index(context: Context): GlyphIndex = glyphs ?: try {
        GlyphIndex(context.assets.open(MDI_INDEX_ASSET).use { it.readBytes() })
    } catch (failure: IOException) {
        Log.w(TAG, "The glyph index cannot be read: ${failure.javaClass.simpleName}")
        GlyphIndex(ByteArray(0))
    }.also { glyphs = it }

    private fun font(context: Context): Typeface =
        typeface ?: context.resources.getFont(R.font.mdi).also { typeface = it }

    // Trap: the widget host (renderer 1.6.1) draws nothing of a glyph's single path where it draws the
    // Cue: mark's five, and draws the glyph once its path follows three more times, transparent, in
    // the same vector (measured; a tiny or an empty path in their place does not do it). The app's
    // own player draws the glyph either way, so only the widget's vectors carry them.
    private fun vectorOf(outline: Outline, size: Dp, forHost: Boolean): ImageVector = ImageVector.Builder(
        name = outline.name,
        defaultWidth = size,
        defaultHeight = size,
        viewportWidth = VIEWPORT,
        viewportHeight = VIEWPORT,
    ).apply {
        addPath(pathData = outline.nodes, pathFillType = outline.fillType, fill = SolidColor(Color.Black))
        if (forHost) {
            repeat(HOST_COPIES) {
                addPath(outline.nodes, pathFillType = outline.fillType, fill = SolidColor(Color.Black), fillAlpha = 0f)
            }
        }
    }.build()

    private fun trace(name: String, glyph: String, font: Typeface): Outline {
        val paint = Paint().apply {
            typeface = font
            textSize = VIEWPORT
        }
        // The font's em square runs from its ascent to its descent; a baseline at the ascent puts
        // that square on the viewport, as the glyph sits in its own icon box.
        val path = Path()
        paint.getTextPath(glyph, 0, glyph.length, 0f, -paint.fontMetrics.ascent, path)
        val fillType = if (path.fillType == Path.FillType.EVEN_ODD) PathFillType.EvenOdd else PathFillType.NonZero
        return Outline(name, nodesOf(path), fillType)
    }

    // TrueType outlines hold only lines and quadratic curves; a conic, which Skia makes of nothing a
    // font holds, is drawn as the quadratic through the same control point. After a move, the
    // iterator hands each segment its start point first, then its control and end points.
    @Suppress("MagicNumber")
    private fun nodesOf(path: Path): List<PathNode> {
        val nodes = ArrayList<PathNode>()
        val p = FloatArray(POINTS)
        val iterator = path.pathIterator
        while (iterator.hasNext()) {
            when (iterator.next(p, 0)) {
                PathIterator.VERB_MOVE -> nodes += PathNode.MoveTo(p[0], p[1])
                PathIterator.VERB_LINE -> nodes += PathNode.LineTo(p[2], p[3])
                PathIterator.VERB_QUAD, PathIterator.VERB_CONIC -> nodes += PathNode.QuadTo(p[2], p[3], p[4], p[5])
                PathIterator.VERB_CUBIC -> nodes += PathNode.CurveTo(p[2], p[3], p[4], p[5], p[6], p[7])
                PathIterator.VERB_CLOSE -> nodes += PathNode.Close
                else -> Unit
            }
        }
        return nodes
    }

    sealed interface Glyph {
        data object Pending : Glyph

        data class Ready(val vector: ImageVector?) : Glyph
    }

    private class Outline(val name: String, val nodes: List<PathNode>, val fillType: PathFillType)

    private data class VectorKey(val name: String, val size: Dp, val forHost: Boolean)

    private data class Lookup(val names: List<String>, val size: Dp, val forHost: Boolean)

    private class Resolved(val vector: ImageVector?)

    private const val TAG = "CueWatchGlyph"
    private const val VIEWPORT = 24f
    private const val POINTS = 8
    private const val HOST_COPIES = 3
}
