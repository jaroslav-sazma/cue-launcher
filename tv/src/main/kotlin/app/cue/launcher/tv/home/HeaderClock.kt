package app.cue.launcher.tv.home

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.cue.launcher.designsystem.toTextStyle
import app.cue.launcher.tv.TvTokens
import app.cue.launcher.tv.system.minuteTicks
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun HeaderClock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val now = rememberMinuteTick()
    val is24Hour = DateFormat.is24HourFormat(context)
    val time = remember(locale, is24Hour) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (is24Hour) "Hm" else "hm"), locale)
    }
    val date = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdM"), locale)
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(TvTokens.Header.clockDateGap),
    ) {
        Text(
            text = time.format(now),
            modifier = Modifier.alignByBaseline(),
            style = TvTokens.Type.clock.spec.toTextStyle(TvTokens.Colors.textPrimary),
            maxLines = 1,
        )
        Text(
            text = date.format(now),
            modifier = Modifier.alignByBaseline(),
            style = TvTokens.Type.label.spec.toTextStyle(TvTokens.Colors.textSecondary),
            maxLines = 1,
        )
    }
}

@Composable
private fun rememberMinuteTick(): ZonedDateTime {
    val context = LocalContext.current
    val now by remember(context) { minuteTicks(context) }
        .collectAsStateWithLifecycle(initialValue = ZonedDateTime.now())
    return now
}
