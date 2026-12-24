package app.cue.launcher.feature.reader

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// A source picked from the full list that the row lacks stays pinned after All until another is picked
// there. Held above the tabs, so a website tab or the Sources page does not forget it or the scroll,
// and above the header's two layouts, so a rotation keeps the full list open.
@Stable
internal class SourceChipsState(
    val scroll: ScrollState,
    pinned: MutableState<Long?>,
    picking: MutableState<Boolean>,
) {

    var pinned by pinned

    var picking by picking

    var leading by mutableStateOf<Long?>(null)
        private set

    // Trap: the picked chip would bring only itself into view, at the row's edge with All just past
    // it, and its request would cancel this scroll; it waits (leading) until the scroll ends.
    fun pin(sources: List<Long>, id: Long, scope: CoroutineScope, spec: AnimationSpec<Float>) {
        pinned = id
        if (!SourceChipRules.leadsAfterPick(sources, id)) return
        leading = id
        scope.launch {
            try {
                scroll.animateScrollTo(0, spec)
            } finally {
                if (leading == id) leading = null
            }
        }
    }
}

@Composable
internal fun rememberSourceChipsState(): SourceChipsState {
    val scroll = rememberScrollState()
    val pinned = rememberSaveable { mutableStateOf<Long?>(null) }
    val picking = rememberSaveable { mutableStateOf(false) }
    return remember(scroll, pinned, picking) { SourceChipsState(scroll, pinned, picking) }
}
