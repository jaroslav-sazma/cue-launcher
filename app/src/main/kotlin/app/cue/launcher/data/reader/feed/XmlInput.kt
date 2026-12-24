package app.cue.launcher.data.reader.feed

import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.FilterInputStream
import java.io.FilterReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader
import java.nio.charset.Charset
import java.nio.charset.IllegalCharsetNameException

fun interface XmlParsers {
    fun newParser(): XmlPullParser
}

// Relaxed, or an undeclared &nbsp;, a bare & or an undeclared prefix fails the whole document.
// Document declarations off, which the phone's parser has on: 381 bytes of nested entities expand to
// ten million characters with it, past every size limit. kXML on the JVM has no such feature and
// never expands them, which the check accepts.
fun XmlPullParser.readerSettings(): XmlPullParser {
    setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    setFeature(FEATURE_RELAXED, true)
    if (getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    check(!getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) { "document declarations stay off" }
    return this
}

const val FEATURE_RELAXED = "http://xmlpull.org/v1/doc/features.html#relaxed"

// By local name and in any case: the relaxed parser keeps an undeclared prefix in the name.
fun XmlPullParser.attribute(name: String): String? = (0 until attributeCount)
    .firstOrNull { getAttributeName(it).substringAfter(':').equals(name, ignoreCase = true) }
    ?.let(::getAttributeValue)

// The parser is given decoded text, never bytes, so the charset is the reader's choice: the BOM, the
// HTTP header's charset when this runtime knows it (but see chosen), the XML declaration's, then
// UTF-8. The BOM and any whitespace before the first '<' are skipped; both fail even the relaxed
// parser. What the parser leaves unread is read from stream, past the text, so a digest under it
// covers the whole body.
class XmlBytes private constructor(val stream: InputStream, val charset: Charset, private val markup: MarkupReader) {

    fun startParser(parser: XmlPullParser): XmlPullParser = parser.also { it.setInput(markup) }

    // The parser's END_TAG of the root does not prove the document whole: kXML closes a cut document
    // by itself, and the phone's relaxed parser closes the root with a stray end tag of another name.
    fun closed(root: String): Boolean = markup.closed(root)

    companion object {

        fun of(input: InputStream, httpCharset: String? = null): XmlBytes {
            val stream = BufferedInputStream(input, BUFFER)
            val head = peek(stream, HEAD)
            val bom = bomEntryOf(head)
            val charset = bom?.charset ?: chosen(supported(httpCharset), declared(head)) ?: Charsets.UTF_8
            repeat(bom?.bytes?.size ?: 0) { stream.read() }
            return XmlBytes(stream, charset, MarkupReader(InputStreamReader(stream, charset)))
        }

        fun bomOf(head: ByteArray): Charset? = bomEntryOf(head)?.charset

        // Trap: Apache's AddDefaultCharset labels every text response ISO-8859-1, UTF-8 feeds among
        // them. That one header alone gives way to a declaration of another charset; nothing else is
        // guessed, and any other header wins over the declaration.
        fun chosen(header: Charset?, declared: Charset?): Charset? =
            if (header == Charsets.ISO_8859_1 && declared != null) declared else header ?: declared

        private fun bomEntryOf(head: ByteArray): Bom? =
            Bom.entries.firstOrNull { bom -> bom.bytes.indices.all { head.getOrNull(it) == bom.bytes[it] } }

        // An unknown name is passed over: it must not fail the load.
        fun supported(name: String?): Charset? {
            val clean = name?.trim()?.trim('"', '\'')?.takeIf { it.isNotEmpty() } ?: return null
            return try {
                if (Charset.isSupported(clean)) Charset.forName(clean) else null
            } catch (_: IllegalCharsetNameException) {
                null
            }
        }

        // Asked only without a BOM. A declaration legible in ISO-8859-1 was written in an ASCII-compatible
        // charset, so one that names UTF-16 or UTF-32 is false and counts as none.
        private fun declared(head: ByteArray): Charset? {
            val text = String(head, Charsets.ISO_8859_1)
            val declaration = text.takeIf { it.trimStart().startsWith("<?xml") }?.substringBefore("?>")
            return declaration?.let { DECLARED.find(it)?.groupValues?.get(1) }?.let(::supported)
                ?.takeUnless { charset -> WIDE.any { charset.name().contains(it, ignoreCase = true) } }
        }

        private fun peek(stream: BufferedInputStream, length: Int): ByteArray {
            stream.mark(length)
            val bytes = ByteArray(length)
            var read = 0
            while (read < length) {
                val count = stream.read(bytes, read, length - read)
                if (count < 0) break
                read += count
            }
            stream.reset()
            return bytes.copyOf(read)
        }

        private const val BUFFER = 8192

        private const val HEAD = 1024

        private val WIDE = listOf("UTF-16", "UTF-32")

        private val DECLARED = Regex("""encoding\s*=\s*["']([A-Za-z0-9._:-]+)["']""")
    }

    private enum class Bom(val bytes: ByteArray, val charset: Charset) {
        UTF_8(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()), Charsets.UTF_8),
        UTF_16BE(byteArrayOf(0xFE.toByte(), 0xFF.toByte()), Charsets.UTF_16BE),
        UTF_16LE(byteArrayOf(0xFF.toByte(), 0xFE.toByte()), Charsets.UTF_16LE),
    }
}

