package app.cue.launcher.system

import app.cue.launcher.data.layout.StoredPackage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PackageLedgerTest {

    @Test
    fun `a fresh process knows nothing and asks for a full check`() {
        val catchUp = packageCatchUp(previous = null) { ChangedSince(sequence = 40, packageNames = listOf("a")) }

        assertNull(catchUp.changed)
        assertEquals(40, catchUp.mark)
    }

    @Test
    fun `a known mark reports what changed since it`() {
        var asked = -1
        val catchUp = packageCatchUp(previous = 40) { sequence ->
            asked = sequence
            ChangedSince(sequence = 42, packageNames = listOf("com.mail", "com.maps"))
        }

        assertEquals(40, asked)
        assertEquals(listOf("com.mail", "com.maps"), catchUp.changed)
        assertEquals(42, catchUp.mark)
    }

    @Test
    fun `nothing changed keeps the mark and reports an empty list`() {
        val catchUp = packageCatchUp(previous = 40) { null }

        assertEquals(emptyList<String>(), catchUp.changed)
        assertEquals(40, catchUp.mark)
    }

    @Test
    fun `a fresh process with no changes since boot starts from zero`() {
        val catchUp = packageCatchUp(previous = null) { null }

        assertNull(catchUp.changed)
        assertEquals(0, catchUp.mark)
    }

    @Test
    fun `without a mark every stored package is checked once`() {
        val stored = listOf(own("com.mail"), own("com.mail"), work("com.mail"), own("com.maps"))

        assertEquals(listOf(own("com.mail"), work("com.mail"), own("com.maps")), packagesToCheck(stored, null, OWN))
    }

    @Test
    fun `with a mark only the changed own packages are checked, other profiles always`() {
        val stored = listOf(own("com.mail"), own("com.maps"), work("com.chat"))

        assertEquals(
            listOf(own("com.maps"), work("com.chat")),
            packagesToCheck(stored, changed = listOf("com.maps"), ownSerial = OWN),
        )
    }

    @Test
    fun `nothing changed still checks the other profiles`() {
        val stored = listOf(own("com.mail"), work("com.chat"))

        assertEquals(listOf(work("com.chat")), packagesToCheck(stored, changed = emptyList(), ownSerial = OWN))
    }

    @Test
    fun `a stamp with nothing changed since is current`() {
        var asked = -1
        val current = STAMP.isCurrent(
            changes = 3,
            ownSwitches = 1,
            changedSince = { sequence ->
                asked = sequence
                null
            },
            profiles = { listOf(OWN, WORK) },
            ownPackage = OWN_PACKAGE,
        )

        assertTrue(current)
        assertEquals(40, asked)
    }

    @Test
    fun `the launcher switching its own components keeps a stamp current`() {
        assertTrue(STAMP.isCurrent(3, 1, { listOf(OWN_PACKAGE, OWN_PACKAGE) }, { listOf(OWN, WORK) }, OWN_PACKAGE))
    }

    @Test
    fun `the reader switched on or off since makes a stamp stale, though only the own package moved`() {
        val current = STAMP.isCurrent(
            changes = 3,
            ownSwitches = 2,
            changedSince = { listOf(OWN_PACKAGE) },
            profiles = { listOf(OWN, WORK) },
            ownPackage = OWN_PACKAGE,
        )

        assertFalse(current)
    }

    @Test
    fun `any other package changed since makes a stamp stale`() {
        assertFalse(STAMP.isCurrent(3, 1, { listOf(OWN_PACKAGE, "com.mail") }, { listOf(OWN, WORK) }, OWN_PACKAGE))
    }

    @Test
    fun `a profile gone or added since makes a stamp stale`() {
        assertFalse(STAMP.isCurrent(3, 1, { null }, { listOf(OWN) }, OWN_PACKAGE))
        assertFalse(STAMP.isCurrent(3, 1, { null }, { listOf(OWN, WORK, 11L) }, OWN_PACKAGE))
    }

    @Test
    fun `a change the session saw makes a stamp stale without asking the system`() {
        val current = STAMP.isCurrent(
            changes = 4,
            ownSwitches = 1,
            changedSince = { error("not asked") },
            profiles = { error("not asked") },
            ownPackage = OWN_PACKAGE,
        )

        assertFalse(current)
    }

    private fun own(name: String) = StoredPackage(name, OWN)

    private fun work(name: String) = StoredPackage(name, WORK)

    private companion object {
        const val OWN = 0L
        const val WORK = 10L
        const val OWN_PACKAGE = "app.cue.launcher"
        val STAMP = AppListStamp(changes = 3, ownSwitches = 1, sequence = 40, profiles = listOf(OWN, WORK))
    }
}
