package app.cue.launcher.feature.drawer

import android.graphics.Rect
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import app.cue.launcher.R
import app.cue.launcher.data.contacts.Contact
import app.cue.launcher.data.drawer.HiddenAppRepository
import app.cue.launcher.data.launchlog.LaunchLogRepository
import app.cue.launcher.data.layout.ComponentRef
import app.cue.launcher.data.settings.DrawerSettings
import app.cue.launcher.data.settings.SettingsRepository
import app.cue.launcher.designsystem.CutTopCornersShape
import app.cue.launcher.designsystem.GlassLevel
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.LocalCueColors
import app.cue.launcher.designsystem.TileSurface
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.backPreview
import app.cue.launcher.designsystem.rememberBackPreview
import app.cue.launcher.designsystem.rememberReducedMotion
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.feature.drawer.search.appSearchIndexOf
import app.cue.launcher.feature.drawer.vault.DrawerVault
import app.cue.launcher.feature.drawer.vault.Vault
import app.cue.launcher.feature.drawer.vault.vaultOf
import app.cue.launcher.system.ActionExecutor
import app.cue.launcher.system.ActionOutcome
import app.cue.launcher.system.ContactsRepository
import app.cue.launcher.system.HomeRoleStatus
import app.cue.launcher.system.LauncherAppsRepository
import app.cue.launcher.system.SearchableApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlin.math.roundToInt

@Composable
fun IntentDrawer(
    launcherApps: LauncherAppsRepository,
    launchLog: LaunchLogRepository,
    contacts: ContactsRepository,
    hiddenApps: HiddenAppRepository,
    settings: SettingsRepository,
    drawerSettings: DrawerSettings,
    actions: ActionExecutor,
    drag: DrawerDrag,
    roleStatus: HomeRoleStatus,
    memory: DrawerMemory,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCueColors.current
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val query = rememberTextFieldState()
    val catalog by drawerCatalog(launcherApps, launchLog, hiddenApps, memory)
    val contactIndex by contactCatalog(contacts, settings, memory)
    val search by drawerSearch(catalog.index, contactIndex, query)

    val dismiss: () -> Unit = {
        keyboard?.hide()
        onClose()
    }

    val leave: (Boolean) -> Unit = { done ->
        if (done) dismiss() else Toast.makeText(context, R.string.home_launch_failed, Toast.LENGTH_SHORT).show()
    }
    val launch = drawerLaunch(launcherApps, roleStatus, query, onLaunched = leave) {
        dismiss()
        onOpenSettings()
    }
    val contactAction: (ContactAction, Contact, Rect?) -> Unit = { action, contact, bounds ->
        leave(actions.perform(action, contact, bounds) == ActionOutcome.DONE)
    }
    val rows = drawerRows(
        settings = drawerSettings,
        onAsk = { text, bounds -> leave(actions.askAi(text, bounds) == ActionOutcome.DONE) },
        onWeb = { text, bounds -> leave(actions.searchWeb(text, bounds) == ActionOutcome.DONE) },
    )

    val backPreview = rememberBackPreview(
        onDismiss = dismiss,
        onStart = { keyboard?.hide() },
        onCancel = { keyboard?.show() },
    )
    val reducedMotion = rememberReducedMotion()
    DrawerKeyboard(focusRequester, keyboard, drag)

    DrawerContent(
        query = query,

        hint = stringResource(
            if (drawerSettings.contacts) R.string.drawer_search_hint else R.string.drawer_search_hint_apps,
        ),
        search = search,
        rows = rows,
        vault = catalog.vault,
        focusRequester = focusRequester,
        launcherApps = launcherApps,
        drag = drag,
        onLaunch = launch,
        onContact = contactAction,
        modifier = modifier
            .backPreview(backPreview, reducedMotion)
            .background(colors.glass(GlassLevel.THIN))
            .drawerSwipeDown(dismiss)
            .drawerCloseOnOverscroll(dismiss),
    )
}

