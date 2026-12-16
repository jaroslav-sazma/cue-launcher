package app.cue.launcher.system.tvmanage

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64

// Text the other device sends to be shown: no control characters, and no format characters, which
// could reorder or hide the text around them.
fun shownText(raw: String): String =
    raw.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }

// What the code on the TV carries: cuetv:pair?v=1&h=<host>&p=<port>&s=<secret>&tv=<name>&pr=<profile>,
// the secret base64url without padding and the names percent-encoded UTF-8.
data class PairingOffer(
    val host: String,
    val port: Int,
    val secret: ByteArray,
    val tvName: String,
    val profileName: String,
    val version: Int = MANAGE_PROTOCOL_VERSION,
) {

    fun toUri(): String = buildString {
        append(SCHEME).append(":pair?v=").append(version)
        append("&h=").append(encode(host))
        append("&p=").append(port)
        append("&s=").append(Base64.getUrlEncoder().withoutPadding().encodeToString(secret))
        append("&tv=").append(encode(tvName))
        append("&pr=").append(encode(profileName))
    }

    override fun equals(other: Any?): Boolean = other is PairingOffer && toUri() == other.toUri()

    override fun hashCode(): Int = toUri().hashCode()

    companion object {
        const val SCHEME = "cuetv"
        const val MAX_NAME_CHARS = 64

        // Null for anything that is not a whole offer of the version this side speaks. Whatever a
        // scanned or pasted code holds is untrusted: a field twice, a broken escape, a host that is
        // not an address of a home network, or a name with control characters in it must not get
        // through.
        @Suppress("ReturnCount", "CyclomaticComplexMethod")
        fun parse(uri: String): PairingOffer? {
            val text = uri.trim()
            val prefix = "$SCHEME:pair?"
            if (text.length > MAX_URI_CHARS || !text.startsWith(prefix, ignoreCase = true)) return null
            val fields = HashMap<String, String>()
            for (field in text.substring(prefix.length).split('&')) {
                val name = field.substringBefore('=')
                val value = decode(field.substringAfter('=', "")) ?: return null
                if (fields.put(name, value) != null) return null
            }
            if (fields["v"]?.takeIf(::isDigits)?.toIntOrNull() != MANAGE_PROTOCOL_VERSION) return null
            val port = fields["p"]?.takeIf { isDigits(it) && it.length <= PORT_DIGITS }?.toInt()
                ?.takeIf { it in 1..MAX_PORT } ?: return null
            val secret = fields["s"]?.takeIf { BASE64URL.matches(it) }
                ?.let { runCatching { Base64.getUrlDecoder().decode(it) }.getOrNull() }
                ?.takeIf { it.size == MANAGE_SECRET_BYTES } ?: return null
            val host = fields["h"]?.takeIf(LocalAddress::isLocal) ?: return null
            return PairingOffer(host, port, secret, name(fields["tv"]), name(fields["pr"]))
        }

        private const val MAX_PORT = 65_535
        private const val PORT_DIGITS = 5
        private const val MAX_URI_CHARS = 2048
        private val BASE64URL = Regex("[A-Za-z0-9_-]+")

        private fun isDigits(text: String): Boolean = text.isNotEmpty() && text.all { it in '0'..'9' }

        private fun decode(value: String): String? = try {
            URLDecoder.decode(value, Charsets.UTF_8)
        } catch (_: IllegalArgumentException) {
            null
        }

        // Shown on the phone as the TV and the profile.
        private fun name(raw: String?): String = shownText(raw.orEmpty()).trim().take(MAX_NAME_CHARS)

        private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")
    }
}
