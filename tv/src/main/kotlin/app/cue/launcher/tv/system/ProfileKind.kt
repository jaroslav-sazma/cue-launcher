package app.cue.launcher.tv.system

import android.content.Context
import android.os.UserManager

// Whether this is a child's profile, for its default genre (01-UX-CHOVANI.md §14). An app cannot ask
// for the profile type, but it can read its own user restrictions, and a Google TV kids profile is
// supervised: no accounts can be added or removed in it. To be confirmed on the TCL with a kids
// profile (04-OVERENI-A-AKCEPTACE.md §1, item 9).
internal fun Context.isKidProfile(): Boolean {
    val restrictions = getSystemService(UserManager::class.java)?.userRestrictions ?: return false
    return restrictions.getBoolean(UserManager.DISALLOW_MODIFY_ACCOUNTS)
}
