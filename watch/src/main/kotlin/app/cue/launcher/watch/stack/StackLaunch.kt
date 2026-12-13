package app.cue.launcher.watch.stack

import android.content.Context
import android.content.Intent
import app.cue.launcher.watch.MainActivity

// The stack opens at its first card, from the launcher and the widget alike; the nonce tells a
// repeated opening from the last, so a stack already open scrolls back to the top.
data class StackRequest(val nonce: Int)

object StackLaunch {

    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}
