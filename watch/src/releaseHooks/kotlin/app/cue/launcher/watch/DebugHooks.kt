package app.cue.launcher.watch

import android.content.Context

// The release twin of the debug build's DebugHooks: nothing is ever overridden.
object DebugHooks {

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    fun phoneInRange(context: Context): Boolean? = null
}
