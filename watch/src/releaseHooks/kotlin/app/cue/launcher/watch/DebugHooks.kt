package app.cue.launcher.watch

import android.content.Context
import com.google.android.gms.wearable.Node

// The release twin of the debug build's DebugHooks: nothing is ever overridden.
@Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
object DebugHooks {

    fun phoneInRange(context: Context): Boolean? = null

    fun phoneNodes(context: Context): List<Node> = emptyList()

    suspend fun phoneAnswer(context: Context, path: String, request: ByteArray): ByteArray? = null
}
