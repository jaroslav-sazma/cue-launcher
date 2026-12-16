package app.cue.launcher.tv.helper

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.SQLException
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import app.cue.launcher.tv.TvApplication
import app.cue.launcher.tv.continuewatching.YoutubeTrouble
import app.cue.launcher.tv.continuewatching.youtubeRecordOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

// The helper's only way into the launcher (design §4.6). The manifest's DUMP keeps out apps that do
// not ask for it, but pm grant can give it to one that does; the check of the shell's uid here is what
// admits the helper alone. Each call is one short step on a binder thread: the hello hands over the
// helper's binder and gets back what this profile has switched on; a YouTube record is checked and
// stored, only while this profile's switch is on. With no switch on the answer is simply empty.
@Suppress("TooManyFunctions") // the provider's six, then one per call and what they share
class HelperProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val caller = Binder.getCallingUid()
        if (caller != android.os.Process.SHELL_UID) throw SecurityException("Only the helper calls this")
        require(arg == null) { "Unknown call" }
        return when (method) {
            HelperProtocol.METHOD_HELLO -> hello(caller, extras)
            HelperProtocol.METHOD_YOUTUBE -> youtube(extras)
            HelperProtocol.METHOD_YOUTUBE_SILENT -> Bundle().also {
                blocking { graph.youtubeHistory.troubled(YoutubeTrouble.Silent) }
            }
            HelperProtocol.METHOD_YOUTUBE_UNREADABLE -> Bundle().also {
                blocking { graph.youtubeHistory.troubled(YoutubeTrouble.Unreadable) }
            }
            else -> throw IllegalArgumentException("Unknown call")
        }
    }

    private val graph get() = (requireNotNull(context).applicationContext as TvApplication).graph

    private fun youtube(extras: Bundle?): Bundle {
        val row = extras?.let {
            youtubeRecordOf(
                id = it.getString(HelperProtocol.KEY_VIDEO_ID),
                title = it.getString(HelperProtocol.KEY_TITLE),
                channel = it.getString(HelperProtocol.KEY_CHANNEL),
                positionMs = it.longOrNull(HelperProtocol.KEY_POSITION),
                durationMs = it.longOrNull(HelperProtocol.KEY_DURATION),
                atMillis = it.longOrNull(HelperProtocol.KEY_AT),
                nowMillis = System.currentTimeMillis(),
            )
        } ?: throw IllegalArgumentException("Malformed record")
        blocking { graph.youtubeHistory.record(row) }
        return Bundle()
    }

    // The call waits for its step, but not for good: a store that hangs loses the event, not the
    // helper's thread.
    private fun blocking(step: suspend () -> Unit) {
        try {
            runBlocking(Dispatchers.IO) { withTimeoutOrNull(WRITE_MILLIS) { step() } }
        } catch (failure: IOException) {
            Log.w(TAG, "The switch could not be read (${failure.javaClass.simpleName})")
        } catch (failure: SQLException) {
            Log.w(TAG, "The YouTube history could not be written (${failure.javaClass.simpleName})")
        }
    }

    private fun Bundle.longOrNull(key: String): Long? = if (containsKey(key)) getLong(key) else null

    private fun hello(caller: Int, extras: Bundle?): Bundle {
        val link = graph.helperLink
        val binder = extras?.getBinder(HelperProtocol.KEY_BINDER)
        val theirs = extras?.identityOrNull()
        return when (val verdict = helloVerdictOf(caller, graph.helperBuild.identity, theirs, binder != null)) {
            is HelloVerdict.Refuse -> throw IllegalArgumentException(verdict.why)
            HelloVerdict.Replace -> {
                Log.i(TAG, "A helper of another build said hello; it is replaced")
                link.replaced()
                Bundle().apply { putString(HelperProtocol.KEY_STATUS, HelperProtocol.STATUS_REPLACED) }
            }
            HelloVerdict.Attach -> {
                link.attach(requireNotNull(binder))
                Bundle().apply {
                    putString(HelperProtocol.KEY_STATUS, HelperProtocol.STATUS_ATTACHED)
                    putInt(HelperProtocol.KEY_FEATURES, switchedOn().bits)
                    putBinder(HelperProtocol.KEY_TOKEN, link.token)
                }
            }
        }
    }

    // A store that cannot be read answers "nothing on": the helper then ends rather than guess.
    private fun switchedOn(): HelperFeatures {
        val settings = graph.settings
        return try {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(READ_MILLIS) { HelperFeatures.of(settings.youtubeResume.first()) }
            } ?: HelperFeatures.NONE
        } catch (failure: IOException) {
            HelperFeatures.NONE.also { Log.w(TAG, "The switches could not be read (${failure.javaClass.simpleName})") }
        }
    }

    private fun Bundle.identityOrNull(): HelperIdentity? {
        val keys = listOf(HelperProtocol.KEY_PROTOCOL, HelperProtocol.KEY_VERSION_CODE, HelperProtocol.KEY_STAMP)
        if (!keys.all(::containsKey)) return null
        return HelperIdentity(
            protocol = getInt(HelperProtocol.KEY_PROTOCOL),
            versionCode = getLong(HelperProtocol.KEY_VERSION_CODE),
            stamp = getLong(HelperProtocol.KEY_STAMP),
        )
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    private companion object {
        const val TAG = "CueTvHelperLink"
        const val READ_MILLIS = 2_000L
        const val WRITE_MILLIS = 3_000L
    }
}
