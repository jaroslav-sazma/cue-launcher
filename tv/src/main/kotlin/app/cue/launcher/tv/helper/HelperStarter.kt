package app.cue.launcher.tv.helper

import android.app.Application
import android.content.pm.PackageManager
import app.cue.launcher.tv.adb.AdbLink
import app.cue.launcher.tv.adb.AdbLinkState
import app.cue.launcher.tv.adb.ExecOutcome
import app.cue.launcher.tv.continuewatching.youtubeTargetOf
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// This build as the helper must know it: names from the running package, never from the source, so
// the debug build's helper is its own.
@SingleIn(AppScope::class)
@Inject
class HelperBuild(private val application: Application) {
    private val info by lazy {
        application.packageManager.getPackageInfo(
            application.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
        )
    }

    internal val identity: HelperIdentity
        get() = HelperIdentity(HelperProtocol.VERSION, info.longVersionCode, info.lastUpdateTime)

    // Null when the package's signers cannot be read, or its path is not one the shell takes as is.
    internal fun command(): String? {
        val signers = info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }?.takeIf { it.isNotEmpty() }
            ?: return null
        val packageName = application.packageName
        val args = HelperArgs(
            packageName,
            HelperProtocol.authority(packageName),
            signingDigestOf(signers),
            identity,
            youtubeTargetOf(application),
        )
        return helperStartCommand(application.applicationInfo.sourceDir, HelperMain::class.java.name, args)
    }
}

internal sealed interface HelperStart {
    data object Started : HelperStart

    // adbd took the command, but no hello followed.
    data object Silent : HelperStart

    data class NoLink(val state: AdbLinkState) : HelperStart
}

// Starts the helper over adbd, signature only, and waits for its hello. Only the main profile calls
// it: the one whose adb key the TV can approve.
internal class HelperStarter(
    private val adb: AdbLink,
    private val helper: HelperControl,
    private val command: suspend () -> String?,
    private val helloMillis: Long = HELLO_MILLIS,
) {
    suspend fun start(): HelperStart {
        helper.starting()
        var outcome: HelperStart = HelperStart.Silent
        try {
            val line = command() ?: return HelperStart.NoLink(AdbLinkState.Failed).also { outcome = it }
            outcome = when (val run = adb.exec(line)) {
                is ExecOutcome.Unavailable -> HelperStart.NoLink(run.state)
                is ExecOutcome.Done -> if (helper.awaitRunning(helloMillis)) HelperStart.Started else HelperStart.Silent
            }
            return outcome
        } finally {
            if (outcome != HelperStart.Started) helper.startFailed()
        }
    }

    companion object {
        const val HELLO_MILLIS = 5_000L

        fun of(adb: AdbLink, helper: HelperControl, build: HelperBuild) =
            HelperStarter(adb, helper, { withContext(Dispatchers.IO) { build.command() } })
    }
}
