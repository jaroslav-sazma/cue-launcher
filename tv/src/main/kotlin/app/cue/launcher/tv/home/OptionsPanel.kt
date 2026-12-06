package app.cue.launcher.tv.home

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import app.cue.launcher.tv.TvTokens

// The side a panel slides in from (01-UX-CHOVANI.md §8): the options from the right, the row filter
// from the left, next to the row it filters.
enum class PanelSide { Start, End }

// key is the request the panel shows: the same panel opened again is a new request with a fresh
// selection, even while the previous one is still leaving.
@Immutable
data class PanelContent(val key: Any, val kicker: String, val title: String, val items: List<String>)

// The side panel of options (01-UX-CHOVANI.md §8): from the right over a 30 % scrim, ↑↓ select, OK
// confirms, Back is the caller's to close it. It holds focus itself and draws the selection, so no
// item is a clickable of its own.
@Composable
internal fun OptionsPanel(content: PanelContent?, onChoose: (Int) -> Unit, modifier: Modifier = Modifier) {
    SidePanelLayer(content, modifier) { shown, active -> PanelBody(shown, active = active, onChoose = onChoose) }
}

@Composable
private fun PanelBody(content: PanelContent, active: Boolean, onChoose: (Int) -> Unit) {
    val selection = remember(content.key) { PanelSelection(content.items.size) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(content, active) {
        if (!active) return@LaunchedEffect
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (focus.requestFocus()) return@LaunchedEffect
        }
    }
    Column(
        modifier = Modifier
            .sidePanelBounds()
            .onPreviewKeyEvent { event -> active && selection.onKey(event, onChoose) }
            .focusRequester(focus)
            .focusable()
            .sidePanelSurface(),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
    ) {
        PanelHeader(content.kicker, content.title)
        content.items.forEachIndexed { index, label -> PanelItem(label, selected = index == selection.selected) }
    }
}

// ↑↓ select, OK confirms, ←→ go nowhere; Back passes through to the screen, which closes the panel.
@Stable
private class PanelSelection(private val count: Int) {
    var selected by mutableIntStateOf(0)
        private set

    private val confirm = ConfirmKey()

    fun onKey(event: KeyEvent, onChoose: (Int) -> Unit): Boolean = when {
        event.key == Key.DirectionUp -> {
            if (event.isDown) selected = (selected - 1).coerceAtLeast(0)
            true
        }
        event.key == Key.DirectionDown -> {
            if (event.isDown) selected = (selected + 1).coerceAtMost(count - 1)
            true
        }
        event.key == Key.DirectionLeft || event.key == Key.DirectionRight -> true
        event.isConfirm -> {
            if (confirm.completes(event)) onChoose(selected)
            true
        }
        else -> false
    }
}

@Composable
private fun PanelItem(label: String, selected: Boolean) {
    PanelItemFrame(selected) { PanelItemLabel(label, selected) }
}

// A tile fires onLongClick while the key is still held, the panel takes focus there, and the same
// press's key-up then lands here. A confirm therefore counts only when this node saw the press begin.
internal class ConfirmKey {
    private var armed = false

    fun completes(event: KeyEvent): Boolean = completes(event.nativeKeyEvent.action, event.nativeKeyEvent.repeatCount)

    fun completes(action: Int, repeatCount: Int): Boolean {
        val step = confirmStep(armed, action, repeatCount)
        armed = step.armed
        return step.completes
    }

    fun reset() {
        armed = false
    }
}

// The same trap where the rows are clickables of their own: a remote keeps repeating a held OK, and
// a clickable that gains focus mid-press takes a repeat for a press of its own, so the key-up would
// choose the first option of the page the long press just opened. Whatever belongs to a press that
// began before this instance saw it is to be swallowed.
internal class FreshPress {
    private var armed = false

    fun stale(action: Int, repeatCount: Int): Boolean {
        val before = armed
        armed = confirmStep(armed, action, repeatCount).armed
        return when (action) {
            ACTION_DOWN -> !armed
            ACTION_UP -> !before
            else -> false
        }
    }
}

internal data class ConfirmStep(val armed: Boolean, val completes: Boolean)

internal fun confirmStep(armed: Boolean, action: Int, repeatCount: Int): ConfirmStep = when (action) {
    ACTION_DOWN -> ConfirmStep(armed = armed || repeatCount == 0, completes = false)
    ACTION_UP -> ConfirmStep(armed = false, completes = armed)
    else -> ConfirmStep(armed, completes = false)
}
