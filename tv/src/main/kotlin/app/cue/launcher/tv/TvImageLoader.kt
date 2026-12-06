package app.cue.launcher.tv

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okhttp3.OkHttp
import okhttp3.OkHttpClient

// The manifest removes OkHttp's startup initializer, so the context its platform needs arrives here,
// with the first client, which Coil builds only for the first image it has to fetch.
internal fun tvImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(
            OkHttpNetworkFetcherFactory(
                callFactory = {
                    OkHttp.initialize(context)
                    OkHttpClient()
                },
            ),
        )
    }
    .diskCache {
        DiskCache.Builder()
            .directory(context.cacheDir.resolve(IMAGE_CACHE_DIR))
            .maxSizeBytes(TvTokens.Behavior.POSTER_CACHE_MB * BYTES_PER_MB)
            .build()
    }
    .build()

private const val IMAGE_CACHE_DIR = "artwork"
private const val BYTES_PER_MB = 1024L * 1024L
