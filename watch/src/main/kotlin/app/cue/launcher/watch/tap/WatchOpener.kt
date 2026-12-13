package app.cue.launcher.watch.tap

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.net.toUri
import app.cue.launcher.wearcontract.WatchOpenHint

// An app or a link opens on the watch when something here takes it — Maps on the watch walks a
// geo: or google.navigation: link — and otherwise on the phone's screen. An app is looked up among
// the watch's launchable apps (<queries>); a link is simply started, BROWSABLE as a link from a web
// page would be, as package visibility hides nothing from startActivity, and a link no app here
// takes fails right there. A remembered place tries walking directions first, then the plain map.
object WatchOpener {

    // One way to start a link: with BROWSABLE, or for a remembered place also without it.
    internal data class Link(val uri: String, val browsable: Boolean)

    fun open(context: Context, hint: WatchOpenHint?): Boolean {
        val intents = hint?.let { intentsOf(context, it) }.orEmpty()
        return intents.any { intent ->
            launched(log = { Log.i(TAG, it) }) {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    // Whether a remembered place would open here without the phone: the two map links are visible to
    // the lookup (<queries>), which resolves them as startActivity would, CATEGORY_DEFAULT included.
    fun opensPlaceHere(context: Context, hint: WatchOpenHint): Boolean {
        if (hint.walkUri == null) return false
        val defaultOnly = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
        val packages = context.packageManager
        return linksToTry(hint).any { packages.queryIntentActivities(intentOf(it), defaultOnly).isNotEmpty() }
    }

    // False when nothing here takes it, or the watch refuses to start it: the tap then goes to the
    // phone instead.
    internal inline fun launched(log: (String) -> Unit, start: () -> Unit): Boolean = try {
        start()
        true
    } catch (missing: ActivityNotFoundException) {
        log("Nothing on the watch opens it (${missing.javaClass.simpleName})")
        false
    } catch (denied: SecurityException) {
        log("The watch refused to open it (${denied.javaClass.simpleName})")
        false
    }

    private fun intentsOf(context: Context, hint: WatchOpenHint): List<Intent> {
        val packageName = hint.packageName
        return if (packageName != null && packageName != context.packageName) {
            listOfNotNull(context.packageManager.getLaunchIntentForPackage(packageName))
        } else {
            linksToTry(hint).map(::intentOf)
        }
    }

    private fun intentOf(link: Link): Intent = Intent(Intent.ACTION_VIEW, link.uri.toUri())
        .apply { if (link.browsable) addCategory(Intent.CATEGORY_BROWSABLE) }

    // Best first: walking directions to a remembered place, then the link itself. A place's two links
    // are built by the phone from coordinates alone, and a Maps activity may take them only without
    // BROWSABLE, so they are tried without it too; a scenario's own link stays BROWSABLE.
    internal fun linksToTry(hint: WatchOpenHint): List<Link> {
        val uris = listOfNotNull(hint.walkUri, hint.uri).map(String::trim).filter(::opensHere)
        return uris.flatMap { uri ->
            if (hint.walkUri != null && schemeOf(uri) in PLACE_SCHEMES) {
                listOf(Link(uri, browsable = true), Link(uri, browsable = false))
            } else {
                listOf(Link(uri, browsable = true))
            }
        }
    }

    // A plain link only. A serialized intent can name any component and carry flags, which the phone
    // checks before it runs one; it goes there, as does anything reading local data.
    fun opensHere(uri: String): Boolean {
        val scheme = schemeOf(uri)
        return scheme.isNotEmpty() &&
            scheme.all { it.isLetterOrDigit() || it in SCHEME_CHARS } &&
            scheme.first().isLetter() &&
            scheme !in KEPT_FOR_PHONE
    }

    private fun schemeOf(uri: String) = uri.substringBefore(':', "").lowercase()

    private const val TAG = "CueWatchTap"
    private const val SCHEME_CHARS = "+-."
    private val KEPT_FOR_PHONE = setOf("intent", "android-app", "file", "content", "javascript")
    private val PLACE_SCHEMES = setOf("geo", "google.navigation")}
