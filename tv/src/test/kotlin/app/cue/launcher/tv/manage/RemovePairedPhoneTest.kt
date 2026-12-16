package app.cue.launcher.tv.manage

import androidx.datastore.core.DataStore
import app.cue.launcher.tv.settings.SealedSecret
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RemovePairedPhoneTest {

    @Test
    fun `a caller cancelled during the store's write still wipes the key and drops the sessions`() = runTest {
        val written = CompletableDeferred<Unit>()
        val data = AckedStore(ManageState(phones = listOf(phone("p1"), phone("p2"))), written)
        val store = ManageStore(data)
        val keys = PairKeyCache { listOf("p1" to ByteArray(4) { 1 }, "p2" to ByteArray(4) { 2 }) }
        keys.copies()
        val dropped = mutableListOf<String>()

        val removal = launch(start = CoroutineStart.UNDISPATCHED) { removePairedPhone("p1", store, keys, dropped::add) }
        assertEquals(listOf("p2"), data.state.value.phones.map { it.id })
        removal.cancel()
        written.complete(Unit)
        removal.join()

        assertTrue(removal.isCancelled)
        assertEquals(listOf("p2"), keys.copies().map { it.first })
        assertEquals(listOf("p1"), dropped)
    }

    private fun phone(id: String) = PairedPhone(id, "Phone $id", SealedSecret("iv", "data"), pairedAt = 0)

    // As DataStore does: the write lands at once, and the caller waits for its acknowledgement.
    private class AckedStore(initial: ManageState, private val ack: CompletableDeferred<Unit>) :
        DataStore<ManageState> {
        val state = MutableStateFlow(initial)

        override val data: Flow<ManageState> = state

        override suspend fun updateData(transform: suspend (t: ManageState) -> ManageState): ManageState {
            val next = transform(state.value).also { state.value = it }
            ack.await()
            return next
        }
    }
}
