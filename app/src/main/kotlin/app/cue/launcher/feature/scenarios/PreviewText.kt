package app.cue.launcher.feature.scenarios

// A file within the size cap can still carry megabytes in one string; laying that out freezes the
// preview, whatever the import checks let through before. What the file wrote is shown on one line
// and in its own order: a line break, a tab or any other space becomes one space however many stand
// together, and a bidi control that reorders the text after it or an invisible character is
// dropped. ZWJ and ZWNJ stay: emoji sequences and several scripts need them. The limit counts what
// is shown, so dropped characters cannot push the rest past the cut, and the read stops a little
// past the limit, so a text of nothing but dropped characters ends there too.
fun previewText(text: String, limit: Int = PREVIEW_TEXT_CHARS): String {
    val budget = limit.toLong() + PREVIEW_READ_PAST_LIMIT
    val shown = StringBuilder(minOf(text.length, limit))
    var spaced = false
    var index = 0
    while (index < text.length) {
        val codePoint = text.codePointAt(index)
        val hidden = hiddenInPreview(codePoint)
        val space = !hidden && spaceInPreview(codePoint)
        val kept = !hidden && !space
        val width = (if (spaced) 1 else 0) + Character.charCount(codePoint)
        if (index >= budget || kept && shown.length + width > limit) return shown.append(ELLIPSIS).toString()
        index += Character.charCount(codePoint)
        when {
            space -> spaced = shown.isNotEmpty()
            kept -> {
                if (spaced) shown.append(' ')
                spaced = false
                shown.appendCodePoint(codePoint)
            }
        }
    }
    return shown.toString()
}

private fun spaceInPreview(codePoint: Int): Boolean =
    Character.isISOControl(codePoint) || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)

private fun hiddenInPreview(codePoint: Int): Boolean = HIDDEN_IN_PREVIEW.any { codePoint in it }

private const val PREVIEW_TEXT_CHARS = 500
private const val PREVIEW_READ_PAST_LIMIT = 2048
private const val ELLIPSIS = "…"

// Bidi controls, the invisible separators and joiners other than ZWJ and ZWNJ, the byte order mark,
// the interlinear annotation controls and the tag characters.
private val HIDDEN_IN_PREVIEW = listOf(
    0x061C..0x061C,
    0x180E..0x180E,
    0x200B..0x200B,
    0x200E..0x200F,
    0x202A..0x202E,
    0x2060..0x206F,
    0xFEFF..0xFEFF,
    0xFFF9..0xFFFB,
    0xE0000..0xE007F,
)
