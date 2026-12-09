package app.cue.launcher.tv.home

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeyUnneededTest {

    @Test
    fun `switching YouTube off takes the key, whether it ever got through or not`() {
        assertTrue(keyUnneeded(youtube = false, allowAsked = false, declined = false, everConnected = true))
        assertTrue(keyUnneeded(youtube = false, allowAsked = false, declined = false, everConnected = false))
    }

    @Test
    fun `a cancelled page takes only a key that never got through`() {
        assertTrue(keyUnneeded(youtube = false, allowAsked = false, declined = true, everConnected = false))
        assertFalse(keyUnneeded(youtube = false, allowAsked = false, declined = true, everConnected = true))
        assertFalse(keyUnneeded(youtube = false, allowAsked = false, declined = true, everConnected = null))
    }

    @Test
    fun `YouTube on or unread, or the home switch's Allow not through, keeps it`() {
        listOf(true, false).forEach { declined ->
            assertFalse(keyUnneeded(youtube = true, allowAsked = false, declined = declined, everConnected = false))
            assertFalse(keyUnneeded(youtube = null, allowAsked = false, declined = declined, everConnected = false))
            assertFalse(keyUnneeded(youtube = false, allowAsked = true, declined = declined, everConnected = false))
        }
    }
}
