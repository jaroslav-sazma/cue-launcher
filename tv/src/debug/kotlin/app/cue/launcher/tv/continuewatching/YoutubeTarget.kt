package app.cue.launcher.tv.continuewatching

import android.content.Context
import java.io.File

// Debug only: a package name written into files/youtube-target.txt through run-as is followed in
// YouTube's place, for a stand-in on the emulator, where YouTube does not play. A helper already
// running keeps its target until it is started again. Links still open YouTube. Without the file it
// is YouTube.
internal fun youtubeTargetOverride(context: Context): String? =
    File(context.filesDir, OVERRIDE_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

private const val OVERRIDE_FILE = "youtube-target.txt"
