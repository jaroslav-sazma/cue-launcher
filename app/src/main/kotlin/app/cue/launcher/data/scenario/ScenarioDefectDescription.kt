package app.cue.launcher.data.scenario

import app.cue.launcher.engine.WatchBlock

// Machine-facing English (correction feedback for a model); the user sees defectText() instead.
@Suppress("CyclomaticComplexMethod")
fun ScenarioDefect.description(): String = when (this) {
    is ScenarioDefect.UnsupportedSchemaVersion ->
        "schemaVersion is $found, only $supported is supported."

    ScenarioDefect.Malformed.NotJsonObject -> "The document is not a JSON object."

    ScenarioDefect.Malformed.ScenariosNotList -> "The \"scenarios\" field is not a JSON array."

    ScenarioDefect.Malformed.ConfigUnreadable -> "The launcher configuration fields cannot be read."

    ScenarioDefect.Malformed.ScenarioNotObject -> "A scenario entry is not a JSON object."

    is ScenarioDefect.Malformed.UnknownVersion -> "Unknown scenario version $version."

    is ScenarioDefect.Malformed.Unreadable ->
        detail?.let { "The scenario JSON cannot be read: $it" } ?: "The scenario JSON cannot be read."

    is ScenarioDefect.UnknownEnum -> "Field \"$field\" has unknown value \"$value\"."

    is ScenarioDefect.MissingField -> "Required field \"$field\" is missing."

    ScenarioDefect.OverlayUnsupported -> "Size \"${TileSize.OVERLAY.jsonName}\" is not supported."

    is ScenarioDefect.BlankId -> "Scenario \"$name\" has a blank \"id\"."

    is ScenarioDefect.NegativePriority -> "\"priority\" must be 0 or more, got $priority."

    is ScenarioDefect.PinnedPositionOutOfRange ->
        "\"pinnedPosition\" $position does not fit size \"${size.jsonName}\"."

    is ScenarioDefect.MultipleInstantConditions ->
        "With match \"all\" at most one instant condition is allowed, got $count."

    is ScenarioDefect.DurationOnStateCondition ->
        "\"durationSec\" is only allowed on instant conditions, not on \"$type\"."

    is ScenarioDefect.UntilOnStateCondition ->
        "\"until\" is only allowed on instant conditions, not on \"$type\"."

    is ScenarioDefect.InvalidDuration -> "\"durationSec\" must be positive, got $durationSec."

    is ScenarioDefect.LayoutSizeMismatch ->
        "Layout \"${layout.jsonName}\" needs size \"${layout.size.jsonName}\", got \"${size.jsonName}\"."

    is ScenarioDefect.ItemCountMismatch ->
        "Layout \"${layout.jsonName}\" needs exactly $expected items, got $actual."

    is ScenarioDefect.WidgetSizeMismatch -> widget.size
        ?.let { "Widget \"${widget.jsonName}\" needs size \"${it.jsonName}\", got \"${size.jsonName}\"." }
        ?: "Widget \"${widget.jsonName}\" cannot be a scenario tile of size \"${size.jsonName}\"."

    is ScenarioDefect.InvalidTime -> "\"$field\" must be HH:mm (00:00-23:59), got \"$value\"."

    is ScenarioDefect.InvalidDays -> "\"days\" must contain only 1-7 (1 = Monday), got $days."

    is ScenarioDefect.InvalidEarlyMinutes ->
        "\"$field\" must be whole minutes from 0 to $CALENDAR_EARLY_MAX_MINUTES, got $minutes."

    is ScenarioDefect.TooManyExtractRules -> "\"extract\" allows at most $max rules, got $count."

    is ScenarioDefect.InvalidExtractRule -> extractDescription()

    is ScenarioDefect.InvalidHaEntity ->
        "\"$entity\" is not a Home Assistant entity id; write domain.object_id, like media_player.living_room."

    is ScenarioDefect.TooLong -> "Field \"$field\" is longer than $max characters."

    is ScenarioDefect.TooMany -> "Field \"$field\" holds more than $max entries."

    is ScenarioDefect.InvalidAddress ->
        "Field \"$field\" must be an https address without a user name or password."

    is ScenarioDefect.DuplicateAddress -> "Field \"$field\" repeats an address listed before it."

    ScenarioDefect.NoSurface -> "\"surfaces\" must name at least one of \"phone\" and \"watch\"."

    is ScenarioDefect.WatchUnsupported ->
        "This scenario cannot show on the watch: ${blocks.joinToString("; ") { it.description() }}. " +
            "Leave \"watch\" out of \"surfaces\" or change what is named."
}

private fun WatchBlock.description(): String = when (this) {
    WatchBlock.LauncherWidget -> "a launcher widget is not shown on a watch, only a template"
    WatchBlock.AppWidget -> "an app widget is not shown on a watch, only a template"
    WatchBlock.LargeTile -> "size \"4x2\" does not go to a watch, only 1x1 and 2x2 templates"
    is WatchBlock.UnsignalledState ->
        "a \"${type.jsonName}\" condition starts or holds the scenario, and the phone does not hear of every " +
            "change in time for the watch; use it only to gate a single event under match \"all\""
    is WatchBlock.UnsignalledGateTooLong ->
        "a \"${type.jsonName}\" condition gates an event whose tile may show longer than 15 minutes; give " +
            "the event a durationSec of at most 900, or neither a durationSec nor an until"
    WatchBlock.VaultUnlock -> "an action is vault_unlock, which the watch never runs"
}

private fun ScenarioDefect.InvalidExtractRule.extractDescription(): String = when (problem) {
    ExtractProblem.NAME ->
        "Extract rule name \"$name\" must be 1-$EXTRACT_NAME_MAX_LENGTH characters of a-z, 0-9 and _."
    ExtractProblem.RESERVED_NAME -> "Extract rule name \"$name\" is reserved."
    ExtractProblem.DUPLICATE_NAME -> "Extract rule name \"$name\" is used more than once."
    ExtractProblem.MISSING_UNTIL ->
        "Extract rule \"$name\" has kind \"${ExtractKind.UNTIL.jsonName}\" but no \"until\" marker."
    ExtractProblem.ANCHOR_TOO_LONG ->
        "Extract rule \"$name\": \"after\" is longer than $EXTRACT_MARKER_MAX_LENGTH characters."
    ExtractProblem.MARKER_TOO_LONG ->
        "Extract rule \"$name\": \"until\" is longer than $EXTRACT_MARKER_MAX_LENGTH characters."
}
