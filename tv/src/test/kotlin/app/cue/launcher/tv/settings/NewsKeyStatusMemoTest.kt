package app.cue.launcher.tv.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NewsKeyStatusMemoTest {

    private val sealed = SealedSecret(iv = "iv", data = "data")
    private val opens = mutableListOf<SealedSecret>()
    private var opening: String? = "key"
    private val memo = NewsKeyStatusMemo { opens += it; opening }

    @Test
    fun `a key that opened is not opened again`() {
        assertEquals(NewsKeyStatus.Usable, memo.statusOf(sealed, rejected = false))
        assertEquals(NewsKeyStatus.Usable, memo.statusOf(sealed.copy(), rejected = false))

        assertEquals(listOf(sealed), opens)
    }

    @Test
    fun `another sealed key is opened`() {
        memo.statusOf(sealed, rejected = false)
        val other = SealedSecret(iv = "iv2", data = "data2")
        opening = null

        assertEquals(NewsKeyStatus.Unreadable, memo.statusOf(other, rejected = false))
        assertEquals(listOf(sealed, other), opens)
    }

    @Test
    fun `a key that did not open is tried again`() {
        opening = null
        assertEquals(NewsKeyStatus.Unreadable, memo.statusOf(sealed, rejected = false))
        opening = "key"
        assertEquals(NewsKeyStatus.Usable, memo.statusOf(sealed, rejected = false))

        assertEquals(listOf(sealed, sealed), opens)
    }

    @Test
    fun `a rejected or missing key needs no opening, even one that opened before`() {
        memo.statusOf(sealed, rejected = false)
        opens.clear()

        assertEquals(NewsKeyStatus.Rejected, memo.statusOf(sealed, rejected = true))
        assertEquals(NewsKeyStatus.Unset, memo.statusOf(null, rejected = false))
        assertEquals(emptyList<SealedSecret>(), opens)
    }
}
