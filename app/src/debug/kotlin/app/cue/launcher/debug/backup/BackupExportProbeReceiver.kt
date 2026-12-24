package app.cue.launcher.debug.backup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.cue.launcher.CueApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Debug builds only, in the launcher's process, and only the shell may send it (see the debug
// manifest): reads the whole configuration as Backups' export does, the reader's part through its
// bridge, and writes nothing, so scripts/background-audit.sh --reader can export with the reader not
// on screen.
//   adb shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.debug.backup.BackupExportProbeReceiver
class BackupExportProbeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val graph = (context.applicationContext as CueApplication).graph
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val export = graph.configBackup.read()
                val reader = export.config.reader
                Log.i(
                    TAG,
                    "export read: reader ${if (reader == null) "absent" else "with ${reader.feeds.size} sources " +
                        "and ${reader.tabs.size} tabs"}, left out=${export.readerLeftOut}",
                )
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "CueBackupProbe"
    }
}