@Composable
private fun drawerLaunch(
    launcherApps: LauncherAppsRepository,
    roleStatus: HomeRoleStatus,
    query: TextFieldState,
    onLaunched: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
): (ComponentRef, Rect?) -> Unit {
    val ownPackage = LocalContext.current.packageName
    return { component, sourceBounds ->
        val fromSearch = query.text.isNotEmpty()
        if (opensLauncherSettings(component, ownPackage, launcherApps.profiles.ownSerial, roleStatus)) {
            launcherApps.recordLaunch(component, fromSearch)
            onOpenSettings()
        } else {
            onLaunched(launcherApps.launch(component, sourceBounds, fromSearch))
        }
    }
}

@Composable
private fun DrawerContent(
    query: TextFieldState,
    hint: String,
    search: DrawerSearch,
    rows: DrawerRows,
    vault: Vault,
    focusRequester: FocusRequester,
    launcherApps: LauncherAppsRepository,
    drag: DrawerDrag,
    onLaunch: (ComponentRef, Rect?) -> Unit,
    onContact: (ContactAction, Contact, Rect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Read when the key is pressed, so the bar's callback outlives each new result rather than
    // recomposing the bar with every letter typed.
    val current by rememberUpdatedState(search)
    Layout(
        contents = listOf(
            {
                DrawerList(
                    search = search,
                    rows = rows,
                    query = query.text.toString(),
                    vault = vault,
                    launcherApps = launcherApps,
                    drag = drag,
                    onLaunch = onLaunch,
                    onContact = onContact,
                )
            },
            {
                DrawerBar(
                    query = query,
                    hint = hint,
                    focusRequester = focusRequester,

                    onSearch = {
                        current.enterApp?.let { onLaunch(it.app.component, null) }
                        current.enterContact?.let { onContact(ContactAction.OPEN, it.contact, null) }
                    },
                )
            },
        ),
        modifier = modifier.fillMaxSize(),
    ) { (list, bar), constraints ->
        // The bar follows the IME in its own measure, so the list takes its inset here: carried
        // through state, it recomposed the list on every frame of the IME, one frame late.
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val bars = bar.map { it.measure(loose) }
        val barHeight = bars.maxOfOrNull { it.height } ?: 0
        val inset = (barHeight - Tokens.Drawer.barOverlap.toPx()).roundToInt().coerceAtLeast(0)
        val lists = list.map { it.measure(loose.copy(maxHeight = (constraints.maxHeight - inset).coerceAtLeast(0))) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            lists.forEach { it.place(0, 0) }
            bars.forEach { it.place((constraints.maxWidth - it.width) / 2, constraints.maxHeight - it.height) }
        }
    }
}

@Composable
private fun drawerCatalog(
    launcherApps: LauncherAppsRepository,
    launchLog: LaunchLogRepository,
    hiddenApps: HiddenAppRepository,
    memory: DrawerMemory,
): State<DrawerCatalog> {
    val remembered = remember(memory) { memory.catalogAt(hiddenApps.revision, launcherApps::isCurrent) }
    return remember(launcherApps, launchLog, hiddenApps, memory) {
        combine(
            launcherApps.observeStampedApps().withoutRepeats(),
            launchLog.observeLaunchStats(),
            // Read again after the revision: a revision read after the emitted list could vouch for
            // a list older than it.
            hiddenApps.observeHidden().map {
                val revision = hiddenApps.revision
                revision to hiddenApps.hidden()
            },
        ) { apps, stats, (hiddenRevision, hidden) ->
            val visible = visibleApps(apps.apps, hidden)
            DrawerCatalog(
                index = appSearchIndexOf(visible, stats),
                vault = vaultOf(visible.map(SearchableApp::app)),
                stamp = CatalogStamp(apps = apps.stamp, hidden = hiddenRevision),
            )
        }.flowOn(Dispatchers.Default)
            .onEach { memory.catalog = it }
    }.collectAsStateWithLifecycle(initialValue = remembered)
}

@Stable
class DrawerRows(
    val ai: Boolean,
    val web: Boolean,
    val onAsk: (String, Rect?) -> Unit,
    val onWeb: (String, Rect?) -> Unit,
)

@Composable
private fun drawerRows(
    settings: DrawerSettings,
    onAsk: (String, Rect?) -> Unit,
    onWeb: (String, Rect?) -> Unit,
): DrawerRows = remember(settings.aiRow, settings.webRow, onAsk, onWeb) {
    DrawerRows(ai = settings.aiRow, web = settings.webRow, onAsk = onAsk, onWeb = onWeb)
}

@Composable
private fun DrawerList(
    search: DrawerSearch,
    rows: DrawerRows,
    query: String,
    vault: Vault,
    launcherApps: LauncherAppsRepository,
    drag: DrawerDrag,
    onLaunch: (ComponentRef, Rect?) -> Unit,
    onContact: (ContactAction, Contact, Rect?) -> Unit,
) {
    val modifier = Modifier
        .fillMaxSize()
        .clip(
            RoundedCornerShape(
                bottomStart = Tokens.Radius.drawerContentCorner,
                bottomEnd = Tokens.Radius.drawerContentCorner,
            ),
        )
        .windowInsetsPadding(WindowInsets.statusBars)
    val inset = modifier.padding(horizontal = Tokens.Drawer.barPadding)
    when {
        !search.isEmpty -> DrawerResults(
            search = search,
            rows = rows,
            query = query,
            launcherApps = launcherApps,
            drag = drag,
            onLaunch = onLaunch,
            onContact = onContact,
            modifier = inset,
        )

        query.isNotEmpty() -> DrawerNoMatch(rows = rows, query = query, modifier = inset)

        else -> DrawerVault(
            vault = vault,
            launcherApps = launcherApps,
            drag = drag,
            onLaunch = onLaunch,
            modifier = modifier,
        )
    }
}

@Composable
private fun DrawerBar(
    query: TextFieldState,
    hint: String,
    focusRequester: FocusRequester,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCueColors.current
    val shape = CutTopCornersShape(Tokens.Radius.drawerContentCorner)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.glass(GlassLevel.REGULAR))
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(
                start = Tokens.Drawer.barPadding,
                end = Tokens.Drawer.barPadding,

                top = Tokens.Radius.drawerContentCorner + Tokens.Drawer.barTopPadding,
                bottom = Tokens.Drawer.barTopPadding,
            ),
    ) {

        SearchField(
            query = query,
            hint = hint,
            focusRequester = focusRequester,
            onSearch = onSearch,
        )
    }
}

