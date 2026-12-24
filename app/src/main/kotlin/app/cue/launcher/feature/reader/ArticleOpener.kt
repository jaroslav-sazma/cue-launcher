package app.cue.launcher.feature.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.customtabs.CustomTabsSession
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import app.cue.launcher.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun browsableIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)

// The return from the reader's own launch loads nothing, so the mark is taken back when it fails.
class OwnLaunch(private val opening: () -> Unit, private val failed: () -> Unit) {

    // Not only no activity or no permission: a link a website wrote can make startActivity throw
    // anything, a FileUriExposedException among it, and none of it is worth the process.
    @Suppress("TooGenericExceptionCaught")
    fun launch(block: () -> Unit): Boolean {
        opening()
        return try {
            block()
            true
        } catch (_: RuntimeException) {
            failed()
            false
        }
    }
}

// The browser's service is bound only while the screen is started; main thread only.
@Suppress("TooManyFunctions")
class ArticleOpener(private val activity: ReaderActivity, private val own: OwnLaunch) {

    private var connection: CustomTabsServiceConnection? = null

    private var session: CustomTabsSession? = null

    private var browser: String? = null

    private var opening = false

    fun start() {
        activity.lifecycleScope.launch {
            val found = withContext(Dispatchers.Default) { CustomTabsClient.getPackageName(activity, null) }
            browser = found
            if (found != null && connection == null && activity.lifecycle.currentState.isAtLeast(STARTED)) bind(found)
        }
    }

    fun stop() {
        connection?.let { activity.unbindService(it) }
        connection = null
        session = null
    }

    // A second tap before the first one's tab covers the list would open a second tab over it. Trap:
    // the list still takes taps after onPause, until the tab's window is up, so only the return to the
    // list, or a launch that failed, frees the next one.
    fun claim(): Boolean {
        if (opening) return false
        opening = true
        return true
    }

    fun resumed() {
        opening = false
    }

    fun open(url: String): Boolean {
        val uri = url.toUri()
        val tab = browser?.let { tabOf(it) }
        val opened = (tab != null && own.launch { tab.launchUrl(activity, uri) }) || openInBrowser(url)
        if (!opened) opening = false
        return opened
    }

    fun openInBrowser(url: String): Boolean = own.launch { activity.startActivity(browsableIntent(url.toUri())) }

    fun share(url: String, title: String) {
        val send = Intent(Intent.ACTION_SEND)
            .setType(TEXT_PLAIN)
            .putExtra(Intent.EXTRA_TEXT, url)
            .putExtra(Intent.EXTRA_TITLE, title)
        own.launch { activity.startActivity(Intent.createChooser(send, null)) }
    }

    fun copy(url: String, title: String) {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(title, url))
    }

    private fun bind(found: String) {
        val bound = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                client.warmup(0)
                session = client.newSession(null)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                session = null
            }
        }
        if (CustomTabsClient.bindCustomTabsService(activity, found, bound)) connection = bound
    }

    private fun tabOf(browser: String): CustomTabsIntent {
        val builder = session?.let { CustomTabsIntent.Builder(it) } ?: CustomTabsIntent.Builder()
        val tab = builder
            .setShowTitle(true)
            .setShareState(CustomTabsIntent.SHARE_STATE_ON)
            .setUrlBarHidingEnabled(true)
            .setDefaultColorSchemeParams(colorsOf(dynamicLightColorScheme(activity)))
            .setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, colorsOf(dynamicDarkColorScheme(activity)))
            .setStartAnimations(activity, R.anim.reader_tab_enter, R.anim.reader_list_exit)
            .setExitAnimations(activity, R.anim.reader_list_enter, R.anim.reader_tab_exit)
            .build()
        tab.intent.setPackage(browser)
        return tab
    }

    private fun colorsOf(scheme: ColorScheme) = CustomTabColorSchemeParams.Builder()
        .setToolbarColor(scheme.surfaceContainer.toArgb())
        .setNavigationBarColor(scheme.surfaceContainer.toArgb())
        .setNavigationBarDividerColor(scheme.outlineVariant.toArgb())
        .build()

    private companion object {

        const val TEXT_PLAIN = "text/plain"

        val STARTED = Lifecycle.State.STARTED
    }
}
