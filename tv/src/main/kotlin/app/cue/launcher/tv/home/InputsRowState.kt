package app.cue.launcher.tv.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cue.launcher.tv.inputs.TvInput

// The Inputs row's memory, like the other rows'; the input id is the key. switchedOn is the settings'
// switch and reported what the TV reports while it is on, each null before its first read, reported
// again after each switching on (see InputsReport); a scene may still hide the row.
@Stable
class InputsRowState : KeyedRowState() {

    var switchedOn: Boolean? by mutableStateOf(null)
        private set

    var items: List<TvInput> by mutableStateOf(emptyList())
        private set

    var reported: List<TvInput>? by mutableStateOf(null)
        private set

    override var cardKeys: List<String> = emptyList()
        private set

    private var shownOnHome = true

    val rememberedItem: TvInput?
        get() = rememberedKey?.let { key -> items.firstOrNull { it.id == key } }

    val entryKey: String?
        get() = rememberedKey?.takeIf { key -> items.any { it.id == key } } ?: items.firstOrNull()?.id

    fun accept(next: List<TvInput>?) {
        reported = next
        apply()
    }

    fun switch(on: Boolean?) {
        switchedOn = on
    }

    // A row a scene hides holds nothing, so it hands focus on like a row that emptied.
    fun showOnHome(shown: Boolean) {
        if (shown == shownOnHome) return
        shownOnHome = shown
        apply()
    }

    private fun apply() {
        val oldKeys = cardKeys
        val next = if (shownOnHome) reported.orEmpty() else emptyList()
        items = next
        cardKeys = next.map { it.id }
        moveKeys(oldKeys, cardKeys)
    }
}
