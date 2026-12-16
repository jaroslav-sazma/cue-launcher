package app.cue.launcher.system.notifications

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.cue.launcher.CueApplication
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.EndEvent
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.di.AppGraph
import app.cue.launcher.engine.NotificationSnapshot
import app.cue.launcher.engine.PostedNotification
import app.cue.launcher.engine.endEventMatches
import app.cue.launcher.engine.endedByNotification
import app.cue.launcher.engine.endsBy
import app.cue.launcher.engine.following
import app.cue.launcher.engine.notificationEnd
import app.cue.launcher.engine.notificationEndCandidates
import app.cue.launcher.engine.notificationListeners
import app.cue.launcher.engine.notificationPackages
import app.cue.launcher.engine.watchScenarios
import app.cue.launcher.system.logUnexpected
import app.cue.launcher.system.watch.WatchTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class CueNotificationListener : NotificationListenerService() {

    private val graph: AppGraph?
        get() = (applicationContext as? CueApplication)?.graph

    private val link: NotificationListenerLink?
        get() = graph?.notificationListener

    private var connection: Connection? = null

    private val badges: NotificationBadgeTracker? by lazy {
        graph?.let { graph ->
            NotificationBadgeTracker(
                scope = graph.processScope,
                profiles = graph.userProfiles,
                active = ::activeOrEmpty,
                rankings = { currentRanking },
                publish = { counts -> link?.publishBadges(this, counts) },
            )
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        val graph = graph ?: return
        val since = graph.notificationListener.onConnected(this) ?: return
        val previous = connection?.also { it.close() }
        connection = Connection(graph).also { it.open(since, after = previous?.drained) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        link?.onDisconnected(this)
        connection?.close()
        connection = null
        graph?.watchMirror?.listenerReleased()
    }

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        super.onNotificationRankingUpdate(rankingMap)
        if (current) badges?.ranked()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !current) return
        badges?.posted(sbn)
        connection?.events?.trySend(Event.Posted(sbn))
        link?.mirrors?.takeIf { it.isNotEmpty() }?.let { sinks ->
            val rankings = currentRanking
            sinks.forEach { it.posted(sbn, rankings) }
        }
    }

    // The overload with the reason is the one the system calls; the shorter ones only exist for it to
    // forward to.
    override fun onNotificationRemoved(sbn: StatusBarNotification?, rankingMap: RankingMap?, reason: Int) {
        if (sbn == null || !current) return
        badges?.removed(sbn)
        connection?.events?.trySend(Event.Removed(sbn, reason, at = System.currentTimeMillis()))
        link?.mirrors?.forEach { it.removed(sbn) }
    }

    // Do Not Disturb reaches no receiver; the listener hears it while bound, and passes it on only
    // while the watch holds it for that.
    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        super.onInterruptionFilterChanged(interruptionFilter)
        if (current && link?.heldForWatch == true) graph?.watchMirror?.requestPublish(WatchTrigger.WAKE)
    }

    private val current: Boolean
        get() = link?.isCurrent(this) == true

    private sealed interface Event {
        class Posted(val sbn: StatusBarNotification) : Event
        class Removed(val sbn: StatusBarNotification, val reason: Int, val at: Long) : Event
        class Watch(val scenarios: List<Scenario>, val waiting: List<Activation>) : Event
    }

    // One per binding. The callbacks only queue what happened, and a single coroutine works through
    // the queue in order, off the main thread: the full read at the connect, the replay, every post
    // and removal, and the switch to another set of watched apps. Nothing it keeps is touched from
    // anywhere else, so the order the system reported things in is the order they are judged in. A
    // closed connection still works off what it had queued, and the next one waits for that.
    private inner class Connection(private val graph: AppGraph) {

        val events = Channel<Event>(Channel.UNLIMITED)

        var drained: Job? = null
            private set

        private var watchers: Job? = null

        // What is posted from the apps a scenario listens to, as the routing reads it, so a removal
        // looks here for what remains instead of copying every posted notification — pictures
        // included — across the binder each time. Until the scenarios are known it holds every app.
        private val posted = HashMap<String, PostedNotification>()

        private var watched: Watched? = null

        fun open(since: Long, after: Job?) {
            watchers = graph.processScope.launch {
                launch {
                    val waiting = graph.activationRepository.observeActivations()
                        .map { running -> running.filter { it.notificationEnd != null } }
                        .distinctUntilChanged()
                    combine(graph.scenarioRepository.observeScenarios(), waiting, Event::Watch)
                        .collect { events.trySend(it) }
                }
                graph.settingsRepository.settings
                    .map { it.appearance.notificationBadges }
                    .distinctUntilChanged()
                    .collect { wanted -> badges?.want(wanted) }
            }
            drained = graph.processScope.launch {
                after?.join()
                guarded { replay(since) }
                for (event in events) {
                    guarded {
                        when (event) {
                            is Event.Posted -> posted(event.sbn)
                            is Event.Removed -> removed(event.sbn, event.reason, event.at)
                            is Event.Watch -> watch(event.scenarios, event.waiting)
                        }
                    }
                }
            }
        }

        fun close() {
            events.close()
            watchers?.cancel()
            badges?.want(false)
        }

        // One notification an app built in a way nothing here expects must not stop every tile after
        // it from firing or ending.
        @Suppress("TooGenericExceptionCaught")
        private suspend fun guarded(step: suspend () -> Unit) {
            try {
                step()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                logUnexpected(NOTIFICATION_LISTENER_TAG, "A notification event could not be handled", failure)
            }
        }

        private suspend fun replay(since: Long) {
            val active = activeOrNull() ?: return
            active.forEach { posted[it.key] = postedNotificationOf(it) }
            val bySbn = active.associateBy(StatusBarNotification::getKey)
            graph.conditionMonitor.reconcileNotifications(since) {
                // A listener released meanwhile reads nothing, which must not pass for a cleared shade.
                if (!current) return@reconcileNotifications null
                NotificationSnapshot(posted.values.toList()) { notification ->
                    bySbn[notification.key]?.let { notification.withTileData(this@CueNotificationListener, it) }
                        ?: notification
                }
            }
            val known = watched
            if (known == null || known.forWatch != null) graph.watchMirror.requestPublish(WatchTrigger.NOTIFICATION)
        }

        private suspend fun posted(sbn: StatusBarNotification) {
            val known = watched
            if (known?.listensTo(sbn.packageName) == false) return
            val notification = postedNotificationOf(sbn).following(posted[sbn.key])
            val seen = posted.put(sbn.key, notification) != null
            val routing = notificationRouting(known?.scenarios) { known?.wants(notification) == true }
            if (routing == NotificationRouting.MATCHED && !seen) {
                Log.i(NOTIFICATION_LISTENER_TAG, "Notification from ${notification.packageName} goes to a scenario")
            }
            if (routing != NotificationRouting.IGNORED) {
                val forTile = notification.withTileData(this@CueNotificationListener, sbn)
                graph.conditionMonitor.onNotificationPosted(forTile, known?.scenarios)
                if (known == null || known.forWatch?.wants(notification) == true) {
                    graph.watchMirror.requestPublish(WatchTrigger.NOTIFICATION, paced = seen)
                }
            }
        }

        private suspend fun removed(sbn: StatusBarNotification, reason: Int, at: Long) {
            val known = watched
            if (known?.listensTo(sbn.packageName) == false) return
            val tracked = posted.remove(sbn.key)
            val removed = postedNotificationOf(sbn)
            val routing = notificationRouting(known?.scenarios) { scenarios ->
                notificationEndCandidates(scenarios, removed).isNotEmpty()
            }
            if (routing == NotificationRouting.MATCHED) {
                Log.i(NOTIFICATION_LISTENER_TAG, "Notification from ${removed.packageName} was cancelled")
            }
            if (routing != NotificationRouting.IGNORED) {
                graph.conditionMonitor.onNotificationRemoved(removed, posted.values.toList(), known?.scenarios)
            }
            if (endedByItsOwner(reason)) {
                graph.conditionMonitor.onNotificationEnded(removed.following(tracked), at, known?.scenarios)
            }
            val handled = routing != NotificationRouting.IGNORED || endedByItsOwner(reason)
            if (handled && (known == null || known.forWatch?.listensTo(removed.packageName) == true)) {
                graph.watchMirror.requestPublish(WatchTrigger.NOTIFICATION)
            }
        }

        // Apps nobody listens to any more leave the index; an app a scenario starts listening to is
        // read in, for the notifications of it that are already posted.
        private fun watch(scenarios: List<Scenario>, waiting: List<Activation>) {
            val previous = watched?.packages
            val next = Watched(scenarios, waiting)
            watched = next
            posted.values.removeAll { !next.listensTo(it.packageName) }
            val added = if (previous == null) emptySet() else next.packages - previous
            if (added.isEmpty()) return
            activeOrNull()
                ?.filter { next.listensTo(it.packageName) && it.packageName.lowercase() in added }
                ?.forEach { posted[it.key] = postedNotificationOf(it) }
        }
    }

}

