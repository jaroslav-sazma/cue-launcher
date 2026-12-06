package app.cue.launcher.tv.apps

import android.content.ActivityNotFoundException
import app.cue.launcher.tv.continuewatching.LaunchTarget
import app.cue.launcher.tv.continuewatching.openFirst
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StoreSearchTest {

    @Test
    fun `the store's search comes first and the store itself backs it up`() {
        assertEquals(
            listOf(LaunchTarget.DeepLink("market://search?q="), LaunchTarget.App("com.android.vending")),
            storeSearchTargets(""),
        )
    }

    @Test
    fun `the query is encoded into the link`() {
        assertEquals(
            LaunchTarget.DeepLink("market://search?q=%C4%8CT+art%26kino"),
            storeSearchTargets("ČT art&kino").first(),
        )
    }

    @Test
    fun `a store that answers no market link is opened instead`() {
        val started = mutableListOf<String>()

        val opened = open(storeSearchTargets(""), started) { target ->
            if (target.startsWith("market:")) throw ActivityNotFoundException("no market handler")
        }

        assertTrue(opened)
        assertEquals(listOf("com.android.vending"), started)
    }

    @Test
    fun `a TV without the store reports it for the toast`() {
        val opened = open(storeSearchTargets(""), mutableListOf()) { throw ActivityNotFoundException("nothing") }

        assertFalse(opened)
    }

    @Test
    fun `an app launch that fails reports it for the toast`() {
        val opened = openFirst(
            targets = listOf(LaunchTarget.App("gone.app")),
            deepLink = { it },
            app = { null },
            start = { _: String -> },
        )

        assertFalse(opened)
    }

    private fun open(targets: List<LaunchTarget>, started: MutableList<String>, start: (String) -> Unit): Boolean =
        openFirst(
            targets = targets,
            deepLink = { it },
            app = { it },
            start = { intent ->
                start(intent)
                started += intent
            },
        )
}
