package app.cue.launcher.system.reader

import android.app.ActivityManager
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.DeadObjectException
import android.os.Process
import android.os.RemoteException
import app.cue.launcher.data.reader.ReaderConfig
import app.cue.launcher.data.reader.ReaderFiles
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.data.reader.backup.ReaderTransfer
import app.cue.launcher.data.reader.tabs.TabRules
import app.cue.launcher.feature.reader.ReaderActivity
import app.cue.launcher.system.ReaderBackupLink
import app.cue.launcher.system.ReaderExport
import app.cue.launcher.system.ReaderOpened
import app.cue.launcher.system.isGatedComponentEnabled
import app.cue.launcher.system.setGatedComponentEnabled
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// All the launcher's process knows of the reader. The component's state is the switch itself: it
// persists on its own, and nothing else could disagree with it.
@SingleIn(AppScope::class)
@Inject
class ReaderLink(private val application: Application, processScope: CoroutineScope) : ReaderBackupLink {

    private val component = ComponentName(application, ReaderActivity::class.java)

    private val state by lazy { MutableStateFlow(enabledIn(application)) }

    private val switches = AtomicInteger()

    private val switching = Mutex()

    // Held around a start, so once a switching off has begun a start has either returned, and its
    // task is closed with the others, or finds the reader off.
    private val starting = Any()

    private val bridge = ReaderBridgeCalls(processScope, BRIDGE_TIMEOUT, PlatformReaderLog, ::connect)

    private val transfer: File get() = ReaderFiles.transfer(application)

    override val enabled: StateFlow<Boolean> by lazy { state.asStateFlow() }

    // Moved only after the component itself has changed, so the drawer's app list, stamped with it
    // before it is read, never carries a count newer than what it shows.
    val switchCount: Int get() = switches.get()

    // Not cancelled with the screen that asked: a switching off left halfway would keep the reader.
    override suspend fun enable() = withContext(NonCancellable + Dispatchers.IO) {
        switching.withLock {
            application.setGatedComponentEnabled(ReaderActivity::class.java, true)
            switches.incrementAndGet()
            state.value = true
        }
    }

    // A reader that cannot be reached, fails or hangs is switched off all the same; its cache then
    // stays until the system clears it or the next switching off does.
    override suspend fun disable() = withContext(NonCancellable + Dispatchers.IO) {
        switching.withLock {
            synchronized(starting) { state.value = false }
            application.setGatedComponentEnabled(ReaderActivity::class.java, false)
            switches.incrementAndGet()
            closeTasks()
            if (ReaderFiles.everRan(application)) bridge.call(ReaderBridge.DISABLE)
        }
    }

    // A reader that never ran has nothing to give, and is not started for it.
    override suspend fun export(): ReaderExport = withContext(NonCancellable + Dispatchers.IO) {
        switching.withLock {
            val on = state.value
            when (exportPlan(on, ReaderFiles.everRan(application))) {
                ExportPlan.ABSENT -> ReaderExport.Absent
                ExportPlan.EMPTY -> ReaderExport.Done(ReaderConfig(enabled = true))
                ExportPlan.ASK -> {
                    val dir = transfer
                    ReaderTransfer.clean(dir)
                    val config = bridge.call(ReaderBridge.EXPORT)?.let { ReaderTransfer.take(dir, it) }
                    if (config == null) ReaderExport.Failed else ReaderExport.Done(config.copy(enabled = on))
                }
            }
        }
    }

    override suspend fun replace(config: ReaderConfig): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        switching.withLock {
            if (config.feeds.isEmpty() && config.tabs.isEmpty() && !ReaderFiles.everRan(application)) {
                return@withLock true
            }
            replaceThroughFile(transfer, config, PlatformReaderLog) { bridge.answer(ReaderBridge.REPLACE, it) }
        }
    }

    // Through LauncherApps, as a launcher's icon starts it: the task is brought back, with an article
    // open in it, only for an intent equal to its root one, and an intent other than the icon's would
    // stack a second reader over the first.
    fun open(sourceBounds: Rect? = null): ReaderOpened = synchronized(starting) {
        if (!state.value) return ReaderOpened.OFF
        try {
            application.getSystemService(LauncherApps::class.java)
                .startMainActivity(component, Process.myUserHandle(), sourceBounds, null)
            ReaderOpened.OPENED
        } catch (failure: ActivityNotFoundException) {
            PlatformReaderLog.warn("The reader cannot be started", failure)
            ReaderOpened.FAILED
        } catch (denied: SecurityException) {
            PlatformReaderLog.warn("Starting the reader was denied", denied)
            ReaderOpened.FAILED
        }
    }

    // getAppTasks covers the whole app's tasks, the reader's process included, and a task's
    // finishAndRemoveTask takes an article's Custom Tab inside it along.
    private fun closeTasks() {
        val tasks = application.getSystemService(ActivityManager::class.java).appTasks
        tasks.forEach { task ->
            try {
                if (task.taskInfo?.baseIntent?.component == component) task.finishAndRemoveTask()
            } catch (_: IllegalArgumentException) {
                // The task went away between the listing and the call.
            }
        }
    }

    // Through an unstable client: a stable one would have the system kill the launcher's process
    // along with the reader's should that one die.
    private fun connect(): ReaderBridgeCalls.Connection? {
        val client = application.contentResolver
            .acquireUnstableContentProviderClient(ReaderBridge.authority(application.packageName)) ?: return null
        return object : ReaderBridgeCalls.Connection {
            override fun call(method: String, arg: String?): String? =
                client.call(method, arg, null)?.getString(ReaderBridge.RESULT)

            override fun close() = client.close()
        }
    }

    companion object {

        fun enabledIn(context: Context): Boolean = context.isGatedComponentEnabled(ReaderActivity::class.java)

        // The name a restore stores for a tab, so a preview shows no other.
        fun restoredTabName(raw: String?): String? = TabRules.nameOf(raw)

        internal fun exportPlan(enabled: Boolean, everRan: Boolean): ExportPlan = when {
            everRan -> ExportPlan.ASK
            enabled -> ExportPlan.EMPTY
            else -> ExportPlan.ABSENT
        }

        private val BRIDGE_TIMEOUT = 5.seconds
    }
}

