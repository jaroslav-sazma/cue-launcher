package app.cue.launcher.watch.stack

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.watch.R

// Home Assistant's state in the watch's language where it is a common one, as Home Assistant
// itself names it otherwise; an accented state in the primary colour, as the phone's tile accents it.
@Composable
internal fun StateText(
    state: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    Text(
        text = haStateText(state),
        modifier = modifier,
        style = style,
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// The state's line while the phone's first answer is awaited (StackCard.livePending): an empty text
// is one line of its style tall.
@Composable
internal fun StatePlaceholder(
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    Text(text = "", modifier = modifier.loading(), style = style, maxLines = 1)
}

// The state where it is known, the placeholder while it is awaited, nothing for an item without one.
@Composable
internal fun ItemState(
    card: StackCard,
    button: StackButton,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.labelSmall,
) {
    val state = button.state
    when {
        state != null -> StateText(state, button.active, modifier, style)
        statePending(card, button) -> StatePlaceholder(modifier, style)
    }
}

// Home Assistant draws an entity without a state in its unavailable grey.
@Composable
internal fun unavailableGlyphTint(): Color =
    MaterialTheme.colorScheme.onSurface.copy(alpha = Tokens.Watch.UNAVAILABLE_GLYPH_OPACITY)

@Composable
internal fun haStateText(state: String): String =
    HA_STATE_NAMES[state.trim().lowercase()]?.let { stringResource(it) } ?: state

private val HA_STATE_NAMES = mapOf(
    "on" to R.string.ha_state_on,
    "off" to R.string.ha_state_off,
    "open" to R.string.ha_state_open,
    "closed" to R.string.ha_state_closed,
    "opening" to R.string.ha_state_opening,
    "closing" to R.string.ha_state_closing,
    "locked" to R.string.ha_state_locked,
    "unlocked" to R.string.ha_state_unlocked,
    "unavailable" to R.string.ha_state_unavailable,
    "unknown" to R.string.ha_state_unknown,
    "home" to R.string.ha_state_home,
    "not_home" to R.string.ha_state_not_home,
    "playing" to R.string.ha_state_playing,
    "paused" to R.string.ha_state_paused,
    "idle" to R.string.ha_state_idle,
    "heat" to R.string.ha_state_heat,
    "cool" to R.string.ha_state_cool,
)
