package app.cue.launcher.system

// What a plain link, or the data of a serialized one, may point at. The route of a plain link and
// the checks of a parsed intent both ask this, and the import preview reads links through them.
// parseUri decodes the scheme= of an intent: link and trims nothing, so " https://…" or
// "ht\ttps://…" reaches here with a scheme Uri reads as no web scheme at all, while a browser trims
// the space, drops the tab and opens it as https. So whatever stands before the first colon has to
// be a scheme as RFC 3986 writes it, unless a '/', '?' or '#' there makes the data relative, which
// no reader takes a scheme from.
internal fun linkDataRefusal(data: String): LinkRefusal? {
    val colon = data.indexOf(':')
    if (colon >= 0 && data.take(colon).none { it in RELATIVE_MARKS } && schemeOf(data) == null) {
        return LinkRefusal.UNCLEAR_SCHEME
    }
    return when (schemeOf(data)?.lowercase()) {
        FILE_SCHEME -> LinkRefusal.FILE
        in WEB_SCHEMES -> LinkRefusal.UNCLEAR_WEB.takeUnless { webLinkAccepted(data) }
        else -> null
    }
}

internal fun linkDataAllowed(data: String): Boolean = linkDataRefusal(data) == null

// Android's Uri and a browser split a web address differently: Uri ends the authority only at '/',
// '?' or '#' and takes everything up to the last '@' for user info, while a browser also ends it at
// '\', drops tabs and newlines wherever they are and reads "https:host" as a host. So
// "https://evil.example\@bank.example/" shows bank.example here and opens evil.example there. Only
// the form both read alike passes: "scheme://", then a host and at most a numeric port.
internal fun webLinkAccepted(url: String): Boolean {
    val scheme = url.substringBefore(':', "")
    val rest = url.substring(scheme.length).removePrefix(":")
    val authority = rest.removePrefix("//").takeWhile { it !in AUTHORITY_END }
    val bracketed = authority.startsWith('[')
    val host = if (bracketed) authority.substringBefore(']', "") + "]" else authority.substringBefore(':')
    val port = authority.removePrefix(host)
    return scheme.lowercase() in WEB_SCHEMES && rest.startsWith("//") &&
        authority.codePoints().noneMatch(::unclearInAuthority) &&
        host.length > (if (bracketed) 2 else 0) &&
        (port.isEmpty() || port.startsWith(':') && port.drop(1).all(Char::isDigit))
}

// A screen of the launcher itself is refused as a deep link into it is: what the launcher exports
// is there for the system and its own peers, not for a scenario someone handed over.
fun activityLaunchAllowed(packageName: String, ownPackage: String): Boolean = packageName.trim() != ownPackage

internal fun schemeOf(uri: String): String? {
    val colon = uri.indexOf(':')
    if (colon <= 0) return null
    return uri.take(colon).takeIf { scheme -> scheme.first().isAsciiLetter() && scheme.all(::inScheme) }
}

private fun inScheme(char: Char): Boolean = char.isAsciiLetter() || char in '0'..'9' || char in SCHEME_CHARS

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

private fun unclearInAuthority(codePoint: Int): Boolean =
    codePoint == '\\'.code || codePoint == '@'.code ||
        Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) ||
        Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT.toInt()

private const val FILE_SCHEME = "file"

private val WEB_SCHEMES = setOf("http", "https")

private const val AUTHORITY_END = "/?#"

private const val RELATIVE_MARKS = "/?#"

private const val SCHEME_CHARS = "+-."
