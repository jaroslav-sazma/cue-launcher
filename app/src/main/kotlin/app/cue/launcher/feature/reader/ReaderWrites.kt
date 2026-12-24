package app.cue.launcher.feature.reader

import app.cue.launcher.R
import app.cue.launcher.data.reader.ReaderLog
import app.cue.launcher.designsystem.FlashState
import app.cue.launcher.system.reader.PlatformReaderLog
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

// Trap: a write the user started fails only on a full or broken storage, and its exception would end
// the process from the screen's scope; it is logged and told instead, and null stands for it. The
// write runs to its end even if the screen goes meanwhile.
@Suppress("TooGenericExceptionCaught")
internal suspend fun <T> FlashState.write(log: ReaderLog = PlatformReaderLog, block: suspend () -> T): T? = try {
    withContext(NonCancellable) { block() }
} catch (e: CancellationException) {
    throw e
} catch (e: RuntimeException) {
    log.warn("A reader write failed", e)
    show(R.string.reader_write_failed, error = true)
    null
}
