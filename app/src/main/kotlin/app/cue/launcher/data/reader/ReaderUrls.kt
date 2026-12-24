package app.cue.launcher.data.reader

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object ReaderUrls {

    // Where the reader fetches from or what it stores as a source: the shared rule's form, which is
    // OkHttp's canonical one, so a backup's checks judge exactly what is stored. An address OkHttp
    // would write otherwise is refused rather than stored in a form the checks never saw.
    fun source(raw: String): HttpUrl? = when (val result = ReaderAddress.normalize(raw)) {
        is ReaderAddressResult.Valid -> result.url.toHttpUrlOrNull()?.takeIf { it.toString() == result.url }
        is ReaderAddressResult.Invalid -> null
    }

    // A link a feed gives: http or https only, relative ones read against the base. Anything else is
    // no link at all, and its article cannot be opened. The cap holds again once resolved: a short
    // relative link against a long base, and the percent-encoding, make it longer.
    fun link(base: HttpUrl?, href: String?): HttpUrl? {
        val text = href?.trim()?.takeIf { it.isNotEmpty() && it.length <= ReaderAddress.MAX_LENGTH } ?: return null
        return (base?.resolve(text) ?: text.toHttpUrlOrNull())
            ?.takeIf { hasNoCredentials(it) && it.toString().length <= ReaderAddress.MAX_LENGTH }
    }

    private fun hasNoCredentials(url: HttpUrl): Boolean = url.username.isEmpty() && url.password.isEmpty()

    fun image(base: HttpUrl?, href: String?): HttpUrl? = link(base, href)?.takeIf { it.isHttps }

    // The key two feeds' items are the same article by: scheme and host lower case (HttpUrl has them so
    // already), no fragment and none of the fixed list of tracking parameters. Nothing else is changed;
    // anything looser would merge different articles.
    fun urlKey(url: HttpUrl): String {
        val builder = url.newBuilder().fragment(null)
        url.queryParameterNames.filter(::isTracking).forEach(builder::removeAllQueryParameters)
        val clean = builder.build()
        return if (clean.querySize == 0) clean.newBuilder().query(null).build().toString() else clean.toString()
    }

    private fun isTracking(name: String): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("utm_") || lower in TRACKING
    }

    private val TRACKING = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "igshid", "mc_cid", "mc_eid",
        "_ga", "_gl", "mkt_tok", "oly_anon_id", "oly_enc_id", "rb_clickid", "s_cid", "vero_id", "wickedid",
    )
}
