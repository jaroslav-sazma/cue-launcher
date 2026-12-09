package app.cue.launcher.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.BuildConfig
import app.cue.launcher.tv.LocalAccentRoles
import app.cue.launcher.tv.R
import app.cue.launcher.tv.LocalTvAppearance
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.currentReducedMotion
import app.cue.launcher.tv.settings.NewsKeyStatus
import app.cue.launcher.tv.spec

// The launcher's settings (01-UX-CHOVANI.md §8, v0). Unlike the options panel every row here takes
// focus itself, since the key page needs a real text field; focus is kept inside while it is open.
@Composable
internal fun SettingsPanel(state: TvHomeState, modifier: Modifier = Modifier) {
    SidePanelLayer(state.panel as? HeaderPanel.Settings, modifier) { shown, active ->
        val open by rememberUpdatedState(active)
        val first = remember(shown.page) { FocusRequester() }
        // A long press opens a scene's dialog while the key is still held; the rest of that press
        // must not choose in it.
        val fresh = remember(shown.page, shown.scenes.dialog) { FreshPress() }
        FocusOnShow(shown.page, active, first)
        Column(
            modifier = Modifier
                .sidePanelBounds(width = shown.width)
                .onPreviewKeyEvent { event ->
                    shown.page == SettingsPage.Scenes && event.isConfirm &&
                        fresh.stale(event.nativeKeyEvent.action, event.nativeKeyEvent.repeatCount)
                }
                .focusProperties { onExit = { if (open) cancelFocusChange() } }
                .focusGroup()
                .sidePanelSurface(),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            when (shown.page) {
                SettingsPage.Main -> MainPage(state, first, shown.cameFrom)
                SettingsPage.NewsKey -> NewsKeyPage(state, first)
                SettingsPage.Genre -> GenrePage(state, first)
                SettingsPage.Country -> CountryPage(state, first)
                SettingsPage.Scenes -> ScenesPage(state, shown.scenes, first, active)
                SettingsPage.Manage -> ManagePage(state, first, active)
                SettingsPage.Licenses -> LicensesPage(state, shown.licenses, first, active)
                SettingsPage.ConfirmYoutube,
                SettingsPage.ConfirmHome,
                SettingsPage.ConfirmAutoStart,
                SettingsPage.HomeConsent,
                -> FeatureConfirmPage(state, shown.page, first)
            }
        }
    }
}

