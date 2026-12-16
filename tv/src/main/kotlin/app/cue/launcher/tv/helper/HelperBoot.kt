package app.cue.launcher.tv.helper

import android.app.Application
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.home.isMainProfile
import app.cue.launcher.tv.settings.TvSettingsRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

// The helper's one boot path (design §4.5). Declared disabled; enabled only while YouTube is on in the
// main profile, so without it nothing wakes the launcher at boot. The home switch's service is the
// system's to start.
class HelperBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        WorkManager.getInstance(context).enqueueUniqueWork(
            HelperBootWorker.NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<HelperBootWorker>().build(),
        )
    }
}

internal fun bootReceiverEnabled(mainProfile: Boolean, youtube: Boolean): Boolean = mainProfile && youtube

// Seconds to wait before each further attempt, about 90 in all: on a slow TV adbd and the Keystore
// may not be ready for a while after boot. Null when retrying cannot help: a key the TV refused
// needs the user's Try again, never a dialog the launcher raises on its own.
internal fun bootRetryDelayMillis(attempt: Int, outcome: HelperStart): Long? {
    val retryable = when (outcome) {
        HelperStart.Started -> false
        HelperStart.Silent -> true
        is HelperStart.NoLink -> outcome.state == AdbLinkState.DebuggingOff || outcome.state == AdbLinkState.Failed
    }
    return BOOT_RETRY_MILLIS.getOrNull(attempt)?.takeIf { retryable }
}

private val BOOT_RETRY_MILLIS = listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L)

// Short and one-off: reads the switches, starts the helper by signature only, and ends.
@Suppress("LongParameterList") // WorkManager's two, then what a start reaches
@AssistedInject
class HelperBootWorker(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val settings: TvSettingsRepository,
    private val adb: AdbLink,
    private val link: HelperLink,
    private val build: HelperBuild,
    private val receiver: BootReceiverSwitch,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val starter = HelperStarter.of(adb, link, build)
        HelperBoot(settings, link, starter::start, receiver) { what, failure ->
            Log.w(TAG, "$what (${failure.javaClass.simpleName})")
        }
            .run(applicationContext.isMainProfile())
        return Result.success()
    }

    @AssistedFactory
    fun interface Factory {
        fun create(context: Context, params: WorkerParameters): HelperBootWorker
    }

    companion object {
        const val NAME = "helper-boot"
        private const val TAG = "CueTvHelperBoot"
    }
}

// An unreadable store starts nothing; the receiver stays as it is until a screen reads it.
internal class HelperBoot(
    private val settings: TvSettingsRepository,
    private val helper: HelperControl,
    private val start: suspend () -> HelperStart,
    private val receiver: BootSwitch,
    private val warn: (String, IOException) -> Unit,
) {
    suspend fun run(main: Boolean) {
        youtubeOrNull()?.let { receiver.follow(bootReceiverEnabled(main, it)) }
        if (main) startWithRetries()
    }

    private suspend fun youtubeOrNull(): Boolean? = try {
        settings.youtubeResume.first()
    } catch (failure: IOException) {
        null.also { warn("The switch could not be read", failure) }
    }

    // Every attempt reads the switch first: switched off during the retries, it ends them.
    private suspend fun startWithRetries() {
        var attempt = 0
        while (!helper.running && youtubeOrNull() == true) {
            val wait = bootRetryDelayMillis(attempt++, start()) ?: break
            delay(wait)
        }
    }
}

fun interface BootSwitch {
    suspend fun follow(enabled: Boolean)
}

// The read and the write in one turn: a screen's switch and the boot worker may follow at once.
@SingleIn(AppScope::class)
@Inject
class BootReceiverSwitch(private val application: Application) : BootSwitch {
    private val turn = Mutex()

    override suspend fun follow(enabled: Boolean) = turn.withLock { apply(enabled) }

    private suspend fun apply(enabled: Boolean) = withContext(Dispatchers.IO) {
        val component = ComponentName(application, HelperBootReceiver::class.java)
        val packages = application.packageManager
        val wanted = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        if (packages.getComponentEnabledSetting(component) != wanted) {
            packages.setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)
        }
    }
}
