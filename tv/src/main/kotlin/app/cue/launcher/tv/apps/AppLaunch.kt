package app.cue.launcher.tv.apps

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.cue.launcher.tv.continuewatching.LaunchTarget
import app.cue.launcher.tv.continuewatching.startFirst
import java.net.URLEncoder

// Each returns the intent that started, or null when nothing could be, for the caller to say so
// (03-IMPLEMENTACE.md §10).
internal fun Context.launchApp(packageName: String): Intent? = open(listOf(LaunchTarget.App(packageName)))

internal fun Context.openStoreSearch(query: String = ""): Intent? = open(storeSearchTargets(query))

// The store's search, or at least the store itself when its version answers no market:// link.
internal fun storeSearchTargets(query: String): List<LaunchTarget> = listOf(
    LaunchTarget.DeepLink(STORE_SEARCH + URLEncoder.encode(query, Charsets.UTF_8)),
    LaunchTarget.App(PLAY_STORE),
)

private fun Context.open(targets: List<LaunchTarget>): Intent? = startFirst(
    targets = targets,
    deepLink = { uri -> Intent(Intent.ACTION_VIEW, Uri.parse(uri)) },
    app = ::appLaunchIntent,
)

internal fun Context.appLaunchIntent(packageName: String): Intent? =
    packageManager.getLeanbackLaunchIntentForPackage(packageName)
        ?: packageManager.getLaunchIntentForPackage(packageName)

private const val STORE_SEARCH = "market://search?q="
private const val PLAY_STORE = "com.android.vending"
