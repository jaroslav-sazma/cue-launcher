package app.cue.launcher.system

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import app.cue.launcher.MainActivity
import app.cue.launcher.data.launchlog.LaunchLogRepository
import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.data.scenario.AppProfile
import app.cue.launcher.data.scenario.IconMode
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.designsystem.IconTint
import app.cue.launcher.system.reader.ReaderLink
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

@Suppress("TooManyFunctions", "LongParameterList")
@SingleIn(AppScope::class)
@Inject
class LauncherAppsRepository(
    private val application: Application,
    private val iconLoader: AppIconLoader,
    private val englishLabels: EnglishLabels,
    private val launchLog: LaunchLogRepository,
    private val processScope: CoroutineScope,
    private val reader: ReaderLink,
    val profiles: UserProfiles,
) {

    private val launcherApps: LauncherApps = application.getSystemService(LauncherApps::class.java)

    private val order = installedAppOrder()

    private val appChanges = AtomicInteger()

    private val knownSequence = AtomicInteger()

    suspend fun installedApps(): List<InstalledApp> = withContext(Dispatchers.Default) { queryApps() }

    fun observeInstalledApps(): Flow<List<InstalledApp>> =
        appListChanges()
            .map { queryApps() }
            .flowOn(Dispatchers.Default)
            .conflate()

    fun observeSearchableApps(): Flow<List<SearchableApp>> = observeStampedApps().map { it.apps }

    fun observeStampedApps(): Flow<StampedApps> =
        appListChanges()
            .transform {
                val users = launcherApps.profiles
                val stamp = AppListStamp(appChanges.get(), reader.switchCount, currentSequence(), users)
                val activities = queryActivities(users)
                val apps = activities.map { (info, serial) -> SearchableApp(info.toInstalledApp(serial)) }
                emit(StampedApps(apps, stamp))
                val named = activities.map { (info, serial) ->
                    SearchableApp(info.toInstalledApp(serial), englishLabels.labelOf(info))
                }
                emit(StampedApps(named, stamp))
            }
            .flowOn(Dispatchers.Default)
            .conflate()

    // Asked on the main thread as the drawer opens: two binder calls at most, nothing registered.
    fun isCurrent(stamp: AppListStamp<UserHandle>): Boolean = stamp.isCurrent(
        changes = appChanges.get(),
        ownSwitches = reader.switchCount,
        changedSince = { changedSince(it)?.packageNames },
        profiles = { launcherApps.profiles },
        ownPackage = application.packageName,
    )

    // Asked from 0, getChangedPackages lists every package changed since boot; from the last number
    // seen, only what is new.
    private fun currentSequence(): Int {
        val known = knownSequence.get()
        val current = changedSince(known)?.sequence ?: known
        knownSequence.accumulateAndGet(current, Math::max)
        return current
    }

    private fun changedSince(sequence: Int): ChangedSince? =
        application.packageManager.getChangedPackages(sequence)
            ?.let { ChangedSince(it.sequenceNumber, it.packageNames) }

    suspend fun shortcut(component: ComponentRef): ShortcutApp? = withContext(Dispatchers.Default) {
        val user = profiles.userOf(component.userSerial) ?: return@withContext null
        val info = activityInfo(component, user) ?: return@withContext null
        ShortcutApp(
            app = info.toInstalledApp(component.userSerial),
            icon = iconLoader.icon(
                component = component,
                load = { info.getIcon(iconLoader.densityDpi) },
                badge = badgeFor(user),
            ),
        )
    }

    suspend fun icon(component: ComponentRef): ImageBitmap? {
        val user = iconUserOf(component.userSerial)
        return iconLoader.icon(
            component = component,
            load = { user?.let { activityInfo(component, it)?.getIcon(iconLoader.densityDpi) } },
            badge = user?.let(::badgeFor),
        )
    }

    suspend fun previewIcon(
        component: ComponentRef,
        mode: IconMode,
        tint: IconTint? = null,
    ): ImageBitmap? = renderIcon(component, IconRequest(mode = mode, tint = tint))

    suspend fun surfaceIcon(component: ComponentRef, tint: IconTint): ImageBitmap? =
        renderIcon(component, IconRequest(tint = tint))

    // Tinted whatever the appearance setting says, for surfaces that hold their own colour.
    suspend fun tintedIcon(component: ComponentRef, tint: IconTint): ImageBitmap? =
        renderIcon(component, IconRequest(mode = IconMode.TINTED, tint = tint))

    private suspend fun renderIcon(component: ComponentRef, request: IconRequest): ImageBitmap? {
        val user = iconUserOf(component.userSerial)
        return iconLoader.render(
            component = component,
            request = request,
            load = { user?.let { activityInfo(component, it)?.getIcon(iconLoader.densityDpi) } },
            badge = user?.let(::badgeFor),
        )
    }

    // Icons are asked for from composition: a user not known yet is looked up off the main thread,
    // while a known one costs no hop that would hold back a cached icon.
    private suspend fun iconUserOf(userSerial: Long): UserHandle? =
        profiles.knownUserOf(userSerial)
            ?: withContext(Dispatchers.Default) { profiles.userOf(userSerial) }

    fun cachedIcon(component: ComponentRef): ImageBitmap? = iconLoader.cachedIcon(component)

    val iconRevision: StateFlow<Int> get() = iconLoader.revision

    val icons: IconAppearance get() = iconLoader.appearance

    suspend fun mainActivityOf(packageName: String, profile: AppProfile? = null): ComponentRef? =
        withContext(Dispatchers.Default) {
            val user = profiles.userFor(profile) ?: return@withContext null
            launcherApps.getActivityList(packageName, user)
                .mainOf(packageName)
                ?.componentName
                ?.toComponentRef(profiles.serialOf(user))
        }

    // A name is the same in every profile, so an app that lives only in the work profile is still
    // named rather than shown as its package.
    suspend fun labelOf(packageName: String): String? =
        withContext(Dispatchers.Default) {
            labelIn(packageName, profiles.own)
                ?: profiles.actionUsers().filterNot(profiles::isOwn).firstNotNullOfOrNull { labelIn(packageName, it) }
        }

    private fun labelIn(packageName: String, user: UserHandle): String? =
        launcherApps.getActivityList(packageName, user).mainOf(packageName)?.label?.toString()

    // The launcher's own package has two entries once the reader is on; the package stands for the
    // launcher, whatever order the manifest lists them in.
    private fun List<LauncherActivityInfo>.mainOf(packageName: String): LauncherActivityInfo? =
        if (packageName == application.packageName) {
            firstOrNull { ownMainActivity(it.componentName.className) }
        } else {
            firstOrNull()
        }

    suspend fun openAction(app: InstalledApp): TapAction.App = withContext(Dispatchers.Default) {
        TapAction.App(
            packageName = app.component.packageName,
            profile = profiles.userOf(app.component.userSerial)?.let(profiles::appProfileOf),
        )
    }

    suspend fun actionApps(): List<InstalledApp> = withContext(Dispatchers.Default) {
        val serials = profiles.actionUsers().mapTo(HashSet(), profiles::serialOf)
        // An action opens a package, which for the launcher's own is the launcher: the reader has a
        // system action of its own and is never offered here under the launcher's package.
        queryApps()
            .filter { it.component.userSerial in serials }
            .filter { standsForPackage(it.component, application.packageName) }
            .distinctBy { it.component.packageName to it.component.userSerial }
    }

    // The profiles whose packages can be asked about right now, by serial. A paused or locked
    // profile, or a private space this launcher may not see, answers every query with nothing,
    // which says nothing about whether its apps are still installed.
    suspend fun readableProfiles(): Map<Long, UserHandle> = withContext(Dispatchers.Default) {
        launcherApps.profiles.filter(profiles::isReadable).associateBy(profiles::serialOf)
    }

    // Where the installed package lives, or null once it is uninstalled. A disabled or archived app,
    // or one that hides its launcher entry, still counts as installed and keeps its places. The
    // location moves with every update, which is how an update in another profile is told apart.
    suspend fun installedLocation(packageName: String, user: UserHandle): String? =
        withContext(Dispatchers.Default) {
            try {
                val info = launcherApps.getApplicationInfo(packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES, user)
                when {
                    info.flags and ApplicationInfo.FLAG_INSTALLED != 0 -> info.sourceDir.orEmpty()
                    info.isArchived -> ARCHIVED
                    else -> null
                }
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }

    // Followed only while the launcher is on screen; what happened in between is caught up through
    // catchUpPackages when it returns. Listening comes first, once both are registered, so a catch-up
    // started on it leaves no gap a change could slip through.
    fun observePackageEvents(): Flow<PackageEvent> = callbackFlow {
        val callback = packageCallback { packageNames, user, removed ->
            if (packageNames.any { it != application.packageName }) appChanges.incrementAndGet()
            trySend(PackageEvent.Changed(packageNames, profiles.serialOf(user), removed))
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))

        val profileReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                appChanges.incrementAndGet()
                if (intent.action == Intent.ACTION_PROFILE_REMOVED) {
                    trySend(PackageEvent.ProfileRemoved(removedProfileSerial(intent)))
                }
            }
        }
        application.registerReceiver(profileReceiver, PROFILE_CHANGES, Context.RECEIVER_NOT_EXPORTED)
        send(PackageEvent.Listening)

        awaitClose {
            launcherApps.unregisterCallback(callback)
            application.unregisterReceiver(profileReceiver)
        }
    }.buffer(Channel.UNLIMITED)

    suspend fun catchUpPackages(previous: Int?): PackageCatchUp = withContext(Dispatchers.Default) {
        packageCatchUp(previous, ::changedSince)
    }

    // A changed app may bring a new icon or label. Whether its icon is still cached says nothing about
    // whether an old bitmap is on screen, so every icon is asked for again.
    fun refreshPackages(packageNames: Collection<String>, userSerial: Long) {
        if (packageNames.isEmpty()) return
        packageNames.forEach(englishLabels::forget)
        iconLoader.refreshPackages(packageNames, userSerial)
    }

    private fun packageCallback(
        onEvent: (packageNames: List<String>, user: UserHandle, removed: Boolean) -> Unit,
    ): LauncherApps.Callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) =
            onEvent(listOf(packageName), user, false)

        override fun onPackageRemoved(packageName: String, user: UserHandle) =
            onEvent(listOf(packageName), user, true)

        override fun onPackageChanged(packageName: String, user: UserHandle) =
            onEvent(listOf(packageName), user, false)

        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            onEvent(packageNames.asList(), user, false)

        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            onEvent(packageNames.asList(), user, false)
    }

    private fun removedProfileSerial(intent: Intent): Long? {
        val user = intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle::class.java) ?: return null
        return profiles.serialOf(user).takeIf { it != UNKNOWN_SERIAL }
    }

    fun launch(
        component: ComponentRef,
        sourceBounds: Rect? = null,
        fromSearch: Boolean = false,
    ): Boolean {
        val user = profiles.userOf(component.userSerial) ?: return false
        return try {
            launcherApps.startMainActivity(component.toComponentName(), user, sourceBounds, null)
            recordLaunch(component, fromSearch)
            true
        } catch (failure: ActivityNotFoundException) {
            Log.w(TAG, "Activity $component cannot be started", failure)
            false
        } catch (denied: SecurityException) {
            Log.w(TAG, "Launching $component was denied", denied)
            false
        }
    }

    fun recordLaunch(component: ComponentRef, fromSearch: Boolean) {
        processScope.launch { launchLog.record(component, fromSearch) }
    }

    suspend fun appShortcuts(component: ComponentRef): List<AppShortcut> =
        withContext(Dispatchers.Default) {
            val user = profiles.userOf(component.userSerial) ?: return@withContext emptyList()
            val offers = launcherApps.appShortcutInfos(component.packageName, user, TAG).map { info ->
                AppShortcutOffer(
                    id = info.id,

                    label = info.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                        ?: info.longLabel?.toString().orEmpty(),
                    activityClassName = info.activity?.className,
                    enabled = info.isEnabled,
                    declaredInManifest = info.isDeclaredInManifest,
                    rank = info.rank,
                )
            }
            iconMenuShortcuts(offers, component.className).map { offer ->
                AppShortcut(component = component, id = offer.id, label = offer.label)
            }
        }

    fun startShortcut(shortcut: AppShortcut, sourceBounds: Rect? = null): Boolean {
        val component = shortcut.component
        val user = profiles.userOf(component.userSerial) ?: return false
        val outcome = startShortcutOutcome(component.packageName, TAG) {
            launcherApps.startShortcut(component.packageName, shortcut.id, sourceBounds, null, user)
        }
        if (outcome == ActionOutcome.DONE) processScope.launch { launchLog.record(component) }
        return outcome == ActionOutcome.DONE
    }

    private fun badgeFor(user: UserHandle): ((Drawable) -> Drawable)? =
        if (profiles.isOwn(user)) {
            null
        } else {
            { icon -> application.packageManager.getUserBadgedIcon(icon, user) }
        }

    private fun queryApps(): List<InstalledApp> =
        launcherApps.profiles
            .flatMap { user ->
                val serial = profiles.serialOf(user)
                launcherApps.getActivityList(null, user).map { it.toInstalledApp(serial) }
            }
            .sortedWith(order)

    private fun queryActivities(users: List<UserHandle>): List<Pair<LauncherActivityInfo, Long>> =
        users.flatMap { user ->
            val serial = profiles.serialOf(user)
            launcherApps.getActivityList(null, user).map { info -> info to serial }
        }

    private fun activityInfo(component: ComponentRef, user: UserHandle): LauncherActivityInfo? =
        launcherApps.getActivityList(component.packageName, user)
            .firstOrNull { it.componentName.className == component.className }

    private fun appListChanges(): Flow<Unit> = callbackFlow {
        // Icons of a changed app are refreshed by the session's own package callback; its English
        // label is forgotten here too, so the list read next does not race that.
        val callback = packageCallback { packageNames, _, _ ->
            packageNames.forEach(englishLabels::forget)
            trySend(Unit)
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))

        val profileReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                iconLoader.clear()
                englishLabels.clear()
                trySend(Unit)
            }
        }
        application.registerReceiver(profileReceiver, PROFILE_CHANGES, Context.RECEIVER_NOT_EXPORTED)

        send(Unit)
        awaitClose {
            launcherApps.unregisterCallback(callback)
            application.unregisterReceiver(profileReceiver)
        }
    }

    private companion object {
        const val TAG = "LauncherApps"

        const val ARCHIVED = "archived"

        val PROFILE_CHANGES = IntentFilter().apply {
            addAction(Intent.ACTION_PROFILE_ADDED)
            addAction(Intent.ACTION_PROFILE_REMOVED)
            addAction(Intent.ACTION_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_PROFILE_UNAVAILABLE)
        }

        const val UNKNOWN_SERIAL = -1L
    }
}

sealed interface PackageEvent {

    data object Listening : PackageEvent

    data class Changed(val packageNames: List<String>, val userSerial: Long, val removed: Boolean) : PackageEvent

    data class ProfileRemoved(val userSerial: Long?) : PackageEvent
}

data class ShortcutApp(val app: InstalledApp, val icon: ImageBitmap?)

class StampedApps(val apps: List<SearchableApp>, val stamp: AppListStamp<UserHandle>)

internal fun ownMainActivity(className: String): Boolean = className == MainActivity::class.java.name

internal fun standsForPackage(component: ComponentRef, ownPackage: String): Boolean =
    component.packageName != ownPackage || ownMainActivity(component.className)

private fun LauncherActivityInfo.toInstalledApp(userSerial: Long): InstalledApp = InstalledApp(
    component = componentName.toComponentRef(userSerial),
    label = label.toString(),
)
