package app.cue.launcher.tv.notifications

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal interface ListenerSystem {
    fun granted(): Boolean

    fun rebind()

    fun unbind()
}

// The listener is wanted only while the home screen is started: entering the first session binds it,
// leaving the last releases it, so no post of any app wakes the process while something else is on
// screen. The manifest keeps the system from binding it on its own. What was posted meanwhile comes
// with the full read at the next connect. S is the bound service; a callback of any other instance,
// or one that arrives after the release, is ignored.
internal class ShadeLink<S : Any>(private val system: ListenerSystem) {

    // Every change is made together with the binder call it calls for, under one lock, so they reach
    // the system in the order they happened. A rebind of a bound listener does nothing, and so does
    // an unbind of a released one.
    private val lock = Any()

    private var sessions = 0

    @Volatile
    private var bound: S? = null

    private var granted = false

    private var connected = false

    private val posted = LinkedHashMap<String, TvNotification>()

    private val current = MutableStateFlow(NotificationShade())

    val shade: StateFlow<NotificationShade> = current.asStateFlow()

    // null while no listener is bound, or once its session ended.
    val service: S? get() = bound.takeIf { synchronized(lock) { sessions > 0 } }

    fun enter() = synchronized(lock) {
        sessions++
        refreshLocked()
    }

    fun leave() = synchronized(lock) {
        if (sessions == 0) return@synchronized
        if (--sessions > 0) return@synchronized
        connected = false
        posted.clear()
        publish()
        system.unbind()
    }

    // Access granted or revoked while the listener was released leaves no callback to learn it by.
    fun refresh() = synchronized(lock) { refreshLocked() }

    // false when nobody wants the binding: it is released at once and reads nothing.
    fun onConnected(service: S, active: () -> List<TvNotification>?): Boolean = synchronized(lock) {
        if (sessions == 0) {
            // The system binds a released listener again after its process died, and a bind may still
            // be on its way as it is released. requestUnbind alone is then ignored, as the component
            // counts as released already; the rebind first marks it bound (a no-op for the connection
            // itself), so the unbind really takes it down.
            system.rebind()
            system.unbind()
            return@synchronized false
        }
        bound = service
        granted = true
        connected = true
        posted.clear()
        active()?.forEach { posted[it.key] = it }
        publish()
        true
    }

    // A disconnect nobody asked for — access revoked, the system dropping the binding — binds again
    // while the listener is still wanted and allowed.
    fun onDisconnected(service: S) = synchronized(lock) {
        if (bound !== service) return@synchronized
        bound = null
        connected = false
        posted.clear()
        refreshLocked()
    }

    fun onPosted(service: S, notification: TvNotification) = synchronized(lock) {
        if (!hears(service)) return@synchronized
        posted[notification.key] = notification
        publish()
    }

    fun onRemoved(service: S, key: String) = synchronized(lock) {
        if (!hears(service) || posted.remove(key) == null) return@synchronized
        publish()
    }

    fun hears(service: S): Boolean = synchronized(lock) { sessions > 0 && bound === service }

    private fun refreshLocked() {
        granted = system.granted()
        if (!granted) {
            connected = false
            posted.clear()
        }
        publish()
        if (granted && sessions > 0 && bound == null) system.rebind()
    }

    private fun publish() {
        current.value = NotificationShade(granted, connected, shownNotifications(posted.values))
    }
}
