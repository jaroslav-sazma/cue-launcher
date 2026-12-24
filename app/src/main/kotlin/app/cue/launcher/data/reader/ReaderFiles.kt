package app.cue.launcher.data.reader

import android.content.Context
import java.io.File

// Everything the reader's process ever leaves on disk. The launcher's process only asks whether any
// of it exists and never opens it.
object ReaderFiles {

    const val DATABASE = "reader.db"

    const val IMAGE_CACHE = "reader-images"

    // The suffix WebView.setDataDirectorySuffix gives the reader's process; Chromium puts its data
    // in app_webview_<suffix>.
    const val WEBVIEW_SUFFIX = "reader"

    fun everRan(context: Context): Boolean =
        context.getDatabasePath(DATABASE).exists() ||
            File(context.cacheDir, IMAGE_CACHE).exists() ||
            webViewData(context).exists()

    // The backup's transfer files, which both processes write and read (ReaderTransfer). Not a sign
    // that the reader ran: the launcher writes there before a restore starts it.
    fun transfer(context: Context): File = File(context.noBackupFilesDir, "reader-transfer")

    // There only once a WebView has run: without it there is no website data, and nothing to clear
    // that would be worth loading Chromium for.
    fun webViewData(context: Context): File = File(context.dataDir, "app_webview_$WEBVIEW_SUFFIX")
}
