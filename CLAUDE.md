# Cue: React & Act (app.cue.launcher) — instructions for AI executors

Trigger-driven Android launcher "Cue: React & Act" (its Play name and the label under its icon on
the phone and the TV; only the watch app keeps the short "Cue:"). Kotlin + Compose, applicationId
`app.cue.launcher` (phone `:app`, minSdk 37; TV `:tv`, minSdk 34; watch `:watch`, minSdk 37 for Wear
OS 7, with its pushed default face in `:watchface` and the phone↔watch protocol in `:wearcontract`).
Its feed reader "Cue: Feed & Follow" is a second launcher entry of `:app`, switched on in the
settings, with its own icon, task and process (`:reader`). GPL-3.0-or-later.

## Hard rules
- Visuals go through `designsystem` tokens only — no literal colors or dimensions in feature code.
- UI is built from the **newest Material 3 Expressive** components. The theme is already
  `MaterialExpressiveTheme` and the stable BOM's material3 1.5.0 carries the expressive set, so
  reach for the expressive element before the older one: `ToggleButton` +
  `ButtonGroupDefaults.connected*Shapes()` instead of `SegmentedButton`, `FloatingToolbar` instead
  of a hand-rolled bar, the expressive motion schemes instead of raw springs. Opting into
  `@ExperimentalMaterial3ExpressiveApi` is expected. The exception is the launcher surface itself
  (home screen, tiles, panel, drawer), which follows the project's own glass design and its tokens
  — Material components do not belong there.
- Android 17 (API 37) is the floor of the phone launcher: `:app` has minSdk and targetSdk 37, and
  nothing is kept working below it. The TV launcher's floor is Android TV 14, so `:tv` and the
  shared `:designsystem` have minSdk 34 and use no API newer than that (lint guards it). The shared
  `:engine` is plain Kotlin on the JVM without the Android SDK, so it has no Android API to call;
  its own `:engine:lint` runs with lint's default severities, and an app's lint sees it only as a
  jar. The watch launcher's floor is Wear OS 7: `:watch` has minSdk and targetSdk 37 and compiles
  against API 37.2, which Wear Compose asks for. `:watchface` is a Watch Face Format face with no
  code at all — the validator rejects any dex — and `:wearcontract`, the protocol both sides of the
  Data Layer speak, is plain Kotlin on the JVM like `:engine`. Runtime version checks have no reason
  to exist anywhere. On the TV's launcher surface the glass design is built from `tv-material`
  primitives (`Surface`, focus handling); its tokens are held to the design's `tokens.json`, kept as
  a test resource of `:tv`.
- Comments are kept to a minimum: only workarounds, traps and non-obvious contracts. No descriptive
  KDoc.
- The scenario JSON (`schemaVersion 1`) is a frozen public contract, described in
  `docs/scenario-format.md`. Adding an optional field or an enum value is additive and keeps the
  version; removing or renaming anything needs the user's approval and a `schemaVersion` bump.
- Permissions are requested just in time, never up front. A denial must never block the app — only
  the feature that needs it stops working, and it says why.
