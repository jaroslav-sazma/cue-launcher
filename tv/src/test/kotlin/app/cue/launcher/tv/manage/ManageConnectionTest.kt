package app.cue.launcher.tv.manage

import app.cue.launcher.engine.WallClock
import app.cue.launcher.system.bridge.X25519_KEY_BYTES
import app.cue.launcher.system.tvmanage.ChannelCandidate
import app.cue.launcher.system.tvmanage.ChannelKind
import app.cue.launcher.system.tvmanage.MANAGE_PROTOCOL_VERSION
import app.cue.launcher.system.tvmanage.PAIR_KEY_BYTES
import app.cue.launcher.system.tvmanage.type
import app.cue.launcher.tv.scenes.SceneFiles
import app.cue.launcher.tv.scenes.SceneStore
import app.cue.launcher.tv.settings.SealedSecret
import app.cue.launcher.tv.settings.TvSettings
import app.cue.launcher.tv.settings.TvSettingsRepository
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ManageConnectionTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `a phone pairs with the code once, and the code it used opens nothing after`() {
        val host = FakeHost(dir).apply { code.open() }
        val secret = checkNotNull(host.code.current())

        val pairId = connect(host, ChannelKind.Pairing, secret) { phone ->
            assertEquals("hello", phone.receive()?.type)
            phone.send("pair-request") { put("name", "Pixel\u0007 9") }
            val ok = checkNotNull(phone.receive())
            assertEquals("pair-ok", ok.type)
            assertArrayEquals(phone.pairKey, host.phones[ok.str("pairId")])
            assertEquals("Pixel 9", host.names[ok.str("pairId")])
            phone.send("bye")
            ok.str("pairId")
        }
        assertTrue(pairId.isNotEmpty())

        val again = runCatching { connect(host, ChannelKind.Pairing, secret) { it.receive() } }
        assertTrue(again.exceptionOrNull() is IOException || again.getOrNull() == null)
        assertTrue(!host.code.current().contentEquals(secret))

        host.code.close()
        assertNull(host.code.current())
    }

    @Test
    fun `a code used up while the phone was pairing is reported as expired`() {
        val host = FakeHost(dir).apply { code.open() }
        val secret = checkNotNull(host.code.current())

        connect(host, ChannelKind.Pairing, secret) { phone ->
            phone.receive()
            host.code.consume(secret)
            phone.send("pair-request") { put("name", "Pixel") }
            val answer = checkNotNull(phone.receive())
            assertEquals("error", answer.type)
            assertEquals("pairing-expired", answer.str("code"))
        }
        assertTrue(host.phones.isEmpty())
    }

    @Test
    fun `a paired phone reads the state and the config, and a stale put conflicts`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }

        connect(host, ChannelKind.Session, KEY) { phone ->
            val hello = checkNotNull(phone.receive())
            assertEquals("Living room", hello.str("tv"))

            phone.send("state") { put("id", 7) }
            val state = checkNotNull(phone.receive())
            assertEquals("state", state.type)
            assertEquals(7, state["id"]!!.jsonPrimitive.long)

            phone.send("config-get")
            val config = checkNotNull(phone.receive())
            assertEquals(0, config["version"]!!.jsonPrimitive.long)

            val body = TvConfigTest.config(scenes = listOf(TvConfigTest.scene("evening")))
            phone.send("config-put") {
                put("ifVersion", 0)
                put("config", body)
            }
            assertEquals(1, checkNotNull(phone.receive())["version"]!!.jsonPrimitive.long)

            phone.send("config-put") {
                put("ifVersion", 0)
                put("config", body)
            }
            val conflict = checkNotNull(phone.receive())
            assertEquals("version-conflict", conflict.str("code"))
            assertEquals(1, conflict["version"]!!.jsonPrimitive.long)

            phone.send("config-put") {
                put("ifVersion", 1)
                put("config", buildJsonObject { put("scenes", "none") })
            }
            val invalid = checkNotNull(phone.receive())
            assertEquals("invalid-payload", invalid.str("code"))
            assertTrue(invalid["problems"]!!.jsonArray.isNotEmpty())

            phone.send("scene-activate") {
                put("scene", "nope")
                put("duration", "one-hour")
            }
            assertEquals("unknown-scene", checkNotNull(phone.receive()).str("code"))
            phone.send("scene-activate") {
                put("scene", "evening")
                put("duration", "until-off")
            }
            assertEquals("ok", checkNotNull(phone.receive()).type)

            phone.send("launch-rockets")
            assertEquals("unknown-request", checkNotNull(phone.receive()).str("code"))

            phone.send("unpair")
            assertEquals("ok", checkNotNull(phone.receive()).type)
            assertNull(phone.receive())
        }
        assertTrue(host.phones.isEmpty())
    }

    @Test
    fun `a phone of another protocol version is told so and let go`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }

        connect(host, ChannelKind.Session, KEY, version = MANAGE_PROTOCOL_VERSION + 1) { phone ->
            val bye = checkNotNull(phone.receive())
            assertEquals("bye", bye.type)
            assertEquals("version-mismatch", bye.str("reason"))
            assertNull(phone.receive())
        }
    }

    // A peer that trickles its handshake a byte at a time never trips the per-read timeout; the one
    // deadline from the accept still ends it.
    @Test
    fun `a handshake trickled in byte by byte is cut off at the deadline`() {
        val ended = AtomicReference<Throwable?>()
        val took = AtomicLong()
        Loopback { socket ->
            val started = System.nanoTime()
            ended.set(runCatching { connection(FakeHost(dir), DEADLINE_MS).serve(socket) }.exceptionOrNull())
            took.set((System.nanoTime() - started) / 1_000_000)
        }.use { link ->
            val output = link.socket.getOutputStream()
            val _ = runCatching {
                repeat(X25519_KEY_BYTES) {
                    output.write(1)
                    output.flush()
                    Thread.sleep(TRICKLE_MS)
                }
            }
            link.tvThread.join(10_000)
        }
        assertInstanceOf(SocketTimeoutException::class.java, ended.get())
        assertTrue(took.get() in DEADLINE_MS - 50..DEADLINE_MS + 1_500) { "the handshake ran ${took.get()} ms" }
    }

    @Test
    fun `a session past its hello is no longer held to the handshake's deadline`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }
        Loopback { socket -> val _ = runCatching { connection(host, DEADLINE_MS).serve(socket) } }.use { link ->
            val phone = link.phone(ChannelKind.Session, KEY)
            assertEquals("hello", phone.receive()?.type)
            Thread.sleep(DEADLINE_MS + 500)
            phone.send("state")
            assertEquals("state", phone.receive()?.type)
        }
    }

    @Test
    fun `a phone removed between its handshake and its hello gets no session`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }
        val tagged = AtomicReference<String?>()
        val connection = ManageConnection(
            host,
            tag = { pairId ->
                tagged.set(pairId)
                host.phones.remove(pairId)
                true
            },
        )

        val answer = Loopback { socket -> val _ = runCatching { connection.serve(socket) } }.use { link ->
            runCatching { link.phone(ChannelKind.Session, KEY).receive() }
        }

        assertEquals("p1", tagged.get())
        assertTrue(answer.exceptionOrNull() is IOException || answer.getOrNull() == null)
    }

    @Test
    fun `a connection the listener let go of gets no session`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }
        val connection = ManageConnection(host, tag = { false })

        val answer = Loopback { socket -> val _ = runCatching { connection.serve(socket) } }.use { link ->
            runCatching { link.phone(ChannelKind.Session, KEY).receive() }
        }

        assertTrue(answer.exceptionOrNull() is IOException || answer.getOrNull() == null)
    }

    @Test
    fun `only a primitive id is repeated in the answer`() {
        val host = FakeHost(dir).apply { phones["p1"] = KEY }

        connect(host, ChannelKind.Session, KEY) { phone ->
            phone.receive()
            phone.send("state") { put("id", "a") }
            assertEquals("a", checkNotNull(phone.receive()).str("id"))
            phone.send("launch-rockets") { put("id", buildJsonObject { put("nested", 1) }) }
            val error = checkNotNull(phone.receive())
            assertEquals("unknown-request", error.str("code"))
            assertNull(error["id"])
            phone.send("state") { put("id", JsonArray(listOf(JsonPrimitive(1)))) }
            assertNull(checkNotNull(phone.receive())["id"])
        }
    }

    private fun connection(host: FakeHost, deadlineMs: Long) = ManageConnection(host, handshakeDeadlineMs = deadlineMs)

    private fun ManageConnection.serve(socket: Socket) =
        run(socket.getInputStream(), socket.getOutputStream()) { socket.soTimeout = it }

    private fun <T> connect(
        host: FakeHost,
        kind: ChannelKind,
        key: ByteArray,
        version: Int = MANAGE_PROTOCOL_VERSION,
        talk: (PhoneChannel) -> T,
    ): T =
        Loopback { socket ->
            val _ = runCatching {
                ManageConnection(host).run(socket.getInputStream(), socket.getOutputStream()) { socket.soTimeout = it }
            }
        }.use { link ->
            talk(link.phone(kind, key, version))
        }

    private class FakeHost(dir: File) : ManageHost {
        val code = PairingCode()
        val phones = ConcurrentHashMap<String, ByteArray>()
        val names = ConcurrentHashMap<String, String>()
        private val settings = TvSettingsRepository(TvConfigTest.MemoryStore(TvSettings()))
        private val scenes = SceneStore(SceneFiles(File(dir, "scenes")))

        override val config = TvConfig(
            settings,
            scenes,
            WallClock { TvConfigTest.NOW },
            NoFollowUp,
            { SealedSecret("sealed", it) },
            { it.data },
        )

        override fun candidates(): List<ChannelCandidate> =
            phones.map { (id, key) -> ChannelCandidate(ChannelKind.Session, key.copyOf(), id) } +
                listOfNotNull(code.current()?.let { ChannelCandidate(ChannelKind.Pairing, it, null) })

        override fun identity() = TvIdentity("Living room", "Main profile", kid = false)

        override suspend fun pair(secret: ByteArray, pairKey: ByteArray, name: String): PairResult {
            if (!code.consume(secret)) return PairResult.Expired
            val id = "p${phones.size + 1}"
            phones[id] = pairKey.copyOf()
            names[id] = name
            return PairResult.Paired(id)
        }

        override suspend fun unpair(pairId: String) {
            phones.remove(pairId)
        }

        override fun isPaired(pairId: String) = phones.containsKey(pairId)

        override suspend fun state(): JsonObject = buildJsonObject {
            put("type", "state")
            put("configVersion", settings.current().configVersion)
        }
    }

    private object NoFollowUp : NewsFollowUp {
        override fun hold() = Unit

        override fun keyStored() = Unit

        override fun keyRemoved() = Unit

        override fun countryChanged() = Unit
    }

    private fun JsonObject.str(name: String) = getValue(name).jsonPrimitive.content

    private companion object {
        val KEY = ByteArray(PAIR_KEY_BYTES) { 9 }
        const val DEADLINE_MS = 1_000L
        const val TRICKLE_MS = 100L
    }
}
