package app.cue.launcher.tv.inputs

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.cue.launcher.tv.apps.appLaunchIntent
import app.cue.launcher.tv.continuewatching.LaunchTarget
import app.cue.launcher.tv.continuewatching.startFirst
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.text.Collator

// The TV's inputs. The callback lives exactly as long as the flow is collected, which the home screen
// does through collectAsStateWithLifecycle, and only while the row is turned on: registered on start
// and read afresh then, so an input that came or went while the screen was stopped is caught up by
// that first read. Trap: the first TvInputManager a process gets registers a callback of its own with
// the system, which no API removes and which stays until the process ends; the system then tells the
// process of every input change, and the manager only notes it. So the manager is not fetched until
// the row is on and the screen started.
@Inject
class TvInputsSource(private val context: Application) {

    fun inputs(): Flow<List<TvInput>> = flow {
        val fake = fakeInputsOverride(context)
        if (fake != null) {
            emit(fake)
            return@flow
        }
        // A TV without live TV support has no input service at all.
        val manager = context.getSystemService(TvInputManager::class.java)
        if (manager == null) emit(emptyList()) else emitAll(changes(manager).map { query(manager) })
    }.flowOn(Dispatchers.IO)

    private fun changes(manager: TvInputManager): Flow<Unit> = callbackFlow {
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputAdded(inputId: String) {
                trySend(Unit)
            }

            override fun onInputRemoved(inputId: String) {
                trySend(Unit)
            }

            override fun onInputUpdated(inputId: String) {
                trySend(Unit)
            }

            override fun onInputStateChanged(inputId: String, state: Int) {
                trySend(Unit)
            }

            override fun onTvInputInfoUpdated(inputInfo: TvInputInfo) {
                trySend(Unit)
            }
        }
        manager.registerCallback(callback, Handler(Looper.getMainLooper()))
        trySend(Unit)
        awaitClose { manager.unregisterCallback(callback) }
    }.buffer(Channel.CONFLATED)

    private fun query(manager: TvInputManager): List<TvInput> {
        val inputs = manager.tvInputList.mapNotNull { info ->
            val system = info.serviceInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            if (!isRowInput(info.isPassthroughInput, info.type, system, info.isHidden(context), info.parentId)) {
                return@mapNotNull null
            }
            TvInput(
                id = info.id,
                label = labelOf(info),
                kind = inputKindOf(info.type),
                passthrough = info.isPassthroughInput,
                packageName = info.serviceInfo.packageName,
                connection = inputConnectionOf(manager.getInputState(info.id)),
            )
        }
        return sortedInputs(inputs, Collator.getInstance(context.resources.configuration.locales[0]))
    }

    // The name the user gave it in the TV's settings, else the input's own. Another package's
    // resources may throw anything while they load.
    @Suppress("TooGenericExceptionCaught")
    private fun labelOf(info: TvInputInfo): String = try {
        info.loadCustomLabel(context)?.toString()?.takeIf { it.isNotBlank() }
            ?: info.loadLabel(context).toString().takeIf { it.isNotBlank() }
            ?: info.id
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: RuntimeException) {
        Log.w(TAG, "No label for ${info.id} (${failure.javaClass.simpleName})")
        info.id
    }

    private companion object {
        const val TAG = "CueTvInputs"
    }
}

// The intent that started, or null when nothing could be, for the caller to say so.
internal fun Context.launchInput(input: TvInput): Intent? = startFirst(
    targets = inputTargetsOf(input).map { target ->
        when (target) {
            is InputTarget.Passthrough ->
                LaunchTarget.DeepLink(TvContract.buildChannelUriForPassthroughInput(target.inputId).toString())
            is InputTarget.Channels ->
                LaunchTarget.DeepLink(TvContract.buildChannelsUriForInput(target.inputId).toString())
            is InputTarget.App -> LaunchTarget.App(target.packageName)
        }
    },
    deepLink = { uri -> Intent(Intent.ACTION_VIEW, Uri.parse(uri)) },
    app = ::appLaunchIntent,
)
