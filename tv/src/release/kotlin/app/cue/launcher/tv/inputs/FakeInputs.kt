package app.cue.launcher.tv.inputs

import android.content.Context

// The release build always reads the TV's own inputs; only the debug build can be handed fake ones.
@Suppress("UnusedParameter", "FunctionOnlyReturningConstant")
internal fun fakeInputsOverride(context: Context): List<TvInput>? = null
