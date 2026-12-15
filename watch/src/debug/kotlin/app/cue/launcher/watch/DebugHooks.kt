package app.cue.launcher.watch

import android.content.Context
import com.google.android.gms.wearable.Node
import java.io.File

// DEBUG BUILDS ONLY — the release source set has a twin that always answers null. On a watch
// emulator paired with no phone, a file files/debug_phone_in_range written with run-as makes the
// widget and the stack take the phone as present, so layouts can be checked from a content written
// the same way (CONTRIBUTING.md, "The watch widget").
object DebugHooks {

    fun phoneInRange(context: Context): Boolean? =
        if (File(context.filesDir, FORCE_FILE).exists()) true else null

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    fun phoneNodes(context: Context): List<Node> = emptyList()

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter")
    suspend fun phoneAnswer(context: Context, path: String, request: ByteArray): ByteArray? = null

    private const val FORCE_FILE = "debug_phone_in_range"
}