@Composable
private fun SearchField(
    query: TextFieldState,
    hint: String,
    focusRequester: FocusRequester,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCueColors.current
    BasicTextField(
        state = query,
        modifier = modifier
            .fillMaxWidth()
            .height(Tokens.Size.drawerSearchField)
            .focusRequester(focusRequester),
        textStyle = Tokens.Drawer.query.toTextStyle(color = colors.textPrimary),
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),

        onKeyboardAction = KeyboardActionHandler { onSearch() },
        decorator = { field ->
            TileSurface(
                modifier = Modifier.fillMaxSize(),
                level = GlassLevel.THICK,
                radius = Tokens.Radius.searchbar,
                contentPadding = Tokens.Drawer.barPadding,
            ) {
                SearchFieldRow(query = query, hint = hint, field = field)
            }
        },
    )
}

@Composable
private fun SearchFieldRow(query: TextFieldState, hint: String, field: @Composable () -> Unit) {
    val colors = LocalCueColors.current
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = Tokens.Drawer.fieldPadding - Tokens.Drawer.barPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(name = "magnify", size = Tokens.Drawer.glyph, tint = colors.textSecondary)
        Spacer(modifier = Modifier.width(Tokens.Drawer.fieldGap))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.text.isEmpty()) {
                Text(
                    text = hint,
                    color = colors.textSecondary,
                    style = Tokens.Drawer.query.toTextStyle(),
                )
            }
            field()
        }
        if (query.text.isNotEmpty()) {
            ClearQueryButton(onClear = { query.clearText() })
        }
    }
}

@Composable
private fun ClearQueryButton(onClear: () -> Unit) {
    val colors = LocalCueColors.current
    Box(
        modifier = Modifier
            .size(Tokens.Drawer.touchTarget)
            .clip(RoundedCornerShape(Tokens.Drawer.touchTarget / 2))
            .clickable(onClickLabel = stringResource(R.string.drawer_clear), onClick = onClear),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(name = "close", size = Tokens.Drawer.clearGlyph, tint = colors.textSecondary)
    }
}
