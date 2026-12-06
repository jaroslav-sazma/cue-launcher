package app.cue.launcher.tv.manage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class PinGateTest {

    private var now = 1_000_000L
    private val gate = PinGate(::mac, { now })

    @Test
    fun `only a child's profile asks, and only until a parent turns it off`() {
        assertTrue(gate.wanted(kidProfile = true, ManageState()))
        assertFalse(gate.wanted(kidProfile = true, ManageState(pinOff = true)))
        assertFalse(gate.wanted(kidProfile = false, ManageState()))
    }

    @Test
    fun `a PIN is 4 to 8 digits`() {
        assertTrue(PinGate.isPin("0000"))
        assertTrue(PinGate.isPin("12345678"))
        assertFalse(PinGate.isPin("123"))
        assertFalse(PinGate.isPin("123456789"))
        assertFalse(PinGate.isPin("12a4"))
        assertFalse(PinGate.isPin("١٢٣٤"))
    }

    @Test
    fun `the stored PIN is salted, and only the right one passes`() {
        val first = gate.create("2468")!!
        val second = gate.create("2468")!!
        assertNotEquals(first.salt, second.salt)
        assertNotEquals(first.mac, second.mac)

        val state = ManageState(pin = first)
        assertEquals(PinCheck.Right, gate.check(state, "2468"))
        assertEquals(PinCheck.Wrong, gate.check(state, "2469"))
    }

    @Test
    fun `five wrong tries lock it, twice as long with every wrong try after, and a right one clears it`() {
        var state = ManageState(pin = gate.create("2468"))
        repeat(PinGate.FREE_TRIES - 1) { state = gate.after(state, gate.check(state, "0000")) }
        assertEquals(0, state.pinLockedUntil)

        state = gate.after(state, gate.check(state, "0000"))
        assertEquals(now + PinGate.FIRST_LOCK_MILLIS, state.pinLockedUntil)
        assertEquals(PinCheck.Locked(state.pinLockedUntil), gate.check(state, "2468"))

        now = state.pinLockedUntil
        state = gate.after(state, gate.check(state, "0000"))
        assertEquals(now + 2 * PinGate.FIRST_LOCK_MILLIS, state.pinLockedUntil)

        repeat(20) {
            now = state.pinLockedUntil
            state = gate.after(state, gate.check(state, "0000"))
        }
        assertEquals(now + PinGate.MAX_LOCK_MILLIS, state.pinLockedUntil)
        now = state.pinLockedUntil

        val right = gate.check(state, "2468")
        assertEquals(PinCheck.Right, right)
        state = gate.after(state, right)
        assertEquals(0, state.pinFailures)
        assertEquals(0, state.pinLockedUntil)
    }

    @Test
    fun `a PIN the Keystore can no longer check is unreadable, not wrong, and costs no try`() {
        val stored = gate.create("2468")!!
        val lost = PinGate({ _, _ -> null }, { now })
        val state = ManageState(pin = stored)

        assertEquals(PinCheck.Unreadable, lost.check(state, "2468"))
        assertEquals(state, lost.after(state, PinCheck.Unreadable))
    }

    @Test
    fun `a new PIN is chosen, repeated, and stored only when both agree`() {
        var stage = firstPinStage(hasPin = false)
        assertEquals(PinStage.Choose, stage)

        assertEquals(PinStep.Invalid, pinStep(stage, "12").second)
        val (repeat, ask) = pinStep(stage, "2468")
        assertEquals(PinStep.AskAgain, ask)
        val (back, mismatch) = pinStep(repeat, "2469")
        assertEquals(PinStage.Choose to PinStep.Mismatch, back to mismatch)
        stage = pinStep(stage, "2468").first
        assertEquals(PinStep.Store("2468"), pinStep(stage, "2468").second)

        assertEquals(PinStep.Check("0000"), pinStep(firstPinStage(hasPin = true), "0000").second)
    }

    private fun mac(salt: ByteArray, pin: String): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ByteArray(32) { 5 }, "HmacSHA256")) }
            .run {
                update(salt)
                doFinal(pin.encodeToByteArray())
            }
}
