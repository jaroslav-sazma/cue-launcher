package app.cue.launcher.system.watch

import android.app.Application
import android.net.Uri
import android.util.Log
import app.cue.launcher.data.scenario.DEFAULT_SURFACES
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.ScenarioRepository
import app.cue.launcher.wearcontract.WearPaths
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class WatchRemovalPlan(val deleted: List<Scenario>, val phoneOnly: List<Scenario>)

fun watchRemovalPlan(all: List<Scenario>): WatchRemovalPlan = WatchRemovalPlan(
    deleted = all.filter { it.showsOnWatch && !it.showsOnPhone },
    phoneOnly = all.filter { it.showsOnWatch && it.showsOnPhone }.map { it.copy(surfaces = DEFAULT_SURFACES) },
)

interface WatchRemovalSteps {

    suspend fun scenarios(): List<Scenario>

    suspend fun delete(id: String)

    suspend fun update(scenarios: List<Scenario>)

    fun disarm()

    fun forgetPuts()

    suspend fun deleteContent()

    suspend fun forgetSeen()
}

// Run under the lock every publication takes, so none puts anything in between. The flag goes last:
// a removal that dies halfway leaves the watch seen and the button there, and every step is safe to
// run again. The scenarios are read again here, so the plan the dialog showed cannot delete what
// changed since.
suspend fun removeWatch(steps: WatchRemovalSteps): WatchRemovalPlan {
    val plan = watchRemovalPlan(steps.scenarios())
    plan.deleted.forEach { steps.delete(it.id) }
    if (plan.phoneOnly.isNotEmpty()) steps.update(plan.phoneOnly)
    steps.disarm()
    steps.forgetPuts()
    steps.deleteContent()
    steps.forgetSeen()
    return plan
}

@Suppress("LongParameterList")
@SingleIn(AppScope::class)
@Inject
class WatchRemoval(
    private val application: Application,
    private val processScope: CoroutineScope,
    private val repository: ScenarioRepository,
    private val seen: WatchSeen,
    private val wakes: WatchWakes,
    private val memory: WatchPutFile,
    private val dismissals: WatchDismissals,
    private val mirror: WatchMirror,
) {

    fun plans(): Flow<WatchRemovalPlan> = repository.observeScenarios().map(::watchRemovalPlan)

    // In the process's scope: leaving the screen must not stop it halfway.
    suspend fun remove(): WatchRemovalPlan = processScope.async { mirror.removing { removeWatch(steps) } }.await()

    private val steps = object : WatchRemovalSteps {
        override suspend fun scenarios(): List<Scenario> = repository.scenarios()

        override suspend fun delete(id: String) {
            repository.delete(id)
        }

        // Not saveAll: its upsert would bring back a scenario deleted meanwhile, which update skips.
        override suspend fun update(scenarios: List<Scenario>) {
            repository.update(scenarios)
        }

        override fun disarm() = wakes.disarmAll()

        override fun forgetPuts() {
            memory.forget()
            dismissals.forget()
        }

        // The watch drops what it stored once it learns the item is gone, now or when it next
        // connects. Without Play services there is nothing to delete.
        @Suppress("TooGenericExceptionCaught")
        override suspend fun deleteContent() {
            try {
                val uri = Uri.Builder().scheme(PutDataRequest.WEAR_URI_SCHEME).path(WearPaths.CONTENT).build()
                val deleted = withTimeoutOrNull(DELETE_TIMEOUT_MILLIS) {
                    Wearable.getDataClient(application).deleteDataItems(uri).await()
                }
                Log.i(WATCH_TAG, "Content deleted: ${deleted ?: "timed out"}")
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                Log.i(WATCH_TAG, "The content was not deleted: ${cause.javaClass.simpleName}")
            }
        }

        override suspend fun forgetSeen() = seen.forget()
    }

    private companion object {
        const val DELETE_TIMEOUT_MILLIS = 3_000L
    }
}
