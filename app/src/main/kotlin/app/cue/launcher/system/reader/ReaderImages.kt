package app.cue.launcher.system.reader

import android.app.Application
import android.graphics.BitmapFactory
import app.cue.launcher.data.reader.ReaderFiles
import app.cue.launcher.data.reader.load.ImageEviction
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import java.io.File

// The articles' images, through the reader's own client: its guard, its redirects and its pool, and a
// dispatcher of its own that the screen's stop cancels like the feeds'. Built with the first image.
class ReaderImages(private val application: Application, private val http: ReaderHttp) : ImageEviction {

    private val directory = File(application.cacheDir, ReaderFiles.IMAGE_CACHE)

    @Volatile
    private var built: ImageLoader? = null

    val loader: ImageLoader
        get() = built ?: synchronized(this) { built ?: build().also { built = it } }

    override fun evict(urls: List<String>) {
        if (urls.isEmpty() || (built == null && !directory.exists())) return
        val cache = loader.diskCache ?: return
        urls.forEach { cache.remove(it) }
    }

    // From the cached file's header alone, no pixel decoded; null while the cache holds no file for it.
    fun sizeOf(url: String): Pair<Int, Int>? {
        val snapshot = loader.diskCache?.openSnapshot(url) ?: return null
        return snapshot.use {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(it.data.toFile().path, bounds)
            bounds.outWidth.coerceAtLeast(0) to bounds.outHeight.coerceAtLeast(0)
        }
    }

    // Switching the reader off. Without a loader in this process nothing holds the directory open, so
    // it goes whole; an open cache is emptied through its own journal instead.
    fun clear() {
        val current = synchronized(this) { built }
        if (current == null) {
            directory.deleteRecursively()
        } else {
            current.memoryCache?.clear()
            current.diskCache?.clear()
        }
    }

    private fun build(): ImageLoader = ImageLoader.Builder(application)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { http.imageClient })) }
        .diskCache {
            DiskCache.Builder()
                .directory(directory)
                .maxSizeBytes(DISK_BYTES)
                .build()
        }
        .memoryCache { MemoryCache.Builder().maxSizeBytes(MEMORY_BYTES).build() }
        .build()

    private companion object {

        const val DISK_BYTES = 24L * 1024 * 1024

        const val MEMORY_BYTES = 12L * 1024 * 1024
    }
}
