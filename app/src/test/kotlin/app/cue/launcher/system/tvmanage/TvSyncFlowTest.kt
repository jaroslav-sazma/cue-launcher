package app.cue.launcher.system.tvmanage

import app.cue.launcher.data.tv.PairedTv
import app.cue.launcher.data.tv.TvChip
import app.cue.launcher.data.tv.TvConfig
import app.cue.launcher.data.tv.TvConfigCodec
import app.cue.launcher.data.tv.TvSealedKey
import app.cue.launcher.data.tv.TvSyncMark
import app.cue.launcher.data.tv.TvSyncRules
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// The queue and its one contact with a TV, against a scripted TV.
class TvSyncFlowTest {

    private val base =
        TvConfig(scenes = emptyList(), dock = null, accent = "#F2EEE9", inputsRow = false, genre = null, country = null)
    private val theirs = base.copy(accent = "#A8C7FA")
    private val sealed = TvSealedKey(iv = "iv", data = "data")
    private val synced = TvSyncRules.pulled(
        PairedTv("0123456789abcdef", sealed, "10.0.2.2", 4000, "Living room", "Main profile"),
        state = null,
        version = 5,
        config = TvConfigCodec.encode(base),
        now = 1,
    )

    private class ScriptedTv(
        private val put: (JsonObject) -> JsonObject,
        private val config: TvConfig,
        private val version: Long,
    ) : TvConversation {
        val requests = ArrayList<Pair<String, JsonObject>>()

        override fun request(type: String, members: JsonObject): JsonObject {
            requests += type to members
            return when (type) {
                "config-put" -> put(members)
                "state" -> FakeTv.frame("state") { put("configVersion", version) }
                "config-get" -> FakeTv.frame("config") {
                    put("version", version)
                    put("config", TvConfigCodec.encode(config))
                }
                else -> FakeTv.error("unknown-request")
            }
        }
    }

    @Test
    fun `nothing waiting is a plain pull`() {
        val tv = ScriptedTv({ error("no put expected") }, theirs, version = 6)
        val result = TvSyncFlow.run(synced, tv, { null }, now = 2)

        assertEquals(TvSyncFlow.Push.NONE, result.push)
        assertEquals(listOf("state", "config-get"), tv.requests.map { it.first })
        assertEquals(6L, result.tv.baseVersion)
        assertEquals(theirs, result.tv.config)
        assertEquals(TvChip.SYNCED, result.tv.chip)
    }

    @Test
    fun `an edit goes as one put over the version it was made on, with the key, and is then read back`() {
        val edited = TvSyncRules.keyEntered(TvSyncRules.edited(synced, base.copy(inputsRow = true)), sealed)
        assertEquals(TvChip.PENDING, edited.chip)
        val tv = ScriptedTv({ FakeTv.frame("put-ok") { put("version", 6) } }, base.copy(inputsRow = true), version = 6)

        val result = TvSyncFlow.run(edited, tv, { "the-key" }, now = 2)

        val (type, put) = tv.requests.first()
        assertEquals("config-put", type)
        assertEquals(5L, put.getValue("ifVersion").jsonPrimitive.long)
        val news = put.getValue("config").jsonObject.getValue("news").jsonObject
        assertEquals("the-key", news.getValue("setKey").jsonPrimitive.content)
        assertFalse("keyStatus" in news)
        assertEquals(TvSyncFlow.Push.APPLIED, result.push)
        assertNull(result.tv.draft)
        assertNull(result.tv.newsKey)
        assertEquals(TvChip.SYNCED, result.tv.chip)
    }

