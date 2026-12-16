package app.cue.launcher.tv.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class NewsKeyTest {

    @Test
    fun `a pasted key loses the whitespace around it`() {
        assertEquals("abc123DEF", normalizedNewsKey("  abc123DEF\n"))
    }

    @Test
    fun `a blank key is no key`() {
        assertNull(normalizedNewsKey(""))
        assertNull(normalizedNewsKey(" \t "))
    }

    @Test
    fun `a key with whitespace inside is not a key`() {
        assertNull(normalizedNewsKey("abc 123"))
    }

    @Test
    fun `every printable ASCII character but the space is kept`() {
        val all = ('!'..'~').joinToString("")
        assertEquals(all, normalizedNewsKey(all))
    }

    @Test
    fun `a key with a control, invisible or non-ASCII character is not a key`() {
        val zeroWidthSpace = Char(0x200B)
        val byteOrderMark = Char(0xFEFF)
        val accented = Char(0xED)
        listOf(
            "abc${Char(0)}def",
            "abc${Char(0x1B)}def",
            "abc${Char(0x7F)}def",
            "abc${zeroWidthSpace}def",
            "${byteOrderMark}abc",
            "kl${accented}c123",
        ).forEach { assertNull(normalizedNewsKey(it), it) }
    }
}
