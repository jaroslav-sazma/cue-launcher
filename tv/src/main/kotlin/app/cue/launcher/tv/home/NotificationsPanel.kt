package app.cue.launcher.tv.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.notifications.AppIcons
import app.cue.launcher.tv.notifications.TvNotification
import app.cue.launcher.tv.notifications.appIconOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun NotificationsPanel(state: TvHomeState, modifier: Modifier = Modifier) {
    SidePanelLayer(state.panel as? HeaderPanel.Notifications, modifier) { shown, active ->
        val open by rememberUpdatedState(active)
        val shade = state.bell.current
        val items = if (shade.connected) shade.items else emptyList()
        val options = shown.options?.let { key -> items.firstOrNull { it.key == key } }
        LaunchedEffect(shown.options, items) {
            if (shown.options != null && options == null) state.bell.closeOptions()
        }
        val fresh = remember(shown.options, shade.granted) { FreshPress() }
        val icons = remember { AppIcons() }
        Column(
            modifier = Modifier
                .sidePanelBounds()
                .onPreviewKeyEvent { event ->
                    event.isConfirm && fresh.stale(event.nativeKeyEvent.action, event.nativeKeyEvent.repeatCount)
                }
                .focusProperties { onExit = { if (open) cancelFocusChange() } }
                .focusGroup()
                .sidePanelSurface(),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            when {
                !shade.granted -> AccessPage(state, shown, active)
                options != null -> OptionsPage(state, options, active)
                else -> ListPage(state, shown, items, icons, active, connecting = !shade.connected)
            }
        }
    }
}

private sealed interface ListSpot {
    data class Item(val key: String, val index: Int) : ListSpot

    data object ClearAll : ListSpot

    data object Empty : ListSpot
}

@Composable
private fun ColumnScope.ListPage(
    state: TvHomeState,
    shown: HeaderPanel.Notifications,
    items: List<TvNotification>,
    icons: AppIcons,
    active: Boolean,
    connecting: Boolean,
) {
    PanelHeader(stringResource(R.string.app_name), stringResource(R.string.tv_notifications_title))
    val list = rememberLazyListState()
    val rows = remember { HashMap<String, FocusRequester>() }
    val clearAll = remember { FocusRequester() }
    val empty = remember { FocusRequester() }
    var spot by remember { mutableStateOf<ListSpot?>(null) }
    val clearable = items.any { it.clearable }
    val requesterOf = { key: String -> rows.getOrPut(key) { FocusRequester() } }
    val live by rememberUpdatedState(items)
    ListFocusEffects(ListFocus(list, { live }, requesterOf, empty), items, shown, active) { spot }

    if (items.isEmpty()) {
        QuietLine(
            text = stringResource(
                if (connecting) R.string.tv_notifications_connecting else R.string.tv_notifications_empty,
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(empty)
                .onFocusChanged { if (it.isFocused) spot = ListSpot.Empty },
        )
    } else {
        PanelList {
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).panelListRoom(list),
                contentPadding = panelListPadding,
                verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
            ) {
                itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
                    NotificationRow(
                        item = item,
                        icons = icons,
                        onClick = { state.bell.openItem(item) },
                        onLongClick = { state.bell.showOptions(item) },
                        modifier = Modifier
                            .focusRequester(requesterOf(item.key))
                            .onFocusChanged { if (it.isFocused) spot = ListSpot.Item(item.key, index) },
                    )
                }
            }
        }
    }
    PanelDivider()
    if (clearable) {
        SettingsRow(
            label = stringResource(R.string.tv_notifications_clear_all),
            onClick = state.bell::dismissAll,
            modifier = Modifier
                .focusRequester(clearAll)
                .onFocusChanged { if (it.isFocused) spot = ListSpot.ClearAll },
        )
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_close),
        onClick = state::closePanel,
        modifier = Modifier.onFocusChanged { if (it.isFocused) spot = null },
    )
}

@Composable
private fun QuietLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier
            .fillMaxWidth()
            .focusable()
            .padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Settings.rowPaddingV),
        style = TvTokens.Panel.item.spec.toTextStyle(TvTokens.Colors.textTertiary),
        maxLines = 1,
    )
}

