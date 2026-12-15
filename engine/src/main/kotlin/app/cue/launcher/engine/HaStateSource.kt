package app.cue.launcher.engine

import app.cue.launcher.data.ha.HaIconAttributes
import app.cue.launcher.data.ha.HaIconTable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// unavailable holds what Home Assistant answered for an entity it has no state for, unavailable or
// unknown, which values leaves out. pending are the entities not answered for yet in this reading;
// it empties once the read lands, fails or takes too long, and stays empty while Home Assistant is
// not set up.
data class HaTileStates(
    val values: Map<String, String> = emptyMap(),
    val unavailable: Map<String, String> = emptyMap(),
    val pending: Set<String> = emptySet(),
)

interface HaStateSource {

    fun observeStates(entities: Set<String>): Flow<Map<String, String>>

    // The same reading for the tiles, which also tell an entity still awaited from one that has no
    // state. iconEntities are those an icon is drawn for, whose icon attributes the reading keeps
    // (observeAttributes); no other entity's are.
    fun observeTileStates(entities: Set<String>, iconEntities: Set<String> = emptySet()): Flow<HaTileStates> =
        observeStates(entities).map(::HaTileStates)

    // A condition's states. The first value is whatever was read last, however long ago, so a tile the
    // condition holds up does not drop out on every return to the home screen and come back once the
    // read lands; from the read on, an entity it did not return is unknown.
    fun observeGate(entities: Set<String>): Flow<Map<String, String>>

    // The same for an event, which waits a bounded time for the read instead of trusting an old value.
    fun observeGateForEvent(entities: Set<String>): Flow<Map<String, String>>

    // What came with the states observeStates reads; it reads nothing of its own.
    fun observeAttributes(entities: Set<String>): Flow<Map<String, HaIconAttributes>> = flowOf(emptyMap())

    // Emits at once, the table on disk or null, and once more if it had to be read again.
    fun observeIcons(domains: Set<String>): Flow<HaIconTable?> = flowOf(null)

    fun refresh()

    fun nudge()

    companion object {

        val NONE: HaStateSource = object : HaStateSource {
            override fun observeStates(entities: Set<String>): Flow<Map<String, String>> =
                flowOf(emptyMap())

            override fun observeGate(entities: Set<String>): Flow<Map<String, String>> = flowOf(emptyMap())

            override fun observeGateForEvent(entities: Set<String>): Flow<Map<String, String>> =
                flowOf(emptyMap())

            override fun refresh() = Unit

            override fun nudge() = Unit
        }
    }
}
