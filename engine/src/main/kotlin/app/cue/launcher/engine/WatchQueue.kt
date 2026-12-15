package app.cue.launcher.engine

import app.cue.launcher.data.calendar.CalendarEvent
import app.cue.launcher.data.ha.haStateGlyphs
import app.cue.launcher.data.scenario.Activation
import app.cue.launcher.data.scenario.Scenario
import app.cue.launcher.data.scenario.SemanticStyle
import app.cue.launcher.data.scenario.SystemActionType
import app.cue.launcher.data.scenario.TapAction
import app.cue.launcher.data.scenario.TemplateItem
import app.cue.launcher.data.scenario.TemplateLayout
import app.cue.launcher.data.scenario.TileContent
import app.cue.launcher.data.scenario.TileProgress
import app.cue.launcher.data.scenario.TriggerPayload
import app.cue.launcher.data.scenario.scenarioJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import java.security.MessageDigest
import java.time.ZoneId
import java.util.Base64

private const val MILLIS_PER_HOUR = 3_600_000L

const val WATCH_HORIZON_MILLIS = 48 * MILLIS_PER_HOUR

// A state holding throughout a projection made at now starts here.
fun watchReplayStart(now: Long): Long = now - WATCH_LOOKAROUND_MILLIS

data class WatchItem(
    val label: String?,
    val icon: String?,

    // For a Home Assistant item without an icon of its own: the entity's icon by its domain, never
    // by a state the pushed content would keep after it changed, so only where no state changes it;
    // the state's own comes only with the watch app's request (watchLiveEntry), which the watch app
    // waits for while glyphFromState.
    val haGlyphs: List<String> = emptyList(),
    val glyphFromState: Boolean = false,

    // The watch app shows the entity's state under the item: watchLiveEntry answers one for it.
    val showsState: Boolean = false,
    val actions: List<TapAction>,
    val run: WatchRun,
    val protected: Boolean = false,
    val enabled: Boolean = true,

    // Only for a button whose one action is the Mac's lock: the state it shows.
    val macLocked: Boolean? = null,
)

// What a tap on the watch must still find at its item on the phone, or run nothing: the scenario,
// the label and the resolved actions, as the first 12 bytes of their SHA-256 in base64url. Anything
// else of the item (its state, its icon) may change under a tap without changing what it runs.
fun watchItemKey(scenarioId: String, item: WatchItem): String {
    val canonical = buildJsonArray {
        add(scenarioId)
        add(item.label)
        add(scenarioJson.encodeToJsonElement(ListSerializer(TapAction.serializer()), item.actions))
    }
    val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toString().encodeToByteArray())
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOf(WATCH_ITEM_KEY_BYTES))
}

private const val WATCH_ITEM_KEY_BYTES = 12

data class WatchEntry(
    val scenarioId: String,
    val name: String,
    val priority: Int,
    val isStatic: Boolean,
    val layout: TemplateLayout,
    val text: String?,
    val text2: String?,
    val items: List<WatchItem>,
    val progress: TileProgress? = null,
    val semantic: SemanticStyle = SemanticStyle.UNSPECIFIED,

    // The queue order's start: 0 for static content.
    val since: Long,

    // From validFrom up to, not including, validUntil, which is never past the projection's
    // horizonEnd. Null is static content, or a tile waiting for its end event, which the phone
    // sends a new projection for when it comes.
    val validFrom: Long,
    val validUntil: Long?,

    // What the watch app asks the phone for while it shows the entry (watchLiveEntry): the event's
    // values its texts were filled in from, and whether a Home Assistant state is shown in them or
    // on an item at all.
    val payload: TriggerPayload = TriggerPayload.EMPTY,
    val haLive: Boolean = false,
) {
    fun isValidAt(at: Long): Boolean = at >= validFrom && (validUntil == null || at < validUntil)
}

data class WatchProjection(
    val generatedAt: Long,

    // Nothing scheduled is known past it, so the watch shows no scheduled entry after it until a
    // newer projection comes.
    val horizonEnd: Long,
    val entries: List<WatchEntry>,
)

// Fixed keys only, so the watch keeps this order for whatever entries hold at the moment it draws.
private val WATCH_ORDER: Comparator<WatchEntry> = compareBy<WatchEntry> { it.isStatic }
    .thenByDescending { it.priority }
    .thenByDescending { it.since }
    .thenBy { it.name }
    .thenBy { it.scenarioId }
    .thenBy { it.validFrom }

