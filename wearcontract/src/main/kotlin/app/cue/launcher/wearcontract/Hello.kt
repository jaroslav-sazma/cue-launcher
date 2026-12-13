package app.cue.launcher.wearcontract

import kotlinx.serialization.Serializable

// Sent by either side on WearPaths.HELLO; the other side's listener answers with a HelloReply. An
// answer at all proves the app is installed on that node, which capabilities alone do not.
// Frozen for good, path included, whatever VERSION becomes: telling versions apart relies on every
// version, past and future, reading these two. Only an optional field may ever be added.
@Serializable
data class HelloRequest(
    val protocolVersion: Int = WearProtocol.VERSION,
    val versionCode: Long,
)

@Serializable
data class HelloReply(
    val protocolVersion: Int = WearProtocol.VERSION,
    val versionCode: Long,
)

// What a listener returns for a hello request: this side's reply, or null when the payload is not
// one, which leaves the request to fail on the sender.
fun answerHello(request: ByteArray, versionCode: Long): ByteArray? =
    WearCodec.decode(HelloRequest.serializer(), request)?.let { helloReply(versionCode) }

fun helloReply(versionCode: Long): ByteArray =
    WearCodec.encode(HelloReply.serializer(), HelloReply(versionCode = versionCode))
