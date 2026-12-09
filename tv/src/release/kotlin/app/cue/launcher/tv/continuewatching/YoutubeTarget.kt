package app.cue.launcher.tv.continuewatching

import android.content.Context

// The release build always follows YouTube; only the debug build can be pointed at a stand-in.
@Suppress("UnusedParameter", "FunctionOnlyReturningConstant")
internal fun youtubeTargetOverride(context: Context): String? = null
