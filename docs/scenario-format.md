# The scenario format

Cue: React & Act keeps every scenario, every backup and every example in this repository in one JSON
format, `schemaVersion 1`. This file is its reference: the fields, the values they take and the
checks an import runs. What scenarios do and how to build them in the app is in the
[README](../README.md#scenarios); this is for writing or reading a file by hand, for tools that
produce one, and for checking what a shared file will do.

The format is a **stable public contract**, because files people keep and share depend on it. Within
`schemaVersion 1` a change may only add — an optional field or a new enum value; removing or
renaming anything needs a new `schemaVersion`, and the app migrates older files when it imports
them. Files are UTF-8 JSON, and export and import are lossless both ways; how the app stores
scenarios inside is not part of the contract.

## Contents

- [One scenario](#one-scenario)
- [Conditions](#conditions)
- [Content](#content)
- [Actions](#actions)
- [Values from a notification](#values-from-a-notification)
- [TV scenes](#tv-scenes)
- [The watch](#the-watch)
- [Envelopes](#envelopes)
- [Placeholders](#placeholders)
- [Import validation](#import-validation)

---

## One scenario

```json
{
  "schemaVersion": 1,
  "id": "uuid",
  "name": "Evening at home",
  "enabled": true,
  "priority": 60,
  "size": "2x2",
  "match": "all",
  "conditions": [
    { "type": "time_window", "from": "18:00", "to": "23:00", "days": [1,2,3,4,5,6,7] },
    { "type": "wifi", "mode": "ssid", "ssid": "{{PLACEHOLDER:wifi_home}}", "negate": false }
  ],
  "content": {
    "kind": "template",
    "layout": "four_icons",
    "text": null,
    "text2": null,
    "items": [
      { "label": "Lights", "icon": "mdi:lightbulb-off",
        "action": { "kind": "ha", "service": "light.turn_off", "entity": "light.living_room", "data": {} } }
    ]
  }
}
```

- `size`: `"1x1" | "2x2" | "4x2" | "overlay"` — `overlay` is reserved and rejected in v1.
- `match`: `"all" | "any"`, default `"all"` — *all at once* and *any of them* in the builder.
  `"all"` accepts at most one instant condition and rejects the scenario otherwise; `"any"` takes
  any number.
- `conditions`: 0..N, joined by `match`. Empty array = static content.
- `priority`: whole number ≥ 0, no upper bound.
- `pinnedPosition`: optional, 0-based index of the slot of a fixed position — `0..2` for `1x1`, `0`
  for `2x2`, never allowed on `4x2` or on the overflow slot of a size. Several scenarios may carry
  the same value; that is a shared position, not a conflict. Absent means floating.
- `tv`: optional, the look the scenario gives a TV, which makes it a scene; see
  [TV scenes](#tv-scenes). A scenario with `tv` and without `content` is a scene and needs no
  `size`: one given beside it is not used, though a value other than the four above still turns the
  scenario down.
- `surfaces`: optional, where the scenario shows — an array of `"phone"` and `"watch"`, tidied on
  import to that order without repeats. Absent means `["phone"]`, which is never written.
  `["phone", "watch"]` shows the tile on the phone and on a watch with Cue: React & Act, `["watch"]`
  on the watch alone, which the phone's home screen leaves out, so a `pinnedPosition` there is not
  used. An empty array, or another value, turns the scenario down. What may go to the watch is in
  [The watch](#the-watch). An older version of Cue: React & Act ignores `surfaces` like any unknown
  field and shows the scenario on the phone. A TV scene does not use it, though a value other than
  the two above still turns the scene down.

## Conditions

```json
{ "type": "time_window",    "from": "18:00", "to": "23:00", "days": [1,2,3,4,5,6,7], "negate": false }
{ "type": "bt_connected",   "mac": "{{PLACEHOLDER:bt_car}}", "negate": false }
{ "type": "wifi",           "mode": "any|ssid", "ssid": "…", "negate": false }
{ "type": "charging",       "negate": false }
{ "type": "audio_output",   "negate": false }
{ "type": "media_playing",  "packages": ["com.google.android.apps.youtube.music"], "negate": false }
{ "type": "ringer_mode",    "mode": "silent|vibrate|normal|dnd", "negate": false }
{ "type": "calendar_event", "startEarlyMinutes": 15, "endEarlyMinutes": 5, "negate": false }
{ "type": "ha_state",       "entity": "media_player.living_room_tv", "states": ["playing", "paused"], "negate": false }
{ "type": "mac_nearby",     "negate": false }
{ "type": "mac_locked",     "negate": false }
{ "type": "vault_unlocked", "negate": false }

{ "type": "time_instant",   "at": "17:00", "days": [1,2,3,4,5], "durationSec": 60 }
{ "type": "alarm",          "durationSec": 3600 }
{ "type": "bt_disconnected","mac": "{{PLACEHOLDER:bt_car}}", "durationSec": 120 }
{ "type": "notification",   "package": "com.example", "contains": "pickup",
                            "extract": [ { "name": "code", "after": "code", "kind": "number" } ],
                            "durationSec": 300 }
{ "type": "ha_event",       "code": "doorbell", "durationSec": 60 }
{ "type": "notification_ended", "package": "com.google.android.apps.maps", "ongoing": true,
                            "minLastedSec": 120, "durationSec": 1800 }
{ "type": "place_saved",    "durationSec": 86400 }
{ "type": "manual" }

{ "type": "notification",   "package": "com.example", "contains": "out for delivery",
                            "until": { "type": "notification", "package": "com.example", "contains": "delivered" } }
{ "type": "ha_event",       "code": "washer_done", "durationSec": 43200,
                            "until": { "type": "time_instant", "at": "17:00" } }
```

| Builder | JSON `type` |
|---|---|
| Time window · Bluetooth connected · Wi-Fi · Charging · Headphones or speaker | `time_window` · `bt_connected` · `wifi` · `charging` · `audio_output` |
| Something is playing · Ringer mode / do not disturb · Calendar event · Home Assistant — state · Mac nearby · Mac locked · Vault unlocked | `media_playing` · `ringer_mode` · `calendar_event` · `ha_state` · `mac_nearby` · `mac_locked` · `vault_unlocked` |
| A moment in time (at a set time / at the alarm) · Bluetooth disconnected · Notification from an app | `time_instant` / `alarm` · `bt_disconnected` · `notification` |
| Home Assistant — event · Notification ended · A place is remembered | `ha_event` · `notification_ended` · `place_saved` |

`days` is ISO (Monday = 1). Times are `HH:mm`. `durationSec` and `until` belong **only** to the
seven instant types of the table; `durationSec` must be positive and defaults to 60 unless the
condition has an `until`. `negate` belongs **only** to the twelve state types and defaults to
`false`. On `notification_ended`, `ongoing` (default `false`) and `minLastedSec` (default none) are
optional and left out of the file when they are not set. On `ha_state`, `entity` is an entity id and
`states` holds at least one state; both are tidied on import — the entity id and the states trimmed
and lower-cased, empty and repeated states dropped.

`until` is optional and ends the tile by an event instead of the countdown: the tile stays until
that event arrives. In the builder it is the *event* choice under *How long it stays visible*, whose
*At the latest after* sets the `durationSec` alongside. It is left out of the file when it is not
set. It takes one of five types, each with the fields of the condition of the same type; a
`durationSec`, `extract`, `negate` or `until` inside it is ignored like any unknown field:

| `until.type` | Fields | Ends the tile when |
|---|---|---|
| `time_instant` | `at`, `days` (default every day) | the set time comes on one of the days |
| `alarm` | none | the alarm rings |
| `bt_disconnected` | `mac` (optional, none means any device) | a Bluetooth device disconnects |
| `notification` | `package`, `contains` (optional) | a notification from the app arrives, with `contains` in its text when given |
| `ha_event` | `code` | Home Assistant sends that event code |

With `until` the 60-second default no longer applies, so without `durationSec` the event is what
ends the tile — apart from closing it with a long-press → **Close** or a state condition failing
under `"match": "all"`. On a `notification` condition, `until` of any type makes the notification
only the start: dismissing it leaves the tile, which waits for its end, whereas the tile of a
`notification` condition without `until` also ends when the notification that fired it is dismissed.
A `durationSec` given alongside is a safety cap: whichever comes first, the event or the end of the
countdown, ends the tile. A `time_instant` end is fixed as a moment when the tile appears, so a
later time-zone change does not move it. A `notification` end that is posted and dismissed again
while the notification listener of Cue: React & Act is not connected is missed; the tile then stays
until it is closed or the cap runs out, which is what a `durationSec` alongside is for. An older
version of Cue: React & Act ignores `until` like any unknown field and ends the tile by the
countdown.

`manual` is an instant condition with no fields of its own: it fires when the scene is switched on
by hand, for as long as is chosen then, so a `durationSec` or `until` on it is ignored like an
unknown field. Only the TV offers the switch, for its scenes (see [TV scenes](#tv-scenes)); the
phone's builder does not offer the condition, and on a tile it never fires. An older version of
Cue: React & Act does not know `manual` and turns down the scenario that carries it, as it does with
any unknown condition type.

`calendar_event` holds while an event with a start and an end time is in progress; an all-day event
does not count. `startEarlyMinutes` and `endEarlyMinutes` are optional whole numbers of minutes from
0 to 1440, both 0 by default and left out of the file when they are 0: the condition holds from
`startEarlyMinutes` before an event starts until `endEarlyMinutes` before it ends. A meeting from
14:00 to 15:00 with `"startEarlyMinutes": 15` counts from 13:45 to 15:00, so a scenario that turns
on Do Not Disturb has it on before the meeting begins; with `"endEarlyMinutes": 5` as well, it stops
at 14:55. An event the minutes leave nothing of — an `endEarlyMinutes` that reaches back to its
start moved by `startEarlyMinutes` — never holds, and negated the condition holds outside the moved
windows. On the watch the moved times are the ones sent ahead. An older version of Cue: React & Act
ignores both fields like any unknown field and keeps to the event's own times.

`mac_nearby` has no fields of its own. It holds only while the Mac bridge is turned on, a Mac is
paired and that Mac is present: found close by over Bluetooth, and still counted for about a minute
after it leaves. Otherwise it is false — with the bridge off or no Mac paired too, false and not
unknown, so a negated `mac_nearby` holds there. A file that carries it imports the same whether the
bridge is set up on the phone or not.

`mac_locked` has no fields of its own either. It holds only while the Mac bridge is turned on, a Mac
is paired, that Mac is present the way `mac_nearby` counts it, and the Mac has reported its screen
locked; negated, only while that Mac is present and has reported it unlocked. With the bridge off,
no Mac paired, the Mac away or its screen not reported yet, the condition is unknown — unlike
`mac_nearby` — and satisfies neither form, like a condition whose permission is missing. A file that
carries it imports the same whether the bridge is set up on the phone or not.

`vault_unlocked` has no fields of its own either. It holds while the vault is unlocked on the phone:
from an unlock until the vault locks again — with `vault_lock` or `vault_toggle`, on its settings
screen, by its automatic lock or when the phone or the launcher restarts. It turns false at the
session's limit wherever it is read: with the home screen on, the vault locks at that moment; away
from it a scenario reads it as false from the limit on, even before the vault has locked, and a
reading kept for an event's five seconds turns false at the limit too. With no vault set up it is
false and not unknown, so a negated `vault_unlocked` holds there. A file that carries it imports the
same whether a vault is set up on the phone or not.

## Content

| `kind` | Fields |
|---|---|
| `template` | `layout` (`icon_text` → 1×1; `text_only` / `text_two_icons` / `four_icons` → 2×2), `text`, `text2?`, `items` (1 / 1 / 2 / 4 of `{label?, icon?, action}`) |
| `launcher_widget` | `widget`: `"calendar"` (4×2) · `"clock"` (4×2) · `"media"` (4×2) · `"searchbar"` (2×1, static area only). No tap action — clicks belong to the widget |
| `app_widget` | `package`, `provider`, `appWidgetId` — always a **string**, either a placeholder or a bound id as text (`"8"`) |

`icon` is an MDI name (`"mdi:gate"`); `null` means "derive it from the action", which for an `ha`
action is the `icon` of the Home Assistant event that raised the tile, if it brought one, and
otherwise, with an entity, the icon Home Assistant draws for that entity — for `stateEntity` when it
is set — following its state. `label` names the icon: on a `1×1` it is the caption under the chip,
on `text_two_icons` and `four_icons` it sits inside the chip under the glyph. An item without one
shows the glyph alone.

## Actions

`items[].action` is an **object, or an array of objects** executed in order.

```json
{ "kind": "app",        "package": "com.spotify.music" }
{ "kind": "app",        "package": "com.microsoft.office.outlook", "profile": "work" }
{ "kind": "shortcut",   "package": "…", "shortcutId": "…" }
{ "kind": "deeplink",   "uri": "google.navigation:q=Home" }
{ "kind": "deeplink",   "uri": "intent://devices/controller#Intent;scheme=googlehome;package=com.google.android.apps.chromecast.app;end" }
{ "kind": "capability", "package": "…", "capability": "…" }
{ "kind": "activity",   "package": "…", "component": "…" }
{ "kind": "system",     "action": "ringer_silent|ringer_vibrate|ringer_normal|dnd_on|dnd_off|flashlight|tv_remote|remember_place|show_place|mac_lock|vault_toggle|vault_unlock|vault_lock|panel_volume|panel_internet|panel_wifi|panel_nfc|open_settings|open_reader" }
{ "kind": "ha",         "service": "light.turn_off", "entity": "light.living_room", "data": {}, "confirm": false }
{ "kind": "ha",         "service": "lock.open", "entity": "lock.front_door", "confirm": true, "stateEntity": "binary_sensor.front_door_contact" }
```

`shortcut` covers both the app shortcuts and the ones picked in the app, `capability` is *What the
app can do*, `activity` an *App screen*, and `deeplink` both *Links into the app* and a custom link.
`entity`, `data`, `confirm` (default `false`) and `stateEntity` are optional on an `ha` action;
`stateEntity` is *Icon state from* and is written only when set.

The `system` action `mac_lock` locks the screen of the Mac paired through the Mac bridge. Like
`mac_locked` it imports and stays valid whether the bridge is set up or not; without a paired Mac a
tap only says so. An item whose only action is `mac_lock` follows the Mac's lock state on a tile and
does nothing unless the Mac is present and reports its screen unlocked. An item with more actions
ignores the lock state and always runs them all, `mac_lock` after every other one.

The `system` actions `vault_toggle`, `vault_unlock` and `vault_lock` work the vault on the phone:
its read-only view of the encrypted vault file that the Mac app Cue: Vault & View (for Google Drive)
creates and writes on the Mac. `vault_unlock` unlocks it, and on a vault already unlocked shows its
files; `vault_lock` locks it; `vault_toggle` locks an unlocked vault and otherwise does what
`vault_unlock` does. They too import and stay valid whether a vault is set up on the phone or not;
without one, a tap opens the vault's settings. An item whose only action is one of them shows on a
tile whether the vault is locked or unlocked, its icon in the accent colour while it is unlocked,
and can always be tapped. All of them run in the order they are written.

The `system` action `open_reader` opens Cue: Feed & Follow (the reader) as it was left, the app of
its own that the *Cue: Feed & Follow* switch in the launcher's settings adds. It needs the reader
switched on. Like `mac_lock` it imports and stays valid while the reader is off, and a tap then only
says so.

`profile` is optional on `app`, `shortcut` and `capability`, the only kinds Android lets a launcher
start in another profile. Its one value is `"work"`: the action starts the app in the work profile,
and on a phone without one it reports its target missing. Left out, the action runs in the personal
profile, and that is how it is written — an action of the personal profile carries no `profile` at
all. Any other value is an unknown enum and rejects the scenario.

## Values from a notification

A `notification` condition can carry up to four rules in `extract`, each pulling one value out of
the notification's title and text for the tile's `{notif:<name>}`. The builder writes them from a
sample you tap (see the [README](../README.md#values-from-a-notification)); this is what they mean.

A rule has four fields:

| Field | Required | What it does | Example |
|---|---|---|---|
| `name` | yes | the name the value is written under: a rule named `code` fills `{notif:code}` in the tile texts. `[a-z0-9_]`, at most 32 characters, unique within the condition, not `title` or `text` | `"name": "code"` |
| `after` | no | the text the value follows, matched as whole words regardless of case and diacritics. Without it the rule takes the first value of its kind anywhere in the notification | `"after": "pickup code"` |
| `kind` | yes | what the value looks like and where it ends — one of the eight kinds below | `"kind": "number"` |
| `until` | for `until` only | the text that ends the value, matched as whole words like `after`; it is not part of the value. Ignored and dropped for any other kind | `"until": "."` |

The kinds, each with a notification it reads, the rule, and the value that ends up on the tile:

| Kind | What it reads | Notification text | Rule | Value |
|---|---|---|---|---|
| `number` | digits; a group joined by `-`, or by one space when the group is exactly three digits, stays with them, and so does a minus (`-` or `−`) touching the first digit, unless a word or a number hangs on it (`R-1234`) | `Your pickup code: 482 913. Pickup point: 5 Main St` | `after: "pickup code"` | `482 913` |
| `code` | letters, digits and `-`, with at least one digit; a word without a digit is not a code | `Your code A7K-29Q is ready` | `after: "code"` | `A7K-29Q` |
| `amount` | a sum with an optional sign and a currency before or after it — Kč, CZK, €, EUR, $, USD, £, GBP, zł, PLN, Ft, HUF, CHF; without `after` only an amount that names its currency counts | `Card payment of −€1,249.00 at Albert` | none | `−€1,249.00` |
| `time` | `H:MM` or `HH:MM`, optionally with seconds; hours 0–23, minutes 0–59 | `Train R 1234 departs 14:05 from platform 3` | `after: "departs"` | `14:05` |
| `date` | `d.m.yyyy`, `d. m. yyyy`, `d.m.`, `d. m.`, `yyyy-mm-dd`, `d/m/yyyy`; the day must exist in its month | `Collect it by 12/10/2026` | `after: "by"` | `12/10/2026` |
| `word` | one word — letters and digits, with `-` `'` `.` `_` allowed only inside it | `Card payment of −€1,249.00 at Albert` | `after: "at"` | `Albert` |
| `line` | the rest of the line, without trailing `. , ; :`; for a value at the end of its line | `Pickup point: 5 Main St, Springfield` | `after: "pickup point"` | `5 Main St, Springfield` |
| `until` | everything up to the `until` text, without trailing `. , ; :`; for a value in the middle of a one-line notification. No `until` text found means no value | `Pickup point: 5 Main St, Springfield. Collect it by Friday.` | `after: "pickup point"`, `until: "."` | `5 Main St, Springfield` |

When the value itself contains the `until` text, a `"."` cuts it short: in the notification
`Pickup point: unit no. 5, Springfield. Collect it by Friday.` it stops at the abbreviation `no.`.
Ending the value at the next sentence instead, with `until: "Collect"`, reads
`unit no. 5, Springfield` — and that is the rule the builder proposes for it.

`after` is matched as whole words, regardless of case, diacritics and how many spaces stand between
them (`cafe` finds `Café:` but not `cafeteria`). After it, spaces, one abbreviation dot,
`: - – — # =`, opening quotes and brackets, and at most one line break are skipped, and the value
has to follow right there; a minus or a sign touching the digits of a `number` or an `amount` is
part of the value, not a separator. Every occurrence of `after` is tried in turn. The text read is
the first 2000 characters of title and body; a value is at most 200 characters and comes out exactly
as written. A rule that finds nothing adds no value, and a tile that needs it does not show. Reading
walks the text with no pattern engine behind it, so no rule — picked, typed or imported — can make
it slow.

## TV scenes

```json
{
  "schemaVersion": 1,
  "id": "movie-evening",
  "name": "Movie evening",
  "priority": 50,
  "match": "any",
  "conditions": [
    { "type": "time_window", "from": "20:00", "to": "23:30", "days": [5, 6] },
    { "type": "manual" }
  ],
  "tv": {
    "dock": ["org.jellyfin.androidtv", "com.netflix.ninja", "com.disney.disneyplus"],
    "rows": ["continue", "news"],
    "newsGenre": "thriller",
    "accent": "#8C9EFF"
  }
}
```

A scenario that carries `tv` is a scene: instead of a tile on the phone it gives Cue: React & Act on
a TV its look while its conditions hold. A scene usually has no tile: it leaves out `content`, and
then needs no `size` either — one given is not used, though a value other than the four still turns
the scene down. The phone's import leaves a scene out and says how many scenes it left. A scenario
with a tile and `tv` both is a tile on the phone and a scene on a TV. The TV keeps its scenes per
profile, one document per scene, read by the same reader and checked by the same rules as an import
on the phone. An older version of Cue: React & Act cannot read a scene without `content` and turns
it down as unreadable; a tile that carries `tv` it imports as a plain tile, ignoring `tv` like any
unknown field.

Every field of `tv` is optional, and a part of the look a scene leaves out stays as the user set it
on the TV:

| Field | Value | What the TV does |
|---|---|---|
| `dock` | array of package names | the dock shows these apps in this order, as far as they are installed; `[]` is an empty dock |
| `rows` | array of `"continue"`, `"news"`, `"inputs"` | Home shows the rows listed and hides the others; `inputs` is the row of the TV's inputs, which a TV shows only while its settings turn the row on, so a scene can hide it but not bring it unasked; a row this version does not know is ignored, not refused |
| `newsGenre` | a genre id of the Streaming Availability API (`"comedy"`, `"thriller"`) or `"all"` | the News row's genre while the scene is in force, in place of the one chosen in the settings and of the one picked on the row, which both come back when it ends untouched; a genre picked on the row meanwhile lasts only as long as the scene; a genre no title carries falls back to all genres, as the settings' choice does |
| `accent` | `"#RRGGBB"` | the accent colour; a value that does not parse leaves the accent alone, as `customAccent` does |

Home places Continue above the dock and News below it, so for now the order of `rows` changes
nothing; it is kept for the rows that will share a side. Package names in `dock` are tidied like
the condition packages: trimmed, empty and repeated ones dropped.

The TV evaluates a scene's conditions with the phone's rules but measures only the clock, so
`time_window` and `manual` are what switch a scene on there; any other condition is unknown on a TV
and holds neither plain nor negated, as a condition whose permission is missing does on a phone.
`manual` is switched on from the TV's scenes page for an hour, for three hours, until midnight or
until it is switched off, one scene at a time: switching another one on replaces it. Like any event,
under `"match": "all"` it can only be switched on while the scene's state conditions hold, and it
ends for good the moment one of them fails, as on the phone: once the scene's `time_window` closes,
the switch is over, and the window opening again does not bring it back. A condition the TV cannot
measure neither lets it be switched on nor ends it. Under `"any"` it holds on its own.

Of the scenes that hold, the one with the highest `priority` wins, and a tie goes to the `id` that
sorts first. When none holds, the scenes without conditions compete the same way; with none of
them either, the TV wears the look the user set. Only the winner's look applies: what it leaves
out comes from the user's settings, never from another scene.

## The watch

A scenario with `"watch"` in `surfaces` shows on a Wear OS watch paired with the phone, in the watch
app's list and, while it comes first, in the watch's Cue: widget. The phone evaluates it with the
rules above and sends the watch what to show, with the time from which and the time until which it
holds; the watch evaluates nothing. The order is the phone's queue order — scenarios with conditions
before static content, then the higher `priority`, then the later start — over every size at once.
The watch must never show what no longer holds, so only what the phone keeps current while its
screen is off goes there. The import, the builder and the AI chat apply the same rules, and a
scenario that breaks one is turned down with every reason named:

- **Content**: a `template` only, so a `1x1` or `2x2` tile; a `launcher_widget`, an `app_widget` and
  a `4x2` tile are refused.
- **Texts**: values the activation brings — `{notif:…}`, the fields of a Home Assistant event,
  `{place:…}` — are fine, and so is a live Home Assistant state, `{ha:<entity_id>}`. The content the
  phone sends holds `–` in its place; the watch app asks the phone for the state while it is open
  and shows the card, and the widget shows no texts.
- **Actions**: any but `vault_unlock`, as the watch never unlocks the vault. On the watch
  `vault_toggle` acts as `vault_lock`: the vault's state never reaches the watch, so both lock and
  are always enabled, locking a locked vault being a harmless success. An `ha` action with
  `"confirm": true` asks for a confirming gesture.
- **Conditions**, by how the phone learns of a change while its screen is off:

| Kind | Types | On the watch |
|---|---|---|
| events | every instant type | yes |
| known ahead | `time_window`, `calendar_event` | yes, the watch is sent the times ahead |
| states the phone is woken for while a watch is connected | `bt_connected`, `mac_nearby`, `mac_locked`, `ringer_mode` with `dnd` | yes |
| states with no such signal | `charging`, `vault_unlocked`, `wifi`, `audio_output`, `media_playing`, `ha_state`, `ringer_mode` with `silent`, `vibrate` or `normal` | only as a gate, see below |

A state with no such signal may only gate the single instant condition of a `"match": "all"`
scenario, and only while that event's tile surely ends within 15 minutes of firing: the countdown
with no `durationSec`, a `durationSec` of at most 900 — with an `until` of any type beside it too —
or, on a `time_instant`, an `until` of type `time_instant` at most 15 minutes after `at` on every
day it fires. The state is read when the event fires; should it change while the tile shows, the
phone may not hear of it, so the watch shows the tile at most until that end. Under `"any"`, or
without an instant condition, such a state starts and holds the scenario on its own and is refused,
and so is a gated event whose tile may last longer.

The phone sends the watch a projection: when it was made, the end of its horizon 48 hours ahead,
and the entries with the time from which and until which each holds. It plays the scenarios forward
on the clock with its own rules: windows, calendar events and `time_instant` conditions by their
times, and a signalled state at the value measured when the projection was made, as any change of
one makes the phone send a new projection. A `time_instant` whose `until` is an end event other than
`time_instant` is not played ahead, since neither that event nor a dismissal is known in advance;
like any other event, it reaches the watch as the phone fired it. No entry played ahead lasts past
the horizon; only a tile waiting for its end event has no end until the phone sends the next one.

```json
{
  "schemaVersion": 1,
  "id": "watch-doorbell",
  "name": "Doorbell on the wrist",
  "priority": 900,
  "size": "2x2",
  "surfaces": ["phone", "watch"],
  "conditions": [ { "type": "ha_event", "code": "doorbell", "durationSec": 120 } ],
  "content": {
    "kind": "template",
    "layout": "text_two_icons",
    "text": "Someone is at the door",
    "items": [
      { "label": "Camera", "icon": "mdi:cctv", "action": { "kind": "deeplink", "uri": "homeassistant://navigate/lovelace/cameras" } },
      { "label": "Open gate", "icon": "mdi:gate", "action": { "kind": "ha", "service": "cover.open_cover", "entity": "{{PLACEHOLDER:ha_gate}}", "confirm": true } }
    ]
  }
}
```


## Envelopes

- **One scenario:** the object above; it carries its own `schemaVersion`, so a scenario lifted out
  of a set is a valid file.
- **A set:** `{ "schemaVersion": 1, "name": "…", "scenarios": [ … ] }`, tiles and scenes alike.
- **A whole configuration:** the set plus any of `staticZone`, `appearance`, `drawer`, `gestures`,
  `widgets`, recognised by the fields present. `staticZone` carries the sparse grid, both docks and
  the widget page; positions are never renumbered, so the gap left by an uninstalled app is part of
  the backup. `widgets` carries the settings of the launcher's own widgets that make sense on
  another phone — for now `{ "mediaApp": "com.spotify.music" }`, the player the media widget
  follows. `appearance` carries the icon mode, the per-app icon exceptions and the accent:
  `"accent"` is `primary`, `tertiary` or `custom` — *Main*, *Second* and *Custom* in the settings —
  and `"customAccent"` the custom colour as `"#RRGGBB"`, kept even while another accent is chosen.
  An accent this version does not know reads as `primary`, and so does `custom` without a colour
  that parses.

```json
"staticZone": {
  "grid": [
    { "position": 0, "kind": "shortcut",        "package": "com.android.chrome", "component": "…" },
    { "position": 1, "kind": "folder",          "name": "Tools", "items": [ { "package": "…", "component": "…" } ] },
    { "position": 2, "kind": "launcher_widget", "widget": "searchbar" },
    { "position": 4, "kind": "app_widget",      "package": "…", "provider": "…",
                     "appWidgetId": "{{PLACEHOLDER:widget_8}}", "columnSpan": 4, "rowSpan": 2 }
  ],
  "dock": [ { "position": 0, "kind": "shortcut", "package": "…", "component": "…" } ],
  "widgetPanel": {
    "widgets": [ { "position": 0, "kind": "launcher_widget", "widget": "clock" },
                 { "position": 1, "kind": "app_widget",      "package": "…", "provider": "…",
                   "appWidgetId": "{{PLACEHOLDER:widget_9}}", "rowSpan": 3 } ],
    "dock":    [ { "position": 3, "kind": "shortcut", "package": "…", "component": "…" } ]
  }
}
```

In `widgetPanel.widgets`, `rowSpan` is the height an app widget was given on the widget page — 1 or
more rows, 2 when the field is absent. The page is always 4 columns wide, so there is no
`columnSpan`.

A whole configuration may also carry `reader`: whether the reader app is on, its sources and its
website tabs. It does not make a file a configuration on its own — in a file with none of the fields
above, `reader` is ignored. Unlike the parts above, a missing `reader`, or `"reader": null`, leaves
the reader as it is; a present one replaces its sources and tabs. `enabled` switches the reader on
(`true`) or off (`false`); without it the switch stays as it is. The launcher's own export always
writes it. `feeds` and `tabs` are empty when the field is missing; `"feeds": null`, a feed without
its `url` or an `enabled` that is not a boolean makes the whole configuration unreadable. A feed has
its `url` and, when known, its `title`, the website's `siteUrl`, from which the reader takes the
source's icon, and the user's own `name` from *Rename*; a tab has its `url` and the user's own
`name` from *Edit tab*, which the tab bar shows instead of the website's domain. A missing `name`
means the source or tab is not renamed, and the tabs are listed in the order of the tab bar.
Articles, what was read, the sort order, the view and the picked source, icons, logins and website
data are never in the file. The scenarios-only export never writes `reader`, and the whole
configuration's export leaves it out when the reader is off and never ran, or when the reader could
not be read — it did not answer, failed, or gave a part the import would refuse.

```json
"reader": {
  "enabled": true,
  "feeds": [
    { "url": "https://example.org/feed.xml", "title": "Example", "siteUrl": "https://example.org/" },
    { "url": "https://example.net/rss", "title": "Example News – All", "name": "Example News", "siteUrl": "https://example.net/" }
  ],
  "tabs": [ { "url": "https://example.com/" }, { "url": "https://www.scores.example/", "name": "Scores" } ]
}
```

## Placeholders

Anything tied to one phone — an `appWidgetId`, a Bluetooth MAC, an SSID — is exported as
`{{PLACEHOLDER:<key>}}`, and the app asks for it after the import; a scenario with an unfilled
placeholder is imported disabled, not rejected. Placeholder keys are conventionally `wifi_*`, `bt_*`
and `widget_*`, but an unknown key is not an error: a placeholder is a property of any string value,
not a typed field. An imported `appWidgetId` that is a bound id rather than a placeholder is treated
as a placeholder, so a file cannot point a tile at a widget already on this screen. What a shared
file carries, and what it never does, is listed in the README under
[Placeholders and portability](../README.md#placeholders-and-portability).

## Import validation

1. `schemaVersion` — older is migrated, newer is refused with a readable message.
2. Unknown **enum** value — an `until.type` as much as a condition `type` → that scenario is
   rejected, the rest of the set still imports. Unknown **fields** are ignored (forward
   compatibility).
3. At most one instant condition under `"match": "all"`; `durationSec` and `until` only on instant
   ones, and `durationSec` positive.
4. `layout` × item count (1/1/2/4), `layout` × `size`, widget × `size`.
5. `priority` is a whole number ≥ 0, and `pinnedPosition` — when present — is a slot its size can
   actually pin.
6. `id` collisions are **added alongside** with a new id, never overwritten silently. There is a
   preview before anything is written. A pinned position an existing scenario already uses is not a
   collision at all — positions are shared.
7. `items[].action` must carry at least one action.
8. `from` / `to` / `at` must be `HH:mm` and `days` within 1–7, inside `until` too, where `days` must
   not be empty either; `wifi` with `mode: "ssid"` needs a non-empty `ssid`, `ha_state` needs an
   entity id (or a placeholder) and at least one state, an `until` of type `notification` a
   non-empty `package` and one of type `ha_event` a non-empty `code`; the `startEarlyMinutes` and
   `endEarlyMinutes` of `calendar_event` are within 0–1440, and a value that is not a whole number
   leaves the scenario unreadable; `id` must be non-empty.
9. `extract` holds at most four rules; a `name` is `[a-z0-9_]`, at most 32 characters, unique and
   not `title` or `text`; a rule's `after` and `until` are at most 64 characters, and `until` is
   required for the `until` kind and dropped from any other.
10. A file larger than 4 MB is refused as a whole, and one file brings at most 500 scenarios; the
    preview says how many more it held and skipped.
11. Length caps, each rejecting the scenario by naming the field: `id` and `name` at most 200
    characters; the `ha` action's `service` and `stateEntity`, the `ha_state` entity and states
    and the event codes 255; the `ha` `entity` 1000, since it may hold a comma list of ids; tile
    texts, labels, icons, a notification's `contains`, packages, components and widget fields
    1000, and so is every value of `tv`; a deep link `uri`, a `shortcutId` and the `ha` action's
    serialized `data` 8192. A configuration whose gesture action breaks one of them is refused as
    a whole, with the field named as `gestures.<gesture>.<field>`.
12. JSON nested deeper than 128 levels is refused as unreadable, and a deep link `uri` is stored
    trimmed of surrounding whitespace, in a scenario and in a configuration's gestures alike.
13. `surfaces` names at least one of `"phone"` and `"watch"`, and a scenario with `"watch"` keeps
    to what [The watch](#the-watch) allows.
14. A scenario with `tv` and without `content` is a scene and passes every check above but those of
    the tile — `size`, `content`, `pinnedPosition`, `surfaces` and the items; a scenario with
    neither is refused as unreadable, since it misses its `content`. A scene does not use `size` or
    `surfaces`, but a value either does not know still turns it down, as in a tile.
15. A configuration's `reader` holds at most 500 `feeds` and 50 `tabs`. Every `url` and `siteUrl` is
    an `https` address with a valid host and port and no user name or password, and with no
    whitespace of any kind, ISO control character, `\` or lone surrogate; `http://` and an address
    without a scheme are refused, not rewritten. Each is read in the form the reader stores: the
    scheme and host in lower case, the host in ASCII (an internationalised name as punycode,
    `xn--…`), an IPv6 address compressed and an IPv4-mapped one written as IPv4, the default port
    `:443` dropped and leading zeros of any other port trimmed, an empty path written as `/`, `.`
    and `..` path segments resolved, and the characters a URL may not carry percent-encoded in the
    path and the query only — an existing `%xx` is kept as it is, and the fragment is left as
    written. That form is at most 2048 characters long, and no `url` comes twice among the feeds,
    nor among the tabs, once in it — so `https://a.example` and `https://a.example/`, or
    `https://A.example:443/feed` and `https://a.example/feed`, are the same address. The two lists
    are checked apart, so a feed and a tab may share an address, and `siteUrl` is never checked for
    duplicates. A feed's `title` and `name` and a tab's `name` are at most 200 characters. A breach
    refuses the whole configuration and names the field with its index, counted from 0, as in
    `reader.feeds[3].url` or `reader.tabs[1].name`; too many feeds or tabs name the list alone, as
    `reader.feeds`. Only the first breach is reported, in a fixed order: the counts of the feeds,
    then of the tabs, then each feed in turn — its `title` and `name`, its `url`, its `siteUrl` —
    and then each tab in turn — its `name`, its `url`.
