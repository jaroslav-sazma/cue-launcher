package app.cue.launcher.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorPosition
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

@Immutable
data class MenuEntry(val label: String, val glyph: String, val onClick: () -> Unit)

@Immutable
internal class FilterActions(
    val onView: (ArticlesView) -> Unit,
    val onSource: (Long?) -> Unit,
    val onSort: () -> Unit,
    val onMarkAll: () -> Unit,
    val onSources: () -> Unit,
    val onClearSiteData: () -> Unit,
)

@Immutable
internal class EmptyActions(val onAddSource: () -> Unit, val onImportOpml: () -> Unit)

@Composable
internal fun ReaderMenuGroup(
    index: Int,
    count: Int,
    entries: List<MenuEntry>,
    onDismiss: () -> Unit,
    heading: (@Composable () -> Unit)? = null,
) {
    DropdownMenuGroup(shapes = MenuDefaults.groupShape(index, count)) {
        if (heading != null) MenuDefaults.DropdownMenuGroupLabel(content = heading)
        entries.forEachIndexed { item, entry ->
            DropdownMenuItem(
                onClick = {
                    onDismiss()
                    entry.onClick()
                },
                text = { Text(entry.label) },
                shape = MenuDefaults.itemShape(item, entries.size).shape,
                leadingIcon = {
                    GlyphIcon(name = entry.glyph, size = MenuDefaults.LeadingIconSize, tint = LocalContentColor.current)
                },
            )
        }
    }
    if (index != count - 1) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
}

@Composable
internal fun ReaderMenuGroups(
    groups: List<List<MenuEntry>>,
    onDismiss: () -> Unit,
    heading: (@Composable () -> Unit)? = null,
) {
    val shown = groups.filter { it.isNotEmpty() }
    shown.forEachIndexed { index, entries ->
        ReaderMenuGroup(index, shown.size, entries, onDismiss, heading.takeIf { index == 0 })
    }
}

// Whose menu it is, a website tab's or a source's: the row and the bar show only its icon and name.
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SiteMenuHeading(
    name: String,
    address: String,
    icon: @Composable () -> Unit,
    status: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.padding(vertical = Tokens.Reader.cardTextGap).padding(end = Tokens.Reader.sheetGap),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.sheetGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = scheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = address,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            status?.invoke()
        }
    }
}

@Composable
internal fun ArticleMenu(expanded: Boolean, card: ArticleCardUi, actions: ArticleActions, onDismiss: () -> Unit) {
    DropdownMenuPopup(
        expanded = expanded,
        onDismissRequest = onDismiss,
        popupPositionProvider = MenuDefaults.rememberDropdownMenuPopupPositionProvider(MenuAnchorPosition.Below),
    ) {
        ArticleMenuGroups(card, actions, onDismiss)
    }
}

@Composable
internal fun ArticleMenuGroups(card: ArticleCardUi, actions: ArticleActions, onDismiss: () -> Unit) {
    val share = stringResource(R.string.reader_share)
    val copy = stringResource(R.string.reader_copy_link)
    val browser = stringResource(R.string.reader_open_in_browser)
    val toggle = MenuEntry(
        label = stringResource(if (card.read) R.string.reader_mark_unread else R.string.reader_mark_read),
        glyph = if (card.read) GLYPH_MARK_UNREAD else GLYPH_MARK_READ,
        onClick = { actions.toggleRead(card) },
    )
    if (card.link == null) {
        ReaderMenuGroup(0, 1, listOf(toggle), onDismiss)
    } else {
        val links = listOf(
            MenuEntry(share, GLYPH_SHARE) { actions.share(card) },
            MenuEntry(copy, GLYPH_COPY) { actions.copyLink(card) },
            MenuEntry(browser, GLYPH_BROWSER) { actions.openInBrowser(card) },
        )
        ReaderMenuGroup(0, 2, links, onDismiss)
        ReaderMenuGroup(1, 2, listOf(toggle), onDismiss)
    }
}

internal const val GLYPH_SHARE = "share-variant-outline"

internal const val GLYPH_COPY = "content-copy"

internal const val GLYPH_BROWSER = "open-in-new"

internal const val GLYPH_ALL_SOURCES = "rss"