internal class Watched(val scenarios: List<Scenario>, private val waiting: List<Activation>) {

    val packages: Set<String> = notificationPackages(scenarios, waiting)

    // The same for the scenarios the watch shows, whose content a post may change; null without one.
    val forWatch: Watched? by lazy {
        watchScenarios(scenarios).takeIf { it.isNotEmpty() }?.let { shown ->
            val ids = shown.mapTo(mutableSetOf(), Scenario::id)
            Watched(shown, waiting.filter { it.scenarioId in ids })
        }
    }

    fun listensTo(packageName: String): Boolean = packageName.lowercase() in packages

    fun wants(notification: PostedNotification): Boolean =
        notificationListeners(scenarios, notification).isNotEmpty() || ends(notification)

    // The definitions count as well: the activation a post is to end may have been fired a
    // moment ago and not reached this snapshot yet. The monitor reads the running ones itself.
    private fun ends(notification: PostedNotification): Boolean =
        endedByNotification(waiting, notification).isNotEmpty() ||
            scenarios.any { scenario ->
                scenario.endsBy { it is EndEvent.Notification && endEventMatches(it, notification) }
            }
}

internal enum class NotificationRouting { MATCHED, UNJUDGED, IGNORED }

// Right after binding the scenarios have not arrived yet, so every notification is passed on to be
// judged by the monitor; only a confirmed match may put its package in the log.
internal fun notificationRouting(
    watched: List<Scenario>?,
    matches: (List<Scenario>) -> Boolean,
): NotificationRouting = when {
    watched == null -> NotificationRouting.UNJUDGED
    matches(watched) -> NotificationRouting.MATCHED
    else -> NotificationRouting.IGNORED
}
