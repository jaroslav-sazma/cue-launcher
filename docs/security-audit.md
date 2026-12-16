# Security audit

**Subject:** Cue: React & Act (`app.cue.launcher`) 1.0.0 · **Date:** 2026-10-11 · **Method:** source
review of the whole `app/` module, the merged release manifest, the Home Assistant blueprints, the
build and CI configuration, the resolved release dependencies and the repository history, with the
conclusions pinned down by unit tests and the import preview checked on an emulator. The Mac bridge
(section 12), which came after 1.0.0, was reviewed within the reviews of its development phases,
2026-10-12 to 2026-10-14, by the same method, against `docs/bridge-protocol.md`, and so was the
vault (section 13), in 2026-11, against `docs/vault-format.md`. The TV launcher (section 14), the
`:tv` module, was reviewed on 2026-12-06 by the same method, with its background behaviour and its
traffic checked on a TV emulator, and so was the phone's side of managing a TV (section 15), on the
same day, between a phone and a TV emulator. The TV launcher's two background switches, YouTube
resume detection and the home switch, were reviewed within their development, 2026-12-08 to
2026-12-09, by the same method, on a TV emulator with a stand-in for YouTube.

**Result: no open findings.** Every area below is described as it stands today; the residual risks
that remain are listed explicitly at the end, as are the things this review did not cover.

## What was reviewed, and where it stands

### 1. Entry points other apps can reach

Every component in the merged manifest was traced from the entry point to the effect.

