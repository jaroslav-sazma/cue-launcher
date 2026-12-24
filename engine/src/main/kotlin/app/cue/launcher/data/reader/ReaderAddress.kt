package app.cue.launcher.data.reader

import java.net.IDN

// The one rule for every address the reader fetches or a file brings in: what a person types into
// the reader, a page's feed links, an OPML file and the backup's reader part all pass it, so the
// checks of a restore and the reader's own can never part ways. It is a fixed rule, not a guess: an
// address without a scheme gets https://, http:// becomes https://, and an address that then does not
// answer is an error.
object ReaderAddress {

    const val MAX_LENGTH = 2048

    fun normalize(raw: String): ReaderAddressResult {
        val text = raw.trim()
        val rest = SCHEME.find(text)?.let { text.substring(it.range.last + 1) }
        return when {
            text.isEmpty() -> ReaderAddressResult.Invalid(ReaderAddressProblem.EMPTY)
            text.startsWith(HTTPS, ignoreCase = true) -> check(HTTPS + text.substring(HTTPS.length))
            text.startsWith(HTTP, ignoreCase = true) -> check(HTTPS + text.substring(HTTP.length))
            text.startsWith("//") -> check("https:$text")
            // "example.org:8443/feed" has the shape of a scheme, but a port follows its colon.
            rest != null && rest.firstOrNull()?.isDigit() != true ->
                ReaderAddressResult.Invalid(ReaderAddressProblem.SCHEME)
            else -> check(HTTPS + text)
        }
    }

    // The form the reader stores, for an address that has to be in it already, as a restored
    // backup's are: http and a missing scheme are refused, not rewritten. Its length and its
    // duplicates are judged in that form.
    @Suppress("ReturnCount")
    fun check(url: String): ReaderAddressResult {
        if (url.length > MAX_INPUT_LENGTH) return ReaderAddressResult.Invalid(ReaderAddressProblem.TOO_LONG)
        if (!url.startsWith(HTTPS, ignoreCase = true)) return ReaderAddressResult.Invalid(ReaderAddressProblem.SCHEME)
        if (url.any(::isRefused) || hasLoneSurrogate(url)) {
            return ReaderAddressResult.Invalid(ReaderAddressProblem.CHARACTERS)
        }
        val rest = url.substring(HTTPS.length)
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.takeIf { it >= 0 } ?: rest.length
        val authority = rest.substring(0, end)
        if ('@' in authority) return ReaderAddressResult.Invalid(ReaderAddressProblem.CREDENTIALS)
        return when (val parsed = authorityOf(authority)) {
            is ReaderAddressResult.Invalid -> parsed
            is ReaderAddressResult.Valid -> {
                val canonical = HTTPS + parsed.url + ReaderUrlForm.tail(rest.substring(end))
                if (canonical.length > MAX_LENGTH) {
                    ReaderAddressResult.Invalid(ReaderAddressProblem.TOO_LONG)
                } else {
                    ReaderAddressResult.Valid(canonical)
                }
            }
        }
    }

    fun isAcceptable(url: String): Boolean = check(url) is ReaderAddressResult.Valid

    // Host and port of an address in the stored form, whose path always starts with '/'.
    fun authority(url: String): String? =
        (check(url) as? ReaderAddressResult.Valid)?.url?.removePrefix(HTTPS)?.substringBefore('/')

    // Host and port in their final form, carried in Valid.url; the default port is left out.
    private fun authorityOf(authority: String): ReaderAddressResult {
        val split = if (authority.startsWith('[')) {
            authority.indexOf(']') + 1
        } else {
            authority.indexOf(':').takeIf { it >= 0 } ?: authority.length
        }
        val host = if (split > 0) hostOf(authority.substring(0, split)) else null
        val after = authority.substring(split.coerceAtLeast(0))
        val port = after.removePrefix(":")
        return when {
            host == null -> ReaderAddressResult.Invalid(ReaderAddressProblem.HOST)
            after.isEmpty() -> ReaderAddressResult.Valid(host)
            !after.startsWith(':') || !PORT.matches(port) || port.toInt() !in 1..MAX_PORT ->
                ReaderAddressResult.Invalid(ReaderAddressProblem.PORT)
            port.toInt() == DEFAULT_PORT -> ReaderAddressResult.Valid(host)
            else -> ReaderAddressResult.Valid("$host:${port.toInt()}")
        }
    }

    // The name in the ASCII form the resolver sees, so a look-alike Unicode host never hides behind
    // its rendering. Whether an IP literal may be reached is the reader's address filter's call.
    private fun hostOf(host: String): String? {
        if (host.startsWith('[')) return ReaderUrlForm.bracketedHost(host)
        val ascii = try {
            IDN.toASCII(host).lowercase()
        } catch (_: IllegalArgumentException) {
            null
        }
        return ascii?.takeIf { it.length <= MAX_HOST_LENGTH && HOST_NAME.matches(it) && it.split('.').all(::isLabel) }
    }

    // Trap: IDN passes an ASCII label through, so "xn--" with no valid Punycode behind it would pass,
    // and OkHttp would then refuse it or decode it to another name. Only a label that decodes and
    // encodes back to itself is kept.
    private fun isLabel(label: String): Boolean = label.length <= MAX_LABEL_LENGTH &&
        (!label.startsWith(ACE_PREFIX) || IDN.toUnicode(label) != label)

    private fun isRefused(char: Char): Boolean = char.isWhitespace() || char.isISOControl() || char == '\\'

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val char = text[i]
            when {
                char.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> i += 2
                char.isSurrogate() -> return true
                else -> i++
            }
        }
        return false
    }

    private const val HTTPS = "https://"

    private const val HTTP = "http://"

    private const val MAX_PORT = 65_535

    private const val MAX_HOST_LENGTH = 253

    private const val MAX_LABEL_LENGTH = 63

    private const val DEFAULT_PORT = 443

    private const val ACE_PREFIX = "xn--"

    // Dot segments and the port are all that make an address shorter in its stored form, and they
    // never shrink one this much.
    private const val MAX_INPUT_LENGTH = 8 * MAX_LENGTH

    private val SCHEME = Regex("""^[A-Za-z][A-Za-z0-9+.-]*:""")

    private val PORT = Regex("""\d{1,5}""")

    private val HOST_NAME = Regex("""[a-z0-9_](?:[a-z0-9_-]*[a-z0-9_])?(?:\.[a-z0-9_](?:[a-z0-9_-]*[a-z0-9_])?)*\.?""")
}

sealed interface ReaderAddressResult {

    data class Valid(val url: String) : ReaderAddressResult

    data class Invalid(val problem: ReaderAddressProblem) : ReaderAddressResult
}

enum class ReaderAddressProblem { EMPTY, TOO_LONG, SCHEME, CHARACTERS, CREDENTIALS, HOST, PORT }
