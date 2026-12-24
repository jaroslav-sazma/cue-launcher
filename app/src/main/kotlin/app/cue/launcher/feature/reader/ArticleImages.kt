package app.cue.launcher.feature.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.cue.launcher.designsystem.Tokens
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Scale
import kotlinx.coroutines.CancellationException

@Stable
class ArticleImages(val loader: ImageLoader, val starts: Int, val sizes: ImageSizes)

internal val LocalArticleImages = compositionLocalOf<ArticleImages?> { null }

// The thumbnail of an article that declares no big picture is measured once it shows, from the file
// the cache already holds, so the next load knows whether it fills a big card. Only while the screen is started, like
// every fetch it follows: one shown before the start, or cut short by a stop, waits for the next start
// (the latest PENDING of them), since its image does not report itself again.
class ImageSizes(
    private val sizeOf: (url: String) -> Pair<Int, Int>?,
    private val save: suspend (articleId: Long, url: String, width: Int, height: Int) -> Unit,
    private val screen: ScreenTasks,
) {

    private val lock = Any()

    private val asked = HashMap<Long, String>()

    private val pending = LinkedHashMap<Long, String>()

    init {
        screen.afterStart(::flush)
    }

    fun shown(articleId: Long, url: String) {
        synchronized(lock) {
            if (asked[articleId] == url) return
            asked[articleId] = url
        }
        measure(articleId, url)
    }

    private fun measure(articleId: Long, url: String) {
        val job = screen.onScreen {
            val size = sizeOf(url)
            if (size == null) forget(articleId, url) else save(articleId, url, size.first, size.second)
        }
        if (job == null) {
            hold(articleId, url)
        } else {
            job.invokeOnCompletion {
                when (it) {
                    null -> Unit
                    is CancellationException -> hold(articleId, url)
                    else -> forget(articleId, url)
                }
            }
        }
    }

    private fun flush() {
        val held = synchronized(lock) { pending.toList().also { pending.clear() } }
        held.forEach { (articleId, url) -> measure(articleId, url) }
    }

    private fun hold(articleId: Long, url: String) = synchronized(lock) {
        if (asked[articleId] != url) return@synchronized
        pending.remove(articleId)
        pending[articleId] = url
        if (pending.size > PENDING) {
            val (oldest, oldestUrl) = pending.entries.first().let { it.key to it.value }
            pending.remove(oldest)
            forgetLocked(oldest, oldestUrl)
        }
    }

    private fun forget(articleId: Long, url: String) = synchronized(lock) { forgetLocked(articleId, url) }

    private fun forgetLocked(articleId: Long, url: String) {
        if (asked[articleId] == url) asked.remove(articleId)
    }

    companion object {
        const val PENDING = 64
    }
}

@Composable
internal fun ArticleImage(
    url: String,
    images: ArticleImages,
    modifier: Modifier = Modifier,
    thumbnail: Boolean = true,
    onLoaded: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { Tokens.Reader.cardImage.roundToPx() }
    // The screen's stop cancels the fetches still on their way; those are asked again with the next
    // start, a real failure no more than once per start.
    var failure by remember(url) { mutableStateOf<Failure?>(null) }
    val attempt = failure?.let { if (it.start != images.starts) images.starts else it.attempt } ?: 0
    val request = remember(url, px, thumbnail, attempt) {
        ImageRequest.Builder(context).data(url).apply { if (thumbnail) size(px) }.scale(Scale.FILL).build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        imageLoader = images.loader,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onSuccess = onLoaded?.let { loaded -> { loaded() } },
        onError = { failure = Failure(images.starts, attempt) },
    )
}

private class Failure(val start: Int, val attempt: Int)
