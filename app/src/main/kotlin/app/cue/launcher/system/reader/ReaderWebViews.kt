package app.cue.launcher.system.reader

import android.content.Context
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.annotation.MainThread
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.cue.launcher.data.reader.ReaderFiles

// Every WebView of the reader's process goes through here, on the main thread.
@Suppress("TooManyFunctions")
object ReaderWebViews {

    // Applied only when WebView's own quota is larger.
    const val HTTP_CACHE_BYTES = 32L * 1024 * 1024

    // Chromium has been started in this process, or is about to be.
    @Volatile
    var loaded = false
        private set

    private var cacheCapped = false

    private class Owner(val tabId: Long?, val onGone: () -> Unit)

    private val live = LinkedHashMap<WebView, Owner>()

    private val dropped = HashSet<Long>()

    // Trap: WebView allows one process per data directory, and the suffix has to be set before
    // anything in the process starts Chromium, a feature check or the cookie store among it.
    @MainThread
    fun prepare() {
        if (loaded) return
        WebView.setDataDirectorySuffix(ReaderFiles.WEBVIEW_SUFFIX)
        loaded = true
    }

    // The owner is told when the view is destroyed from outside, as switching the reader off, or a
    // restore that drops its tab, does.
    @MainThread
    fun create(context: Context, tabId: Long? = null, onGone: () -> Unit): WebView {
        prepare()
        val view = WebView(context)
        capHttpCache(view)
        live[view] = Owner(tabId, onGone)
        return view
    }

    @MainThread
    fun destroy(view: WebView) {
        live.remove(view)
        (view.parent as? ViewGroup)?.removeView(view)
        view.stopLoading()
        view.destroy()
    }

    @MainThread
    fun destroyAll() = destroyWhere { true }

    // A screen may still hold a dropped tab until Room tells it, and a start in between would open
    // the website again after its data was cleared; tab ids are never reused.
    @MainThread
    fun destroyTabs(ids: Set<Long>) {
        dropped += ids
        destroyWhere { it.tabId in ids }
    }

    @MainThread
    fun isDropped(tabId: Long): Boolean = tabId in dropped

    private fun destroyWhere(test: (Owner) -> Boolean) {
        live.filterValues(test).forEach { (view, owner) ->
            owner.onGone()
            destroy(view)
        }
    }

    fun hasData(context: Context): Boolean = ReaderFiles.webViewData(context).exists()

    // Only what WebView keeps per site; without the feature nothing is cleared, and the site's data
    // stays until Clear website data.
    @MainThread
    fun deletesSites(context: Context): Boolean {
        if (!hasData(context)) return true
        prepare()
        return WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)
    }

    // done runs once, when the deletion has finished or there was nothing to delete.
    @MainThread
    fun clearSite(context: Context, url: String, done: () -> Unit = {}) {
        if (!hasData(context)) return done()
        prepare()
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) return done()
        try {
            WebStorageCompat.deleteBrowsingDataForSite(WebStorage.getInstance(), url) { done() }
        } catch (e: IllegalArgumentException) {
            PlatformReaderLog.warn("No site to clear for a tab's address", e)
            done()
        }
    }

    @MainThread
    fun clearAll(context: Context, done: () -> Unit) {
        if (!hasData(context)) {
            done()
            return
        }
        prepare()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
            WebStorageCompat.deleteBrowsingData(WebStorage.getInstance(), done)
        } else {
            WebStorage.getInstance().deleteAllData()
            clearHttpCache(context)
            CookieManager.getInstance().removeAllCookies { done() }
        }
    }

    // The HTTP cache alone, which only a WebView can clear; the logins and the sites' storage stay.
    @MainThread
    fun clearHttpCache(context: Context) {
        if (!hasData(context)) return
        prepare()
        val view = WebView(context)
        view.clearCache(true)
        view.destroy()
    }

    private fun capHttpCache(view: WebView) {
        if (cacheCapped) return
        cacheCapped = true
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.HTTP_CACHE_MANAGER)) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            val cache = WebViewCompat.getProfile(view).httpCache
            if (cache.defaultQuotaBytes > HTTP_CACHE_BYTES) cache.quotaBytes = HTTP_CACHE_BYTES
        }
    }
}
