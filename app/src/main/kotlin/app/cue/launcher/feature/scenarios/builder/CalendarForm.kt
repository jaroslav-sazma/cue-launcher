package app.cue.launcher.feature.scenarios.builder

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import app.cue.launcher.R
import app.cue.launcher.data.scenario.CALENDAR_EARLY_MAX_MINUTES
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.designsystem.Note
import app.cue.launcher.designsystem.Tokens

@Composable
internal fun CalendarForm(
    condition: Condition.CalendarEvent,
    onChange: (Condition.CalendarEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Tokens.Scenarios.rowGap),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.Settings.surfacePadding),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Scenarios.rowGap),
        ) {
            EarlyMinutesField(
                minutes = condition.startEarlyMinutes,
                label = R.string.builder_calendar_start_early,
                onChange = { onChange(condition.copy(startEarlyMinutes = it)) },
                modifier = Modifier.weight(1f),
            )
            EarlyMinutesField(
                minutes = condition.endEarlyMinutes,
                label = R.string.builder_calendar_end_early,
                onChange = { onChange(condition.copy(endEarlyMinutes = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Note(text = stringResource(R.string.builder_calendar_early_note))
    }
}

@Composable
private fun EarlyMinutesField(
    minutes: Int,
    @StringRes label: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = if (minutes > 0) minutes.toString() else "",
        onValueChange = { onChange(earlyMinutesOf(it)) },
        modifier = modifier,
        label = { Text(text = stringResource(label)) },
        suffix = { Text(text = stringResource(R.string.builder_calendar_minutes)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
    )
}

// Whatever is typed becomes whole minutes within the limit, so the form never holds a value the
// format would refuse; empty is the event's own time.
internal fun earlyMinutesOf(text: String): Int =
    text.filter(Char::isDigit).take(MAX_DIGITS).toIntOrNull()?.coerceAtMost(CALENDAR_EARLY_MAX_MINUTES) ?: 0

private const val MAX_DIGITS = 4
