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
}