| Surface | What a foreign app can do | Control |
|---|---|---|
| `HaEventReceiver` (exported broadcast) | send a Home Assistant event | only the pairing secret is read until it matches, compared in constant time; a broadcast without it is dropped and counted as *rejected*. See below for what is read and how much of it |
| `MainActivity` `VIEW` / `SEND` intent filters | hand over a scenario or configuration file | narrowed to `application/json` and `content:`, without `BROWSABLE`; the same rule is applied again in code, since an explicit intent skips the filters. The file lands in a preview the user confirms, nothing is applied on arrival (section 2) |
| `MainActivity` `HOME` / `MAIN` filters | start the launcher | it comes to the front and closes open overlays — what pressing Home does; background-start limits apply to the sender |
| `CueNotificationListener` (exported service) | nothing | guarded by `BIND_NOTIFICATION_LISTENER_SERVICE`, a signature-level permission only the system holds |
| `ProfileInstallReceiver` (exported, from `androidx.profileinstaller`) | nothing | guarded by `android.permission.DUMP`, which only the shell and the system hold |
| `BluetoothDisconnectReceiver` (exported broadcast) | nothing | `ACL_DISCONNECTED` is a protected broadcast no app can send, and the receiver drops any other action; it has to be exported because the Bluetooth module sends it under its own uid, not the system's, and an unexported receiver never hears it; the component is disabled entirely while no enabled scenario starts or ends on a disconnect and no running tile waits for one to end it |
| `NextAlarmReceiver` | nothing | not exported; only the system broadcasts `NEXT_ALARM_CLOCK_CHANGED`; the broadcast is only a wake-up — the alarm time is read back from `AlarmManager`, never from the intent; disabled while no enabled scenario starts or ends on an alarm and no running tile waits for one to end it |
| `AiChatFileProvider` (`FileProvider`) | nothing | not exported; opens only for the app a send grants a one-off read of the one cached AI chat description, see section 11 |
| `ZenModeStatusReceiver` | nothing | not exported; the system sends `AUTOMATIC_ZEN_RULE_STATUS_CHANGED` only to the package that owns the mode; it only removes the launcher's own Do Not Disturb mode once that is off |
| `BridgeCompanionService` (exported service) | nothing | guarded by `BIND_COMPANION_DEVICE_SERVICE`, which only the system holds; declared disabled and enabled only while the Mac bridge is on and paired (section 12) |
| `SafeDocumentsProvider` (exported documents provider) | while the vault is unlocked, read a file the user picked for it | guarded by `MANAGE_DOCUMENTS`, which only the system's document UI holds, so another app reaches a file only through the per-document read grant a picker hands it; read-only, no tree access; document ids that hold for one unlock, and every grant revoked at the lock; declared disabled and enabled only from an unlock to the lock (section 13) |
| `WatchOpenActivity` (exported, `VIEW` + `BROWSABLE` on `cue://<applicationId>/watch/open`) | open the link, so start an invisible activity that finishes | the filter is exactly that scheme, host and path (`WatchLinkManifestTest`); the activity reads only a token of the exact shape from the link and redeems it with `WatchOpenTokens` as it is created, which forgets it at the first use and after 60 s; an unknown, used or expired token, a recreated instance or a host other than the build's own finishes it without running or showing anything (`watchOpenTokenOf`); the token's 60 s hold until the item starts: on a locked phone it asks `KeyguardManager.requestDismissKeyguard` for the unlock and runs nothing unless that succeeds within them, a phone whose `KeyguardManager` cannot be had counts as locked, the wait for the activity to be resumed ends with them as well, the expiry is checked once more right before the item runs, and an activity that stops between the unlock it asked for and the item finishes without running it, while on a phone without the keyguard the token's 60 s alone bound the wait for the screen; it keeps every configuration change, so a rotation or a change of the UI mode during the wait does not recreate it; a good one runs only the item it was issued for, once the activity is resumed, again only if the scenario still shows on the watch, the item's key still matches and the item needs the phone's screen, through `ActionExecutor` with its fingerprint prompt as a tap on the home screen; the run continues in the process's scope after the activity finishes, so nothing of it waits behind a screen that is gone |
| `ProcessTextActivity` (exported, `PROCESS_TEXT` and `SEND` on `text/plain`) | while a Mac is paired, send a text to the user's own Mac clipboard | declared disabled and enabled only while the Mac bridge is on and paired; the text is read through the typed getter alone, an unreadable extras bundle is dropped, the text is capped at 100 KB, and the Mac announces it (section 12) |
| `WatchLinkService` (exported service, Google Play services' Data Layer listener) | nothing | the library's binder admits Google Play services alone, which binds it only for a request on `/cue/hello`, `/cue/content/request`, `/cue/tap`, `/cue/open-token`, `/cue/place` or `/cue/ha/states`, or a change of the `cue_watch` capability, from a paired watch node whose app has the same package and signing key; the hello is decoded as the protocol's or dropped and answered with the protocol version and the app's version code; the content request is answered with the content the phone would put anyway, made from its own scenarios, never from anything in the request — its one field, `shown`, a SHA-256 the watch made of the content it holds, only turns the answer into `WatchContentUnchanged` when it equals the fresh content's own (`watchContentAnswer`) — and, like a hello, arms the wakes; a capability only arms or disarms the watch's wakes. A tap (`WatchTap`) is decoded as the protocol's or dropped and names a scenario and an item's index, never an action: the phone builds that scenario's entry afresh from its own scenarios (`WatchTaps`, `headlessPlan`) and runs the item's actions only while the entry holds now, the item exists, its key — a truncated SHA-256 over the scenario, the label and the resolved actions (`watchItemKey`), which the content carries and the tap echoes — matches the phone's own, and the item is enabled and runs without the phone's screen; a tap with another key or none is answered `stale` and runs nothing; an item that asks for confirmation runs only with `confirmed`, which alone skips `BiometricGate` for that call, and the vault's unlock is refused whatever the projection says; it is run within the binding under a 7 s budget, never queued, and answered with a small result code. A link request is checked the same way (`screenPlan`, only items that need the phone's screen or that the watch could not open, and never *Remember the place*, which reads the location on the phone's own screen alone) and answered with a token of 128 bits from `SecureRandom`, bound to that scenario, index and key, single use, 60 s, in memory only (`WatchOpenTokens`). A place (`WatchPlaceRequest`) is decoded as the protocol's or dropped and checked as a tap (`placePlan`): the item must exist with the same key and remember the place, with every other action of it running without the phone's screen and without a confirmation (`watchReadsPlace`); without a fix it only answers whether a scenario waits for a place, with one the fix must be a finite point within ±90°/±180°, state its accuracy, no rougher than 50 m — a fix without one is refused on both sides — and be stamped within a quarter of an hour of the phone's clock either way, a window that only absorbs the clocks' drift, as the watch itself sends only a fix taken after its search began, by the fix's elapsed-realtime stamp (`isPlausibleAt`, `PlaceFixLimits`, `FixSearch`), and is then saved through `ActionExecutor.perform(placeFromWatch = …)` exactly as a place read on the phone — no second store, no other use — under the same 7 s budget. A request for Home Assistant states (`WatchHaRequest`) is decoded as the protocol's or dropped and names at most 16 scenarios with at most 4 item keys each (`WatchHaLimits`), never an entity: past three requests in any second (`WatchHaPace`) it is answered with nothing; otherwise the phone builds those scenarios' entries afresh (`WatchMirror.liveEntriesNow`, only of scenarios that may show a state), keeps only those that hold now and show a state, takes the entities from its own scenarios (`watchLiveEntities`), reads them once through `HaStateReader` — the same gateway, addresses, credential and home-network rule as the tiles, nothing kept open, nothing written — and answers, within the binding under a 2.5 s budget, only for the items whose key it still has, with the states, the glyph names the states draw, whether each is accented, and the scenario's texts and labels with the states filled in (`watchLiveEntry`). The log names a tap's kind and result, never its actions, a place's kind and result, never its coordinates, and of a request for states how many cards and states and how long it took, never an entity or a state |
| `WatchBluetoothReceiver` (exported broadcast) | nothing | `ACL_CONNECTED`, `ACL_DISCONNECTED` and the A2DP and headset `CONNECTION_STATE_CHANGED` are protected broadcasts no app can send, and the receiver drops any other action and reads only the device's address, compared with the addresses the watch's `bt_connected` conditions name — any other device ends the broadcast before anything is built; exported for the reason `BluetoothDisconnectReceiver` is; declared disabled and enabled only while a watch with Cue: is connected and a watch scenario reads `bt_connected` |
| `WatchCalendarJob` (job service) | nothing | not exported and guarded by `BIND_JOB_SERVICE`, which only the system holds; scheduled only while a watch with Cue: is connected and a watch scenario reads `calendar_event`, with `READ_CALENDAR` granted |

`HaEventReceiver` has to stay exported — the Home Assistant companion app is a separate process and
would not reach an unexported one. A signature-level permission cannot work either, since the
companion app is signed by someone else, and a `normal` one would be granted to any app that asks.
The pairing secret is therefore the control: a 16-character value drawn from `SecureRandom` — the
first character from 24 letters so that it can never be digits only, the rest from a 32-symbol
alphabet, about 79 bits — which the launcher generates, shows in its settings and expects in every
event. It is filtered out of the event fields, so it never reaches a tile template or the event log.
The field is editable so a reinstall can take over the secret existing automations already carry;
anything shorter than 8 characters, carrying a character the companion app splits on, whitespace,
non-ASCII, or digits only, is refused.

What the receiver reads is bounded because every extra is the sender's to choose. The generic
`Bundle.get` would instantiate whatever class a value names — an unknown `Parcelable` throws out of
`onReceive` and takes the process down, a `Serializable` runs its own `readObject` — so it is not
used at all. Before the secret matches, only the secret and the code are read, through the typed
`getString`/`getInt`-style getters, which cast what unparcelling already produced and leave a
`Parcelable` or `Serializable` undecoded; an extras bundle that cannot be unparcelled at all drops
the broadcast. After the secret matched, fields are read the same way and only as text, numbers or
booleans: at most 32 of them, keys of up to 64 characters, values cut at 1024, the code at 64, and
an icon name longer than 64 characters dropped.

An event only ever creates or removes a tile. Tile actions run when the user taps them, never on
arrival, so no path exists from an incoming broadcast to an executed action.

The one thing an event reaches out for is a read. When an event that passed its checks — a Home
Assistant broadcast with the right secret, or a notification some app posted that matches a trigger
— fires a scenario gated by an `ha_state` condition, the launcher reads the states of the entities
the fired scenarios' conditions name, and no others, over REST from the configured instance with its
credential, as one bounded read that is cancelled after three seconds. The sender picks neither the
entities, the address nor anything in the request; it can only make the read happen. A state read
successfully is reused for 30 seconds, and events that follow one another within five seconds share
one reading, so a burst of events or a notification reposted every second does not become a request
per event.

The watch app has few entry points of its own. `WatchListenerService` is exported for Google Play
services in the same way and admits it alone: it answers the hello at `/cue/hello`, takes the
DataItem at `/cue/content`, which only the paired phone's app with the same package and signing key
can put or delete — a deletion, the phone's *Remove watch*, clears what the watch stored — and hears
the phone's `cue_phone` capability come and go. `CueWidgetService`, the widget's provider, is
exported behind `BIND_TILE_PROVIDER`, a permission only the system holds, and draws only from what
the watch has stored. `MainActivity` is exported as the launcher entry and reads nothing of its
intent: started from the watch's list of apps or by the widget's one PendingIntent, it opens the
list at its first card. A debug build adds `WidgetPreviewReceiver`, which renders the widget's
picker previews and is exported behind `DUMP`, which no installed app can hold but the shell does; a
release build does not contain it. The benchmark builds the baseline profile plugin derives from the
release build add `BenchmarkSeedReceiver`, exported behind `DUMP` in the same way, which stores a
seed content and makes the app take a phone as present; they are signed with the debug key, and the
release build contains neither the receiver nor the hook it sets; `verifyReleaseMergedManifest`
fails the release's packaging should its merged manifest ever carry either receiver. The content is
decoded as the protocol's `WatchContent` or dropped, a content of another protocol version is never
stored, nor one older than the stored one unless that lies past the watch's clock, and nothing in it
is run: the watch draws its texts and glyphs, a button opens an app or a link on the watch only
through the hint the phone put there — a launchable app's own entry, or a plain link, never a
serialized intent, a `file:` or a `content:` link — and every other tap goes back to the phone as
the scenario, the item's index and the key of the item as it was drawn. Every tap comes from the
app's own list, which a locked watch does not show; `PlaceActivity` is not exported and is started
by the list alone, and a confirmation on the watch is asked only on a watch with a screen lock. The
phone cannot verify either: it takes the watch's word for `confirmed` and for the watch's screen
lock, and it trusts that word only because the Data Layer delivers it from the same app with the
same signing key on the paired watch, and so it takes the place the watch reads for *Remember the
place*. The watch holds `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` only once the wearer
grants them, asked in `PlaceActivity` after the phone has said it would take a place, reads nothing
with the approximate one alone, and looks for one place per tap there, for at most 30 seconds, only
while that screen is in front, cancelled when it stops; the position goes only to the phone, and the
watch keeps the coordinates only inside the content the phone sends back, which drops them with the
tile. Of the permission it keeps one flag, that the wearer refused the precise location, so that a
refusal for good leads to the watch's settings rather than to a prompt the system answers unseen.
The two place links the phone builds from coordinates are started with `BROWSABLE` and then without
it; any other link stays `BROWSABLE`. With no phone in range the widget and the list still show such
a tile, and only when Maps on the watch takes its link (a `<queries>` lookup of the `geo:` and
`google.navigation:` schemes). While the list is started, the screen is on and a card on screen
shows a Home Assistant state, the app asks the phone on `/cue/ha/states` for the cards on screen
alone, 3 s after the last answer, then 6 and 12 s while the answers stay the same, every second for
10 s after a tap on such a card, naming the cards and item keys only; it keeps the answer in memory,
shows none longer than 19 s after it arrived (its wait plus 7 s, `LIVE_MAX_AGE_MILLIS`), drops it as
the screen goes off and stops asking then and with `onStop`. The phone keeps three small preference
files for the watch, all on the phone alone like the rest of its data: what it armed with the
Bluetooth addresses its wake listens for, a hash of the last content it put with a fingerprint of
what that was made of and what the watch's widget draws of it — the names, glyph names and times of
its cards, no text and no coordinates — and the moments tiles were closed, kept nine days. *Remove
watch* clears all three and the flag that a watch was seen, and deletes the DataItem.

The watch app holds `com.google.wear.permission.PUSH_WATCH_FACES`, which lets the system install one
default face on its behalf: `assets/default_watchface.apk`, the `:watchface` APK built for the
variant's own application id, whose package the system accepts only as
`<application id>.watchfacepush.<name>`, and only with the validation token the watch face validator
generated for exactly that APK at build time, which the manifest's
`DEFAULT_WATCHFACE_VALIDATION_TOKEN` meta-data names. The face is a Watch Face Format package
without code (`hasCode="false"`), signed with a key of its own, not the app's; an installed face is
updated only by an APK signed with the same key, so that key can never change. A release build
without the face's key carries no face and an empty token, and one signed with the app's key but not
the face's fails to package (`requireReleaseWatchFaceKey`), so no release ships an unsigned face.

### 2. Untrusted file import

Scenario and configuration JSON can arrive from any app. The launcher reads it only from a
`content:` URI — a `file:` path would be read with the launcher's own rights rather than a grant the
sender holds — and an intent whose stream extra cannot be unparcelled is ignored. Reads are capped
at 4 MB, a file brings at most 500 scenarios (the rest are counted, never decoded), JSON nested
deeper than 128 levels fails the parse instead of overflowing the stack, parsing runs off the main
thread and is failure-tolerant, and the preview is a lazy list, so a hostile file can neither
exhaust memory nor freeze the home screen. Every free-text field is capped in length — names and
ids at 200 characters, Home Assistant ids at 255, texts, labels and packages at 1000, links,
shortcut ids and serialized Home Assistant data at 8192 — and a scenario over a cap is rejected by
naming the field, so no field of a hostile file reaches layout at an unbounded size; a
configuration whose gesture action breaks a cap is refused as a whole. A deep link's URI is stored
trimmed, and the preview's parser trims before parsing too, so the preview and the executor read
one string the same way wherever it was stored.

The preview lists accepted, rejected, skipped and incomplete entries, and for every scenario what
its tiles do: each action in full rather than its label — an app screen with its package and
absolute class, a shortcut with its id, a capability with its name; a Home Assistant call with its
service, its target and every `*_id` key of its data in full, the rest of the data shortened; a link
parsed by the same code the executor uses, its target app, action, address, MIME type and fallback
shown before the raw text, then what it hands the app — up to five extras as key and value, each cut
to 40 characters, then the number of the rest and their keys, cut the same way — so neither padding
inside an `intent:` link nor extras past the cut of the raw text stay out of view; and a link or an
app screen the launcher would refuse, or a link it cannot parse, marked as such, where a link
refused because a browser could read its address differently names no address and says so. The parts
of a line that name a target are never shortened — the import caps bound them — while free text
around them is cut for display. Every text the preview, and the AI chat's check of a pasted
scenario, takes from the file — names, labels, links, Home Assistant calls, notification rules, the
defects of a rejected entry — is shown on one line and in its own order: line breaks, tabs, other
control characters and every kind of space become a space, a run of them shows as one, and bidi
controls, such as a right-to-left override that would reverse the text after it, and invisible
characters, such as zero-width spaces, the byte order mark or tag characters, are dropped before the
cut, while the zero-width joiner and non-joiner that emoji and several scripts need stay. So a file
can neither reorder what a line says nor push its end out of view, and as the read stops 2 048
characters past the cut, a text of nothing but dropped characters costs no more than a short one. A
Home Assistant call that will run without the confirmation prompt is marked in red, because the file
— not the importing device — decides that flag. Each scenario that pulls values out of notifications
names the app it reads and every rule. A whole configuration additionally names what it replaces:
the gestures and the actions they run and the media widget's player by name, and the home screen's
items, the widget page's widgets, the hidden apps and the icon overrides by their number alone —
which apps it hides is not listed. Nothing is written before the user confirms. Scenarios that still
contain unresolved placeholders are stored disabled, and a concrete `appWidgetId` in a file is
treated as a placeholder, so an import cannot point a tile at a widget the launcher already hosts.
Nothing in an imported file can overwrite the Home Assistant addresses, credential or pairing secret
— those are not part of the format.

### 3. Actions built from scenario data

Scenario data decides what a tap does, so it was checked for what it can reach. Activity launches go
through `ComponentName`, where Android's export rules apply to other apps' components and a
`SecurityException` is caught and reported as a failed action. The launcher itself exports three
activities — `MainActivity`, `ProcessTextActivity` and `WatchOpenActivity` — and an app screen in
its own package is refused before anything is started, as a deep link into it is: the import preview
marks such a screen as refused, and the builder does not offer the launcher's own screens. Deep
links reject the `file:` scheme, and a web address (`http:` or `https:`) passes only in the form
Android's `Uri` and a browser read alike: `scheme://`, a host and at most a numeric port, with no
`\`, `@`, whitespace, control or format character in the authority. `Uri` ends the authority only at
`/`, `?` or `#` and takes everything up to the last `@` for user info, while a browser also ends it
at `\` and opens `https:host` as a host, so `https://evil.example\@bank.example/` would show
bank.example in the preview and open evil.example. Whatever stands before the first colon has to be
a scheme written plainly — a letter, then letters, digits, `+`, `-` or `.` — unless a `/`, `?` or
`#` there makes the data relative: `Intent.parseUri` decodes the `scheme=` of an `intent:` link and
trims nothing, so `scheme=%20https` or `scheme=ht%09tps` gives data in which Android reads no web
scheme at all, while a browser trims the space, drops the tab and opens the host it reads. One check
decides this for the route of a plain link and for the data of a parsed intent, and so for the
preview, which marks such a link as refused, says why and names no address for it, and for the
builder, which asks for a web address written plainly; a refused link is not handed to the watch to
open there either. A deep link may also be a serialized intent (`intent:` or `android-app:`), which
is parsed back into the intent it describes instead of being opened as an address — that is the only
form that reaches an app with a package and extras attached, and it is the form Home Assistant hands
out. Because such a string can come from anywhere, the parsed intent is cut down before it is
started: URI permission grants (`FLAG_GRANT_*_URI_PERMISSION`) are cleared, so the target cannot be
handed access to data only the launcher can read; the selector is dropped, since it would replace
the target after it was checked; and an intent whose package, component or data points at `file:`,
at a web address the check above refuses, or back into the launcher itself is refused outright. The
`browser_fallback_url` an intent may carry is followed only when the target app is missing, and only
when it passes the same check; one that fails it counts as absent, for the executor and the preview
alike. Contacts, calendar entries and the drawer's web and assistant rows open fixed intents built
from the row, not from free text, and so does *About → Report a bug*: it opens GitHub's new-issue
form in the default browser, with only the device model, the Android build and the app version in
the address.

Shortcut and capability launches go through `LauncherApps`, which enforces its own rules. A shortcut
that comes from an app's own picker is never executed as the intent that app handed back: the modern
result is accepted only as a `PinItemRequest` the launcher pins and stores by package, id and
profile, and a legacy result is mapped into a URI or a component, and only when it carries no extras
and no action beyond `VIEW`/`MAIN` — anything else is refused, and so is any legacy result of a work
app and one the executor would refuse — a screen of the launcher itself or a link the checks above
refuse. Template values from an event payload are substituted into tile *text* only — the action of
a tile is never templated, so payload data cannot redirect where a tap goes.

An app, shortcut or capability action can name the work profile, picked or imported alike. It then
starts only what `LauncherApps` starts there — an app's main activity, its shortcuts and its
capabilities — which is the reach the drawer already has over work apps; links and app screens go
out as intents and never carry a profile. The work profile is found by its user type, so a clone
profile some phones show to the launcher never receives a work action, and a phone without a work
profile reports the target missing. The import preview names such an action with *(work)*.

A notification condition can pull values out of every matching notification, by rules that come
from scenario data and possibly from an imported file. A rule is not a pattern language but a short
description — an optional text the value follows, matched as whole words, one of eight fixed
kinds, a name — read by plain character scans over at most the first 2000 characters of title and
body, with no regular-expression engine anywhere on that path. Its cost is bounded by the text and
a 64-character anchor whatever the rule says, so no rule, typed or imported, can make the
evaluation backtrack or stall a thread. At most four rules run per notification, each value is
capped at 200 characters, and a rule whose name would overwrite the notification's own title or
text is not run. The sample a rule is built from in the builder is held only by the open form, and
the text a built rule looks for is never taken from the sample's title line, so a sender's name
does not end up stored in a scenario.

Two features send another app's own `PendingIntent`. The inline reply on a notification tile sends
the text only from the reply dialog's *Send* button; the notification is looked up again by the key
the listener gave it, neither an import nor an event can set that key, and the reply text is neither
stored nor logged. The media widget opens the player's session activity, described next.

The media widget is the one place where another app's data steers the launcher without a scenario in
between: the session of the player picked in its settings supplies the title, the artist, the cover
and the activity a tap opens. The widget reads no other app's session. The cover is taken as a
bitmap from the session, or read from the URI the session names. That read runs with the launcher's
identity, which can reach further than the player's — the launcher may hold contacts or calendar
access the player lacks — so a `file:` URI is never read, and a `content:` URI only when
`checkUriPermission` confirms the player's own uid could read it; `android.resource:` points at
public resources. Every cover is scaled down to at most 1024 px on its longer edge, because a
player's bitmap is bounded by nothing but the player, and one too large for a canvas would bring the
home screen down. Covers are kept in memory only while the widget is shown and never stored. The
activity a tap opens is the player's own `PendingIntent`, used only when it really is an activity:
it runs with the player's rights, the launcher adds no fill-in intent to it, and the only thing it
lends is its permission to start an activity while it is on screen. The playback buttons send
nothing but the standard transport commands to that one session.

### 4. Home Assistant transport and credentials

Addresses are parsed the way the HTTP client will parse them, with `java.net.URI` — and, for a host
name that class does not accept (an underscore, or a non-ASCII name, which is converted to its ASCII
form first), by hand as nothing but `name[:port]` — and refused wherever the two could disagree:
user info, a query, a fragment, a backslash, whitespace, an empty host or an empty or out-of-range
port each let a string read as one host to a validator and connect to another
(`http://evil.example?.local`). The address away from home is rejected unless it is `https://`. A
cleartext `http://` address is rejected in both fields unless its host is a local one — a `.local`
name, a single label starting with a letter, or a private, loopback, link-local, IPv6 unique-local
or carrier-grade-NAT address, the last of which is where a Tailscale address lives. A numeric host
counts as local only in its canonical dotted form, since the resolver reads `134744072` or
`010.010.010.010` as a public address. A public host over `http://` cannot be saved at all: being at
home says nothing about a connection that leaves the network. This is also what an address coming
from the mDNS record of a discovered instance has to pass — anything on the network can publish such
a record, so what it offers is validated exactly like typing, and the user still confirms it with
*Save*. A picker result that replaces an address already filled in is never silent: a notice under
the field names the old address until the field is saved or edited.

A cleartext local address is then used only while the device is recognised as being at home — the
Wi-Fi network is one the user listed, matched by SSID or BSSID, or the instance the user paired
through the system picker answers on the local network, matched by the `uuid` it publishes. That
answer is remembered for half a minute and only for the Wi-Fi network it came from, by the
platform's handle of that Wi-Fi network, which is new with every network the phone joins and needs
no location permission — never by the active network's, which an always-on VPN, or mobile data
beside a Wi-Fi without internet, keeps across a change of Wi-Fi. After a switch the next network is
asked afresh, an answer that arrives after the Wi-Fi changed under it counts as not at home, and so
does every answer while there is no single Wi-Fi network to tell by, as with two up at once. Off
that network the address is dropped rather than tried, and the cache of "which endpoint worked last"
cannot reinstate it. The same rule governs the live channel and *Test the connection*: a test
reports a cleartext home address as untried rather than probing it, so the test cannot leak what the
rule protects. The test also sends a stored credential — the session's refresh token as much as a
saved long-lived token — only to an address that matches, after normalization, one saved with it:
any other address is reported as untried and nothing is sent, the token refresh included. A token
just typed into the field is tested as typed, before any save, and a test with an untried address
remembers no endpoint as the one that worked. A cleartext home address with neither a listed network
nor a paired instance cannot be saved. An `https://` home address carries no such restriction, since
TLS authenticates the host.

Two kinds of credential exist. A **signed-in session** is the preferred one: the OAuth flow of Home
Assistant's own auth API, with the callback on a loopback socket so no redirect ever leaves the
device, a random `state` checked on return in constant time, and only the refresh token kept —
access tokens live 30 minutes, are held in memory and are fetched as needed. Any app on the device
may connect to a loopback port, so the callback socket treats a request without that `state` as
noise: it is dropped and the wait goes on. Each connection gets 5 seconds in total and its request
line at most 8 KB, so neither a connection that drips bytes nor one that never sends a line end can
hold the socket or exhaust memory. The matching callback alone is answered; the rest of its request
is then read off and dropped, for at most one second and 64 KB, so that closing the connection does
not reset the page the browser shows. Only three things end the wait: the matching callback, the
180-second deadline, or cancelling, which closes the connection being read as well as the socket. No
number of junk connections ends it early; each is followed by a 30 ms pause, which is what bounds
the work they cause. A **long-lived token** remains available for users who prefer it. Either is
sealed at rest with an AES-GCM key generated in the Android Keystore, with a fresh IV from the
Keystore on every seal and no plaintext fallback, is sent as a bearer header, and is never written
to a log or an export.

A session that is replaced — by signing in again or by saving a long-lived token — is revoked on the
instance after the new credential is stored, and so is the session of a connection the user removes.
If no address answers at that moment, the user is told that the session is still valid in Home
Assistant and where to remove it.

TLS is left to the platform: there is no custom `TrustManager`, no `HostnameVerifier` and no
certificate handling of the project's own, and the user certificate store is not trusted.
Certificate transparency, on by default for apps targeting Android 17, is deliberately left on. A
service call goes out on a client with the OkHttp engine's silent retry on a failed connection
switched off, so whether it may be tried again is decided in one place only — never once it may have
left the phone. Only a failure that provably precedes the request counts as never sent — a refused
connection, an unknown host, a TLS handshake that failed or a peer that never verified; a TLS error
after that, a connection reset while reading the answer included, does not, and the call is not
tried on the other address. Reads and the token requests keep the retry: repeated, none of them can
do anything twice on the instance.

The blueprint is **uploaded** over the WebSocket API with `blueprint/save`, on an explicit tap only,
with the credential the launcher already holds. The request is built in code — domain `automation`,
one of the two YAML files packaged in the APK (English or Czech, picked by the app's locale), and a
path of `cue/launcher_event_<code>.yaml`, where the code is eight hex characters of a salted SHA-256
of the app-scoped Android ID — so the one file it can ever write is that phone's own blueprint, and
overriding it replaces nothing but the phone's earlier upload. The Android ID itself never leaves
the device. Two values from the device go into the YAML: the pairing secret, as the default of its
input, used only once it passed validation and so carrying no whitespace; and the device name,
stripped of control characters and escaped inside the quoted title. Neither can add keys of its own.
Nothing is written on the device. The upload picks its address by the same rule as every other call.
Home Assistant accepts the call from an administrator only; the launcher reports the refusal and
does nothing else.

The action form only reads: `/api/states`, then `/api/services` once the states came through, over
REST and, when the app is in Czech, the service names over the WebSocket API with
`frontend/get_translations`, with the credential the launcher already holds. The condition form
reads `/api/states` the same way and, to show it live, the state of the one entity typed into it
from `/api/states/<entity_id>`, each time the typed id has settled. The lists pick their address by
the same rule as every other read; the names are asked once, of the address listed first, and the
socket closes once the answer is in or after five seconds. The names are kept in memory for up to a
day per instance, address and language, and are used for nothing but labelling a menu row. Creating
a scenario in an AI chat reads the same two lists over REST, never the names: for the description
the services only when the entities answered, for the check of a pasted answer only when it calls a
service, and both are held with the rest of its inventory only while its screen is in front, for at
most two minutes (section 11).

The home screen reads one thing more, and only while a visible tile has a Home Assistant button
without an icon of its own: Home Assistant's default icons for the domains of those buttons, asked
with `frontend/get_icons` over the WebSocket API, with the credential the launcher already holds,
of the address listed first; the socket closes once the answer is in or after five seconds. The
table holds nothing but icon names per domain, device class and state, and decides nothing but
which glyph a tile draws. It is stored outside the backups, under a SHA-256 digest of the
instance's identity rather than its addresses, and read again only for a domain it was not read for
or when a live channel's handshake with the same instance announces another Home Assistant version.
A refused request counts as an answer with no icons; a read that got no answer is not retried for
15 minutes unless a live channel authenticates in the meantime. The `device_class` and `icon`
attributes the table is matched with come with the state reads the tiles already make. Those of the
entities a tile's or a watch card's icon is drawn for, and of no other — not a condition's, not one
a text shows — are kept beside the table, outside the backups, as the entity id with those two
attributes and nothing of its state (`HaIconAttributeStore`), so a fresh process knows which glyph
an entity draws before its first read. The file carries the instance digest taken before the read
went out, so a late answer of a previous instance is dropped rather than stored under the new one;
it is dropped as soon as it is read under another instance or none, and deleted when the user
removes the connection, and an entity no scenario draws an icon for any more leaves it with the next
write. The event gate's reads, which run from the manifest receivers, store nothing. A push to the
watch reads the table and these attributes from disk only, never from the instance.

Local network access is a permission of its own since Android 17. The launcher asks for it only when
the configured address is a local one, and an instance picked in the system picker does not need it
at all — that approval covers the one service the user chose, which is less reach than the
permission grants.

A Home Assistant action can be marked to require confirmation before it is sent. The check is the
system's `BiometricPrompt` — Class 3 biometrics, with the screen lock as the fallback — so the
launcher receives a yes or a no and nothing else: no biometric data ever reaches the app, nothing
about the check is stored, and a passed prompt is not cached, so every tap asks again. *Test it now*
in the builder goes through the same prompt for a marked action. It fails closed: on a device with
neither biometrics nor a screen lock the marked action is refused with an explanation rather than
let through, and the prompt fires only on a user gesture — no automated path reaches a marked
action. What it is not is a cryptographic bind: the prompt unlocks no key, and the credential sent
to Home Assistant is the same with or without it.

### 5. Data at rest, backups and transfer

Everything lives in the app's private storage under the Android sandbox: a Room database, DataStore
files and, once a scenario was created in an AI chat, one file in the cache.
`android:allowBackup="false"` keeps it out of cloud and `adb` backup, but for an app targeting
Android 12 or newer that attribute does not stop a device-to-device transfer, so
`android:dataExtractionRules` excludes every storage domain, credential- and device-protected alike,
from both cloud backup and device transfer. Nothing — the sealed credential, the pairing secret, the
event log, stored notification text, the launch history, the home networks, the Mac bridge's
pairing, the vault's sealed key, the TV pairings — moves to another phone.

What is stored, and for how long:

| Store | Contents | Bound |
|---|---|---|
| scenarios, layout, folders, hidden apps, widget bindings | what the user configured, including Bluetooth MACs and SSIDs in conditions | until changed |
| activations | per active tile its trigger payload: for a notification trigger the title and text, the values its rules pulled out, progress, the reply key and the notification's own key (user, package, id, tag and uid), by which one dismissed while the launcher was restarted still ends the tile — unless the condition has an end event or a state condition under *any* holds the tile, either of which leaves the key out, as a dismissal does not end such a tile; for a notification that ended its last title and text, without a key; for a remembered place its coordinates and the time it was saved; for an event its fields; for a condition with an end event that event as it was when the tile appeared (an app and a text, a Bluetooth MAC or an event code); for a tile an event started, the time it last fired | until the tile expires (60 s by default or the scenario's duration), its end event arrives or it is closed, the notification is removed (without an end event or a holding state), the state holding it stops, or the scenario is deleted |
| notification listener need | one flag: whether a scenario, the badges or a running tile waiting for an ending notification need the listener bound, so a process the system restarts can decide before anything is loaded | until the need changes |
| event log | code, operation and payload of the last events | 100 rows, 10 of them rejected ones; clearable |
| pairing codes seen | code and time | only codes a scenario waits for |
| launch history | per app: last launch, launches from search | one row per app; removed with the app; clearable |
| settings | Home Assistant addresses, sealed credential, plaintext pairing secret, home networks, instance id; widget and appearance settings; whether creating scenarios in an AI chat is switched on | until changed |
| settings, Mac bridge | the switch, the clipboard choices (whether clips from the Mac are taken, and their age limit) and the package names of the apps kept off the Mac; while paired the Mac's name, address and pinned fingerprint, the companion-device association and `K_ble` sealed with an AES-GCM Keystore key; beside them, in a file of their own, the sequence state — the bound of the outgoing numbers reserved and the incoming replay window — tagged with a hash of the `K_ble` it counts for | the pairing until the bridge is turned off or unpaired, which deletes it together with the Keystore keys |
| Android Keystore | the bridge's TLS identity, an EC P-256 key generated inside it, and the AES key that seals `K_ble` | as the row above |
| settings, vault (`safe.json`, a file of its own) | the chosen file's URI, with its persisted read grant, and name, the `written_at` of the last unlock, the automatic lock and the file-manager switch; once a key is kept, the CEK sealed with the vault's Keystore key, its GCM IV, and the file's `vault_id` and `key_id` | the file and the key until another file is chosen or the vault is forgotten, which releases the grant and deletes the sealed key and the Keystore key |
| Android Keystore, vault | the AES-256 key that seals the CEK, usable only after an authentication for each use (section 13) | until the vault is forgotten or the screen lock is removed |
| vault copy (`no_backup/safe/`) | the chosen vault file as its provider served it, still encrypted; its name is removed as soon as its room is reserved, so only the open descriptor keeps it | from the unlock to the lock, the automatic lock, a failed unlock or the end of the process; a leftover of a process that died before removing the name is deleted at the next start of the process |
| Home Assistant icons (`no_backup/ha_icons.json`, `no_backup/ha_icon_attributes.json`) | the default icon names per domain, device class and state, and per entity a tile's or a watch card's icon is drawn for, and no other, its id with its `device_class` and `icon` attributes, never a state; both under the instance's digest | the table until it is read again; the attributes until another instance or none is set up, deleted when the user removes the connection; an entity no scenario draws an icon for any more goes with the next write |
| TV pairings (`tv-manage.json`, a file of its own) | per paired TV profile its address and names, the TV's last state and configuration, the edits not yet sent, the pair key and a waiting News key sealed with an AES-GCM Keystore key (section 15) | until the profile is unpaired or removed on the phone; the last one gone deletes the Keystore key |
| AI chat description, in the app's cache | the scenario format and the inventory described in section 11 | one file, overwritten by the next send |

Contacts, calendar entries, media metadata and covers, notification badge state, the reply text,
Home Assistant entity states, the entity and service lists the action form offers, the Czech service
names, the inventory read for an AI chat and the scenario text pasted back are held in memory only,
and so are the title and text of the posted notifications from apps a scenario listens to, while the
notification listener is bound; other apps' notifications are not kept, once the scenarios are
loaded shortly after the listener binds.

The Mac bridge's mirror state, icons, clipboard texts and replies, and the Mac's last reported lock
state, are held in memory only. A clip from the Mac that arrives while the phone is locked is kept,
the newest one alone, until the user unlocks the phone or the companion service's window closes, and
is dropped at the unlock if it has outgrown the user's age limit. From the unlock to the lock
(section 13) the vault's file sits, still encrypted, in private storage outside every backup, its
CEK in memory, and its plaintext only in the buffer of each read and a cache of a few decrypted
segments; the password typed to set it up is held only while it is checked.

Exports of scenarios and configuration carry no credential, address or secret, Bluetooth MAC
addresses and Wi-Fi names in them are replaced by placeholders, and so is any widget id. What they
do carry as it is — scenario names, notification filters, entity ids and service data, links,
shortcut ids, the layout and the hidden apps — is listed in the README and in `PRIVACY.md`.

### 6. Sensitive data in logs

Every log call was read for what it can print, including exception messages, which often quote the
URL, URI or intent that failed. The release build strips verbose, debug and info logging through an
R8 rule; what remains are warnings and errors, and none of them prints a token, the pairing secret,
a Home Assistant address, an entity id or service name, notification or reply text, a contact or
calendar entry, an SSID, a MAC address, a link, a shortcut id or a cover URI. Exceptions that may
quote such a value are logged by class name only. What is logged is structural: which app or
component an action targeted, and that a broadcast was rejected (at most at the rate rejected rows
are recorded, without the code it claimed). Values pulled from notifications are never logged. The
Mac bridge logs its protocol events under `CueBridge` at debug level, stripped from release, with
message types, key hashes and fingerprint prefixes only, never notification, reply or clipboard
text, a commitment or a key; its warnings name an exception's class only. Reading it requires
`READ_LOGS` or `adb`, which no ordinary app has. The TV and watch launchers' release builds strip
the same levels through the same rule; what the TV logs is in section 14, and the watch's warnings
name an exception's class only.

### 7. Permissions

Every permission in the manifest was matched to the feature that needs it, and the runtime ones to
the place they are requested. `BLUETOOTH_SCAN` is absent on purpose (the launcher only picks from
paired devices), and `QUERY_ALL_PACKAGES` is absent in favour of narrow `<queries>` declarations —
among them `ACTION_ASSIST` and `VoiceInteractionService`, which let the AI chat hand-off find the
assistant role holder (section 11). The phone launcher has no accessibility service — the TV
launcher's home switch brings one, section 14 — and no background location, no foreground service,
no exact alarm, no SMS or call-log access and no all-files access. All runtime permissions and
special access are requested just in time, and never before the launcher has shown what it reads,
what for and that it stays on the phone: as text beside the button that asks, or otherwise in a
dialog whose confirm button (*Allow* for a runtime permission, the name of the settings screen for
special access) alone leads to the system prompt or screen, next to *Not now*. That dialog is `ask`
in `rememberRequirementResolver`, while its direct `resolve` is kept for buttons with the rationale
already beside them. A denial disables only the feature that needed it. The install-time ones are
`INTERNET`, `ACCESS_NETWORK_STATE`, `EXPAND_STATUS_BAR` and `USE_BIOMETRIC` — the confirmation on a
marked Home Assistant action and the vault's per-use Keystore key — and for the Mac bridge
`REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`, `REQUEST_COMPANION_RUN_IN_BACKGROUND` and
`REQUEST_COMPANION_USE_DATA_IN_BACKGROUND`, which act only for an association the user created in
the system's own dialog; the system, not the launcher, scans for the paired Mac. The bridge's
runtime permissions are `BLUETOOTH_CONNECT` (*nearby devices*, usually granted inside that dialog)
and `ACCESS_LOCAL_NETWORK`, both requested while pairing; the TV screen requests
`ACCESS_LOCAL_NETWORK` too, and `CAMERA` only from the button that scans a TV's pairing code, whose
refusal leaves the code to be typed in. The vault needs none: it reads only the file the user picks,
through the grant the picker hands over. `RECEIVE_BOOT_COMPLETED` is declared only with
`tools:node="remove"`, so no library can make the launcher start at boot; none asks for it today.

### 8. Dangerous API classes

Searched for and not present anywhere in the app: `WebView`, `DexClassLoader` or any other dynamic
code loading, `Runtime.exec` or `ProcessBuilder`, world-readable file modes, external storage, raw
SQL (`@RawQuery`/`SimpleSQLiteQuery`/`rawQuery`/`execSQL`), `sendBroadcast`, and any `PendingIntent`
created by the app. The app has two content providers of its own: the AI chat's `FileProvider`, not
exported (section 11), and the vault's `SafeDocumentsProvider`, exported only to holders of
`MANAGE_DOCUMENTS` and enabled only while the vault is unlocked (section 13). Every
`registerReceiver` passes an explicit export flag, except the read of the sticky battery broadcast,
which needs none. Of those, only three are exported: the one in `BluetoothConditions`, for the
reason `BluetoothDisconnectReceiver` is (section 1); the Mac bridge window's adapter-state receiver,
because Bluetooth broadcasts may come from the Bluetooth module's own uid, which an unexported
receiver would shut out; and the Mac bridge's `USER_PRESENT` receiver, because SystemUI sends that
broadcast under its own uid. Their actions are all protected, so no app can fake them; the
adapter-state receiver only reads the state the broadcast names, and the unlock receiver only makes
the launcher read the keyguard state itself. Reflection is used once, on a fixed system class and
method, to open the notification shade.

### 9. Local denial of service

The event log is capped, and rejected events share one budget of six rows per minute whatever code
they claim, with the code itself cut to 64 characters, so a hostile sender can neither push the
user's real events out of the log nor grow memory, the database or the log with made-up codes. The
table tracking when each pairing code last arrived is only written for codes a scenario actually
waits for. The broadcast receiver reads a bounded amount of a bounded shape (section 1), the import
is bounded in size, count and rendering (section 2), notification value rules by construction
(section 3), the sign-in callback in time and size (section 4), a pasted scenario in characters
(section 11), a vault file in its length, its segments and its key derivation's iterations before
any of it is decrypted (section 13), and every media cover in pixels, at least one along each edge,
a cover that fails to decode or to scale costing only itself. An icon pack's drawable that fails to
load, whether it throws, is a bitmap too large for the heap or is XML nested deep enough to overflow
the stack, costs only that icon, and a shortcut picker's result whose extras cannot be read is
turned down like a result without a shortcut. The frames of the Mac bridge and of TV management are
bounded in nesting as well as in size — 64 levels for the bridge, 131 for TV management, where a
scene may nest as deep as a scenario file — so neither can overflow the stack of the thread that
reads it. The watch's Data Layer payloads carry a limit of 64 levels as well, as defence in depth
only: they are read into typed messages, none of which holds free-form JSON, and what a message does
not know is skipped without recursion, so no payload could reach the stack's depth even without it.
The notification badge state is bounded by the system's own per-app notification limit.

### 10. Release build and supply chain

The release build minifies and shrinks with R8 and is not debuggable. The signing key is not in the
repository: `keystore.properties`, gitignored like the key it points at, drives signing, and without
it the release build comes out unsigned, which is what CI and every other clone get. Derived
benchmark variants are signed with the debug key. The APK carries no dependency list encrypted for
Google; the bundle for Play does.

One key — RSA 4096, valid until 2054 — signs the APKs published on GitHub. The release on Play is
planned with the same key, enrolled in Play App Signing, so every channel delivers the one
certificate the README publishes under *Verifying a download*. A copy of the key will then sit with
Google; it lets Google sign what Play delivers, and nothing else. Whoever obtained the key from the
developer could sign an APK that installs over a genuine copy outside Play, but could not publish
to Play without the developer's account.

The history of every ref was searched for keystores, property files, private keys, tokens and
passwords; none was ever committed. The fixtures contain no real addresses or networks.

The release runtime has no analytics, crash reporting or advertising code, which the R8 mapping of a
release build confirms, and the resolved release dependencies hold no Firebase library and, of
Google Play services, only the Data Layer client for the watch — `play-services-wearable` with the
base, basement and tasks libraries it brings — which itself talks to nothing but the Play services
app on the phone; Play services carries the messages to a paired watch running the same app with the
same signing key, over Bluetooth or, when the watch is not connected to the phone over Bluetooth,
over Wi-Fi or relayed through Google's servers. What the two apps exchange — each app's version, and
what the watch is to show, as one DataItem at `/cue/content` that the watch stores only when its
protocol version matches its own, and while the watch app is open the Home Assistant states its
cards show — is described in `PRIVACY.md`. The app's network library is Ktor over OkHttp, used by
the Home Assistant code alone. The Compose UI and Material 3 libraries come from the stable Compose
BOM and run no network code. Guava arrives only through CameraX, and R8 keeps nothing of it but
`ListenableFuture`; a dependency floor in `app/build.gradle.kts` still raises it to 33.7.2, past
GHSA-xxph-c9ww-hj94, a memory exhaustion in the Java deserialization of its collections. The app
deserializes no Java object from outside data in any case (section 1).

A library's own `<provider>` or `androidx.startup` initializer would run in every process before any
app code, a boot receiver it left enabled would wake the app, and a component it exported without a
permission would open the app to every other. Two Gradle tasks per app, `verifyDebugMergedManifest`
and `verifyReleaseMergedManifest`, both wired into `check`, fail the build when the merged manifest
gains any of them outside a short allowlist in the app's build script. The allowlist of exports
names only the entries other apps must reach: in the phone launcher `MainActivity`,
`ProcessTextActivity`, `WatchOpenActivity`, `WatchLinkService`, `BluetoothDisconnectReceiver`,
`WatchBluetoothReceiver` and `HaEventReceiver`, and, present in the debug build alone, Compose's
`PreviewActivity`, which Android Studio starts to run a preview on a device. The release's task, on
which its packaging depends as well, also fails when the merged manifest is debuggable, leaves
`android:allowBackup` anything but `false`, or carries a component of the debug or benchmark builds
— the phone's bridge fixture receivers and `PreviewActivity`, the watch app's
`WidgetPreviewReceiver` and `BenchmarkSeedReceiver`. The task reads the merged manifest alone and
needs no signing key, so it runs on every clone. A dependency update cannot bring a self-starting
entry, an open export or a debug component into a release unnoticed. The watch face has no code and
declares no component, and has no such task.

A library the app gets only through another, and that an advisory names before the other has a
fixed release, is raised by a dependency floor: one line in the `dependencyFloors` block of
`app/build.gradle.kts` that becomes a constraint on the module's first fixed release.
`verifyReleaseDependencyFloors`, also wired into `check`, fails once the libraries ask for that
release themselves or stop bringing the module, so no floor outlives its reason unnoticed.

CI builds debug and release, runs Android lint with its security checks promoted to errors and no
baseline, the unit tests, detekt, `verifyDebugMergedManifest`, `verifyReleaseMergedManifest`,
`verifyReleaseDependencyFloors` and the dependency license check. Its token is read-only, every
action is pinned to a commit hash, and on `main` the resolved release dependencies of the phone, TV
and watch launchers, with the modules they share, are submitted to GitHub so that Dependabot alerts
cover the Gradle dependencies that ship; Renovate proposes updates and flags those an advisory
names. The Gradle wrapper is pinned by checksum.

### 11. AI chat hand-off and pasted scenarios

Creating scenarios in an AI chat is off by default, behind a switch in the Appearance & features
tab. The switch, the user's choice of what the description may include and the flag that keeps the
scenario list's card for a pending answer live in the settings store, which is kept out of backups,
transfers and exports; the configuration export is built field by field from `LauncherConfig`, which
has no field for any of them. Switching the feature off clears the flag. The launcher contains no
model and no AI client, and the only connection the feature opens is the one to the user's own Home
Assistant, when one is configured, to read its entity and service lists over REST (section 4): for
the description only while the user leaves that part ticked, for the check of a pasted answer
regardless of it. On the user's tap it writes a description of the scenario format and of the phone,
hands it to another app, and later reads back what the user pastes.

- **What the description holds.** The scenario format, fixed guidance and worked examples, and an
  inventory read on the user's tap while the screen is in front, never before it: the hand-off
  screen opens on the choice and reads nothing until *Open the AI chat* or *Show prompt preview*;
  the preview shows the description in a sheet of that screen, writes no file and hands it to no
  app. The labels and packages of the launchable apps, each app's verified links and at most four
  labelled exported activities, the widget providers the picker offers, and the system actions the
  phone cannot run (`tv_remote` without the Google TV app) always go: the apps define them and they
  carry no personal data. Three parts go only while ticked, all three ticked at first: the apps'
  shortcuts with the capabilities they carry, among them shortcuts to contacts and conversations
  whose labels may carry contacts' names, as the checkbox says; the names and MAC addresses of
  paired Bluetooth devices; the ids and names of the Home Assistant entities and the services the
  instance offers, only with a connection that answers. The Bluetooth part is offered only while the
  Bluetooth permission is already granted and the Home Assistant part only while a connection is
  configured, both looked up again on every start of the screen, which requests no permission; the
  stored choice for a part not offered is kept. A part unticked or not offered is never asked of the
  system — `DeviceInventory` reads no Bluetooth device and makes no request to Home Assistant for
  it, and without shortcuts `AppActionsRepository` makes no `LauncherApps` shortcut query: the
  shortcut pickers it keeps off the screens are found through the package manager alone, and the
  capabilities, which come from the shortcuts, are not read either. The description says the user
  chose not to share a part, in wording apart from that of a part that is not offered or could not
  be read, so the chat neither invents a value nor asks for one. The cached inventory is keyed by
  the parts read, so a snapshot that kept a part back never stands in for the whole phone, and an
  app's actions read without shortcuts are cached apart from a full read, so neither stands in for
  the other. Nothing is registered for it: the app list is read once, its callback and receiver
  ending with the read, the in-app actions are read at most four apps at a time and for at most ten
  seconds, and leaving the screen cancels a read under way and clears the cached inventory. A read
  is reused only within one screen and for at most two minutes — the description read again to be
  saved, a pasted answer checked again — so the check of a pasted answer reads the inventory again
  rather than share the description's read.
- **How it leaves the app.** Only on the user's tap, as an explicit `ACTION_SEND` addressed to one
  package, and only once `queryIntentActivities` confirms that package takes the `text/plain` share.
  The package is the assistant role holder, read from the `assistant` secure setting or, where that
  cannot be read, the single handler of `ACTION_ASSIST`; the Google app is replaced by the Gemini
  app, which is also the fallback for a holder that takes no share or fails to start. The apps are
  visible through `<queries>` for `ACTION_ASSIST`, the `VoiceInteractionService` interface and the
  Gemini package, not through `QUERY_ALL_PACKAGES`. The file goes as a `content:` URI with
  `FLAG_GRANT_READ_URI_PERMISSION` and a matching `ClipData`, so the read grant names that one app.
  If the file cannot be written, or no candidate takes it, nothing is sent: the user may save the
  file through the system's document picker, or copy the short message that goes with it, which
  holds no inventory.
- **The file provider.** `AiChatFileProvider`, a `FileProvider` with the authority
  `<applicationId>.aichat`, is not exported and only grants URI permissions. Its path
  configuration covers the `aichat/` directory of the app's cache, which holds the one file
  `cue-scenario-context.md`, overwritten by every send. No app can open it without a grant, and the
  only grant the launcher issues is the one-off read that goes with a send. It always reports
  `text/plain`.
- **Pasted text is untrusted input.** The clipboard is read only when the user taps *Paste from
  clipboard*, and the field takes at most 32,768 characters, saying so when it cuts a longer text.
  The first `json` code block is cut out or, without one, the first whole `{…}` object that parses —
  a brace left open before a key marks an object cut short, whose fragments are not taken — and
  passes exactly the import gate of section 2, and it must hold exactly one scenario: a set of
  several is refused and stays with the file import and its preview. Then a grounding check holds it
  to the whole phone, what the description kept back included: the packages a tile opens, or a
  notification, notification-ended or media condition watches, must be launchable apps; a MAC must
  be a paired device; an entity must be one the instance lists; a Home Assistant service must be one
  the instance offers whose target filter, applied as Home Assistant's own action editor applies it,
  takes the entity — a script's own service takes any entity, any other service without a target
  takes none, and without the services list the entity's domain decides; a shortcut, capability or
  activity must be one its app offers; an app widget's provider must be one the picker offers. A
  list that could not be read is not held against the candidate, and neither is a placeholder,
  except in a package a tile opens. A scenario with a placeholder or a widget id arrives disabled,
  the widget unbound, exactly as an import does.
- **Disclosure before anything is saved.** A candidate that passes shows a summary, notes in fixed
  strings, and the import preview's own disclosure lines: every action in full, a Home Assistant
  call with its service, target and ids and marked when it runs without confirmation, a link parsed
  by the executor's code, and the notification rules with the app they read. It opens on the
  builder's summary step and is saved only when the user saves it there; what it runs then goes
  through the checks of section 3. A candidate that fails gets its problems in fixed strings that
  name the offending identifier, and the correction text for the chat is put on the clipboard only
  when the user taps *Copy fix for the chat*. None of this writes a log line.

### 12. Mac bridge

The bridge connects the phone to the user's own Mac, which runs Cue: Relay & Reply, a menu-bar app
from a separate repository; `docs/bridge-protocol.md` is the normative description of everything
below, and both sides test against the vectors in `fixtures/bridge/`, of which the Bridge repository
keeps a copy that its tests hold byte for byte to this one.

- **Off switch.** The bridge is off by default. `BridgeCompanionService` and `ProcessTextActivity`
  are declared `android:enabled="false"` and switched on by `BridgeComponentGate` only while the
  stored state says on and paired, which also repairs whatever a process death left behind. A
  disabled service is never bound, so with the bridge off no part of it runs, and the scenario
  condition reads only the stored switch, without constructing the presence. Turning the bridge off
  or unpairing deletes the pairing, the sealed key, the TLS identity and the sequence state, and
  removes the companion-device association. The wipe runs in the application's scope and cannot be
  cancelled, so leaving the screen does not cut it short; each step runs even if one before it
  fails, and a new search, pairing or switching the bridge back on waits until it is done, so
  nothing of the old pairing is picked up by the next one.
- **Background execution.** The system binds `BridgeCompanionService` while the paired Mac's
  Bluetooth advertisement is in range; the launcher never scans and holds no wake lock and no
  foreground service. Everything the bridge does without the home screen — the GATT link and the
  L2CAP route read over it, the presence debounce, the short content sessions on either carrier, a
  clip from the Mac held for the unlock and the `USER_PRESENT` receiver registered only while one is
  held, and the receiver of the Bluetooth adapter's state that drops and restarts the GATT link with
  the radio — lives in the service's window and ends with it, and while the debounced presence says
  absent nothing but that adapter-state receiver remains even if the system keeps the service bound.
  The notification listener is held for the bridge only during that window.
- **Presence.** The bridge screen's *In range* and the *Mac nearby* condition rest on the system's
  companion-device presence, which follows the Mac's Bluetooth advertisement: it is not
  authenticated, and a device that advertises the bridge's service under the Mac's address is in
  range as far as they are concerned. *In range, connected over Bluetooth* is authenticated: the
  phone counts its GATT connection as one to the Mac only once a frame from the Mac has opened under
  `K_ble` over it, and only until that connection ends, and only that state makes it ignore the
  system's reports of the Mac leaving. A bare connection to the Mac's address counts as the
  advertisement does, so a device answering under that address cannot hold the Mac present past the
  60-second debounce. The phone writes a `ping` after every subscription and at every session start,
  and the Mac answers its confirmation at once, with a summon or a `ping` of its own.
- **Pairing.** The Mac's user starts pairing mode for 120 seconds, during which the Mac accepts any
  client certificate and adds `pair=1` to its Bonjour record. The phone browses for that flag for at
  most 10 seconds, releasing the browse and every resolve when it ends, and connects over TLS
  accepting any server certificate, whose fingerprint it records: nothing found on the network is
  trusted. The phone sends a SHA-256 commitment to a fresh ephemeral X25519 key; only then does the
  Mac create its own fresh key and send it, and only then does the phone reveal its key, which the
  Mac checks against the commitment in constant time. Both sides derive, with HKDF-SHA256 over a
  transcript of both observed fingerprints and both ephemeral keys, the six-digit code, the frame
  key `K_ble` and a confirmation key. The phone shows the code and the Mac's user types it in, and
  the Mac compares it in constant time; a wrong entry may be retried until the 120-second
  confirmation timer runs out. Because neither side can pick its key after seeing the other's, a
  party in between makes the two codes agree with a chance of one in 10⁶ per ceremony, and each
  ceremony ends pairing mode until the user starts it again; a second `pair-request` meanwhile is
  answered `busy`. Each side's `pair-confirm` carries an HMAC proof under the confirmation key,
  checked in constant time: the phone sends its own right after the reveal, the Mac its own once it
  has accepted the typed code. Each side checks the other side's proof, so neither commits to a peer
  that derived another secret: the phone completes on the Mac's proof, the Mac once it also holds
  the accepted code. An all-zero shared secret, a malformed key or commitment, a reveal that does
  not match, a message out of order or a timeout aborts it, and either way the ephemeral private
  keys are released and the secrets derived from them are zeroed.
- **Sessions over the network.** TLS 1.3 only, mutually authenticated, without SNI, session
  resumption or 0-RTT, so both certificates are checked on every connection. Each side accepts
  exactly the peer's leaf certificate it pinned at pairing, compared by SHA-256 over its DER
  encoding; chains, expiry and host names play no part. The phone's key is an EC P-256 key generated
  inside the Android Keystore. No identity travels before the handshake completes, and the Bonjour
  record carries only the protocol version and, in pairing mode, the pairing flag. When the saved
  address stops answering, the phone resolves the Mac's Bonjour name and keeps the address it gets
  only after the pinned handshake succeeded there, so a spoofed record costs one failed attempt and
  never redirects the pairing. The Mac keeps at most eight network connections in their handshake
  and at most three from one address; a new one is never refused but closes the oldest, first among
  its own address's, so one device on the network cannot hold the slots, and a flood from many
  addresses only delays the phone's connection. The phone holds every frame it reads, a pairing
  connection's included, to a body of at most 1 MiB nested at most 64 levels deep; a frame past
  either is malformed and closes the connection.
- **Sessions over Bluetooth.** Where TCP does not reach the Mac, the phone opens the LE credit-based
  L2CAP channel whose PSM the paired Mac publishes in a GATT characteristic, as the central, without
  bonding and without link-layer security. Each side sends a fresh X25519 public key, and
  HKDF-SHA256 derives one record key per direction from the shared secret, salted with `K_ble` and
  both public keys. Possession of `K_ble` is the authentication — a party in between can swap the
  public keys but can neither seal nor open a record — and the ephemeral keys give forward secrecy:
  once the record keys exist, the private key is released and the shared secret and the material
  derived from it are zeroed. Records are ChaCha20-Poly1305 with a per-direction counter as the
  nonce, under keys new to every connection; a length out of range, a record that does not open and
  a stream that ends inside one close the channel. An all-zero shared secret aborts the handshake,
  and a peer silent for 15 seconds in it is dropped. A device in radio range can hold the Mac's two
  slots for channels still in their handshake, each until its 15-second timeouts run out: a denial
  of service only, bounded by that cap, which the network's connections do not share, and nothing on
  those channels is readable. The session on top is the same as over TLS, and pairing never runs
  here. Neither the PSM nor the carrier that last worked is stored; the channel is opened only
  inside the scopes that hold a session — a visit, the home screen's session, one *Send to Mac* —
  and closed with them.
- **Bluetooth frames.** Signals are sealed with ChaCha20-Poly1305 under `K_ble`, with the frame type
  as associated data and a nonce made of the direction and the sequence number, so a frame can never
  be accepted by its own sender. A sender takes its sequence numbers from blocks of 64 whose bound
  is persisted before the first of them leaves, so a crash skips numbers but never uses one twice
  under a key. The receiver keeps a 64-entry sliding window — the highest number accepted and which
  of the 63 below it were — persisted with every accepted frame, so frames the two carriers deliver
  out of order are both taken while each number is accepted at most once, and anything further back
  is dropped. `BridgeReplayGuard` is the single place that checks and records it, for GATT and the
  session alike on either carrier, so a frame is accepted at most once however it arrives. The
  sequence state lives in a file of its own, so a frame never rewrites the settings the launcher
  collects, and it is tagged with a hash of the `K_ble` it counts for: a key whose state is missing,
  unreadable or another key's — a commit cut short, a corrupted file — opens no pairing, so nothing
  is sealed or accepted under it until the next pairing, and its counters never start from zero
  again. The GATT characteristics require no link-layer security, which they do not need: a foreign
  central can connect and subscribe, but its writes fail the AEAD, and the Mac counts a subscriber
  as the phone only once a frame that subscriber wrote itself has been accepted — on `doorbell`, or
  as a record on an L2CAP channel it opened — never because of a session or another central's frame.
  An unconfirmed subscriber is notified nothing but the sealed `sync-request` that summons the
  phone, and only while no session is up and no subscriber is confirmed; closings, replies, clips,
  the clip announcement and the Mac's lock state go to confirmed subscribers alone. A subscriber
  whose MTU is below 185 is left out of every audience, so a central with the smallest MTU cannot
  hold back the frames the phone receives.
- **What crosses.** To the Mac: the notifications the mirror filter lets through (no ongoing, group
  summary, promoted, media, non-clearable, low-importance or own notifications, none of an app the
  user keeps off the Mac, and none the lock screen does not show — secret by the app's or the user's
  choice for its channel) with app label, icon, title, text, time, revision and whether the phone
  was in Do Not Disturb when it sent it; their removal; the answer to each reply; text the user
  sends with *Send to Mac*; a `lock` when the user taps *Lock the Mac*; and, in every session's
  `hello`, whether the user takes clips from the Mac. A notification whose content the lock screen
  redacts — the user's choice for its channel says private, or the app's does while the lock screen
  hides sensitive content — crosses as the lock screen shows it: its public version, or the app's
  name over a generic "content hidden". The phone's clipboard is never read by the bridge. From the
  Mac: closings of mirrored notifications, which cancel exactly the matching notification and only
  the post the user closed — one meant for a post the phone has replaced since is ignored; replies,
  which fill that notification's own `RemoteInput` and send its action without any
  background-activity-launch allowance; clipboard text; and whether the Mac's screen is locked.
  Every closing and reply, a `reply-text` naming its full key included, is resolved through the
  ledger of what the mirror actually sent — the session's, or, without a session, the companion
  window's, which holds what the filter lets through — so the Mac reaches no notification it was not
  shown, and one never mirrored is answered exactly like one that is gone, which keeps the rest of
  the shade from being probed. The Mac sends a clip only while the phone's last `hello` took clips
  and its own user's **Send Clipboard to Phone** is on — until a pairing's first session it sends
  none, and with either switch off it does not read its pasteboard at all — and never one marked
  concealed, transient or auto-generated, which it skips without reading the text. The phone applies
  a clip with the sensitive flag when the clip carries it, only while the user takes clips from the
  Mac, only once the keyguard is down — one arriving behind it waits for the unlock — and only while
  its age, as the Mac reports it plus the time it waited on the phone, is within the user's limit of
  1 to 60 minutes. The Mac reports the age of a clip that waited for a way to the phone on both
  paths, in the Bluetooth frame as in the session message, so a copy that sat on the Mac does not
  land as fresh. Clipboard text is capped at 100 KB in both directions.
- **Remote lock.** Locking its screen is the one thing the phone can make the Mac do, and there is
  deliberately no way to unlock it from the phone. The phone sends a `lock` only when the user runs
  *Lock the Mac*, with a tap, a swipe or wherever else they put it; a scenario, imported or not,
  never runs it by itself, and a button whose only action it is greys out unless the Mac is present
  and reports its screen unlocked. The `lock` goes over GATT, the session or a short-lived
  connection of its own, and the Mac answers with its lock state. The phone applies a `lock-state`
  only once it has opened under `K_ble` with a sequence number above that of the last one applied
  under the same key, only while the bridge is on, the Mac it names is the paired one and that Mac
  is present; it forgets the state when the presence ends and when the pairing is wiped, and until
  one arrives the state is unknown and neither *Mac locked* nor *Mac not locked* holds. How the Mac
  locks, and its own **Lock When Phone Leaves**, which locks it once the phone's confirmed Bluetooth
  link has been gone for the chosen delay, are described in the Bridge repository's
  [`docs/security.md`](https://github.com/jaroslav-sazma/cue-bridge/blob/main/docs/security.md).
- **Permissions.** As in section 7: three install-time companion-device permissions and the runtime
  `BLUETOOTH_CONNECT` and `ACCESS_LOCAL_NETWORK`, requested while pairing; a denial stops only the
  part of the bridge that needs it, and the screen says which. Without `ACCESS_LOCAL_NETWORK` a
  paired phone's sessions run over the L2CAP channel alone.

### 13. Vault

The vault is one encrypted file that the Mac app Cue: Vault & View (for Google Drive) writes on the
Mac and the phone only reads; `docs/vault-format.md` is its normative description, and
`engine/safe/` is tested against the vectors in `fixtures/vault/`, which that app's repository,
cue-vault, keeps a byte-identical copy of.

- **Off until set up.** Nothing of the vault runs until the user picks a file. Its settings are a
  DataStore file of their own, `safe.json`, read only once the vault's screen or one of its actions
  touches it; the Keystore is not touched; `SafeDocumentsProvider` is declared
  `android:enabled="false"`; and the expiry check at the start of `ForegroundSession.run()` and the
  timer beside it read only the session in memory, which then does not exist; the start of the
  process only looks for a leftover copy (see *The copy and the plaintext*), which then does not
  exist either. The vault's settings screen, its three actions in the action sheet and its condition
  in the builder are the only things a user sees of it.
- **The file.** It is picked with `ACTION_OPEN_DOCUMENT` and kept with a persisted read grant alone,
  which is released when another file is chosen or the vault is forgotten. It is opened read-only
  through the provider of the app that holds it — the Google Drive app — and read as one stream: the
  header first, the rest, once the key is obtained, straight into the session's private copy; the
  launcher has no network path to it of its own. A grant that is gone reads as *choose the file
  again*, a file that cannot be read as an error to retry; neither is a crash or a dead end.
  Whatever else that provider throws across the binder while the file is opened, measured or read —
  `IllegalArgumentException`, `IllegalStateException`, `NullPointerException` and the like — is
  turned into the same error to retry. A lock stops an unlock under way at its next 256 KiB of the
  copy or its next segment, which frees the copy. Forgetting the vault, or choosing another file,
  locks first and then waits for that unlock to end, so it never opens a session and never stores
  anything after the vault was forgotten; forgetting also resets the vault's settings.
- **Reading untrusted bytes.** The file comes from a cloud account and is read as hostile input by
  `engine/safe/`, against `docs/vault-format.md`. The header's magic, version and key derivation's
  iteration count (100 000 to 10 000 000) are checked before any key is tried. So are the file's
  length and segment layout — at most the 2^32 segments the nonce's index can count — when the
  provider's descriptor states the file's size, so the format's order of checks holds. A pipe, which
  Google Drive hands out while it streams a file it has not cached, has no size: its layout is
  checked as soon as the copy is complete, before any of the payload is decrypted, so a file that is
  cut short and opened with a wrong password or a stale key asks for the password rather than
  reporting the damage, as the format allows a reader that learns the length late. Either way the
  layout is checked again against the length of the copy. The size the provider's own query reports
  only sets how much room the copy reserves, never what the layout is checked against. The phone
  sets no size limit of its own; the copy needs as much free storage as the file is large, and a
  lack of it is reported as such. It does limit the index to 100 000 files and directories, implied
  ones included, since each of them stays on the heap — some 250 to 700 bytes — while the vault is
  unlocked: the pass ends as soon as the archive has more, and the user is told the vault holds more
  than the phone can open, which is no category of the format. Each 64 KiB segment is AES-256-GCM
  under the CEK with the whole header as additional data and a nonce carrying its index and a
  last-segment flag, so a changed header byte, a reordered, forged or missing segment, and a
  truncated file all fail. The unlock decrypts and verifies every segment in order and feeds it to a
  streaming ustar indexer that enforces the format's profile and keeps only each entry's path, type,
  modification time, offset and size; a damaged segment ends that pass as corrupt at once, a breach
  of the profile is reported only once every segment verified. A session opens only after that pass;
  anything that fails closes and frees the copy first, and the user is told the file is damaged,
  with no partial content shown.
- **Keys.** The master password derives the KEK by PBKDF2-HMAC-SHA256, and the KEK unwraps the CEK,
  whose wrap authenticates the KDF parameters and both ids. The phone keeps neither the password nor
  the KEK. It keeps the CEK sealed under an AES-256-GCM key in the Android Keystore, generated in
  StrongBox where the device has it and in the TEE otherwise, with
  `setUserAuthenticationRequired(true)`,
  `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG or AUTH_DEVICE_CREDENTIAL)` — every seal
  and every open needs its own authentication, which authorizes exactly one cipher through
  `BiometricPrompt`'s `CryptoObject` — and `setInvalidatedByBiometricEnrollment(false)`, since the
  screen lock opens the key as well and an invalidation on a new fingerprint would protect nothing;
  removing the screen lock invalidates it. Beside the sealed CEK lie its IV and the file's
  `vault_id` and `key_id`, compared with the file's header before the prompt, so a key of another
  vault or of a changed password is never tried. A key that is lost, invalidated or does not decode
  falls back to the password, never to an error, and without a screen lock no key is kept at all.
  The prompt that seals the key comes once the password proved right, but what it sealed replaces
  the kept key only after the file opened as a session — every segment verified, the archive passed
  and no lock came in the meantime — so a damaged or forged file, or an unlock a lock overtook,
  leaves the key kept before as it was. The launcher overwrites the byte arrays it owns: the
  password's bytes and the KEK as soon as the CEK is unwrapped, and its own copy of the CEK as soon
  as the session's cipher holds it. The CEK has to stay in memory while the vault is unlocked, since
  every read decrypts again: it lives in the session's platform key and cipher objects, which the
  lock drops but nothing can wipe, like every copy the platform's key, MAC and cipher objects make
  inside — a limit of the JVM. The password field is not saved into the activity's state, its text
  and undo history are cleared when it is submitted or closed, and the password goes on as a
  character array that is overwritten after the attempt; its Unicode normalization makes a `String`,
  which cannot be wiped either.
- **The copy and the plaintext.** The copy lies in `noBackupFilesDir/safe/`, which no backup
  includes and the system never clears. When the provider states the file's size, that much room is
  reserved first through `StorageManager.allocateBytes`, which may free other apps' caches, so a
  vault that does not fit fails at once as *not enough storage space* rather than after a long
  download; a failing write to the copy reads the same. The copy's name is removed as soon as the
  room is reserved: only the open descriptor keeps it, so the session reads one consistent snapshot
  even if Google Drive replaces the file meanwhile, and the lock, the automatic lock, a failed or
  cancelled unlock and the end of the process all free it with the descriptor. A process that died
  between creating the file and removing its name leaves a leftover, which the next start of the
  process deletes in `Application.onCreate`. The plaintext reaches no storage, cache or log: the
  provider's reading thread decrypts the segments a read touches, verifying each again, into the
  read's own buffer and an LRU cache of at most 16 decrypted 64 KiB segments, wiped as they leave it
  and at the lock. A segment that no longer verifies during a read means the private copy changed
  under the session: that read fails with `EIO`, a warning that names nothing of the vault goes to
  the log, and the lock is posted to the main thread, as an expired session's is, so the reading
  thread never waits on the package manager. The content is closed on the reading thread, after
  every read queued before it, so no read meets a closed copy halfway, and every later read fails
  with `EIO`. That thread starts at the unlock and ends at the lock, unless another app still holds
  a descriptor from the vault: then it stays, idle, until the last such descriptor is closed, so
  those reads get the launcher's own error rather than whatever the system answers for a thread that
  is gone.
- **Provider.** `SafeDocumentsProvider` is exported, as a documents provider has to be, and guarded
  by `MANAGE_DOCUMENTS`, which only the system's document UI holds; another app reaches a file only
  through the per-document read grant a picker hands it. Its root carries `FLAG_LOCAL_ONLY` alone
  and its documents no flags: no create, write, delete, rename, thumbnail, recents or search, and no
  tree access, so no app can hold the whole vault on one grant. `openDocument` refuses every mode
  but `"r"` and serves through `StorageManager.openProxyFileDescriptor` in `MODE_READ_ONLY`,
  decrypting from the private copy as it is read; a read at or past the end of a file, however far,
  returns its end without touching the copy, and a negative offset is refused. A document id is a
  token, a `/` and the number the session's index gives the document — the root 0, the rest in the
  archive's order — and never its path, because the system's picker keeps the ids of what was opened
  with its recents; the token is 128 bits from `SecureRandom`, drawn at every unlock, kept only in
  the session in memory and never derived from the vault. An id that carries another token, or a
  number that is not in the index or not in its plain decimal form, is not found, so a grant another
  app took, persisted or not, and a URI it stored name nothing once the vault locked, while within
  one unlock the roots, the children, `isChildDocument` and `findDocumentPath` resolve as usual. A
  document's display name is the file's own name, as a picker has to show something to pick, and
  that name can stay in the picker's recents after the lock (see Residual risks). The lock also
  revokes every app's grant below the authority, persisted ones included, with
  `Context.revokeUriPermission`, which the provider's own app may do and the system honours only
  while the component resolves, so it comes before the component is disabled. Before either, the
  lock hands the closing of the content — the wipe of its cached segments and the closing of the
  copy — to the reading thread. The calls to the package manager that enable and disable the
  component run one at a time, each setting the state the session has when its turn comes, so an
  unlock and a lock that race leave the component as the session is. The component is enabled only
  from the unlock to the lock, with a change notified on its roots and its authority so the document
  UI drops what it showed; a process that starts with it still enabled, left behind by one that died
  unlocked, revokes the grants and disables it in `onCreate`, before the application exists, and
  serves nothing. Disabling the component makes the system kill every process that still holds a
  descriptor from it (`removeDyingProviderLocked`, `REASON_DEPENDENCY_DIED`), so an app still
  showing a vault file may be closed at the lock and lose what it had unsaved; the vault's files are
  read-only, so the vault itself loses nothing. That is accepted for a provider no app can reach
  past the lock, and the README says so.
- **Automatic lock on one foreground timer.** The session keeps the elapsed-realtime moment of its
  unlock, and the limit of 1 to 60 minutes, 15 by default, counts from it; a changed limit applies
  to the open session at once. While `ForegroundSession.run()` runs — the home screen or the
  launcher's settings started, both in the one activity — one coroutine waits for the open session's
  limit and locks it then — reading the elapsed clock again after each wait and waiting on while the
  limit is not reached, as a wait can end a millisecond short of it — armed anew whenever the
  session changes and cancelled with `run()`; the settings screen collects the state with the
  lifecycle, so it shows the lock as it happens. Beyond that the limit is checked at every start of
  `run()`, on every provider call, where an expired session is locked on the spot and the call finds
  nothing, and before every read of a descriptor the provider handed out: the reading thread
  compares the elapsed clock with the current limit of the session that opened the descriptor and
  fails the read with `EIO` once that session is past it or gone, posting the lock to the main
  thread so that it never waits on the package manager itself. The `vault_unlocked` condition reads
  an expired session as locked, and while something collects it — the home screen, or an event's
  reading kept for five seconds — it waits for the limit and turns false there by itself, a wait
  that ends with the collection. Outside `run()` no alarm, job, wake lock or thread waits to lock
  the vault at its limit, so a vault nobody uses away from the home screen stays unlocked past it
  until the next use.
- **Actions.** `vault_toggle`, `vault_unlock` and `vault_lock` run only when the user taps, swipes
  or otherwise starts the item that carries them; a scenario never runs them by itself, its
  `vault_unlocked` condition only reads whether a session is open and within its limit, and an
  imported scenario brings nothing of the vault with it. An unlock always passes the Keystore prompt
  or the password, and the one thing a tap opens outside the launcher is the vault's own root in the
  file manager (`ACTION_VIEW` on the root URI), addressed to the one handler that holds
  `MANAGE_DOCUMENTS` — the system's document UI, seen through `<queries>` for that intent — and left
  to the system's choice only where none does. The launcher's own launch intent opens the same root
  while the vault is unlocked, when its referrer is Files by Google, which lists the root under
  Other storage but hands a tap on it to the providing app; any app can claim that referrer, and all
  it gets is the vault shown in the system's Files on the phone's screen, with no grant. A tap that
  cannot finish — no vault set up, the password needed, the file to be chosen again, a file that
  failed to open — opens the vault's settings screen in the launcher, which is where the password is
  typed.

### 14. TV launcher

The TV launcher is the `:tv` module: a separate APK under the same application id, for Google TV and
Android TV from Android 14, sharing `:designsystem`, and the scenario model, format and engine of
`:engine`, with the phone. It has no Home Assistant, Mac bridge or vault. Its source, its merged
manifest and its resolved release dependencies were read, and its background behaviour was checked
on a TV emulator with `scripts/background-audit.sh --tv`, with a key and without one, and with each
background switch off and on. The module carries the phone's build checks: lint with the same
security checks promoted to errors and no baseline, the dependency license check against the same
allowlist, and its own `verifyDebugMergedManifest` and `verifyReleaseMergedManifest`, which fail on
a provider or startup initializer outside the allowlist, a boot receiver not declared disabled, or a
component exported without a permission other than `HomeActivity`, and the release's on a debuggable
or backed-up release; `TvManifestTest` holds the source manifest's removals and the declarations of
the listener, the home service, the helper's provider and its boot receiver.

| Surface | What a foreign app can do | Control |
|---|---|---|
| `HomeActivity` `HOME` / `MAIN` / `LEANBACK_LAUNCHER` filters | start the launcher | only the action, the `HOME` category and the home service's extras — the booleans `cue.rescue` and `cue.in_cue` and the press's time `cue.pressed_at` — are read: any `MAIN` counts as a press of Home, which brings the screen back to its start or, twice within 450 ms, starts the last title or app again, unless `cue.rescue` marks the service's rescue, which only brings the screen back; `cue.pressed_at` is the time a press counts at for those 450 ms, never later than its arrival, so a sender can make two of its starts a double press, as two quick starts are anyway, or keep one from pairing; a `HOME` intent that reaches the screen stopped while the TV was on also starts every row at its first item, unless `cue.in_cue` says the launcher was in front, which a sender can only use to keep the rows where they were; a `HOME` intent also closes the launcher's other tasks; background-start limits apply to the sender |
| `HelperProvider` (exported provider, `<applicationId>.helper`) | nothing | declared behind `android.permission.DUMP`, which keeps out apps that do not ask for it; since `pm grant` can give that development permission to any app that declares it, `call` itself refuses every caller but the shell's uid, and `query`, `insert`, `update` and `delete` do nothing. It takes the helper's hello and its YouTube records, see below |
| `CueHomeService` (exported accessibility service) | nothing | guarded by `BIND_ACCESSIBILITY_SERVICE`, which only the system holds; bound only while the user has it enabled in the TV's accessibility settings, see below |
| `HelperBootReceiver` | nothing | not exported; declared disabled, and enabled by the main profile only while YouTube resume detection is on there |
| `TvNotificationListener` (exported service) | nothing | guarded by `BIND_NOTIFICATION_LISTENER_SERVICE`, which only the system holds; the system's own binding of it is turned off, see below |
| `SystemJobService` (exported, from `androidx.work`) | nothing | guarded by `BIND_JOB_SERVICE`, which only the system holds; it runs the News job and nothing else |
| `DiagnosticsReceiver` (exported, from `androidx.work`), `ProfileInstallReceiver` (exported, from `androidx.profileinstaller`) | nothing | guarded by `android.permission.DUMP`, which only the shell and the system hold |
| `RescheduleReceiver` (from `androidx.work`) | nothing | not exported; declared disabled, and enabled by WorkManager only while the News job exists, to schedule it again after a boot |
| `ForceStopRunnable$BroadcastReceiver`, `SystemForegroundService`, `MultiInstanceInvalidationService`, `InitializationProvider` | nothing | not exported |

- **Nothing in the background but the News job and the two switches.** The minute receivers of the
  clock and of the scenes, the package receiver behind the app list, the Watch Next content observer
  and, while the Inputs row is turned on, the TV input callback are flows the screen collects
  through `collectAsStateWithLifecycle`, so they exist only from `onStart` to `onStop`; reduced
  motion is read once at each start, without an observer. The input callback has one exception the
  platform imposes: the first `TvInputManager` a process fetches registers a callback of its own
  with the system, which no API removes, so from the row's first real read until the process ends
  the system tells the process of input changes and the manager notes them, with nothing of the
  launcher's attached; the row is off by default, and the manager is not fetched before it is on and
  the screen started. The notification listener is bound through `ShadeLink` only while the screen
  is started (see *Notifications*). WorkManager's startup initializer is removed, so it starts only
  when there is a job to schedule, run or drop. The News job is a daily periodic one under a network
  constraint, first run a day after it is enqueued, plus a one-time refresh when a key is saved,
  when another catalogue country is chosen, or when the screen finds a cache that was never filled
  for the country that applies, at most once an hour. It exists only while a key is stored that the
  API has not turned down: removing the key cancels it, the screen cancels it when it sees a
  turned-down or unreadable key, and a run that finds no usable key cancels it itself — the case of
  a key that went without the screen seeing it. WorkManager enables its boot receiver only while
  unfinished work exists. On the emulator, `background-audit.sh --tv` passes with a key — one
  registered job and the boot receiver enabled — and without one — no job, the boot receiver
  disabled; both runs find no observer, receiver, binding or alarm after the screen is left, the
  listener released, and a few CPU ticks a minute. A run with a key and the Inputs row turned on,
  over the debug build's fake inputs, passes the same way: one job, nothing left behind, 12 CPU
  ticks in the minute away. The phone listener closes with the screen as well, see *Manage from
  phone*. The two background switches, both off by default and turned on only past a page that says
  what they do, each add an exception, described below, and nothing while off: with both off the
  script finds no helper process, the helper's boot receiver disabled, the home service unbound and
  no socket left on adbd's port, and with the home switch on, under `--switches-on`, it finds the
  service bound, its one screen-off receiver, the process in the bound-service state, nothing else,
  and 3 CPU ticks in the minute away; with YouTube resume detection on, the helper running under the
  shell's uid, its boot receiver enabled, nothing else in the launcher's process and 2 ticks. A
  phone's management never carries either switch.
- **Scenes.** A scene is a scenario document kept per profile in `files/scenes/`, out of every other
  app's reach; nothing in the release writes there but the launcher's own store, a paired phone's
  scenes included, and every document is read through the import gate of section 2 — the 4 MB cap,
  the nesting limit, the length caps and the validator — so a file that is not exactly one valid
  scene is skipped. A scene changes only the look: which of the installed apps the dock shows, which
  rows Home shows, the News genre and the accent. It carries no action, and an app it puts in the
  dock starts only on the user's OK, as any dock app does. Which scene is in force is worked out
  only while the screen is started, on the minute ticks of a receiver registered meanwhile; a scene
  switched on by hand stores its end as a moment that the next start reads, so scenes set no alarm
  and leave nothing behind when the screen is left, and `background-audit.sh --tv` passes with one
  switched on for an hour.
- **Manage from phone.** The one thing in the TV launcher that listens: a plain TCP listener of
  [the TV configuration protocol](tv-config-protocol.md), run by `ManageServer` from the screen's
  `onStart` to its `onStop` (`ManageEffect`), and only while a phone is paired with the profile or
  the code page is open. It binds every interface on the port it had last, admits four connections
  at a time, holds each to one deadline of 20 seconds from its accept — until a session's `hello` is
  answered, and a pairing connection for its whole life — that no trickle of bytes extends, as every
  read waits only for what is left of it and never more than 15 seconds, gives a session 60 seconds
  between requests, and its stop closes the listener, every connection and the DNS-SD advertisement,
  and wipes the pair keys it opened; keys whose opening a stop, a pairing or a removal overtook
  serve the one handshake that asked for them and are never kept. A connection is authenticated by
  the bridge's L2CAP construction: an ephemeral X25519 exchange whose record keys mix a key the two
  sides already share into the HKDF salt, then ChaCha20-Poly1305 records under per-direction
  counters. That key is the code's pairing secret — 32 random bytes, drawn when the code page opens
  and again after each pairing, gone when the page closes or the screen stops, good for one pairing,
  and not used up by a profile that already has 8 phones and turns the phone away — or a phone's
  pair key, derived from the pairing's own exchange and sealed with AES-256-GCM under the Keystore
  alias `cue.tv.manage.pairs`. The TV tries its at most 8 pair keys and the secret on the phone's
  first record and closes a connection whose record opens under none without a word, the copies of
  the keys it tried wiped once the handshake is done and the secret once the pairing is. A
  connection is tagged with its phone as soon as that record names it, and only then checks that the
  phone is still paired, so removing a phone ends its access at once, a connection still in its
  handshake included; nothing identifies the TV's profile or a phone before that record, and the
  advertisement carries only the TV's device name and the protocol version. A frame is capped at
  4 MiB and at 131 levels of nesting, room for a scene nested as deep as a scenario file may be, and
  an answer repeats a request's `id` only when it is a string, a number or a boolean. A paired phone
  reads the configuration — scenes, base dock, accent, the Inputs row, the News genre and country,
  and whether a key is set, never the key — and writes it whole, with a version the TV checks in the
  same transaction. A written scene passes the import gate of section 2 like a file, the dock takes
  package names of the right shape only, the accent one of the palette's, the genre and the country
  their shapes, and a phone's name is shown only as text, stripped of control characters and cut at
  40 characters. A new News key arrives in plain text inside the channel, at most 200 characters of
  printable ASCII without spaces, as a header can carry it, and is sealed on arrival, as one typed
  in; the refresh marking a key turned down is no edit and leaves the version as it is. The code
  carries an IPv4 address of a private or link-local range only, the ranges the phone accepts; a TV
  with none shows no code. In a child's profile the code page asks for a parent PIN first, unless a
  parent turned that off on the page. A child's profile is one whose user restrictions forbid
  changing accounts (`DISALLOW_MODIFY_ACCOUNTS`, read in `ProfileKind`), as a supervised Google TV
  kids profile's do, since an app cannot ask for a profile's type; a child's profile the TV does not
  restrict that way shows the code without a PIN. The PIN is kept as an HMAC-SHA256 over a random
  salt under the Keystore alias `cue.tv.manage.pin`, so the file alone cannot be tried, and five
  wrong tries lock it for 30 seconds, twice as long with every further one up to 15 minutes, a count
  the store keeps across restarts. The lock runs on the time since boot, never the wall clock, so
  setting the TV's date forward or back does not move it, and a lock set before a reboot, which
  starts that time over, lasts its full length again after it at the least: a reboot can make a lock
  longer, never shorter, and it still ends. Only the debug build writes the code's URI into
  `files/manage-pairing.txt` while the page is open, for a development client. On the emulator,
  `background-audit.sh --tv` passes with a phone paired: after the screen is left no TCP socket of
  the package listens and none of the listener's threads is left, which the script checks.
- **The home switch.** `CueHomeService` asks for `typeWindowStateChanged` and
  `flagRequestFilterKeyEvents`, with `canRetrieveWindowContent` false, no gesture, and of the global
  actions only Back, which it performs when Home is pressed over a screensaver, for the
  screensaver's window to take and end it; the user enables it in the TV's accessibility settings,
  after the launcher's page that says what it sees, and the launcher reads the switch from the
  system's list. It runs in the launcher's process while the system keeps it bound and holds one
  receiver, of the screen going off and the screensaver starting and stopping, meanwhile. Every key
  of the TV passes through `onKeyEvent`, which only compares the key code and assigns — no I/O, no
  allocation, no lock, `HomeGuardTest` holds the path to plain state — and swallows Home, short or
  long, and Back while the Assistant's results are in front; everything else passes untouched.
  Window events give it the package and class of what comes to the front, from which it starts the
  launcher when Google TV's home comes up outside the Assistant's results. It stores the boot count
  it last ran in, beside the user's consent, so that it opens the launcher after the TV's start;
  nothing else, and it sends nothing. Without the consent stored, every key passes and nothing
  opens. The names of Google TV's activities are constants, not an API; a version that renames them
  leaves only Home handled.
- **The adb client and its key.** YouTube resume detection, and *Allow it with USB debugging* where
  a vendor's `AUTO_START` app op keeps the home service from being bound, connect to the TV's own
  adbd at `127.0.0.1:5555`, and only while USB debugging is on (`Settings.Global.ADB_ENABLED` is 1):
  adb authenticates the client, never the daemon, and with debugging off any app may listen on the
  port, so then nothing is dialled and the link counts as debugging off. The client is a minimal one
  of adb's transport protocol: messages with their checksum and magic checked and payloads capped at
  256 KiB, an output cap of 1 MiB, the `exec:` service only. The key is RSA 2048, generated in the
  AndroidKeyStore under `cue.tv.adb` in the main profile only and never exportable, on its first
  need: when a confirmation page that shows its fingerprint opens there, whether or not the user
  then confirms; nothing automatic makes one, and without it a check, a refresh, a command or the
  boot worker counts as never approved and dials nothing. It goes, together with the stored time of
  the last connection, when YouTube resume detection is switched off in the main profile, unless
  *Allow it with USB debugging* was asked and has not got through; then, with YouTube resume
  detection still off, once that Allow gets through, since the start is allowed once and for all, or
  is dropped by switching the home switch off. It goes too when a confirmation page that showed it
  is left without its Confirm — by its Cancel, Back, Home or the settings closing, though not by the
  screen's stop, which the detour to Developer options takes — while YouTube resume detection is off
  and the key never got through. Each deletion is decided inside the link's turn, so no connection
  is under way, and under a key lock that a fingerprint's lookup holds too, so no page shows the
  fingerprint of a key deleted right after; and only while no page has asked for the key since the
  step that set it off, so a fingerprint on the screen is never that of a key already gone, and a
  page shows no fingerprint until its own lookup answers. With no key to delete, the time of the
  last connection and the link's state stay as they are. A new key needs *Always allow* anew, and
  the public half of the old one stays on the TV's list, useless without its private half. It signs
  adbd's token with PKCS#1 v1.5 over the SHA-1 DigestInfo. Only the user's Confirm or Try again
  offers the public key, which is what raises *Allow USB debugging?*; everything automatic signs
  only and raises no dialog: the start of the main profile's screen, which brings the helper back or
  signs in again once the last connection is two days old so that the 7-day authorization does not
  lapse, the settings' main page showing with YouTube on while neither the link nor the helper is
  known, a previous build's helper saying hello after an update, which starts this build's own, and
  the boot worker. The confirmation shows the key's fingerprint in the dialog's own format. Each
  connection is one command and closes, and only one runs at a time. The screen's connections run
  inside its scope, and its stop closes them at once; the boot worker's single run, a few attempts
  within about 90 seconds of the TV's start, ends by itself. The commands are fixed — the helper's
  start, `id`, `pm list users`, `cmd appops set … AUTO_START allow` per user and, for a home service
  the TV did not bind, the list of enabled accessibility services written back with the service
  taken off and put on again — and every word taken from the system is checked or quoted before it
  goes in.
- **The YouTube helper.** It is `app_process` running `HelperMain` from the launcher's own APK under
  the shell's uid, started detached (`exec:`, `trap '' HUP`, `setsid`, streams on `/dev/null`) with
  a 16 MB heap and an `oom_score_adj` of 800, one per package through the abstract socket
  `<package>.helper`. Detached from the connection, it still stays in adbd's cgroup, which only the
  system may leave and which init ends with adbd: switching USB debugging off, or anything that
  restarts adbd, stops the helper at once, measured on a TCL Google TV. Its arguments — package,
  authority, signing digest, version and the package to follow — are parsed strictly and checked
  against what it finds: it calls a profile's provider only while that provider belongs to the
  package and its signers match the digest, and exits when the main profile's package is gone or
  another signer answers. It takes binder calls only from the launcher's app id, a `stop` only from
  the main profile, and exits once the main profile's switch is off. It reads `logcat -b main` for
  the tag `cobalt` and the YouTube app's uids only — logd takes the uid from the writer's socket —
  and logcat's `-e` filter lets through only messages that contain `Navigated to`, unanchored since
  Cobalt puts a prefix of its own before it; the reading thread drops any other line again before it
  is handed on, and the parser keeps only navigations with an 11-character id. It follows only the
  YouTube app's media session, for title, channel, length and position: it lists the profile's
  active media sessions and reads each one's package to find YouTube's, and registers a callback on
  that one alone. A process observer tells it the uid of each process that comes to the foreground
  or leaves it, which serves only to greet a profile on its first app and the launcher when it is
  not attached, and to tell where YouTube's video stood when YouTube left the screen and to go on
  with it when YouTube came back; neither list is kept. What it holds for a profile is bounded — the
  last 8 playback states, the times and ids of the last 16 navigations, the metadata changes of the
  last 10 seconds and at most 32 titles seen while the log names no route — so a YouTube that never
  logs its routes cannot fill the heap. A record goes to the provider only once its video is
  confirmed as the one that played, never a guess. The provider admits the shell's uid alone,
  validates every field and stores a record only while the profile's switch is on; switching off
  stops the helper over its binder, with no adb, deletes the history and the hidden YouTube titles
  and runs `VACUUM`. The helper stores nothing and sends nothing off the TV. Only the debug build
  can name another package to follow, from `files/youtube-target.txt`, for a stand-in on the
  emulator.
- **Network.** There are two clients on the network: Ktor over OkHttp for the API, built for one run
  and closed after it, and Coil over OkHttp for pictures. The image client gives a fetch 10 seconds
  to connect, 10 between reads and 15 in all, and fails a body that declares or streams more than
  8 MiB with an `IOException`, which Coil turns into an error result with nothing left in its disk
  cache; every image request names the size it is shown at, so nothing is decoded at its original
  size. A YouTube video's thumbnail comes from `i.ytimg.com` by its video id, through the same image
  loader, which steps down to smaller stills on a 404. The adb client speaks only to the loopback
  address. Nothing else in the release runtime classpath makes a call of its own — no Play services,
  no Firebase, no analytics, crash reporting or update check. OkHttp's startup initializer is
  removed, as on the phone, so its TLS platform is not loaded at every process start; the API client
  and the image loader hand it the context before their first client. The release build has no
  network security configuration, so with target SDK 37 cleartext is refused everywhere; the debug
  build allows it to `10.0.2.2` alone, for the API mock, and only the debug source set reads
  `files/news-host.txt` to send the refresh there, and `files/fake-inputs.txt` to stand in for the
  TV's inputs. A key that starts with `motn-key-` goes to `api.movieofthenight.com` in `X-API-Key`,
  any other to `streaming-availability.p.rapidapi.com` in `X-RapidAPI-Key`; a key is trimmed and
  refused unless it is printable ASCII without spaces, so it cannot inject a header, and a stored
  key that is anything else is turned down as a rejected key before a request is built, never ending
  the worker, while any other failure keeps its own kind. The API client follows no redirect, so no
  3xx can carry the key's header to another host; it is a failure worth retrying. The first run for
  a key asks `/countries`, carrying only the key, and the answer is kept with the key until another
  is saved; saving the same key again keeps it. A run asks again, once, when the list is two weeks
  old or after a request for changes was refused with a 400, and an answer that covers no country is
  never stored. A request for changes carries the catalogue country — the one chosen in the
  settings, else the region of the system locale, and only one the API's list covers — the
  subscription catalogues of the mapped services whose apps are installed and which that country
  has, the start of its window, the output language and a cursor. On the emulator, browsing every
  page without a key opened no socket and sent the API mock nothing.
- **Watch Next.** Rows are read in full, without a selection, which the provider refuses without a
  signature permission, and filtered in code; an app may write anything into its own rows, so a row
  is untrusted input. A row needs an id and a package to exist, a repeated key is dropped rather
  than allowed to crash the lazy row, and the title is only shown as text. Its `intent_uri` goes
  through `Intent.parseUri`, then has its selector dropped and its URI grant flags cleared, and is
  refused when it points at the launcher's own package; whatever it throws, in parsing or starting,
  is caught, the writing app's own launch intent is tried next, and a toast says when nothing
  started. Its artwork is taken only from an `https:`, `http:`, `content:` or `android.resource:`
  address, so the image loader never opens a `file:` path inside the launcher.
- **News answers.** The API is a third party. An answer is read as a stream and given up past 4 MiB,
  by its declared length or as it comes, so a broken or hostile server cannot make the TV hold more;
  that counts as a failure worth retrying, as a 5xx does. Its pages are decoded into typed classes
  with unknown fields ignored; a title's link is followed only when it is `https:`, as a `BROWSABLE`
  view addressed to the service app's own package, with that app's launch intent as the fallback; a
  poster or backdrop is kept only when it is an `http(s):` address.
- **Notifications.** `TvNotifications` binds the listener when the home screen starts and releases
  it when the screen stops, with `requestRebind` and `requestUnbind`; the manifest sets
  `default_autobind_listenerservice` to false, so the system binds it neither at boot nor when
  access is granted, and a binding that arrives while no screen is started — the system binds a
  released listener again after its process died — is released at once and reads nothing. While
  bound, each notification's key, package, title, text, time and a few flags are held in memory,
  read through typed getters, and one whose extras cannot be read is left out; leaving the screen
  clears them. A notification is dismissed with `cancelNotifications` or opened by sending its
  `contentIntent`, lending the launcher's background-start allowance as the system's panel does,
  only on the user's OK.
- **The key.** It is sealed with AES-256-GCM under the Keystore alias `cue.tv.news.key`, per Android
  user and without user authentication, since the daily job opens it unattended. A key a paired
  phone sends is sealed the same way on arrival, and no answer of the phone channel carries it, only
  whether one is set. A key the API refuses with 401 or 403 is marked turned down and its job
  dropped; a key the Keystore cannot open counts as unreadable and drops the job as well. The log
  lines around it name only exception classes.
- **Data at rest.** `allowBackup="false"`, and the data extraction rules exclude every domain from
  cloud backup and from device transfer. The stores are `tv_settings.json` (dock, accent, the News
  genre and filter, whether the listings permission was declined once, the sealed key and whether it
  was turned down, the configuration's version count, the YouTube switch, the home switch's consent
  and the boot count it last ran in, and when adbd was last reached), `continue.db` (the hidden
  Continue titles with their last engagement and, while YouTube resume detection is on, the
  unfinished YouTube videos: id, title, channel, length, position and time, at most 30 and none
  older than 30 days), `tv_manage.json` (the phones paired with the profile, each with its name, the
  day it paired and its pair key sealed under the Keystore, the parent PIN's salt and HMAC, the
  count of wrong tries and the lock they set, and the listener's last port), `news.db` (the News
  cache of public catalogue data, the hidden News titles and when each service was last fetched),
  WorkManager's own database once a key was set, and the picture cache under `cache/artwork`, at
  most 100 MB. No identifier is read or made: no Android ID, advertising ID or generated install id.
- **Logs.** No notification text or title, no Watch Next or YouTube title or video id, nothing of
  the adb key and nothing of the key, the pair keys, the pairing secret or the PIN reaches logcat.
  The release build strips verbose, debug and info logging through the same R8 rule as the phone's,
  so only warnings and errors are left there. The phone listener's lines name its port and the class
  of the failure a connection ended on. The launcher's lines name packages, counts, routes and
  exception classes, never with a stack trace, and a few the exception's message as well: a failed
  adb connection's line carries what failed, which for a command adbd refused is the whole `exec:`
  command — the helper's start with the APK's path, the package and its signing digest, or an
  `appops` or accessibility command with package and service names — and Watch Next's refusal of a
  projection the provider's own message; none of it is a secret. WorkManager's name its worker
  class; Coil, Ktor and OkHttp log nothing as configured — no logger, no logging plugin, no
  interceptor.

### 15. Managing a TV from the phone

The phone's side of [the TV configuration protocol](tv-config-protocol.md) is the TV screen under
*Launcher settings → Scenarios → ⋮ → TVs* (`feature/settings/tv/`, `system/tvmanage/`,
`data/tv/`). Its handshake, records and frames are the very code the TV runs, shared in `:engine`'s
`system.tvmanage`, so the review of section 14 holds for the wire; what follows is the phone's own.

- **Only on screen.** Every contact — the sync when the list opens, *Save to TV*, *Sync*, a switch
  by hand, *Unpair*, pairing — runs in a scope that `LifecycleStartEffect` cancels on `onStop`, and
  `TvManagement` closes a contact's sockets the moment its coroutine is cancelled, since a blocking
  socket ignores cancellation. Nothing is scheduled, no receiver or service exists for it, and the
  search for a TV that moved is one `NsdManager` discovery of at most three seconds and at most 16
  TVs, each at a port that can exist, whose resolvers and discovery stop with it. Edits made while
  no TV answers wait in the phone's store until the next contact the user starts; there is no
  background sync.
- **The code is untrusted input.** `PairingOffer.parse` takes only a whole `cuetv:pair` URI of
  version 1, at most 2 048 characters, each field once, with valid escapes; the port as up to five
  digits in 1–65 535; the secret as base64url of exactly 32 bytes; the host only as an IPv4 dotted
  quad without leading zeros in a private (`10/8`, `172.16/12`, `192.168/16`) or link-local
  (`169.254/16`) range, never a host name, so a forged code cannot send the phone — and the News key
  it carries on the next put — to a host on the internet; and the names stripped of control and
  format characters and cut at 64. Pairing connects only once such a code is complete, and only to
  its host; a TV found on the network by its service is tried only at an address of the same ranges.
  The code's text is held in memory only, never in the screen's saved state, since it carries the
  secret.
- **The camera.** `CAMERA` is requested from the scanner's button only, and a refusal leaves the
  typed code, which pairs the same way. CameraX is bound from the screen's `onStart` to its
  `onStop`; each frame's luminance plane is read by ZXing on one worker thread and dropped, and only
  the text of a code found leaves it; whatever a frame throws there skips the frame rather than end
  the process. `android.hardware.camera` and its autofocus are declared not required, so devices
  without a camera keep the launcher.
- **What a TV answers is untrusted too.** Frames are capped at 4 MiB and at 131 levels of nesting by
  the shared framing; an answer must carry the id of its request; `TvStateCodec` takes each member
  only in its type and leaves out the rest, caps lists at 1 000 entries and texts at 200 characters
  and accepts accents as `#RRGGBB` and countries as two letters, `TvConfigCodec` takes each member
  only in its type, and every text a TV gives to be shown, the names of its `hello` and the names
  and labels its state lists, is stripped of control and format characters, while the identifiers
  its state lists are kept as sent, so that they still match, and an app whose package name carries
  such a character is left out; a pairing id is taken only as 16 hex digits, and a `hello` of
  another version is a mismatch. A scene the TV sends is read through `readSceneDocument`, the
  import gate of section 2; one this phone cannot read is kept as it came and offered for deletion
  only. Everything a TV said is shown as text.
- **What the phone sends.** A put carries the whole configuration over the version it was edited on;
  a scene the phone made passes the same `readSceneDocument` before it is stored, its conditions
  limited to `TV_CONDITION_CATALOG`; the dock, the accent and the genre are offered only from what
  the TV's state listed, and `TvConfigChecks` holds a put to the TV's limits — scenes, ids, dock,
  accent — before it is sent: one that fails is not sent and its edits stay, with what is wrong
  shown. A conflict is not merged: the phone's edits are dropped, the TV's configuration read again,
  and the screen says so. A News key typed on the phone is sealed at once and sent only inside a
  put, only while it waits, and wiped once the TV took it; `removeKey` is never sent together with a
  key.
- **Keys at rest.** `tv-manage.json`, a DataStore of its own, holds per paired profile its address,
  names, the TV's last state and configuration, the edits not yet sent, and the pair key and a
  waiting News key sealed with AES-256-GCM under the Keystore alias `cue.tv.pairs`; an unreadable
  file reads as no TV paired. Unpairing removes the entry, and the last entry gone deletes the
  Keystore key. A pair key is opened for one contact and wiped after it.
- **Unpairing both ways.** *Unpair* sends `unpair` and removes the entry only once the TV answered
  `ok`; when the TV cannot be reached the screen offers to remove it from the phone only, and says
  that the TV keeps listing the phone. A TV that removed the phone closes the phone's next
  connection after its first record; the phone marks the entry *This TV no longer knows this
  phone* and keeps the edits. A TV that removed its last phone and has its code page closed no
  longer listens, so the phone then sees it as unreachable, not as forgotten.
- **Local network.** On Android 17 every contact needs `ACCESS_LOCAL_NETWORK`, requested on the TV
  screen beside the reason; without it no connection is attempted and the edits stay queued.

## Residual risks

These are known, accepted and unfixed, because fixing them would cost more than the risk they carry.

- **A confirmation on the watch is not a fingerprint.** A Home Assistant action with confirmation,
  tapped on the watch, runs after a double pinch or a tap on the confirm button of the watch's own
  dialog, and the phone skips `BiometricGate` for exactly that call. It proves the wearer of an
  unlocked watch meant it, not who they are; the watch asks only with a screen lock set, which Wear
  OS keeps locked off the wrist. The phone can check neither: it takes the word of the same-key app
  on the paired watch that the wearer confirmed and that a screen lock is set. Off-body suppression
  of the gestures could not be checked on the emulator, which has no off-body sensor.
- **A watch without a screen lock runs the unprotected buttons, from anywhere.** The phone does not
  know who tapped: whoever holds an unlocked watch, or any watch without a screen lock, runs every
  button without confirmation — a Home Assistant action without it, Do Not Disturb, the ringer, the
  flashlight, *Lock the Mac* — and reads the Home Assistant states its cards show, and a watch with
  Wi-Fi or LTE of its own does so far from the phone, through Google's relay. A button that asks for
  confirmation is still refused there. The README and `SECURITY.md` ask for a screen lock on the
  watch and name the way out for a lost one: *Remove watch*, which leaves no scenario on the watch
  for a tap to name, or unpairing it.
- **Google's relay carries the watch's traffic.** Away from Bluetooth, Play services may carry the
  content, the taps and the Home Assistant states over Wi-Fi or through Google's servers; that
  transport and its protection are Google's, and Cue: React & Act adds no encryption of its own on
  top. `PRIVACY.md` says so.
- **Others can set off the watch's wakes.** An app that may write the calendar, or a device that
  connects and disconnects nearby, makes the phone run its watch wake again and again. Each run is
  one short step that reads, builds and puts at most one content and runs nothing: the Bluetooth
  receiver ends at once for a device no watch scenario names, a wake that measures what the last one
  did within a minute builds nothing, an answer about whether the watch is reachable is kept for a
  minute — one that does not come is not, so the next wake asks again within its own deadline — and
  the calendar job runs only after its trigger settles. The cost is battery, and only while a watch
  with Cue: is connected.
- **A stolen phone keeps its watch.** The pairing is Wear OS's: a phone taken while paired still
  puts its content on the watch and answers its taps until the watch is unpaired or reset, so the
  cards the wearer sees and what their buttons do are then the holder's. It reaches nothing on the
  watch beyond the watch app's cards and the apps and links they open there, and unpairing ends it.
- **The watch face validator is held to a checksum.** `validator-push-cli`, which issues the pushed
  face's token, is resolved from Google's Maven repository and run as a JVM program by the same
  build that reads the signing keys. Before it runs, the `:watch` build checks the jar's SHA-256
  against `watchFaceValidatorSha256` in `gradle/libs.versions.toml`, restated by hand at every
  version update against the `.sha1` Google Maven publishes, so a swapped jar stops the build
  instead of running. The other build dependencies keep Gradle's ordinary resolution, without
  `verification-metadata.xml`.
- **A single-use link can be lost to another app.** Any app on the phone may also claim the
  `cue://<applicationId>/watch/open` link; Android then lets the user choose, and the app chosen
  holds a token it can redeem for the item it was issued for, or drop. It runs nothing the watch's
  tap would not have run, and an App Link with a verified domain, the fix, would need a domain.

- **"At home" can be impersonated.** A cleartext home address is used when the Wi-Fi name or BSSID
  is one the user listed, or when the paired instance answers on the local network by its `uuid`.
  None of these is secret: an SSID can be copied by anyone who raises an access point, and the
  `uuid` is published on the home network to anyone who was on it. An attacker who sets either up on
  another network, and answers the address there, receives the credential in the clear. It takes a
  targeted attacker who already knows the home network, it concerns only an `http://` home address,
  and an `https://` home address removes it entirely. Since either answer is enough, a `BSSID:`
  entry does not raise the bar while an instance is paired. Picking an instance in the system
  picker also stores its `uuid` at the pick, before *Save*, so a rogue entry picked once can anchor
  "at home" until another instance is picked. The README says so where the fields are described.
- **The pairing secret is readable with root or `adb`.** It is stored unencrypted in the app's
  private storage: it authorizes nothing outside the device, it has to be displayed so it can be
  carried over to a new phone, and sealing it in the Keystore would mean a keystore failure silently
  killing every event instead of prompting for the value again. On the Home Assistant side it sits
  in plain text in the uploaded blueprint and in any automation that carries its own copy, which is
  where Home Assistant keeps every automation input.
- **Uploading the blueprint needs an administrator credential on the phone.** Home Assistant writes
  blueprints for administrators only, so a user who wants the upload keeps an administrator's
  refresh token or long-lived token in the launcher. Stealing that credential then means full
  control of the instance rather than the service calls the launcher makes. It is sealed like any
  other credential, and nothing else the launcher does needs those rights.
- **A blueprint follows the phone, not the secret.** Its file is keyed by the app-scoped Android ID,
  so a new phone or a build signed with another key uploads a second blueprint, and automations
  built from the first one no longer follow a changed secret. The README says so; a stale default
  only makes events fail the secret check, it never lets a foreign one through.
- **A hand-typed pairing secret can be weaker than a generated one.** The field enforces a minimum
  of 8 characters, not entropy, so a user who replaces the generated value with a memorable one
  lowers the bar themselves. The field exists so that moving to a new phone does not mean rewriting
  every automation.
- **A user's own Home Assistant can send any event.** The secret authenticates the channel, not the
  individual automation. Someone who controls the HA instance can already do more than the launcher
  could.
- **The confirmation on a marked HA action is a gate, not a lock.** It stops a stray tap and a
  passerby at an open home screen. Whoever holds the device unlocked can switch the flag off in the
  builder, and since the prompt unlocks no key, code inside the sandbox is not held by it either —
  both are the unlocked-device and rooted-device cases the threat model already leaves out. An
  imported file decides the flag for its own actions; the preview marks every call that will run
  without it.
- **Notification text reaches the activation store.** A notification that activates a scenario
  persists its title and text in the app's private database until the tile expires. This is the
  feature working as intended; it is bounded by the activation's lifetime and the app sandbox, and
  excluded from backup and transfer.
- **A revoked session may survive an unreachable instance.** Revocation needs the instance to
  answer. When it does not, the local credential is still deleted and the user is told to end the
  session in Home Assistant; until they do, it stays valid there.
- **Another app can slow a sign-in down.** The callback socket handles one connection at a time and
  gives each up to 5 seconds, so a local app that keeps opening silent connections to it delays the
  browser's callback, up to the 180-second deadline. It cannot read the callback or end the wait
  early; the user signs in again, or uses a long-lived token.
- **A long-lived token is never revoked by the launcher.** The user created it and may use the same
  token elsewhere, so replacing or removing it only deletes the launcher's copy; it stays valid in
  Home Assistant until the user deletes it there. The README says so where the token is described.
- **Responses from Home Assistant are not size-capped.** HTTP bodies are read whole and OkHttp's
  WebSocket offers no limit on an incoming message. Only an endpoint the launcher already trusts
  with its credential can send one, which is the Home Assistant case above.
- **An explicit `HOME` intent brings the launcher to the front.** Any app can start it; it does what
  pressing Home does, and background-start limits keep that from being used to interrupt the user.
- **An app in the foreground can put text on the paired Mac's clipboard.** `ProcessTextActivity` has
  to be exported for other apps' selection menus and the share sheet, so while a Mac is paired any
  app the user has in front can start it with a text of its choosing, which then replaces the Mac's
  clipboard. Background-start limits keep an app out of sight from doing it, and the Mac shows a
  notice for every such text.
- **The paired Mac is trusted as the user's own device.** Whoever controls it reads the mirrored
  notifications, can close notifications on the phone, reply through the phone's apps and set the
  phone's clipboard. That is the feature; the code typed into the Mac is what keeps any other device
  out of the Mac's side of the pairing, and the certificate shown on both sides is how the user
  compares the phone's pin with the Mac.
- **The phone completes on the Mac's proof.** The code is typed into the Mac and compared there. The
  phone's completion does not depend on the code: it pins the certificate of the peer on the pairing
  connection whose `pair-confirm` proof verifies, so a device on the pairing network that runs the
  ceremony itself can become the phone's pinned peer, with the mirror, the replies and the clipboard
  that brings. The code binds the Mac's side, and the certificate prefix shown on both sides — in
  the phone's bridge settings and in the Mac's pairing window — is how the two pins are compared.
  The README tells the user to pair on a Wi-Fi they trust and to take **Paired** on the Mac as the
  confirmation: with a party in between, the real Mac never gets there.
- **The Mac's Bluetooth advertisement is recognisable.** It carries the bridge's fixed service UUID,
  so a scanner nearby can tell that a Mac running the bridge is in range, though not whose; macOS
  rotates the Bluetooth address. The Bonjour record carries the Mac's host name, which macOS already
  announces on the local network, and while pairing mode is on it tells the network that the Mac is
  waiting for a phone.
- **Mac nearby follows an unauthenticated advertisement.** A device in radio range that advertises
  the bridge's service under the paired Mac's Bluetooth address makes the phone see the Mac as in
  range, and with it the *Mac nearby* condition and the last lock state the Mac itself reported,
  until the advertisement stops and the debounce runs out. It reaches nothing of the bridge: it
  cannot complete a session or report a lock state, is never shown as connected over Bluetooth, and
  the frames the phone writes to it are sealed.
- **A captured `lock` can lock the Mac once.** A device posing as the paired Mac that way receives
  the sealed `lock` the phone writes to the doorbell. It can neither read nor change the frame, but
  the frame carries a sequence number the real Mac has not seen yet, so relaying it to that Mac
  locks its screen once; every further copy is dropped as a replay.
- **Frames far out of order are dropped.** The receiver's window spans 64 sequence numbers, so a
  frame that arrives after 64 newer ones from the same sender is dropped as a replay. A missed
  signal costs only a delay, since every connection begins with a full state-sync.
- **A lost sequence state costs a pairing.** If the phone's sequence file becomes unreadable, or the
  sealed key can no longer be opened, the stored pairing stops working until the user pairs again;
  the bridge screen says *Pairing unusable — pair again* and offers the new pairing.
- **The lock screen's sensitive-content switch is a hidden setting.** Whether the lock screen hides
  sensitive content is read from a secure setting Android lets apps read but does not document.
  Should a release refuse it, an app's own private notifications cross in full, while the user's
  per-channel choices and secret notifications still hold; the refusal is logged.
- **The vault opens with the screen lock.** Its key opens with a fingerprint, a face or the screen
  lock alike, so whoever knows the PIN, pattern or password unlocks the vault on that phone. Binding
  it to biometrics alone would lock out a user whose fingerprint stops working and buy nothing
  against someone who already holds the unlocked phone and its PIN.
- **A vault file opened in another app is that app's.** The provider is read-only, but a viewer or a
  mail app the user opens a file in may cache or copy it, beyond the launcher's reach. The README
  says so.
- **The names of vault files can outlive the lock in the picker's recents.** A document id names no
  path, only the unlock's token and a number, so an id the system's picker or file manager keeps
  with its recent files resolves to nothing once the vault locks. A document's display name is the
  file's own name, though — a picker has to show something to pick — and the system's document UI
  may keep the names of the documents it last showed beside their ids, beyond the launcher's reach.
  None of the content is kept there; what can remain readable on the phone is the name. Hiding the
  names would leave nothing a user could pick.
- **An unlocked vault can outlive its limit.** Away from the home screen the automatic lock is
  checked only when the launcher returns to the foreground, the provider is called or a descriptor
  from it is read, so a vault nobody touches stays unlocked past its limit, its key in memory and
  its copy in storage, until one of these happens or the process ends. Nothing reads it in between;
  a timer there would mean background work for a vault that is not being used.
- **The phone may show an old version.** The launcher reads what the Google Drive app last
  downloaded. The settings screen shows the `written_at` of the file it opened as *Last saved on the
  Mac*, so a stale copy can be spotted, but nothing forces a fresh download.
- **The vault is readable with root.** While the vault is unlocked its CEK sits in the launcher's
  process beside the encrypted copy in its private storage, so root or a debugger attached to the
  process can read the whole vault; that is the rooted-device case the threat model leaves out.
- **A Watch Next row may open another app's activity.** A row's link is confined — no selector, no
  URI grants, nothing inside the launcher — but not narrowed to the package that wrote the row, so
  it can open any activity another app exports, as the writing app could itself while on screen. The
  card names the writing app wherever the launcher can see it. Narrowing the link to that package
  stays open until it is known that real services' rows always point into their own package.
- **Pictures tell their servers when a row is shown.** The Continue row loads artwork from whatever
  address the writing app put in Watch Next, so an app on the TV can learn, from its own server,
  when the launcher first showed its row; the picture cache serves it afterwards. The app already
  runs on the TV and can reach its server anyway.
- **The News cache outlives the key.** Removing the key drops the job but keeps `news.db` — public
  catalogue data, the hidden News titles and when each service was last fetched — until the
  launcher's storage is cleared. Nothing reads it meanwhile, and a key entered again starts from it.
- **Whoever sees the code can pair.** The pairing code is the whole of the authentication: anyone
  who scans or photographs it while it is on screen, and reaches the TV's network before someone
  else uses it, pairs a phone with the profile and can rewrite its configuration. The code is good
  for one pairing and only while the page is open, a paired phone is listed by name on the same
  page, and removing it ends its access at once; in a child's profile the parent PIN keeps the page
  closed. A pairing adds no confirmation on the TV, since the person holding the remote opened the
  code to pair.
- **Clearing the launcher's storage resets the PIN.** The PIN lives in the profile's app data, so
  whoever can clear the launcher's storage in the TV's settings removes the PIN and every pairing
  with it; a supervised profile usually cannot reach that screen. The same reset is the way back for
  a parent who forgot the PIN.
- **Whoever opens the page first chooses the PIN.** A child's profile has no PIN until the code page
  is first opened in it, and whoever does that sets it; a child who gets there first locks the
  parent out until the storage is cleared. Opening the page once when the profile is set up closes
  that gap.
- **A device on the network can hold the phone channel's slots.** The listener admits four
  connections at a time and gives each 20 seconds in all to authenticate, however slowly its bytes
  come, so a device on the same network that keeps opening connections can keep a phone out while
  the screen is on. It learns nothing and changes nothing; the TV's own settings stay usable, and
  the listener runs only while the screen is started and a phone is paired.
- **An allowed adb key makes code in the launcher a shell.** Once the user has allowed the
  launcher's key, its process can run commands as the shell's uid, so code that runs inside it gets
  that too. The TV launcher's network surfaces — the phone channel of *Manage from phone*, the
  Streaming Availability API's answers, and pictures decoded from addresses apps, the API and
  YouTube's image server supply — are where a flaw would have to be. The key cannot leave the
  Keystore, but the process can use it while it exists and the TV keeps it allowed; switching
  YouTube resume detection off deletes it (while *Allow it with USB debugging* still waits on it,
  that Allow getting through or being dropped does), *Revoke USB debugging authorizations* takes it
  back, and uninstalling the launcher destroys it, while its public half stays on the TV's list.
- **USB debugging opens port 5555 to the network and to other apps.** While it is on, the TV's adbd
  listens on every interface, not only the loopback address the launcher uses, and any app on the TV
  can dial `127.0.0.1:5555` as the launcher does. Only keys allowed in the TV's dialog get in, and
  the launcher shows its own key's fingerprint so that a dialog raised from the network, or by
  another app with a key of its own, at the same moment is not confirmed in its place; a user who
  confirms one anyway has given that device or app the shell.
- **adb does not authenticate the daemon.** Whatever answers on `127.0.0.1:5555` is taken for adbd.
  The launcher dials only while USB debugging is on, and then adbd holds the port wherever the
  launcher's adb features work at all; a TV where USB debugging is on but adbd does not listen on
  that port leaves it to any app, which could then pass for adbd: it could make the link look ready,
  learn the fixed commands with the APK's path and signing digest, and have the key sign tokens of
  its choosing, which open an adbd only where one answers on another TCP port and takes that key. It
  gets no shell from the launcher, and no helper says hello, so the YouTube switch shows it as not
  running.
- **The shell's uid can stand in for the helper.** Anyone with the shell — an allowed adb key — can
  say hello to the provider in the helper's place, which cuts the real helper off, or deliver
  made-up YouTube records, and any app can bind the abstract socket name that keeps a second helper
  out, so that no helper starts. Each stops YouTube resume detection, which the switch shows as not
  running; none reads anything from the launcher, and the shell can do more than that anyway.
- **`AUTO_START`'s name is known only on a TCL.** The vendor op is looked up as
  `android:auto_start`, `AUTO_START` and `android:AUTO_START`, and the grant writes `AUTO_START`,
  the name a TCL uses; on a TV whose op is named otherwise the grant changes nothing, and the home
  switch says it is not running.
- **The home service sees every key.** Every key of the remote passes through the accessibility
  service, as through any accessibility service that filters keys; it compares the key code and lets
  everything but Home and Back through. Its window events name the package and class of what comes
  to the front. Neither is stored or sent, but a flaw in the launcher's process would see them as
  well.

## What this review did not cover

- **No dynamic testing.** No fuzzing of the JSON importer or the event receiver, no runtime
  instrumentation, no attempt to exploit anything on a live device. Conclusions come from reading
  the source and from tests; the import preview was checked visually on an emulator.
- **No independent vulnerability scan.** Third-party libraries were checked for how they are *used*
  (TLS configuration, retries, serialization settings) and their versions against known advisories
  by hand. The automated scanning set up in CI runs from the repository's first push to GitHub on.
- **No full review of the signed release artifact.** The R8 mapping, the merged release manifest,
  the resolved dependency list and the certificate of a signed release APK were read; a decompiled
  APK and what Play delivers were not, and builds are not yet verified to be reproducible.
- **Nothing on the Home Assistant side.** The blueprint was reviewed as the launcher's contract.
  Hardening an HA instance is out of scope.
- **No cryptographic review.** The constructions used are standard ones (AES-GCM with a Keystore
  key, the platform's TLS stack, for the Mac bridge and the TV's phone channel X25519, HKDF-SHA256,
  HMAC-SHA256 and ChaCha20-Poly1305 checked against known-answer vectors, and for the vault
  PBKDF2-HMAC-SHA256 and AES-256-GCM in segments, checked against the shared vectors); they received
  no independent cryptanalysis.
- **The bridge's macOS app.** What the Mac side of the bridge stores, how it is signed and bound to
  its Mac, and its own residual risks are described in the Bridge repository's
  [`docs/security.md`](https://github.com/jaroslav-sazma/cue-bridge/blob/main/docs/security.md), the
  menu-bar app's own; here the Mac appears only as the peer the protocol describes. Its Bluetooth
  link and the gestures on the Mac were tested on real hardware, not reviewed further here.
- **The vault's macOS app.** What Cue: Vault & View (for Google Drive) stores on the Mac, how it is
  signed and how it keeps the vault and its own disk are described in its repository's
  [`docs/security.md`](https://github.com/jaroslav-sazma/cue-vault/blob/main/docs/security.md); here
  the Mac appears only as the writer of the file the format describes.
- **The TV launcher on a real TV.** Its background behaviour and traffic were checked on a TV
  emulator, over Watch Next rows and notifications from placeholder apps and against a local mock of
  the Streaming Availability API; the rows real streaming apps write, a vendor's own Watch Next
  provider and the live API were not examined. The phone channel was exercised between two
  emulators, the phone's side pairing over `adb forward` and the emulator's `10.0.2.2`, not yet
  between a phone and a TV on a real home network. The background switches were checked on the
  emulator with a stand-in app in YouTube's place, as YouTube does not play there, and with the
  remote's keys injected through `uinput`; on a real TV they were tried on a TCL Google TV only.

## Tests that hold this in place

The properties above are not left to a future reader's memory:

- `HaEventContractTest` — the manifest, both language versions of the blueprint and the README stay
  in agreement, the two versions differ in nothing but their text, each keeps sending the pairing
  secret and keeps the one input the launcher fills it into, the receiver keeps checking it before
  it delivers, and it never decodes an extra through the generic getter.
- `HaEventRulesTest` — an event is accepted only with a matching secret, never without a stored one,
  the secret never lands in the template fields, and the code, the number of fields, their keys and
  values and the icon are held to their caps.
- `HaEventLogTest` — rejected broadcasts share one budget per window whatever code they claim, a
  flood of made-up codes writes only that budget with every code capped, and an unreadable sealed
  token reads as empty rather than falling back to anything.
- `HaEventSecretTest` — a generated secret never carries a character the companion app splits on nor
  comes out as digits only, and a hand-typed one is validated before it replaces the stored value,
  printable ASCII only.
- `HaConfigTest` — the away address must be `https://`, a cleartext address must be a local one, an
  address that hides its real host behind user info, a query, a fragment or a backslash is refused,
  a numeric host is local only in its canonical form and an IPv6 literal only in a private range, a
  cleartext home address requires a named home network or a paired instance, and an address is
  recognised as local before the launcher offers the permission for it.
- `HaInstanceTest` — what an instance publishes over mDNS is validated like typing, so a cleartext
  address to a host outside the network is never offered to be saved.
- `HaEndpointTest`, `HaPresenceMemoryTest`, `SystemStateReadingsTest` — a cleartext home address is
  never selected off the home network, not even from the cache, and the paired instance's answer is
  reused only on the Wi-Fi network it came from, never without that network's own handle, which is
  none while two Wi-Fi networks are up, a blocked local connection is told apart from an instance
  that is switched off, a service call is only ever tried on the second address when the first
  connection never happened, and a TLS failure after the request left is never read as "never sent".
- `HaConnectionTesterTest` — a stored credential is sent only to saved addresses: a changed address
  reports untried and gets no request, the token refresh included, a typed token is tested before
  any save, the cleartext rule still holds, and an untried address never makes the other one the
  network's remembered endpoint.
- `HaCallbackServerTest` — the sign-in callback reads a request line up to its end and no further
  than its cap, a line that never ends is no request, reading stops when the time is up, the rest of
  an answered request is drained within its own cap and time so the browser gets the whole page,
  only the exact `state` lets the callback through, and hundreds of junk connections over real
  loopback do not end the wait before the real callback arrives.
- `HaSessionTest` — the sign-in callback stays on a client id and a redirect the instance accepts
  without fetching anything, the socket listens on the very host that client id names, and the
  parsed callback keeps its `state`.
- `HaAccessTest` — a long-lived token is never traded for anything, a session's access token is
  fetched before it expires and kept in memory only, a new session drops the token of the old one,
  revocation reports a session no address could end as still valid, and a refusal reads as
  unauthorized rather than as an unreachable instance.
- `HaLiveTest` — the live channel sends the token only when asked, subscribes to the entities the
  tiles name and nothing more, treats a refused token as final, and counts as working only once an
  event has actually arrived.
- `HaBlueprintTest` — the upload saves the phone's own automation blueprint and nothing else, under
  a code that does not reveal the device id, sends the token only when asked, reads a refusal for
  lack of rights as such, and lets neither a secret that failed validation nor the device name write
  anything into the YAML beyond their own value.
- `HaServiceNamesTest` — the request for service names sends the token only when asked, asks for
  nothing but the services' translations, treats a refused token or a failed answer as final, and
  takes nothing from the answer but service names.
- `HaIconsTest` — the request for icons sends the token only when asked, asks for nothing but the
  component icons of the domains named, treats a refused token or a refused request as final, takes
  nothing from the answer but icon names, and records the instance only as a digest that does not
  contain its address.
- `HaIconReaderTest` — the icon table is read only while a tile needs it, never kept for an instance
  other than the one set up, read again only for a missing domain or a new version of the same
  instance, and a failed read waits before the next unless a handshake has come through since; the
  watch's request reads a missing table at once, and a read its one-second budget cut off waits a
  minute before the next; the stored table is the disk's for this instance only and reads nothing.
- `HaIconAttributeStoreTest`, `HaStateReaderTest` — the icon attributes of only the entities an
  icon is drawn for are kept, never a condition's or a text's, and only for the instance they were
  read from: an answer read under the previous instance is never stored under the new one, the file
  goes once another instance or none is set up, clearing deletes it, an entity no scenario draws an
  icon for goes with the next write, and a cancelled write leaves the file and the readers agreeing.
- `HaServiceNamesCacheTest` — names read for one instance, address or language are never reused for
  another, and a read that failed is not kept.
- `HaServiceCallTest`, `HaStateRulesTest` — a service name and an entity id have the shape that
  keeps them from reaching into a request path, and only validated entity ids are ever read.
- `ActionRoutingTest`, `ActionFormTest` — a tap asks for confirmation exactly when one of its
  actions is a Home Assistant action marked for it, and the builder's test of a marked action sends
  nothing until the prompt passes; the builder gives a file link, a web address a browser could read
  differently and a scheme not written plainly each its own reason.
- `BootManifestTest` — no boot permission and no boot receiver survive the manifest merge.
- `TvManifestTest` — the TV launcher's manifest removes the WorkManager, OkHttp and EmojiCompat
  initializers, exports only `HomeActivity`, the notification listener, the home service and the
  helper's provider, keeps the listener behind `BIND_NOTIFICATION_LISTENER_SERVICE` with the
  system's own binding of it turned off and the home service behind `BIND_ACCESSIBILITY_SERVICE`
  without window content, holds the provider to the launcher's own authority, and gives a boot
  action only to the helper's receiver, declared disabled and not exported;
  `verifyDebugMergedManifest` and `verifyReleaseMergedManifest` check what the merge then adds.
- `VerifyMergedManifestTest` — the merged manifest check fails a release that is debuggable or
  leaves backup on, a component exported without a permission outside the allowlist and a release
  that carries a component it forbids, and it takes a boolean given as a resource reference for
  `true`, so only a literal `false` turns debugging or an export off.
- `AdbMessageTest`, `AdbClientTest`, `AdbKeyFormatTest`, `AdbLinkTest` — nothing is dialled while
  USB debugging is off; a message with a wrong checksum, a broken magic or an oversized payload ends
  the connection; the key is never offered unless the user's step allows it, and a refresh or a
  check only signs; nothing automatic makes a key, and a forgotten key goes with its last connection
  only once the attempt under way has ended, and a fingerprint asked meanwhile waits for the
  deletion and is the new key's, while no key to delete leaves the last connection and the state
  alone; the public key and the fingerprint match adb's own format byte for byte; a refused key
  tells a lapsed authorization from one allowed without Always allow; and the screen's stop ends a
  connection waiting on the dialog at once.
- `HelperArgsTest`, `HelperRosterTest`, `HelperStartTest`, `HelperBootTest`, `HelperClassesTest` —
  the helper's arguments are refused when anything is missing, repeated or malformed, and its start
  detaches it from the connection with its heap capped; only the launcher's app id may call it and
  only the main profile stop it, and it ends once the main profile's switch is off or the package is
  gone; only the shell's hello of the very same build is attached; the boot receiver is enabled only
  while the switch is on in the main profile, and a boot never retries what only the user can fix;
  the helper's classes refer to no coroutines, DI or Compose.
- `HelperLogTest`, `HelperTrackerTest`, `HelperTrackerOracleTest`, `YoutubeProgressTest`,
  `ContinueMigrationTest` — logcat is asked for the navigation lines alone, and only the YouTube
  app's own `cobalt` lines with a well-formed id, Cobalt's prefix or not, name a video; over
  generated evenings of watching, nothing the tracker reports is ever another video's name, channel
  or length or a place past where it was watched to, and the titles a log that names no route leaves
  behind stay bounded; a record out of shape is never stored, and the history keeps only what its
  rules allow; the Continue database migrates to version 2 with its hidden titles kept.
- `HomeGuardTest`, `HomeServiceTest` — the home service swallows only Home, and Back on the
  Assistant's results, and lets everything else through; Home over a screensaver ends it first, and
  over the launcher does nothing more; without the consent every key passes and nothing opens; a
  Google TV that renames its activities leaves only Home handled; the key path holds only plain
  state; a start of the screen whose extras cannot be unparcelled reads as one without them; the
  `AUTO_START` grant and the service's rebind quote what they write and survive a cut connection.
- `TvConfigTest` — the background switches never reach a phone, and no write of a phone changes
  them.
- `BluetoothDisconnectManifestTest` — the disconnect receiver listens for `ACL_DISCONNECTED` alone,
  stays exported so the Bluetooth module can reach it, and asks its sender for no permission.
- `WatchLinkManifestTest`, `WatchTapsTest`, `WatchTapTest` — the watch link's listener answers
  exactly the protocol's paths; the link to the phone's screen reaches `WatchOpenActivity` alone, in
  exactly its scheme, the build's own host and its path; a tap runs only an enabled item of an entry
  that shows now, a protected one only confirmed, nothing that needs the screen headless and never
  the vault's unlock; a tap whose item was edited, reordered or re-triggered since the watch drew
  it, or that carries no key, is stale and runs nothing, confirmed or not; a token opens its item
  once and within a minute, and the minute goes on counting for the wait that follows, and any other
  link, another build's host or a recreated trampoline yields no token. `PhoneTapsTest` and
  `TapRouteTest` on the watch: a phone away, a lookup or an answer that never comes ends the tap
  within its budget, late only once the request went out; a stale answer comes through as such; a
  button the content changed under is stale before it is sent. A place from the watch is taken only
  for an unchanged item that remembers the place and needs nothing else of the phone's screen, only
  while a scenario waits for one and only as a real point stamped around now and precise enough by
  the accuracy it states, and nothing is saved otherwise; on the watch `PlaceSessionTest` asks the
  phone before the permission, sends no fix after a denial, with the approximate location alone, a
  missing fix or a stopped screen, and `PlaceFixTest` keeps only fixes taken after the search began
  that state their accuracy, the tightest of them, and saves nothing rougher than 50 m.
  `WatchHaStatesTest`, `WatchLiveTest`, `LiveFollowTest` and `StackModelTest`: a request for states
  past three a second is refused; a scenario that does not show on the watch now, or a card that
  shows no state, is not read, and a request is cut to its first 16 cards and their first 4 items;
  the answer is built from the phone's own scenario, for the items whose key the watch still has,
  with a state only for an entity that holds one; a value the event supplied and a button's script
  or scene are never read; the pushed content carries a dash, never a state; the watch asks at its
  pace, faster after a tap, never closer than 600 ms, never once its screen stopped, asks for
  nothing without a card that shows a state, and drops an answer 7 seconds past the next request's
  due time — 10 seconds at the shortest wait, 19 at the longest.
- `LauncherConfigTest` — an exported configuration is the same, byte for byte, with the AI chat
  switch on or off, whatever the user chose to share and with or without an answer pending.
- `LauncherSettingsSerializerTest`, `AiChatPendingTest` — the AI chat switch is off by default, the
  choice shares everything until the user changes it, both survive a roundtrip of the settings
  store, a choice stored under an earlier name falls back to the default, and switching the feature
  off clears a pending answer.
- `CandidateCheckTest`, `PastedScenarioTest` — a pasted answer passes exactly the import gate, text
  around the object is ignored, braces in it included, a cut-off object is not replaced by a
  fragment of it, a set of more than one scenario is refused, a placeholder arrives disabled, and an
  answer the gate rejects is not grounded at all.
- `PasteStateTest` — pasted text is cut at 32,768 characters and says so, a check runs only on the
  user's tap or again after a leave cut it short, and an edit cancels a check under way.
- `ScenarioGroundingTest` — invented packages, devices, entities, in-app actions and widgets are
  named, a Home Assistant service is held to what the instance offers and to the entity's target
  filter, unreadable lists and placeholders are not held against a candidate, the services are asked
  for only when a draft calls one on a reachable instance, the check reads the whole phone whatever
  the description kept back, and a shortcut or capability the description left out, and did not
  read, still passes.
- `ProblemMessageTest`, `AiChatMessagesTest` — every problem reads as its own line naming what the
  phone lacks, and the correction asks for the whole scenario again.
- `AiChatContextTest` — the description names every part of the format, its examples pass the import
  gate, the inventory travels verbatim, what could not be read or is not offered says so, what the
  user kept back says that instead and leaves no line of it behind, and shortcuts kept back take the
  capabilities with them and leave the apps' links and screens in place.
- `AiChatInventoryTest`, `HandoffStateTest` — Bluetooth, Home Assistant and the shortcuts kept back
  or not offered are not read at all, Home Assistant services and the capabilities included, shared
  shortcuts bring their capabilities, the brief is read for what the phone offered at the screen's
  last start, every read starts from the user's tap on send or preview — the re-read of a preview
  the user left open included — nothing is sent but on a send, and a preview reads the brief
  without ever sending it.
- `AiChatHandoffTest` — the assistant role holder is read from its setting, the Google app stands
  for Gemini, which is also the fallback for a holder that takes no share or fails to start, nothing
  is started when no candidate takes it or the file cannot be written, and the share is an explicit
  `ACTION_SEND` to one package carrying the file as `text/plain` with a read grant.
- `CachedInventoryTest` — one inventory read is shared only within its lifetime and is read again
  after a clear, a snapshot that kept a part back never stands in for the whole phone, and an app's
  actions read without shortcuts and a full read never stand in for each other.
- `IncomingDocumentTest` — only a `content:` URI is taken for import.
- `ImportSafetyTest` — a file brings at most its cap of scenarios and the rest are counted, never
  decoded, a concrete widget id is imported unbound exactly like the exported placeholder, every
  length cap rejects by naming the field and admits a value at the cap, a too-long gesture action
  refuses the whole configuration, a deeply nested payload is refused instead of overflowing, and
  links arrive trimmed, in scenarios and in a configuration's gestures alike.
- `WearCodecTest` — a Data Layer payload that is not the message reads as none, and an unknown
  member nested 100 000 levels deep is skipped without overflowing the stack.
- `NowPlayingTest` — a cover of any shape is scaled to at most 1 024 pixels along its longest edge
  and never below one along the other.
- `ImportDisclosureTest` — the preview discloses every action of every item, names an app screen's
  package and class and a shortcut's id, flags a Home Assistant call that runs without confirmation,
  names its target and data with every entity id uncut, shows a padded `intent:` link as the intent
  it parses into, lists a link's MIME type and at most five of its extras, each cut short, with the
  number and the keys of the rest, so decoys sorted first cannot hide one, names no address for a
  link refused as unclear, cuts long free text without splitting a surrogate pair, puts what the
  file wrote on one line with a run of spaces as one and without bidi controls and invisible
  characters, which do not count against the cut, keeps the joiners emoji need, stops reading a text
  of nothing but such characters soon past the cut, and lists the gestures a configuration sets.
- `DeepLinkIntentTest`, `ActionRoutingTest`, `WatchContentMappingTest` — a web address Android's
  `Uri` and a browser could split differently — a `\`, user info, whitespace, a control or format
  character in the authority, no `//`, no host — is refused by the route of a plain link and by the
  check of a parsed intent's data alike and never reaches the watch, while a plain one passes; data
  whose scheme is not written plainly — with a space or a tab in it, as `parseUri` decodes
  `scheme=%20https` — is refused too, while `mailto:`, `tel:`, `geo:`, `market:`, `sms:`, `content:`
  and serialized intents pass; an app screen of the launcher itself is refused, and
  `ShortcutConfigTest` turns down a legacy shortcut into it or with a refused link.
- `ExtractAnchorTest`, `ExtractFieldsTest` and one class per kind (`ExtractNumberTest` …
  `ExtractUntilTest`) — every kind reads what it promises in Czech and English text, anchors match
  whole words regardless of case, diacritics and spacing, the 2000- and 200-character caps hold,
  invalid rules never run nor overwrite the title or text, and a worst-case text against a maximal
  anchor finishes at once.
- `InferExtractRuleTest`, `SampleTokensTest`, `ExtractNameTest`, `ExtractMatchTest` — a tapped
  value in a sample becomes a rule that reads exactly that value, checked through the same
  evaluator the runtime uses, and the title line never becomes the text a rule looks for.
- `NotificationRoutingTest` — a notification is reported as a match only when a scenario listens to
  it.
- `CompanionManifestTest`, `ProcessTextManifestTest` — both bridge components are declared disabled
  and switched together by the gate, only the system can bind the companion service, nothing scans,
  and *Send to Mac* takes plain text alone.
- `BridgeConfigRepositoryTest`, `BridgeSequencesTest` — the bridge is off and stores nothing by
  default, `K_ble` is kept only sealed, nothing is stored while the bridge is off, a pairing opens
  only with the sequence state of its own key, a commit cut short leaves the previous pairing
  unusable rather than counting from zero, frames never rewrite the settings, outgoing numbers are
  reserved 64 at a time with the bound on disk before the first of them leaves, a restart continues
  above that bound, nothing is handed out past the last usable number, the incoming window lets each
  number in once, an unreadable sequence file is treated as corrupt, turning off or unpairing
  wipes the pairing, the key and the sequence state, a pairing that no longer opens is reported
  unusable, and the apps kept off the Mac outlive an unpair but not turning off.
- `TeardownQueueTest` — a wipe whose screen is left and whose job is cancelled midway still runs
  every step, a failing step does not stop the ones after it, and what waits for a wipe starts only
  once it is over.
- `BridgeConditionsTest` — with the bridge off or unpaired neither the presence nor the lock state
  is constructed, a Mac away counts as neither locked nor unlocked, and a tile reads the same lock
  state as the condition, the presence included.
- `MacLockCacheTest`, `MacLockRulesTest`, `BridgeMacLockTest` — the Mac's lock state is unknown
  until the first `lock-state`, one sealed before the last applied changes nothing, a new key starts
  the order over, the state is kept only while the paired Mac is present and never for a pairing
  that is gone, a `lock-state` whose settings were read before an unpair stays forgotten, and a
  button that only locks the Mac can be tapped only while the Mac is known to be unlocked.
- `BridgeLockMacTest` — a `lock` goes over GATT first, the session next and a connection of its own
  last, and on that connection the `lock-state` the Mac sends behind the `bye` is still read.
- `PinnedServerTrustTest` — only the pinned leaf certificate is trusted on a session connection, a
  pairing connection takes any leaf, an empty chain is refused, and the phone never trusts a client.
- `PhonePairingCeremonyTest`, `PairingVectorsTest` — the phone sends its commitment before it sees
  the Mac's key and reveals its key only after a usable one, holds up its side of the shared vector
  ceremonies, a low-order or malformed Mac key aborts before the reveal, the phone's proof follows
  its reveal, a confirmation without a valid proof, a message out of order and a timeout all abort,
  the Mac's verified proof commits, `busy` and the other reasons reach the user, and both sides
  derive the vectors' commitment, keys and code.
- `BridgeBrowserTest` — only a Mac advertising both this protocol version and the pairing flag is a
  target; none, one and several found lead to the hint, the pairing and the pick.
- `CryptoVectorsTest`, `BleFrameVectorsTest`, `BridgeMessageVectorsTest` — the primitives match
  their RFC vectors and refuse a tampered tag or a small-order key, the frames and the messages
  match the shared vectors, a rejected frame fails for its stated reason, a body nested past
  64 levels is malformed, the replay window decides every shared case as expected, and the sequence
  number stops at its limit.
- `L2capChannelTest`, `L2capVectorsTest` — the channel keys, records and transcripts match the
  shared vectors, a low-order key aborts the handshake, a record from another pairing fails
  authentication, an oversized or truncated record is fatal, and a silent Mac is given up on with
  the channel closed.
- `BridgeCarriersTest`, `L2capDialTest`, `SendToMacCarriersTest` — TCP goes first unless Bluetooth
  carried the last connection, the memory goes with the window, no route means no Bluetooth
  attempt, a pin mismatch outranks other failures, a dial cancelled mid-handshake or mid-connect
  closes its socket, and *Send to Mac* reports the Mac unreachable only when neither carrier took
  the text.
- `BridgeReplayGuardTest`, `GattSenderTest` — a frame arriving over GATT and over the session at
  once is accepted exactly once, one overtaken on the other path is still accepted once, a frame
  that fails the AEAD records nothing, a frame for a key without its own sequence state is dropped,
  and concurrent sends leave in sequence order.
- `PresenceMachineTest`, `GattPingsTest` — a bare GATT connection never counts as a link to the Mac
  nor holds it present past the debounce, only a frame from the Mac that opened over a connection
  that is up links it, the link ends with that connection, and the phone pings after every
  subscription and at every session start.
- `MirrorFilterVectorsTest`, `MirrorReadTest`, `ClipboardHoldTest` — the mirror filter decides as
  the shared table says, excluded apps and secret notifications included, the lock screen's view is
  resolved as the lock screen resolves it, a redacted notification goes as its public version or as
  the app's name over the hidden text, and clipboard text respects the size cap in UTF-8 bytes,
  keeps its sensitivity while it waits behind the keyguard, is replaced by a newer clip, and is
  dropped once its age outgrows the limit.
- `SessionLoopbackTest`, `GattWriteTimeoutTest` — one session runs end to end in-process over
  in-memory carriers: a closing cancels the notification the set listed and is never sent back, a
  closing for a replaced post is ignored and comes again at the new revision, a reply is answered
  with `reply-ok` or `reply-error`, a reply to a key never mirrored reaches nothing and is answered
  exactly like one to a key that is gone, a clip that waited keeps its age, and a visit stays open
  while a frame trickles in byte by byte; a GATT write the stack never answers gives up after five
  seconds.
- `MirrorCommandsTest` — a closing or a reply, a `reply-text` included, acts only on a key the
  ledger holds, before the first set nothing does, and in the companion window a notification the
  filter keeps back can be neither answered nor closed.
- `BridgeSpecParityTest` — the protocol version, message and frame types, labels, reasons and UUIDs
  in the spec match the code.
- `VaultVectorsTest`, `VaultReaderTest`, `VaultArchiveTest` — every shared vector opens to exactly
  its entries, read back through random access, and every negative one fails with its category, a
  cut file with a wrong credential also in the order the phone checks a pipe, a length of more than
  2^32 segments or without a segment layout fails before any crypto, every file of every vector
  reads the same at any offset and in pieces that cross segment boundaries, empty reads and empty
  files included, a segment changed after the index pass fails its read as corrupt and is never
  cached, a damaged segment outranks a breach of the profile, the cache keeps at most its capacity
  and wipes every segment that leaves it, the archive indexes the same however it is cut into
  blocks, an archive that breaks the format's profile is refused, and more entries than the caller's
  limit, implied directories included, end the index pass in the segment that holds one too many.
- `SafeVaultTest`, `SafeAutoLockTest`, `SafeCopiesTest` — nothing is set up until a file is chosen,
  without a kept key the password is asked for before anything is read, a wrong password keeps
  nothing and copies nothing, a key of another vault or of a changed password asks for the password
  without a prompt, a lost or undecodable key falls back to the password, a password unlock keeps
  the key it sealed only once the file opened, so a damaged file or a lock during the prompt leaves
  the key kept before, a lost grant asks for the file again, a damaged file, a cut file or a broken
  archive opens nothing and leaves no copy, a file cut short is refused before anything is copied
  when the descriptor states its length, every negative vector ends in its category's state —
  exactly that with the descriptor's length, its alternative allowed for a pipe, whose size the
  provider's column does not stand in for — a file of unknown length is copied all the same, a lock
  or forgetting during the copy or as the index pass starts stops the unlock at once and frees the
  copy, a lock right after the session opened ends the unlock locked, a vault the storage has no
  room for says so and leaves nothing behind, as does a provider that fails or an unlock that is
  cancelled during the copy, the copy keeps no name and the session reads it rather than the
  original, the vault locks once its time since the unlock has passed and only then, the timer locks
  it even when its wait ends a millisecond short of the limit, a shorter limit applies to the open
  session, and locking, expiring and forgetting close the copy, forgetting also releasing the file
  and deleting the key. Every unlock draws a new document token, which a changed limit keeps; a
  descriptor reads only until the current limit of the session that opened it, then fails and asks
  once for the lock without taking it itself, and reads nothing once its session is locked, in a
  later unlock neither. The `vault_unlocked` condition reads unlocked until the limit, and one still
  collected turns false at the limit by itself, without locking the vault, and follows a changed
  limit.
- `SafeManifestTest`, `SafeDocumentsTest` — the provider is declared disabled and reachable directly
  only by holders of `MANAGE_DOCUMENTS`, its root offers nothing but local read-only browsing, a
  document id maps onto exactly one archive path within its unlock, implied directories included,
  and carries a number rather than any part of the path, an id that is none, a number in another
  form, or one of an earlier unlock, is no document, a token is 128 random bits in hex, a document's
  path runs from the root through every directory above it, and a read never runs past the end of
  its file: one at or past it, however far, or of no bytes returns nothing without touching the
  content, and a negative offset or size is refused.
- `ShadeLinkTest` — the TV's notification listener is bound only while a screen is started and
  released when the last one stops, a binding nobody wants is released at once and reads nothing, a
  callback after the release or from another instance is ignored, and revoked access clears the
  list.
- `ManageChannelTest`, `ManageConnectionTest`, `PairKeyCacheTest`, `TvConfigTest`, `PinGateTest`,
  `PairingOfferTest` — the phone channel opens only under a paired phone's key or the code's secret,
  each in its own kind of connection, and both sides derive one pair key; its salt and records are
  byte for byte those of the bridge's L2CAP vectors, and its record and pair keys match known
  answers worked out apart from this code for its own labels; a handshake trickled in a byte at a
  time is cut off at its deadline while a session past its `hello` is not; a tampered or reordered
  record and a malformed frame end the connection, a frame nested too deep among them, while a scene
  as deep as a scenario file still fits; an answer repeats only a primitive `id`; the code's secret
  pairs once, a full profile turns a phone away without using the code up, and a phone removed on
  the TV is refused from then on, one removed between its handshake and its `hello` included, and a
  load of the pair keys that a removal or a stop overtook is never cached; a write over an older
  version, or with a member of the wrong type, an accent off the palette or a scene the validator
  turns down, or a key over 200 characters, changes nothing and says why; a key arrives sealed and
  is never read back, and its rejection by the API moves no version; the PIN is salted, five wrong
  tries lock it with a growing wait that runs on the time since boot and that a reboot restarts
  rather than ends, and a lost Keystore key reads as unreadable, not as wrong; and the code's URI
  and its QR code read back whole.
- `PairingOfferTest` (phone), `TvLinkTest`, `TvSyncFlowTest`, `TvStateCodecTest`,
  `TvSceneDraftTest`, `QrDecoderTest`, `TvDiscoveryTest` — a code of another scheme, version, port
  or secret, a host name or an address outside the private and link-local ranges, a field given
  twice, a broken escape or an oversized code is refused, and its names lose control and direction
  characters, as does every text of a TV's state it shows, while its identifiers come through as
  sent; a TV found on the network is tried only at a port that can exist; the phone pairs and opens
  sessions against a TV built from the shared handshake over loopback, derives the TV's pair key,
  and reads a TV that knows none of its keys as rejected, another version — its `bye` or its `hello`
  — as a mismatch and a closed port as unreachable; its first bytes and its first record are those
  of the bridge's L2CAP vectors; one contact puts the edits over the version they were made on, with
  a waiting key only, a conflict or a refusal drops them and reads the TV again, and edits the
  phone's own check turns down are never sent and stay; a TV's state of the wrong shape is left out
  rather than thrown; a scene made in the editor passes the shared scene reader, and one with a
  condition a TV cannot measure is no scene; a camera frame with the code reads back as the offer,
  and one of impossible geometry as nothing.
- `WatchNextRowsTest`, `ContinueLaunchTest` — a Watch Next row's artwork is kept only as a server or
  provider address, rows repeating a key collapse into one, and a link that does not parse or start,
  a `file:` one included, falls back to the app or is reported, never thrown.
- `NewsApiTest`, `NewsRefreshTest`, `NewsTextTest`, `NewsKeyTest` — the key goes to its provider's
  host in its own header with the documented parameters, error statuses map to what they mean for
  the refresh, an answer past the 4 MiB cap is a failure worth retrying, a show's pictures are kept
  only as web addresses, a title's link is followed only when it is `https:`, a redirect is not
  followed, a key with whitespace, a control character or anything but ASCII is no key, and a key no
  header can carry is rejected without a request, while no other failure is taken for a rejected
  key.
- `TvImageLoaderTest` — the image client's timeouts and size limit are set, and a picture whose body
  declares or streams more than 8 MiB fails as an `IOException`.
- `ScreenFeaturesKeyTest`, `KeyUnneededTest`, `FeatureSwitchesTest` — switching YouTube resume
  detection off deletes the adb key with its last connection unless *Allow it with USB debugging*
  still waits on it, and then deletes it once that Allow gets through or the home switch drops it,
  while a failed Allow keeps it for Try again; a confirmation page left by Cancel, Back, Home or the
  settings closing, but not by the screen's stop, deletes only a key that never got through; a page
  that asked again keeps the key it shows, and a secondary profile deletes nothing.

Run them with `./gradlew test detekt`; CI runs them together with the release build and lint.
