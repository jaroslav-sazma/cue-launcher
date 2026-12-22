package app.cue.launcher.tv.notifications

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.coroutines.cancellation.CancellationException

// The posting apps' icons for as long as the panel stays open, so a row coming back into view shows
// its icon at once; a failed load is not kept. Touched from the composition's thread only.
internal class AppIcons {
    private val loaded = HashMap<Pair<String, Int>, ImageBitmap>()

    fun cached(packageName: String, sizePx: Int): ImageBitmap? = loaded[packageName to sizePx]

    suspend fun iconOf(packageName: String, sizePx: Int, load: suspend () -> ImageBitmap?): ImageBitmap? =
        cached(packageName, sizePx) ?: load()?.also { loaded[packageName to sizePx] = it }
}

// The posting app's icon, its adaptive layers drawn edge to edge as the dock draws them, for the
// row's own shape to clip. Another app's resources may throw anything while they load.
@Suppress("TooGenericExceptionCaught")
internal fun appIconOf(context: Context, notification: TvNotification, sizePx: Int): ImageBitmap? = try {
    val packageManager = context.packageManager
    val drawable = notification.appInfo?.let(packageManager::getApplicationIcon)
        ?: packageManager.getApplicationIcon(notification.packageName)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, sizePx, sizePx)
    if (drawable is AdaptiveIconDrawable) {
        drawable.background?.draw(canvas)
        drawable.foreground?.draw(canvas)
    } else {
        drawable.draw(canvas)
    }
    bitmap.asImageBitmap()
} catch (_: PackageManager.NameNotFoundException) {
    null
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: RuntimeException) {
    Log.w(TAG, "No icon for ${notification.packageName} (${failure.javaClass.simpleName})")
    null
}
