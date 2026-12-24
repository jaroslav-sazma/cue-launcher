package app.cue.launcher.data.reader.web

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream

sealed interface Navigation {

    data object Allow : Navigation

    // http tried as https; the tab remembers the http address, so the same one is not tried twice in a
    // row.
    data class Upgrade(val url: String) : Navigation

    data class Instead(val url: String) : Navigation

    data class HandOff(val url: String) : Navigation

    data object Insecure : Navigation

    data object Block : Navigation
}

enum class WebScreen { PAGE, OFFLINE, FAILED, INSECURE, CRASHED }

// What a website tab lets through: a security boundary, not tuning.
@Suppress("TooManyFunctions")
object WebRules {

    // Comfortably under what one saved activity state may carry; WebViewCompat.saveState drops the
    // oldest history entries to fit.
    const val STATE_MAX_BYTES = 100 * 1024

    // A redirect to http, or the address just tried as https coming back, would go round forever.
    fun navigation(
        url: String,
        mainFrame: Boolean,
        gesture: Boolean,
        redirect: Boolean = false,
        upgraded: String? = null,
    ): Navigation {
        val scheme = schemeOf(url) ?: return Navigation.Block
        return when {
            scheme == HTTPS -> Navigation.Allow
            !mainFrame -> if (scheme == HTTP) Navigation.Allow else Navigation.Block
            scheme == HTTP && (redirect || url == upgraded) -> Navigation.Insecure
            scheme == HTTP -> asHttps(url)?.let(Navigation::Upgrade) ?: Navigation.Block
            scheme == INTENT -> intentNavigation(url, gesture)
            scheme in NEVER -> Navigation.Block
            gesture -> Navigation.HandOff(url)
            else -> Navigation.Block
        }
    }

    // shouldInterceptRequest answers before anything is sent, a form's POST included, which never
    // reaches shouldOverrideUrlLoading; the app's network security config allows cleartext for Home
    // Assistant, so WebView itself would send it. A subresource over http is mixed content, which
    // MIXED_CONTENT_NEVER_ALLOW blocks already.
    fun blocksRequest(url: String, mainFrame: Boolean): Boolean =
        if (mainFrame) !pageStarts(url) else schemeOf(url) == HTTP

    // The empty page is WebView's own and loads nothing; a website cannot navigate to it (about: is
    // blocked above).
    fun pageStarts(url: String): Boolean = isSecure(url) || url == BLANK

    fun isSecure(url: String): Boolean = schemeOf(url) == HTTPS

    // What may go to the system as a link: never the reader's files, code, another intent or a web
    // address, which the tab loads itself.
    fun handsOff(target: String?): Boolean {
        val scheme = target?.let(::schemeOf) ?: return false
        return scheme != INTENT && scheme != HTTP && scheme != HTTPS && scheme !in NEVER
    }

    // A main frame that is not https failed because it is not secure, whatever the error says.
    fun errorScreen(url: String, online: Boolean): WebScreen = when {
        schemeOf(url) != HTTPS -> WebScreen.INSECURE
        !online -> WebScreen.OFFLINE
        else -> WebScreen.FAILED
    }

    // Without WebViewCompat.saveState, or over the cap, the state stays in memory only, and after the
    // process died the tab loads its saved address.
    fun persistsState(supported: Boolean, bytes: Int): Boolean = supported && bytes in 1..STATE_MAX_BYTES

    // intent://host/path#Intent;scheme=…;S.browser_fallback_url=https%3A%2F%2F…;end
    fun fallbackOf(url: String): String? {
        val decoded = url.substringAfter("#Intent;", "").split(';')
            .firstOrNull { it.startsWith(FALLBACK) }
            ?.removePrefix(FALLBACK)
            ?.let(::percentDecoded)
            ?: return null
        return webAddress(decoded)
    }

    // Intent.parseUri's own reading of the data: the part before the last #Intent; with its scheme=
    // in front, or the whole address when there is no such part.
    fun intentTarget(url: String): String? {
        val hash = url.lastIndexOf('#')
        if (hash < 0 || !url.startsWith(INTENT_PART, hash)) return url
        val field = url.substring(hash + INTENT_PART.length).split(';')
            .firstOrNull { it.startsWith(SCHEME_FIELD) }
            ?.removePrefix(SCHEME_FIELD)
        val scheme = field?.let(::percentDecoded)
        val rest = url.substring(0, hash).substringAfter(':')
        return when {
            field == null -> rest
            scheme == null -> null
            else -> "$scheme:$rest"
        }
    }

    private fun intentNavigation(url: String, gesture: Boolean): Navigation {
        val target = intentTarget(url)
        val inner = target?.let(::schemeOf)
        val fallback = fallbackOf(url)
        return when {
            inner == HTTPS || inner == HTTP -> webAddress(target)?.let(Navigation::Instead) ?: Navigation.Block
            fallback != null -> Navigation.Instead(fallback)
            !handsOff(target) -> Navigation.Block
            gesture -> Navigation.HandOff(url)
            else -> Navigation.Block
        }
    }

    private fun webAddress(url: String): String? = when (schemeOf(url)) {
        HTTPS -> url.toHttpUrlOrNull()?.toString()
        HTTP -> asHttps(url)
        else -> null
    }

    private fun asHttps(url: String): String? =
        url.toHttpUrlOrNull()?.newBuilder()?.scheme(HTTPS)?.build()?.toString()

    private fun schemeOf(url: String): String? {
        val colon = url.indexOf(':')
        if (colon <= 0) return null
        val scheme = url.substring(0, colon)
        val valid = scheme.first().isLetter() && scheme.all { it.isLetterOrDigit() || it in "+-." }
        return scheme.lowercase().takeIf { valid }
    }

    // Uri.decode's rule, not URLDecoder's: a plus stays a plus.
    private fun percentDecoded(text: String): String? {
        val out = ByteArrayOutputStream()
        var index = 0
        while (index < text.length) {
            val char = text[index]
            if (char == '%') {
                val byte = text.substring(index + 1, (index + PERCENT_LENGTH).coerceAtMost(text.length))
                    .takeIf { it.length == 2 && it.all(Char::isLetterOrDigit) }?.toIntOrNull(HEX) ?: return null
                out.write(byte)
                index += PERCENT_LENGTH
            } else {
                out.write(char.toString().toByteArray(Charsets.UTF_8))
                index++
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private const val HTTPS = "https"

    private const val HTTP = "http"

    private const val INTENT = "intent"

    private const val INTENT_PART = "#Intent;"

    private const val SCHEME_FIELD = "scheme="

    private const val BLANK = "about:blank"

    private const val FALLBACK = "S.browser_fallback_url="

    private const val PERCENT_LENGTH = 3

    private const val HEX = 16

    // What is never handed to the system, a gesture or not: the reader's own files and providers, code,
    // and the browser's inner pages.
    private val NEVER = setOf(
        "javascript", "file", "content", "data", "blob", "about", "chrome", "chrome-extension", "chrome-native",
        "view-source", "filesystem", "ws", "wss",
    )
}
