package app.cue.launcher.feature.reader

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// The sources in the user's order. The rows make way while a row is held, and only the drop is written.
// The order moved here stays the shown one until the page goes, so no row jumps back while the write
// comes round; a write that failed gives the stored order back.
@Stable
@Suppress("TooManyFunctions")
internal class SourceReorder(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val settle: AnimationSpec<Float>,
    private val write: suspend (Long, Int) -> Boolean,
) {
    var held by mutableStateOf<Long?>(null)
        private set

    private var order by mutableStateOf<List<Long>?>(null)

    // The held row's top, where the finger has it; its slot in the list only follows.
    private var top by mutableFloatStateOf(0f)

    // Scrolls at the edges while a row is held, then brings the dropped one to its slot.
    private var job: Job? = null

    fun shown(rows: List<SourceRowUi>): List<SourceRowUi> = order?.let { inOrder(rows, it) } ?: rows

    fun move(rows: List<SourceRowUi>, id: Long, to: Int) {
        order = rows.map { it.feedId }
        place(id, to)
        store(id)
    }

    fun grab(rows: List<SourceRowUi>, id: Long) {
        val slot = slotOf(id) ?: return
        job?.cancel()
        order = rows.map { it.feedId }
        top = slot.offset.toFloat()
        held = id
        job = scope.launch { scrollAtEdges() }
    }

    fun drag(delta: Float) {
        top += delta
        makeWay()
    }

    fun drop() {
        val id = held ?: return
        store(id)
        job?.cancel()
        job = scope.launch {
            animate(shift(), 0f, animationSpec = settle) { left, _ ->
                slotOf(id)?.let { top = it.offset + left }
            }
            held = null
        }
    }

    fun shift(): Float = slotOf(held)?.let { top - it.offset } ?: 0f

    private fun slotOf(id: Long?): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }

    private fun makeWay() {
        val slot = slotOf(held) ?: return
        val to = reorderTarget(list.layoutInfo.visibleItemsInfo, slot, top)
        if (to != slot.index) place(slot.key as Long, to)
    }

    // Trap: the lazy list follows its first row by the key, so a row moved from there or to there would
    // scroll it; asking for the place it is at keeps it still. The rows can hold a source the order does
    // not know yet, so the place can lie past its end.
    private fun place(id: Long, to: Int) {
        val ids = order ?: return
        order = (ids - id).toMutableList().apply { add(to.coerceAtMost(size), id) }
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    }

    private fun store(id: Long) {
        val to = order?.indexOf(id) ?: return
        scope.launch { if (!write(id, to)) order = null }
    }

    // The further over the edge the row is held, the faster.
    private suspend fun scrollAtEdges() {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val over = overEdge()
            if (over != 0f) {
                list.scrollBy(over * EDGE_SPEED * (now - last) / NANOS)
                makeWay()
            }
            last = now
        }
    }

    private fun overEdge(): Float {
        val size = slotOf(held)?.size ?: return 0f
        val info = list.layoutInfo
        val end = info.viewportEndOffset - info.afterContentPadding
        return if (top < 0) top else (top + size - end).coerceAtLeast(0f)
    }
}

// A source the order does not know was added since, at the end.
internal fun inOrder(rows: List<SourceRowUi>, order: List<Long>): List<SourceRowUi> {
    val places = order.withIndex().associate { (place, id) -> id to place }
    return rows.sortedBy { places[it.feedId] ?: Int.MAX_VALUE }
}

// The held row takes a neighbour's place once its middle is past the neighbour's, which holds after they
// have changed places too, however their heights differ.
internal fun reorderTarget(rows: List<LazyListItemInfo>, held: LazyListItemInfo, top: Float): Int {
    val middle = top + held.size / 2f
    return rows.lastOrNull { it.index > held.index && it.offset + it.size / 2f < middle }?.index
        ?: rows.firstOrNull { it.index < held.index && it.offset + it.size / 2f > middle }?.index
        ?: held.index
}

@Composable
internal fun rememberSourceReorder(list: LazyListState, write: suspend (Long, Int) -> Boolean): SourceReorder {
    val scope = rememberCoroutineScope()
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    return remember(list, scope, settle, write) { SourceReorder(list, scope, settle, write) }
}

@Composable
internal fun Modifier.reorderHandle(reorder: SourceReorder, rows: List<SourceRowUi>, id: Long): Modifier {
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(rows)
    return pointerInput(reorder, id) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                reorder.grab(current, id)
            },
            onDragEnd = reorder::drop,
            onDragCancel = reorder::drop,
            onDrag = { change, delta ->
                change.consume()
                reorder.drag(delta.y)
            },
        )
    }
}

internal fun Modifier.heldRow(reorder: SourceReorder): Modifier =
    zIndex(1f).graphicsLayer { translationY = reorder.shift() }

private const val EDGE_SPEED = 8f

private const val NANOS = 1_000_000_000f
