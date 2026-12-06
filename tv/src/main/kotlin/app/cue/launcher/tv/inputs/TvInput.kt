package app.cue.launcher.tv.inputs

import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import androidx.compose.runtime.Immutable
import java.text.Collator

enum class InputKind { Tuner, Hdmi, Component, Composite, Scart, SVideo, Dvi, Vga, DisplayPort, Other }

enum class InputConnection { Connected, Standby, Disconnected }

// One of the TV's inputs as Home's row shows it. packageName is the TV input service's.
@Immutable
data class TvInput(
    val id: String,
    val label: String,
    val kind: InputKind,
    val passthrough: Boolean,
    val packageName: String,
    val connection: InputConnection = InputConnection.Connected,
)

// What OK on an input tries, in order.
sealed interface InputTarget {
    data class Passthrough(val inputId: String) : InputTarget

    data class Channels(val inputId: String) : InputTarget

    data class App(val packageName: String) : InputTarget
}

// A passthrough input (HDMI and the like) is switched to by its channel URI, which the TV's own TV
// app answers. A tuner is the channels of its input, else the app behind it.
fun inputTargetsOf(input: TvInput): List<InputTarget> =
    if (input.passthrough) {
        listOf(InputTarget.Passthrough(input.id))
    } else {
        listOf(InputTarget.Channels(input.id), InputTarget.App(input.packageName))
    }

// Which of what TvInputManager reports is a row tile: the passthrough inputs, and the tuners that come
// with the TV itself. Apps that bring channels of their own register tuner inputs too, but they are
// apps, in the dock and the grid already. An input the user hid in the TV's settings stays hidden, and
// a device behind a port (HDMI-CEC) is reached through its port.
fun isRowInput(passthrough: Boolean, type: Int, systemApp: Boolean, hidden: Boolean, parentId: String?): Boolean =
    !hidden && parentId == null && (passthrough || (type == TvInputInfo.TYPE_TUNER && systemApp))

fun inputKindOf(type: Int): InputKind = when (type) {
    TvInputInfo.TYPE_TUNER -> InputKind.Tuner
    TvInputInfo.TYPE_HDMI -> InputKind.Hdmi
    TvInputInfo.TYPE_COMPONENT -> InputKind.Component
    TvInputInfo.TYPE_COMPOSITE -> InputKind.Composite
    TvInputInfo.TYPE_SCART -> InputKind.Scart
    TvInputInfo.TYPE_SVIDEO -> InputKind.SVideo
    TvInputInfo.TYPE_DVI -> InputKind.Dvi
    TvInputInfo.TYPE_VGA -> InputKind.Vga
    TvInputInfo.TYPE_DISPLAY_PORT -> InputKind.DisplayPort
    else -> InputKind.Other
}

fun inputConnectionOf(state: Int): InputConnection = when (state) {
    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> InputConnection.Standby
    TvInputManager.INPUT_STATE_DISCONNECTED -> InputConnection.Disconnected
    else -> InputConnection.Connected
}

// The MDI glyph of :designsystem's set for each kind.
val InputKind.glyph: String
    get() = when (this) {
        InputKind.Tuner -> "video-input-antenna"
        InputKind.Hdmi -> "video-input-hdmi"
        InputKind.Component -> "video-input-component"
        InputKind.Composite -> "audio-video"
        InputKind.Scart -> "video-input-scart"
        InputKind.SVideo -> "video-input-svideo"
        InputKind.Dvi, InputKind.Vga, InputKind.DisplayPort -> "monitor"
        InputKind.Other -> "television"
    }

// The TV reports its inputs in no stable order: the tuners first, as on Google TV's own input list,
// then the rest by label, numbers by value, so HDMI 2 comes before HDMI 10.
fun sortedInputs(inputs: List<TvInput>, collator: Collator): List<TvInput> =
    inputs.sortedWith(
        compareBy<TvInput> { it.kind != InputKind.Tuner }
            .then { a, b -> compareLabels(a.label, b.label, collator) }
            .thenBy { it.id },
    )

private fun compareLabels(a: String, b: String, collator: Collator): Int {
    val left = LABEL_PARTS.findAll(a).map { it.value }.toList()
    val right = LABEL_PARTS.findAll(b).map { it.value }.toList()
    left.zip(right).forEach { (x, y) ->
        val xNumber = x.toBigIntegerOrNull()
        val yNumber = y.toBigIntegerOrNull()
        val order = if (xNumber != null && yNumber != null) xNumber.compareTo(yNumber) else collator.compare(x, y)
        if (order != 0) return order
    }
    return left.size.compareTo(right.size)
}

private val LABEL_PARTS = Regex("""\d+|\D+""")