class MarkupTooLongException(limit: Int) : IOException("a markup token is over $limit characters")

// Watches the decoded text on its way to the parser, a character at a time, so it holds in every
// charset. A markup token, from '<' to its '>' outside quotes, is held to a length: the phone's
// KXmlParser handles a tag's attributes in quadratic time (100 000 xmlns attributes take seconds), and
// that work would run on past the screen's stop. Comments and CDATA, which may be long, are no tokens.
// It also notes whether the first element's own end tag went past, as "</name" + whitespace + '>'.
@Suppress("TooManyFunctions")
class MarkupReader(input: Reader, private val maxToken: Int = MAX_TOKEN) : FilterReader(input) {

    private var state = State.LEADING

    private var length = 0

    private var quote = NO_QUOTE

    private var matched = 0

    private val name = StringBuilder()

    private var root: String? = null

    private var rootClosed = false

    fun closed(rootName: String): Boolean = rootClosed && root == rootName

    override fun read(): Int {
        val one = CharArray(1)
        while (true) {
            val read = read(one, 0, 1)
            if (read < 0) return -1
            if (read == 1) return one[0].code
        }
    }

    override fun read(buffer: CharArray, offset: Int, length: Int): Int {
        while (true) {
            val read = super.read(buffer, offset, length)
            if (read <= 0) return read
            val kept = scanned(buffer, offset, read)
            if (kept > 0) return kept
        }
    }

    // Scans what was read in place, the whitespace before the first '<' taken out; how much is left.
    private fun scanned(buffer: CharArray, offset: Int, read: Int): Int {
        var kept = offset
        for (index in offset until offset + read) {
            val char = buffer[index]
            if (state == State.LEADING && char in WHITESPACE) continue
            if (state == State.LEADING) state = State.TEXT
            scan(char)
            buffer[kept++] = char
        }
        return kept - offset
    }

    override fun skip(n: Long): Long {
        val scratch = CharArray(minOf(n, SKIP_BUFFER.toLong()).toInt().coerceAtLeast(1))
        var skipped = 0L
        while (skipped < n) {
            val read = read(scratch, 0, minOf(scratch.size.toLong(), n - skipped).toInt())
            if (read < 0) break
            skipped += read
        }
        return skipped
    }

    override fun markSupported(): Boolean = false

