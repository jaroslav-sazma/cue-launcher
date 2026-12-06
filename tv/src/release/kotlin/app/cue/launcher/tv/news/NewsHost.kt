package app.cue.launcher.tv.news

import android.content.Context

// The release build always talks to the real API; only the debug build can be pointed elsewhere.
@Suppress("UnusedParameter", "FunctionOnlyReturningConstant")
internal fun newsBaseUrlOverride(context: Context): String? = null
