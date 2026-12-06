package app.cue.launcher.tv.continuewatching

import android.content.Context
import android.content.Intent
import app.cue.launcher.tv.apps.appLaunchIntent
import java.net.URISyntaxException
import kotlin.coroutines.cancellation.CancellationException

// The intent that started, or null when nothing could be, for the caller to say so.
internal fun Context.openContinueItem(item: ContinueItem): Intent? = startFirst(
    targets = launchTargetsOf(item),
    deepLink = { uri -> Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).confinedFor(packageName) },
    app = ::appLaunchIntent,
)

// Each target's intent is started in a task of its own; the one that started is returned.
internal fun Context.startFirst(
    targets: List<LaunchTarget>,
    deepLink: (String) -> Intent?,
    app: (String) -> Intent?,
): Intent? {
    var started: Intent? = null
    openFirst(targets, deepLink, app) { intent ->
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        started = intent
    }
    return started
}

// Another app wrote the row, so parsing and starting its link may throw anything: parseUri lets a
// malformed extra ("i.x=zz") out as a NumberFormatException, startActivity a file:// link as a
// FileUriExposedException. None of it may reach the home screen.
@Suppress("TooGenericExceptionCaught")
internal fun <I : Any> openFirst(
    targets: List<LaunchTarget>,
    deepLink: (String) -> I?,
    app: (String) -> I?,
    start: (I) -> Unit,
): Boolean = launchFirst(targets) { target ->
    val intent = try {
        when (target) {
            is LaunchTarget.DeepLink -> deepLink(target.intentUri)
            is LaunchTarget.App -> app(target.packageName)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: URISyntaxException) {
        null
    } catch (_: RuntimeException) {
        null
    }
    intent != null && try {
        start(intent)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        false
    }
}

// It may open an activity and nothing more: no selector to swap the target after resolution, no URI
// grants on this app's behalf, and nothing inside this app.
private fun Intent.confinedFor(ownPackage: String): Intent? = apply {
    selector = null
    flags = flags and URI_GRANT_FLAGS.inv()
}.takeUnless { it.`package` == ownPackage || it.component?.packageName == ownPackage }

private const val URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or
    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
