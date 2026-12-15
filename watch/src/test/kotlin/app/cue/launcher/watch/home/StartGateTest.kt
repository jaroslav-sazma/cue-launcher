package app.cue.launcher.watch.home

import app.cue.launcher.watch.datalayer.PhoneState
import app.cue.launcher.watch.stack.StackCard
import app.cue.launcher.wearcontract.WatchLayout
import app.cue.launcher.wearcontract.WatchSemantic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StartGateTest {

    private val connected = PhoneState.Connected("phone")
    private val entered = MutableStateFlow(false)
    private val asked = mutableListOf<Long>()
    private val applied = mutableListOf<Long>()
    private val views = mutableListOf<Pair<Long, StartView>>()

    private fun TestScope.start(answerAfter: Long?) = launch {
        StartGate(entered).run(
            fetch = {
                asked += currentTime
                if (answerAfter == null) CompletableDeferred<PhoneState>().await() else delay(answerAfter)
                connected
            },
            apply = { state ->
                applied += currentTime
                state
            },
        ) { views += currentTime to it }
    }

    @Test
    fun `the phone is asked at once, and its answer taken only once the animation is over`() = runTest {
        start(answerAfter = 300L)
        runCurrent()
        assertEquals(listOf(0L), asked)

        advanceTimeBy(600L)
        assertEquals(emptyList<Long>(), applied) { "nothing stored or drawn while the animation runs" }
        assertEquals(emptyList<Pair<Long, StartView>>(), views)

        entered.value = true
        runCurrent()
        assertEquals(listOf(600L), applied)
        assertEquals(listOf(600L to StartView.Answered(connected)), views) { "the skeleton gives way once" }
    }

    @Test
    fun `an answer that comes after the animation is taken as it comes`() = runTest {
        start(answerAfter = 1_500L)
        advanceTimeBy(600L)
        entered.value = true

        advanceTimeBy(1_000L)
        assertEquals(listOf(1_500L to StartView.Answered(connected)), views)
    }

    @Test
    fun `a phone quiet for two seconds leaves the stored stack marked, then its answer replaces it`() = runTest {
        start(answerAfter = 3_000L)
        advanceTimeBy(600L)
        entered.value = true

        advanceTimeBy(3_000L)
        assertEquals(listOf(2_000L to StartView.LastKnown, 3_000L to StartView.Answered(connected)), views)
        assertEquals(listOf(3_000L), applied)
    }

    @Test
    fun `a phone that never answers leaves the stored stack marked`() = runTest {
        val running = start(answerAfter = null)
        advanceTimeBy(600L)
        entered.value = true

        advanceTimeBy(60_000L)
        assertEquals(listOf(2_000L to StartView.LastKnown), views)
        assertEquals(emptyList<Long>(), applied)
        running.cancel()
    }

    // The animation's end is what releases the answer: past the two seconds without it, still nothing.
    @Test
    fun `nothing is shown before the animation's end, even past the limit`() = runTest {
        start(answerAfter = 300L)
        advanceTimeBy(3_000L)
        assertEquals(emptyList<Pair<Long, StartView>>(), views)

        entered.value = true
        runCurrent()
        assertEquals(listOf(3_000L to StartView.Answered(connected)), views)
    }

    @Test
    fun `the screen is the skeleton until an answer, and says the phone is looked for with nothing stored`() {
        val skeleton = listOf(WatchLayout.ICON_TEXT)
        val checking = HomeScreen.Phone(PhoneState.Checking)

        assertEquals(HomeScreen.Stack(null), homeScreenOf(StartView.Waiting, null, skeleton, null))
        assertEquals(HomeScreen.Stack(null), homeScreenOf(StartView.Waiting, listOf(card), skeleton, null)) {
            "never the cards from before, as if current"
        }
        assertEquals(checking, homeScreenOf(StartView.Waiting, null, emptyList(), null))
        assertEquals(
            HomeScreen.Stack(listOf(card), lastKnown = true),
            homeScreenOf(StartView.LastKnown, listOf(card), skeleton, null),
        )
        assertEquals(checking, homeScreenOf(StartView.LastKnown, emptyList(), skeleton, null))
        assertEquals(HomeScreen.Stack(null), homeScreenOf(StartView.Answered(connected), null, skeleton, null)) {
            "the answer taken, its stack still being read: the skeleton stays"
        }
        assertEquals(
            HomeScreen.Stack(emptyList()),
            homeScreenOf(StartView.Answered(connected), emptyList(), skeleton, null),
        )
        assertEquals(
            HomeScreen.Phone(PhoneState.AppMissing("phone")),
            homeScreenOf(StartView.Answered(PhoneState.AppMissing("phone")), listOf(card), skeleton, null),
        )
    }

    @Test
    fun `with no phone in range the skeleton stays until the remembered places are read`() {
        val skeleton = listOf(WatchLayout.ICON_TEXT)
        val away = StartView.Answered(PhoneState.NotConnected)

        assertEquals(HomeScreen.Stack(null), homeScreenOf(away, listOf(card), skeleton, null))
        assertEquals(HomeScreen.Offline(listOf(card)), homeScreenOf(away, listOf(card), skeleton, listOf(card)))
        assertEquals(HomeScreen.Phone(PhoneState.NotConnected), homeScreenOf(away, listOf(card), skeleton, emptyList()))
        assertEquals(HomeScreen.Phone(PhoneState.NotConnected), homeScreenOf(away, null, emptyList(), null)) {
            "nothing stored: said at once"
        }
    }

    @Test
    fun `a phone that let the hello time out keeps the stored stack marked, with a retry, not the install`() {
        val silent = StartView.Answered(PhoneState.AppMissing("phone", certain = false))

        assertEquals(
            HomeScreen.Stack(listOf(card), lastKnown = true, retry = true),
            homeScreenOf(silent, listOf(card), listOf(WatchLayout.ICON_TEXT), null),
        )
        assertEquals(
            HomeScreen.Stack(null, lastKnown = true, retry = true),
            homeScreenOf(silent, null, listOf(WatchLayout.ICON_TEXT), null),
        )
        assertEquals(
            HomeScreen.Phone(PhoneState.AppMissing("phone", certain = false)),
            homeScreenOf(silent, emptyList(), listOf(WatchLayout.ICON_TEXT), null),
        )
    }

    @Test
    fun `a start keeps what a recreation showed, takes a recent answer, and otherwise asks from the skeleton`() {
        val answered = StartView.Answered(connected)

        assertEquals(StartPlan.KEEP, startPlanOf(answered, restored = true, recent = connected))
        assertEquals(StartPlan.RESUME, startPlanOf(answered, restored = true, recent = null)) {
            "a recreation long after the answer asks again rather than show it unmarked"
        }
        assertEquals(StartPlan.RESUME, startPlanOf(StartView.Answered(PhoneState.NotConnected), true, null))
        assertEquals(StartPlan.REUSE, startPlanOf(answered, restored = false, recent = connected))
        assertEquals(StartPlan.REUSE, startPlanOf(StartView.Waiting, restored = false, recent = connected))
        assertEquals(StartPlan.RESUME, startPlanOf(StartView.LastKnown, restored = true, recent = null))
        assertEquals(StartPlan.RESTART, startPlanOf(answered, restored = false, recent = null))
    }

    @Test
    fun `a restart shows the skeleton of the stack stored now, and a screen that shows it already keeps it`() {
        val model = HomeModel()
        model.prepare { listOf(WatchLayout.ICON_TEXT) }
        var read = 0

        model.restart { listOf(WatchLayout.TEXT_ONLY).also { read++ } }
        assertEquals(0, read) { "a fresh screen read its skeleton for the first frame" }

        model.view.value = StartView.Answered(connected)
        model.cards.value = listOf(card)
        model.restart { listOf(WatchLayout.TEXT_ONLY).also { read++ } }
        assertEquals(StartView.Waiting, model.view.value)
        assertEquals(null, model.cards.value)
        assertEquals(listOf(WatchLayout.TEXT_ONLY), model.skeleton.value)
    }

    @Test
    fun `only the activity a recreation made starts restored, and only once`() {
        val model = HomeModel()

        assertEquals(false, model.attach())
        assertEquals(false, model.takeRestored())
        assertEquals(true, model.attach())
        assertEquals(true, model.takeRestored())
        assertEquals(false, model.takeRestored())
    }

    private val card = StackCard("a", "A", WatchLayout.ICON_TEXT, null, null, WatchSemantic.UNSPECIFIED, emptyList())
}