// Its rows scroll once they outgrow the panel; focus brings each into view.
@Composable
private fun ColumnScope.MainPage(state: TvHomeState, first: FocusRequester, cameFrom: SettingsPage?) {
    val genreOffered = state.hasNewsKey == true
    val focused = when (cameFrom) {
        SettingsPage.NewsKey -> SettingsPage.NewsKey
        SettingsPage.Genre, SettingsPage.Country -> if (genreOffered) cameFrom else SettingsPage.NewsKey
        SettingsPage.Scenes -> SettingsPage.Scenes
        SettingsPage.Manage -> SettingsPage.Manage
        SettingsPage.Licenses -> SettingsPage.Licenses
        SettingsPage.ConfirmYoutube -> SettingsPage.ConfirmYoutube
        SettingsPage.ConfirmHome, SettingsPage.ConfirmAutoStart, SettingsPage.HomeConsent -> SettingsPage.ConfirmHome
        SettingsPage.Main, null -> SettingsPage.Main
    }
    fun focusIf(page: SettingsPage) = if (focused == page) Modifier.focusRequester(first) else Modifier
    PanelHeader(stringResource(R.string.app_name), stringResource(R.string.tv_settings_title))
    // The whole room down to the footer, which then stays at the panel's foot as it always did.
    val scroll = rememberScrollState()
    PanelList {
        Column(
            modifier = Modifier
                .weight(1f)
                .panelListRoom(scroll)
                .verticalScroll(scroll)
                .padding(panelListPadding),
            verticalArrangement = Arrangement.spacedBy(TvTokens.Panel.itemGap),
        ) {
            MainRows(state, genreOffered, ::focusIf)
        }
    }
    Text(
        text = stringResource(R.string.tv_settings_footer, BuildConfig.VERSION_NAME),
        modifier = Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH),
        style = TvTokens.Type.label.spec.toTextStyle(TvTokens.Colors.textTertiary),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun MainRows(state: TvHomeState, genreOffered: Boolean, focusIf: (SettingsPage) -> Modifier) {
    SettingsRow(
        label = stringResource(R.string.tv_settings_system),
        supporting = stringResource(R.string.tv_settings_system_supporting),
        onClick = state::openSystemSettings,
        modifier = focusIf(SettingsPage.Main),
    )
    PanelDivider()
    SettingsRow(
        label = stringResource(R.string.tv_settings_news),
        supporting = stringResource(
            when (state.newsKeyStatus) {
                NewsKeyStatus.Usable -> R.string.tv_settings_news_on
                NewsKeyStatus.Rejected -> R.string.tv_settings_news_rejected
                NewsKeyStatus.Unreadable -> R.string.tv_settings_news_unreadable
                NewsKeyStatus.Unset, null -> R.string.tv_settings_news_off
            },
        ),
        onClick = { state.showSettingsPage(SettingsPage.NewsKey) },
        modifier = focusIf(SettingsPage.NewsKey),
    )
    GenreSettingsRow(state, offered = genreOffered, modifier = focusIf(SettingsPage.Genre))
    CountrySettingsRow(state, modifier = focusIf(SettingsPage.Country))
    InputsSettingsRow(state)
    SettingsRow(
        label = stringResource(R.string.tv_settings_scenes),
        supporting = scenesSupporting(state),
        onClick = { state.showSettingsPage(SettingsPage.Scenes) },
        modifier = focusIf(SettingsPage.Scenes),
    )
    ManageSettingsRow(state, modifier = focusIf(SettingsPage.Manage))
    AccentRow(
        base = state.baseAccent,
        sceneName = state.scenes.winner?.name?.takeIf { state.scenes.look?.accentRgb != null },
        onChoose = state::chooseAccent,
    )
    PanelDivider()
    FeatureRows(state, focusIf)
    PanelDivider()
    SettingsRow(
        label = stringResource(R.string.tv_settings_licenses),
        onClick = { state.showSettingsPage(SettingsPage.Licenses) },
        modifier = focusIf(SettingsPage.Licenses),
    )
    SettingsRow(label = stringResource(R.string.tv_settings_close), onClick = state::closePanel)
}

@Composable
private fun NewsKeyPage(state: TvHomeState, first: FocusRequester) {
    // Not saveable: the draft of a secret must never reach the instance-state Bundle.
    val draft = remember { TextFieldState() }
    val status = state.newsKeyStatus
    val keySet = status == NewsKeyStatus.Usable
    val keyStored = status != null && status != NewsKeyStatus.Unset
    PanelHeader(stringResource(R.string.tv_settings_news), stringResource(R.string.tv_settings_key_title))
    Column(
        modifier = Modifier.padding(
            start = TvTokens.Panel.itemPaddingH,
            end = TvTokens.Panel.itemPaddingH,
            bottom = TvTokens.Settings.rowGap,
        ),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Settings.rowGap),
    ) {
        val description = TvTokens.Settings.description
        Text(
            text = stringResource(R.string.tv_settings_key_description),
            style = description.spec.toTextStyle(TvTokens.Colors.textSecondary),
            maxLines = description.maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
                when (status) {
                    NewsKeyStatus.Usable -> R.string.tv_settings_key_set
                    NewsKeyStatus.Rejected -> R.string.tv_settings_key_rejected
                    NewsKeyStatus.Unreadable -> R.string.tv_settings_key_unreadable
                    NewsKeyStatus.Unset, null -> R.string.tv_settings_key_unset
                },
            ),
            style = TvTokens.Type.label.spec.toTextStyle(
                if (keySet) LocalAccentRoles.current.eyebrow else TvTokens.Colors.textTertiary,
            ),
            maxLines = 1,
        )
    }
    // Focus lands where the page is going: on the field, which brings up the keyboard, while there is
    // no usable key, on Remove once there is one. A key that does not work can still be removed.
    SecretField(
        draft = draft,
        placeholder = stringResource(R.string.tv_settings_key_placeholder),
        keyboardType = KeyboardType.Password,
        onDone = { state.saveNewsKey(draft.text.toString()) },
        modifier = if (keySet) Modifier else Modifier.focusRequester(first),
    )
    SettingsRow(
        label = stringResource(R.string.tv_settings_key_save),
        onClick = { state.saveNewsKey(draft.text.toString()) },
    )
    if (keyStored) {
        SettingsRow(
            label = stringResource(R.string.tv_settings_key_remove),
            onClick = state::removeNewsKey,
            modifier = if (keySet) Modifier.focusRequester(first) else Modifier,
        )
    }
    SettingsRow(
        label = stringResource(R.string.tv_settings_back),
        onClick = state::leaveKeyPage,
    )
}

