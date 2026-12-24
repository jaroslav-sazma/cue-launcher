package app.cue.launcher.data.reader.text

import app.cue.launcher.data.reader.ReaderLimits

// Trap: markup is taken out before references are decoded, so a title that writes &lt;video&gt; keeps
// its text.
object ReaderText {

    const val TITLE_MAX = 300

    const val SUMMARY_MAX = 300

    const val FEED_TITLE_MAX = ReaderLimits.TITLE_MAX

    fun fromHtml(raw: String): String = collapse(HtmlEntities.decode(stripMarkup(raw)))

    fun fromText(raw: String): String = collapse(HtmlEntities.decode(raw))

    fun ellipsize(text: String, max: Int): String {
        if (text.length <= max) return text
        var cut = max - 1
        if (cut > 0 && Character.isHighSurrogate(text[cut - 1])) cut--
        val space = text.lastIndexOf(' ', cut)
        val end = if (space >= cut - WORD_REACH && space > 0) space else cut
        return text.substring(0, end).trimEnd() + ELLIPSIS
    }

    fun stripMarkup(html: String): String {
        if ('<' !in html) return html
        val out = StringBuilder(html.length)
        var index = 0
        while (index < html.length) {
            val end = if (opensMarkup(html, index)) markupEnd(html, index) else index
            when {
                end == index -> out.append(html[index])
                end < 0 -> out.append(html, index, html.length)
                !isInline(html, index) -> out.append(' ')
            }
            index = when {
                end == index -> index + 1
                end < 0 -> html.length
                else -> end
            }
        }
        return out.toString()
    }

    // Runs of whitespace become one space; a single no-break space stays, it binds "5 %" in Czech.
    // Invisible format characters that would only move the text around go; the joiners stay, emoji
    // sequences are made of them.
    fun collapse(text: String): String {
        val out = StringBuilder(text.length)
        var run = 0
        var lastSpace = ' '
        for (char in text) {
            when {
                char.isWhitespace() -> {
                    run++
                    lastSpace = char
                }
                char.isISOControl() || char in INVISIBLE -> Unit
                else -> {
                    if (run > 0 && out.isNotEmpty()) out.append(if (run == 1 && lastSpace == NBSP) NBSP else ' ')
                    run = 0
                    out.append(char)
                }
            }
        }
        return out.toString()
    }

    private fun opensMarkup(html: String, index: Int): Boolean {
        val next = html.getOrNull(index + 1)
        return html[index] == '<' && next != null && (next.isLetter() || next == '/' || next == '!' || next == '?')
    }

    // Where the markup that starts at index ends, or -1 when it never closes and the rest is text.
    private fun markupEnd(html: String, index: Int): Int {
        val content = CONTENT_TAGS.firstOrNull { tag ->
            html.startsWith("<$tag", index, ignoreCase = true) && !isNameChar(html.getOrNull(index + tag.length + 1))
        }
        return when {
            html.startsWith(COMMENT_OPEN, index) ->
                after(html, html.indexOf(COMMENT_CLOSE, index + COMMENT_OPEN.length), COMMENT_CLOSE.length)
            content != null -> {
                val close = html.indexOf("</$content", index, ignoreCase = true)
                if (close < 0) html.length else after(html, html.indexOf('>', close), 1)
            }
            else -> html.indexOf('>', index).let { if (it < 0) -1 else it + 1 }
        }
    }

    private fun after(html: String, found: Int, length: Int): Int = if (found < 0) html.length else found + length

    private fun isInline(html: String, index: Int): Boolean {
        val start = if (html.getOrNull(index + 1) == '/') index + 2 else index + 1
        var end = start
        while (end < html.length && html[end].isLetterOrDigit()) end++
        return html.substring(start, end).lowercase() in INLINE_TAGS
    }

    private fun isNameChar(char: Char?): Boolean = char != null && (char.isLetterOrDigit() || char == '-')

    private val ELLIPSIS = Char(0x2026).toString()

    private val NBSP = Char(0x00A0)

    private const val WORD_REACH = 40

    private const val COMMENT_OPEN = "<!--"

    private const val COMMENT_CLOSE = "-->"

    private val CONTENT_TAGS = listOf("script", "style", "noscript", "template")

    private val INLINE_TAGS = setOf(
        "a", "abbr", "b", "bdi", "bdo", "cite", "code", "data", "del", "dfn", "em", "font", "i", "ins",
        "kbd", "mark", "q", "s", "samp", "small", "span", "strike", "strong", "sub", "sup", "time", "tt",
        "u", "var", "wbr",
    )

    // Zero-width space, the direction marks, embeddings, overrides and isolates, the word joiner,
    // a stray byte order mark and the soft hyphen.
    private val INVISIBLE: Set<Char> = (listOf(0x200B, 0x200E, 0x200F, 0x2060, 0xFEFF, 0x00AD) +
        (0x202A..0x202E) + (0x2066..0x2069)).map(::Char).toSet()
}

// A name the user typed or a file gave, or a file's title; a blank one is none. It is text as written,
// not markup: no reference is decoded, so "Q&amp;A" stays and a restore gives back what an export wrote.
fun ownName(raw: String?): String? = raw?.let { ReaderText.collapse(withoutHalfPair(it)) }
    ?.takeIf { it.isNotEmpty() }?.let { ReaderText.ellipsize(it, ReaderText.FEED_TITLE_MAX) }

// A cut never keeps half of a surrogate pair.
fun withoutHalfPair(text: String): String =
    if (text.isNotEmpty() && Character.isHighSurrogate(text.last())) text.dropLast(1) else text
