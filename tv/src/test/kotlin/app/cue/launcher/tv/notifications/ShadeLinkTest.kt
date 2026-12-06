package app.cue.launcher.tv.notifications

import app.cue.launcher.tv.notifications.TvNotificationTest.Companion.posted
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShadeLinkTest {

    @Test
    fun `starting the screen with access granted binds the listener`() {
        val link = Link(granted = true)

        link.shade.enter()

        assertEquals(listOf("rebind"), link.system.calls)
        assertTrue(link.shade.shade.value.granted)
        assertFalse(link.shade.shade.value.connected)
    }

    @Test
    fun `the shade is connected from the full read until the binding goes`() {
        val link = Link(granted = true)
        link.shade.enter()

        link.shade.onConnected(SERVICE) { emptyList() }
        assertTrue(link.shade.shade.value.connected)

        link.shade.onDisconnected(SERVICE)
        assertFalse(link.shade.shade.value.connected)

        link.shade.onConnected(SERVICE) { emptyList() }
        link.shade.leave()
        assertFalse(link.shade.shade.value.connected)
    }

    @Test
    fun `only the bound listener of a started screen is heard`() {
        val link = Link(granted = true)
        link.shade.enter()
        assertFalse(link.shade.hears(SERVICE))

        link.shade.onConnected(SERVICE) { emptyList() }
        assertTrue(link.shade.hears(SERVICE))
        assertFalse(link.shade.hears(Any()))

        link.shade.leave()
        assertFalse(link.shade.hears(SERVICE))
    }

    @Test
    fun `without access nothing is bound and the shade says so`() {
        val link = Link(granted = false)

        link.shade.enter()

        assertEquals(emptyList<String>(), link.system.calls)
        assertFalse(link.shade.shade.value.granted)
    }

    @Test
    fun `the connect reads what was posted meanwhile`() {
        val link = Link(granted = true)
        link.shade.enter()

        val taken = link.shade.onConnected(SERVICE) { listOf(posted("a", at = 1), posted("b", at = 2)) }

        assertTrue(taken)
        assertEquals(listOf("b", "a"), link.shade.shade.value.items.map { it.key })
        assertSame(SERVICE, link.shade.service)
    }

    @Test
    fun `stopping the screen releases the listener and forgets the list`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { listOf(posted("a")) }

        link.shade.leave()

        assertEquals(listOf("rebind", "unbind"), link.system.calls)
        assertEquals(emptyList<TvNotification>(), link.shade.shade.value.items)
        assertNull(link.shade.service)
    }

    @Test
    fun `a session that ends while another is open keeps the listener bound`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.enter()

        link.shade.leave()

        assertEquals(listOf("rebind", "rebind"), link.system.calls)
    }

    @Test
    fun `a bind nobody wants is released at once and reads nothing`() {
        val link = Link(granted = true)
        var read = false

        val taken = link.shade.onConnected(SERVICE) {
            read = true
            listOf(posted("a"))
        }

        assertFalse(taken)
        assertFalse(read)
        assertEquals(listOf("rebind", "unbind"), link.system.calls)
        assertEquals(emptyList<TvNotification>(), link.shade.shade.value.items)
    }

    @Test
    fun `posts and removals follow while the screen is started`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { listOf(posted("a", at = 1)) }

        link.shade.onPosted(SERVICE, posted("b", at = 2))
        link.shade.onRemoved(SERVICE, "a")

        assertEquals(listOf("b"), link.shade.shade.value.items.map { it.key })
    }

    @Test
    fun `a post that arrives after the release is not heard`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { emptyList() }
        link.shade.leave()

        link.shade.onPosted(SERVICE, posted("late"))

        assertEquals(emptyList<TvNotification>(), link.shade.shade.value.items)
    }

    @Test
    fun `a callback of another instance is ignored`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { emptyList() }

        link.shade.onPosted(Any(), posted("stray"))

        assertEquals(emptyList<TvNotification>(), link.shade.shade.value.items)
    }

    @Test
    fun `access revoked while bound clears the list and binds nothing again`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { listOf(posted("a")) }
        link.system.granted = false

        link.shade.onDisconnected(SERVICE)

        assertEquals(listOf("rebind"), link.system.calls)
        assertEquals(NotificationShade(granted = false), link.shade.shade.value)
    }

    @Test
    fun `a binding the system dropped is asked for again while wanted`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { listOf(posted("a")) }

        link.shade.onDisconnected(SERVICE)

        assertEquals(listOf("rebind", "rebind"), link.system.calls)
        assertEquals(emptyList<TvNotification>(), link.shade.shade.value.items)
    }

    @Test
    fun `access granted while the screen is up binds on the next measure`() {
        val link = Link(granted = false)
        link.shade.enter()
        link.system.granted = true

        link.shade.refresh()

        assertEquals(listOf("rebind"), link.system.calls)
        assertTrue(link.shade.shade.value.granted)
    }

    @Test
    fun `a measure outside a session binds nothing`() {
        val link = Link(granted = true)

        link.shade.refresh()

        assertEquals(emptyList<String>(), link.system.calls)
    }

    @Test
    fun `the screen back before the release landed binds again once it lands`() {
        val link = Link(granted = true)
        link.shade.enter()
        link.shade.onConnected(SERVICE) { emptyList() }
        link.shade.leave()
        link.shade.enter()

        link.shade.onDisconnected(SERVICE)

        assertEquals(listOf("rebind", "unbind", "rebind"), link.system.calls)
    }

    private class Link(granted: Boolean) {
        val system = FakeSystem(granted)
        val shade = ShadeLink<Any>(system)
    }

    private class FakeSystem(var granted: Boolean) : ListenerSystem {
        val calls = mutableListOf<String>()

        override fun granted(): Boolean = granted

        override fun rebind() {
            calls += "rebind"
        }

        override fun unbind() {
            calls += "unbind"
        }
    }

    private companion object {
        val SERVICE = Any()
    }
}
