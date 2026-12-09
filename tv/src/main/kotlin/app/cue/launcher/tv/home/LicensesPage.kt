package app.cue.launcher.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.R
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.moveSpec
import app.cue.launcher.tv.spec
import app.cue.launcher.tv.settings.LicenseNotice
import app.cue.launcher.tv.settings.readLicenseNotice
import kotlinx.coroutines.launch

// The license texts the APK carries (Settings → Open-source licenses), as the phone lists them: OK on
// one opens its text, which ↑↓ scroll; Back returns to the list, then to the settings.
@Composable
internal fun ColumnScope.LicensesPage(
    state: TvHomeState,
    view: LicensesView,
    first: FocusRequester,
    active: Boolean,
) {
    FocusOnShow(view, active, first)
    val notice = view.notice
    if (view.reading && notice != null) {
        LicenseTextPage(state, notice, first)
    } else {
        LicenseList(state, notice ?: LicenseNotice.entries.first(), first)
    }
}

@Composable
private fun ColumnScope.LicenseList(state: TvHomeState, focused: LicenseNotice, first: FocusRequester) {
    PanelHeader(stringResource(R.string.tv_settings_title), stringResource(R.string.tv_settings_licenses))
    val scroll = rememberScrollState()
    PanelList {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .panelListRoom(scroll)
                .verticalScroll(scroll)
                .padding(panelListPadding),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            LicenseNotice.entries.forEach { notice ->
                SettingsRow(
                    label = stringResource(notice.title),
                    supporting = stringResource(notice.covers),
                    onClick = { state.showSettingsPage(SettingsPage.Licenses, reading = notice) },
                    modifier = if (notice == focused) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = { state.showSettingsPage(SettingsPage.Main) },
    )
}

// The text takes focus itself, so ↑↓ scroll it rather than look for something to focus in it; at
// either end they pass on, ↓ to Back under it.
@Composable
private fun ColumnScope.LicenseTextPage(state: TvHomeState, notice: LicenseNotice, first: FocusRequester) {
    val assets = LocalContext.current.assets
    val text by produceState<LicenseText>(LicenseText.Loading, notice, assets) {
        value = readLicenseNotice(assets, notice)?.let(LicenseText::Read) ?: LicenseText.Missing
    }
    val list = rememberLazyListState()
    PanelHeader(stringResource(R.string.tv_settings_licenses), stringResource(notice.title))
    val description = TvTokens.Settings.description
    Text(
        text = stringResource(notice.covers),
        modifier = Modifier.padding(
            start = TvTokens.Panel.itemPaddingH,
            end = TvTokens.Panel.itemPaddingH,
            bottom = TvTokens.Settings.rowGap,
        ),
        style = description.spec.toTextStyle(TvTokens.Colors.textTertiary),
        maxLines = description.maxLines,
        overflow = TextOverflow.Ellipsis,
    )
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .focusRequester(first)
            .scrollingText(list),
    ) {
        val role = TvTokens.Licenses.text
        when (val shown = text) {
            LicenseText.Loading -> Unit
            LicenseText.Missing -> Text(
                text = stringResource(R.string.tv_licenses_missing),
                modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH),
                style = role.toTextStyle(TvTokens.Colors.textSecondary),
            )
            // The arrows scroll it from the box around it, which holds the focus.
            is LicenseText.Read -> LazyColumn(
                state = list,
                modifier = Modifier.fadingEnds(list),
                userScrollEnabled = false,
                verticalArrangement = Arrangement.spacedBy(TvTokens.Licenses.paragraphGap),
            ) {
                items(shown.paragraphs) { paragraph ->
                    Text(
                        text = paragraph,
                        modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH),
                        style = role.toTextStyle(TvTokens.Colors.textPrimary),
                    )
                }
            }
        }
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = { state.showSettingsPage(SettingsPage.Licenses) },
    )
}

// Nothing inside a text that holds focus to scroll it lights up, so the box wears the cards' ring.
@Composable
internal fun Modifier.scrollingText(list: LazyListState, enabled: Boolean = true): Modifier {
    var focused by remember { mutableStateOf(false) }
    val spec = TvTokens.Motion.focusScale.spring.spec<Float>(currentReducedMotion)
    val ring by animateFloatAsState(if (focused) 1f else 0f, spec, label = "textFocus")
    return scrollOnArrows(list)
        .border(
            TvTokens.Focus.Card.ring,
            TvTokens.Colors.focusRing.copy(alpha = ring),
            RoundedCornerShape(TvTokens.Size.SidePanel.itemRadius),
        )
        .padding(vertical = TvTokens.Licenses.ringInset)
        .followFocus { focused = it }
        .focusable(enabled)
}

@Composable
private fun Modifier.scrollOnArrows(list: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    val glide = TvTokens.Motion.rowScroll.moveSpec<Float>(currentReducedMotion)
    return onPreviewKeyEvent { event ->
        val forward = when (event.key) {
            Key.DirectionDown -> true
            Key.DirectionUp -> false
            else -> return@onPreviewKeyEvent false
        }
        val room = if (forward) list.canScrollForward else list.canScrollBackward
        if (room && event.type == KeyEventType.KeyDown) {
            val step = list.layoutInfo.viewportSize.height * TvTokens.Licenses.SCROLL_SHARE
            scope.launch { list.animateScrollBy(if (forward) step else -step, glide) }
        }
        room
    }
}

private sealed interface LicenseText {
    data object Loading : LicenseText

    data object Missing : LicenseText

    data class Read(val paragraphs: List<String>) : LicenseText
}
