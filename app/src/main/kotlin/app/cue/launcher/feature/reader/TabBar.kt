package app.cue.launcher.feature.reader

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FlexibleBottomAppBar
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import app.cue.launcher.R
import app.cue.launcher.data.reader.db.TabEntity
import app.cue.launcher.data.reader.icons.IconOwner
import app.cue.launcher.data.reader.tabs.TabMove
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens
import java.util.Locale

// The label, the user's own name or else the host, is what the active tab shows in the bar and what
// heads its menu; a screen reader says it first (WCAG 2.5.3), then the page's title.
@Immutable
data class WebTabUi(
    val id: Long,
    val url: String,
    val spoken: String,
    val label: String,
    val custom: String?,
    val host: String,
    val monogram: String,
    val canMoveLeft: Boolean,
    val canMoveRight: Boolean,
)

@Immutable
data class TabBarUi(val tabs: List<WebTabUi>, val selected: Long?) {

    fun tab(id: Long?): WebTabUi? = tabs.firstOrNull { it.id == id }

    companion object {

        fun of(tabs: List<TabEntity>, selected: Long?, pair: String): TabBarUi {
            val items = tabs.mapIndexed { index, tab ->
                val label = SourceLabel.of(tab)
                val shown = labelOf(custom = tab.name, host = label.host)
                WebTabUi(
                    id = tab.id,
                    url = tab.url,
                    spoken = spokenOf(shown, tab.title, pair),
                    label = shown,
                    custom = tab.name,
                    host = label.host,
                    monogram = label.monogram,
                    canMoveLeft = index > 0,
                    canMoveRight = index < tabs.lastIndex,
                )
            }
            return TabBarUi(items, selected?.takeIf { id -> items.any { it.id == id } })
        }

        fun labelOf(custom: String?, host: String): String = custom?.trim()?.takeIf { it.isNotEmpty() } ?: host

        fun spokenOf(label: String, title: String?, pair: String): String =
            title?.takeIf { it.isNotBlank() && it != label }?.let { pair.format(Locale.ROOT, label, it) } ?: label
    }
}

// Trap: a tab just added is selected before the list that holds it reaches the screen, so only a tab
// that an emitted list had, or one the first list lacks, is gone.
class GoneTabs {

    private val seen = HashSet<Long>()

    private var first = true

    fun gone(tabs: List<TabEntity>, selected: Long?): Boolean {
        val gone = selected != null && tabs.none { it.id == selected } && (first || selected in seen)
        first = false
        tabs.mapTo(seen) { it.id }
        return gone
    }
}

interface TabBarActions {

    fun onArticles()

    fun onTab(tab: WebTabUi)

    fun onAdd()

    fun onReload(tab: WebTabUi)

    fun onOpenInBrowser(tab: WebTabUi)

    fun onEdit(tab: WebTabUi)

    fun onMove(tab: WebTabUi, move: TabMove)

    fun onRemove(tab: WebTabUi)
}

// Not a navigation bar: the tabs are as many as the user adds, so they scroll. The bar's own colour is
// the light screen's, where it would not stand apart.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReaderTabBar(bar: TabBarUi, actions: TabBarActions, modifier: Modifier = Modifier) {
    val compact = isCompactHeight()
    FlexibleBottomAppBar(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        expandedHeight = if (compact) {
            Tokens.Reader.tabBarCompactHeight
        } else {
            BottomAppBarDefaults.FlexibleBottomAppBarHeight
        },
        contentPadding = PaddingValues(horizontal = Tokens.Reader.tabBarPadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.tabGap),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.tabGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArticlesTabPill(selected = bar.selected == null, compact = compact, onClick = actions::onArticles)
            bar.tabs.forEach { tab ->
                key(tab.id) {
                    WebTab(tab = tab, selected = bar.selected == tab.id, compact = compact, actions = actions)
                }
            }
        }
        IconButton(
            onClick = actions::onAdd,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(
                if (compact) IconButtonDefaults.smallContainerSize() else IconButtonDefaults.mediumContainerSize(),
            ),
        ) {
            GlyphIcon(
                name = GLYPH_ADD,
                size = Tokens.Reader.tabGlyph,
                tint = LocalContentColor.current,
                contentDescription = stringResource(R.string.reader_tab_add),
            )
        }
    }
}

