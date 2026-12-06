package app.cue.launcher.tv.manage

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import app.cue.launcher.tv.apps.TvApp
import app.cue.launcher.tv.apps.sortedTvApps

data class InstalledApp(val packageName: String, val label: String, val hasBanner: Boolean)

// The TV apps as a phone's editor lists them for the dock, in the Apps grid's order, each with
// whether it has a banner of its own. One read per state request, nothing kept.
fun Context.appInventory(): List<InstalledApp> {
    val activities = packageManager
        .queryIntentActivities(LEANBACK_APPS, PackageManager.ResolveInfoFlags.of(0))
        .map { it.activityInfo }
        .filter { it.packageName != packageName }
        .distinctBy { it.packageName }
    val banners = activities.associate { it.packageName to (it.bannerResource != 0) }
    val apps = activities.map { TvApp(it.packageName, it.name, it.loadLabel(packageManager).toString(), 0L) }
    return sortedTvApps(apps, resources.configuration.locales[0])
        .map { InstalledApp(it.packageName, it.label, banners[it.packageName] == true) }
}

private val LEANBACK_APPS: Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
