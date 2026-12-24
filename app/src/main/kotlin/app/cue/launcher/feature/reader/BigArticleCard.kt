package app.cue.launcher.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.cue.launcher.R
import app.cue.launcher.designsystem.Tokens

// No list item takes a picture across its whole width, so this is a surface of the row's shape.
@Composable
@Suppress("LongParameterList")
internal fun BigArticleCard(
    card: ArticleCardUi,
    image: String,
    greyed: Boolean,
    shape: Shape,
    use24Hour: Boolean,
    actions: ArticleActions,
    raised: Boolean,
    onMenu: () -> Unit,
) {
    val resources = LocalResources.current
    val menuLabel = stringResource(R.string.reader_card_menu)
    val haptics = LocalHapticFeedback.current
    val resting = ListItemDefaults.elevation()
    val gestures = if (card.link != null) {
        Modifier.combinedClickable(
            onClick = { actions.open(card) },
            onLongClick = onMenu,
            onLongClickLabel = menuLabel,
        )
    } else {
        Modifier.longPressOnly(menuLabel, haptics, onMenu)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = if (greyed) MaterialTheme.colorScheme.surfaceContainerLow else readerCard,
        shadowElevation = if (raised) resting.draggedElevation else resting.elevation,
    ) {
        Column(
            modifier = Modifier
                .semantics(mergeDescendants = true) {
                    customActions = articleActionsFor(card, actions, resources)
                    if (card.read) stateDescription = resources.getString(R.string.reader_state_read)
                }
                .then(gestures),
        ) {
            BigImage(image, greyed)
            Column(modifier = Modifier.padding(Tokens.Reader.cardPadding)) {
                CardTitle(card, greyed, big = true)
                CardSupporting(card, greyed, use24Hour)
            }
        }
    }
}

@Composable
private fun BigImage(url: String, greyed: Boolean) {
    val modifier = Modifier
        .fillMaxWidth()
        .aspectRatio(Tokens.Reader.BIG_IMAGE_RATIO)
        .alpha(if (greyed) Tokens.Reader.READ_ALPHA else 1f)
        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    val images = LocalArticleImages.current
    if (images == null) Box(modifier) else ArticleImage(url, images, modifier, thumbnail = false)
}