- While the home screen is not started, nothing runs that could wait for it. Whatever follows the
  system — callbacks, observers, receivers, timers, polling — lives in `ForegroundSession.run()` or
  behind `collectAsStateWithLifecycle` / `LifecycleStartEffect`, and what changed in between is
  caught up when the session starts again. A `LaunchedEffect` never collects a flow that registers
  with the system: a composition outlives `onStop`. The background entry points are the manifest
  receivers and, while a scenario, the badges or the bridge's mirroring need it, the notification
  listener — events a trigger cannot learn about later. Each is handled in one short step that reads
  only what it needs — the state a fired scenario's gate reads stays subscribed for five seconds
  after the last event and no longer; the Bluetooth and alarm receivers are switched off while no
  scenario listens, and the listener is released while nothing needs the posts. The third entry
  point is the Mac bridge's `CompanionDeviceService`: the system binds it for the paired Mac's
  presence while the bridge is on (and, measured, may keep it bound while the Mac is away), but all
  work lives in its window, which opens on the Mac's appearance and closes on the debounced absence
  — the GATT link, the presence debounce and the short content sessions die with it. Its one
  exception is a receiver of the phone's Bluetooth state, which lives as long as the system keeps
  the service bound and does nothing until Bluetooth is switched off or on: the system does not
  report the Mac again after the phone's radio restarts, so only that receiver brings the window
  back. The fourth is the vault's `SafeDocumentsProvider`, which the manifest declares disabled: it
  is enabled only from an unlock to the lock, and only the system's picker or a file manager the
  user opens wakes it; its reading thread starts with an unlock and ends with the lock, unless
  another app still holds a descriptor from the vault then — the thread stays, idle, failing every
  read, until the last one is closed — and its automatic lock keeps one one-shot timer, and only
  inside `ForegroundSession.run()` while a session is open — it fires at the session's limit and is
  armed anew when the session changes; outside `run()` the expiry is checked lazily, when `run()`
  starts, on every call of the provider and before every read of a descriptor it opened. The fifth
  is the watch link, of which a phone that never saw a watch with Cue: (`watchSeen`) runs nothing
  but what a watch's own request starts: `WatchLinkService`, bound by Google Play services only for
  a paired watch's request on a path the phone's manifest lists — the hello, which marks the watch
  seen and arms the wakes, the content request, which arms the wakes as the hello does and is
  answered with a freshly measured content, or only that the content the watch named is unchanged, a
  tap, which runs the item it names from the phone's own scenario and answers with the result, a
  place the watch read for an item that remembers it, saved as the phone's own reading would be, and
  a request for a link to the phone's screen, answered with a single-use token kept in memory for a
  minute, and a request for the Home Assistant states the watch app shows, whose entities the phone
  takes from its own scenarios that show on the watch now and reads once through the tiles' own
  gateway, three requests a second at most, answering within 2 s with what it knows while a slower
  read runs on in the process for 8 s at most, so that the next request finds its value — or for a
  change of the `cue_watch` capability, each one short step that reads only what it answers, done
  before the callback returns or its answer's task completes, and unbound about 1.5 s later;
  `WatchOpenActivity`, which the phone's Wear OS app opens for that link at the user's tap on the
  watch, spends the token at once, asks a locked phone for an unlock and runs the item only once
  resumed, its work finishing in the process scope; and the watch's wakes, which `WatchWakes` arms
  only while a watch with Cue: is reachable — it answered the home screen's hello, which the session
  sends only while a watch scenario needs a wake and at most once in 15 minutes for the same wakes,
  sent its own hello or content request, or its capability came — and a watch scenario reads the
  state, and disarms on the first wake that finds no reachable watch with Cue:, the Data Layer's
  answer kept for a minute and giving way to the watch's own word that comes while it is asked, when
  the last scenario that needs one goes, when its permission is gone and when the capability goes,
  while an answer that does not come leaves them as they are: `WatchBluetoothReceiver`, declared
  disabled, for `bt_connected`, which returns before building anything for a device no such
  condition names; the notification listener held for the watch, for Do Not Disturb through
  `onInterruptionFilterChanged`; and `WatchCalendarJob`, a JobScheduler content-URI trigger on the
  calendar that schedules itself again as each run ends, before it finishes. Each wake is one short
  step that puts the watch's content; every other step that can change what the watch shows — the
  listener's events, the receivers, the bridge's window — puts it as its last part, the window's
  last one before its service's `onDestroy` returns; the listener's updates of a notification a
  watch scenario already shows put at most one content in ten seconds, while a new one, a removal,
  Do Not Disturb and the replay go at once, the wait for the next update ending with the listener's
  binding; a put is urgent only when the watch's widget would draw something else or the watch asked
  anything within the last minute, and one that only moved the horizon goes again only once the
  watch would take it; and `ForegroundSession.run()` follows the content's inputs while the home
  screen is started. On the watch the same holds for the watch app's own entry points, each one
  short step: the Cue: widget's render, which reads the stored content, what was learnt about the
  phone's app and, in one query, whether a phone is in range; the Data Layer listener,
  `WatchListenerService`, bound for the phone's hello at `/cue/hello`, a content it puts at
  `/cue/content` and a change of its `cue_phone` capability. The widget's tap only starts the app at
  its first card, and everything else the app does lives behind `LifecycleStartEffect`: it looks for
  the phone, and asks it every few seconds for the Home Assistant states of the cards on its screen,
  only while it is started and its screen is on — a receiver of the screen going off and on,
  registered only while it is started, tells — and `PlaceActivity`, which only the app starts, reads
  fresh location fixes, for 30 s at most and until one is precise enough, only while it is in front
  and gives them up when it stops. A widget render asked for while the app's launch animation runs
  waits for its end, 1.5 s at most, and one still pending when the app dies goes at its next start.
  The one user-started exception is the Home Assistant sign-in, whose loopback server waits behind
  the browser until its own timeout. The reader, Cue: Feed & Follow, adds no sixth entry point: its
  process, `:reader`, fetches only while its screen is started and then holds nothing — no
  connection, WebView, binding, receiver, job or timer but one. Away from its screen only the
  launcher starts it, through the unexported `ReaderConfigProvider`, for a backup's export, a
  restore or switching the reader off, each one short step waited for 5 s at most, and never for an
  export or switching off when the reader never ran. The one timer is its self-exit: once Chromium
  has started in the process — a website tab, or the website data a restore or switching off clears
  — `ReaderProcessExit` ends it 8 s after the last screen stop or bridge call, waiting while a call
  runs or a restore's leftover work is held (`hold()`, 60 s at most), and never while the reader's
  task is visible. The TV launcher, beside its daily News job while a usable key is stored, has
  three more, and none while both switches are off: the home switch's accessibility service,
  `CueHomeService`, bound by the system whenever it is enabled in the TV's accessibility settings —
  past the launcher's confirmation page or there directly — which holds one receiver, of the screen
  going off and the screensaver starting and stopping, while bound, and acts only once the user has
  confirmed that page, and then only on Home, on Back on the Assistant's results and on Google TV's
  home coming to the front; for YouTube resume detection, only while the user has switched it on
  past its confirmation page, the helper — a separate process under the shell's uid, started over
  the TV's own adb, one per device and package and owned by the main profile, which ends when its
  binder is told to stop or by itself once nothing needs it — with its `HelperProvider`, each call
  one short step admitted for the shell's uid alone, and `HelperBootReceiver`, enabled only while
  the switch is on in the main profile; and short loopback connections to the TV's adbd, only from
  the user's Confirm, Try again or Allow it with USB debugging, from a start of the main profile's
  home screen that brings the helper back or keeps the authorization from lapsing, from its settings
  page showing while YouTube is on and neither the link nor the helper is known, from a previous
  build's helper saying hello after an update, which starts this build's own, and from the boot
  worker that receiver enqueues. `scripts/background-audit.sh` checks this on an emulator, with no
  watch wake armed, or with `--watch` exactly the armed ones, with `--watch-app` the watch app on a
  watch emulator, with `--reader` the reader's process, after it was left and after a backup export,
  and with `--tv` the TV launcher on a TV emulator, with both switches off, or with `--switches-on`
  reporting their exceptions.

