package app.cue.launcher.system.reader

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.util.Xml
import app.cue.launcher.BuildConfig
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.feed.XmlParsers
import app.cue.launcher.data.reader.icons.IconDecoder
import app.cue.launcher.data.reader.load.NetworkCheck
import app.cue.launcher.data.reader.net.ReaderBodyLimit
import app.cue.launcher.data.reader.net.ScreenBoundClient
import app.cue.launcher.data.reader.net.readerHttpClient
import app.cue.launcher.data.reader.opml.XmlSerializers
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

class ReaderHttp(private val application: Application) {

    // Switching it builds neither client: before their first call there is nothing to switch.
    val screen = ScreenBoundClient()

    // The manifest removes OkHttp's startup initializer, and androidx.startup does not run in this
    // process anyway; without the context OkHttp has no public suffix list either.
    val client: OkHttpClient by lazy {
        OkHttp.initialize(application)
        readerHttpClient("Cue/${BuildConfig.VERSION_NAME}").also(screen::watch)
    }

    // The same pool, guard, redirects and Dns, with a dispatcher of its own: images do not queue
    // behind the feeds of a load, nor the feeds behind a screenful of images.
    val imageClient: OkHttpClient by lazy {
        client.newBuilder()
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = MAX_IMAGE_REQUESTS
                    maxRequestsPerHost = MAX_IMAGE_REQUESTS_PER_HOST
                },
            )
            .addInterceptor(ReaderBodyLimit(ReaderBodyLimit.IMAGE_BYTES))
            .build()
            .also(screen::watch)
    }

    fun registrableDomain(url: HttpUrl): String? {
        OkHttp.initialize(application)
        return url.topPrivateDomain()
    }

    private companion object {

        const val MAX_IMAGE_REQUESTS = 6

        const val MAX_IMAGE_REQUESTS_PER_HOST = 4
    }
}

// Asked once, as a load is about to start, rather than followed with a registered callback: a load
// is the only moment the answer matters.
class PlatformNetwork(private val application: Application) : NetworkCheck {

    override fun online(): Boolean {
        val connectivity = application.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}

object PlatformReaderLog : ReaderLog {

    const val TAG = "CueReader"

    override fun warn(message: String, error: Throwable) {
        Log.w(TAG, message, error)
    }
}

object PlatformXml {

    val parsers = XmlParsers { Xml.newPullParser() }

    val serializers = XmlSerializers { Xml.newSerializer() }
}

// .ico with BMP or PNG inside, PNG, JPEG, WebP and GIF; ImageDecoder takes the largest image of an
// .ico whatever its order. Software bitmaps, since the result is only encoded again.
class PlatformIconDecoder(private val sizePx: Int) : IconDecoder {

    override fun toPng(bytes: ByteArray): ByteArray? = try {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > sizePx) {
                val scale = sizePx.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)
            bitmap.recycle()
            out.toByteArray()
        }
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private companion object {
        const val PNG_QUALITY = 100
    }
}
