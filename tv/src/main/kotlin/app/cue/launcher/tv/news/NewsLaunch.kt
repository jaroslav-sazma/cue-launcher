package app.cue.launcher.tv.news

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.cue.launcher.tv.apps.appLaunchIntent
import app.cue.launcher.tv.continuewatching.LaunchTarget
import app.cue.launcher.tv.continuewatching.startFirst

// OK on a news card (01-UX-CHOVANI.md §5.4): the service's web link, offered to the service's own
// app only, so it never lands in a browser stub; when that app does not take the link, the app itself
// opens. Returns the intent that started, or null when neither did, for the caller to say so.
internal fun Context.openNewsItem(item: NewsItem): Intent? = startFirst(
    targets = newsLaunchTargetsOf(item),
    deepLink = { uri -> serviceIntentOf(uri, item.servicePackage) },
    app = ::appLaunchIntent,
)

// The link as the service's TV app actually follows it. Netflix's TV build takes its web title page
// and its netflix:// scheme without navigating (verified on a TCL: both land on its home), but a
// watch link with Netflix's own `source` extra plays the title — the shape of its Watch Next cards.
// SkyShowtime's TV build listens only for its internal /deeplink payload, which the API's web link
// does not carry, so it stays with the app fallback.
internal fun serviceIntentOf(uri: String, servicePackage: String): Intent {
    val watch = netflixWatchLinkOf(uri, servicePackage)
    return Intent(Intent.ACTION_VIEW, Uri.parse(watch ?: uri))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(servicePackage)
        .apply { if (watch != null) putExtra(NETFLIX_SOURCE_EXTRA, NETFLIX_SOURCE) }
}

internal fun netflixWatchLinkOf(uri: String, servicePackage: String): String? =
    NETFLIX_TITLE.matchEntire(uri)?.takeIf { servicePackage == NETFLIX_PACKAGE }
        ?.let { "https://www.netflix.com/watch/${it.groupValues[1]}" }

// Only an https link is followed: the API is a third party, and nothing else it could send belongs
// here.
internal fun newsLaunchTargetsOf(item: NewsItem): List<LaunchTarget> = listOfNotNull(
    item.link?.takeIf { it.startsWith(WEB_SCHEME, ignoreCase = true) }?.let(LaunchTarget::DeepLink),
    LaunchTarget.App(item.servicePackage),
)

private const val WEB_SCHEME = "https://"

private const val NETFLIX_PACKAGE = "com.netflix.ninja"
private const val NETFLIX_SOURCE_EXTRA = "source"
private const val NETFLIX_SOURCE = "30"

// The API's Netflix links are title pages, with or without a locale segment or trailing noise.
private val NETFLIX_TITLE =
    Regex("""https://www\.netflix\.com/(?:[a-zA-Z-]+/)?title/(\d+)(?:[/?#].*)?""", RegexOption.IGNORE_CASE)