## Language
- Everything written by hand is in English: code, identifiers, comments, commit messages, README,
  CONTRIBUTING, test names and assertion messages.
- User-facing text is the exception. It never gets hardcoded in Compose — it lives in resources and
  in **two** locales. Every new or changed string goes into both
  `app/src/main/res/values/strings.xml` (English, default) and `values-cs/strings.xml` (Czech),
  under the same key. Czech has more plural quantity items, so the two files are not the same
  length; that is fine, missing keys are not.

## Documentation
Two prose documents, split by reader, and one reference beside them. `README.md` is the user
documentation, ordered from the general to the specific: what Cue: React & Act is and how it works;
then the phone — its screens, the settings, scenarios with the catalogs of conditions, content and
actions, the Home Assistant setup, the Mac bridge, the vault, the reader, the examples and the AI
chat; then the TV and the watch; then the reference parts (backups, permissions, battery, privacy)
and last download, roadmap and contributing. It is written for someone using the phone: plain words,
the labels the app shows, and a short example wherever a description alone would not make the point;
how the code achieves it stays out. `CONTRIBUTING.md` is the contributor documentation: getting
started, the rules above in human terms, the project's structure with an index of where everything
is, the debug-only hooks and the helper tools under `build/`, working on each part — the watch, its
face, the TV, the Mac bridge, the vault and the reader, with their emulators' traps — tests and CI,
translations, the build-change table, release and baseline profile. `docs/scenario-format.md` is the
reference of the scenario JSON — every field, the notification value rules, the envelopes and the
import checks; the README links to it rather than repeating it.

