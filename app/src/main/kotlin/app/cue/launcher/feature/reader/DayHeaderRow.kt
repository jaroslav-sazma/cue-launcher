package app.cue.launcher.feature.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.cue.launcher.R
import app.cue.launcher.designsystem.GlyphIcon
import app.cue.launcher.designsystem.Tokens

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DayHeaderRow(header: DayHeader, onMark: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val texts = dayTexts(header)
    val heading = buildAnnotatedString {
        withStyle(typography.titleMediumEmphasized.toSpanStyle().copy(color = scheme.onSurface)) { append(texts.name) }
        append(DAY_NAME_GAP)
        withStyle(typography.bodyMedium.toSpanStyle().copy(color = scheme.onSurfaceVariant)) { append(texts.date) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(readerScreen)
            .padding(top = Tokens.Reader.cardGap)
            .heightIn(min = LocalMinimumInteractiveComponentSize.current),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = heading,
            modifier = Modifier
                .weight(1f)
                .padding(start = Tokens.Reader.cardPadding)
                .semantics { heading() },
            style = typography.titleMediumEmphasized,
        )
        if (header.hasUnread) {
            IconButton(onClick = onMark, shapes = IconButtonDefaults.shapes()) {
                GlyphIcon(
                    name = GLYPH_MARK_ALL,
                    size = Tokens.Reader.glyph,
                    tint = scheme.primary,
                    contentDescription = stringResource(R.string.reader_mark_day, texts.fullDate),
                )
            }
        }
    }
}

private class DayTexts(val name: String, val date: String, val fullDate: String)

// The system's own patterns for the language; a weekday that names a day starts with a capital.
@Composable
private fun dayTexts(header: DayHeader): DayTexts {
    val locale = LocalConfiguration.current.locales[0]
    val year = if (header.thisYear) "" else YEAR
    val fullDate = header.date.format(skeletonFormatter(locale, WEEKDAY_DATE + year))
    return when (header.name) {
        DayName.TODAY -> DayTexts(stringResource(R.string.reader_today), fullDate, fullDate)
        DayName.YESTERDAY -> DayTexts(stringResource(R.string.reader_yesterday), fullDate, fullDate)
        DayName.OTHER -> DayTexts(
            name = header.date.format(skeletonFormatter(locale, WEEKDAY)).replaceFirstChar { it.titlecase(locale) },
            date = header.date.format(skeletonFormatter(locale, DATE + year)),
            fullDate = fullDate,
        )
    }
}

private const val WEEKDAY = "EEEE"

private const val DATE = "dMMMM"

private const val WEEKDAY_DATE = "EEEEdMMMM"

private const val YEAR = "y"
