package app.cue.launcher.system

import android.content.Intent
import android.net.Uri
import android.util.Log
import java.net.URISyntaxException

// Parsing a serialized Intent means starting a target a string the user pasted decided, so what the
// intent can reach past the app it names is taken away first: permission grants, a selector, and a
// target inside the launcher. The action and the extras are left alone — they are the point of a
// deep link, and they reach no further than any other app could reach the same component.
fun deepLinkIntent(uri: String, ownPackage: String): Intent? {
    val parsed = parsedDeepLink(uri) ?: return null
    val allowed = deepLinkRefusal(parsed, ownPackage) == null
    if (!allowed) Log.w(DEEP_LINK_TAG, "The link points back into the launcher, at a file or at an unclear host")
    return parsed.takeIf { allowed }?.apply {
        // A selector replaces the whole target after the checks above, so it never survives.
        selector = null
        flags = sanitizedDeepLinkFlags(flags)
    }
}

enum class LinkRefusal(val unclearAddress: Boolean = false) {
    FILE,
    UNCLEAR_SCHEME(unclearAddress = true),
    UNCLEAR_WEB(unclearAddress = true),
    LAUNCHER,
}

data class DeepLinkTarget(
    val component: String?,
    val packageName: String?,
    val action: String?,
    val dataScheme: String?,
    val dataHost: String?,
    val fallbackHost: String?,
    val refusal: LinkRefusal?,
    val mimeType: String? = null,
    val extras: Map<String, String> = emptyMap(),
)

// What deepLinkIntent would start, read through the same parser and the same checks, for showing
// a link before it is trusted. Starts nothing. Refused data shows no host: the host Uri reads there
// is exactly the one a browser may read differently.
fun deepLinkTargetOf(uri: String, ownPackage: String): DeepLinkTarget? {
    val parsed = parsedDeepLink(uri) ?: return null
    val fallback = deepLinkFallbackUrl(parsed)
    return DeepLinkTarget(
        component = parsed.component?.flattenToShortString(),
        packageName = parsed.`package`,
        action = parsed.action,
        dataScheme = parsed.data?.scheme,
        dataHost = parsed.data?.host?.takeIf { linkDataAllowed(parsed.dataString.orEmpty()) },
        fallbackHost = fallback?.let { url -> Uri.parse(url).host ?: url },
        refusal = deepLinkRefusal(parsed, ownPackage),
        mimeType = parsed.type,
        extras = extrasOf(parsed, shownAsFallback = fallback != null),
    )
}

// parseUri only ever puts strings and primitives into the extras, so reading them back unparcels
// nothing a link could have planted.
@Suppress("DEPRECATION")
private fun extrasOf(parsed: Intent, shownAsFallback: Boolean): Map<String, String> {
    val extras = parsed.extras ?: return emptyMap()
    return extras.keySet()
        .filterNot { shownAsFallback && it == BROWSER_FALLBACK_URL }
        .sorted()
        .associateWith { key -> extras.get(key).toString() }
}

private fun deepLinkRefusal(parsed: Intent, ownPackage: String): LinkRefusal? = deepLinkTargetRefusal(
    packageName = parsed.`package`,
    componentPackage = parsed.component?.packageName,
    data = parsed.dataString,
    ownPackage = ownPackage,
)

// parseUri promises URISyntaxException, but a typed extra it cannot parse — `i.count=abc` — comes
// out of Integer.parseInt as a NumberFormatException that the parser never wraps. Catching only the
// documented one turns a mistyped link into a crashed launcher. The link is trimmed here as the
// executor's route trims it: parseUri reads " intent:…" as a plain view link, so a padded link would
// otherwise preview as harmless and run as a serialized intent.
private fun parsedDeepLink(uri: String): Intent? = try {
    Intent.parseUri(uri.trim(), Intent.URI_INTENT_SCHEME or Intent.URI_ANDROID_APP_SCHEME)
} catch (malformed: URISyntaxException) {
    // Only the class: both messages quote the link back, and a link can carry anything.
    Log.w(DEEP_LINK_TAG, "The link is not a serialized intent: ${malformed.javaClass.simpleName}")
    null
} catch (unparsable: IllegalArgumentException) {
    Log.w(DEEP_LINK_TAG, "The link carries a value the intent parser refuses: ${unparsable.javaClass.simpleName}")
    null
}

// The convention of the intent: scheme: a link may name a web address to fall back on when the app
// it targets is not installed. One webLinkAccepted refuses is no fallback at all, here and in the
// preview alike.
fun deepLinkFallbackUrl(intent: Intent): String? =
    intent.getStringExtra(BROWSER_FALLBACK_URL)?.takeIf(::webLinkAccepted)

internal fun deepLinkTargetAllowed(
    packageName: String?,
    componentPackage: String?,
    data: String?,
    ownPackage: String,
): Boolean = deepLinkTargetRefusal(packageName, componentPackage, data, ownPackage) == null

// The data is judged first, so the preview can tell a link whose address it cannot vouch for even
// when it also points back into the launcher.
private fun deepLinkTargetRefusal(
    packageName: String?,
    componentPackage: String?,
    data: String?,
    ownPackage: String,
): LinkRefusal? = data?.let(::linkDataRefusal) ?: LinkRefusal.LAUNCHER.takeIf {
    packageName == ownPackage || componentPackage == ownPackage
}

internal fun sanitizedDeepLinkFlags(flags: Int): Int = flags and DENIED_FLAGS.inv()

// Granting a URI permission would hand the target app access to data the launcher can read and the
// app cannot; no deep link has a reason to ask for that.
private const val DENIED_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or
    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

private const val BROWSER_FALLBACK_URL = "browser_fallback_url"

private const val DEEP_LINK_TAG = "DeepLinkIntent"
