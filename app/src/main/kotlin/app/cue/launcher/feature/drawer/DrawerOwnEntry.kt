package app.cue.launcher.feature.drawer

import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.system.HomeRoleStatus
import app.cue.launcher.system.ownMainActivity

// Launched from its own drawer, the default home would only come back to the screen the drawer is
// opened from, so there its icon opens the settings. Everywhere else — another launcher, the store,
// a shortcut on the home screen — and while Cue: is only being tried out, it is launched as usual.
// The profile counts: Cue: in a work profile is another installation. The class counts too: the
// reader is the same package's other app and opens as itself.
internal fun opensLauncherSettings(
    component: ComponentRef,
    ownPackage: String,
    ownSerial: Long,
    roleStatus: HomeRoleStatus,
): Boolean = roleStatus == HomeRoleStatus.HELD &&
    component.packageName == ownPackage &&
    ownMainActivity(component.className) &&
    component.userSerial == ownSerial
