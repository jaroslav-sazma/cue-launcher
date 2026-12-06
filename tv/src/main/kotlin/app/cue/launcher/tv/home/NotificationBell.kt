package app.cue.launcher.tv.home

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import app.cue.launcher.tv.R
import app.cue.launcher.tv.continuewatching.TextResources
import app.cue.launcher.tv.notifications.AccessRoute
import app.cue.launcher.tv.notifications.NotificationShade
import app.cue.launcher.tv.notifications.OpenResult
import app.cue.launcher.tv.notifications.TvNotification

// shade has to be read from Compose state: that is how whatever shows it follows each post and removal.
internal interface NotificationSource {
    val shade: NotificationShade

    // Measures the access again, and binds the listener when it was granted meanwhile.
    fun refresh()

    fun accessRoute(): AccessRoute?

    fun openAccess(route: AccessRoute): Boolean

    fun open(key: String): OpenResult

    fun dismiss(keys: List<String>)
}

internal object NoNotifications : NotificationSource {
    override val shade = NotificationShade()

    override fun refresh() = Unit

    override fun accessRoute(): AccessRoute? = null

    override fun openAccess(route: AccessRoute): Boolean = false

    override fun open(key: String): OpenResult = OpenResult.Failed

    override fun dismiss(keys: List<String>) = Unit
}

enum class NotificationOption(@param:StringRes val label: Int) {
    Open(R.string.tv_notification_open),
    Dismiss(R.string.tv_notification_dismiss),
    Cancel(R.string.tv_cancel),
}

// An ongoing notification cannot be closed, so it is not offered.
internal fun notificationOptionsFor(item: TvNotification): List<NotificationOption> = listOfNotNull(
    NotificationOption.Open,
    NotificationOption.Dismiss.takeIf { item.clearable },
    NotificationOption.Cancel,
)

@Stable
internal class NotificationBell(
    private val actions: NotificationSource,
    private val text: TextResources,
    private val toast: TvToastState,
    private val panel: () -> HeaderPanel?,
    private val show: (HeaderPanel) -> Unit,
    private val close: () -> Unit,
) {
    val current: NotificationShade get() = actions.shade

    fun open() {
        actions.refresh()
        show(HeaderPanel.Notifications(actions.accessRoute()))
    }

    fun openItem(item: TvNotification) = openKey(item.key)

    fun showOptions(item: TvNotification) {
        val shown = shown() ?: return
        val index = current.items.indexOfFirst { it.key == item.key }.coerceAtLeast(0)
        show(shown.copy(options = item.key, focusKey = item.key, focusIndex = index))
    }

    fun choose(option: NotificationOption) {
        val key = shown()?.options ?: return
        when (option) {
            NotificationOption.Open -> openKey(key)
            NotificationOption.Dismiss -> {
                actions.dismiss(listOf(key))
                closeOptions()
            }
            NotificationOption.Cancel -> closeOptions()
        }
    }

    // Back from the options, or the notification they are for went away.
    fun closeOptions() {
        val shown = shown() ?: return
        if (shown.options != null) show(shown.copy(options = null))
    }

    fun dismissAll() {
        val keys = current.clearableKeys
        if (keys.isNotEmpty()) actions.dismiss(keys)
    }

    fun openAccess() {
        val route = shown()?.access ?: return
        if (!actions.openAccess(route)) toast.show(text.string(R.string.tv_toast_notification_access_failed))
    }

    // The panel closes whatever the intent does: one that only sends a broadcast leaves the screen
    // where it is.
    private fun openKey(key: String) {
        if (shown() == null) return
        close()
        when (actions.open(key)) {
            OpenResult.Opened -> Unit
            OpenResult.NoAction -> toast.show(text.string(R.string.tv_toast_notification_no_action))
            OpenResult.Failed -> toast.show(text.string(R.string.tv_toast_notification_failed))
        }
    }

    private fun shown(): HeaderPanel.Notifications? = panel() as? HeaderPanel.Notifications
}