// Compose offers a selected Tab no click to a screen reader, so the tap that scrolls the list to its top
// is an action of its own there.
@Composable
private fun ArticlesTabPill(selected: Boolean, compact: Boolean, onClick: () -> Unit) {
    val scrollToTop = stringResource(R.string.reader_scroll_to_top)
    val label = stringResource(R.string.reader_tab_articles)
    TabPill(
        selected = selected,
        compact = compact,
        label = label,
        modifier = Modifier
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics {
                if (selected) {
                    customActions = listOf(
                        CustomAccessibilityAction(scrollToTop) {
                            onClick()
                            true
                        },
                    )
                }
            },
    ) {
        GlyphIcon(
            name = ARTICLES_GLYPH,
            size = Tokens.Reader.tabGlyph,
            tint = LocalContentColor.current,
            contentDescription = label,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WebTab(tab: WebTabUi, selected: Boolean, compact: Boolean, actions: TabBarActions) {
    var menu by remember { mutableStateOf(false) }
    Box {
        TabPill(
            selected = selected,
            compact = compact,
            label = tab.label,
            modifier = Modifier
                .combinedClickable(
                    role = Role.Tab,
                    onLongClickLabel = stringResource(R.string.reader_card_menu),
                    onLongClick = { menu = true },
                    onClick = { actions.onTab(tab) },
                )
                .semantics {
                    this.selected = selected
                    contentDescription = tab.spoken
                },
        ) {
            SiteIcon(owner = IconOwner.Tab(tab.id), monogram = tab.monogram, size = Tokens.Reader.tabGlyph)
        }
        DropdownMenuPopup(expanded = menu, onDismissRequest = { menu = false }) {
            WebTabMenuGroups(tab = tab, actions = actions, onDismiss = { menu = false })
        }
    }
}

@Composable
internal fun WebTabMenuGroups(tab: WebTabUi, actions: TabBarActions, onDismiss: () -> Unit) {
    val page = listOf(
        MenuEntry(stringResource(R.string.reader_tab_reload), GLYPH_RELOAD) { actions.onReload(tab) },
        MenuEntry(stringResource(R.string.reader_open_in_browser), GLYPH_BROWSER) { actions.onOpenInBrowser(tab) },
        MenuEntry(stringResource(R.string.reader_tab_edit), GLYPH_EDIT) { actions.onEdit(tab) },
    )
    val moves = listOfNotNull(
        MenuEntry(stringResource(R.string.reader_tab_move_left), GLYPH_LEFT) { actions.onMove(tab, TabMove.LEFT) }
            .takeIf { tab.canMoveLeft },
        MenuEntry(stringResource(R.string.reader_tab_move_right), GLYPH_RIGHT) { actions.onMove(tab, TabMove.RIGHT) }
            .takeIf { tab.canMoveRight },
    )
    val remove = listOf(MenuEntry(stringResource(R.string.reader_remove), GLYPH_REMOVE) { actions.onRemove(tab) })
    val groups = listOf(page, moves, remove).filter { it.isNotEmpty() }
    groups.forEachIndexed { index, entries ->
        val heading: (@Composable () -> Unit)? = if (index == 0) ({ TabMenuHeading(tab) }) else null
        ReaderMenuGroup(index, groups.size, entries, onDismiss, heading = heading)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TabMenuHeading(tab: WebTabUi) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.padding(vertical = Tokens.Reader.cardTextGap),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.sheetGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(owner = IconOwner.Tab(tab.id), monogram = tab.monogram, size = Tokens.Reader.sourceIcon)
        Column {
            Text(
                text = tab.label,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = SourceAddress.shown(tab.url),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// Not a toggle, which a screen reader would offer to untick. Scrolled into view once grown by its
// label: a tab just added may be past the end of a crowded bar.
@Composable
private fun TabPill(
    selected: Boolean,
    compact: Boolean,
    label: String,
    modifier: Modifier,
    icon: @Composable () -> Unit,
) {
    val size = tabSize(compact)
    val view = rememberIntoView(selected)
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = view.modifier
            .minimumInteractiveComponentSize()
            .height(size.height)
            .widthIn(min = size.width)
            .clip(CircleShape)
            .then(if (selected) Modifier.background(scheme.primaryContainer) else Modifier)
            .then(modifier)
            .padding(horizontal = (size.width - Tokens.Reader.tabGlyph) / 2),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        ) {
            icon()
            Box(Modifier.clearAndSetSemantics {}) {
                ExpandingName(visible = selected, text = label, gap = ButtonDefaults.iconSpacingFor(size.height))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun tabSize(compact: Boolean): DpSize =
    if (compact) {
        // Not the uniform small size: at 40 dp wide it would fall short of the touch target.
        IconButtonDefaults.smallContainerSize(IconButtonDefaults.IconButtonWidthOption.Wide)
    } else {
        IconButtonDefaults.mediumContainerSize()
    }

private const val ARTICLES_GLYPH = "newspaper-variant-outline"

private const val GLYPH_RELOAD = "refresh"

private const val GLYPH_EDIT = "pencil-outline"

private const val GLYPH_LEFT = "arrow-left"

private const val GLYPH_RIGHT = "arrow-right"

private const val GLYPH_REMOVE = "delete-outline"
