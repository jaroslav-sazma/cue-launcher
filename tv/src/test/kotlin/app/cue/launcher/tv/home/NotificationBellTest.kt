package app.cue.launcher.tv.home

import androidx.compose.runtime.mutableStateOf
import app.cue.launcher.tv.R
import app.cue.launcher.tv.notifications.AccessRoute
import app.cue.launcher.tv.notifications.NotificationShade
import app.cue.launcher.tv.notifications.OpenResult
import app.cue.launcher.tv.notifications.TvNotification
import app.cue.launcher.tv.notifications.TvNotificationTest.Companion.posted
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.settings.StoredDock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NotificationBellTest {

    @Test
    fun `OK on the bell opens its panel and measures the access again`() {
        val bell = Bell(route = AccessRoute.List)

        bell.state.onHeaderOk(HeaderItem.Notifications)

        assertEquals(HeaderPanel.Notifications(AccessRoute.List), bell.state.panel)
        assertEquals(1, bell.notifications.refreshes)
        assertTrue(bell.state.inHeader)
    }

    @Test
    fun `OK on a notification sends its intent, closes the panel and returns to the bell`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)

        bell.state.bell.openItem(DOORBELL)

        assertEquals(listOf(DOORBELL.key), bell.notifications.opened)
        assertNull(bell.state.panel)
        assertNull(bell.state.toast.message)
        assertSame(bell.state.header.notifications, bell.state.focus.pending?.requester)
    }

    @Test
    fun `a notification that opens nothing, or fails to, says so`() {
        val bell = Bell()
        bell.notifications.result = OpenResult.NoAction
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.openItem(DOORBELL)
        assertEquals(bell.text(R.string.tv_toast_notification_no_action), bell.state.toast.message?.text)

        bell.notifications.result = OpenResult.Failed
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.openItem(DOORBELL)
        assertEquals(bell.text(R.string.tv_toast_notification_failed), bell.state.toast.message?.text)
    }

    @Test
    fun `a long press shows the notification's options in the same panel`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)

        bell.state.bell.showOptions(DOORBELL)

        assertEquals(DOORBELL.key, (bell.state.panel as HeaderPanel.Notifications).options)
    }

    @Test
    fun `the options remember the row they came from, for focus to land beside a closed one`() {
        val bell = Bell(items = listOf(DOORBELL, PLAYING, PARCEL))
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.showOptions(PARCEL)

        bell.state.bell.choose(NotificationOption.Dismiss)

        assertEquals(
            HeaderPanel.Notifications(AccessRoute.List, focusKey = PARCEL.key, focusIndex = 2),
            bell.state.panel,
        )
    }

    @Test
    fun `an ongoing notification offers no way to close it`() {
        assertEquals(
            listOf(NotificationOption.Open, NotificationOption.Dismiss, NotificationOption.Cancel),
            notificationOptionsFor(DOORBELL),
        )
        assertEquals(listOf(NotificationOption.Open, NotificationOption.Cancel), notificationOptionsFor(PLAYING))
    }

    @Test
    fun `closing a notification cancels it and goes back to the list on its place`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.showOptions(DOORBELL)

        bell.state.bell.choose(NotificationOption.Dismiss)

        assertEquals(listOf(listOf(DOORBELL.key)), bell.notifications.dismissed)
        assertEquals(HeaderPanel.Notifications(AccessRoute.List, focusKey = DOORBELL.key), bell.state.panel)
    }

    @Test
    fun `Open in the options sends the intent as OK does`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.showOptions(DOORBELL)

        bell.state.bell.choose(NotificationOption.Open)

        assertEquals(listOf(DOORBELL.key), bell.notifications.opened)
        assertNull(bell.state.panel)
    }

    @Test
    fun `Cancel and Back both leave the options for the list`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.showOptions(DOORBELL)
        bell.state.bell.choose(NotificationOption.Cancel)
        assertEquals(HeaderPanel.Notifications(AccessRoute.List, focusKey = DOORBELL.key), bell.state.panel)

        bell.state.bell.showOptions(DOORBELL)
        assertEquals(BackStep.ClosePanel, bell.state.onBack())
        assertEquals(HeaderPanel.Notifications(AccessRoute.List, focusKey = DOORBELL.key), bell.state.panel)
        assertEquals(emptyList<List<String>>(), bell.notifications.dismissed)
    }

    @Test
    fun `Back on the list closes the panel and returns to the bell`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)

        assertEquals(BackStep.ClosePanel, bell.state.onBack())

        assertNull(bell.state.panel)
        assertSame(bell.state.header.notifications, bell.state.focus.pending?.requester)
    }

    @Test
    fun `Clear all cancels everything listed`() {
        val bell = Bell(items = listOf(DOORBELL, PARCEL))
        bell.state.onHeaderOk(HeaderItem.Notifications)

        bell.state.bell.dismissAll()

        assertEquals(listOf(listOf(DOORBELL.key, PARCEL.key)), bell.notifications.dismissed)
    }

    @Test
    fun `Clear all over an empty list asks nothing of the system`() {
        val bell = Bell(items = emptyList())
        bell.state.onHeaderOk(HeaderItem.Notifications)

        bell.state.bell.dismissAll()

        assertEquals(emptyList<List<String>>(), bell.notifications.dismissed)
    }

    @Test
    fun `the access screen opens from the card, and says so when it cannot`() {
        val bell = Bell(granted = false, route = AccessRoute.Detail)
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.openAccess()
        assertEquals(listOf(AccessRoute.Detail), bell.notifications.accessOpened)
        assertNull(bell.state.toast.message)

        bell.notifications.accessOpens = false
        bell.state.bell.openAccess()
        assertEquals(bell.text(R.string.tv_toast_notification_access_failed), bell.state.toast.message?.text)
    }

    @Test
    fun `a TV without an access screen offers none`() {
        val bell = Bell(granted = false, route = null)
        bell.state.onHeaderOk(HeaderItem.Notifications)

        bell.state.bell.openAccess()

        assertNull((bell.state.panel as HeaderPanel.Notifications).access)
        assertEquals(emptyList<AccessRoute>(), bell.notifications.accessOpened)
    }

    @Test
    fun `the access is followed live, the badge with it`() {
        val bell = Bell(items = listOf(DOORBELL))
        assertEquals(1, bell.state.bell.current.badge?.count)

        bell.shade.value = NotificationShade(granted = false)

        assertNull(bell.state.bell.current.badge)
    }

    @Test
    fun `Home and leaving the screen close the panel`() {
        val bell = Bell()
        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.onHomePressed()
        assertNull(bell.state.panel)

        bell.state.onHeaderOk(HeaderItem.Notifications)
        bell.state.bell.showOptions(DOORBELL)
        bell.state.onStop(interactive = true)
        assertNull(bell.state.panel)
    }

    @Test
    fun `the bell's hint says what OK does`() {
        val bell = Bell()

        val hints = headerHintsOf(HeaderItem.Notifications, TvPage.Home, bell.home.actions)

        assertEquals(bell.text(R.string.tv_header_hint_notifications), hints.first().label)
    }

    @Test
    fun `the first row of the settings opens the system's own`() {
        val bell = Bell()

        bell.state.openSystemSettings()

        assertEquals(listOf("Settings"), bell.home.actions.launched)
        assertNull(bell.state.toast.message)
    }

    @Test
    fun `system settings that do not open say so`() {
        val state = TvHomeStateFixture.home()

        state.openSystemSettings()

        assertEquals("${R.string.tv_toast_system_settings_failed}", state.toast.message?.text)
    }

    private class Bell(
        granted: Boolean = true,
        items: List<TvNotification> = listOf(DOORBELL),
        route: AccessRoute? = AccessRoute.List,
    ) {
        val notifications = FakeNotifications(route, NotificationShade(granted, connected = granted, items = items))
        val shade get() = notifications.state
        val home = LauncherHome()
        val state = TvHomeState(
            mutableStateOf(emptyList()),
            mutableStateOf(StoredDock(emptyList())),
            home.actions,
            mutableStateOf(TvPage.Home),
            mutableStateOf(NewsKeyStatus.Usable),
            notifications,
        )

        fun text(id: Int): String = home.actions.string(id)
    }

    private class FakeNotifications(private val route: AccessRoute?, shade: NotificationShade) : NotificationSource {
        val state = mutableStateOf(shade)
        var refreshes = 0
        var result = OpenResult.Opened
        var accessOpens = true
        val opened = mutableListOf<String>()
        val dismissed = mutableListOf<List<String>>()
        val accessOpened = mutableListOf<AccessRoute>()

        override val shade: NotificationShade get() = state.value

        override fun refresh() {
            refreshes++
        }

        override fun accessRoute(): AccessRoute? = route

        override fun openAccess(route: AccessRoute): Boolean {
            if (accessOpens) accessOpened += route
            return accessOpens
        }

        override fun open(key: String): OpenResult {
            opened += key
            return result
        }

        override fun dismiss(keys: List<String>) {
            dismissed += keys
        }
    }

    private companion object {
        val DOORBELL = posted("doorbell", at = 3)
        val PLAYING = posted("playing", at = 2, ongoing = true)
        val PARCEL = posted("parcel", at = 1)
    }
}
