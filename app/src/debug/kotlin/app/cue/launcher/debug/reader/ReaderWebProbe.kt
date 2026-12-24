package app.cue.launcher.debug.reader

import android.content.Context
import android.os.SystemClock
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import androidx.webkit.WebViewStartUpConfig
import androidx.webkit.WebViewStartUpResult
import androidx.webkit.WebViewStartupException
import app.cue.launcher.system.reader.ReaderWebViews
import java.util.concurrent.Executors

// The probe's WebView part, on the main thread. Each timing is meaningful only in a fresh process:
// kill the reader's process first (run-as … kill).
internal class ReaderWebProbe(private val context: Context, private val done: (String) -> Unit) {

    fun cold() {
        val started = SystemClock.elapsedRealtimeNanos()
        val view = ReaderWebViews.create(context) {}
        val made = millisSince(started)
        val report = "first WebView() in this process took $made ms; ${features()}; HTTP cache ${quota(view)}"
        ReaderWebViews.destroy(view)
        done(report)
    }

    fun warm() {
        ReaderWebViews.prepare()
        val started = SystemClock.elapsedRealtimeNanos()
        val config = WebViewStartUpConfig.Builder(Executors.newSingleThreadExecutor()).build()
        WebViewCompat.startUpWebView(
            context,
            config,
            object : WebViewOutcomeReceiver<WebViewStartUpResult, WebViewStartupException> {
                override fun onResult(result: WebViewStartUpResult) {
                    val startUp = millisSince(started)
                    val made = SystemClock.elapsedRealtimeNanos()
                    val view = ReaderWebViews.create(context) {}
                    val report = "startUpWebView took $startUp ms (${result.totalTimeInUiThreadMillis} ms on the " +
                        "main thread, longest task ${result.maxTimePerTaskInUiThreadMillis} ms), then WebView() " +
                        "took ${millisSince(made)} ms"
                    ReaderWebViews.destroy(view)
                    done(report)
                }

                override fun onError(error: WebViewStartupException) {
                    done("startUpWebView failed: $error")
                }
            },
        )
    }

    // The process's WebViews share one renderer, so ending the probe's own ends the open tab's.
    fun terminate() {
        ReaderWebViews.prepare()
        val view = WebView(context)
        view.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                view.destroy()
                return true
            }
        }
        val ended = view.webViewRenderProcess?.terminate() == true
        done("terminated the shared renderer: $ended")
    }

    fun cookies(urls: List<String>) {
        ReaderWebViews.prepare()
        val store = CookieManager.getInstance()
        // The hash tells a changed value apart without logging one.
        done(
            urls.joinToString("; ") { url ->
                val cookies = store.getCookie(url)
                "$url -> ${cookies?.split(';')?.size ?: 0} cookies #${cookies.hashCode().toUInt().toString(HEX)}"
            },
        )
    }

    private fun features(): String = listOf(
        WebViewFeature.SAVE_STATE,
        WebViewFeature.DELETE_BROWSING_DATA,
        WebViewFeature.HTTP_CACHE_MANAGER,
        WebViewFeature.MULTI_PROFILE,
        WebViewFeature.ALGORITHMIC_DARKENING,
    ).joinToString { "$it=${WebViewFeature.isFeatureSupported(it)}" }

    private fun quota(view: WebView): String {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.HTTP_CACHE_MANAGER)) return "unknown"
        return if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val cache = WebViewCompat.getProfile(view).httpCache
            "default ${cache.defaultQuotaBytes} B, quota now ${cache.quotaBytes} B"
        } else {
            "unknown"
        }
    }

    private fun millisSince(nanos: Long): Long = (SystemClock.elapsedRealtimeNanos() - nanos) / NANOS_PER_MILLI

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L

        const val HEX = 16
    }
}