// The calendar a projection is computed from: every calendar, as the engine's calendar_event reads
// it (CalendarConditions, without calendarIds, not the widget's choice), with every instance
// overlapping this range; null while the calendar cannot be read, which leaves a calendar_event
// unknown, as on the phone.
fun watchCalendarRange(now: Long, horizonMillis: Long = WATCH_HORIZON_MILLIS): LongRange =
    (now - WATCH_LOOKAROUND_MILLIS)..(now + horizonMillis + WATCH_LOOKAROUND_MILLIS)

// The scenarios a projection is made of: enabled, meant for the watch and able to show there.
fun watchScenarios(scenarios: List<Scenario>): List<Scenario> =
    scenarios.filter { scenario ->
        scenario.enabled && scenario.showsOnWatch && scenario.content is TileContent.Template &&
            watchSupport(scenario).isEmpty()
    }

// measured is read for the signalled aspects only — bluetooth, doNotDisturb, macBridge, macLock —
// each taken to keep its value over the whole horizon; the phone sends a new projection whenever one
// changes. The Mac's lock state of a watch-only scenario's button is read here too, since the phone's
// own reads (macLockShown) leave such scenarios out. dismissed holds, per scenario, when the user
// last closed its tile on the phone.
@Suppress("LongParameterList")
fun watchProjection(
    scenarios: List<Scenario>,
    activations: List<Activation>,
    now: Long,
    zone: ZoneId,
    measured: SystemState = SystemState(),
    calendar: List<CalendarEvent>? = null,
    haIcons: HaIconContext = HaIconContext(),
    horizonMillis: Long = WATCH_HORIZON_MILLIS,
    dismissed: Map<String, Long> = emptyMap(),
): WatchProjection {
    val byScenario = activations.associateBy(Activation::scenarioId)
    val horizonEnd = now + horizonMillis
    val range = watchCalendarRange(now, horizonMillis)
    val events = calendar?.filter { it.endMillis >= range.first && it.startMillis <= range.last }
    val clock = WatchClock(now, zone, measured, events, horizonEnd)
    val state = WatchItemState(measured.macLock.reportedLocked(), haIcons)
    val entries = watchScenarios(scenarios)
        .flatMap { scenario ->
            watchSpans(scenario, byScenario[scenario.id], clock, dismissed[scenario.id])
                .filter { it.from < horizonEnd && (it.until == null || it.until > now) }
                .mapNotNull { span -> watchEntry(scenario, span, state) }
        }
        .sortedWith(WATCH_ORDER)
    return WatchProjection(generatedAt = now, horizonEnd = horizonEnd, entries = entries)
}

private class WatchItemState(val macLocked: Boolean?, val haIcons: HaIconContext)

private fun watchEntry(scenario: Scenario, span: WatchSpan, state: WatchItemState): WatchEntry? {
    val content = scenario.content as? TileContent.Template
    val resolved = content?.let { watchTemplate(it, span.payload) } ?: return null
    val followed = watchLiveEntities(content, span.payload)
    return WatchEntry(
        scenarioId = scenario.id,
        name = scenario.name,
        priority = scenario.priority,
        isStatic = span.isStatic,
        layout = resolved.layout,
        text = resolved.text,
        text2 = resolved.text2,
        items = resolved.items.map { watchItem(it, state, followed) },
        progress = span.payload.progress,
        semantic = span.payload.semantic,
        since = span.since,
        validFrom = span.from,
        validUntil = span.until,
        payload = span.payload,
        haLive = followed.isNotEmpty(),
    )
}

private fun watchItem(item: TemplateItem, state: WatchItemState, followed: Set<String>): WatchItem {
    val actions = item.actions.map(::fromWatch)
    val run = watchRun(actions)
    val varies = haItemGlyphFollowsState(item, state.haIcons)
    return WatchItem(
        label = item.label,
        icon = item.icon,
        haGlyphs = haGlyphEntity(item)
            ?.takeUnless { varies }
            ?.let { haStateGlyphs(state.haIcons.table, it, null, state.haIcons.attributes[it]) }
            .orEmpty(),
        glyphFromState = varies && haGlyphEntity(item) in followed,
        showsState = haIconEntity(item)?.let { it in followed } == true,
        actions = actions,
        run = run,
        protected = actions.any(::watchProtected),
        enabled = run != WatchRun.NEVER && templateItemEnabled(item, state.macLocked),
        macLocked = state.macLocked.takeIf { onlyLocksMac(item) },
    )
}

// The vault's state never reaches the watch, so its toggle there only locks: always possible, and
// on a locked vault a harmless success.
private fun fromWatch(action: TapAction): TapAction =
    if ((action as? TapAction.SystemAction)?.action == SystemActionType.VAULT_TOGGLE) {
        action.copy(action = SystemActionType.VAULT_LOCK)
    } else {
        action
    }
