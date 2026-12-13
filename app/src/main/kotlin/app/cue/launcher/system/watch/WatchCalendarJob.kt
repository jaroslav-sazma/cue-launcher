package app.cue.launcher.system.watch

import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import app.cue.launcher.CueApplication
import app.cue.launcher.system.logUnexpected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Scheduled only while a connected watch shows a calendar_event scenario, with a trigger on the
// calendar's content: a change runs one short step that reads the calendar over the watch's range
// and puts the content again, leaving the next trigger behind unless the wake was switched off.
class WatchCalendarJob : JobService() {

    private var work: Job? = null

    @Suppress("TooGenericExceptionCaught")
    override fun onStartJob(params: JobParameters): Boolean {
        val graph = (applicationContext as? CueApplication)?.graph ?: return false
        work = graph.processScope.launch {
            try {
                withTimeoutOrNull(BUDGET_MS) { graph.watchMirror.publish(WatchTrigger.CALENDAR) }
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                logUnexpected(WATCH_TAG, "The calendar's change was not sent to the watch", cause)
            } finally {
                // Scheduling the same job stops the one running, so the next trigger is left once the
                // work is done, yet before the run finishes: the system carries the changes it saw
                // meanwhile over to the next job.
                graph.watchWakes.rescheduleCalendarIfArmed()
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        Log.i(WATCH_TAG, "Calendar job stopped: ${params.stopReason}")
        work?.cancel()
        return false
    }

    private companion object {
        const val BUDGET_MS = 8_000L
    }
}
