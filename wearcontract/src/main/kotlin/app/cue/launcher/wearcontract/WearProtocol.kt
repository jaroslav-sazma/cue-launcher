package app.cue.launcher.wearcontract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

// A message may gain an optional field without a bump: the reader ignores what it does not know and
// fills what is missing from the default. Anything else that changes a message raises VERSION, and
// the two sides then refuse each other until both are updated — except the hello, which never
// changes but by an optional field (Hello.kt).
object WearProtocol {
    const val VERSION = 1

    // The Play listing both apps install from; a debug build's own package is not on Play.
    const val PLAY_PACKAGE = "app.cue.launcher"

    const val STORE_URI = "market://details?id=$PLAY_PACKAGE"
}

// Every path lives under PREFIX, and each app's manifest lists the paths its listener answers
// exactly, so neither side is woken for a path it ignores.
object WearPaths {
    const val PREFIX = "/cue/"
    const val HELLO = "${PREFIX}hello"

    // A DataItem the phone puts and the watch listens for; its data is a WatchContent.
    const val CONTENT = "${PREFIX}content"

    // A request from the watch, answered with a freshly evaluated WatchContent.
    const val CONTENT_REQUEST = "${PREFIX}content/request"

    // A request from the watch carrying a WatchTap, answered with a WatchTapReply.
    const val TAP = "${PREFIX}tap"

    // A request from the watch carrying a WatchTap, answered with a WatchOpenReply.
    const val OPEN_TOKEN = "${PREFIX}open-token"

    // A request from the watch carrying a WatchPlaceRequest, answered with a WatchTapReply.
    const val PLACE = "${PREFIX}place"

    // A request from the watch carrying a WatchHaRequest, answered with a WatchHaReply.
    const val HA_STATES = "${PREFIX}ha/states"
}

// Must match the android_wear_capabilities arrays of the two apps.
object WearCapabilities {
    const val PHONE = "cue_phone"
    const val WATCH = "cue_watch"
}

enum class PeerCompatibility { COMPATIBLE, PEER_OUTDATED, SELF_OUTDATED }

fun compatibilityWith(peerProtocolVersion: Int): PeerCompatibility = when {
    peerProtocolVersion < WearProtocol.VERSION -> PeerCompatibility.PEER_OUTDATED
    peerProtocolVersion > WearProtocol.VERSION -> PeerCompatibility.SELF_OUTDATED
    else -> PeerCompatibility.COMPATIBLE
}

object WearCodec {

    // encodeDefaults, or a protocolVersion left at its default would not be written at all, and the
    // reader would take its own version for the sender's. The nesting limit is defence in depth: no
    // message carries a JsonElement, and what a message does not know is skipped without recursion,
    // so today nothing a payload holds can reach it.
    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        maxNestingDepth = MAX_NESTING
    }

    private const val MAX_NESTING = 64

    fun <T> encode(serializer: KSerializer<T>, value: T): ByteArray =
        json.encodeToString(serializer, value).encodeToByteArray()

    // Null for anything that is not a message of this type: a payload comes from another device.
    fun <T> decode(serializer: KSerializer<T>, bytes: ByteArray): T? =
        try {
            json.decodeFromString(serializer, bytes.decodeToString())
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
}