Prose names the products in full, so they never blur: the launcher is "Cue: React & Act", its feed
reader "Cue: Feed & Follow", or "the reader" for short, the Mac app of the bridge "Cue: Relay &
Reply", the Mac app of the vault "Cue: Vault & View (for Google Drive)", or "Cue Vault" for short. A
bare "Cue:" stays only where it quotes what a screen shows — the watch app's label, the Mac's menu,
*Do Not Disturb (Cue:)*, the blueprint's title — and where it stands for the name they share, as in
`NOTICE`.

**Every change ends with a review of both**, in this order:
1. Does the change touch something either file already describes? Then update that passage — a
   behaviour change is not finished until the README matches it, a change to the build, the checks
   or the rules not until CONTRIBUTING does, and a change to the scenario JSON not until
   `docs/scenario-format.md` does.
2. Does it not? Then judge whether it belongs in one of them: anything a user has to know, set up
   or work around goes into the README, anything a contributor has to know goes into CONTRIBUTING,
   internal refactors go into neither. If it belongs, write it in and say in the handover what was
   added and where.

Prose in every `.md` file here is hard-wrapped at **100 characters** — counted in characters, not
bytes, so an em dash costs one. Tables, fenced blocks and ASCII diagrams stay on one line however
long they get, and a wrap never lands inside a `code span` or a `[link](target)`, nor leaves a line
starting with `- `, `+ `, `1. `, `#` or `>`, which Markdown would read as a list, a heading or a
quote. Editing a sentence in the middle of a paragraph means **re-wrapping that whole paragraph**;
appending to the line you happened to touch is what leaves 300-character lines behind.