internal enum class ExportPlan { ABSENT, EMPTY, ASK }

// A reader that answers late has either taken the file, and then finishes the replacing on its own,
// or finds it withdrawn and replaces nothing; the rename and the delete settle which, so the answer
// says what happened either way.
internal suspend fun replaceThroughFile(
    dir: File,
    config: ReaderConfig,
    log: ReaderLog,
    ask: suspend (String) -> BridgeAnswer,
): Boolean {
    ReaderTransfer.clean(dir)
    val name = try {
        ReaderTransfer.write(dir, config)
    } catch (failure: IOException) {
        log.warn("The reader's transfer file could not be written", failure)
        return false
    }
    val done = handedOver(ask(name)) { ReaderTransfer.withdraw(dir, name) }
    if (!done) ReaderTransfer.delete(dir, name)
    return done
}

internal fun handedOver(answer: BridgeAnswer, withdraw: () -> Boolean): Boolean = when (answer) {
    is BridgeAnswer.Answered -> answer.value == ReaderBridge.DONE
    BridgeAnswer.Failed -> false
    BridgeAnswer.TimedOut -> !withdraw()
}

internal sealed interface BridgeAnswer {

    data class Answered(val value: String?) : BridgeAnswer

    data object Failed : BridgeAnswer

    data object TimedOut : BridgeAnswer
}

// A binder call cannot be interrupted, so the wait for it ends instead: a hung reader answers into
// the process scope, and whoever asked goes on without it.
internal class ReaderBridgeCalls(
    private val scope: CoroutineScope,
    private val timeout: Duration,
    private val log: ReaderLog,
    private val connect: () -> Connection?,
) {

    interface Connection : AutoCloseable {
        fun call(method: String, arg: String?): String?

        override fun close()
    }

    suspend fun answer(method: String, arg: String? = null): BridgeAnswer {
        val call = scope.async(Dispatchers.IO) { callBlocking(method, arg) }
        val answer = withTimeoutOrNull(timeout) { call.await() }
        if (answer == null) log.warn("The reader did not answer $method within $timeout", TimeoutException())
        return answer ?: BridgeAnswer.TimedOut
    }

    // Every failure and a wait that ran out are an answer of null.
    suspend fun call(method: String, arg: String? = null): String? =
        (answer(method, arg) as? BridgeAnswer.Answered)?.value

    // A failure inside the provider's call() comes back rethrown as it was thrown there, not as a
    // RemoteException; a reader that died is a DeadObjectException, which is one. Trap: a client
    // acquired just as the reader's process ended its own life holds the dead one, and only a new
    // client starts the process again, so a dead reader is asked once more.
    @Suppress("TooGenericExceptionCaught")
    private fun callBlocking(method: String, arg: String?, again: Boolean = true): BridgeAnswer {
        var client: Connection? = null
        return try {
            client = connect()
            if (client == null) {
                log.warn("The reader's provider is not there for $method", IllegalStateException(method))
                BridgeAnswer.Failed
            } else {
                BridgeAnswer.Answered(client.call(method, arg))
            }
        } catch (dead: DeadObjectException) {
            if (again) {
                client?.close()
                client = null
                callBlocking(method, arg, again = false)
            } else {
                log.warn("The reader did not answer $method", dead)
                BridgeAnswer.Failed
            }
        } catch (failure: RemoteException) {
            log.warn("The reader did not answer $method", failure)
            BridgeAnswer.Failed
        } catch (failure: RuntimeException) {
            log.warn("The reader failed $method", failure)
            BridgeAnswer.Failed
        } finally {
            client?.close()
        }
    }
}