private class ListFocus(
    val list: LazyListState,
    val items: () -> List<TvNotification>,
    val requesterOf: (String) -> FocusRequester,
    val empty: FocusRequester,
) {
    // The row is looked up anew on every attempt: the one aimed at can be removed before focus lands,
    // and then its neighbour takes it. A row out of view is not composed, so the list scrolls to it.
    suspend fun focusRow(index: (List<TvNotification>) -> Int) {
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            val items = items()
            val at = index(items)
            val target = items.getOrNull(at)?.let { requesterOf(it.key) } ?: empty
            if (target !== empty && list.layoutInfo.visibleItemsInfo.none { it.index == at }) list.scrollToItem(at)
            if (target.requestFocus()) return
        }
    }
}

@Composable
private fun ListFocusEffects(
    focus: ListFocus,
    items: List<TvNotification>,
    shown: HeaderPanel.Notifications,
    active: Boolean,
    spot: () -> ListSpot?,
) {
    val clearable = items.any { it.clearable }
    LaunchedEffect(shown, active) {
        if (!active) return@LaunchedEffect
        focus.focusRow { now ->
            now.indexOfFirst { it.key == shown.focusKey }.takeIf { it >= 0 }
                ?: shown.focusIndex.coerceAtMost(now.lastIndex)
        }
    }
    // A row removed under focus — closed here, or by its app — hands focus to the one now in its place.
    LaunchedEffect(items, clearable, active) {
        if (!active) return@LaunchedEffect
        when (val at = spot()) {
            is ListSpot.Item ->
                if (items.none { it.key == at.key }) focus.focusRow { now -> at.index.coerceAtMost(now.lastIndex) }
            ListSpot.ClearAll -> if (!clearable) focus.focusRow { 0 }
            ListSpot.Empty -> if (items.isNotEmpty()) focus.focusRow { 0 }
            null -> Unit
        }
    }
}

@Composable
private fun NotificationRow(
    item: TvNotification,
    icons: AppIcons,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    PanelItemFrame(
        selected = focused,
        modifier = modifier
            .followFocus { focused = it }
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            ),
        tall = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NotificationIcon(item, icons, focused)
            Spacer(Modifier.width(TvTokens.Notifications.iconGap))
            val detail = item.detail
            if (detail == null) PanelItemLabel(item.headline, focused) else RowTexts(item.headline, detail, focused)
        }
    }
}

@Composable
private fun NotificationIcon(item: TvNotification, icons: AppIcons, selected: Boolean) {
    val context = LocalContext.current
    val size = TvTokens.Notifications.icon
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState(icons.cached(item.packageName, sizePx), item.packageName, sizePx) {
        value = icons.iconOf(item.packageName, sizePx) {
            withContext(Dispatchers.IO) { appIconOf(context, item, sizePx) }
        }
    }
    val shown = icon
    if (shown != null) {
        Image(
            bitmap = shown,
            contentDescription = null,
            modifier = Modifier.size(size).clip(RoundedCornerShape(TvTokens.Notifications.iconRadius)),
        )
    } else {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            GlyphIcon(
                name = GLYPH_NOTIFICATION,
                size = TvTokens.Notifications.glyph,
                tint = if (selected) TvTokens.Focus.Control.content else TvTokens.Colors.textSecondary,
            )
        }
    }
}

@Composable
private fun OptionsPage(state: TvHomeState, item: TvNotification, active: Boolean) {
    PanelHeader(stringResource(R.string.tv_options), item.headline)
    val first = remember(item.key) { FocusRequester() }
    FocusOnShow(item.key, active, first)
    notificationOptionsFor(item).forEachIndexed { index, option ->
        SettingsRow(
            label = stringResource(option.label),
            onClick = { state.bell.choose(option) },
            modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
        )
    }
}

@Composable
internal fun FocusOnShow(key: Any?, active: Boolean, target: FocusRequester) {
    LaunchedEffect(key, active) {
        if (!active) return@LaunchedEffect
        repeat(FOCUS_ATTEMPT_FRAMES) {
            withFrameNanos {}
            if (target.requestFocus()) return@LaunchedEffect
        }
    }
}

private const val GLYPH_NOTIFICATION = "bell-outline"
