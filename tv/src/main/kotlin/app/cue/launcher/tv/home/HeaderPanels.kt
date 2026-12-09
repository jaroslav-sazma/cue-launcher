package app.cue.launcher.tv.home

import androidx.compose.ui.unit.Dp
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.notifications.AccessRoute
import app.cue.launcher.tv.settings.LicenseNotice
import app.cue.launcher.tv.system.ProfileInfo

enum class SettingsPage {
    Main,
    NewsKey,
    Genre,
    Country,
    Scenes,
    Manage,
    Licenses,
    ConfirmYoutube,
    ConfirmHome,
    ConfirmAutoStart,

    // The home switch's disclosure for a service that runs without the user's Confirm.
    HomeConsent,
}

enum class PanelReturn(val inHeader: Boolean) {
    Profile(inHeader = true),
    Settings(inHeader = true),
    Notifications(inHeader = true),
    Discover(inHeader = false),
}

sealed interface HeaderPanel {
    val returnTo: PanelReturn

    data class Profiles(val entries: List<ProfileEntry>) : HeaderPanel {
        override val returnTo: PanelReturn get() = PanelReturn.Profile
    }

    // cameFrom is the sub-page the main page was left for, so focus goes back to the row that opened
    // it rather than to the top. scenes and licenses are what the scenes and the licenses pages show.
    data class Settings(
        override val returnTo: PanelReturn,
        val page: SettingsPage,
        val cameFrom: SettingsPage? = null,
        val scenes: ScenesView = ScenesView(),
        val licenses: LicensesView = LicensesView(),
    ) : HeaderPanel {
        // A license's text and a switch's confirmation are read, not just chosen from.
        val width: Dp
            get() = if (licenses.reading || isConfirmation(page)) {
                TvTokens.Licenses.readingW
            } else {
                TvTokens.Size.SidePanel.w
            }

        // reading opens that license's text; the licenses page shown again keeps the one it focuses.
        fun showing(page: SettingsPage, reading: LicenseNotice?): Settings = copy(
            page = page,
            cameFrom = this.page.takeIf { page == SettingsPage.Main && this.page != SettingsPage.Main },
            scenes = ScenesView(),
            licenses = when {
                reading != null && page == SettingsPage.Licenses -> LicensesView(reading, reading = true)
                page == this.page -> LicensesView(licenses.notice)
                else -> LicensesView()
            },
        )
    }

    // access is the screen that grants notification access, null where the TV has none. With
    // options set the panel shows the options of the notification under that key instead of the
    // list. Focus goes back to focusKey, or to the row now at focusIndex once that one is gone.
    data class Notifications(
        val access: AccessRoute?,
        val options: String? = null,
        val focusKey: String? = null,
        val focusIndex: Int = 0,
    ) : HeaderPanel {
        override val returnTo: PanelReturn get() = PanelReturn.Notifications
    }
}

// notice is the license being read, or the one last read, which the list then focuses again.
data class LicensesView(val notice: LicenseNotice? = null, val reading: Boolean = false)

enum class ProfileEntry { Current, Switch, Manage, Cancel }

// "Who's watching?" (01-UX-CHOVANI.md §8). An app is not shown the TV's other profiles, so the
// panel cannot list them as the design does; it offers Google TV's own chooser instead, where the
// TV has it, and the profile settings.
internal fun profileEntries(info: ProfileInfo): List<ProfileEntry> =
    listOfNotNull(
        ProfileEntry.Current,
        ProfileEntry.Switch.takeIf { info.canSwitch },
        ProfileEntry.Manage,
        ProfileEntry.Cancel,
    )
