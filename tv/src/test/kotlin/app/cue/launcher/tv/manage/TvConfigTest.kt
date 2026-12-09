package app.cue.launcher.tv.manage

import androidx.datastore.core.DataStore
import app.cue.launcher.engine.WallClock
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.scenes.ManualChoice
import app.cue.launcher.tv.scenes.SceneFiles
import app.cue.launcher.tv.scenes.SceneStore
import app.cue.launcher.tv.scenes.TvScenes
import app.cue.launcher.tv.settings.ManualScene
import app.cue.launcher.tv.settings.SealedSecret
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TvConfigTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `a put over the version read applies everything at once and moves the version on`() = runTest {
        val graph = Graph(dir)
        val put = graph.config.put(0, config(scenes = listOf(scene("evening")), dock = listOf("com.netflix.ninja")))

        assertEquals(PutOutcome.Applied(1), put)
        val stored = graph.store.state.value
        assertEquals(1, stored.configVersion)
        assertEquals(listOf("com.netflix.ninja"), stored.dock)
        assertEquals(TvTokens.Accent.PALETTE[2], stored.accent)
        assertTrue(stored.inputsRow)
        assertEquals("thriller", stored.newsGenre)
        assertEquals(listOf("evening"), graph.scenes.documents().map { it.scene.id })
        val snapshot = graph.config.snapshot()
        assertEquals(1, snapshot.version)
        assertEquals("evening", snapshot.config["scenes"]!!.jsonArray.single().jsonObject["id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a put over an older version is refused whole, with the version there is now`() = runTest {
        val graph = Graph(dir)
        graph.config.put(0, config(scenes = listOf(scene("one"))))

        val stale = graph.config.put(0, config(scenes = listOf(scene("two"))))

        assertEquals(PutOutcome.Conflict(1), stale)
        assertEquals(listOf("one"), graph.scenes.documents().map { it.scene.id })
    }

    @Test
    fun `a change made on the TV moves the version, so a phone's put over it conflicts`() = runTest {
        val graph = Graph(dir)
        graph.settings.setAccent(TvTokens.Accent.PALETTE[3])
        graph.tvScenes.insert(scene("from-adb").toString())

        assertEquals(PutOutcome.Conflict(2), graph.config.put(0, config()))
        assertEquals(2, graph.config.snapshot().version)
    }

    @Test
    fun `scenes the validator turns down are reported each by index and nothing is applied`() = runTest {
        val graph = Graph(dir)
        val notTv = buildJsonObject {
            put("schemaVersion", 1)
            put("id", "phone-only")
            put("name", "Phone")
            put("conditions", JsonArray(listOf(buildJsonObject { put("type", "manual") })))
        }

        val put = graph.config.put(0, config(scenes = listOf(scene("fine"), notTv, scene("fine-too"))))

        val problems = (put as PutOutcome.Invalid).problems
        assertEquals(listOf("scenes[1]"), problems.map { it.path })
        assertEquals(0, graph.store.state.value.configVersion)
        assertTrue(graph.scenes.documents().isEmpty())
    }

    @Test
    fun `two scenes under one id are refused`() = runTest {
        val put = Graph(dir).config.put(0, config(scenes = listOf(scene("same"), scene("same"))))

        assertEquals(listOf("scenes[1]"), (put as PutOutcome.Invalid).problems.map { it.path })
    }

    @Test
    fun `members of the wrong type or out of range are each named`() = runTest {
        val bad = buildJsonObject {
            put("scenes", "none")
            put("dock", JsonArray(listOf(JsonPrimitive("not a package"), JsonPrimitive(3))))
            put("accent", "#123456")
            putJsonObject("rows") { put("inputs", "true") }
            putJsonObject("news") {
                put("genre", "Thriller!")
                put("country", "cze")
                put("setKey", "a key")
            }
        }

        val put = Graph(dir).config.put(0, bad)

        assertEquals(
            setOf("scenes", "dock[0]", "dock[1]", "accent", "rows.inputs", "news.genre", "news.country", "news.setKey"),
            (put as PutOutcome.Invalid).problems.map { it.path }.toSet(),
        )
    }

    @Test
    fun `a key arrives sealed, is never read back, and starts the News refresh`() = runTest {
        val graph = Graph(dir)

        graph.config.put(0, config(setKey = "secret-key"))

        assertEquals(SealedSecret("sealed", "secret-key"), graph.store.state.value.newsKey)
        assertEquals(listOf("hold", "keyStored"), graph.follow.calls)
        val news = graph.config.snapshot().config["news"]!!.jsonObject
        assertEquals("usable", news["keyStatus"]!!.jsonPrimitive.content)
        assertFalse(graph.config.snapshot().config.toString().contains("secret-key"))
    }

    @Test
    fun `a key longer than the phone's field takes is refused`() = runTest {
        val graph = Graph(dir)
        val long = "k".repeat(ConfigCodec.MAX_KEY_CHARS + 1)

        val put = graph.config.put(0, config(setKey = long))

        assertEquals(listOf("news.setKey"), (put as PutOutcome.Invalid).problems.map { it.path })
        assertNull(graph.store.state.value.newsKey)
        assertEquals(PutOutcome.Applied(1), graph.config.put(0, config(setKey = long.drop(1))))
    }

    // A rejection is no edit: moving the version would wipe a phone's waiting edits as a conflict.
    @Test
    fun `the refresh marking the key rejected leaves the version as it is`() = runTest {
        val sealed = SealedSecret("sealed", "old")
        val graph = Graph(dir, TvSettings(newsKey = sealed))

        graph.settings.markNewsKeyRejected(sealed)

        assertTrue(graph.store.state.value.newsKeyRejected)
        assertEquals(0, graph.store.state.value.configVersion)
        assertEquals(PutOutcome.Applied(1), graph.config.put(0, config()))
    }

    @Test
    fun `removing the key clears it and cancels the refresh`() = runTest {
        val graph = Graph(dir, TvSettings(newsKey = SealedSecret("sealed", "old")))

        graph.config.put(0, config(removeKey = true))

        assertNull(graph.store.state.value.newsKey)
        assertEquals(listOf("hold", "keyRemoved"), graph.follow.calls)
    }

    @Test
    fun `a scene switched on by hand that the put removes is switched off with it`() = runTest {
        val graph = Graph(dir, TvSettings(manualScene = ManualScene("gone", since = 0)))

        graph.config.put(0, config(scenes = listOf(scene("kept"))))

        assertNull(graph.store.state.value.manualScene)
    }

    @Test
    fun `a scene is switched on by id for a duration, an unknown or a gated one is refused`() = runTest {
        val graph = Graph(dir)
        graph.config.put(0, config(scenes = listOf(scene("evening"), scene("timed", manual = false))))

        assertEquals(ActivateOutcome.Done, graph.config.activate("evening", ManualChoice.OneHour))
        assertEquals(ManualScene("evening", since = NOW, until = NOW + 3_600_000), graph.store.state.value.manualScene)
        assertEquals(ActivateOutcome.UnknownScene, graph.config.activate("nope", ManualChoice.OneHour))
        assertEquals(ActivateOutcome.NotSwitchable, graph.config.activate("timed", ManualChoice.OneHour))

        graph.config.switchOff()

        assertNull(graph.store.state.value.manualScene)
        assertEquals(1, graph.store.state.value.configVersion)
    }

    // Design M10: the background switches are turned on only on the TV, past their confirmation.
    @Test
    fun `the background switches never reach a phone, and no put changes them`() = runTest {
        val off = Graph(dir)
        val on = Graph(
            File(dir, "on"),
            TvSettings(youtubeResume = true, homeConsent = true, adbConnectedAt = NOW),
        )

        assertEquals(off.config.snapshot().config, on.config.snapshot().config)

        val smuggled = buildJsonObject {
            config().forEach { (name, value) -> put(name, value) }
            put("youtubeResume", false)
            put("defaultHome", false)
            put("homeSetUpDone", false)
            put("homeConsent", false)
            putJsonObject("features") { put("youtubeResume", true) }
        }
        assertEquals(PutOutcome.Applied(1), on.config.put(0, smuggled))
        assertEquals(PutOutcome.Applied(1), off.config.put(0, smuggled))

        assertTrue(on.store.state.value.youtubeResume)
        assertTrue(on.store.state.value.homeConsent)
        assertEquals(NOW, on.store.state.value.adbConnectedAt)
        assertFalse(off.store.state.value.youtubeResume)
        assertFalse(off.store.state.value.homeConsent)
    }

    private class Graph(dir: File, initial: TvSettings = TvSettings()) {
        val store = MemoryStore(initial)
        val settings = TvSettingsRepository(store)
        val scenes = SceneStore(SceneFiles(File(dir, "scenes")))
        val clock = WallClock { NOW }
        val tvScenes = TvScenes(scenes, settings, clock)
        val follow = RecordingFollowUp()
        val config = TvConfig(settings, scenes, clock, follow, { SealedSecret("sealed", it) }, { it.data })
    }

    private class RecordingFollowUp : NewsFollowUp {
        val calls = ArrayList<String>()

        override fun hold() {
            calls += "hold"
        }

        override fun keyStored() {
            calls += "keyStored"
        }

        override fun keyRemoved() {
            calls += "keyRemoved"
        }

        override fun countryChanged() {
            calls += "countryChanged"
        }
    }

    class MemoryStore(initial: TvSettings) : DataStore<TvSettings> {
        val state = MutableStateFlow(initial)

        override val data: Flow<TvSettings> = state

        override suspend fun updateData(transform: suspend (t: TvSettings) -> TvSettings): TvSettings =
            transform(state.value).also { state.value = it }
    }

    companion object {
        const val NOW = 1_800_000_000_000L

        fun scene(id: String, manual: Boolean = true): JsonObject {
            val condition = if (manual) MANUAL else TIME_WINDOW
            return Json.parseToJsonElement(
                """
                {"schemaVersion":1,"id":"$id","name":"Scene $id","priority":10,"match":"any",
                 "conditions":[$condition],"tv":{"accent":"#8C9EFF","rows":["continue"]}}
                """.trimIndent(),
            ).jsonObject
        }

        private const val MANUAL = """{"type":"manual"}"""
        private const val TIME_WINDOW = """{"type":"time_window","from":"20:00","to":"23:00"}"""

        fun config(
            scenes: List<JsonObject> = emptyList(),
            dock: List<String>? = null,
            setKey: String? = null,
            removeKey: Boolean = false,
        ): JsonObject = buildJsonObject {
            put("scenes", JsonArray(scenes))
            put("dock", dock?.let { list -> JsonArray(list.map(::JsonPrimitive)) } ?: JsonNull)
            put("accent", "#A8C7FA")
            putJsonObject("rows") { put("inputs", true) }
            putJsonObject("news") {
                put("genre", "thriller")
                put("country", JsonNull)
                setKey?.let { put("setKey", it) }
                if (removeKey) put("removeKey", true)
            }
        }
    }
}
