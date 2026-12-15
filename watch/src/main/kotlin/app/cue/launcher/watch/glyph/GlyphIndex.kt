package app.cue.launcher.watch.glyph

import app.cue.launcher.designsystem.glyph.mdiGlyphName

// The glyph index (MDI_INDEX_ASSET) as its bytes: "<name> <code point hex>" a line, sorted by name,
// byte by byte, after its comments, which start with '#' and so sort before every name. A process of
// the watch looks up a few names, where parsing the index's seven thousand lines into a map cost
// each process start more than every lookup after it; this is one pass for where the lines start and
// a binary search a name.
internal class GlyphIndex(private val bytes: ByteArray) {

    private val starts: IntArray = run {
        val breaks = bytes.indices.count { bytes[it] == NEWLINE && it + 1 < bytes.size }
        val starts = IntArray(breaks + 1)
        var line = 1
        for (at in 0 until bytes.size - 1) {
            if (bytes[at] == NEWLINE) starts[line++] = at + 1
        }
        starts
    }

    fun glyphOf(name: String?): String? {
        val key = mdiGlyphName(name)?.encodeToByteArray() ?: return null
        return lineOf(key)?.let { line -> codePointAt(starts[line] + key.size + 1) }
            ?.let { String(Character.toChars(it)) }
    }

    private fun lineOf(key: ByteArray): Int? {
        var low = 0
        var high = starts.size - 1
        var found: Int? = null
        while (found == null && low <= high) {
            val mid = (low + high) ushr 1
            val order = compareName(starts[mid], key)
            when {
                order < 0 -> low = mid + 1
                order > 0 -> high = mid - 1
                else -> found = mid
            }
        }
        return found
    }

    // The line's name against the key: negative when the name sorts first.
    private fun compareName(start: Int, key: ByteArray): Int {
        var index = 0
        var order = 0
        while (order == 0 && index < key.size) {
            val own = bytes.getOrNull(start + index)?.takeIf { it != SPACE && it != NEWLINE }
            order = if (own == null) -1 else (own.toInt() and BYTE) - (key[index].toInt() and BYTE)
            index++
        }
        return when {
            order != 0 -> order
            bytes.getOrNull(start + key.size) == SPACE -> 0
            else -> 1
        }
    }

    private fun codePointAt(start: Int): Int? {
        var at = start
        var codePoint = 0
        while (at < bytes.size) {
            val digit = Character.digit(bytes[at].toInt(), HEX)
            if (digit < 0) break
            codePoint = codePoint * HEX + digit
            at++
        }
        return codePoint.takeIf { at > start }
    }

    private companion object {
        const val NEWLINE = '\n'.code.toByte()
        const val SPACE = ' '.code.toByte()
        const val BYTE = 0xFF
        const val HEX = 16
    }
}
