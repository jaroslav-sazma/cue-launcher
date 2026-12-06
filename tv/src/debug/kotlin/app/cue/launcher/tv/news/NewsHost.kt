package app.cue.launcher.tv.news

import android.content.Context
import java.io.File

// Debug only: a base URL written into files/news-host.txt (through run-as, see CONTRIBUTING.md)
// sends the refresh to a mock server instead of the real API. Without the file it is the real one.
internal fun newsBaseUrlOverride(context: Context): String? =
    File(context.filesDir, OVERRIDE_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

private const val OVERRIDE_FILE = "news-host.txt"
