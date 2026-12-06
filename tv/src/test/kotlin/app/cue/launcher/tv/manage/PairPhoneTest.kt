package app.cue.launcher.tv.manage

import androidx.datastore.core.DataStore
import app.cue.launcher.tv.settings.SealedSecret
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class PairPhoneTest {

    @Test
    fun `a full profile turns a phone away and leaves the code on screen`() = runTest {
        val store = ManageStore(MemoryStore(ManageState(phones = List(MAX_PAIRED_PHONES) { phone("p$it") })))
        val code = PairingCode().apply { open() }
        val secret = checkNotNull(code.current())
        var built = false

        val result = pairPhone(code, store, secret) { phone("new").also { built = true } }

        assertEquals(PairResult.Full, result)
        assertArrayEquals(secret, code.current())
        assertFalse(built)
        assertEquals(MAX_PAIRED_PHONES, store.current().phones.size)
    }

    @Test
    fun `a phone with room pairs and uses the code up, and a used code pairs nobody`() = runTest {
        val store = ManageStore(MemoryStore(ManageState(phones = List(MAX_PAIRED_PHONES - 1) { phone("p$it") })))
        val code = PairingCode().apply { open() }
        val secret = checkNotNull(code.current())

        assertEquals(PairResult.Paired("new"), pairPhone(code, store, secret) { phone("new") })
        assertFalse(secret.contentEquals(code.current()))
        assertEquals(PairResult.Full, pairPhone(code, store, checkNotNull(code.current())) { phone("more") })

        store.removePhone("p0")
        assertEquals(PairResult.Expired, pairPhone(code, store, secret) { phone("again") })
        assertEquals(PairResult.Failed, pairPhone(code, store, checkNotNull(code.current())) { null })
    }

    private fun phone(id: String) = PairedPhone(id, "Phone $id", SealedSecret("iv", "data"), pairedAt = 0)

    private class MemoryStore(initial: ManageState) : DataStore<ManageState> {
        private val state = MutableStateFlow(initial)

        override val data: Flow<ManageState> = state

        override suspend fun updateData(transform: suspend (t: ManageState) -> ManageState): ManageState =
            transform(state.value).also { state.value = it }
    }
}