    @Suppress("CyclomaticComplexMethod")
    private fun scan(char: Char) {
        when (state) {
            State.LEADING, State.TEXT -> if (char == '<') open()
            State.COMMENT -> state = closing(char, '-', State.COMMENT)
            State.CDATA -> state = closing(char, ']', State.CDATA)
            State.OPEN -> {
                count()
                state = when (char) {
                    '!' -> State.BANG
                    '/' -> State.END_NAME
                    '?' -> State.MARKUP
                    else -> State.START_NAME
                }
                if (state == State.START_NAME) startName(char)
            }
            State.BANG -> {
                count()
                state = when (char) {
                    '-' -> State.BANG_DASH
                    '[' -> State.CDATA_OPEN.also { matched = 1 }
                    else -> markup(char)
                }
            }
            State.BANG_DASH -> {
                count()
                state = if (char == '-') State.COMMENT.also { matched = 0 } else markup(char)
            }
            State.CDATA_OPEN -> {
                count()
                state = when {
                    char != CDATA[matched] -> markup(char)
                    ++matched == CDATA.length -> State.CDATA.also { matched = 0 }
                    else -> State.CDATA_OPEN
                }
            }
            State.START_NAME -> {
                count()
                startName(char)
            }
            State.END_NAME, State.END_SPACE -> {
                count()
                endName(char)
            }
            State.MARKUP -> {
                count()
                state = markup(char)
            }
        }
    }

    private fun open() {
        state = State.OPEN
        length = 1
        quote = NO_QUOTE
        name.setLength(0)
    }

    private fun count() {
        if (++length > maxToken) throw MarkupTooLongException(maxToken)
    }

    private fun startName(char: Char) {
        when {
            char == '>' -> {
                noteRoot()
                state = State.TEXT
            }
            char in WHITESPACE || char == '/' -> {
                noteRoot()
                state = State.MARKUP
            }
            else -> keep(char)
        }
    }

    private fun endName(char: Char) {
        state = when {
            char == '>' -> {
                if (root?.contentEquals(name) == true) rootClosed = true
                State.TEXT
            }
            char in WHITESPACE -> State.END_SPACE
            state == State.END_NAME -> State.END_NAME.also { keep(char) }
            else -> markup(char)
        }
    }

    private fun keep(char: Char) {
        if (name.length < MAX_NAME) name.append(char)
    }

    private fun noteRoot() {
        if (root == null && name.isNotEmpty()) root = name.toString()
    }

    private fun markup(char: Char): State = when {
        quote != NO_QUOTE -> State.MARKUP.also { if (char == quote) quote = NO_QUOTE }
        char == '"' || char == '\'' -> State.MARKUP.also { quote = char }
        char == '>' -> State.TEXT
        else -> State.MARKUP
    }

    // The end of a comment or a CDATA section: two of its mark, then '>'.
    private fun closing(char: Char, mark: Char, inside: State): State = when {
        char == mark -> inside.also { matched++ }
        char == '>' && matched >= 2 -> State.TEXT.also { matched = 0 }
        else -> inside.also { matched = 0 }
    }

    private enum class State {
        LEADING,
        TEXT,
        OPEN,
        BANG,
        BANG_DASH,
        CDATA_OPEN,
        COMMENT,
        CDATA,
        START_NAME,
        END_NAME,
        END_SPACE,
        MARKUP,
    }

    companion object {

        const val MAX_TOKEN = 64 * 1024

        private const val MAX_NAME = 256

        private const val SKIP_BUFFER = 4096

        private const val NO_QUOTE = '\u0000'

        private const val CDATA = "[CDATA["

        private val WHITESPACE = charArrayOf(' ', '\t', '\n', '\r')
    }
}

class BodyTooLargeException(limit: Long) : IOException("the body is over $limit bytes")

// Counts what is read after OkHttp's transparent gzip, so the limit holds for the decompressed body.
class CappedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {

    var count = 0L
        private set

    override fun read(): Int {
        val byte = super.read()
        if (byte >= 0) advance(1)
        return byte
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = super.read(buffer, offset, length)
        if (read > 0) advance(read.toLong())
        return read
    }

    override fun skip(n: Long): Long = super.skip(n).also { advance(it) }

    override fun markSupported(): Boolean = false

    private fun advance(by: Long) {
        count += by
        if (count > limit) throw BodyTooLargeException(limit)
    }
}