    @Test
    fun `a conflict drops the phone's edits, reads the TV again and says so until the next edit`() {
        val edited = TvSyncRules.edited(synced, base.copy(inputsRow = true))
        val tv = ScriptedTv({ FakeTv.error("version-conflict") { put("version", 9) } }, theirs, version = 9)

        val result = TvSyncFlow.run(edited, tv, { null }, now = 2)

        assertEquals(TvSyncFlow.Push.CONFLICT, result.push)
        assertNull(result.tv.draft)
        assertEquals(theirs, result.tv.config)
        assertEquals(9L, result.tv.baseVersion)
        assertEquals(TvChip.CONFLICT, result.tv.chip)
        val pulledAgain = TvSyncRules.pulled(result.tv, null, 9, TvConfigCodec.encode(theirs), now = 3)
        assertEquals(TvChip.CONFLICT, pulledAgain.chip)
        assertEquals(TvChip.PENDING, TvSyncRules.edited(pulledAgain, theirs.copy(inputsRow = true)).chip)
    }

    @Test
    fun `a put the TV turns down is dropped the same way and marked as refused`() {
        val edited = TvSyncRules.edited(synced, base.copy(accent = "#000000"))
        val tv = ScriptedTv({ FakeTv.error("invalid-payload") }, base, version = 5)

        val result = TvSyncFlow.run(edited, tv, { null }, now = 2)

        assertEquals(TvSyncFlow.Push.REFUSED, result.push)
        assertEquals(TvChip.REFUSED, result.tv.chip)
        assertNull(result.tv.draft)
    }

    // What the phone itself can tell the TV would turn down never leaves it, and is not lost either.
    @Test
    fun `an edit the phone's own check turns down is not sent and stays, with what is wrong`() {
        val state = FakeTv.frame("state") {
            put("configVersion", 5)
            put("accents", JsonArray(listOf(JsonPrimitive("#F2EEE9"), JsonPrimitive("#A8C7FA"))))
        }
        val known = TvSyncRules.pulled(synced, state, 5, TvConfigCodec.encode(base), now = 1)
        val edited = TvSyncRules.keyEntered(
            TvSyncRules.edited(known, base.copy(accent = "#000000", dock = listOf("a.b", "a.b"))),
            sealed,
        )
        val tv = ScriptedTv({ error("no put expected") }, base, version = 5)

        val result = TvSyncFlow.run(edited, tv, { error("no key expected") }, now = 2)

        assertEquals(TvSyncFlow.Push.INVALID, result.push)
        assertEquals(setOf("dock", "accent"), result.problems.toSet())
        assertEquals(listOf("state", "config-get"), tv.requests.map { it.first })
        assertEquals(edited.draft, result.tv.draft)
        assertEquals(sealed, result.tv.newsKey)
        assertEquals(TvChip.PENDING, result.tv.chip)
    }

    @Test
    fun `an edit back to what the TV holds is no edit, and a phone the TV forgot keeps its edits`() {
        val edited = TvSyncRules.edited(synced, base.copy(inputsRow = true))
        assertEquals(TvChip.SYNCED, TvSyncRules.edited(edited, base).chip)

        val forgotten = TvSyncRules.forgotten(edited)
        assertEquals(TvChip.FORGOTTEN, forgotten.chip)
        assertTrue(forgotten.hasPending)
        assertEquals(TvSyncMark.FORGOTTEN, TvSyncRules.edited(forgotten, base.copy(dock = listOf("a.b"))).mark)
        assertEquals(TvChip.PENDING, TvSyncRules.pulled(forgotten, null, 5, TvConfigCodec.encode(base), 4).chip)
    }

    @Test
    fun `removing the key goes as removeKey and never with a key`() {
        val removing = TvSyncRules.keyRemoved(TvSyncRules.keyEntered(synced, sealed))
        val tv = ScriptedTv({ FakeTv.frame("put-ok") { put("version", 6) } }, base, version = 6)

        TvSyncFlow.run(removing, tv, { "never" }, now = 2)

        val news = tv.requests.first().second.getValue("config").jsonObject.getValue("news").jsonObject
        assertEquals("true", news.getValue("removeKey").jsonPrimitive.content)
        assertFalse("setKey" in news)
    }
}
