package app.cue.launcher.watch.widget

import app.cue.launcher.watch.datalayer.PeerStatus
import app.cue.launcher.watch.stack.WidgetPlan
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WidgetFaceTest {

    private val stack = WidgetFace.Stack(WidgetPlan(renderMinute = 0, shown = emptyList(), counted = emptyList()))

    @Test
    fun `out of the phone's range a remembered place shows even over an old notice`() {
        assertEquals(stack, faceOf(inRange = false, offlinePlace = true, PeerStatus.PHONE_OUTDATED) { stack })
        assertEquals(stack, faceOf(inRange = false, offlinePlace = true, PeerStatus.APP_MISSING) { stack })
        listOf(PeerStatus.APP_MISSING, PeerStatus.READY).forEach { status ->
            assertEquals(WidgetFace.Offline, faceOf(inRange = false, offlinePlace = false, status) { stack })
        }
    }

    @Test
    fun `in range, or with the range unknown, a notice comes before the stack`() {
        assertEquals(
            WidgetFace.Notice(PeerStatus.WATCH_OUTDATED),
            faceOf(inRange = true, offlinePlace = false, PeerStatus.WATCH_OUTDATED) { stack },
        )
        assertEquals(
            WidgetFace.Notice(PeerStatus.APP_MISSING),
            faceOf(inRange = null, offlinePlace = false, PeerStatus.APP_MISSING) { stack },
        )
        assertEquals(stack, faceOf(inRange = true, offlinePlace = false, PeerStatus.READY) { stack })
        assertEquals(stack, faceOf(inRange = null, offlinePlace = false, PeerStatus.UNKNOWN) { stack })
    }
}
