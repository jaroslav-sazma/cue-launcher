package app.cue.launcher.system.ha

import app.cue.launcher.data.ha.HaIconAttributes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class HaIconAttributeStoreTest {

    private val instance = MutableStateFlow<String?>(HOME)

    private var disk: HaStoredAttributes? = null

    private var writes = 0

    private var inUse: Set<String>? = null

    private fun store(saving: suspend () -> Unit = {}) = HaIconAttributeStore(
        instance = instance,
        load = { disk },
        save = {
            saving()
            disk = it
            writes++
        },
        inUse = { inUse },
    )

    @Test
    fun `what was read is there for the next process`() = runTest {
        store().remember(HOME, mapOf(GATE to gate))

        assertEquals(mapOf(GATE to gate), store().stored())
        assertEquals(mapOf(GATE to gate), store().observe(setOf(GATE, LOCK)).first())
    }

    @Test
    fun `the same attributes again write nothing`() = runTest {
        val store = store()
        store.remember(HOME, mapOf(GATE to gate))
        store.remember(HOME, mapOf(GATE to gate))

        assertEquals(1, writes)
    }

    @Test
    fun `another instance starts empty and the old file goes`() = runTest {
        store().remember(HOME, mapOf(GATE to gate))
        instance.value = "office"

        assertEquals(emptyMap<String, HaIconAttributes>(), store().stored())
        assertNull(disk)
    }

    @Test
    fun `an answer read under the old instance never lands under the new one`() = runTest {
        val store = store()
        val readUnder = store.instance()
        instance.value = "office"

        store.remember(readUnder, mapOf(GATE to gate))

        assertNull(disk)
        assertEquals(emptyMap<String, HaIconAttributes>(), store.stored())
    }

    @Test
    fun `a disconnect leaves nothing behind`() = runTest {
        val store = store()
        store.remember(HOME, mapOf(GATE to gate))
        instance.value = null

        assertEquals(emptyMap<String, HaIconAttributes>(), store.observe(setOf(GATE)).first())
        store.remember(store.instance(), mapOf(LOCK to HaIconAttributes()))
        assertNull(disk)
    }

    @Test
    fun `clearing removes the file`() = runTest {
        val store = store()
        store.remember(HOME, mapOf(GATE to gate))

        store.clear()

        assertNull(disk)
        assertEquals(emptyMap<String, HaIconAttributes>(), store.stored())
    }

    @Test
    fun `an entity no scenario draws an icon for any more goes with the next write`() = runTest {
        val store = store()
        store.remember(HOME, mapOf(GATE to gate, LOCK to HaIconAttributes()))
        inUse = setOf(GATE)

        store.remember(HOME, mapOf(LIGHT to HaIconAttributes()))

        assertEquals(mapOf(GATE to gate, LIGHT to HaIconAttributes()), disk?.attributes)
    }

    @Test
    fun `a write whose caller is cancelled still leaves the file and the readers agreeing`() = runTest {
        val saving = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val store = store {
            started.complete(Unit)
            saving.await()
        }
        val writer = launch { store.remember(HOME, mapOf(GATE to gate)) }
        started.await()

        writer.cancel()
        saving.complete(Unit)
        writer.join()

        assertEquals(mapOf(GATE to gate), disk?.attributes)
        assertEquals(mapOf(GATE to gate), store.observe(setOf(GATE)).first())
    }

    private companion object {

        const val HOME = "home"

        const val GATE = "cover.gate"

        const val LOCK = "lock.front_door"

        const val LIGHT = "light.kitchen"

        val gate = HaIconAttributes(deviceClass = "gate")
    }
}