@Composable
internal fun SettingsRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    wraps: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val lines = if (wraps) TvTokens.Settings.WRAPPED_LINES else null
    PanelItemFrame(
        selected = focused,
        modifier = modifier
            .followFocus { focused = it }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        tall = supporting != null || wraps,
    ) {
        if (supporting == null) {
            PanelItemLabel(label, focused, maxLines = lines)
        } else {
            RowTexts(label, supporting, focused, lines)
        }
    }
}

// lines lets a row too long for the panel wrap instead of cutting its words off.
@Composable
internal fun RowTexts(label: String, supporting: String, selected: Boolean, lines: Int? = null) {
    Column {
        PanelItemLabel(label, selected, maxLines = lines)
        val role = TvTokens.Settings.supporting
        Text(
            text = supporting,
            style = role.spec.toTextStyle(
                if (selected) TvTokens.Focus.Control.content else TvTokens.Colors.textTertiary,
            ),
            maxLines = lines ?: 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun scenesSupporting(state: TvHomeState): String {
    val scenes = state.scenes
    val winner = scenes.winner
    return when {
        winner != null -> stringResource(R.string.tv_settings_scenes_applies, winner.name)
        scenes.scenes.isEmpty() -> stringResource(R.string.tv_settings_scenes_none)
        else -> stringResource(R.string.tv_settings_scenes_none_applies)
    }
}

// The swatches mark the user's own accent; while a scene's stands over it, a quiet line says so.
@Composable
private fun AccentRow(base: Int, sceneName: String?, onChoose: (Int) -> Unit) {
    val current = base and RGB_MASK
    val requesters = remember { accentChoices.map { FocusRequester() } }
    val applied = accentChoices.indexOfFirst { it.rgb == current }
    var focused by remember { mutableStateOf<Int?>(null) }
    val named = accentChoices.getOrNull(focused ?: applied)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = TvTokens.Panel.itemPaddingH, vertical = TvTokens.Settings.rowPaddingV),
        verticalArrangement = Arrangement.spacedBy(TvTokens.Settings.rowGap),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.tv_settings_accent),
                modifier = Modifier.weight(1f),
                style = TvTokens.Panel.item.spec.toTextStyle(TvTokens.Colors.textOnBackdrop),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (named != null) {
                Text(
                    text = stringResource(named.name),
                    style = TvTokens.Settings.supporting.spec.toTextStyle(TvTokens.Colors.textTertiary),
                    maxLines = 1,
                )
            }
        }
        Row(
            modifier = Modifier
                .focusRestorer(requesters.getOrElse(applied) { requesters.first() })
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(TvTokens.Settings.swatchGap),
        ) {
            accentChoices.forEachIndexed { index, choice ->
                Swatch(
                    choice = choice,
                    applied = index == applied,
                    onClick = { onChoose(choice.rgb) },
                    modifier = Modifier
                        .focusRequester(requesters[index])
                        .onFocusChanged { state ->
                            if (state.isFocused) focused = index else if (focused == index) focused = null
                        },
                )
            }
        }
        if (sceneName != null) {
            Text(
                text = stringResource(R.string.tv_settings_accent_scene, sceneName),
                style = TvTokens.Settings.supporting.spec.toTextStyle(TvTokens.Colors.textTertiary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Swatch(choice: AccentChoice, applied: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val reducedMotion = currentReducedMotion
    val spec = TvTokens.Motion.focusScale.spring.spec<Float>(reducedMotion)
    val focus by animateFloatAsState(if (focused) 1f else 0f, spec, label = "swatchFocus")
    val name = stringResource(choice.name)
    Box(
        modifier = modifier
            .size(TvTokens.Settings.swatch)
            .semantics {
                contentDescription = name
                selected = applied
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .graphicsLayer {
                val grown = if (reducedMotion) (if (focused) 1f else 0f) else focus
                val scale = 1f + (TvTokens.Focus.Card.SCALE - 1f) * grown
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                if (focus > 0f) {
                    val ring = TvTokens.Focus.Card.ring.toPx()
                    drawCircle(
                        color = TvTokens.Colors.focusRing.copy(alpha = focus),
                        radius = size.minDimension / 2 + TvTokens.Settings.swatchRingGap.toPx() + ring / 2,
                        style = Stroke(ring),
                    )
                }
            }
            .clip(CircleShape)
            .background(Color(OPAQUE or choice.rgb.toLong())),
        contentAlignment = Alignment.Center,
    ) {
        if (applied) {
            GlyphIcon(name = GLYPH_CHECK, size = TvTokens.Settings.swatchCheck, tint = TvTokens.Focus.Control.content)
        }
    }
}

// A secret — the News key, the parent PIN — is typed on the system keyboard, which comes up with
// focus on the field, as on Google TV's own fields. ↑↓ always leave the field: Compose moves focus
// on them only for a hardware D-pad and keeps a virtual one's (adb, a phone remote app) for the
// cursor.
@Composable
internal fun SecretField(
    draft: TextFieldState,
    placeholder: String,
    keyboardType: KeyboardType,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(TvTokens.Size.SidePanel.itemRadius)
    val ink = if (focused) TvTokens.Focus.Control.content else TvTokens.Colors.textPrimary
    BasicSecureTextField(
        state = draft,
        modifier = modifier
            .followFocus { focused = it }
            .onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionUp -> FocusDirection.Up
                    Key.DirectionDown -> FocusDirection.Down
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                true
            }
            .fillMaxWidth()
            .height(TvTokens.Size.SidePanel.itemH)
            .scale(if (focused) TvTokens.Panel.ITEM_SELECTED_SCALE else 1f)
            .background(if (focused) TvTokens.Focus.Control.fill else LocalTvAppearance.current.glass.thick, shape)
            .border(
                TvTokens.Material.Thick.edgeWidth,
                if (focused) Color.Transparent else LocalTvAppearance.current.glass.thickEdge,
                shape,
            ),
        textStyle = TvTokens.Panel.item.spec.toTextStyle(ink),
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false,
            keyboardType = keyboardType,
            imeAction = ImeAction.Done,
        ),
        // Overriding Done drops its default, which hides the keyboard; the leanback IME would then
        // cover the toast the save answers with.
        onKeyboardAction = {
            keyboard?.hide()
            onDone()
        },
        cursorBrush = SolidColor(ink),
        textObfuscationMode = TextObfuscationMode.RevealLastTyped,
        decorator = { field ->
            Box(Modifier.padding(horizontal = TvTokens.Panel.itemPaddingH), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = TvTokens.Panel.item.spec.toTextStyle(
                            if (focused) TvTokens.Focus.Control.content else TvTokens.Colors.textTertiary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            }
        },
    )
}

private const val RGB_MASK = 0xFFFFFF
private const val OPAQUE = 0xFF000000
private const val GLYPH_CHECK = "check"
