package app.cue.launcher.tv.manage

import android.content.Context
import java.io.File

// Debug only: while the code is on screen its URI is also in files/manage-pairing.txt, which run-as
// reads, so a client on the host pairs without a camera (see CONTRIBUTING.md). Gone with the code.
internal fun publishPairingForDebug(context: Context, uri: String?) {
    val file = File(context.filesDir, PAIRING_FILE)
    if (uri == null) file.delete() else file.writeText(uri)
}

private const val PAIRING_FILE = "manage-pairing.txt"
