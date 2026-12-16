package app.cue.launcher.tv.apps

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import app.cue.launcher.tv.TvTokens
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// The receiver lives exactly as long as the flow is collected, which the home screen does through
// collectAsStateWithLifecycle: registered on start and read afresh then, so an app installed or
// removed while the screen was stopped is caught up by that first read.
@Inject
class TvAppsSource(private val context: Application) {

    private val packageManager = context.packageManager

    private val artwork = object : LruCache<ArtKey, Art>(ART_CACHE_BYTES) {
        override fun sizeOf(key: ArtKey, value: Art): Int = value.bitmap?.asAndroidBitmap()?.allocationByteCount ?: 1
    }

    private val labels = AppLabels<LabelKey>()

    fun apps(): Flow<List<TvApp>> = changes().map { query() }.distinctUntilChanged().flowOn(Dispatchers.IO)

    fun cachedArt(app: TvApp, kind: ArtKind): Art? = artwork.get(ArtKey(app, kind))

    suspend fun art(app: TvApp, kind: ArtKind, widthPx: Int, heightPx: Int): Art {
        val key = ArtKey(app, kind)
        artwork.get(key)?.let { return it }
        val art = withContext(Dispatchers.IO) { Art(render(app, kind, widthPx, heightPx)) }
        artwork.put(key, art)
        return art
    }

    private fun changes(): Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        context.registerReceiver(receiver, PACKAGE_CHANGES, Context.RECEIVER_NOT_EXPORTED)
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.buffer(Channel.CONFLATED)

    private fun query(): List<TvApp> {
        val ownPackage = context.packageName
        val locales = context.resources.configuration.locales
        val apps = labels.read(locales) { labelOf ->
            packageManager
                .queryIntentActivities(LEANBACK_APPS, PackageManager.ResolveInfoFlags.of(0))
                .map { it.activityInfo }
                .filter { it.packageName != ownPackage }
                .distinctBy { it.packageName }
                .mapNotNull { info ->
                    val updatedAt = updatedAtOf(info.packageName) ?: return@mapNotNull null
                    val label = labelOf(LabelKey(info.packageName, info.name, updatedAt)) {
                        info.loadLabel(packageManager).toString()
                    }
                    TvApp(info.packageName, info.name, label, updatedAt)
                }
        }
        return sortedTvApps(apps, locales[0])
    }

    // An app removed between the query and this call is simply left out; the removal's broadcast
    // reads the list again anyway.
    private fun updatedAtOf(packageName: String): Long? = try {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    // Another app's resources may throw anything while they load, an update in flight included.
    @Suppress("TooGenericExceptionCaught")
    private fun render(app: TvApp, kind: ArtKind, widthPx: Int, heightPx: Int): ImageBitmap? = try {
        val component = ComponentName(app.packageName, app.activityName)
        val drawable = when (kind) {
            ArtKind.Icon -> packageManager.getActivityIcon(component)
            ArtKind.Banner -> packageManager.getActivityBanner(component)
        }
        drawable?.let { draw(it, kind, widthPx, heightPx) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "No ${kind.name.lowercase()} for ${app.packageName} (${failure.javaClass.simpleName})")
        null
    }

    private fun draw(drawable: Drawable, kind: ArtKind, widthPx: Int, heightPx: Int): ImageBitmap {
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, widthPx, heightPx)
        if (drawable is AdaptiveIconDrawable) {
            // Its layers drawn without the system mask fill the square edge to edge; the tile's own
            // shape clips them, the way the phone launcher shapes its icons.
            drawable.background?.draw(canvas)
            drawable.foreground?.draw(canvas)
        } else {
            drawable.draw(canvas)
            // A legacy icon that draws its own shape on a transparent square (YouTube's TV icon does)
            // would leave the tile's glass around it; like the platform's legacy wrap it is scaled
            // onto a plate instead.
            if (kind == ArtKind.Icon && !bitmap.fillsSquare()) {
                bitmap.eraseColor(TvTokens.Apps.legacyPlate.toArgb())
                drawable.bounds = legacyBounds(drawable, widthPx, heightPx)
                drawable.draw(canvas)
            }
        }
        return bitmap.asImageBitmap()
    }

    private fun Bitmap.fillsSquare(): Boolean {
        val insetX = width / FILL_PROBE_DIVISOR
        val insetY = height / FILL_PROBE_DIVISOR
        val probes = listOf(
            width / 2 to insetY,
            width / 2 to height - 1 - insetY,
            insetX to height / 2,
            width - 1 - insetX to height / 2,
        )
        return probes.all { (x, y) -> Color.alpha(getPixel(x, y)) >= OPAQUE_ENOUGH }
    }

    private fun legacyBounds(drawable: Drawable, widthPx: Int, heightPx: Int): Rect {
        val scale = TvTokens.Apps.LEGACY_ICON_SCALE
        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: widthPx
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: heightPx
        val fit = minOf(widthPx * scale / intrinsicW, heightPx * scale / intrinsicH)
        val w = (intrinsicW * fit).roundToInt()
        val h = (intrinsicH * fit).roundToInt()
        val left = (widthPx - w) / 2
        val top = (heightPx - h) / 2
        return Rect(left, top, left + w, top + h)
    }

    data class Art(val bitmap: ImageBitmap?)

    private data class ArtKey(val app: TvApp, val kind: ArtKind)

    private data class LabelKey(val packageName: String, val activityName: String, val updatedAt: Long)

    private companion object {
        const val TAG = "CueTvApps"
        const val ART_CACHE_BYTES = 12 * 1024 * 1024

        // Probes sit this fraction of the side in from each edge, past the antialiased rim.
        const val FILL_PROBE_DIVISOR = 32
        const val OPAQUE_ENOUGH = 0xF0

        val LEANBACK_APPS: Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)

        // Without the package data scheme the filter matches nothing and no broadcast ever arrives.
        val PACKAGE_CHANGES = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
    }
}

enum class ArtKind { Icon, Banner }
