package app.cue.launcher.feature.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.designsystem.Tokens

@Composable
internal fun SiteHeading(site: SiteMark?, title: String, address: String, style: TextStyle) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Reader.sheetPadding),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Reader.sheetGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        site?.let { SiteIcon(owner = it.owner, monogram = it.monogram, size = Tokens.Reader.siteIcon, request = false) }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Tokens.Reader.cardTextGap),
        ) {
            Text(text = title, style = style, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = address,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> SheetRows(items: List<T>, row: @Composable (Int, T) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = Tokens.Reader.listPadding),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        items.forEachIndexed { index, item -> row(index, item) }
    }
}
