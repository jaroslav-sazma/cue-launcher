package app.cue.launcher.designsystem.glyph

import android.content.res.AssetManager
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import app.cue.launcher.designsystem.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

val MdiFontFamily: FontFamily = FontFamily(Font(R.font.mdi))

val LocalMdiGlyphs: ProvidableCompositionLocal<MdiGlyphs> = compositionLocalOf { MdiGlyphs.EMPTY }

@Composable
fun rememberMdiGlyphs(): MdiGlyphs {
    val assets = LocalContext.current.assets
    val glyphs by produceState(processGlyphs.loaded ?: MdiGlyphs.EMPTY, assets) { value = loadMdiGlyphs(assets) }
    return glyphs
}

// Read once per process, as the asset belongs to the APK: an activity may start the read before
// its first composition asks, which then begins with the index already read.
suspend fun loadMdiGlyphs(assets: AssetManager): MdiGlyphs = processGlyphs.get { readMdiGlyphs(assets) }

private fun readMdiGlyphs(assets: AssetManager): MdiGlyphs? = try {
    assets.open(MDI_INDEX_ASSET).bufferedReader().useLines(::parseMdiGlyphs)
} catch (failure: IOException) {
    Log.w(TAG, "The glyph index $MDI_INDEX_ASSET cannot be read", failure)
    null
}

// Callers at once wait for the one read; a failed read is not kept, so the next call tries again.
// The result is kept on the reading thread, so a caller cancelled meanwhile does not waste it.
internal class GlyphIndexMemo {
    private val lock = Mutex()

    @Volatile
    var loaded: MdiGlyphs? = null
        private set

    suspend fun get(read: () -> MdiGlyphs?): MdiGlyphs = loaded ?: lock.withLock {
        loaded ?: withContext(Dispatchers.IO) { read()?.also { loaded = it } }
    } ?: MdiGlyphs.EMPTY
}

private val processGlyphs = GlyphIndexMemo()

const val MDI_INDEX_ASSET = "mdi_glyphs.txt"

private const val TAG = "MdiGlyphs"