Three files sit outside those two: `SECURITY.md` (how to report a vulnerability, plus the security
model in brief), `docs/security.md` (the security model: each area's mechanism and its accepted
risks) and `PRIVACY.md` (the store-facing privacy policy — no telemetry, on-device processing only).
A change that alters a security mechanism, an entry point, a data flow or an accepted risk updates
`SECURITY.md` and `docs/security.md` where they describe it, and one that alters a data flow
`PRIVACY.md` names updates that too; a small guard that hardens a mechanism already described needs
neither. Licensing lives in `LICENSE` (GPL text, unchanged), `NOTICE` (GPL-3.0-or-later notice, the
section 7 terms on marking and on trademark rights to the name and icon, the additional permission
to link Google Play services' client libraries, third-party material) and `LICENSES/`; a new bundled
asset or library license goes into `NOTICE`, `LICENSES/` and the phone and TV launchers'
`LicenseNotice` lists, which their two `LicenseNoticesTest`s check. The watch launcher packages the
same texts (`cue.license-assets`) so they travel with its APK, but has no screen that lists them
yet, and so no list to update.

## Build
```bash
./gradlew assembleDebug      # APK: app/build/outputs/apk/debug/
./gradlew :app:installDebug  # install the phone APK on every connected device (prompts, see below)
./gradlew test detekt        # before handing work over
./gradlew verifyDebugScreenshots  # and this, when the look of the launcher or the reader changed
```
Verification screenshots from the emulator belong in `build/shots/`, never in `/tmp`.

## Running commands
Bash runs in the Claude Code sandbox and needs no approval there; `.claude/settings.json` adds what
is specific to this project.
- `./gradlew`, `adb` and `emulator` run outside the sandbox: the Gradle daemon and the adb server
  talk over localhost, which the sandbox blocks. Run `./gradlew` as a call of its own, made of task
  names and only `--tests "<pattern>"`, `--console=plain`, `--continue`, `--offline`,
  `--stacktrace`, `--rerun-tasks`, `--no-configuration-cache` or `--status` —
  `.claude/hooks/gradle-allow.sh` approves exactly that. A pipe, `&&`, `cd`, a redirect, another
  flag or an unquoted `*` makes it prompt, or keeps it in the sandbox, where it fails.
- Tasks that install, uninstall or run on a device (`installDebug`, `connected…`, the baseline
  profile) always prompt, because they reach the user's daily phone too. Install on the emulator
  with `adb -e install -r app/build/outputs/apk/debug/app-debug.apk`: `adb -e` runs without a
  prompt, anything aimed at the phone asks, and so do `adb pull`, `push`, `forward` and `reverse`.
  With two emulators side by side — a phone and a watch, or a phone and a TV — `adb -e` finds more
  than one and fails; name each with `adb -s emulator-NNNN` instead, which the project's settings
  let through without a prompt as well, with the serial from `adb devices`.
- Sandboxed commands cannot write what Gradle executes — `app/src`, `baselineprofile/`,
  `designsystem/src`, `engine/src`, `tv/src`, `watch/src`, `watchface/src`, `watchface/design`,
  `wearcontract/src`, `build-logic/`, the `*.gradle.kts` files (`watch/`, `watchface/` and
  `wearcontract/` have theirs), `gradle/`, `gradle.properties`, `local.properties`, `.gradle/`,
  `config/` — so nothing can plant code that the unsandboxed Gradle then runs. Change these files
  with Edit/Write; a git command that rewrites them (`checkout`, `stash`, `rebase`) needs an
  unsandboxed retry.
- Inside the sandbox `keystore.properties` and the user's key directories are unreadable, and `ps`,
  `kill` and localhost connections are blocked.

Test scenarios: `fixtures/scenarios/*.json`. Commits: Conventional Commits, in English.

`ha/launcher_event.yaml` and its Czech twin `ha/launcher_event.cs.yaml` are packaged into the APK
straight from the repo root, so both blueprints, the manifest receiver and `HA_EVENT_ACTION` have to
keep matching — `HaEventContractTest` fails if they drift apart, if the two blueprints differ in
anything but their text, and it also checks that the README still documents both. A change to the
blueprint goes into both files.

## Peer projects
Two macOS apps work with this one, each in a repo of its own. The macOS side of the bridge is the
Bridge repo, [cue-bridge](https://github.com/jaroslav-sazma/cue-bridge), checked out at
`../../MacOS/Bridge` from this one — the menu-bar app "Cue: Relay & Reply", bundle id
`app.cue.bridge`. The `main` branches of both repos pair, both at `bridgeProtocolVersion 1`. The
vault's Mac side is the Vault repo, [cue-vault](https://github.com/jaroslav-sazma/cue-vault),
checked out at `../../MacOS/Vault` — the Dock app "Cue: Vault & View (for Google Drive)",
"Cue Vault" for short, bundle id `app.cue.vault`, which creates and writes the `.cuevault` file this
side only reads and exports its document type as `app.cue.vault.container`.
- Build this side with `./gradlew assembleDebug` and install it on the emulator with
  `adb -e install -r app/build/outputs/apk/debug/app-debug.apk` — never on the owner's Pixel
  unasked.
- Build the bridge peer from the Bridge repo root with
  `xcodebuild -scheme Bridge -configuration Debug -derivedDataPath build build`, run with the
  sandbox off, a step the user approves: inside the sandbox the Swift macro plugin server fails and
  so does every build. Launching the built app binds ports, so it is an unsandboxed step the user
  approves, or the tester starts it; never enable local binding in the sandbox settings.
- The canonical protocol spec `docs/bridge-protocol.md` with its shared test vectors in
  `fixtures/bridge/` lives here, in the launcher repo, and is CC0-1.0, not GPL (`NOTICE`). The
  Bridge repo never restates the spec. It vendors an identical copy of the JSON files of
  `fixtures/bridge/`, not their README, in its own `fixtures/bridge/`, which its tests read by
  default (`BRIDGE_VECTORS_DIR` overrides it), and a parity test fails on any byte that differs from
  this repo's copy while the two checkouts sit side by side. Vectors change here only;
  `tools/sync-vectors.sh` in the Bridge repo then copies them over, and the copy goes into the
  Bridge half of the change. A protocol change lands as a pair of commits, one in each repo,
  carrying the same version.
- The vault format spec `docs/vault-format.md`, its reference script `scripts/cuevault.py` and its
  shared vectors in `fixtures/vault/` live here as well, also CC0-1.0, and the Vault repo never
  restates the spec. It vendors an identical copy of `vectors.json` and the `*.cuevault` files, not
  their README, in its own `fixtures/vault/`, and its parity test fails on any byte that differs
  from this repo's copy while the two checkouts sit side by side. Vectors change here only, through
  `scripts/cuevault.py vectors`, then `--check`; `tools/sync-vectors.sh` in the Vault repo then
  copies them over, and the copy goes into the Vault half of the change. A format change lands as a
  pair of commits, one here and one in the Vault repo with its Swift codec, carrying the same format
  version. The Vault repo's own CLAUDE.md has its build and its rules.
- Logs: macOS `/usr/bin/log stream --level debug --predicate 'subsystem == "app.cue.bridge"'` —
  zsh shadows `log` with a builtin, and debug events never reach `log show`; Android
  `adb -e logcat -s CueBridge`.
- `bridgectl` is the Bridge debug CLI, built beside the app and present in Debug builds only: with
  the app running, `build/Build/Products/Debug/bridgectl status` in the Bridge repo prints the
  pairing, pairing mode, listener, Bonjour, Bluetooth, the published L2CAP channel with its PSM,
  the connection with its carrier (`tcp` or `l2cap`) and the last state-sync, and exits non-zero
  when no Debug app answers.
- End-to-end smoke: build both, install this side on the emulator, and have the owner start the
  Bridge app (the sandbox blocks `open`) and choose **Pair Phone…**. The emulator has neither
  Bluetooth nor the Mac's Bonjour, so pairing takes the debug path: in the launcher's Mac bridge
  settings turn on **Pair without Bluetooth** (the emulator reports companion-device support, so it
  starts off), keep `10.0.2.2` in the host field and enter the listener's port — shown in the Debug
  build's pairing window and by `bridgectl status`; nothing has to be set on the Mac. Tap **Pair**,
  then type the code the emulator shows into the Mac's window (the owner does, or it is read off a
  screenshot). The emulator's Wi-Fi must be on: a session dials TCP only over Wi-Fi or Ethernet.
  Verify with `bridgectl status` and both logs. Then turn the bridge off: the session ends, the
  phone's pairing is wiped, the log falls silent, and `scripts/background-audit.sh` matches a run
  with the bridge on and paired.
