package app.cue.launcher.tv.manage

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import app.cue.launcher.tv.settings.SealedSecret
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

// The phones paired with this profile and the parent PIN that guards its code. Like every app file
// it is kept per Android user, so each TV profile pairs its own phones.
@Serializable
data class ManageState(
    val phones: List<PairedPhone> = emptyList(),
    val pin: StoredPin? = null,
    // "Code without PIN": a child's profile then shows the code as any other does.
    val pinOff: Boolean = false,
    val pinFailures: Int = 0,
    // The lock's start on the time since boot (PinGate), and its length; 0 without one.
    val pinLockStart: Long = 0,
    val pinLockMillis: Long = 0,
    // The listener's last port, bound again first so a phone finds the TV where it left it.
    val port: Int? = null,
)

// key is the pair key sealed under the Keystore, base64 inside.
@Serializable
data class PairedPhone(val id: String, val name: String, val key: SealedSecret, val pairedAt: Long)

@Serializable
data class StoredPin(val salt: String, val mac: String)

@SingleIn(AppScope::class)
@Inject
class ManageStore(private val store: DataStore<ManageState>) {

    val state: Flow<ManageState> = store.data

    val phones: Flow<List<PairedPhone>> = store.data.map { it.phones }.distinctUntilChanged()

    suspend fun current(): ManageState = store.data.first()

    suspend fun update(edit: (ManageState) -> ManageState): ManageState = store.updateData(edit)

    // False when the profile already has as many phones as it takes; nothing is stored then.
    suspend fun addPhone(phone: PairedPhone): Boolean {
        var added = false
        store.updateData { state ->
            if (state.phones.size >= MAX_PAIRED_PHONES) {
                state
            } else {
                added = true
                state.copy(phones = state.phones + phone)
            }
        }
        return added
    }

    suspend fun removePhone(id: String) {
        store.updateData { state -> state.copy(phones = state.phones.filterNot { it.id == id }) }
    }

    suspend fun rememberPort(port: Int) {
        store.updateData { if (it.port == port) it else it.copy(port = port) }
    }
}

// Every connection tries each paired phone's key on its first record, so the list stays short.
const val MAX_PAIRED_PHONES = 8

internal object ManageStateSerializer : Serializer<ManageState> {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: ManageState = ManageState()

    override suspend fun readFrom(input: InputStream): ManageState =
        try {
            json.decodeFromString<ManageState>(input.readBytes().decodeToString())
        } catch (cause: SerializationException) {
            throw CorruptionException("Could not read the paired phones", cause)
        }

    override suspend fun writeTo(t: ManageState, output: OutputStream) {
        output.write(json.encodeToString(t).encodeToByteArray())
    }
}
