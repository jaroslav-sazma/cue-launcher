package app.cue.launcher.feature.reader

import app.cue.launcher.data.reader.icons.IconFetcher
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.load.LoadKind
import app.cue.launcher.data.reader.load.NetworkCheck
import app.cue.launcher.data.reader.load.ReaderLoader
import app.cue.launcher.data.reader.net.ScreenBoundClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

interface ScreenWork {

    fun start(load: Boolean)

    fun stop()
}

interface ScreenTasks {

    fun onScreen(block: suspend CoroutineScope.() -> Unit): Job?

    // Run by every start that opens the screen's scope, once it is open, outside the session's lock.
    fun afterStart(action: () -> Unit)
}

// A start the next activity instance makes while the work runs, after a rotation, keeps what runs.
class ReaderSession(
    private val http: ScreenBoundClient,
    private val loader: ReaderLoader,
    private val icons: IconFetcher,
    private val network: NetworkCheck,
    private val scope: CoroutineScope,
) : ScreenWork, ScreenTasks {

    private val lock = Any()

    private val startActions = CopyOnWriteArrayList<() -> Unit>()

    private var screen: CoroutineScope? = null

    @Volatile
    private var started = false

    private val mutableStarts = MutableStateFlow(0)

    private val mutableOffline = MutableStateFlow(0)

    val starts: StateFlow<Int> = mutableStarts.asStateFlow()

    val offline: StateFlow<Int> = mutableOffline.asStateFlow()

    override fun start(load: Boolean) {
        val fresh = synchronized(lock) {
            val handedOver = screen != null
            if (!handedOver) {
                http.start()
                screen = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
                started = true
            }
            !handedOver
        }
        loader.setStarted(true, LoadKind.OPEN.takeIf { load && online() })
        if (fresh) {
            mutableStarts.update { it + 1 }
            startActions.forEach { it() }
        }
    }

    override fun afterStart(action: () -> Unit) {
        startActions.add(action)
    }

    override fun stop() {
        synchronized(lock) {
            started = false
            screen?.cancel()
            screen = null
        }
        loader.setStarted(false)
        icons.cancel()
        http.stop()
        scope.launch { http.closeIdle() }
    }

    fun load(kind: LoadKind): Boolean = online() && loader.load(kind)

    private fun online(): Boolean = network.online().also { if (!it) mutableOffline.update { count -> count + 1 } }

    // The client refuses nothing after a stop, so what the user starts that needs the network runs
    // here, cancelled by the stop, and not at all while the screen is stopped.
    override fun onScreen(block: suspend CoroutineScope.() -> Unit): Job? =
        synchronized(lock) { screen?.launch(block = block) }

    // Not asked without a network: a failure keeps the icon from being asked for again for a day. False
    // when it was not asked.
    fun requestIcon(owner: IconOwner): Boolean = iconsAllowed().also { if (it) icons.request(owner) }

    fun renewIcon(owner: IconOwner): Boolean = iconsAllowed().also { if (it) icons.renew(owner) }

    private fun iconsAllowed(): Boolean = started && network.online()
}

// One per activity instance, while the work it switches is the process's: only the stop of the last
// started instance ends it, built by it or not. Trap: the work is built off the main thread on the
// first start, so a stop can come before it is there; that stop wins and nothing starts after it.
class ScreenLifecycle(
    private val peek: () -> ScreenWork?,
    private val build: () -> ScreenWork,
    private val screens: StartedScreens = StartedScreens.PROCESS,
) {

    private val lock = Any()

    private var started = false

    private var pendingLoad = false

    fun started(load: Boolean) {
        synchronized(lock) {
            if (!started) screens.started()
            started = true
            pendingLoad = load
        }
    }

    fun attach() {
        val work = build()
        synchronized(lock) {
            if (started) {
                work.start(pendingLoad)
                pendingLoad = false
            }
        }
    }

    // True when the start's load was never handed over, so the next start owes it.
    fun stopped(changingConfigurations: Boolean): Boolean = synchronized(lock) {
        val last = if (started) screens.stopped() else screens.none()
        started = false
        val missed = pendingLoad
        pendingLoad = false
        if (!changingConfigurations && last) peek()?.stop()
        missed
    }
}

class StartedScreens {

    private var count = 0

    @Synchronized
    fun started() {
        count++
    }

    @Synchronized
    fun stopped(): Boolean {
        count = (count - 1).coerceAtLeast(0)
        return count == 0
    }

    @Synchronized
    fun none(): Boolean = count == 0

    companion object {
        val PROCESS = StartedScreens()
    }
}
