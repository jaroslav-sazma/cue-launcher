package app.cue.launcher.feature.reader

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.os.Parcel
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Immutable
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.cue.launcher.data.reader.web.Navigation
import app.cue.launcher.data.reader.web.WebRules
import app.cue.launcher.data.reader.web.WebScreen
import app.cue.launcher.system.reader.ReaderProcessExit
import app.cue.launcher.system.reader.ReaderWebViews
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayInputStream
import java.net.URISyntaxException

@Immutable
data class WebTarget(val id: Long, val url: String)

@Immutable
data class WebUi(
    val tabId: Long? = null,
    val progress: Int = 0,
    val loading: Boolean = false,
    val canGoBack: Boolean = false,
    val screen: WebScreen = WebScreen.PAGE,
    val overPage: Boolean = false,
    val fullscreen: Boolean = false,
    val download: String? = null,
)

// Outlives an activity rebuilt for a new configuration.
internal object WebStateMemory {

    private var saved: Pair<WebTarget, Bundle>? = null

    fun put(target: WebTarget, state: Bundle) {
        saved = target to state
    }

    fun take(target: WebTarget): Bundle? = saved?.takeIf { it.first == target }?.second.also { saved = null }

    fun clear() {
        saved = null
    }
}

// Main thread only. A stop destroys the view, so nothing of a website runs while the reader is not on
// screen; a start makes a new one and restores the page.
@Suppress("TooManyFunctions")
class WebTabController(
    private val activity: ComponentActivity,
    private val own: OwnLaunch,
    private val online: () -> Boolean,
) {

    private val mutableUi = MutableStateFlow(WebUi())

    val ui: StateFlow<WebUi> = mutableUi.asStateFlow()

    private var target: WebTarget? = null

    private var started = false

    private var view: WebView? = null

    private var container: FrameLayout? = null

    private var restored: Pair<Long, Bundle>? = null

    // What the next onSaveInstanceState writes: only a state under the cap, and only with saveState
    // of androidx.webkit.
    private var persisted: Pair<Long, Bundle>? = null

    private var mainUrl: String? = null

    // The page the view holds. A redirect to http and a refused certificate leave it there, under the
    // reader's own screen and with no entry in the history, so Back only uncovers it.
    private var page: String? = null

    // The main frame's address on its way, which a certificate error names; the previous page's
    // address would not match it. shouldInterceptRequest sets it on WebView's own thread.
    @Volatile
    private var pending: String? = null

    private var upgraded: String? = null

    private var custom: Custom? = null

    var videoGround: Int = 0

    // A fresh open of the reader starts on Articles, with no saved page of an earlier one.
    fun restore(state: Bundle?) {
        if (state == null) {
            WebStateMemory.clear()
            return
        }
        val bundle = state.getBundle(KEY_STATE) ?: return
        restored = state.getLong(KEY_TAB) to bundle
    }

    fun start() {
        started = true
        open()
    }

    fun stop() {
        started = false
        exitFullscreen()
        view?.let(::save)
        drop(flush = ReaderWebViews.loaded)
    }

    fun saveInstanceState(out: Bundle) {
        persisted?.let { (tab, state) ->
            out.putLong(KEY_TAB, tab)
            out.putBundle(KEY_STATE, state)
        }
    }

    fun destroy() {
        exitFullscreen()
        drop()
    }

    // Null is Articles. Only the screen's stop and start keep a page.
    fun select(next: WebTarget?) {
        if (next == target) return
        val switched = target != null
        target = next
        if (switched) {
            WebStateMemory.clear()
            restored = null
            persisted = null
        }
        exitFullscreen()
        drop()
        mainUrl = null
        upgraded = null
        mutableUi.value = WebUi(tabId = next?.id)
        open()
    }

    fun forget(gone: WebTarget) {
        if (target != gone) return
        target = null
        WebStateMemory.clear()
        restored = null
        persisted = null
        exitFullscreen()
        drop()
    }

    fun container(frame: FrameLayout) {
        container = frame
        view?.let { attach(it, frame) }
    }

    fun release(frame: FrameLayout) {
        if (container !== frame) return
        frame.removeAllViews()
        container = null
    }

    fun home() {
        val tab = target ?: return
        show(WebScreen.PAGE)
        load(tab.url)
    }

    fun reload() {
        val shown = view
        if (mutableUi.value.screen != WebScreen.PAGE || shown == null) {
            retry()
        } else {
            pending = shown.url
            shown.reload()
        }
    }

    fun retry() {
        val url = mainUrl ?: target?.url ?: return
        show(WebScreen.PAGE)
        load(url)
    }

    fun goBack() {
        val covered = page.takeIf { mutableUi.value.overPage }
        show(WebScreen.PAGE)
        if (covered == null) {
            view?.goBack()
        } else {
            mainUrl = covered
            view?.stopLoading()
        }
    }

    fun leaveInsecure() {
        if (mutableUi.value.overPage || view?.canGoBack() == true) goBack() else home()
    }

    fun address(): String? = view?.url?.takeIf(WebRules::isSecure) ?: target?.url

    fun downloadTold() {
        mutableUi.update { it.copy(download = null) }
    }

    fun exitFullscreen() {
        val shown = custom ?: return
        custom = null
        (activity.window.decorView as ViewGroup).removeView(shown.frame)
        insets().show(WindowInsetsCompat.Type.systemBars())
        shown.callback.onCustomViewHidden()
        mutableUi.update { it.copy(fullscreen = false) }
    }

    private fun load(url: String) {
        upgraded = null
        pending = url
        view?.loadUrl(url) ?: open(load = url)
    }

    private fun open(load: String? = null) {
        val tab = target ?: return
        if (!started || view != null || ReaderWebViews.isDropped(tab.id)) return
        val web = ReaderWebViews.create(activity, tab.id) { gone() }
        configure(web)
        view = web
        container?.let { attach(web, it) }
        val state = if (load == null) {
            WebStateMemory.take(tab) ?: restored?.takeIf { it.first == tab.id }?.second
        } else {
            null
        }
        restored = null
        val back = state?.let(web::restoreState)
        if (back == null) {
            pending = load ?: tab.url
            web.loadUrl(load ?: tab.url)
        } else {
            pending = back.currentItem?.url
        }
        // The new view loads what it was made for, whatever screen of the reader covered the old one.
        show(WebScreen.PAGE)
        mutableUi.update { it.copy(tabId = tab.id, canGoBack = web.canGoBack(), loading = true, progress = 0) }
    }

    private fun save(web: WebView) {
        val tab = target ?: return
        if (activity.isFinishing) {
            WebStateMemory.clear()
            persisted = null
            return
        }
        val state = Bundle()
        val compat = if (WebViewFeature.isFeatureSupported(WebViewFeature.SAVE_STATE)) {
            WebViewCompat.saveState(web, state, WebRules.STATE_MAX_BYTES - STATE_MARGIN, false)
            true
        } else {
            web.saveState(state)
            false
        }
        WebStateMemory.put(tab, state)
        persisted = (tab.id to state).takeIf { WebRules.persistsState(compat, sizeOf(state)) }
    }

    // Trap: Chromium commits cookies in batches and the process may end 8 s after a stop, so a login on
    // a tab left for Articles before the stop would be lost without the flush.
    private fun drop(flush: Boolean = false) {
        val web = view
        page = null
        if (web != null) {
            view = null
            ReaderWebViews.destroy(web)
        }
        if (web != null || flush) flushCookies()
    }

    // A flush blocks its thread on Chromium's cookie store, so it runs off the main thread and holds
    // the process's exit off until it is done.
    private fun flushCookies() {
        val release = ReaderProcessExit.hold()
        Dispatchers.IO.asExecutor().execute {
            try {
                CookieManager.getInstance().flush()
            } finally {
                release()
            }
        }
    }

    // Switching the reader off, or a restore that dropped the tab, destroyed the view from outside.
    private fun gone() {
        exitFullscreen()
        view = null
        page = null
    }

    private fun attach(web: WebView, frame: FrameLayout) {
        (web.parent as? ViewGroup)?.takeIf { it !== frame }?.removeView(web)
        if (web.parent == null) frame.addView(web, matchParent())
    }

    private fun show(screen: WebScreen) {
        val shown = screen == WebScreen.PAGE
        mutableUi.update {
            it.copy(screen = screen, overPage = !shown && page != null, loading = shown && it.loading)
        }
    }

    // No JavaScript bridge exposes the app.
    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(web: WebView) {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, false)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, false)
        }
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener { url, _, _, _, _ ->
            if (WebRules.isSecure(url)) mutableUi.update { it.copy(download = url) }
        }
    }

    // Only the data and the package of a page's intent: address, never its component, selector, flags
    // or extras; the data is judged again as Android read it.
    private fun handOff(url: String) {
        val data = if (url.startsWith(INTENT_SCHEME, ignoreCase = true)) {
            try {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).let { it.data to it.`package` }
            } catch (_: URISyntaxException) {
                null
            }
        } else {
            url.toUri() to null
        }
        val uri = data?.first?.takeIf { WebRules.handsOff(it.toString()) } ?: return
        val intent = browsableIntent(uri)
        data.second?.let(intent::setPackage)
        own.launch { activity.startActivity(intent) }
    }

    private fun insets(): WindowInsetsControllerCompat =
        WindowCompat.getInsetsController(activity.window, activity.window.decorView)

    private fun enterFullscreen(content: View, callback: WebChromeClient.CustomViewCallback) {
        if (custom != null) {
            callback.onCustomViewHidden()
            return
        }
        val frame = FrameLayout(activity).apply {
            setBackgroundColor(videoGround)
            addView(content, matchParent())
        }
        (activity.window.decorView as ViewGroup).addView(frame, matchParent())
        insets().apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        custom = Custom(frame, callback)
        mutableUi.update { it.copy(fullscreen = true) }
    }

    private inner class Client : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            val main = request.isForMainFrame
            val next = WebRules.navigation(url, main, request.hasGesture(), request.isRedirect, upgraded)
            return when (next) {
                Navigation.Allow -> {
                    if (main) {
                        pending = url
                        if (request.hasGesture()) upgraded = null
                    }
                    false
                }
                is Navigation.Upgrade -> {
                    upgraded = url
                    pending = next.url
                    view.loadUrl(next.url)
                    true
                }
                is Navigation.Instead -> {
                    pending = next.url
                    view.loadUrl(next.url)
                    true
                }
                is Navigation.HandOff -> {
                    handOff(next.url)
                    true
                }
                Navigation.Insecure -> {
                    show(WebScreen.INSECURE)
                    true
                }
                Navigation.Block -> true
            }
        }

        // Called on WebView's own thread, before anything is sent: an empty answer sends nothing.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            val main = request.isForMainFrame
            if (!WebRules.blocksRequest(url, main)) {
                if (main) pending = url
                return null
            }
            if (main) {
                activity.mainExecutor.execute { if (view === this@WebTabController.view) show(WebScreen.INSECURE) }
            }
            return WebResourceResponse(EMPTY_TYPE, null, ByteArrayInputStream(ByteArray(0)))
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            page = url.takeIf(WebRules::isSecure)
            if (!WebRules.pageStarts(url)) {
                view.stopLoading()
                show(WebScreen.INSECURE)
                return
            }
            if (WebRules.isSecure(url)) mainUrl = url
            mutableUi.update { it.copy(screen = WebScreen.PAGE, overPage = false, loading = true) }
        }

        override fun onPageFinished(view: WebView, url: String) {
            mutableUi.update { it.copy(loading = false, canGoBack = view.canGoBack()) }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            mutableUi.update { it.copy(canGoBack = view.canGoBack()) }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            page = null
            show(WebRules.errorScreen(request.url.toString(), online()))
        }

        // Nothing else follows a cancelled certificate: without the reader's screen the page stays blank.
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url == pending) {
                mainUrl = error.url
                show(WebScreen.FAILED)
            }
        }

        // Without true the renderer's death takes the reader's process with it.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === this@WebTabController.view) {
                exitFullscreen()
                drop()
                show(WebScreen.CRASHED)
                mutableUi.update { it.copy(canGoBack = false) }
            } else {
                ReaderWebViews.destroy(view)
            }
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            mutableUi.update { it.copy(progress = newProgress, loading = newProgress < FULL) }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean = false

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            enterFullscreen(view, callback)
        }

        override fun onHideCustomView() {
            exitFullscreen()
        }
    }

    private class Custom(val frame: FrameLayout, val callback: WebChromeClient.CustomViewCallback)

    private companion object {

        const val KEY_TAB = "reader.web.tab"

        const val KEY_STATE = "reader.web.state"

        // What the activity's own state and the bundle's frame take beside the page's.
        const val STATE_MARGIN = 4 * 1024

        const val FULL = 100

        const val INTENT_SCHEME = "intent:"

        const val EMPTY_TYPE = "text/plain"

        fun matchParent() =
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        fun sizeOf(state: Bundle): Int {
            val parcel = Parcel.obtain()
            return try {
                parcel.writeBundle(state)
                parcel.dataSize()
            } finally {
                parcel.recycle()
            }
        }
    }
}
