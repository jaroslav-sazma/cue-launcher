package app.cue.launcher.feature.scenarios

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import app.cue.launcher.R
import app.cue.launcher.data.scenario.Condition
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.designsystem.Tokens
import app.cue.launcher.designsystem.supportingInk
import app.cue.launcher.designsystem.supportingStyle
import app.cue.launcher.feature.scenarios.builder.actionSummary
import app.cue.launcher.system.activityLaunchAllowed
import app.cue.launcher.system.deepLinkTargetOf
import app.cue.launcher.system.unavailableSystemActions

@Composable
internal fun ImportDetailRow(
    title: String,
    detail: String?,
    modifier: Modifier = Modifier,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Settings.screenPadding),
        verticalArrangement = Arrangement.spacedBy(Tokens.Settings.rowGap),
    ) {
        Text(text = remember(title) { previewText(title) }, style = MaterialTheme.typography.bodyLarge)
        detail?.let {
            Text(
                text = remember(it) { previewText(it, limit = SUPPORTING_LINE_MAX_CHARS) },
                style = supportingStyle,
                color = supportingInk(),
            )
        }
        extra()
    }
}

@Composable
internal fun ImportTapLines(tap: TapDisclosure) {
    val context = LocalContext.current
    val readerOn = LocalImportedReaderOn.current
    val unavailable = remember(tap, context, readerOn) {
        if (tap.actions.none { it is TapAction.SystemAction }) {
            emptySet()
        } else {
            unavailableSystemActions(context, readerOn)
        }
    }
    tap.actions.forEach { action ->
        when (action) {
            is TapAction.DeepLink -> ImportLinkLines(action.uri)
            is TapAction.HaAction -> ImportHaLine(action)
            is TapAction.ActivityLaunch -> {
                ImportSupportingLine(actionSummary(action))
                if (!activityLaunchAllowed(action.packageName, context.packageName)) {
                    ImportWarningLine(stringResource(R.string.import_screen_refused))
                }
            }
            else -> ImportSupportingLine(actionSummary(action))
        }
    }
    val systemActions = tap.actions.mapNotNullTo(HashSet()) { (it as? TapAction.SystemAction)?.action }
    if (SystemActionType.TV_REMOTE in systemActions && SystemActionType.TV_REMOTE in unavailable) {
        ImportWarningLine(stringResource(R.string.action_google_tv_missing))
    }
    if (SystemActionType.OPEN_READER in systemActions && SystemActionType.OPEN_READER in unavailable) {
        ImportWarningLine(stringResource(R.string.action_reader_off))
    }
    if (tap.unconfirmed) ImportWarningLine(stringResource(R.string.import_runs_unconfirmed))
}

@Composable
internal fun ImportExtractLine(condition: Condition.NotificationFrom) {
    val rules = condition.extract.map { extractRuleText(it) }
    if (rules.isEmpty()) return
    ImportSupportingLine(
        text = stringResource(
            R.string.import_reads_notification,
            previewText(condition.packageName),
            joinedSummary(rules),
        ),
        maxLines = Int.MAX_VALUE,
    )
}

@Composable
internal fun ImportSupportingLine(
    text: String,
    maxLines: Int = ACTION_MAX_LINES,
    maxChars: Int = SUPPORTING_LINE_MAX_CHARS,
) {
    Text(
        text = remember(text, maxChars) { previewText(text, limit = maxChars) },
        style = supportingStyle,
        color = supportingInk(),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ImportWarningLine(text: String) {
    Text(
        text = text,
        style = supportingStyle,
        color = MaterialTheme.colorScheme.error,
    )
}

// Never the item's own label: a file can call an intent: link "Weather", and the target is the
// whole point of showing it. The target line is cut only past what a real target reaches; the raw
// link under it is cut to a few lines.
@Composable
private fun ImportLinkLines(uri: String) {
    val ownPackage = LocalContext.current.packageName
    val disclosure = remember(uri, ownPackage) { linkDisclosureOf(deepLinkTargetOf(uri, ownPackage)) }
    when (disclosure) {
        LinkDisclosure.Invalid -> ImportWarningLine(stringResource(R.string.import_link_invalid))
        is LinkDisclosure.Parsed -> {
            val facts = disclosure.facts.map { linkFactText(it) }
            if (facts.isNotEmpty()) {
                ImportSupportingLine(
                    text = stringResource(R.string.builder_action_deeplink, joinedSummary(facts)),
                    maxLines = Int.MAX_VALUE,
                )
            }
            disclosure.refusal?.let { refusal ->
                val reason = when {
                    refusal.unclearAddress -> R.string.import_link_refused_unclear
                    else -> R.string.import_link_refused
                }
                ImportWarningLine(stringResource(reason))
            }
        }
    }
    ImportSupportingLine(stringResource(R.string.builder_action_deeplink, previewText(uri)))
}

// Service data is already cut in haDataTextOf after the targets; cutting the line again would hide
// exactly the targets that a long entity list pushes down. The import caps the service, entity and
// data, which is what keeps this line bounded.
@Composable
private fun ImportHaLine(action: TapAction.HaAction) {
    ImportSupportingLine(
        text = stringResource(
            R.string.builder_action_ha,
            joinedSummary(listOfNotNull(action.service, haTargetOf(action), haDataTextOf(action))),
        ),
        maxLines = Int.MAX_VALUE,
        maxChars = Int.MAX_VALUE,
    )
}

@Composable
private fun joinedSummary(parts: List<String>): String =
    parts.reduce { joined, part -> stringResource(R.string.builder_summary_value, joined, part) }

@Composable
private fun linkFactText(fact: LinkFact): String = when (fact) {
    is LinkFact.Part -> linkPartText(fact.part, previewText(fact.value))
    is LinkFact.MoreExtras -> {
        val keys = fact.keys + listOfNotNull(MORE_KEYS_ELIDED.takeIf { fact.keys.size < fact.count })
        pluralStringResource(R.plurals.import_link_more_extras, fact.count, fact.count, keys.joinToString())
    }
}

@Composable
private fun linkPartText(part: LinkPart, value: String): String = when (part) {
    LinkPart.APP -> stringResource(R.string.import_link_app, value)
    LinkPart.ACTION -> stringResource(R.string.import_link_action, value)
    LinkPart.OPENS -> stringResource(R.string.import_link_opens, value)
    LinkPart.TYPE -> stringResource(R.string.import_link_type, value)
    LinkPart.FALLBACK -> stringResource(R.string.import_link_fallback, value)
    LinkPart.EXTRA -> stringResource(R.string.import_link_extra, value)
}

private const val ACTION_MAX_LINES = 4
private const val SUPPORTING_LINE_MAX_CHARS = 4000
private const val MORE_KEYS_ELIDED = "…"
