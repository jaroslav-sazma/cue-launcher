# Contributing to Cue: React & Act

Thank you for looking into it. This file is for anyone who wants to build Cue: React & Act, change
it or help with a release; what the launcher does and how to use it is in the [README](README.md).

## Contents

- [Reporting bugs and security issues](#reporting-bugs-and-security-issues)
- [Getting started](#getting-started)
- [Rules the code follows](#rules-the-code-follows)
- [Project structure](#project-structure)
- [Working on each part](#working-on-each-part)
  - [Home Assistant icons on the phone](#home-assistant-icons-on-the-phone)
  - [The watch launcher](#the-watch-launcher)
  - [The watch face](#the-watch-face)
  - [The TV launcher](#the-tv-launcher)
  - [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app)
  - [The vault format and its recovery script](#the-vault-format-and-its-recovery-script)
  - [The reader](#the-reader)
- [Tests and checks](#tests-and-checks)
- [Translations](#translations)
- [Documentation](#documentation)
- [When the build changes](#when-the-build-changes)
- [Release build](#release-build)
- [Baseline profile](#baseline-profile)
- [Commits and pull requests](#commits-and-pull-requests)

---

## Reporting bugs and security issues

A **bug** goes into a GitHub issue. The quickest way there is *long-press the home screen → Launcher
settings → Scenarios → ⋮ → About → Report a bug*: it opens the form in the browser with the phone,
the Android build and the version of Cue: React & Act already filled in. By hand, the Android build
is under *Settings → About phone → Android version → Build number* and the version is in the same
About sheet. Then describe the steps that lead to it and what you expected instead. If a scenario is
involved, attach it — *Launcher settings → Backups* exports it, and the README section
[Placeholders and portability](README.md#placeholders-and-portability) says what such a file carries
before you share it. For a crash, a log helps: with the phone connected to a computer and the
launcher running, `adb logcat -d --pid=$(adb shell pidof app.cue.launcher)` prints what it wrote.

A **vulnerability** never goes into a public issue. [SECURITY.md](SECURITY.md) describes how to
report it privately and what the launcher defends against.

---

## Getting started

### Requirements

The build needs JDK 21 — Gradle fetches it by itself through the toolchain resolver
(`gradle/gradle-daemon-jvm.properties`) — and the Android SDK with `platforms;android-37.1`,
`platforms;android-37.2`, which the watch launcher compiles against, and `build-tools;37.0.0`, the
same packages CI installs. Android Studio writes the SDK's location into `local.properties` by
itself; on the command line `ANDROID_HOME` does the same.

To run what you build, the phone launcher needs Android 17 or newer, an emulator included; the TV
launcher an Android TV 14 or newer emulator or TV; and the watch launcher a Wear OS 7 emulator
paired with a phone emulator, as [The emulator pair](#the-emulator-pair) describes. The two Mac
apps that work with the launcher, Cue: Relay & Reply and Cue Vault, are built in their own
repositories, linked under [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app)
and [The vault format and its recovery script](#the-vault-format-and-its-recovery-script).

### Build and install

```bash
./gradlew assembleDebug      # APKs in app/, tv/ and watch/build/outputs/apk/debug/
./gradlew :app:installDebug  # install the phone launcher on a connected device
adb -e install -r app/build/outputs/apk/debug/app-debug.apk   # the phone launcher, on the one emulator running
adb -e install -r tv/build/outputs/apk/debug/tv-debug.apk   # the TV launcher, on a TV emulator
adb -s <watch serial> install -r watch/build/outputs/apk/debug/watch-debug.apk   # the watch launcher, with its default face
```

The debug builds have application ids of their own and install next to the release apps instead of
over them, each with its own data, settings and widgets, so a phone that runs the release launcher
every day keeps it while a debug build is tried out; either can be picked as the home app. The
phone's debug build is the package `app.cue.launcher.debug`, labelled *Cue: debug*, and the TV's is
`app.cue.launcher.tv.debug`; the watch's shares the phone's `app.cue.launcher.debug`, since the Data
Layer connects only the same package with the same key on both ends. A bare `installDebug` still
installs every APK on every connected device; name the module. With two emulators running at once —
a phone and a TV, or a phone and a watch — `adb -e` fails, since it finds more than one emulator;
this file's `adb -e` commands then take `adb -s <serial>` instead, with the serial from
`adb devices`.

### Before a pull request

Run `./gradlew test detekt lintRelease :engine:lint :wearcontract:lint` and
`./gradlew verifyDebugMergedManifest verifyReleaseMergedManifest licensee`, with
`verifyReleaseDependencyFloors` when a dependency changed, `verifyDebugScreenshots` when the look of
the phone launcher or the reader, the design system or a library that draws it did, and those of the
other checks under [Tests and checks](#tests-and-checks) that the change touches. Check both locales
as [Translations](#translations) asks, review the README and this file as
[Documentation](#documentation) describes, and write the commits and the pull request as
[Commits and pull requests](#commits-and-pull-requests) asks.

---

## Rules the code follows

These are the conventions a change is reviewed against. Most of them exist because the launcher
runs all day on someone's phone.

- **Android 17 is the floor.** `minSdk` and `targetSdk` are both 37, so a runtime version check has
  no reason to exist, and nothing is kept working below it. The watch launcher is held to the same
  API level: its floor is Wear OS 7, which is API 37 as well, and only its compile SDK differs,
  37.2, which Wear Compose asks for. The TV launcher is the one with a lower floor: Android TV 14
  (`minSdk 34`), so `:designsystem`, which it shares, uses no API newer than 34 either.
- **Visuals come from the design system.** Colours, dimensions, shapes and motion are tokens in the
  `designsystem` package; feature code uses no literal colour or size. Text takes its style from a
  `TypeSpec` token through `toTextStyle()` or from the theme's Material type scale. Only
  `designsystem/Type.kt` names a typeface — the device's own Google Sans Flex where it has one (a
  Pixel), the bundled OFL release of the same font otherwise (NOTICE), `sans-serif` as the last net.
  The bundled icon font and the monospace used for codes and secrets are the only other fonts, and
  `TypeContractTest` fails when anything else names one. The fonts are stored uncompressed in all
  three launchers' APKs (`noCompress` in their build files), so a cold start maps them rather than
  inflating them first.
- **Material 3 Expressive for the settings and dialogs.** The theme is `MaterialExpressiveTheme` on
  the stable Compose BOM, whose material3 1.5.0 carries the expressive components, so a new piece of
  UI reaches for the expressive component first — `ToggleButton` with the connected button-group
  shapes rather than `SegmentedButton`, `FloatingToolbar` rather than a hand-made bar, the
  expressive motion schemes rather than raw springs, and a button passes
  `shapes = ButtonDefaults.shapes()` so it morphs when pressed. Opting into
  `@ExperimentalMaterial3ExpressiveApi` is expected. The launcher surface itself — home screen,
  tiles, widget panel, drawer — is the exception: it follows the project's own glass design and its
  tokens, and Material components do not belong there.
- **Permissions just in time.** Nothing is requested up front. A permission is asked for at the
  moment a feature needs it, after the launcher has said what it reads and why, and a denial never
  blocks the app — only that feature stops, and it says why. In the settings screens that prompt is
  `SettingsGrantRequest`: the note on what the access is for, the message after a refusal and the
  one button that asks.
- **Nothing runs behind the home screen that could wait for it.** Whatever follows the system —
  callbacks, observers, receivers, timers, polling — lives in `ForegroundSession.run()` or behind
  `collectAsStateWithLifecycle` / `LifecycleStartEffect`, and what changed meanwhile is caught up
  when the home screen comes back. A `LaunchedEffect` never collects a flow that registers with the
  system, because a composition outlives `onStop`. The only background entry points are the manifest
  receivers and, while a scenario, the badges or the bridge's mirroring need it, the notification
  listener, each event handled in one short step, and the Mac bridge's companion service, bound by
  the system for the paired Mac's presence while the bridge is on. For as long as the system keeps
  that service bound — which it may do while the Mac is away too — it holds one receiver, of the
  Bluetooth adapter's state, because the stack reports no disconnect for the GATT link when the
  phone's Bluetooth turns off. All its other work lives in a window that opens on the Mac's
  appearance and closes on the debounced absence, and ends with it — the unlock receiver too,
  registered only while a clip from the Mac waits for a locked phone. The vault's
  `SafeDocumentsProvider` is the last one: the manifest declares it disabled, it is enabled only
  from an unlock to the lock, and only a picker or a file manager the user opens calls it; the
  thread its reads run on starts with the unlock and ends with the lock, unless another app still
  holds a descriptor from the vault then: the thread stays, idle, failing each of its reads, until
  the last such descriptor is closed. The vault's automatic lock keeps one one-shot timer, and only
  inside `ForegroundSession.run()`: while a session is open it waits for the session's limit and
  locks it then, armed anew whenever the session changes. Outside `run()` the time since the unlock
  is checked lazily, when `run()` starts, on every call of the provider and before every read of a
  descriptor it handed out, and a process that starts with the provider still enabled, left behind
  by one that died unlocked, disables it. The reader, Cue: Feed & Follow, adds no entry point that
  wakes for the system: its process, `:reader`, fetches only while its screen is started and holds
  nothing once it stops — no connection, WebView, binding or receiver. Away from its screen only the
  launcher starts it, through the unexported `ReaderConfigProvider`, for a backup's export, a
  restore or switching the reader off, each one short step waited for 5 s at most, and its one
  timer, `ReaderProcessExit`, ends the process 8 s after the last screen stop or bridge call once
  Chromium ran in it (see [The reader](#the-reader)). The watch adds the rest: Google Play services
  binds `WatchLinkService` only when a paired watch sends a request on a path the manifest lists or
  the watch app's capability changes, unbinds it about 1.5 s later, and each is handled in one short
  step — a request for the Home Assistant states the watch app shows reads them once and keeps
  nothing open; and while a watch with Cue: is connected and a watch scenario reads the state, the
  watch's wakes listed under [The phone side and the projection](#the-phone-side-and-the-projection)
  — the Bluetooth receiver, the listener's watch hold, the calendar job — each wake the phone for
  one short step that puts the watch's content and, for the job, schedules it again. A phone without
  a watch running Cue: never wakes for any of it. On the watch the widget's only code is its render,
  its tap only starts the app, and the app asks the phone for anything only while it is started, and
  holds back every render of the widget asked for meanwhile — its own once the last is half a day
  old among them — until it stops. The README section
  [Battery and background](README.md#battery-and-background) describes the result as a user sees it,
  and `scripts/background-audit.sh` checks it on the phone, in the reader's process, on the watch
  and on the TV, as [Tests and checks](#tests-and-checks) describes. The TV launcher has one
  background path of its own: the WorkManager job that refreshes the News cache once a day while a
  usable key is stored, and once more when a key is saved, each run a few requests and done.
  WorkManager starts on demand rather than at process start, and the job is cancelled with the key:
  by the settings when the key is removed, by the screen when it finds the key turned down or
  unreadable, and by the job's own next run when the key is gone any other way. Its notification
  listener is no background path: unlike the phone's, it is bound only while the home screen is
  started. `TvNotifications` asks for the binding when the screen starts and releases it when the
  screen stops, the manifest keeps the system from binding it on its own, and a binding that arrives
  while nobody wants it is released at once. Its scenes add no background path either: the scene in
  force is worked out only while the home screen is started — when it starts, on the minute ticks of
  a receiver registered meanwhile, on a change of the scenes or of a switch by hand, and at the end
  of a switch by hand, waited for exactly while the screen is on and never set as an alarm (see
  [TV scenes](#tv-scenes)). Management from a phone adds none: its listener runs only while the home
  screen is started and a phone is paired or the code page is open, owned by a
  `LifecycleStartEffect` in `ManageEffect`, and the code's secret only while that page is open and
  started; the screen's stop closes the listener, every connection and the DNS-SD advertisement. Its
  two switches each bring one exception, and only while the user has them on (see
  [TV background switches](#tv-background-switches)): the home switch's accessibility service, which
  the system binds while it is enabled in the TV's settings, reacts only to Home, to Back on the
  Assistant's results and to Google TV's home coming to the front, and holds one receiver, of the
  screen going off and the screensaver starting and stopping, while it is bound; and, for YouTube
  resume detection, the helper — a process under the shell's uid outside the launcher's, one per
  device and package, which the main profile starts over the TV's adbd and stops over its binder,
  and which ends by itself once nothing needs it — with its provider, each call one short step
  admitted for the shell's uid alone, and its boot receiver, enabled only while the switch is on in
  the main profile. Connections to adbd are short and made only by the user's **Confirm**, **Try
  again** or **Allow it with USB debugging**, by a start of the main profile's screen that brings
  the helper back or keeps the authorization from lapsing, by the settings' main page showing with
  YouTube on while neither the link nor the helper is known (`ScreenFeatures.watchFromSettings`), by
  a previous build's helper saying hello after an update, which starts this build's own, and by the
  boot worker. With both switches off, nothing of either exists.
- **The scenario format is a public contract.** `schemaVersion 1` is frozen: adding an optional
  field or an enum value is fine and keeps the version; removing or renaming anything needs the
  maintainer's agreement and a `schemaVersion` bump. Exported files people keep and share depend on
  it, and [docs/scenario-format.md](docs/scenario-format.md) describes it, so a change to the format
  updates that file too.
- **Scenario rows are upserted, never replaced.** A showing tile is the scenario's activation, whose
  row refers to the scenario's with `ON DELETE CASCADE`, so a `REPLACE`, which deletes the row
  before it inserts it, would close the tile on every save. `ScenarioDao` writes with `@Upsert`, or
  with `@Update` where a row deleted meanwhile must not come back, and only switching a scenario off
  or a change of its conditions or their match deletes the activation — decided against the stored
  row inside the save's own transaction (`ScenarioDao.save`), so an activation the engine writes
  meanwhile is never deleted on an older comparison.
- **The Home Assistant blueprint stays in step.** `ha/launcher_event.yaml` and its Czech twin
  `ha/launcher_event.cs.yaml` are packaged into the APK straight from the repository. Both
  blueprints, the manifest receiver and `HA_EVENT_ACTION` have to match, and the two blueprints may
  differ only in their text, so a change to either goes into both; `HaEventContractTest` fails
  otherwise, and also when the README no longer documents the event action and the blueprint.
- **Comments are for what the code cannot say.** A workaround, a trap or a contract that is not
  obvious gets a comment; a description of what a function does does not, and there is no
  descriptive KDoc.
- **English everywhere except the UI text.** Code, identifiers, comments, commit messages,
  documentation, test names and assertion messages are in English.

---

## Project structure

### Modules

Cue: React & Act is Kotlin and Jetpack Compose (Material 3 Expressive), built for Android 17 and
newer, in the Gradle module `:app`; the SDK levels of every module are under
[Rules the code follows](#rules-the-code-follows). Its scenario engine, the scenario model the
engine evaluates and the scenario format — the reader, the validator and the envelopes of an import
— live in `:engine`, plain Kotlin on the JVM without the Android SDK, which the TV launcher shares
for its scenes: one contract, read and checked by one parser. The design system core — tokens,
contrast, type, motion, glyphs and the theme — lives in `:designsystem`, which the phone launcher
shares with the TV and the watch launchers. The TV launcher, `:tv`, is a separate APK under the same
applicationId, built with Compose for TV for Android TV 14 and newer and released on a version line
of its own, currently TV 1.1.0. The design handoff was the owner's and is archived — its
`tokens.json` lives on as the test resource `tv/src/test/resources/design/tokens.json`, which
`TvTokensContractTest` holds the TV tokens to — and what the launcher does for its user is in the
README under [On a TV](README.md#on-a-tv).

The watch launcher is `:watch`, a third APK under the same applicationId, for Wear OS 7 and newer.
It evaluates nothing: the phone launcher does, and the watch shows what the phone sends it over the
Wear Data Layer and sends back what is tapped there. The protocol between the two — its paths, its
version and its messages — lives in `:wearcontract`, plain Kotlin on the JVM like `:engine`, which
takes one constant from it, how far the watch's replay reaches back, at compile time alone
(`compileOnly`, the constant inlined), so the TV launcher never carries it; when
`WearProtocol.VERSION` goes up and why the hello never changes is under
[When the build changes](#when-the-build-changes). The Data Layer itself comes from Google Play
services' `play-services-wearable`, the one Play services library the project links, under the
additional permission in `NOTICE`. The watch's screens are Compose for Wear OS Material 3, themed by
the watch's dynamic color or, where it has none, by the phone's dark accent and inks from
`:designsystem`. `:watchface` is the watch face the watch launcher brings as its default: a Watch
Face Format face with no code at all, which the build validates with Google's validator and packs
into each `:watch` variant together with the token the validator issues for that variant's
application id; its signing key is under [Release build](#release-build).

### Convention plugins

What the modules' build scripts have in common lives in eight convention plugins in `build-logic/`,
a build that `settings.gradle.kts` includes: `cue.jvm-target` sets the bytecode level of every
module (`CUE_JVM_TARGET`), `cue.detekt` applies detekt with `config/detekt/detekt.yml` and pins its
`jvmTarget`, `cue.junit5` runs the unit tests on JUnit Jupiter and adds its libraries,
`cue.manifest-verify` adds the merged manifest checks of the three apps' debug and release builds,
each app keeping its allowlist and what its release must not carry (`forbiddenInRelease`) in its own
build script, `cue.dependency-floors` turns an app's dependency floors into constraints and checks
that each still raises something, `cue.screenshot-verify` decides whether the phone's screenshots
match their references (see [Tests and checks](#tests-and-checks)), `cue.license-assets` packages
`LICENSE`, `NOTICE` and `LICENSES/` into the three apps' assets, where the phone's and the TV's
lists of licenses read them, and `cue.watchface` generates the watch face from `watchface/design/`
(see [The watch face](#the-watch-face)). They take their versions from `gradle/libs.versions.toml`,
as the modules do; whatever only one module needs stays in its build script. `build-logic/` has unit
tests of its own, the watch face generator's, the merged manifest check's and the screenshot
check's, which the root project's `test` runs along with every module's.

### Repository layout

| Path | Contents |
|---|---|
| `app/` | the phone launcher, Cue: React & Act; its baseline profile is generated into `app/src/release/generated/baselineProfiles/` by `:baselineprofile:app`, and `src/main/baselineProfiles/` adds by hand what no journey reaches — the watch link, the notification listener and the manifest receivers; `src/benchmark/` is what only the benchmark builds carry, the reader's seed for the baseline profile's journey (see [Baseline profile](#baseline-profile)) |
| `designsystem/` | the design system core shared by the phone, TV and watch launchers: tokens, contrast engine, type, motion, MDI glyphs, theme |
| `engine/` | the scenario engine, model and format (see [Modules](#modules)), in the packages they had in the phone launcher: `engine` (the vault reader in `engine/safe/`), the model with the TV scenes' `Scene` and the format — `ScenarioFormat`, the scenario reader, the validator and the length caps, the whole-configuration envelope — in `data.scenario`, and the few `data.calendar` and `data.ha` types it reads, the bridge's `X25519`, `Hkdf` and `ChaCha20Poly1305` in `system.bridge`, the license texts' `reflowLicense` in `system.licenses` (new with the TV launcher — the phone had it in `feature.settings`), and over them, in `system.tvmanage`, the wire of the TV configuration protocol both launchers speak — handshake, records, frames and the pairing code's `PairingOffer`; the phone launcher uses all of it, the TV launcher the model, the format and the evaluation rules for its scenes. The Compose compiler runs over it with `app/compose-stability.conf`, so the model's classes stay as stable in the phone launcher's composables as they were inside it |
| `tv/` | the TV launcher (see [Modules](#modules)); it follows `:app`'s Metro conventions — the singletons live in `di/TvGraph`, which `TvApplication` holds as `CueApplication` holds `AppGraph`, the home screen gets its sources as one unscoped `TvHomeServices`, and WorkManager builds the News worker through `TvWorkerFactory`, so the worker's class name is the job's stored key; `TvTokens` holds only the TV layer of the design system, `AccentRoles` derives the accent family from the accent each profile picks, and `TvTokensContractTest` keeps both to the design's `tokens.json` — the derived family by feeding the design's accent through the derivation, and the few values the owner overrode by its list of overrides; `continuewatching/` reads Watch Next behind `ContinueWatchingSource` for the Continue row, adds the YouTube videos the helper reports (`YoutubeProgress`, `YoutubeContinue`) and keeps those and the titles hidden from the row in a Room database of its own (schema in `tv/schemas/`), `adb/` is the minimal adb client the background switches reach the TV's own adbd with, its key in the Keystore, `helper/` the helper of YouTube resume detection that runs under the shell's uid, with the provider it reports to, its boot path and the binder link to it, `homeservice/` the home switch's accessibility service and its decisions (`HomeGuard`), `apps/` lists the TV apps and holds the dock's order rules and the Apps grid's column rules, `settings/` is the per-profile store with the Streaming Availability key sealed under a Keystore key and the TV's `LicenseNotice` list, `news/` is the News data — the Streaming Availability client, the Room cache with the titles hidden from it (schema in `tv/schemas/`), the daily WorkManager refresh and the rules, applied at read, for which titles the row shows and in which genre, `system/` the system screens the header opens (search, Google TV's profile chooser, settings) in their order of fallbacks and the minute ticks, `scenes/` the scenes — `SceneStore` keeps the documents as files read through the shared format, `SceneRules` picks the scene in force with the engine's rules over the clock and the switch by hand stored in the settings, `TvScenes` works it out while the screen collects it, and `HomeRows` with its siblings turns the winner's look into the dock, the rows, the genre and the accent — `manage/` the management from a phone — `ManageServer` and `ManageConnection` the listener and one connection of `docs/tv-config-protocol.md` over the wire shared in `:engine`, `TvConfig` the configuration a phone reads and writes, `PinGate` the parent PIN of a child's profile and `TvManage` what ties them to the screen — `notifications/` the notification listener behind the header's bell (`ShadeLink` binds it only while the screen is started) with the access screens it tries in order, and `home/` is the screen: header, hero, Continue row, dock, News row with its detail, Apps grid, the Discover page, the rows' filter cards with the filter panel (`HomeFilters`, the News row's genres derived in `NewsFeed`) and the options, profile, settings and notification panels, with `TvHomeState` moving focus between them and keeping the anchor focus returns to from the header; the glass blurs live through Haze on the header, the dock's tray and the side panels only (`home/Glass.kt`, the backdrop and the scrolling content as its two sources), and `TvAppearance` turns it opaque and every move into a jump when the animator duration scale is zero, Android TV having no reduce-transparency switch; its baseline profile is generated into `tv/src/release/generated/baselineProfiles/` by `:baselineprofile:tv`, and `src/main/baselineProfiles/` adds by hand what no journey reaches, the home switch's service |
| `watch/` | the watch launcher (see [Modules](#modules)): `datalayer/` holds the Data Layer listener, `PhoneLink`, which finds the phone and its app, and `PhoneTaps`, which sends it the taps, and `PhoneHaStates`, which asks it for the Home Assistant states, `tap/` where a tap goes and its dialogs (`TapSession`, `TapHost`), `place/` remembering the place on the watch (`PlaceActivity`, `PlaceSession`, `WatchLocator`), `home/` the app's screen — what it stands on across a recreation (`HomeModel`), the start that takes the phone's answer only after the launch animation (`StartGate`, `startPlanOf`), what each answer shows (`HomeScreen`), the following of the stack and of the live states (`HomeFollow`, `LiveFollow`) and of the screen going off (`ScreenOn`), `stack/` the entries as both draw them and the app's list of them, `widget/` the Cue: widget, a Glance Wear document whose card the host switches by its clock and whose tap opens the app, `glyph/` the MDI glyphs as vectors, looked up in the index's bytes (`GlyphIndex`); `src/debug` holds the widget's preview exporter and the in-range hook, `src/releaseHooks` the release build's twin of that hook and `src/benchmark` the benchmark builds' one, which fakes the phone (`benchmark/BenchmarkPhone`), with the seed of the baseline profile's journeys, both left out of the generated profile; `src/main/baselineProfiles/` adds by hand what no journey reaches, the widget's render and the Data Layer listener; the singletons live in `di/WatchGraph`; its baseline profile is generated into `watch/src/release/generated/baselineProfiles/` by `:baselineprofile:watch` |
| `watchface/` | the watch face `:watch` pushes as its default, Cue: Watch (see [The watch face](#the-watch-face)); `design/` is its design as data (the scene, the PNGs, the Cue Sans fonts, the reference renders and the scripts that rebuild the icons and compare screenshots); its keys are under [Release build](#release-build) |
| `wearcontract/` | the protocol between the phone and the watch over the Data Layer — paths, version, messages and their codec — plain Kotlin on the JVM; beside it the search for a place's fix both sides run (`PlaceFix.kt`), as the phone holds the watch's fix to its cut-off |
| `README.md` | the user documentation |
| `CONTRIBUTING.md` | this file: the contributor documentation |
| `docs/scenario-format.md` | the reference of the scenario JSON, `schemaVersion 1` |
| `docs/bridge-protocol.md` | the normative protocol between the launcher and the macOS bridge app, `bridgeProtocolVersion 1`; CC0-1.0, not GPL |
| `docs/tv-config-protocol.md` | the protocol by which a paired phone manages a TV profile's configuration, version 1 — the code, the handshake and records reused from the bridge's L2CAP transport, the requests and their errors; internal, GPL like the rest |
| `docs/vault-format.md` | the normative vault container format, format version 1, which Cue Vault, the launcher and `scripts/cuevault.py` implement; CC0-1.0, not GPL |
| `LICENSE`, `NOTICE`, `LICENSES/` | the GPL text; the license notice with its section 7 terms — the permission to link Google Play services among them — the CC0 dedication of the bridge and vault specs, their vectors and the vault's recovery script, and the third-party material; the license texts that material and the dedication need. All three are packaged into the phone's, the TV's and the watch's APK by the `licenseAssets` task of `cue.license-assets` and shown in the phone and TV apps, reflowed by `reflowLicense` in `:engine` |
| `art/icon/`, `fastlane/metadata/android/` | the icon master files; the store listing texts, screenshots and graphics. They are GPL files like the rest, but the GPL grants no trademark rights to the name and icon, see `NOTICE` |
| `fixtures/scenarios/` | example scenarios in the JSON contract, a TV scene among them; also used by round-trip tests |
| `fixtures/bridge/` | the bridge protocol's test vectors, CC0-1.0 like the spec; the canonical copy, see [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app) |
| `fixtures/vault/` | the vault format's test vectors, `vectors.json` and the `*.cuevault` files, CC0-1.0 like the spec; the canonical copy, see [The vault format and its recovery script](#the-vault-format-and-its-recovery-script) |
| `fixtures/reader/` | made-up feeds, pages and OPML files for the reader's tests, written for the cases they test — charsets, entities, a DOCTYPE, truncations, what servers append after the root — and holding no publisher's content; `journey/` holds the two feeds and icons the baseline profile's reader journey is seeded with, packaged into the benchmark builds only |
| `fixtures/baselineprofile/` | the whole configuration the baseline profile journeys seed the measured app with; packaged into the test APK only, not an example to import |
| `ha/launcher_event.yaml`, `ha/launcher_event.cs.yaml` | the Home Assistant blueprint in English and Czech, packaged into the APK straight from here |
| `baselineprofile/app/` | baseline profile generator for the phone launcher |
| `baselineprofile/tv/` | baseline profile generator for the TV launcher |
| `baselineprofile/watch/` | baseline profile generator and cold start benchmark for the watch launcher |
| `config/detekt/detekt.yml` | deviations from the default detekt config |
| `scripts/background-audit.sh` | emulator check that nothing needless runs while the home screen is not shown |
| `scripts/cuevault.py`, `scripts/cuevault-requirements.txt` | the vault format's reference implementation and recovery tool (`extract`, `create`, `vectors`), and its dependencies pinned with hashes; CC0-1.0, not GPL |
| `gradle/libs.versions.toml` | version catalog |
| `build-logic/` | the eight convention plugins the modules apply, an included build that reads the version catalog; see [Convention plugins](#convention-plugins) |
| `keystore.example.properties` | the template for the gitignored `keystore.properties` that signs the release build |
| `.github/workflows/ci.yml` | CI: build, lint, tests, detekt, merged manifest and license checks, screenshot tests; the vault vectors; dependency graph for Dependabot |
| `.github/ISSUE_TEMPLATE/`, `.github/pull_request_template.md` | the forms for bug reports and feature requests, and the pull request checklist; *About → Report a bug* fills the bug form's `device`, `android` and `version` fields by their ids and opens it at `REPOSITORY_URL` (`feature/scenarios/AboutLinks.kt`), which a fork points at its own repository; `AboutLinksTest` fails if an id goes missing |
| `renovate.json` | dependency and action updates, security updates labelled |
| `SECURITY.md` | how to report a vulnerability, and the security model in brief: what the launcher protects against and what it does not |
| `docs/security.md` | the maintainer's own security review: per area the mechanism and its accepted risks, and the tests that hold each claim |
| `PRIVACY.md` | the privacy policy: what the app reads, stores and sends, and to whom |
| `CLAUDE.md` | conventions for AI executors working in this repo |

### The phone launcher's architecture

The phone launcher's code lives in `app/src/main/kotlin/app/cue/launcher/`, its tests in the same
packages under `app/src/test/`. `CueApplication` holds `di/AppGraph`, the Metro dependency graph
with the app's singletons, and `MainActivity` shows the home screen and runs
`ForegroundSession.run()` while it is started. Below them:

| Package | What it holds |
|---|---|
| `feature/` | the screens: `home/` (the home screen, its tiles and folders), `panel/` (the widget page), `drawer/` (the app drawer and its search), `scenarios/` (the list, `builder/`, `edit/`, the import and the backups), `settings/` (a package per larger screen: `ha/`, `bridge/`, `safe/`, `tv/`, `watch/`), `onboarding/`, `widgets/`, `icons/`, `dragdrop/`, `lock/` (the layout lock's actions) and `reader/` (the reader's activity, screens, graph and process session, see [The reader](#the-reader)) |
| `system/` | what talks to Android: `ForegroundSession`, the one owner of the work the launcher does on its own while the home screen is started; `ActionExecutor`, where every action runs; the condition sources (`*Conditions.kt`) and the manifest receivers; and a package per integration — `notifications/`, `ha/`, `bridge/`, `safe/`, `watch/`, `tvmanage/`, `widget/`, `media/`, `iconpack/`, `aichat/`, `reader/` (the launcher's facade, the backup's bridge and the reader's Android parts) |
| `data/` | what is stored: the Room database `CueDatabase` — the layout, the widgets, the launch log, the scenarios and their activations (`scenario/`) — and the DataStore-backed settings and configurations (`settings/`, `ha/`, `bridge/`, `safe/`, `tv/`), with the keys sealed under the Keystore beside them; and in `reader/` the reader's own Room database, `ReaderDatabase` in `reader.db`, with its rules, parsers and network client, which only the reader's process opens |
| `designsystem/` | the phone's own components of the launcher surface — the glass, the cards, the app icon — over the tokens of the shared `:designsystem` |
| `di/` | `AppGraph` |

The evaluation itself — the engine, the scenario model and the format — is `:engine`, which the
phone launcher drives from `ForegroundSession` and the receivers.

### Where is what

The phone launcher's paths are relative to `app/src/main/kotlin/app/cue/launcher/`, the TV
launcher's to `tv/src/main/kotlin/app/cue/launcher/tv/`; the tests sit in the same packages under
each module's `src/test/`. The log tag is what `adb logcat -s <tag>` follows.

| Area | Code | Key classes | Tests | Log tag |
|---|---|---|---|---|
| Scenario engine, model and format | `:engine` — `engine`, `data.scenario` | `ScenarioEngine`, `ConditionMonitor`, `ScenarioFormat` | `ScenarioEngineTest` and the `*RulesTest`s in `:engine`, `ScenarioFormatTest` in `:app` | — |
| Phone home screen and background work | `feature/home/`, `feature/panel/`, `feature/drawer/`, `system/ForegroundSession.kt` | `MainActivity`, `HomeScreen`, `WidgetPanel`, `ForegroundSession` | the same packages in `app/src/test/` | `ForegroundSession`, `WidgetHost` |
| Actions | `system/ActionExecutor.kt`, `system/SystemActions.kt` | `ActionExecutor` | `ActionRoutingTest` | `ActionExecutor`, `SystemActions` |
| Notifications | `system/notifications/` | `CueNotificationListener`, `NotificationListenerLink` | `ListenerHoldTest`, `NotificationRoutingTest` | `CueNotifications` |
| Home Assistant | `system/ha/`, `data/ha/`, `system/HaEventReceiver.kt`, the blueprints in `ha/` | `HaClient`, `HaStateReader`, `HaEventReceiver` | `HaEventContractTest`, `HaStateReaderTest` | `HaClient`, `HaStates`, `HaEvent` and the other `Ha…` tags |
| Mac bridge, phone side | `system/bridge/`, `data/bridge/`, `feature/settings/bridge/` | `BridgeCompanionService`, `BridgeComponentGate` | `SessionLoopbackTest`, `BridgeSpecParityTest`, `MirrorFilterVectorsTest` | `CueBridge` |
| Vault | `:engine`'s `engine/safe/`, `system/safe/`, `data/safe/`, `feature/settings/safe/` | `SafeVault`, `SafeDocumentsProvider`, `VaultReader` | `VaultVectorsTest`, `SafeVaultTest` | `CueSafe` |
| Watch, phone side | `system/watch/`, `feature/settings/watch/`; the rules in `:engine` (`WatchSupport.kt`, `WatchQueue.kt`) | `WatchPublisher`, `WatchMirror`, `WatchLinkService`, `WatchWakes` | `WatchQueueTest`, `WatchSupportTest`, `WatchPublisherTest`, `WatchHaStatesTest` | `CueWatch`, `CueWatchPeers` |
| Reader | `feature/reader/`, `data/reader/`, `system/reader/`; the backup model and address rule in `:engine`'s `data.reader` and `ReaderCheck.kt`; `Tokens.Reader` in `:designsystem` | `ReaderActivity`, `ReaderLink`, `ReaderConfigProvider`, `ReaderLoader`, `FeedParser`, `ArticleListModel`, `ArticleLayout`, `ListMove`, `ListPlacement`, `ImageSizes`, `WebTabController`, `ReaderProcessExit` | `ReaderProcessBoundaryTest`, `ReaderStoreTest`, `FeedParserTest`, `ArticleDaysTest`, `ArticleListRulesTest`, `WebRulesTest`, `ReaderBridgeCallsTest`, `ReaderConfigFormatTest`, `ReaderSessionTest`, `ReaderExitPolicyTest` | `CueReader`, `CueReaderSeed` (the benchmark builds' seed), `CueBackupProbe` (the debug builds' export probe) |
| Phone↔watch protocol | `:wearcontract` | `WearProtocol`, `WearPaths`, `WatchContent` | `WatchContentTest` | — |
| Remembering the place | `:wearcontract`'s `PlaceFix.kt`, `system/PlaceReader.kt`, `feature/home/PlaceSearchBanner.kt`, the watch's `place/` | `FixSearch`, `searchFix`, `PlaceReader`, `WatchLocator`, `PlaceSession` | `PlaceFixTest`, `PlaceSessionTest` | `CueWatchPlace` |
| Watch app | `:watch` — `datalayer/`, `widget/`, `stack/`, `tap/`, `place/`, `home/`; the content's comparisons in `:wearcontract`'s `WatchShown.kt` | `WatchListenerService`, `CueWidget`, `TapSession`, `PlaceActivity`, `StartGate`, `HomeModel`, `LiveFollow` | `HostScheduleTest`, `StackModelTest`, `StartGateTest`, `LiveFollowTest`, `PhoneTapsTest`, `GlyphIndexTest`, `WatchShownTest` | `CueWatchLink`, `CueWatchTap`, `CueWatchHa`, `CueWatchPlace`, `CueWidget` |
| Watch face | `watchface/design/`, `build-logic/src/main/kotlin/app/cue/conventions/watchface/` | `:watchface:generateWatchFace` | the tests of `build-logic/` | — |
| TV home screen | `home/`, `apps/`, `notifications/`, `settings/` | `HomeActivity`, `TvHome`, `TvHomeState` | `DerivationMemoTest`, `TvTokensContractTest` | `CueTvHome`, `CueTvApps`, `CueTvNotifications`, `StrictMode` |
| Continue watching and YouTube | `continuewatching/`, `helper/`, `adb/` | `WatchNextSource`, `YoutubeContinue`, `HelperTracker`, `AdbLink` | `HelperTrackerOracleTest`, `ContinueMigrationTest`, `HelperClassesTest` | `CueTvWatchNext`, `CueTvYoutube`, `CueTvHelper`, `CueTvHelperLink`, `CueTvHelperBoot`, `CueTvAdb` |
| TV home switch | `homeservice/` | `CueHomeService`, `HomeGuard` | `HomeGuardTest` | `CueHomeService` |
| News and Discover | `news/` | `NewsApi`, `NewsRefresher`, `NewsRefreshWorker`, `NewsDatabase` | `NewsRefreshTest`, `NewsWorkTest` | `CueTvNews` |
| TV scenes | `scenes/`, `readSceneDocument` in `:engine` | `SceneStore`, `TvScenes`, the rules in `SceneRules.kt` | `SceneStoreTest`, `SceneRulesTest` | `CueTvScenes` |
| TV management from a phone | the TV's `manage/`; the phone's `system/tvmanage/`, `data/tv/`, `feature/settings/tv/`; the wire in `:engine`'s `system.tvmanage` | `ManageServer`, `PinGate`, `TvLink`, `TvManagement` | `ManageChannelTest`, `TvLinkTest`, `TvSyncFlowTest` | `CueTvManage` on the TV, `CueTv` on the phone |

### Debug-only hooks

The debug builds carry a few hooks that the release builds lack, each for something an emulator
cannot show by itself. The files are written into the app's own `files/` with `run-as`.

| Hook | App | What it does | Described under |
|---|---|---|---|
| `files/debug_phone_in_range` | watch | the widget and the app take a phone as present, for an emulator paired with none | [The watch widget](#the-watch-widget) |
| `WidgetPreviewReceiver` | watch | draws the stored content on the widget, or renders the picker's previews into `files/previews/` | [The watch widget](#the-watch-widget) |
| `BridgeFixtureReceiver` and the debug section of the Mac bridge screen | phone | post the fixture notifications the bridge mirrors; the receiver requires `android.permission.DUMP` | [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app) |
| `ReaderProbeReceiver` | phone | in the reader's process, what the JVM tests cannot do: the platform's parser and SQLite, the real network and WebView, the stored sources and tabs, the list's pictures and big cards; requires `android.permission.DUMP` | [The reader](#the-reader) |
| `BackupExportProbeReceiver` | phone | reads a backup export as *Backups* does, the reader's bridge included, and writes nothing, for the background audit; requires `android.permission.DUMP` | [The reader](#the-reader) |
| **Pair without Bluetooth** | phone | pairs the bridge with the Mac at `10.0.2.2` over the network alone | [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app) |
| `files/news-host.txt` | TV | sends the News refresh to a mock's base URL, with plain HTTP to `10.0.2.2` allowed | [News and Discover](#news-and-discover) |
| `files/fake-inputs.txt` | TV | fake inputs in place of the TV's list, for the Inputs row | [Inputs](#inputs) |
| `files/youtube-target.txt` | TV | a package the helper follows in YouTube's place | [TV background switches](#tv-background-switches) |
| `files/manage-pairing.txt` | TV | written by the launcher: the pairing code's URI while *Manage from phone* is open | [TV management from a phone](#tv-management-from-a-phone) |
| the shell's Watch Next rows | TV | visible to the debug build only, with a "Shell" badge | [Continue watching](#continue-watching) |
| `StrictMode` | TV | logs any disk or network access on the main thread | [TV performance](#tv-performance) |

### Helper tools under build/

Some tools for trying things out on an emulator live under `build/`, out of git like the rest of
it, so a fresh clone has none of them: when one is missing, it is written anew from what its
section says it has to do. Those that bind a port run outside the sandbox.

| Tool | What it is | Described under |
|---|---|---|
| `build/mock-ha/server.mjs` | a mock Home Assistant in Node | [Taps and the place](#taps-and-the-place) |
| `build/mock-sa/server.mjs` | a mock of the Streaming Availability API in Node | [News and Discover](#news-and-discover) |
| `build/uinput/cmds.jsonl` | the growing command file the TV's `uinput` shell command reads: a remote's keys | [Keys from a remote](#keys-from-a-remote) |
| `build/tv-seed/services.sh` with `services/Seed.java` | placeholder streaming apps that write Watch Next rows of their own | [Continue watching](#continue-watching) |
| `build/tv-seed/notify.sh` with `notify/Notify.java` | an instrumentation that posts the notifications the shell cannot | [The bell](#the-bell) |
| `build/tv-seed/ytstub.sh` with `ytstub/` | a stand-in for YouTube that logs and plays as YouTube does | [TV background switches](#tv-background-switches) |
| `build/tv-seed/stress.sh`, `suite.sh`, `cpu.sh`, `cold.sh` | the TV's stress set and its measurements | [TV performance](#tv-performance) |
| `build/watch-perf/app.sh`, `widget.sh` with `framestats.py` | the watch app's cold starts and scrolling, and what the Cue: widget costs the carousel | [Watch performance](#watch-performance) |
| `build/watch-perf/launch.sh`, `back-redraw.sh` | the launch animation from the widget and the way back to the face, each with a widget render around it | [Watch performance](#watch-performance) |
| `build/watch-skeleton/suite.sh` with `setup.sh`, `opens.sh`, `scroll.sh`, `idle.sh`, `report.py`; `summary.py`; `taps.sh` | the openings from the widget with the made-up phone's delay, traced or not, the scroll with live Home Assistant states and the stack left open with them, the medians over runs of one label, and taps all over the widget | [Watch performance](#watch-performance) |
| `build/tv-manage/client.py` | a development client of the TV configuration protocol, run in `build/cuevault-venv` | [TV management from a phone](#tv-management-from-a-phone) |
| `build/cuevault-venv` | the venv of the vault format's reference script | [The vault format and its recovery script](#the-vault-format-and-its-recovery-script) |

---

## Working on each part

Each part below has its design notes, the traps of its emulator and the commands that try it out.
Its paths are relative as under [Where is what](#where-is-what).

### Home Assistant icons on the phone

A Home Assistant button without an icon of its own draws the glyph Home Assistant's frontend would:
`haStateGlyphs` in `:engine`'s `HaIconTable.kt` follows the frontend's order over the table that
`frontend/get_icons` returns (`HaIconReader`, stored as `ha_icons.json` in `noBackupFilesDir`) and
the entity's `device_class` and `icon` attributes. Those two are configuration, not state, so
`HaIconAttributeStore` keeps them beside the table in `ha_icon_attributes.json` under the instance's
digest, but only for the entities a reader names as icon entities: `HaStateReader.read` takes
`iconEntities`, which the tiles pass through `observeTileStates` (the engine's `haGlyphRefs`) and
`WatchHaStates` as the glyph entities of the cards it answers, while a condition's read, the event
gate's included, passes none. The digest is taken before the read goes out and `remember` drops an
answer read under another one; read under another instance or none, the file goes, removing the
connection on the Home Assistant screen deletes it, and each write drops the entities no scenario
draws a Home Assistant glyph for any more. A write goes to disk under `NonCancellable` before the
readers see it. States are never stored. Whether a glyph can change with the state at all is one
pure rule, `haGlyphFollowsState` in `HaGlyphRules.kt`: a domain that only runs (`STATELESS_DOMAINS`)
or an `icon` attribute never does, a table that does not cover the domain or attributes not known
yet may, and otherwise the whole lists of glyphs the table gives for every state it names, and for
none, are compared, since the font may lack the first. A script is in `STATELESS_DOMAINS` although a
running one draws `script-text-play` on the phone: it is drawn at once and changes when the state
lands. `haItemGlyphFollowsState` adds that an icon the user or the event chose never follows.

The tiles read through `HaStateSource.observeTileStates`, whose `HaTileStates` tells an entity still
awaited in this collection (`pending`) from one Home Assistant answered without a state
(`unavailable`, with `unavailable` or `unknown`), which `values` leaves out, so the texts resolve as
before. The engine's queue keeps one collection for as long as the entities it follows stay the same
(`flatMapLatestBy` in `ScenarioEngine.kt`), so an activation that changes none of them does not
restart the reading. `HaStateReader` marks pending every entity without a fresh answer while Home
Assistant is set up, and empties the set when the read lands, fails or passes `PENDING_MILLIS`
(3 s); a read that lands later still replaces the neutral glyph. The queue entry carries `haPending`
and `haUnavailable`: a pending entity whose glyph follows the state draws `GlyphPlaceholder`
(`feature/home/TemplateGlyphPlaceholder.kt`, sized and timed by `Tokens.GlyphPlaceholder`) inside
the unchanged chip, an unavailable one the table's glyph for that state at
`Tokens.Template.DISABLED_CONTENT_OPACITY`, as the frontend draws it in `--state-unavailable-color`,
with *Unavailable* as the chip's state description, since grey alone tells TalkBack nothing, and a
settled entity without either `mdi:home-assistant`. The placeholder carries the glyph's content
description, so an icon-only chip keeps its name while it waits. The glyph's ink animates with the
motion scheme's default effects, so an accent read after the glyph fades in. The builder's preview
passes neither set and never waits. `HaGlyphRulesTest`, `HaStateReaderTest`,
`HaIconAttributeStoreTest` and `TemplateContentTest` pin it. To see the placeholder on the emulator,
start the mock in `build/mock-ha` with `STATES_DELAY=4000`, which holds every state read back four
seconds.

### The watch launcher

#### The phone side and the projection

What a scenario may show on the watch is one pure rule in `:engine`, `watchSupport` in
`WatchSupport.kt`, which the import — a pasted AI answer included — and the builder both go through,
together with `watchRun`, where a tap on the watch runs each action. `watchProjection` in
`WatchQueue.kt` is what the phone sends: when it was made, the end of its 48-hour horizon, and the
watch's entries in the queue order, with their texts filled in — a live `{ha:…}` state as `–`
(`WATCH_LIVE_PLACEHOLDER`), the entry marked `haLive` — and the time each holds from and until.
`WatchReplay.kt` plays every scenario over the clock with the phone's own activation rules, at every
edge of a window or a calendar event, every shift of the zone's clock, every set time and every
event the phone fired; a signalled state counts as constant at the value measured for the
projection. A change to what the engine does with an activation has to keep that replay in step;
`WatchQueueTest` pins it.

That constant is a promise the phone keeps only if every change of a signalled state wakes it to
send a new projection, so the phone's side has to arm these wake-ups — only while a watch with Cue:
is connected and a watch scenario needs them, with nothing else running in the background for the
watch:

| Condition | What wakes the phone | Armed as |
|---|---|---|
| `bt_connected` | `WatchBluetoothReceiver`, declared disabled, on `BluetoothDevice.ACTION_ACL_CONNECTED` and `ACTION_ACL_DISCONNECTED` and on `BluetoothA2dp` and `BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED`, which are exempt from the implicit-broadcast limits; a broadcast for a device no watch `bt_connected` names — the watch's own reconnects among them — returns before the graph is built | `WatchWake.BLUETOOTH`: the receiver enabled, with `BLUETOOTH_CONNECT` granted, and the devices named in `watch_wakes.xml`, or any device while a condition names none |
| `ringer_mode` with `dnd` | the notification listener, held bound for the watch, through `onInterruptionFilterChanged` | `WatchWake.DO_NOT_DISTURB`: the listener's watch hold, with notification access |
| `mac_nearby`, `mac_locked` | the Mac bridge's companion window, which puts the content on each change of the presence and the lock-state it reports, and once more as it closes | nothing: the window exists only while the bridge is paired and the Mac in range |
| `calendar_event` | `WatchCalendarJob`, a `JobScheduler` job with a content-URI trigger on `CalendarContract`, which re-reads the calendar over `watchCalendarRange` from every calendar, as the engine does, and schedules itself again once the work is done but before `jobFinished` — scheduling the same job stops the one running, and the system carries the changes it saw meanwhile over to the next; without `READ_CALENDAR` any more it disarms instead | `WatchWake.CALENDAR`: the job scheduled, with `READ_CALENDAR` granted |

`charging` and `vault_unlocked` have no such signal — the power broadcasts are not
manifest-receivable since API 26, and the vault's session ends silently at its limit and with the
process — so like `wifi` they may only gate an event whose tile ends within 15 minutes.

The phone's side is `system/watch/`. `WatchPublisher` makes the projection from the enabled watch
scenarios (`watchScenarios`), the running activations, one `SystemState.measure` of only the
signalled aspects those scenarios read — and the Mac's, for a lock button, which the phone's own
reads leave out for a watch-only scenario (`watchStateNeeds`) — the calendar over
`watchCalendarRange`, and the tiles the user closed on the phone (`WatchDismissals`): the engine
forgets a closed tile with its activation, but the replay would play a set time again, so the moment
of each close is kept for nine days and ends the clock-fired run that showed then. The content is
`WatchContent` of `:wearcontract`, put as the data of one DataItem at `/cue/content` only when it
differs from the last put — the hash is `shownHash` of `:wearcontract`, the watch's own notion of
the same content, which leaves out when it was made, a start at the replay's own start
(`watchReplayStart`, whose reach `:engine` takes from `:wearcontract`'s
`WATCH_REPLAY_LOOKBACK_MILLIS`) and an end at the horizon, which move with every projection, while a
start that only passed stays as it is — and otherwise, without urgency, only once the watch would
take it: the watch keeps a content that shows the same while its horizon lies a day and a half ahead
and the new one moves it on by less than half a day (`keepsStoredHorizon`), so the phone puts it
again once the last put's horizon lies less than a day and a half ahead, half an hour less for a
watch clock a little behind (`horizonRefreshDue`) — about half a day after the put, of a projection
48 hours long, so the put moves the horizon on by more than half a day and a watch whose clock is
further behind takes it all the same. Such a put also redraws a widget whose last render is half a
day old, well before the document's day wraps (see [The watch widget](#the-watch-widget)). A put is
urgent only when the widget would draw something else (`WatchUrgency`: `widgetSignature` over the
whole plan, and of the entries starting within 30 minutes what they show, against what the phone
kept of the last put in `watch_mirror.xml` — `drawnPart`, its names, glyphs and windows, no text —
both read at the new content's moment), or when the watch asked anything — a hello, a content, a
tap, Home Assistant states — within the last minute (`WatchActivity`), as its app is then probably
open; never for the answer to the watch's request, which carries the content already, and never
after a wake that found no watch. Everything else the Data Layer delivers with its next sync, and
the watch app asks for the content as it opens and each time its screen comes back on while it stays
started (`FollowScreenOn` in `HomeFollow.kt`). Over 90 KB the entries at the end of the queue are
left out, as a DataItem holds 100 KB. With the hash the phone keeps a fingerprint of what the
content was made of apart from the measured states — the watch scenarios, their activations, the
closes, the saved place — and a notification that leaves it unchanged builds nothing; a failed put
forgets it. The fingerprint is made only once a notification asks for it, by a wake, and while the
memory holds one, so a phone whose watch scenarios no notification feeds never makes it. A Bluetooth
or Do Not Disturb wake (`WatchTrigger.WAKE`) that finds the fingerprint and the measured states of
the last wake of its process, within a minute and with that wake's content still the last put,
builds nothing: a device's connect sends three or four broadcasts, which reach the receiver one
after another. The calendar's wake (`CALENDAR`) always builds, as no measured state shows its
change. The content is put even with the watch away: the Data Layer delivers the latest item on
reconnect, and the times in it keep it honest. A tap comes back as `WatchTap`, the scenario and the
item's index, never an action: the phone runs what its own scenario holds there (`WatchTaps`,
below).

`WatchMirror` runs the publisher. Inside `ForegroundSession.run()` it follows the scenarios, the
activations of the watch scenarios and those holding a place, the closes, the signalled states and
the calendar while the home screen is started, puts on each change and once at the start — from the
scenarios, activations and states it follows, which it does not read or measure again
(`WatchFollowed`) — and, only while a watch scenario needs a wake and not again within 15 minutes
for the same wakes (`WatchProbes`), asks whether a watch with Cue: is reachable — the `cue_watch`
capability with `FILTER_REACHABLE` first, then a hello to every connected node — where an answer
that does not come leaves the wakes as they are. In the background every step that may change the
watch's content ends with a publication, within the step's own lifetime: the notification listener's
posts, removals and replay, for a watch scenario only, through `WatchRequestQueue`, which makes one
publication of a burst and lets a put, urgent or not, for an update of a notification already shown
follow another only after ten seconds — a new notification, a removal, a Do Not Disturb change and
the replay go at once and take a waiting update along — the waiting one going at once when the
listener is released, the Home Assistant, Bluetooth-disconnect, alarm and Do Not Disturb-mode
receivers, the bridge window, whose close puts in `runBlocking`, within three seconds, which fits a
put's own deadline of two, before the service's `onDestroy` returns (leaving content that measures
Bluetooth, whose profile proxies answer on the main thread it blocks, to the next step), and the
watch's wakes. Every step stops at the stored `watchSeen` while no watch was ever seen: `WatchSeen`
is read once per process and held in memory, so a phone without a watch reads its settings once and
launches nothing more. `WatchWakes` arms the wakes of the table, with what is armed kept in
`shared_prefs/watch_wakes.xml`: from the home screen's hello when a watch answers it, from a watch's
own hello, from its content request as from a hello unless a hello armed them within the minute
before — so a watch would not need to say hello first, though it still does — and from
`CAPABILITY_CHANGED` of `cue_watch`, which on the emulator pair never comes, as capabilities do not
sync there. It disarms them when the home screen finds no watch with Cue:, when a wake finds none
reachable — asked while the content is made, and acted on before the put, which then goes without
urgency; the answer is kept in memory for a minute (`WatchReachMemory`), and the watch's own hello
or capability replaces it, while an answer to a question asked before the memory last changed gives
way to it, so a slow "gone" never overrules a hello that came meanwhile — when a publication finds
the last scenario that needed one gone, when the permission is gone, and when the capability goes.
**Remove watch** on the Watch screen (`WatchRemoval`) undoes all of it in one step, under the
publisher's lock so that no publication puts the content back: it deletes the watch-only scenarios
and makes the shared ones phone-only through `ScenarioRepository` — the latter with an `UPDATE`
(`update`), which skips a scenario deleted meanwhile where a save's upsert would bring it back, and,
like every write of a scenario, keeps its activation and so its tile — switches every wake off with
`WatchWakes.disarmAll()`, the Bluetooth receiver before its record, clears `watch_mirror.xml` and
`watch_dismissals.xml`, deletes `/cue/content` with `deleteDataItems`, and clears `watchSeen` last —
`WatchSeen.forget()`, which ignores a `true` heard from before it until the stored flag reads
`false`. Every step can run again, so a removal that fails halfway leaves the watch seen and the
button there to retry it. `WatchSeen` reads, marks and forgets under one lock, so memory and disk
agree whichever of a hello and a removal comes first, and writes a mark only while the watch is not
known yet, as the watch app's requests mark it every few seconds. `WatchLinkService` answers
`/cue/content/request` from the watch with a freshly measured content, put on the Data Layer too,
without urgency, when it differs from the last put. The request (`WatchContentRequest`) names in
`shown` the `shownHash` of the content the watch will hold once it takes the Data Layer's copy,
while that one's horizon still lies a day and a half ahead (`heldShownHashOf` in
`WatchContentStore.kt`); when the fresh content's hash is the same, the answer is a
`WatchContentUnchanged` in its place (`watchContentAnswer`), which is no `WatchContent` and which
the watch takes as its stored content being current (`answersUnchanged` in `PhoneLink`). Both are
optional additions, so `WearProtocol.VERSION` stays: a watch that sends no `shown` gets the content,
and a phone that does not know the field sends it. The watch stores what it gets in
`files/watch_content.json`, written whole through `AtomicFile`, from `onDataChanged`, deletes it
when the phone deletes the DataItem, and, as its app starts, from the Data Layer's own copy and a
request to the phone, taken only once the app's launch animation is over (see
[Watch performance](#watch-performance)); a content of another protocol version is never stored, one
older than the stored one only when the stored one lies more than five minutes past the watch's
clock, as after the phone's clock went back, and one that shows the same as the stored one — the
same content with only a later time of making and horizon, and a state that holds throughout
starting at the replay's start and ending at the horizon, both moved with them (`shownForm` in
`:wearcontract`, the phone's own hash of a content to come to the same), while the stored horizon
still lies a day and a half ahead and the new one moved it on by less than half a day
(`showsTheSame`) — not at all, so the content the phone measures afresh at every opening redraws
neither the list nor the widget. The bytes are written as they came, and the widget is redrawn only
when what it draws changed (`widgetSignature` in `:wearcontract`: each entry that can hold within
the day ahead, with its order, name, semantic, first glyphs, place to walk to and window), when what
was learnt about the phone's app changed, and, for any content that comes, kept or stored, when the
last render is half a day old or the content held draws a start or an end past the day after the
last render's minute, which that document cannot hold (`widgetBehind` in `widget/WidgetRenders.kt`).
The process keeps the content it read or stored decoded (`WatchContentStore`), so the widget's
renders, the list and the taps parse the file once per process at most. Beside it the watch keeps
`files/watch_stack_outline.txt`, each entry's template and validity, written only once the content
is, which the app's first frame reads for its skeleton; a content stored by a build that kept no
outline gets one from the next store, under the file's lock, and until then the first frame shows
the generic search for the phone rather than read the content on the main thread.

#### The emulator pair

The watch launcher runs on a Wear OS 7 emulator paired with a phone emulator through the Pixel Watch
app, both on the debug builds, which share their package (see
[Build and install](#build-and-install)). Four traps of that pair. Capabilities never resolve
between the two emulators, so both sides find each other by their connected nodes and a hello that
the other side's listener answers, which is also what proves the app is installed there. An
`adb install -r` of `:watch` can drop the Cue: widget from the carousel; the commands below add it
back and show it. The Pixel Watch app on the phone takes no request to open something on the watch,
so *Install on watch* falls back to the phone's Play Store. And deleting `watchface/debug-face.jks`,
the debug face's key (see [Release build](#release-build)), makes the next debug face a different
signer, which the watch then silently refuses to update, so the face has to be uninstalled from the
watch first.

```bash
adb -s <watch serial> shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile --ecn component app.cue.launcher.debug/app.cue.launcher.watch.widget.CueWidgetService --ei type 1   # 1 the large container, 2 the small one
adb -s <watch serial> shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation remove-tile --ecn component app.cue.launcher.debug/app.cue.launcher.watch.widget.CueWidgetService   # every Cue: widget, so the picker offers it again
adb -s <watch serial> shell am broadcast -a com.google.android.wearable.app.DEBUG_SYSUI --es operation show-tile --ei index 0
```

#### The watch widget

The Cue: widget is a launcher's tile for the watch app: a Glance Wear document that the carousel's
host plays, showing the first card's glyph and the scenario's name with a drawn **+N**, and opening
the app at its first card through one `PendingIntent` on the document's background, which fills the
whole container (`StackLaunch`; `MainActivity` is `singleTop`, so an open app scrolls back to the
top). `provideWidgetData` is its only code that runs: one short step that reads the stored content,
what was learnt about the phone's app (`PeerStatusStore`, from the hellos and the contents) and
whether a phone is in range: what the `cue_phone` capability last said in this process
(`WatchListenerService` hands it to `PhoneLink`, and asks for a render only when the widget drew the
other), or, with nothing heard, one query beside reading the content; only an empty answer shows
*Phone not in range*, a query that fails or times out keeps the scenarios. The host never asks for a
render when the widget comes into view, so the document carries the day after the render
(`planWidget` in `stack/HostSchedule.kt`): the eight soonest timed entries that can still be first,
in queue order, then the first entry that holds throughout, which shows between them and is never
left out; each is a card made visible by an expression of the host's own clock, and the windows of
everything in that day make the **+N** count. `provideWidgetData` captures the document itself,
through Glance's restricted `captureRawContent`, to log its size and drop the latest starts past 160
KB; a card costs a few kilobytes, and the host refuses 400 KB. The clock the document reads is the
host's minute of the day and nothing else (`hostElapsed` in `HostClock.kt`): the host repaints a
document that reads its epoch second or its second of the hour every second, and the whole carousel
with it, the widget's neighbours included, while one that reads the minute of the day is repainted
once a minute and one that reads no clock never — measured on the Wear OS 7.1 emulator, 30 frames of
the system UI in 30 seconds with the widget anywhere in the carousel, against none (see
[Watch performance](#watch-performance)). A stack whose entries all hold throughout reads no clock
at all. The host's date fields read 0 and its UTC offset too, so the document counts the minutes
since the render's minute on the watch's local clock, which wraps after a day: an entry shows in
exactly the whole minutes inside its validity, from the first whole minute at or after its start to
the minute its end falls in, and a start a day or more after the render waits for the next render,
as does an end that far, which counts as none; a content the phone sends renders the widget again
when it changes what the widget draws, and any content, kept or stored, does once the last render,
which every render stamps, is 12 hours old, or when the content held draws a start or an end past
the day after the last render's minute (`widgetBehind`). The phone sends one at least that often
while anything runs there: its first step past about half a day since its last put puts the horizon
moved on (`horizonRefreshDue`, see
[The phone side and the projection](#the-phone-side-and-the-projection)), so a render comes well
before the document's day wraps. Past a day without a render the count starts over and the document
cannot tell: a window that passed shows again at the same time of day, one open at its end hides
until its start comes round, and an entry valid at the render that ends beyond the day never ends —
any end within the day would hide it while it is still valid in the day that is exact. No entry
point may wake the watch for the wrap, so with a phone that ran nothing for that long — switched off
or away — the widget can repeat or drop timed cards until the phone sends something or the app is
opened: the app's start (`RedrawStaleWidget` in `widget/WidgetRenders.kt`, a `LifecycleStartEffect`
of `MainActivity`'s content) asks for a render once the last one is 12 hours old, and the render
goes as the app stops (a trap below). As both sides count by the clock on the wall, a time zone
change after the render moves every boundary by the hours the clock moved until the next render, and
a change to daylight saving time moves none. When the clock goes back, the host's count drops back
by the repeated hour with it, so while that hour repeats any card can show early, hide early or show
once more — not only one whose boundary lies in that hour, and also when the render falls in that
hour itself; once the hour is over every window is exact again. A render in the hour's first pass
can put a start or an end in the second pass before its own minute: such a start takes the minute
after the render, and an end the clock puts before the start, which would drop a card that is valid,
moves to where the repeated hour ends. `HostScheduleTest` holds the switch to the whole minute,
across midnight, a change of daylight saving time, a render inside the repeated hour and the wrap of
the day. The widget and the app's list share `StackCard`, the model of an entry, and the MDI glyphs
traced into vectors (`GlyphVectors`), since a widget cannot use a font; the composables are their
own, Remote Compose in the widget and Wear Material 3 in the app. The app's cards keep their tile's
fixed template (`StackCardContent.kt`): every cell is `Tokens.Watch.cellHeight` tall whatever it
holds, the texts above a row of two are as tall as the row, centred while they fit and from the top
when they do not, so a large font size cuts their last line rather than the title, and a cell's
label and Home Assistant state take a line each, so a change of type or size there is checked on a
41 mm emulator at Wear's largest font size, 1.24, from a content written by hand as below, and a
glyph keeps the size `cellGlyphSize` traces it at ahead. The widget draws no texts and no buttons,
so nothing in it can go stale between the phone's pushes but the card the host's clock picks.

Eight traps of the widget. Developer options or an emulator put glance-wear on the pull path, where
the host renders a widget at most once in 20 seconds, so a second push within that time shows only
at its end. The carousel's own containers are smaller than the screen — on a 45 mm watch 187 × 112
dp for the large one, 187 × 72 dp for the small one and 165 × 114 dp for the one the tile picker
adds, 156 × 96, 156 × 72 and 138 × 89 dp on a 41 mm one — and the document lays itself out inside
the host's padding, which the sizes leave out; the layout follows the container's type, not its
height: a row of glyph and name in the small one, the glyph above two lines of name in every other,
the count in a column of its own at the end, which a `RemoteDp` expression of the count collapses
while there is none. The picker lists **Cue:** only while no Cue: widget is in the carousel, below
the system's own widgets, and adds the tile-compatible container; `add-tile` adds the large or the
small one, so an instance it left hides Cue: from the picker until `remove-tile` takes it out. The
host renders some Remote Compose components as a blank widget, without a word in any log, while the
app's own player draws them fine — a `RemoteCircularProgressIndicator` does — so check every new one
on the carousel, not only in the previews. The same host (renderer 1.6.1) draws nothing of a vector
with a single path, which every traced glyph is, while it draws the Cue: mark's five paths; the
widget's glyphs therefore carry their path three more times, transparent (`GlyphVectors`,
`forHost`), which makes it draw them, where a tiny or an empty path in their place does not. A crash
while the document is captured takes the widget's process down at every render, so check the log
after changing it. And a render asked for while the system's launch animation runs from the widget
into the app cancels the animation's scale where it stands, so the app's window stays shrunk, at
times to little more than half its size, until it closes — the system UI logs
`CompScaleSpringAnimator canceled: true` under `OriginRemoteTransition`. The app's start asks for
one, with the phone's fresh content or the half-day render, and a content the phone puts may come
meanwhile, so `WidgetRedraws` holds every render asked for from `MainActivity`'s `onStart` until the
animation is over — its `onEnterAnimationComplete`, which on Wear OS 7.1 comes some 40 ms after the
system UI's `onLaunchAnimationFinished` — or `HOLD_MAX_MILLIS` (1.5 s) after the start, should that
call never come, or the `onStop` if it comes first. A render that waited goes at the release, and
one put off is also written down (`redraw_pending` in the `watch_widget` preferences), so one that a
process took with it when it died goes at the next start's release. A render right after the
animation, or on Back to the face, leaves nothing stuck; `build/watch-perf/launch.sh` and
`back-redraw.sh` check it (see [Watch performance](#watch-performance)). Last, the host lays the
document's content out inside the container's padding, some 8 dp, and only the background slot of
`WearWidgetDocument` fills the container unpadded (`WearWidgetContainer` in glance-wear 1.0
alpha24), so a target in the content leaves a rim around it that opens nothing. The one `clickable`
therefore sits on the background, under the content, whose tiles carry no target and are only
switched by visibility, and the Remote Compose player hands a tap anywhere on the widget down to it.
It also carries the shown tile's description, an expression of the host's clock like the tiles' own
visibility (`faceDescription`), and the content is cleared from accessibility
(`clearAndSetSemantics`), as the host would otherwise list the texts of every candidate tile, the
hidden ones included. `build/watch-skeleton/taps.sh` taps the rim on every side and in a corner, the
name, the glyph, the **+N** and the empty space, three times each: on the 45 mm emulator all 30 taps
opened the app in the large container and all 30 in the small one, and the system UI's accessibility
tree holds one node, the target, with the shown tile's words. Two debug-only hooks help: a file
`files/debug_phone_in_range` makes the widget and the app take a phone as present, for an emulator
paired with none, and `WidgetPreviewReceiver` renders the real widget from the stored content at the
picker's preview sizes, the source of the three `cue_widget_preview_*` images in
`res/drawable-nodpi`; write a content with three or so scenarios holding, so the previews show a
name and a count, render them and copy them over.

```bash
adb -s <watch serial> shell run-as app.cue.launcher.debug touch files/debug_phone_in_range
adb -s <watch serial> shell am force-stop app.cue.launcher.debug   # a running process keeps the content it read, and would never see the file change
adb -s <watch serial> shell run-as app.cue.launcher.debug sh -c "'cat > files/watch_content.json'" < content.json
adb -s <watch serial> shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.watch.WidgetPreviewReceiver --ez redraw true   # draw the written content
adb -s <watch serial> shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.watch.WidgetPreviewReceiver   # render the previews
adb -s <watch serial> exec-out run-as app.cue.launcher.debug cat files/previews/cue_widget_preview_large.png > large.png
```

#### Taps and the place

A tap in the watch app's list is routed by its item's `run`, which `watchRun` put there
(`tap/TapRoute.kt`): `phone` goes as a `WatchTap` request on `/cue/tap`; `try_watch` opens on the
watch through `WatchOpener` — a launchable app found through the `<queries>` for launcher entries,
or a plain link simply started as `BROWSABLE`, which fails when nothing there takes it — and
otherwise goes on as `phone_screen`, which asks the phone on `/cue/open-token` for a single-use
token and has the phone's Wear OS app open `cue://<applicationId>/watch/open?t=<token>` through
`RemoteActivityHelper`; a protected `phone` item first shows Wear's `AlertDialog`, whose confirm
button answers a double pinch and whose dialog a wrist turn dismisses, and then goes with
`confirmed`. Every tap carries the `itemKey` of the button as it was drawn — the phone's
`watchItemKey`, a truncated SHA-256 over the scenario, the label and the resolved actions, which the
content carries for each item — and a button whose key the stored content no longer has is stale on
the watch already. On the phone `WatchLinkService` answers both requests within the binding through
`WatchTaps`: it builds the scenario's entry afresh (`WatchMirror.entryNow` over
`WatchPublisher.entriesNow`, measuring only what that one scenario needs), checks the item there,
key included (`headlessPlan`, `screenPlan`), answers `stale` on a mismatch, which makes the watch
fetch the content anew, and runs it through `ActionExecutor`, skipping `BiometricGate` only for a
confirmed tap; `WatchOpenActivity` spends the token at once, asks for the unlock on a locked phone,
checks the item again once it is resumed and runs it in the process's scope, waiting for it at most
two seconds before it finishes. An item whose `readsPlace` the phone set (`watchReadsPlace`:
*Remember the place* with nothing else that needs the phone's screen or a confirmation) keeps `run`
at `phone_screen` for a watch that does not know it, and routes to `PlaceActivity`: `PlaceSession`
asks the phone on `/cue/place` with a `WatchPlaceRequest` without a fix whether it would take a
place now (`placePlan`, and a scenario waiting for one, else `place_not_awaited`), only then
explains and asks for the location permission — the precise one, as an approximate fix can be
kilometres off; `locationAccessOf` tells a permission refused for good by a remembered refusal
(`watch_place` preferences) without a rationale, and offers `ACTION_APPLICATION_DETAILS_SETTINGS`
instead of the explanation then, as for the approximate one alone — runs the same search as the
phone's `PlaceReader` (`WatchLocator` over `searchFix`, described below; the screen kept on
meanwhile, the search given up when it stops, **Save now** and **Cancel** on it), sends nothing
rougher than `PlaceFixLimits.USABLE_METERS`, stamps the fix with the watch's wall clock less its
elapsed-realtime age, and sends it with the same request; the phone checks the item again, the fix
with `isPlausibleAt` — coordinates, accuracy and a window of a quarter of an hour either way that
only absorbs the two clocks' drift — answers a real point stamped around now that is only too rough
(`isImpreciseAt`, which Watch 1.0.2 and older still send up to 150 m) with `place_not_found`, which
such a watch knows, and saves a plausible one through `ActionExecutor.perform(placeFromWatch = …)`,
which runs the item's other actions after it. Such an item on the phone's screen path is still
refused. A `show_place` item carries the place as a `geo:` link and a `google.navigation:…&mode=w`
`walkUri`, tried first, each with `CATEGORY_BROWSABLE` and then without it, since the phone built
both from coordinates alone; a scenario's own link stays BROWSABLE. With no phone in range the
widget and the list keep only such items whose link Maps on the watch takes (`offlineContent`, the
`<queries>` for the two schemes, resolved with `MATCH_DEFAULT_ONLY`), the place winning over a stale
notice about the phone (`faceOf`), and the list keeps **Try again** under them. Nothing is queued in
either direction, and the logs name a tap's result, never its actions. The app's list runs every tap
through `TapSession` in place, with Wear's progress indicator while the phone answers and its own
dialogs after; the widget runs none, as its tap only opens the app.

Two traps of the taps. The emulator detects the one-handed gestures but reports no
`com.google.wear.feature.GESTURE_DETECTION` feature, so nothing can tell a watch with them from one
without; the dialog shows only Wear's own hint on the confirm button. And a confirmation needs a
screen lock on the watch, which the emulator has not: set a PIN for the test and clear it
afterwards. Home Assistant actions are tested against the mock in `build/mock-ha` (Node,
`node build/mock-ha/server.mjs`, port 8123), with the phone's Home Assistant at
`http://10.0.2.2:8123` and the token `mock-token`; its log shows every service call and every state
read. Off-body suppression of the gestures cannot be tested on the emulator, which has no off-body
sensor.

```bash
adb -s <watch serial> shell locksettings set-pin 1234   # a confirmation needs a screen lock
adb -s <watch serial> shell cmd IWearGestureService gesture GESTURE_DOUBLE_PINCH   # confirm
adb -s <watch serial> shell cmd IWearGestureService gesture GESTURE_WRIST_TURN   # dismiss
adb -s <watch serial> shell locksettings clear --old 1234
adb -s <phone serial> shell dumpsys activity recents | grep -o 'cue://[^ }]*'   # the last token, to replay it
adb -s <phone serial> shell locksettings set-pin 1111   # a locked phone, for the link to its screen
adb -s <phone serial> shell locksettings clear --old 1111
```

Stale and locked taps are tested by hand. For a stale one, keep the watch app open, rename the item
on the phone and tap the old button within a second of the edit, before the push lands: the phone
answers `stale` itself (its log: *refused, STALE*) and the watch fetches the new card. For a locked
phone, set a PIN on it, put it to sleep and tap an item that needs the phone's screen: the prompt
comes up and the item runs once the PIN is entered; left alone, the prompt goes after about ten
seconds and nothing runs. The keyguard's prompt is secure, so a screenshot of it is black; the
system's log tells its outcome (`DismissCallbackRegistry`).

The place search is one for both sides, `searchFix` and `FixSearch` in `:wearcontract`'s
`PlaceFix.kt`, fed through a `FixSource` by a thin Android part on each (`ProviderFixes` in the
phone's `PlaceReader` and in the watch's `WatchLocator`). `getCurrentLocation` is not used: it may
answer with a fix "from the very recent past", which the fused provider often has from Wi-Fi or the
cell network, tens to hundreds of metres off, and it delivers one fix only. Instead each tap
subscribes `requestLocationUpdates` on the fused provider and, beside it, on `GPS_PROVIDER` where
the device has it, at `QUALITY_HIGH_ACCURACY` every second with a duration that ends the request on
the system's side too; `searchFix(source, …)` removes the listener however the search ends — a fix,
the time, a cancel or a throw, which `PlaceFixTest` holds with a fake source. A fix counts only if
its elapsed-realtime stamp is not older than the search and it states its accuracy; the tightest one
is kept. The search ends at once at `PlaceFixLimits.PRECISE_METERS` (10 m), on **Save now** while
the best fix is within `USABLE_METERS` (50 m), or after `SEARCH_MILLIS` (30 s), when a usable fix is
saved and a rougher one only reported (`PLACE_IMPRECISE` on the phone, `WATCH_PLACE_IMPRECISE` on
the watch). A search that ends without a usable fix checks `isLocationEnabled` again, so location
switched off meanwhile reads as such rather than as nothing found. The phone shows the progress in
`PlaceSearchBanner`, an opaque bar above the dock, from `PlaceReader.search`, keeping the screen on
while it searches, as the home screen's `onStop` would give the search up; a found fix stays
`Saving` until `ActionExecutor` settles it, and only a search still `Saving` turns into `Saved`, so
a save that ends after `onStop` leaves no stale banner. Its live region speaks only at the first
fix, at a usable one and once saved, not at every metre. Its **Cancel** ends only the search
(`PlaceReader.cancel`, read as `DONE`), so the tap's other actions still run, while `onStop` cancels
the whole tap. The accuracy is kept in the place's payload as `place:accuracy`, in whole metres
rounded up.

The place is tested with the emulators' test location providers, which, unlike `emu geo fix`, set a
fix's accuracy, so the early stop, **Save now**, the timeout and the rough path can each be shown.
Give the shell the mock-location app op, add test providers for `gps` and `fused`, tap, and set the
fixes after the tap — one set before it is ignored, as the search wants — then remove the providers
and reset the op. `emu geo fix` works without them: the emulator's GNSS states 5 m, so the search
ends on the first fix after the tap. While the watch is connected its fused provider may take the
phone's location, so give the phone emulator a fix of its own to tell them apart. The watch emulator
has no Google Maps, so *Show the remembered place* falls back to the phone, which is how the
fallback is tested; the offline exception is covered by unit tests alone. On a real watch with Maps,
check which of the place links its activities take with and without BROWSABLE (the last command
below, and again without `-c`). The prompt's **Use precise location** switch tests the approximate
path, and two refusals the settings path. Reset the permission after a run, and the remembered
refusal with it, as a denial is remembered and the next tap gets no prompt:

```bash
adb -s <serial> shell appops set com.android.shell android:mock_location allow
adb -s <serial> shell cmd location providers add-test-provider fused   # and gps, the same way
adb -s <serial> shell cmd location providers set-test-provider-enabled fused true
adb -s <serial> shell cmd location providers set-test-provider-location fused --location 50.0875,14.4205 --accuracy 35   # after the tap
adb -s <serial> shell cmd location providers remove-test-provider fused   # and gps
adb -s <serial> shell appops set com.android.shell android:mock_location default
adb -s <watch serial> emu geo fix 14.4205 50.0875   # without test providers; longitude first
adb -s <phone serial> emu geo fix 16.6068 49.1951
adb -s <watch serial> shell pm revoke app.cue.launcher.debug android.permission.ACCESS_FINE_LOCATION
adb -s <watch serial> shell pm revoke app.cue.launcher.debug android.permission.ACCESS_COARSE_LOCATION
adb -s <watch serial> shell pm clear-permission-flags app.cue.launcher.debug android.permission.ACCESS_FINE_LOCATION user-set user-fixed
adb -s <watch serial> shell pm clear-permission-flags app.cue.launcher.debug android.permission.ACCESS_COARSE_LOCATION user-set user-fixed
adb -s <watch serial> shell run-as app.cue.launcher.debug rm shared_prefs/watch_place.xml
adb -s <watch serial> shell cmd package query-activities -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'google.navigation:q=0,0&mode=w'
```

#### Live Home Assistant states

While the watch app is started, its screen is on and a card on screen is `haLive`, it follows the
Home Assistant states on it with short requests, never a connection: `LiveFollow` (`watch/home/`,
started by `FollowLive` in `HomeFollow.kt`), launched from a `LifecycleStartEffect` and waiting
inside it for the launch animation's end (`MainActivity`'s `entered`), cancelled with `onStop` and
when the screen goes off, sends a `WatchHaRequest` on `/cue/ha/states` through `PhoneHaStates` for
the cards on screen alone — the stack's column reports their keys as it scrolls (`StackScreen`'s
`onVisible`), and with none on screen nothing is asked — 3 seconds after the last answer, twice as
long after each answer like the last up to 12 seconds, every second for 10 seconds after a tap on
such a card and after the phone's answer to it (`LIVE_FAST_MILLIS`; a tap on any other card leaves
the pace alone), and never closer than 600 ms; a tap, an answer that changed or a card scrolling
into view brings the 3 seconds back, and the last two ask at once, a card that scrolls in once the
list has held still for 300 ms. Trap: an app that targets Wear OS 6 or later is not stopped when the
watch goes ambient — Wear OS 7.1 keeps it resumed and shows it dimmed — and says so only as
`ACTION_SCREEN_OFF`, so `rememberScreenOn` in `home/ScreenOn.kt` registers a receiver of the screen
going off and on while the screen is started; the answer is dropped with the screen off, so the
dimmed cards show the content's `–` and neutral glyph, never a state as if current, and the first
request goes as the screen comes on. The request names only the cards and their items' keys
(`liveRequest`, at most 16 × 4, `WatchHaLimits`), never an entity. On the phone `WatchLinkService`
answers it within the binding, under a budget of 2.5 seconds inside the watch's wait of three:
`WatchHaStates` admits three requests in any second (`WatchHaPace`), as the transport can bunch the
fast window's, and answers nothing past it, builds the named entries afresh
(`WatchMirror.liveEntriesNow`) of only the scenarios that may show a state, measuring only what
those read and reading the calendar for them at most every 30 seconds, or taking the one a
publication has just read, so only scenarios that show on the watch now count — and keeps that
projection for 20 seconds while the scenarios, their activations and closes it was made of stay the
same (`inputsOf`) and no publication came since (`liveKept` in `WatchPublisher`), so the requests
every few seconds measure and replay once in 20 seconds, its log saying when it was made afresh —
takes the entities from its own scenarios (`watchLiveEntities` in `WatchLive.kt`, which leaves out a
value the event's payload supplied, as the phone's `haStateRefs` does, and a button's script or
scene, which holds no state worth showing — a card with nothing else is not `haLive` and asks
nothing), reads them once through `HaStateReader.read(force = true)` — the tiles' own gateway,
addresses and home-network rule — together with the icon table (`HaIconReader.tableWithin`: the
stored one, or one read within a second, a read cut off counting as failed for a minute so that the
next requests do not start it again), and answers each item whose key it still has with the glyphs
its state draws on the phone's tile, the state itself, whether the tile accents it, and the texts
and labels with the states filled in (`watchLiveEntry`). It waits for the read 2 seconds at most: a
slower Home Assistant is answered with what reads of the last 30 seconds left
(`HaStateReader.known`) and an entity without one goes without a state, while the read itself goes
on in the process scope for 8 seconds at most, so the next request answers with its states, and a
request that comes while it is on waits for it rather than starting another. Its log has counts and
milliseconds, never an entity or a state, and says when the read was still on. The watch empties an
answer 10 seconds old at the shortest wait and as much later as the wait has grown, 7 seconds past
the next request's due time (`LIVE_MAX_AGE_MILLIS`), and without one shows the card as pushed: the
neutral glyph, no state and `–` in the texts. Until an answer that asked for a card, a request for
it that failed, or 3 seconds after the first request for it went (`LIVE_PENDING_MILLIS`), whichever
comes first, each keyed item of a `haLive` card holds Wear's placeholder for its state line, and a
text or label with the dash one in its place (`StackCard.livePending`); an answer that comes later
still takes the neutral glyph's place. Every answer restarts the age, but the screen follows
only what it shows (`LiveShown`), so an answer that repeats the last one recomposes no card, and one
that changes a card recomposes that card alone, as an unchanged `StackCard` compares equal; a glyph
the answer changes is traced anew, the old one staying until the new one is ready (`rememberGlyph`,
as `produceState` keeps its value across a change of its keys). `WatchHaStatesTest`,
`WatchLiveTest`, `LiveFollowTest` and `StackModelTest` pin the two sides, `WatchLinkManifestTest`
the path. To watch it work, give a scenario on the watch a Home Assistant item against the mock: its
log shows a `GET /api/states/<entity>` after 3, 6 and then every 12 seconds while the app is in
front and the state stays, none once it is left or with `adb shell input keyevent KEYCODE_SLEEP`,
and one at once after `KEYCODE_WAKEUP`; the phone's `CueWatch` log counts each answer, its cards and
its milliseconds, and the watch's `CueWatchHa` logs a request that got none.

A glyph no state changes reaches the watch for real: the publisher hands `watchProjection` the table
and attributes it reads from disk alone (`WatchSources.haIcons`, through `HaIconReader.stored` and
`HaIconAttributeStore.stored`), never from the instance, and `watchItem` pushes the glyph of a
scene, a button or an entity with an `icon` attribute, while one that follows the state
(`haItemGlyphFollowsState`) keeps the neutral glyph and, for an entity followed live, carries
`glyphFromState`. The watch app draws `GlyphPlaceholder`, with the glyph's content description, in
its place while the card is `livePending` (`glyphPending`); the widget draws the pushed glyphs as
they are. An item whose entity's state the watch shows under it carries `showsState`, and only such
an item holds a placeholder for its state line (`statePending`), so a scene's or a script's label
does not jump when the answer comes; a content from a phone that does not send the field leaves it
null, and the watch then holds the line for every item with an `itemKey`, as before. So that the
next content has them, `WatchHaStates` asks the table for the domains of every Home Assistant glyph
on the cards it answers, not only the followed ones, and hands those glyph entities to the read as
the ones whose attributes are kept. An answer for an entity without a state names it (`unavailable`
or `unknown`) with the table's glyph for it and `unavailable`, which the cell and the lone button
draw at `Tokens.Watch.UNAVAILABLE_GLYPH_OPACITY`; a followed glyph whose state was not read is
answered with none, so the neutral one stays.

#### Watch performance

A watch's CPU is a fraction of a phone's, and a Wear OS emulator runs on the Mac's, an order of
magnitude faster, so the watch app is measured there only for before and after, and only in the
release-like `benchmarkRelease` build — minified, not debuggable, profileable, with the baseline
profile and the seed of `src/benchmark` (see [Baseline profile](#baseline-profile)) — never in the
debug build, whose cost hides everything else. `build/watch-perf/app.sh <serial> <label> [apk]`
installs the APK fresh, seeds it, has the profile installer install its profile and compiles it with
`cmd package compile -m speed-profile -f`, which is what the watch does on its own once it has
charged idle; then it takes ten cold starts from the widget's intent — `am start -W` for the first
frame, the system's *Fully drawn* line, which `ReportDrawnWhen` in `WatchHome` sends once the stack
is read, and the CPU of the process and of its main thread over the first 2.5 seconds — and a scroll
of four flicks down and four up, twice, with `dumpsys gfxinfo`'s jank and percentiles, the UI
thread's share of each of the last 120 frames from `framestats` and the CPU spent. Compare two
builds by running it on each in turn, twice: a run that reuses an install compiles the hot methods
the earlier runs recorded, and looks better than a watch ever sees it.
`build/watch-perf/widget.sh <serial> <label>` measures what the Cue: widget costs the carousel: the
system UI's frames and CPU over 30 seconds idle with the widget on carousel page 0, then its frames
over ten swipes between pages 0 and 1, so another tile goes on page 1 first, such as
`com.google.android.contacts/com.google.android.wearable.contacts.tiles.FavoriteContactsTileService`
added with the `add-tile` broadcast under [The emulator pair](#the-emulator-pair).

When they were written, against Watch 1.0.1's code with the stack of the seed, the emulator measured
as below, each cell the medians of two runs. The widget's repaint every second was the one cost the
emulator showed plainly; what the baseline profile buys at a cold start and in a scroll is for a
watch to show, since the emulator's JIT is fast enough to hide most of it. One thing is for a real
watch alone: a tap on the widget, which an emulator's mouse always presses firmly.

| Measure | Watch 1.0.1 | Now |
|---|---|---|
| Carousel idle 30 s with the widget, timed stack: system UI frames, CPU | 30, 180–290 ms | 1, 50–120 ms |
| Ten swipes over the widget: system UI jank (another tile alone: 6.5 %) | 8.2–9.1 % | 6.9–7.7 % |
| Cold start, first frame (`am start -W`, median of 10) | 87–89 ms | 79–84 ms |
| Cold start to the stack (*Fully drawn*) | not reported | 98–100 ms |
| Cold start, main thread CPU in the first 2.5 s | 58–62 ms | 47–52 ms |
| Scroll, main thread CPU over 16 flicks | 1,340–1,380 ms | 1,050–1,130 ms |
| Scroll, UI thread per frame p50 / p90 | 1.2 / 2.5–2.7 ms | 1.0 / 2.2–2.6 ms |

The launch animation from the widget into the app is checked by
`build/watch-perf/launch.sh <serial> <package> <mode> <count>`, which opens the app from the Cue:
widget on carousel page 0 — `warm`, `cold` after `am kill`, `double` with a second tap 150 ms later,
which lands in the app and runs whatever its card there does, or `list`, through the app list's
intent — and prints, 2.5 seconds after each opening, the bounds of the app's windows as
SurfaceFlinger composes them (a dialog's lie 8 px outside the screen), whether the system UI
cancelled the scale (`CompScaleSpringAnimator`) and when the content was stored and, in the debug
build, the widget asked to render and the hold released, with why — the animation's end, the hold's
limit or the stop — beside the animation's start and end. `STALE=1` sets the watch's clock two
minutes back before each opening, so that the app's start asks for the half-day render, the only one
a start asks for in `benchmarkRelease`, whose phone is the seed's; set the clock right with
`cmd alarm set-time` afterwards. A cold start here is `am kill`, never `am force-stop`, which
cancels the widget's `PendingIntent`: the next tap opens nothing until the widget renders again.
Against Watch 1.0.2's code every opening whose render fell inside the animation stayed shrunk, at 60
to 95 % of the screen — in the debug build with the phone's fresh content and in `benchmarkRelease`
with `STALE=1` alike — and since `WidgetRedraws` none has: with the hold released at the animation's
end, ten warm openings, each with the phone's content stored inside the animation, and ten cold ones
all stayed whole, the render that waited going some 40 ms after the animation, and a process killed
while a render waited (`run-as <package> kill`) had it go at the next opening.
`build/watch-perf/back-redraw.sh <serial> <package>` opens the app from the widget, goes Back to the
face with a render 0 to 0.6 s after it, and reports any window left scaled; none was.

The app's start stays out of the launch animation's way. The system UI draws the zoom from the
widget into the app, some 600 ms, on the watch's few cores; whatever the app does meanwhile competes
with it, and a list that changes under the zoom makes it stutter. So the first frame is the
skeleton: the templates of the last stack, from `files/watch_stack_outline.txt`, a few bytes read on
the main thread (`WatchContentStore.shapeNow`), drawn as Wear's cards with placeholders where the
texts, glyphs and cells will be and nothing of what they say (`SkeletonCard` in
`stack/StackSkeleton.kt`). Until the animation is over — `onEnterAnimationComplete`, or
`HOLD_MAX_MILLIS` after the start, which sets `MainActivity`'s `entered` — the placeholders are
painted plain (`Modifier.loading` in `stack/Loading.kt`) and the cards go without the list's
`SurfaceTransformation`; both come once it is over. Two traps there: while any of Wear's placeholder
modifiers is in the composition, `AppScaffold`'s animation loop asks for a frame at every vsync,
shimmering or not, so a placeholder also leaves the composition as soon as what it stood for is
known rather than wiping off; and on the first frame each transformed card is drawn through a layer
of its own, which on the emulator cost the RenderThread more than the rest of the skeleton and
pushed a warm opening's first frame from about 500 to 900 ms after the start. The phone is asked at
once, `PhoneLink.ask` on `Dispatchers.Default` — the probe, the Data Layer's copy and a fresh
content — so its round trip overlaps the animation, but `StartGate` hands the answer to
`PhoneLink.take`, which stores it and asks for the widget's render, and lets the list read the store
(`HomeModel.released`, in `HomeFollow.kt`) only once `entered` is true. The screen then changes
once: to the phone's stack, or, when the phone has not answered within `LATE_AFTER_MILLIS` (2 s) of
the start, to the stored stack under *Phone not answering · last known*, and to the answer when it
comes. A phone in range that lets the hello time out — the hellos go to every candidate at once —
leaves the stack marked so, with *Try again* at the bottom edge, and with nothing stored a page that
says the phone is not answering; only a phone that refused the hello is offered the install. With no
phone in range the skeleton stays while the remembered places that open here are read, so that
screen too changes once. Each start decides what the screen keeps (`startPlanOf`): a start, cold or
warm, asks the phone anew from the skeleton, never showing the cards from before unmarked as if
current, unless a connected phone's answer was taken less than a minute ago
(`PhoneLink.recentAnswer`), as when the app comes back from its place screen or is opened again
within the minute; that answer is taken as current and nothing is asked. Trap: a recreation — a font
size or the language changed — runs no launch animation and may never get
`onEnterAnimationComplete`, so its first start is entered at once, and what the screen stands on
lives in `HomeModel`, the activity's `ViewModel`, so it shows what it showed, without the skeleton,
and asks nothing anew while a connected phone's answer is less than a minute old; later, it asks
again and keeps what it shows until the answer, marked as last known when the answer is late, rather
than show an answer hours old unmarked. Trap: an app that targets Wear OS 6 or later stays started
while the watch is dimmed, and the phone puts a change the widget would not draw without urgency
unless the watch asked anything within the last minute, so a card's text could change unseen while
the app waits dimmed; as the screen comes back on with a connected phone, `FollowScreenOn`
(`HomeFollow.kt`, a `LifecycleStartEffect` over `rememberScreenOn`) sends one content request naming
the stored content (`PhoneLink.refresh`), nearly always answered `WatchContentUnchanged`, and stores
a changed answer at once, as no launch animation runs then. A content that shows the same as the
stored one is not stored (see
[The phone side and the projection](#the-phone-side-and-the-projection)), so nearly every opening's
answer changes nothing on screen and renders no widget. Glyphs are traced from the start on
`GlyphVectors.tracing`, a thread of its own at background priority, the stored stack's from the top
down (`traceStackGlyphs`, which reads the content on that thread too), and a cell whose glyph is not
traced yet draws a placeholder of its size (`rememberGlyph`), so the list never waits for the glyph
index or the font; the 165 KB index is searched as its bytes lie (`GlyphIndex`) rather than parsed
into a map, and the 1.3 MB font is stored uncompressed in the APK (`noCompress` in
`watch/build.gradle.kts`; the release build's resource shrinking drops the designsystem's other
font), so a process maps it rather than inflating it first. The Home Assistant states keep the same
rule, see [Live Home Assistant states](#live-home-assistant-states). `StartGateTest` holds the gate,
the two seconds, the screen each answer gives and the start's plans. One thing can still run in the
app during the animation: the phone answers the hello by putting its content anew, and a put that
arrives within the animation is stored by `WatchListenerService`, off the main thread and with
nothing on screen following it.

`build/watch-skeleton/suite.sh <serial> <label> <apk>` compares `benchmarkRelease` APKs on an
emulator slowed to something nearer a watch: a second, read-only `Pixel_Watch_4_41mm` started beside
the emulator pair with `emulator -avd Pixel_Watch_4_41mm -read-only -cores 4 -port 5558 -no-window`,
whose qemu process `taskpolicy -b -p <pid>` keeps on the Mac's efficiency cores (`-B` lets it go, as
the baseline profile's generation wants). It installs and compiles each APK fresh, puts the widget
on carousel page 0 and opens the app from it six times cold for each delay of the made-up phone —
300 ms, 1.5 s and never — and six times warm, the process alive after Back, reading the system UI's
frames over the zoom from `dumpsys gfxinfo`, whose *Janky frames* is FrameTimeline's, and the
*Displayed* and *Fully drawn* lines; then eleven openings under atrace, which `report.py` reduces to
the CPU of the app's main thread, RenderThread and other threads inside the animation, the frames
each draws there and the shader compilations among them; then `scroll.sh`'s flicks with the states
changing as they come, and `idle.sh` keeps the stack open 30 s with them. The *before* below is
Watch 1.0.3's code with the made-up phone alone added, the *after* this start with its baseline
profile; each cell holds the medians, or their range, of two runs of the suite, the times counted
from the system's start of the activity, which on the slowed emulator comes about a second before
the app's own `onStart` in a cold start.

| Measure, slowed 41 mm emulator | Before | After |
|---|---|---|
| System UI's janky frames over the zoom (FrameTimeline), cold / warm | 13–15 / 14, of 36–39 | 14–15 / 15, of 36–38 |
| Traced openings whose screen changed during the zoom | 13 of 22 | 0 of 22 |
| Traced openings whose first frame showed before the zoom ended | 21 of 22, an empty one | 15 of 22, the skeleton |
| App's first frame (*Displayed*), cold / warm | 970 / 530 ms | 980 / 650 ms |
| App inside the zoom, cold: main thread, RenderThread (shader compiles of it), frames | 144–171, 247–281 (69–142) ms, 6 | 135–161, 315–346 (157–169) ms, 2–5 |
| App inside the zoom, warm: main thread, RenderThread (shader compiles of it), frames | 69, 315 (182) ms, 13 | 45, 404 (231) ms, 12 |
| The phone's stack on screen, the phone answering in 300 ms, cold / warm | never confirmed: the stored stack at 1.3 / 0.6 s, as if current | 1.7 / 1.4 s |
| The phone answering in 1.5 s, or never, cold | the stored stack at 1.25 s, as if current | the stored stack marked as last known at 3.0–3.1 s, then the answer if one comes |
| Scroll, 16 flicks with the states changing: main thread CPU, janky frames | 680–960 ms, 44–53 % | 720–990 ms, 48–50 % |
| Stack open 30 s with the states changing: frames, main thread CPU | 10–12, 97–142 ms | 10–12, 85–94 ms |

Read it with the emulator in mind. Its GL compiles every shader anew in each new EGL context — at
every cold start, and at every warm one, as the app's context goes when it leaves the screen — where
a watch keeps them in its shader cache after the first time; so a first frame that draws more than
the old empty one costs the emulator some hundred milliseconds of `shader_compile` that a watch pays
once, which is the RenderThread's growth above and why the skeleton's first frame misses the zoom
more often there. The system UI's janky frames over the zoom stay at the slowed emulator's floor
whatever the app does, so they cannot tell whether the quieter start helps a watch's zoom; that is
for a watch to show, traced the same way. What the emulator does show is the order: no opening's
screen changes under the zoom any more, the app draws fewer frames and its main thread does less
inside it, and the stack on screen is the phone's or says it is not.

### The watch face

The watch face's `raw/watchface.xml` is never written by hand. `watchface/design/` holds the
approved design as data — `scene.json` with the layers in drawing order, `assets.json`,
`layout_measured.json` and the PNG layers, masks, digits, hands and icons — and the task
`:watchface:generateWatchFace` turns it into the XML, the images and the two fonts in a generated
resource directory, so a change to the face is a change to the design or to the generator in
`build-logic/src/main/kotlin/app/cue/conventions/watchface/`, and `versionCode` of `:watchface` goes
up with it, since the watch updates a pushed face only to a higher version.
`watchface/design/README.md` describes the layer model, the settings, how dark the ring and the
plate are and why, and how to rebuild the icons. The face has one more build type, `verify`, which
no other module consumes and which installs beside the real face under an id of its own: frozen at
the reference renders' 10:10:48 with their readouts, it is for comparing screenshots with the
renders, as that README shows. The face is checked on two Wear OS 7 emulators of the Pixel Watch 4,
the 45 mm one (454 px) and a 41 mm one (384 px, the AVD `Pixel_Watch_4_41mm`, a copy of the first's
`config.ini` with the small round skin and display). The face follows the watch's language, which
an emulator without a phone keeps, but
`adb -s <serial> shell cmd locale set-app-locales com.google.wear.watchface.runtime --locales cs-CZ`
gives the face runtime Czech of its own, and `--locales ''` takes it back. Beyond the validator,
which the `:watch` build runs, Google's `memory-footprint.jar` from the releases of
[google/watchface](https://github.com/google/watchface/releases) measures a built face against the
limits (`--watch-face <apk> --verbose`).

### The TV launcher

#### The TV emulator

Three traps of the TV emulator. The Google TV home keeps app banners in memory, so a changed banner
shows only after it is force-stopped. An `adb install` over the running launcher brings the Google
TV home to the front, so start the launcher again afterwards. And the emulator's Assistant does not
answer: the header's Search, like the remote's search key, ends in its error that it is having a
problem processing the request; Google TV's profile chooser and the account settings are there. The
accent and the Streaming Availability key are set in the launcher's own settings, the gear in the
header: the key field takes `adb -e shell input text`, and Enter stores what it holds. With a key
stored, the key page opens on **Remove key** instead, so typing there goes nowhere and Enter removes
the key. Deleting the per-profile settings file brings back the defaults, the warm white accent and
no key, and the default dock with them.

```bash
adb -e shell am force-stop com.google.android.apps.tv.launcherx   # reload the banners
adb -e shell am start -n app.cue.launcher.tv.debug/app.cue.launcher.tv.HomeActivity   # back to the front
adb -e shell run-as app.cue.launcher.tv.debug rm files/datastore/tv_settings.json
adb -e shell am force-stop app.cue.launcher.tv.debug
```

##### Home and the screensaver

The emulator's Home key belongs to the Google TV home, as a TV's does until **Turn on Cue: as the
default home screen** is on. With it on, Home reaches this launcher from its accessibility service,
which swallows the key and starts `HomeActivity` with a `HOME` intent; `am start` with that intent
stands in for the key, and two in one `adb shell` call arrive some 30 ms apart, well inside the 450
ms of 2× Home, which starts the last launched title or app again. A start without the service's
`cue.pressed_at` (see [TV background switches](#tv-background-switches)), `am start`'s among them,
counts by its arrival. Any `MAIN` intent counts as a press, except a start carrying the service's
`cue.rescue` extra. Only a `HOME` one also starts every row from its first item, and only when it
reaches a screen that stopped while the TV was on: start another app first, as below, since one sent
over the launcher in front is a Home in the launcher, and a screen that standby stopped
(`input keyevent KEYCODE_SLEEP`) keeps its rows, as does one reached by the service's Home carrying
`cue.in_cue`. `input keyevent` is no stand-in for the remote: an injected key skips the
accessibility service's key filter, so `input keyevent KEYCODE_HOME` lands on Google TV's home —
which a bound service then replaces with the launcher, as a rescue rather than a press. The
screensaver cannot be started from the shell, as `cmd dreams` wants root; it comes on its own once
the emulator stops keeping the screen on and the screen-off timeout is short. Those three settings
differ between images, so the block below keeps their values in a file on the device before it
changes them and puts them back from it afterwards. Ending the screensaver may count as undimming
the screen, after which the system keeps it on for ten minutes (`UndimDetectorWakeLock` in
`dumpsys power`), so no screensaver comes meanwhile. The emulator runs Google TV's screensaver, as a
TCL does, and the service's Home over it, a key from `uinput` below, ends it as
[TV background switches](#tv-background-switches) describes.

```bash
adb -e shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n app.cue.launcher.tv.debug/app.cue.launcher.tv.HomeActivity   # Home, as the service sends it
adb -e shell 'C=app.cue.launcher.tv.debug/app.cue.launcher.tv.HomeActivity; am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $C; am start -a android.intent.action.MAIN -c android.intent.category.HOME -n $C'   # 2× Home
adb -e shell settings put secure enabled_accessibility_services app.cue.launcher.tv.debug/app.cue.launcher.tv.homeservice.CueHomeService   # the home switch on, without its page
adb -e shell settings delete secure enabled_accessibility_services                                                                         # and off
adb -e shell am start -a android.settings.SETTINGS                                                                                         # another app, so the next Home is a return
adb -e shell input keyevent KEYCODE_SLEEP; adb -e shell input keyevent KEYCODE_WAKEUP                                                     # standby and back
adb -e shell 'S=/data/local/tmp/cue-screen; settings get global stay_on_while_plugged_in > $S; settings get secure screensaver_activate_on_sleep >> $S; settings get system screen_off_timeout >> $S'   # keep the three as they are
adb -e shell 'settings put global stay_on_while_plugged_in 0; settings put secure screensaver_activate_on_sleep 1; settings put system screen_off_timeout 15000'   # the screensaver in 15 s
adb -e shell 'S=/data/local/tmp/cue-screen; { read a; read b; read c; } < $S; settings put global stay_on_while_plugged_in $a; settings put secure screensaver_activate_on_sleep $b; settings put system screen_off_timeout $c; rm $S'   # and back as they were
```

##### Keys from a remote

What the service itself decides — Home short and long, Back on the Assistant's results — needs keys
that come from a device. Android 14's `uinput` shell command makes one: it reads JSON commands from
its input, the first registering a virtual keyboard, each further one injecting events, which then
pass through the input pipeline, the accessibility service included, as a remote's keys do. The
configuration types are numeric, `100` for `UI_SET_EVBIT` (with `EV_KEY`, 1) and `101` for
`UI_SET_KEYBIT`, and a key is `[1,CODE,1,0,0,0]` down and `[1,CODE,0,0,0,0]` up, each the key's
event and its sync in one; the codes are the kernel's: 172 Home, 158 Back, 103, 108, 105 and 106 the
arrows up, down, left and right, 353 OK. The device lives as long as the command runs, so it reads a
file that keeps growing: start the pipe outside the sandbox, leave it running, and append a line per
event; a `delay` command between down and up makes a long press.

```bash
F=build/uinput/cmds.jsonl; mkdir -p build/uinput
echo '{"id":1,"command":"register","name":"Cue test remote","vid":6353,"pid":1,"bus":"usb","configuration":[{"type":100,"data":[1]},{"type":101,"data":[172,158,103,108,105,106,353]}],"ff_effects_max":0,"abs_info":[]}' > $F
tail -n +1 -f $F | adb -e shell uinput -                                     # outside the sandbox, left running
echo '{"id":1,"command":"inject","events":[1,172,1,0,0,0]}' >> $F            # Home down
echo '{"id":1,"command":"inject","events":[1,172,0,0,0,0]}' >> $F            # Home up
echo '{"id":1,"command":"delay","duration":1000}' >> $F                      # between a down and its up: a long press
```

##### Continue watching

The emulator has no streaming apps, so its Watch Next, which the Continue row reads, starts empty.
The shell holds `WRITE_EPG_DATA` and can fill it; its rows belong to `com.android.shell`, which only
the debug build is allowed to see, so their cards carry a "Shell" badge. `content` splits a binding
on every colon, so each colon inside a value is escaped as `\:`. The row needs `READ_TV_LISTINGS`:
its card asks for it, or grant it from adb and restart the launcher, since a grant from adb does not
reach a screen that is already running.

```bash
adb -e shell "content insert --uri content://android.media.tv/watch_next_program --bind type:i:0 --bind watch_next_type:i:0 --bind internal_provider_id:s:bbb --bind title:s:'Big Buck Bunny' --bind thumbnail_uri:s:'https\://i.ytimg.com/vi/aqz-KE-bpKQ/maxresdefault.jpg' --bind intent_uri:s:'intent\://www.youtube.com/watch?v=aqz-KE-bpKQ#Intent;scheme=https;package=com.google.android.youtube.tv;action=android.intent.action.VIEW;end' --bind last_playback_position_millis:l:360000 --bind duration_millis:l:600000 --bind last_engagement_time_utc_millis:l:1764939600000"
adb -e shell pm grant app.cue.launcher.tv.debug android.permission.READ_TV_LISTINGS
adb -e shell content delete --uri content://android.media.tv/watch_next_program   # removes the shell's rows only
```

One service is not enough for the Continue row's filter, and the shell writes rows only as itself. A
placeholder app with a few lines of code can write its own: an `Instrumentation`, the class
`cz.cue.seed.Seed`, that inserts its rows under `WRITE_EPG_DATA` and runs through
`am instrument -w <package>/cz.cue.seed.Seed`, compiled with `javac` and `d8` and zipped into the
APK as `classes.dex`. `build/tv-seed/services.sh` builds three of them — Jellyfin and SkyShowtime,
with episodes and films on both sides of half an hour left, and VLC, which writes rows only for the
stress set under [TV performance](#tv-performance) — installs them and runs them; its source is
`build/tv-seed/services/Seed.java`. It replaces the code-less SkyShowtime placeholder of the News
setup below, which is signed with another key. Each run deletes its app's rows and writes them anew
with a fresh last engagement, which the Continue row takes for watching them again: a title hidden
there stays hidden only until its last engagement moves on, so a run brings back what was hidden
from that app, and the launcher drops the record of a hidden title that left Watch Next. The titles
hidden from News stay in `news.db`: with the launcher stopped, removing it brings them back, along
with the cache that the next refresh fills again.

```bash
sh build/tv-seed/services.sh                                                       # build, install, seed
adb -e shell am instrument -w org.jellyfin.androidtv/cz.cue.seed.Seed              # rewrite one app's rows, hidden ones come back
adb -e shell am instrument -w -e clear 1 org.jellyfin.androidtv/cz.cue.seed.Seed   # remove one app's rows
```

##### TV apps and the dock

Its TV apps are few as well: Live TV, Settings, the Play Store and YouTube, so the dock starts with
YouTube alone, the only one of its default apps there, and the Apps grid fills a single row. The
dock lives in the same settings file; without its `dock` entry the next start picks the defaults
again. To try the grid's column rules on more rows, install a few placeholder TV apps: an APK with
no code — `android:hasCode="false"` on its `application` — whose manifest declares
`android.app.Activity` with a `LEANBACK_LAUNCHER` filter and a label is enough, linked with
`aapt2 link --target-sdk-version 34` and signed with any throwaway key. The target SDK matters:
Android 14 refuses to install an APK that targets anything below 23, and `aapt2` writes none unless
asked. The launcher picks installs and removals up while it is on screen.

##### The bell

The bell in the header lists the TV's notifications once the launcher has notification access. The
emulator's TV settings have the access screen, which the bell's card opens; many Google TVs lack it,
and on others a sideloaded build finds its switch greyed out as a restricted setting. Access is then
granted once over adb, with the command the card spells out under its button, which is also the
quick way here. The listener is bound only while the launcher is on screen, so a grant from adb is
picked up when the bell opens or the screen starts, and `dumpsys notification` lists it among the
live listeners only meanwhile. The shell posts plain notifications itself, but none that opens
anything: `-c` fails, as the shell may not create a PendingIntent for another package.
`build/tv-seed/notify.sh` builds and runs a code-only instrumentation, `cz.cue.notify`, that posts
one whose OK opens the system settings and cancels itself, and an ongoing one, which the bell leaves
out — it lists only what the user could also dismiss; its source is
`build/tv-seed/notify/Notify.java`. The shell's own notifications go with the bell's *Clear all*.

```bash
adb -e shell cmd notification allow_listener app.cue.launcher.tv.debug/app.cue.launcher.tv.notifications.TvNotificationListener      # grant
adb -e shell cmd notification disallow_listener app.cue.launcher.tv.debug/app.cue.launcher.tv.notifications.TvNotificationListener   # revoke
adb -e shell "cmd notification post -t 'Doorbell' doorbell 'Someone is at the front door'"   # a plain one, from the shell
sh build/tv-seed/notify.sh          # one that opens the settings, and an ongoing one
sh build/tv-seed/notify.sh clear    # removes those two
adb -e shell dumpsys notification | grep -A6 'Live notification listeners'   # the launcher's only while it is on screen
```

##### News and Discover

The News row and Discover need a Streaming Availability key and at least one of the streaming
services' apps, of which the emulator has none. Placeholder apps under the services' package names
fill the gap — the same kind of code-less APK as above, under `com.netflix.ninja`,
`com.disney.disneyplus`, `com.wbd.stream` and `com.skyshowtime.skyshowtime.google`. Giving the
Netflix one a `VIEW` filter for `https://www.netflix.com` lets OK on a card take the title's link;
the others show the fallback to the app's own launch intent.

To spend no quota while working on News, point the debug build at a mock of the API. Only the debug
build reads `files/news-host.txt`: with a base URL there its refresh goes to that host, and its
network configuration lets it reach `10.0.2.2` over plain HTTP. The release build always talks to
the real API. The mock is a small Node script, `build/mock-sa/server.mjs` (see
[Helper tools under build/](#helper-tools-under-build)). It answers `/changes` with the documented
page — `changes`, `shows`, `hasMore`, `nextCursor`, 25 changes a page, newest first — for about
fifty deterministic shows spread over the last 31 days across the six mapped services, with every
fourth lacking an overview and every eleventh its images; it serves generated PNG posters and
backdrops under `/img/`, refuses an `output_language` the real API does not offer, and switches with
`/mock/mode?m=` between `ok`, `500`, `401` and `empty`. It answers `/countries` too, in the
documented shape — a map of country codes, each with its name and its services, every service with
its `streamingOptionTypes` — listing Czechia, Germany, Poland, the United Kingdom and Japan;
`countries=` on the same endpoint, or `COUNTRIES=` when it starts, picks which of these and the
United States it lists. `/changes` then refuses a country it does not list and a catalogue that
country lacks, as the real API does, and answers another country than Czechia with other titles, the
country in their names. The same endpoint takes `shows=` and `page=` for the stress set under
[TV performance](#tv-performance): more shows, spread over 30 days and over every genre the launcher
names, and bigger pages. `delay=` holds every `/changes` answer back that many milliseconds: one
slower than the client's timeout fails the refresh as a transient error, which WorkManager tries
again half an hour later. `light=1` turns every backdrop near-white, to check that the detail's text
stays legible over a light picture; the launcher keeps the pictures it already has under
`cache/artwork`, so remove that with the app stopped. It takes any key in either header.

```bash
node build/mock-sa/server.mjs 8790                    # on the host, outside the sandbox
adb -e shell "run-as app.cue.launcher.tv.debug sh -c 'echo http://10.0.2.2:8790 > files/news-host.txt'"
curl 'http://127.0.0.1:8790/mock/mode?m=401'          # the next refresh is refused
curl 'http://127.0.0.1:8790/mock/mode?countries=cz,de,us'   # the next /countries lists these
adb -e shell "run-as app.cue.launcher.tv.debug sh -c 'rm databases/news.db*'"   # with the app stopped: an empty cache
adb -e shell run-as app.cue.launcher.tv.debug rm files/news-host.txt   # back to the real API
```

A refresh runs as soon as a key is saved, so saving the key again is the quick way to trigger one,
unless one is still under way: the same key saved again leaves that one alone and keeps the list of
countries, which a run asks for again only once it is two weeks old, or after a 400 to a request for
changes — the mock's answer to a country or a catalogue it does not list. The screen starts one too
when it opens with a usable key over a cache that was never filled — a new install, a schema change,
a removed `news.db` — but not while one is under way and at most once an hour; the daily job first
runs a day after the key and skips a service fetched within the last six hours. A key from Movie of
the Night's own Developers Platform, which starts with `motn-key-`, goes to
`api.movieofthenight.com/v4` in `X-API-Key`; any other key is taken for a RapidAPI one. The API
speaks no Czech, so a Czech TV asks for English: titles and descriptions stay English, and the
launcher names the genres itself.

The catalogue country follows the region of the TV's system locale, read through `LocaleManager`,
not the launcher's own language, which the TV's app settings can set apart: the emulator's system
locale is en-US, which the mock leaves out by default, so a fresh key asks for a choice under
**Settings → Catalogue country**. Adding `us` to the mock's list and saving a different key — the
mock takes any, and only a new key asks for the list anew; the same one saved again keeps it — makes
the United States the default. The list is kept in the settings file as `newsCountries`, with the
time it came, the choice as `newsCountry`; the cache notes its country in the one row of `news.db`'s
`news_catalog`, and a run for another country empties the cache before it fetches.

##### Inputs

The TV emulator reports no inputs, so the Inputs row is tried on fake ones: only the debug build
reads `files/fake-inputs.txt`, a line per input, `<kind>[,off] <label>`, the kind one of `tuner`,
`hdmi`, `component`, `composite`, `scart`, `svideo`, `dvi`, `vga`, `displayport` and `other`, `,off`
for nothing plugged in; a tuner is taken for the TV's own, the rest for passthrough inputs. The file
is read when the row is turned on or the screen starts, in place of the TV's list. OK on a fake HDMI
input hands its passthrough URI to the emulator's Live TV, which answers that it cannot find the
input and closes; a fake tuner's channels open Live TV's first-run screens. Without the file the row
reads the real list, which here is empty, so the row is gone and the setting says the TV reports no
inputs. Trap: the first `TvInputManager` a process fetches registers a callback of its own with the
system, which stays until the process ends, so `dumpsys tv_input` counts one more callback from the
moment the row first reads the real list, whether the screen is started or not; the launcher's own
callback, which lives only while the screen is started, does not show there.

```bash
adb -e shell "run-as app.cue.launcher.tv.debug sh -c 'printf \"tuner Antenna\\nhdmi PlayStation 5\\nhdmi,off HDMI 3\\n\" > files/fake-inputs.txt'"
adb -e shell run-as app.cue.launcher.tv.debug rm files/fake-inputs.txt   # the TV's own inputs again
```

##### Profiles

Each Google TV profile is an Android user, with its own copy of the launcher's data, its own Watch
Next and its own apps. The ATV emulator takes a restricted profile, which carries
`no_modify_accounts`, the restriction the launcher takes for a child's profile, so the News row's
default genre there is *Family*; `pm create-user` reports an exception about the accounts database,
but the user is created. Install the launcher and the placeholder apps into it, switch to it, grant
what it needs from its own screen, and point its debug build at the mock with `run-as --user`. The
placeholders' instrumentations write rows for the user they run as. Switch back and remove the user
afterwards: a second user keeps running beside the first one.

```bash
adb -e shell pm create-user --restricted KidTest                    # fails about accounts_de.db, yet creates it
adb -e shell pm list users                                          # its id, 10 here
adb -e shell pm install-existing --user 10 app.cue.launcher.tv.debug  # and each placeholder app
adb -e shell am switch-user 10
adb -e shell "run-as app.cue.launcher.tv.debug --user 10 sh -c 'echo http://10.0.2.2:8790 > files/news-host.txt'"
adb -e shell am instrument --user 10 -w org.jellyfin.androidtv/cz.cue.seed.Seed   # Watch Next rows of user 10 only
adb -e shell am switch-user 0 && adb -e shell pm remove-user 10
```

#### TV scenes

Scenes are scenarios with a `tv` look, see [the format](docs/scenario-format.md#tv-scenes). The
phone launcher makes them and hands them to a TV (see
[TV management from a phone](#tv-management-from-a-phone)); for a test they also reach the TV as a
file, or through the development client described there. Each profile keeps its scenes in
`files/scenes/`, one scenario document per `*.json` file, which both launchers check with the same
`readSceneDocument` in `:engine`, over the phone import's own `ScenarioFormat.read`: a file that is
not exactly one valid scene is skipped with a warning in the log under `CueTvScenes`, and of two
files with the same `id` the one whose name sorts first counts. The folder is read whenever the
screen starts, so a file written over adb shows once the screen comes back from Settings, or after
`am force-stop` and Home; the settings' Scenes page switches them on and off and deletes them. A
scene switched on by hand is kept in the settings file as `manualScene`, with its end as a moment,
so it outlives a force-stop and a reboot alike and is found ended at the next start once its time is
up — or once a `time_window` of a scene under `"match": "all"` has closed since `since`, which
clears it. Editing that moment with the launcher stopped is the quick way to see an end, and a scene
whose `time_window` starts a minute or two ahead shows the minute tick switching it on with the
screen in view.

```bash
adb -e shell "run-as app.cue.launcher.tv.debug sh -c 'umask 077; mkdir -p files/scenes && cat > files/scenes/evening.json'" < fixtures/scenarios/tv-scene-evening.json
adb -e shell run-as app.cue.launcher.tv.debug ls files/scenes
adb -e logcat -s CueTvScenes   # why a file was skipped
adb -e shell run-as app.cue.launcher.tv.debug cat files/datastore/tv_settings.json   # manualScene, while one is on
adb -e shell am force-stop app.cue.launcher.tv.debug   # then Home: the scenes are read again
adb -e shell run-as app.cue.launcher.tv.debug rm -r files/scenes   # every scene gone
```

#### TV management from a phone

A phone manages a TV profile through [the TV configuration protocol](docs/tv-config-protocol.md).
Both ends share its wire in `:engine`'s `system.tvmanage` — the handshake (`ManageHandshake.accept`
on the TV, `connect` on the phone), the records, the frames and the code's `PairingOffer` — so the
TV's tests drive the phone's own handshake and the phone's tests run against the TV's. The phone's
side is the TV screen of the phone launcher: `system/tvmanage/` holds the client (`TvLink`), the
search for a TV that moved (`TvDiscovery`), one contact's queue logic (`TvSyncFlow`), the scanner's
`QrDecoder` and `TvManagement`, which runs every contact from the screen's scope; `data/tv/` holds
the paired TVs with their copies and edits in `files/datastore/tv-manage.json`, the pair keys and a
waiting News key sealed under the Keystore key `cue.tv.pairs`; `feature/settings/tv/` the screens,
whose scene editor is the phone builder's condition step and sheets narrowed to
`TV_CONDITION_CATALOG`.

A development client also speaks the phone's side, for what the phone's screens do not offer — a raw
request, or a change that moves the TV's version under a phone's edits: `build/tv-manage/client.py`,
a Python script made from the protocol. It speaks the phone's side of the handshake and records with
`cryptography` (X25519 and ChaCha20-Poly1305) and the standard library's HMAC for HKDF, keeps the
pairing it made — the `pairId`, the pair key and the endpoint — in `pairing.json` beside itself, and
takes the commands `pair <URI> [--name NAME]`, `state`, `config-get`,
`config-put FILE [--if-version N]` (the file holds the `config` object; without the flag it reads
the version first), `activate SCENE DURATION`, `off`, `unpair` and `raw '<request JSON>'`. It runs
in the vault script's venv, `build/cuevault-venv`, which has `cryptography` (see
[The vault format and its recovery script](#the-vault-format-and-its-recovery-script)).

The TV listens on the emulator's network, which the host does not reach, so the port is forwarded
with `adb forward` — a step that asks for approval, like every forward. The code's URI is in the QR
code on *Settings → Manage from phone*, and the debug build also writes it into
`files/manage-pairing.txt` while that page is open and started, so the client pairs without a
camera; the TV keeps its port from one start to the next, so the forward stays valid. Pair with the
page open; after that the listener runs whenever the launcher is on screen. Leave the emulator
without pairings: `unpair`, or **Remove** on the page, and drop the forward.

```bash
adb -s <tv serial> shell run-as app.cue.launcher.tv.debug cat files/manage-pairing.txt   # with the code page open
adb -s <tv serial> forward tcp:PORT tcp:PORT                                             # PORT from the URI's p=
build/cuevault-venv/bin/python -I build/tv-manage/client.py pair 'cuetv:pair?v=1&h=…' --name 'Dev client'
build/cuevault-venv/bin/python -I build/tv-manage/client.py config-get > config.json
build/cuevault-venv/bin/python -I build/tv-manage/client.py config-put new-config.json
build/cuevault-venv/bin/python -I build/tv-manage/client.py activate tv-evening one-hour
build/cuevault-venv/bin/python -I build/tv-manage/client.py unpair
adb -s <tv serial> forward --remove tcp:PORT
adb -s <tv serial> shell "cat /proc/net/tcp6" | awk '$4 == "0A"'                         # listening sockets; the launcher's uid in column 8
```

The phone launcher pairs with the TV emulator the same way, through the host: with the TV's port
forwarded as above, the phone emulator reaches the host at `10.0.2.2`, so its code is the TV's URI
with `h=` changed to `10.0.2.2`, typed into **Enter the code manually** — the emulator's camera
shows a rendered room, not the TV, and the two emulators share no network the TV's advertisement
could cross, so a contact goes to the saved address only. The phone asks for local network access
on the TV screen first. **Save to TV** with the TV's launcher sent behind its own home screen shows
the queue; a colour picked on the TV between an edit and its save shows the conflict.

```bash
URI=$(adb -s <tv serial> shell run-as app.cue.launcher.tv.debug cat files/manage-pairing.txt | sed 's/h=[^&]*/h=10.0.2.2/')
adb -s <phone serial> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <phone serial> shell "input text '$URI'"   # with the code field focused
adb -s <phone serial> logcat -s CueTv
```

The parent PIN shows only in a child's profile, which the restricted profile described under
[Profiles](#profiles) stands in for: set it up as described there, open the page in it, and
`adb shell input text` types the PIN into the focused field.

#### TV background switches

The TV launcher's two switches, **Turn on YouTube resume detection** and **Turn on Cue: as the
default home screen**, are the only parts of it, beside the News job, that work while its screen is
not started; each is off by default, set per profile, and turned on through its confirmation page,
which the user reaches on the TV itself — a phone's management never carries them (`ConfigCodec`). A
home switch enabled in the TV's accessibility settings directly is bound but does nothing until the
next start of the screen shows the page and the user confirms it; **Cancel** switches it off. The
settings rows and pages are `home/FeaturePage.kt` and `FeatureSwitchesState`, their work for a
started screen `ScreenFeatures` in `FeatureEffects`. The README describes both under
[Making it the TV's home](README.md#making-it-the-tvs-home) and
[YouTube in Continue watching](README.md#youtube-in-continue-watching).

The home switch is an accessibility service, `homeservice/CueHomeService`, which the user enables in
the TV's own accessibility settings; the switch is the system's list of enabled services, and the
launcher keeps only the user's Confirm of the disclosure beside it. The service asks for window
state changes and key filtering, never window content. Its decisions are `HomeGuard`, plain JVM code
that `HomeGuardTest` runs over sequences of window events recorded on a TCL: Home, short or long, is
swallowed and its release starts `HomeActivity` with a `HOME` intent; Back is swallowed only on the
Assistant's results, Google TV's `HomeActivity` after its `LauncherDeepLink` gateway, so that the
results do not close onto Google TV's home; and Google TV's home coming to the front outside them —
standby, Back from an app, another app's `HOME` — brings the launcher back with `cue.rescue`. The
Home start carries `cue.in_cue` when the launcher is in front (`HomeGuard.inCue`), so the screen
keeps its rows where they were rather than taking the press for a return from another app. It also
carries the press's `elapsedRealtime` in `cue.pressed_at`, which 2× Home counts by: the system holds
the starts of a screen stopped under a screensaver and hands them over together, which a TCL did
with three presses seconds apart. A screensaver is told by the system's `ACTION_DREAMING_STARTED`
and `ACTION_DREAMING_STOPPED`, which the service's receiver of the screen going off takes as well,
or by a window of the framework's `android.service.dreams.DreamActivity`, and the guard remembers
what was in front when it came. Google TV's own screensaver, dreamx's `Backdrop`, reports only its
panes on the emulator (`android.widget.FrameLayout`), which the guard skips as it skips every pane,
so what it stands over stays in front. Trap: the system ends a screensaver when its own policy takes
Home, which a swallowed Home never reaches, and the launcher started meanwhile stays under the
screensaver; so Home over one first performs the global action Back, which the screensaver's window
takes and ends — on the emulator an app under it keeps its page. Over a screensaver that started
over the launcher (`HomeAction.Dismiss`) that is all, by the owner's choice: no `HOME` intent
follows, so the screen comes back as it was, focus included, and the press counts neither as Home
nor towards 2× Home. Over anything else (`HomeAction.Wake`) the launcher starts after the Back, as a
return. Either way a screensaver that ended between the key and its answer takes no Back. A
screensaver already on when the service connects is known only by its window, and stands over
nothing known: Home over it counts as a return. Contract: every key of the TV waits for
`onKeyEvent`, so it only compares and assigns — no I/O, no allocation, no lock — and what it asks
for starts after it returns. Google TV's activity names are constants in one place and no public
API: a version that renames them leaves Home working, and Back on the Assistant's results unguarded.
The service opens the launcher when it connects only in the boot after one it ran in with the
consent, told by `Settings.Global.BOOT_COUNT` kept in the settings, or after the launcher's own
crash or update in front; never when it is first enabled. Where a vendor's app op keeps the launcher
from starting on its own, the main profile can grant it over adb for every profile, **Allow it with
USB debugging**. A TCL names the op `AUTO_START`, which `checkOpNoThrow` reads as `ignore` until it
is allowed; it binds the service while the launcher runs and refuses it after a restart, so the
switch warns of a blocked op with the service connected too, and turning the switch on puts the
Allow page up as soon as the screen is back and reads the op as blocked. The other names in
`AUTO_START_OPS` are guesses.

YouTube resume detection needs a process under the shell's uid: only that one reads YouTube's
`cobalt` log lines without the consent dialog `READ_LOGS` brings an app, and it holds
`MEDIA_CONTENT_CONTROL` for YouTube's media session. The launcher starts it itself, over the TV's
own adbd, which listens on `127.0.0.1:5555` while USB debugging is on:

- `adb/` is a minimal adb client of the transport protocol — the 24-byte messages, `CNXN`, `AUTH`,
  `OPEN`, `WRTE`, `CLSE` — with an RSA 2048 key made in the AndroidKeyStore, never exportable, which
  signs the daemon's token. `AdbLink` keeps the policy: a connection is short (dial, authenticate,
  one command, close) and one at a time, and anything automatic only signs; the public key, which is
  what puts *Allow USB debugging?* on the screen, goes out only from the user's **Confirm** or **Try
  again**. The fingerprint the confirmation page shows is the MD5 the system's dialog shows
  (`AdbKeyFormat`). The service is always `exec:`, never `shell:`, whose terminal takes the
  processes it started down with it when the connection closes. An approved key lapses after 7 days
  without a connection, so a start of the main profile's screen signs in again once the last
  connection is two days old. Only a confirmation page's `fingerprint()` or `approve()` makes the
  key, and a check, a refresh, a command or the boot worker without one returns `NotApproved`
  without dialling; `forgetKey` deletes it, with the stored time of the last connection, inside the
  turn mutex and a key lock that `fingerprint()` holds too, once YouTube resume detection is off in
  the main profile and the home switch's Allow no longer waits on it (`keyUnneeded`) — at the switch
  going off, an Allow getting through or dropped with the home switch, or a page that showed a
  never-accepted key left without its Confirm.
- `helper/` is the helper. `HelperStarter` runs it from the launcher's own APK through
  `app_process`, with the command `helperStartCommand` builds: the APK as `CLASSPATH`, then
  `setsid app_process -Xmx16m /system/bin` with the entry `app.cue.launcher.tv.helper.HelperMain`
  and its arguments, in the background with its streams on `/dev/null`, after `trap '' HUP`. The
  arguments carry the package, the provider's authority, the signing digest and the protocol from
  the running build, so the debug and the release launcher each run a helper of their own. The shell
  ignores the hang-up before it forks, since a helper behind `nohup` alone was lost now and then as
  the connection closed. `setsid` leaves the connection's session but not adbd's cgroup, which the
  shell cannot leave and init ends with adbd, so switching USB debugging off stops the helper at
  once, as measured on a TCL Google TV; nothing started over adb outlives it. One helper runs per
  package: its lock is the abstract socket `<package>.helper`, a `LocalServerSocket` that dies with
  the process and is held in a field, which `tv/proguard-rules.pro` keeps along with the entry
  point. It sets its `oom_score_adj` to 800, since the -1000 it inherits from adbd would make it and
  the `logcat` it forks unkillable, and its heap is capped at 16 MB. It keeps to the platform and
  the Kotlin standard library — no coroutines, no Metro, no Compose — which `HelperClassesTest`
  checks in the compiled classes; it reaches the system services by their hidden interfaces
  (`HelperSystem`), which lint, assuming an app, cannot judge.
- The two talk over binder. The helper says hello through `HelperProvider`, the exported provider
  `<applicationId>.helper` of each profile, and hands over its binder; the launcher holds it with a
  death link, which is the truth about *running*, and switching YouTube off is a `stop` transaction
  on it, which needs no adb. The provider is declared behind `android.permission.DUMP`, which keeps
  out apps that do not ask for it, but DUMP is a development permission that `pm grant` gives any
  app that declares it: what admits the helper alone is the provider's check of the shell's uid. The
  helper, for its part, takes calls only from the launcher's app id and a `stop` only from the main
  profile, and calls a profile's provider only while its package and signing digest are those its
  arguments named. A launcher that meets a helper of another protocol or build — after an update —
  sends it away and starts its own, so nothing between the two is kept compatible: a change to what
  both sides read raises `HelperProtocol.VERSION`. The helper also ends by itself once the main
  profile's switch is off, the package is gone or the provider's signer changed.
- Profiles: only the main profile holds the adb key, as only its dialog can be confirmed, so it
  starts its package's one helper on the device; the helper greets each profile's launcher as that
  profile comes to the front and follows YouTube for those whose switch is on, delivering each one's
  records to that profile's provider. Its boot path is `HelperBootReceiver`, declared disabled and
  enabled by the main profile only while its switch is on; it enqueues one `HelperBootWorker`, which
  tries to start the helper, signature only, for about 90 seconds and ends.
- `HelperLog` reads
  `logcat -b main -v uid -v epoch -T <time> --uid=<YouTube's uids> -s cobalt:I -e 'Navigated to '`
  for `Navigated to …#/watch?v=<id>` — logd stamps each line with the writing socket's uid, so no
  other app can log as YouTube, and `-e` keeps YouTube's other lines out of the helper; the pattern
  is not anchored, since Cobalt's own prefix (`… shell.cc:688]`) comes before it — and `HelperMedia`
  follows YouTube's media session for the title, channel, length and position; YouTube makes its
  session inactive a moment before it destroys it, so the session's end shows as its dropping out of
  the profile's active sessions. `HelperTracker` puts the two halves together, under one rule: a
  wrong video id or title is worse than a missing record. A navigation's video stays a guess until
  it is confirmed, and ads, a session that comes back without a navigation and metadata already
  showing when the helper first looks name nothing. A confirmed video is told when its navigation or
  its session ends, or when YouTube leaves the screen, which the helper's process observer reports,
  so the row has it by the time the launcher is back; a video that played on meanwhile goes on when
  YouTube comes back. `HelperTrackerOracleTest` runs it over generated evenings of watching
  (`TrackerWorld`) — ads, autoplay, seeks, double speed, Home with the session ending or lingering,
  a glance away while the video plays on, restarts of the helper and of logcat, clock jumps — and
  fails on any record that is not a played video's own or lies past where it was watched to, when
  its recall drops and when fewer of the watches left with Home are told within two seconds. A
  change to the tracker keeps it green, and a new habit of YouTube's goes into the world first.
- The records land in `continue.db`, at version 2 with its `youtube_progress` table, which a
  migration from version 1 adds while keeping the hidden titles. `ContinueMigrationTest` builds a
  version 1 file from the exported schema in `tv/schemas/` on a real SQLite, through the test-only
  `org.xerial:sqlite-jdbc`, migrates it and compares it with version 2's to the column; the schema
  directory is among the test task's inputs, so a changed schema runs it again.

YouTube does not play on the TV emulator — its server answers that the device is not supported — so
the helper is tried on a stand-in. Only the debug build reads `files/youtube-target.txt`: a package
named there is followed in YouTube's place, by a helper started after it is written, while links
still open YouTube. The stand-in is `build/tv-seed/ytstub.sh` with its source in
`build/tv-seed/ytstub/`. What it has to do is what the helper reads of YouTube: log
`Navigated to https://www.youtube.com/tv?…#/watch?v=<id>` under the tag `cobalt` at every video, and
`#/browse…` on leaving, keep a `MediaSession` showing the title, the channel as artist and the
length, with a playback state whose position moves with the clock, pause on `onPause` and, on
`onStop`, make the session inactive and release it a moment later, as YouTube does; ads, autoplay
and a session that comes back without a navigation are what the tracker's traps are made of. The
emulator's adbd listens on the loopback port as a TV's does, and its *Allow USB debugging?* dialog
comes up on the emulator's screen, where the arrows and OK tick **Always allow from this computer**.
The provider takes a record from the shell directly, which puts a card in the row without the
helper, as long as the profile's switch is on; a `hello` from the shell without a binder is refused.

```bash
adb -e shell "run-as app.cue.launcher.tv.debug sh -c 'echo cz.cue.ytstub > files/youtube-target.txt'"   # the stand-in instead of YouTube
adb -e shell run-as app.cue.launcher.tv.debug rm files/youtube-target.txt                                 # YouTube again
adb -e shell content call --uri content://app.cue.launcher.tv.debug.helper --method youtube --extra id:s:aqz-KE-bpKQ --extra title:s:'Big Buck Bunny' --extra channel:s:Blender --extra positionMs:l:120000 --extra durationMs:l:600000 --extra atMillis:l:$(date +%s000)
adb -e shell 'ps -A -o PID,USER,ARGS | grep [H]elperMain'                                                # the helper, under the shell's uid
adb -e shell cat /proc/$(adb -e shell pgrep -f HelperMain)/oom_score_adj                                  # 800
adb -e logcat -s CueTvHelper CueTvHelperLink CueTvHelperBoot CueTvAdb CueTvYoutube CueHomeService
```

#### TV performance

Speed is the TV launcher's first requirement, on a TCL whose CPU and GPU are weak, and with every
row full: a hundred titles in Continue, a month of every service in News. Changes are measured on
the TV emulator against a stress set of that size. An emulator's absolute numbers say little about a
TV, its CPU an order of magnitude faster and its RenderThread pinned at the vsync floor whatever it
draws, but a regression shows, and so does what a step costs the launcher's own code.

The stress set is about a hundred Watch Next rows over four packages, a third of them without
artwork, a News cache of 800 titles over all 23 genres the launcher names, some thirty TV apps and
twenty notifications. `build/tv-seed/stress.sh on` has the three apps of `services.sh` write 95 more
rows with the mock's images as artwork, installs ten more code-less TV apps, posts the
notifications, switches the mock to 1,200 shows on 200-show pages and starts the launcher over an
empty cache, whose catch-up refresh then fills it through the real read path: the client takes
whatever page size the server sends, so four pages of one plan bring 800 titles of the four services
installed. The debug build needs the mock's host and a saved key first, as under
[News and Discover](#news-and-discover). `stress.sh off` writes the demo rows again, removes the ten
apps and refills the cache from the mock's fifty shows; the notifications stay for the bell's *Clear
all*.

```bash
node build/mock-sa/server.mjs 8790                     # on the host, outside the sandbox
sh build/tv-seed/services.sh                           # Jellyfin, SkyShowtime and VLC
sh build/tv-seed/stress.sh on                          # the stress set
sh build/tv-seed/suite.sh after tv/build/outputs/apk/debug/tv-debug.apk   # install, then every scenario
sh build/tv-seed/cpu.sh after                          # main-thread CPU of the held scrolls
sh build/tv-seed/cold.sh a.apk b.apk                   # cold starts of two builds, interleaved
sh build/tv-seed/stress.sh off                         # the demo again
```

`suite.sh` prints a line per scenario. A cold start is the launcher stopped behind the system
settings and its process killed, as the low-memory killer leaves it behind a playing app, then Home:
`am start -W` gives the first frame, which the stored accent holds back to the flat ground, and the
system's *Fully drawn* line, which `ReportDrawnWhen` in `TvHome` sends once the Continue row and the
app list are in, the first content. Trap: `am force-stop` is no cold start here, as the system
starts the process again at once to rebind the notification listener it had bound. Then come Home
from an app, four seconds of held → over Continue and over Discover's 800-title row, the page
switches, Discover's row moves, the Continue filter panel stepped through live, the News genre panel
stepped over the 800 titles, the News detail with its dwell and backdrop, the bell's panel, and
`dumpsys meminfo` after it all. Each frame line is `dumpsys gfxinfo`'s jank and percentiles and,
from `framestats`, the UI thread's share of the last 120 frames (p50, p90, max), which is what the
launcher's code spends; the emulator's GPU showed no difference with the blur off, so the glass's
cost is for the TV to tell. `cpu.sh` reads the main thread's time on the CPU from
`/proc/<pid>/task/<tid>/schedstat` across the held scrolls, which the frame times hide. On this
emulator the launcher's code runs interpreted and JIT-compiled even after
`cmd package compile -m speed` — cold starts move by less than a tenth between `verify` and `speed`,
and a `simpleperf` profile shows no `base.odex` — so the baseline profile
(see [Baseline profile](#baseline-profile)) can only be judged on a TV.

The budgets hold for the debug build on the emulator with the stress set, as `suite.sh` measures it
out of the box. The release-like column is the debug build type made non-debuggable and minified
with R8 for the measurement only, never committed, which comes closer to what a TV runs.

| Scenario | Budget, debug build | Measured, debug build | Measured, release-like |
|---|---|---|---|
| Cold start to *Fully drawn* (median of 5) | ≤ 900 ms | 760 ms | 254 ms |
| Cold start, first frame (median of 5) | ≤ 250 ms | 173 ms | 141 ms |
| Home from an app (`am start -W`, median of 3) | ≤ 120 ms | 83 ms | 56 ms |
| Held → over 100 Continue cards: jank, UI p90 | < 5 %, ≤ 9 ms | 1.5 %, 6.7 ms | 1.9 %, 2.6 ms |
| Held → over 800 Discover posters: jank, UI p90 | < 5 %, ≤ 10 ms | 2.2 %, 7.5 ms | 1.8 %, 2.8 ms |
| Page switches Home → Discover → Apps → Home, twice: jank | < 8 % | 5.2 % | 3.5 % |
| Discover row moves: jank | < 10 % | 7.4 % | 5.8 % |
| Continue filter panel, open and six live steps: jank, UI max | < 25 %, ≤ 40 ms | 13.3 %, 25 ms | 10.9 %, 15 ms |
| News genre panel, eight steps over 800 titles: jank, UI max | < 30 %, ≤ 50 ms | 22.6 %, 33 ms | 12.6 %, 7 ms |
| News detail, three dwells with backdrop: jank | < 12 % | 8.7 % | 6.0 % |
| Bell panel with 20 notifications: jank | < 20 % | 14.2 % | 12.8 % |
| PSS after the suite | ≤ 170 MB | 135 MB | 99 MB |

What keeps a step cheap is where the screen reads its state. A step in a row changes the remembered
card, the title the hero and the News detail describe: only they read it, each in its own scope, and
the screen derives from it only what changes less often — the backdrop after the dwell, the hero's
collapse — through `derivedStateOf`, so a step recomposes the hero and the cards coming into view,
never every row, the dock and the header. Whether a page is the one shown reaches its rows derived
as well (`LocalPageActive`), so a change inside a header panel recomposes none of them, and the Apps
grid remembers each tile's modifier, whose key handlers would otherwise make every tile new on each
pass. Where ↑ and ↓ lead out of a row follows the other rows' remembered cards, so it is asked for
when focus moves (`rowEdges`), not read while composing. Anything derived from the titles — the
filter panels' lines, the genres, Discover's rows — is derived once per change of the titles, not
per read or per filter step, which `DerivationMemoTest` holds; the 800 News items themselves are
built off the main thread. The MDI glyph index is read once per process, started in
`HomeActivity.onCreate` beside the stored accent, so the header's icons are usually there in the
first frame of content. The debug build logs any disk or network access on the main thread under the
tag `StrictMode`.

### The Mac bridge and its macOS app

The Mac bridge has two halves. The phone's half is in this repository, in three packages under
`app/src/main/kotlin/app/cue/launcher/`: `system/bridge/` (the companion service and its window, the
Bluetooth link, the two session carriers — TLS over the network and the L2CAP channel over
Bluetooth, tried in the order `BridgeCarriers` keeps — the protocol codec and pairing, the clipboard
and Send to Mac), `data/bridge/` (the stored pairing, the sealed key and the mirror filter) and
`feature/settings/bridge/` (the screen); its X25519, HKDF and ChaCha20-Poly1305, in the same
package, sit in `:engine`, which the TV's phone channel shares. The macOS half, the menu-bar app
Cue: Relay & Reply, lives in a repository of its own,
[cue-bridge](https://github.com/jaroslav-sazma/cue-bridge).

- **One spec, kept here.** [`docs/bridge-protocol.md`](docs/bridge-protocol.md) is the only
  normative description of the protocol, at `bridgeProtocolVersion 1`, and `fixtures/bridge/` holds
  its test vectors: frame and message encodings, the crypto known-answer cases, the pairing
  commitment, transcript and code with whole ceremonies both sides run, the mirror-filter table and
  the state-sync diffs. The macOS repository links to the spec and never restates it. Unlike the
  rest of this repository, the spec and the vectors are dedicated to the public domain under
  CC0-1.0 (`NOTICE`, `LICENSES/CC0-1.0.txt`), so that peers on other platforms can be written
  under any license; a contribution to either is made under the same dedication.
- **Both sides test against the same vectors.** Here the Kotlin codec, the crypto, the pairing and
  the filter are tested against `fixtures/bridge/`, and `BridgeSpecParityTest` keeps the spec's
  version, message and frame types, derivation labels, close and abort reasons, GATT UUIDs and MTU
  floor and vector catalog in step with the code. Two of the vectors' files belong to one side only:
  `filters.json` is the phone's mirror-filter decision table, which `MirrorFilterVectorsTest` runs
  the filter against, and `state-sync.json` holds the Mac's state-sync diff cases. The TV's phone
  channel reuses the L2CAP transport's construction, so `ManageChannelTest` checks its salt and
  records against `l2cap.json` as well, and a change there reaches the TV's tests too. The macOS
  repository keeps an identical copy of the JSON vectors, not the directory's README, so a clone of
  it tests on its own, and its tests read that copy. Vectors change here only; the macOS
  repository's `tools/sync-vectors.sh` then copies them over, and its parity test fails on any JSON
  file that differs by a single byte while a checkout of this repository sits beside it. Each side
  also asserts that its own protocol version equals the spec's header, so a version drift fails a
  test rather than a demo.
- **Each side runs a session in-process.** `SessionLoopbackTest` drives the phone's real
  conversation, framing, frame codec and mirror commands over in-memory carriers against a scripted
  Mac — closings, revisions, replies and their answers, clip ages, the visit's idle timer — and the
  macOS repository's loopback tests do the same for the Mac's half against a scripted phone. A
  change to how a session behaves comes with a case on the side it changes.
- **A protocol change lands as a pair of commits**, one in each repository, carrying the same
  `bridgeProtocolVersion`: this one updates the spec, the vectors and the Kotlin code, the other
  the Swift code and the synced copy of the vectors. The spec's *Change policy* decides the
  version: an additive change — a new optional field, message, frame type or reason — keeps it,
  anything else bumps it, and both sides refuse a peer on another version. Neither commit lands
  until both sides' contract tests pass against the same vectors.
- **Off means off.** The bridge is off by default. `BridgeCompanionService` and
  `ProcessTextActivity` are declared disabled and switched on only while the bridge is on and paired
  (`BridgeComponentGate`); with it off nothing of the bridge is constructed, which
  `scripts/background-audit.sh` checks along with the rest.

The emulator has no Bluetooth and does not see the Mac's Bonjour, so debug builds can pair without
either: **Pair without Bluetooth** on the pairing screen takes the address of the Mac the emulator
runs on (`10.0.2.2`) and the port the Mac listens on — the Debug pairing window and
`bridgectl status` show it — and the debug section of the Mac bridge screen keeps that endpoint
afterwards. Signals then travel inside the TLS session instead of over Bluetooth. Everything except
the Bluetooth link and the L2CAP channel over it, the companion-device presence, the gestures on the
Mac and battery use can be exercised that way; those need a real phone next to a real Mac. The phone
logs protocol events at debug level under the tag `CueBridge`, with message types and key hashes
only, never content.

Debug builds carry a generator of fixture notifications for the Mac bridge, so the mirror can be
exercised on the emulator without other apps. The debug section of the Mac bridge screen has a
button for each fixture, and the same fixtures can be posted over adb. The fixtures are `plain`;
`updating`, the same id posted again with a new time, so it updates in place; `grouped`, three
children and a group summary; `reply`, with an inline reply whose receiver logs only the length of
the text to `CueBridge`; `progress`, a ProgressStyle that asks to be promoted to a Live Update;
`low`, on a channel of low importance; `private`, with a public version, which the Mac gets instead
while the lock screen hides sensitive content; and `secret`, which the lock screen never shows.
`cancel` removes them all. The mirror filter exempts the fixtures' channels from the own-package
rule in debug builds only, so the summary, the progress, the low-importance and the secret fixture
show what the filter skips. The buttons ask for the notification permission on the first press; the
adb path posts nothing until it is granted and says so in the log. Its receiver is declared in the
debug manifest only and requires `android.permission.DUMP`, which the shell holds and an app a user
installs gets only when granted it over adb:

```bash
adb -e shell am broadcast -a app.cue.launcher.debug.BRIDGE_FIXTURE --es fixture plain -n app.cue.launcher.debug/app.cue.launcher.debug.bridge.BridgeFixtureReceiver
adb -e shell dumpsys notification --noredact | grep 'NotificationRecord(.*pkg=app.cue.launcher.debug'
adb -e logcat -s CueBridge
```

### The vault format and its recovery script

The vault is one encrypted `.cuevault` file that the Mac app Cue: Vault & View (for Google Drive),
Cue Vault for short, creates and writes and the launcher reads. Cue Vault lives in a repository of
its own, [cue-vault](https://github.com/jaroslav-sazma/cue-vault). Its format is shared the way the
bridge protocol is, and lives here too.

- **One spec, kept here.** [`docs/vault-format.md`](docs/vault-format.md) is the only normative
  description of the container, at format version 1: the header, the key derivation and wrapping,
  the segments, the ustar profile, the limits, the error categories and the password rules. Like the
  bridge spec, it is CC0-1.0, and so are `scripts/cuevault.py`, its requirements file and
  `fixtures/vault/` (`NOTICE`); a contribution to any of them is made under the same dedication.
  Format version 1 is frozen: new vectors and changes that leave every byte it describes as it is
  keep it, and a change to any such byte is a new format version.
- **A reference implementation that needs neither app.** `scripts/cuevault.py` reads and writes
  vaults (`extract`, `create`), streaming them a segment at a time so that no vault has to fit in
  memory, and generates and checks the vectors (`vectors`), which are small enough to build in
  memory with the same functions. It is also the recovery path for users, so it runs on the system
  Python of macOS, 3.9, and depends on `cryptography` alone; its ustar writer and reader are its
  own, because the vectors compare bytes. Its dependencies are pinned with hashes in
  `scripts/cuevault-requirements.txt` and go into a venv under `build/`, never into the system or
  your home directory:

  ```bash
  python3 -m venv build/cuevault-venv
  build/cuevault-venv/bin/pip install --require-hashes -r scripts/cuevault-requirements.txt
  ```

  The pins are the newest versions that still support Python 3.9. Renovate cannot tell which release
  of a package still does, so `renovate.json` holds back the cffi and pycparser releases that
  dropped it and caps cryptography below 51 and typing-extensions below 4.17. Lifting a cap, or
  landing any update of the file, means checking on PyPI that every pinned version still declares
  Python 3.9 support (`Requires-Python`), that every hash comes from PyPI and that the hashes cover
  the CPython wheels for macOS arm64, manylinux x86_64 and aarch64 and Windows x86_64, and that a
  fresh venv installs the file with `--require-hashes`. CI's vault job (see
  [What CI checks](#what-ci-checks)) fails when a pin no longer supports Python 3.9, but it installs
  only on Linux x86_64.
- **Vectors change here only.** `fixtures/vault/` holds the canonical vectors: `vectors.json` with
  every input and expected value, and the `*.cuevault` files. A vector changes by editing the inputs
  in `vectors.json`, then
  `build/cuevault-venv/bin/python scripts/cuevault.py vectors fixtures/vault` rewrites the expected
  values and the files, and `… vectors --check fixtures/vault` verifies them, as CI does;
  `fixtures/vault/README.md` describes the schema. Cue Vault's repository keeps an identical copy of
  `vectors.json` and the `*.cuevault` files, not the README, refreshed by its
  `tools/sync-vectors.sh`, and its parity test fails on any file that differs while a checkout of
  this repository sits beside it. Cue Vault's Swift writer has to reproduce the positive files byte
  for byte; a format change lands as a pair of commits carrying the same format version, one here
  and one in Cue Vault's repository with its Swift codec and the synced copy of the vectors.
- **The vault reader.** `engine/safe/` reads a vault in plain Kotlin, without the Android framework,
  so `VaultVectorsTest` opens the vectors in place on the JVM, through the same random-access reader
  the phone uses: every positive case with its password and with its stored key, every accepted case
  to exactly its entries, and every negative case with exactly its category — or, in the order the
  phone checks a pipe, whose length it learns only from its copy, the credential before the length,
  the alternative a case names for a reader that learns the length late. `SafeVaultTest` runs the
  negative cases through the whole unlock as well, with the descriptor's length (exactly the
  category) and as a pipe (the alternative allowed). A format change updates it in the same commit.
- **The vault on the phone.** `system/safe/` and `data/safe/` hold it, named `safe` because
  `feature/drawer/vault/` is the drawer's A–Z index. `SafeVault` is the one entry point: its state
  flow, the unlock with the kept key or with the password, the lock and the settings. The CEK is
  kept sealed under a Keystore key that every use has to authenticate. An unlock reads the file's
  header, checks its layout against the length when the descriptor states one, obtains the key, then
  copies the rest of the same stream into `noBackupFilesDir/safe/` (`SafeCopies`, which removes the
  copy's name at once, so only its descriptor keeps it) and has `VaultReader` verify every segment
  and index the archive in one pass. The session keeps the copy, the CEK and the index;
  `SafeDocumentsProvider` decrypts what a read touches on its one reading thread, with a small cache
  of segments, so the phone's memory grows only with the index, capped at `SAFE_MAX_ENTRIES` files
  and directories, and the vault has no size limit but the free storage. Its document ids are a
  random token drawn at every unlock and the number the session's index gives the document, never
  its path, which the system's picker would keep with its recents (`SafeDocumentIds`), so no id,
  grant or stored URI of one unlock names anything in the next, and the lock revokes every grant on
  the authority while the provider is still enabled. Disabling it then makes Android kill any app
  that still holds one of its descriptors (`REASON_DEPENDENCY_DIED`); that is accepted, and the
  README warns about it. `SafeReadGate` fails each read of a descriptor past its session's limit and
  has the main thread lock it, and a segment that no longer verifies fails its read and posts the
  lock the same way, never locking on the reading thread. A lock bumps a generation that the copy
  and the index pass check at every chunk and segment, so it stops an unlock under way at once.
  `SafeVaultTest` runs the state machine against the vectors with fakes for the Keystore, the prompt
  and the file, and a real copy in a temporary directory; the Keystore, the prompt, the provider and
  the reservation of storage need a device. `feature/settings/safe/` is the settings screen with the
  password dialog, the one place a password is typed, and the actions `vault_toggle`, `vault_unlock`
  and `vault_lock` go through `ActionExecutor` like `mac_lock`, with `vaultTapOf` deciding what a
  tap does: a tap that needs the user — no vault yet, the password, the file again, an error — opens
  that screen rather than putting Material UI on the home screen. The `vault_unlocked` condition
  reads `SafeConditions`, a provider over the session in memory that registers nothing: a session
  past its limit reads as locked there before anything locks it, and while the reading is collected
  — by the home screen, or for an event's five seconds — a wait for the limit turns it false on time
  and ends with the collection.

### The reader

The reader, Cue: Feed & Follow, is part of `:app` but runs as an app of its own; the README's
[Cue: Feed & Follow](README.md#cue-feed--follow) describes what it does. `feature/reader/` holds its
activity, screens, graph and process session, `data/reader/` its database, rules, parsers and
network client, and `system/reader/` what talks to Android — the launcher's facade `ReaderLink`, the
backup's bridge `ReaderConfigProvider`, Coil (`ReaderImages`), the platform's parser, image decoder
and connectivity check (`ReaderPlatform.kt`), the WebViews and the process's exit. `data/reader/` is
pure Kotlin by sub-package: `text` (entities and cleaning), `feed` (time, XML input, the parser,
pictures), `html` (a page's head), `net` (the address filter, the client, redirects, the fetcher),
`db` (Room), `load` (the rules, the trigger, the store and the loader), `sources`, `icons`, `opml`,
`tabs`, `web` and `backup`, with `ReaderUrls`, `ReaderRepository` and `SiteData` beside them. What
the backup's checks share with the reader is in `:engine`'s `data.reader` — the model with its caps
(`ReaderConfig.kt`: `ReaderConfig`, `ReaderLimits`), the address rule `ReaderAddress` and the stored
form `ReaderUrlForm` — beside `checkReaderConfig` in `data.scenario`'s `ReaderCheck.kt`. Its tokens
are `Tokens.Reader` in `:designsystem`.

#### Its process and the boundary

- **A process of its own.** `ReaderActivity` runs in `:reader` with a task affinity of its own
  (`${applicationId}.reader`) and the default launch mode, so an article's Custom Tab, opened
  without `NEW_TASK`, lies in the reader's task and the icon brings that task back as it was;
  `singleTask` would close the article. `CueApplication.onCreate` returns at once in that process
  (`isReaderProcess`), before the vault's copies are discarded and `AppGraph` is built: `cue.db` and
  `settings.json` assume a single process, and discarding the copies there would pull them from
  under an unlocked vault. The reader's Metro graph, `ReaderGraph`, is one per process through
  `ReaderGraphs.of`, built off the main thread at the activity's first start; `ReaderGraphs.peek`
  reads it without building it.
- **The switch is the component.** `ReaderActivity` is declared disabled, and whether it is enabled
  is the reader's on and off, so the switch outlives a restart and cannot disagree with a stored
  flag; `ReaderLink` switches it with `setGatedComponentEnabled`. `open_reader` starts the reader
  through `LauncherApps.startMainActivity`, as a launcher's icon does: only an intent equal to the
  task's root brings the task back with its article, and one with the component alone would stack a
  second `ReaderActivity` over the Custom Tab, so an instance that is not the task's root finishes
  at once (`isTaskRoot`). The drawer's app list carries `ReaderLink.switchCount` in its stamp, since
  a change of the app's own components is no change of the app list. `ReaderActivity` is in
  `allowedExported` and reads nothing from its intent.
- **Start and stop belong to the process.** The activity is rebuilt for a theme or a language, so
  each instance holds a `ScreenLifecycle` whose stop reaches the process's `ReaderSession` through
  `ReaderGraphs.peek`, and instances started at once are counted (`StartedScreens`): only the last
  stop ends the work. A stop cancels the loading, every call of the reader's client —
  `ScreenBoundClient` watches the dispatchers of the feeds' client and Coil's, and evicts the pool
  once the last call is done — and the scope in which `ReaderSession.onScreen` runs the user's own
  network work, such as looking up a source. Writes the user started run in `NonCancellable`, so
  leaving does not cut them in half.
- **One name for each file.** `ReaderFiles` names them: `reader.db`, `cache/reader-images` (Coil's
  disk cache, 24 MB) and the WebView's data directory, which `ReaderWebViews.prepare()` gives the
  suffix `reader` before anything in the process touches Chromium — a WebView, a feature check, the
  cookie store — so it is always `app_webview_reader`, its cache `cache/webview_reader`.
  `ReaderFiles.everRan` tells by these three whether the reader ever ran; the launcher does not
  start the process for an export or a switching off when it did not. The bridge's transfer files
  live in `no_backup/reader-transfer`.
- **The boundary is a rule, not a module.** Room and DataStore assume a single process, so
  `ReaderProcessBoundaryTest` holds the line: the reader's code imports nothing of the launcher and
  never names its database, settings or graph; the launcher knows the reader only through
  `ReaderLink`, which lives in the launcher's process and alone of the reader's files may import
  `isGatedComponentEnabled`, `setGatedComponentEnabled`, `ReaderBackupLink` and `ReaderExport`;
  nothing that runs in the reader's process names `ReaderLink` — the test looks for the name, not an
  import, since the two share a package; and the shared `app/…/designsystem` reaches neither `di`,
  `data` nor `system`. What `:engine` declares in `data.reader` (not `internal`) is plain classes
  without state, shared by both sides, so the backup's checks are the reader's own.

#### The bridge for backups and switching off

`ReaderConfigProvider` is the launcher's one way into the reader's data, which only the reader's
process opens. It is not exported and grants no URI permissions, so only the app's own uid reaches
it, and it stays enabled while the reader is off, since switching off goes through it. Its `call`
knows three methods; `export` and `replace` answer in a `Bundle` under `result`, `disable` with
`Bundle.EMPTY`:

- **`export`** writes the sources and tabs into a transfer file and answers its name.
- **`replace`** replaces the sources and tabs with a transfer file's in one transaction
  (`ReaderBackup`): a source with the same stored address keeps its id, articles and what was read,
  a new one gets no article, so its first loading brings its 20 newest, and the tabs are the file's
  in its order. It answers `done` right after the transaction; the rest runs after the answer, held
  by `ReaderProcessExit.hold`: Coil drops the removed articles' pictures, and on the main thread the
  dropped tabs' WebViews are destroyed (`ReaderWebViews.destroyTabs`, which also keeps their ids
  from opening again) before their websites' data is cleared, as `SiteData.clearedByRestore`
  decides.
- **`disable`** empties Coil's caches — through the graph if the process has one, otherwise by
  deleting the directory — and, if the WebView's data directory exists, destroys the live WebViews
  on the main thread and clears the HTTP cache through a temporary WebView, waiting 4 s at most;
  logins and the websites' storage stay.

`ReaderLink` calls it through `ReaderBridgeCalls` over an unstable client, since a stable one would
have the system kill the launcher with the reader should the reader die. A binder call cannot be
interrupted, so the call runs in the process scope and `ReaderLink` waits 5 s for it: a hung reader
holds one IO thread, not the switch, and a later `enable` is not blocked. A `DeadObjectException` is
retried once on a new client, since a client acquired just as the reader's process ended holds the
dead one and only a new one starts the process again. The answer is `Answered`, `Failed` — a
`RemoteException`, a second `DeadObjectException`, a failure thrown in the provider's `call`, which
arrives rethrown, or a missing provider — or `TimedOut`; every failure is logged. Switching, export
and replace hold one lock (`switching`), so they never overlap.

`ReaderTransfer.write` names each transfer file in `ReaderFiles.transfer` a random UUID with
`.json`, and the reader takes only a bare name of exactly that shape — no path, no `..` — of at most
16 MB (`ReaderTransfer.MAX_BYTES`). Before each export and replace the launcher deletes what earlier
calls left there once older than a minute (`ReaderTransfer.clean`), so a reader that answers late
keeps the file it took. `ReaderTransfer.take` renames the file to `<name>.taken`, reads that and
deletes it whatever it held; after a timeout the launcher tries `ReaderTransfer.withdraw`, a delete
under the first name. If that succeeds, the reader never took the file and the restore reports the
reader not restored; if it fails, the reader took it and finishes, so the restore reports success
and switches the reader as the file asks (`handedOver`, `replaceThroughFile`). A reader that never
ran is not started for an export (`ReaderLink.exportPlan`): off, it gives no part; on, an empty one.
`ConfigBackup.restoreInOrder` restores the reader before the home screen and switches it only when
the file asks for another state; a replace that fails leaves the reader, switch included, as it was.

Switching off runs in a fixed order, so nothing can start the reader in between: the state, under
the lock `ReaderLink.open` starts the reader under — a start either finishes and its task is closed
next, or finds the reader off — then the component, then every task whose root is `ReaderActivity`
(`getAppTasks` and `finishAndRemoveTask`, which takes an article's Custom Tab along), and last the
bridge's `disable`, only if the reader ever ran. A reader that cannot be reached, fails or hangs is
switched off all the same, its cache left until the system or the next switching off clears it. A
process started for `disable` ends itself 8 s after the call when the WebView's data directory
exists, since `clearHttpCache` goes through `prepare()`, which sets `loaded`; otherwise it stays an
empty cached process until the system reclaims it.

The backup's part passes `checkReaderConfig` in `:engine` before anything is applied, with the
reader's own caps and address rule: `ReaderLimits` (500 sources, 50 tabs, 200 characters a name) and
`ReaderAddress.check`, which returns exactly the form the reader stores — OkHttp's
`HttpUrl.toString()`, written without OkHttp in `ReaderUrlForm` — with duplicates judged in that
form; the reader stores an address only when OkHttp's form is the one the check saw. The part's
traps:

- **An absent `reader` means "do not touch".** `LauncherConfig.reader` is null for a file without
  the part, and a null leaves the reader as it is, where a missing part of the launcher restores its
  default; so the null is never written (`EncodeDefault.Mode.NEVER`).
- **`reader` is not in `CONFIG_FIELDS`.** `ScenarioReader` takes a file for a whole configuration by
  those fields; a file of a reader part alone would otherwise count as one and restore every other
  part to its default, emptying the home screen.
- **`enabled` is optional.** Without it a restore keeps the switch as it is (`restoreInOrder`), and
  the preview says *Switch unchanged*; it is never written as null either.

#### Feeds, the network and the parser

- **One client.** `readerHttpClient` serves feeds, pages, icons and pictures: `MODERN_TLS` only, so
  OkHttp itself refuses a plain `http` the app-wide cleartext permission (kept for Home Assistant)
  would let through; at most 6 requests, 2 per host; no redirect followed by OkHttp —
  `ReaderRedirects` follows at most 5 and passes each step, the first included, through
  `ReaderAddressGuard`, which refuses anything but `https`, credentials and an address literal that
  is not public, because OkHttp connects to a literal without asking `Dns`; and `PublicDns`, which
  keeps only a name's public addresses, by the ranges of `PublicAddresses`. Coil runs on
  `newBuilder()` of the same client with a dispatcher of its own and `ReaderBodyLimit`, 4 MB a
  picture.
- **OkHttp needs its context by hand.** The manifest removes OkHttp's startup initializer, and
  `androidx.startup` does not run in `:reader` anyway, so `ReaderHttp` calls
  `OkHttp.initialize(application)` before the first client and the first `topPrivateDomain()`;
  without it OkHttp has no public suffix list.
- **The platform's parser.** On the phone the parser is `Xml.newPullParser()` (`PlatformXml`), set
  up by `readerSettings()`: namespaces and the relaxed mode on, `FEATURE_PROCESS_DOCDECL` off and
  checked off, so no DTD is read and no entity expanded. It reads decoded text from `XmlBytes`,
  which picks the charset — BOM, the HTTP header, the declaration, UTF-8 — with one fixed exception:
  Apache's default header ISO-8859-1 gives way to a declaration of another charset
  (`XmlBytes.chosen`); without a BOM a declared UTF-16 or UTF-32 counts as none, since a declaration
  legible in ISO-8859-1 was written in an ASCII-compatible charset. Its `MarkupReader` fails a
  single tag over 64 k characters and stops at the root's end tag, which also tells a whole document
  from one cut short. Caps: 5 MB a body, 2000 items read and the 200 newest kept, 32 k characters of
  raw text a field.
- **kxml2 on the JVM is not the phone's parser.** The unit tests parse with kxml2 2.3.0, a test
  dependency whose `org.xmlpull` classes win over the stubs of `android.jar` on the test classpath
  (a test checks it). It differs from the phone's `KXmlParser` in five ways: `&nbsp;`, an undeclared
  prefix such as `media:`, whitespace before `<?xml`, an invalid character reference like
  `&#xFFFFFFF;` — which kxml2 passes and the phone fails — and a truncated document, which kxml2
  closes by itself. The JVM tests assert none of these; the probe's `parser` runs them on the
  emulator.
- **The SQL runs for real.** Every statement of `reader.db` is a constant in `ReaderSql`, which the
  DAOs use, and the tests run them unchanged on SQLite through `sqlite-jdbc`, a test dependency,
  with the schema created from the exported JSON in `app/schemas/`: `ReaderSqlite`, `JdbcLoadDao`,
  `JdbcTransactions` and, in `ReaderTabsTest`, `JdbcTabDao`. So the loading's rules — the first 20,
  the cap of 200, forgetting keys after 14 days, removing a source, merging an article two feeds
  list — are tested on the real SQL.
- **Logging.** `android.util.Log` throws in JVM tests, so the reader logs through `ReaderLog`, which
  on the phone is `Log.w` under `CueReader`.

#### The article list

`ArticleListModel` (`ArticleList.kt`) builds what Articles shows off the main thread: the first
screen from its own rows, then the whole list from the keys of every article (id, time, read,
picture, big picture), with the rows of only a window of 40-article chunks around the screen
(`ArticleWindow`). `ArticleLayout.of` (`ArticleDays.kt`) groups the keys by the local day of
`publishedAt` — an article without a date stores there the time it was first seen — gives each day
its header and bounds and each article its segment shape and kind (`TEXT`, `IMAGE`, `BIG`), and maps
articles to the lazy list's items and back. It also holds the ids as a `LongArray` with an index
from id to position (`ArticleLayout.indexOf`, an `androidx.collection` `LongIntMap`) and the highest
id, so the anchor, the *N new* pill and a restore find an article without walking the list on the
main thread. Today and Yesterday are decided whenever the layout is built; there is no timer for
midnight. The chips' unread counts are one query, `UNREAD_COUNTS`, observed by `UnreadCountsModel`,
and the chips' rules (twelve sources, then *More*, the source picked from it pinned after *All*) are
the pure `SourceChipRules`.

The sort is only the query's `ORDER BY`: item 0 is the top of every list, in either order. What
moves the list is `ListMove` (`ArticleListRules.kt`), a pure function, and `ListPlacement` is the
one place that carries it out.

- **A load's articles are shown at once.** `ReaderLoader` stores each feed as it answers, so a stop
  loses nothing, but `LoadState.shownUpTo` holds the new articles back: every query of a list, a
  count or a mark takes it as `:upTo`, the highest article id it may touch, since ids only rise. It
  is let go at the load's end, or after 5 s (`ReaderRules.REVEAL_MILLIS`) up to what has come by
  then, with the rest at the end — two redraws at most for the new articles, however many the feeds.
  A query that leaves `:upTo` out would bring the feed-by-feed jumping back, and a mark without it
  would read articles nobody has seen. Articles over a feed's cap still go as that feed is stored,
  and a source added during a load shows nothing until the reveal; one added after it, while slow
  feeds still run, is shown at once (`ReaderLoader.showAdded`).
- **A new list is placed in the frame that first shows it.** It goes to its top when it is another
  list — another source, view or sort (`ListKey`) — or when the reader was opened, the load brought
  new articles and the list was not touched since that load began (`ReaderNotices.opensWithNew`).
  Touched is scrolled, a card held, an article opened or marked, a day marked, or the list left for
  Sources or a website tab: the way back from there is no opening. An article counts from its tap
  (`ArticlesController.touched`), not from the reader's stop: new articles can come in the half a
  second between them. Otherwise it does not move: at its very top it stays there, elsewhere the
  article in sight keeps its place. The only wait is `ListMove.waits`: while a finger or a fling
  moves the list, or a card is held (`HeldCards`), a list of other articles waits for the rest,
  since a requested scroll would stop the fling and take the card from under the finger. Nothing is
  remembered from before the wait: what to do is decided when the list is placed, so a scroll's end
  never makes a jump of its own.
- **The anchor is an article, never a day's header.** The day headers are items of their own in the
  `LazyColumn`, so an article's index is not its item's: `ArticleLayout` maps between the two.
  `ListAnchor.anchorOf` takes the first article the stuck header leaves in sight, with its own
  offset, which may be negative; the list has no top `contentPadding`, so the header sticks to the
  very top and the offset counts from zero. The list keeps the place itself, because the lazy list
  follows its first item by key only within about a hundred items of the old index (foundation
  1.13.1); where the article's item has not moved, it is left to that key, which also keeps the
  cards' animations. A new list and a requested scroll reach `layoutInfo` only with the next
  measure, so until then it is `stale` and nothing is read from it. A new width (a rotation) keeps
  the lazy list's first item and its pixel offset while the cards change height, so the saved
  article is put back under the stuck header instead (`ListAnchor.resizedPlace`).
- **A restore finds its article.** A restore after a process death takes the first screen when the
  saved article is in it, otherwise waits for the whole list, and finds the article by id, or the
  first after its time when a new process swept it away (`ListAnchor.restoredArticle`); until then
  only the header shows. The place belongs to the list it was saved in, its `ListKey`, which
  `SavedAnchor` saves with it: another list restores nothing. A list whose cards around the place
  are not read yet is not shown before they are, so no placeholder grows into its card above the
  article.
- **The *N new* pill** counts the articles above `ReaderNotices.seenUpTo`, an id that only rises: to
  the newest article whenever the end the new ones come to is in sight — the list's very top, or its
  last article when the oldest come first (`ListPlacement.seen`) — and on the pill's tap and its ✕.
  It is kept per process, so a rebuilt activity counts on, and the first whole list sets it, so a
  new process does not count what it restored. The tap goes to that same end through
  `ArticlesHeaderState.toNew`, which moves the large bar too, open over the top and collapsed over
  the end: a scroll the app makes passes no nested scroll.
- **An article's time is hidden in midnight's minute**, local or UTC (`publishedTime`): that is how
  a feed that gives only a date comes out, some with a few seconds added to keep the day's order.
- **Placeholders take their height from their kind** (`placeholderTextHeight`,
  `placeholderBigTextHeight` and the picture's `BIG_IMAGE_RATIO`), since a big card is taller than a
  row; otherwise the list jumps when the rows come.
- **The big card is decided by stored data only.** The parser keeps a second picture beside the
  thumbnail, `bigImageUrl`: the smallest candidate with a declared width that fills the card at its
  widest, otherwise the largest declared at least 560 px wide (`FeedImages.chooseBig`), and such an
  article gets `bigImage` when it is stored. Few feeds declare widths, so a thumbnail without a
  declared big picture is measured once it is shown: `ImageSizes` reads only the header of the file
  Coil already has on disk (`ReaderImages.sizeOf`), inside `ReaderSession.onScreen`, downloading
  nothing, and writes the size into the side table `image_size`; the next loading's
  `ReaderStore.sweep` moves the sizes onto their articles and sets `bigImage` from 560 px up
  (`APPLY_IMAGE_SIZES`). The side table is deliberate: writing into `article` would invalidate every
  observer of the list, so each picture shown would read the keys, the rows and the counts again,
  and a size applied only at a loading never changes a card's height under the user's eyes. The row
  query's `measure` column says which rows still need measuring. `ArticleLayout` makes the first
  `bigImage` article of each day `BIG`, never in Read today; the big card reuses the thumbnail's
  file when the feed declared no big picture, decoded at the slot's size, and a phone on its side
  draws it as a row.
- **The rows' shapes are made once, under 24 dp corners.** `SegmentedListItem` and its pressed and
  dragged shapes read the theme's large shape, which stays 16 dp for Sources and the sheets.
  `WithSegmentShapes` (`ReaderTheme.kt`) makes the four segment shapes once for the whole list under
  a `MaterialTheme` with 24 dp large corners and hands them to every row and placeholder
  (`SegmentShapes`), while the list keeps the outer theme: the card's menu is a popup that takes the
  theme where it is composed, and its groups read the same large shape, which must stay that of
  every other menu, as must the day headers', *Mark all as read*'s and the empty states'. A card
  composes its menu only from its first opening on.
- **Colours of the screen and the cards** come from `Tokens.Reader.screen` and `card`, a pair that
  takes different roles in light and dark (`readerScreen`, `readerCard` in `ReaderTheme.kt`); the
  rest take plain roles — a read card `surfaceContainerLow`, the tab bar `surfaceContainerHigh`, the
  sheets' rows `surfaceContainer`.
- **The list is read while the first frame is composed.** On the first start of a new instance or
  process, `ReaderActivity` collects `ArticleListModel.ui` off the main thread until the first
  complete list, while started, so the model's queries run beside the first composition, not after
  it; the screen's own collector then finds the list there, and a restore after a process death
  reports *Fully drawn* a frame after the first. Each list asks for its keys at once, beside the
  first screen and the labels. The labels are one `StateFlow` the header and the list share
  (`SourceItemsModel`), parsed only when a feed's name, title or addresses change, not when a
  loading writes its status; `PlainHost` reads a stored address's plain host without OkHttp, exactly
  as OkHttp would, and leaves anything else to it. `ReportDrawnWhen` in `ArticlesTab` reports *Fully
  drawn* once the list is loaded, so `am start -W` and the benchmark's `timeToFullDisplay` measure
  to the first list, not to the empty backdrop of the first frame.

Compose traps of the reader's screens:

- A card's swipe is its own `draggable` (`CardSwipe`), not `SwipeToDismissBox`. Its spring back runs
  through the drag's mutex, so a new drag catches the card where the spring has it, and it ends by
  setting the offset to exactly 0: the spring's steps add up to a float residue, and a card a hair
  off its rest would keep a dragged card's outer corners and the colour under it
  (`CardSwipe.dragged`, `side`).
- `LazyListState.layoutInfo.visibleItemsInfo` does not emit while the list scrolls without other
  items coming into view, so the saved anchor reads the place through `snapshotFlow` on `layoutInfo`
  itself, and an empty first frame after a restore must not overwrite it.
- The large top bar's nested scroll sits on the `LazyColumn` inside `PullToRefreshBox`, so the rest
  of a pull at the top first expands the bar and only then refreshes. The bar's expanded height is
  fixed, so `largeBarExpandedHeight` grows it by as much as the title and subtitle grow at a large
  font, measured from the font's size: a nonlinear font scale grows a line by more than it grows the
  line's height in sp, so `lineHeight.toDp()` falls short. On a phone on its side the chips sit in a
  small bar's title slot instead (`ArticlesCompactBar`).
- The large bar composes the one title lambda twice, under `displaySmall` and `titleLarge`, so
  `EmphasizedTitle` tells the row by the provided style.
- A second tap reaches the list after `onPause`, before the Custom Tab's window shows, so
  `ArticleOpener` holds a lock from the first tap (`claim`) until `onResume` (`resumed`), and gives
  it back when the launch fails.

#### Website tabs

`data/reader/web/WebRules.kt` decides as pure functions what `shouldOverrideUrlLoading`,
`shouldInterceptRequest` and `onPageStarted` do, which screen an error gets and whether the saved
state fits; `data/reader/tabs/` holds the tabs' rules and transactions; `SiteData` decides whose
data a removal clears, with the registrable domain passed in, since `okhttp-android` reads its
public suffix list from the assets and the JVM tests have none. In `feature/reader/`,
`WebTabController` owns the one WebView of an activity instance, its clients and its saved state
(`WebStateMemory`, only the open tab's, 96 kB in memory and, under 100 kB packed, in the activity's
state), `WebTabPane` draws the page and the reader's own screens, and `TabBar`, `TabsController` and
`TabSheets` are the bar and its actions. JavaScript is switched on in one place,
`WebTabController.configure`, with the settings beside it. Each call behind a WebView feature checks
`WebViewFeature.isFeatureSupported` at that very place, so lint sees it (`RequiresFeature`).
`ReaderActivity` takes `adjustResize`, without which the keyboard's insets do not reach the page.

#### The process's exit

A destroyed WebView leaves Chromium's connection pool and its renderer behind — 17 connections half
a minute after leaving a website, two still after six minutes — and WebView has no call that closes
them. So once `ReaderWebViews.loaded` is set — by any start of Chromium in the process: a website
tab, the deletion of a dropped tab's site data after a restore, or `clearHttpCache` when switching
off finds the WebView's data — `ReaderProcessExit` ends the process 8 s after the last screen
stopped or the last bridge call ended. A start of the screen calls it off, a configuration change
never starts it, and a later return is a cold start that restores the page from the saved state.
Screen off on a website tab is a stop like any other: keeping Chromium's pool alive with the screen
off would wake the radio, and the README lists the reload as a known limit. 8 s is below the cached
apps freezer's 10 s on purpose: a frozen timer runs only at the thaw, which may be the reader coming
back, so a timer more than 2 s late only waits again, and nothing ends while the process or the
reader's task is visible, under a Custom Tab or a file picker too. A bridge call holds the exit off
while it runs (`ReaderProcessExit.call`), and so does the work it leaves after its answer (`hold`,
60 s at most). Because of the kill, the cookie store is flushed whenever a tab's WebView is
destroyed (`WebTabController.drop`) and at every stop once Chromium is loaded: Chromium commits
cookies in batches, and a login on a tab left for Articles before the stop would be lost. The flush
blocks its thread, so it runs on `Dispatchers.IO` under `hold`. A process in which no WebView ran
stays an ordinary cached process. The decisions — late, in sight, exit, and the counting of calls
and holds — are the pure `ReaderExitPolicy`; `ReaderProcessExit` only gives it the clock, the timer
and the system's answers.

#### The debug probes

The debug build carries `ReaderProbeReceiver`, in the reader's process, for what the JVM tests
cannot do — the platform's parser and SQLite, the real network and WebView — and
`BackupExportProbeReceiver`, in the launcher's process, which reads a backup export as *Backups*
does, the reader's bridge included, and writes nothing. Both are behind `android.permission.DUMP`
like the bridge's fixtures and in `forbiddenInRelease`. The probe's commands, given as `--es probe`:

| Command | What it does |
|---|---|
| `parser`, `plans` | the cases where kxml2 differs, on the phone's parser; the query plans on the phone's SQLite |
| `smoke` | adds the `--es urls` feeds over the real network, fetches them twice and the first one's icon, then removes them unless `--ez keep true` |
| `sources`, `add`, `remove`, `clear` | lists the sources; stores addresses as sources without fetching, a slow one included; removes those stored under the `--es urls` addresses and no other; removes them all |
| `icons` | which sources' icons were asked for |
| `tabs`, `tabs-add`, `tabs-clear`, `bridge-tabs` | the tabs; `bridge-tabs` replaces them through the bridge as a restore would, which the emulator cannot do otherwise while the reader is on screen |
| `db-hold` | holds `reader.db`'s write transaction for `--el millis` |
| `webdata`, `cookies` | the WebView's data and cache sizes; the cookie store's count for the given addresses |
| `webview`, `webview-warm` | the first WebView's cost in a fresh process, with the features and the HTTP cache's default quota |
| `renderer` | ends the open tab's renderer as a crash would |
| `load-watch` | follows the loadings for `--el millis` and logs their times, counts and redraws, a second after each end, when its articles are in the list |
| `undo-mark` | makes the newest read stamp unread again, as *Undo* would, from Read today too |
| `forget-newest` | forgets the newest `--el millis` articles of the given sources with their keys and validators, so the next pull brings them back as new — the way to the *N new* pill on the emulator |
| `pictures`, `big-flags` | per source, the unread articles with a picture, a declared big one, a measured size and a big card, and the sizes waiting for the next loading; turns every big card off, or back on with `--ez keep true` |

```bash
adb -e shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.debug.reader.ReaderProbeReceiver --es probe parser
adb -e shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.debug.reader.ReaderProbeReceiver --es probe smoke --es urls https://example.org/feed.xml
adb -e shell am broadcast -n app.cue.launcher.debug/app.cue.launcher.debug.backup.BackupExportProbeReceiver
adb -e logcat -s CueReader CueBackupProbe
```

#### The reader's tests

- **Process and session.** `CueApplicationTest` holds the early return and the manifest's `process`
  attributes, `ReaderProcessBoundaryTest` the boundary, `ReaderBridgeTest` the bridge's authority
  against the manifest, `ScreenLifecycleTest` the stop of a rebuilt instance and of two at once,
  `ReaderSessionTest` the network check, the cancellation of `onScreen`, start and stop, a second
  start of the same screen and the load kind an interrupted import leaves for the next start, and
  `ReaderExitPolicyTest` the exit's decisions.
- **Backup.** `ReaderConfigFormatTest` and `ReaderAddressTest` in `:engine`, `ReaderBackupTest`,
  `ReaderTransferTest`, `ConfigBackupReaderTest`, `ReaderBridgeCallsTest` and
  `ImportReaderPreviewTest`; `ReaderUrlsTest` holds `ReaderUrlForm` equal to OkHttp's form on tricky
  addresses.
- **Network and feeds.** `PublicAddressesTest` holds the ranges and `PublicDns`, `ReaderNetTest` the
  client, the conditional requests, the redirects, the guard and the fetcher's answers,
  `ReaderBodyLimitTest` the body limit, `ReaderCapsTest` and `IconCapTest` the caps on items,
  fields, pictures and icons, `ReaderRulesTest` and `ReaderLoaderTest` the loading's rules and its
  run, `FeedParserTest` the parser, `OpmlTest` OPML, and `SourceFinderTest` adding a source.
- **The list and the tabs.** `ArticleListRulesTest` and `ArticleDaysTest` hold the layout, the
  anchor and the restore, `WebRulesTest` and `SiteDataTest` the website tabs' rules.
- **The background.** `scripts/background-audit.sh --reader` checks what the reader's process holds
  after it was left and after a backup export, as [Tests and checks](#tests-and-checks) describes.

#### On the emulator

Switch the reader on with **Cue: Feed & Follow** in the launcher's settings: the shell may not
`pm enable` an app's component, and nothing else switches it.

- **A late answer of the bridge** comes from freezing the reader's process:
  `adb -e shell run-as app.cue.launcher.debug kill -STOP <pid>`, the pid from
  `adb -e shell pidof app.cue.launcher.debug:reader`, then `kill -CONT`. The probe's `db-hold` makes
  a replace that has already taken its file answer after the launcher stopped waiting.
- **A renderer crash** cannot be had from `chrome://crash`: the address rule wants `https`, and no
  website may navigate to `chrome:`. The probe's `renderer` stands in.
- **A rebuild** of the activity comes from switching dark mode; turning the screen does not rebuild
  it, since the manifest takes those changes itself.
- **A key sent over `adb`**, Enter in the tab sheet say, leaves the tab bar showing a focus pill
  until the screen is touched: the system's keyboard mode, which touch never enters.
- **WebView DevTools** reach a tab through `adb forward` to `webview_devtools_remote_<pid>`, which
  prompts like every `adb forward`.
- **TalkBack** is on the emulator, but its speech cannot be read over `adb` nor driven by a script,
  so listening to it is left to a phone.
- **A screenshot test's preview name** must not contain a dot (`font-1.3`), which breaks the
  reference file's name; `ReaderPreviews` writes `font-130`.
- **The cold start** is `am start -W` on the reader's component after killing `:reader`, with *Fully
  drawn* in the output; with the reader's task still there it is a restore, which waits for a list
  that holds the saved card. Start it with the launcher's intent
  (`-a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000`): `am start -n`
  without the action and the category is not the task's root intent and stacks one more
  `ReaderActivity`, which finishes itself at once and so measures nothing.
  `./gradlew :app:assembleBenchmarkRelease` builds a minified build signed with the debug key, which
  installs with `adb -e install` beside the debug build, as `app.cue.launcher`.

---

## Tests and checks

```bash
./gradlew test detekt                     # unit tests + static analysis
./gradlew lintRelease                     # Android lint on the release variant, every app
./gradlew :engine:lint                    # Android lint on the shared engine, a JVM module
./gradlew :wearcontract:lint              # the same on the phone↔watch protocol, a JVM module
./gradlew verifyDebugMergedManifest       # no library starts code of its own, no open export or live boot receiver, in any app
./gradlew verifyReleaseMergedManifest     # the same, and the release is not debuggable, not backed up and carries no debug-only component
./gradlew verifyReleaseDependencyFloors   # every dependency floor still raises something
./gradlew licensee                        # every library's license has its text in LICENSES/
scripts/background-audit.sh               # on an emulator: nothing may run behind the home screen
scripts/background-audit.sh --watch       # with a watch paired: exactly the armed watch wakes
scripts/background-audit.sh --tv          # the same for the TV launcher, on a TV emulator
scripts/background-audit.sh --tv --switches-on   # with a background switch on: its exceptions reported
scripts/background-audit.sh --watch-app --serial=<watch serial>   # the watch app, on a watch emulator
scripts/background-audit.sh --reader     # the reader's process, after it was left and after a backup export
build/cuevault-venv/bin/python scripts/cuevault.py vectors --check fixtures/vault   # vault vectors
```

The last line needs the venv that
[The vault format and its recovery script](#the-vault-format-and-its-recovery-script) makes.

Unit tests are JUnit (Jupiter) and run on the JVM; the fixtures in `fixtures/scenarios/` double as
round-trip tests of the scenario format, and some tests read the README, the blueprints, the bug
report form, the Mac bridge protocol and its vectors
([The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app)) and the vault's vectors to
keep them in step with the code. The engine's tests live in `:engine`, beside the fakes, scenario
builders and vault fixtures in its `src/testFixtures/`, which the phone launcher's tests use as
well. The reader's tests parse the made-up files of `fixtures/reader/` with kxml2 and run the
statements of `reader.db` on SQLite through `sqlite-jdbc`, two test dependencies of `:app`, as
[The reader](#the-reader) describes, and `BaselineProfileFixtureTest` reads the benchmark builds'
`src/benchmark/`. Gradle does not see such reads, so the files are listed as inputs of the test task
in `app/build.gradle.kts`, `tv/build.gradle.kts` and `engine/build.gradle.kts`
(`testedRepositoryFiles`); a test that reads another one adds it there, or a change to only that
file leaves the tests up to date.

Screenshot tests render previews of the design system through layoutlib — a tile's glass and the
page indicator through a swipe — and of the reader's screens (`ReaderPreviews`, in both themes and
languages, at large fonts and in landscape too), and compare them with the reference images in
`app/src/screenshotTestDebug/reference/`. `./gradlew verifyDebugScreenshots` runs them; it fails
when a color channel of any pixel is off by more than 2 of 255, when an image has another size, when
one is missing and when a reference has no preview any more, so a run narrowed with `--tests` always
fails. A difference of 2 is let through because layoutlib rounds colors differently on Linux and on
macOS, by 1 of 255 on as much as a fifth of an image. The screenshot plugin's own
`validateDebugScreenshotTest`, which runs first, compares exactly, so it may list a preview as
`FAILED` that then passes: the verdict is the last task's. When the change of the look is intended,
`./gradlew updateDebugScreenshotTest` writes the references anew; look through the changed images
before committing them with the change. Layoutlib draws no glyph of the bundled icon font and no
network picture, so the reader's previews show pictures as plain areas.

`scripts/background-audit.sh`, with `[seconds] [--with-listener] [--vault-unlocked] [--watch]` and
`[--serial=SERIAL]` — or `--tv [seconds] [--with-listener] [--switches-on]` for the TV launcher,
`--watch-app [seconds] --serial=SERIAL` for the watch app and `--reader [seconds] [--serial=SERIAL]`
for the reader's process, all described below — sends a debug build of the launcher behind Settings
on a connected emulator and reposts a notification every two seconds, the way a progress
notification is updated. It then fails if the process holds a content observer, a registered
receiver, a binding to another app's service or one of its own other than the notification listener,
keeps the listener bound although the need it stored says nothing wants it, is in another state than
the one the listener calls for — a bound service while it is bound, otherwise the home state or a
cached one — or spent more than 0.3 s of CPU a minute. The one receiver it lets through is the Mac
bridge's single registration for the Bluetooth adapter's state and nothing else, and only while the
system binds the companion service. `--with-listener` grants notification access for the run; the
listener binds only while badges are on, a scenario watches notifications or a running tile waits
for one to end it. The vault's provider must be disabled and its reading thread absent, unless
`--vault-unlocked` says the vault was unlocked on the emulator before the run, with an automatic
lock longer than the run; then both must be there, and content observers under
`<package>.vault/document/` pass too — the cursor a file manager keeps on a vault folder it shows,
which lives in the launcher's process until the file manager lets it go or the vault locks. The
watch's wakes must all be off — no record in `watch_wakes.xml`, the Bluetooth receiver disabled, no
watch hold of the listener and no job of the package — unless `--watch` says a watch with Cue: is
paired and watch scenarios exist; then the armed ones are reported, and the receiver, the hold and
the calendar job have to be exactly those the record names. Either way the package may have no job
but that one. The reposted notification stays in the shade under the tag `cue-audit`, as the shell
cannot cancel it. With `--tv` it audits the TV launcher's debug build, `app.cue.launcher.tv.debug`,
on a TV emulator instead: it opens the launcher — and with `--with-listener` fails unless the
notification listener is bound while the launcher is on screen — then leaves it with Home, or for
Settings where it holds the Home role itself or its home service is bound, which would bring it back
over Google TV's home, and applies the same checks, with no listener bound at all afterwards and no
vault. A binding marked `DEAD` passes with a note: the system's accessibility manager can keep one
of the home service after the service was switched off while its process was dead, and it runs
nothing. It then reads the stored settings: with a key stored that the API has not turned down,
exactly one job of the package — the daily News refresh — must be registered and WorkManager's boot
receiver enabled; without one, no job and the receiver disabled; and the package may hold no alarm
either way. Last, no TCP socket of the package's uid may be listening in `/proc/net/tcp` or `tcp6`,
and none of the phone listener's `CueTvManage` threads may be left; with a phone paired, the run
exercises that listener. Both background switches must be off: no helper process of the package —
`app_process` running `HelperMain` with its `--package` — the helper's boot receiver disabled, the
home service not bound, and no socket of the package left on adbd's port 5555. `--switches-on` lets
the exceptions of a switch that is on through and reports them instead: for the home switch the
service's binding, its one receiver, of the screen going off and the screensaver, and the
bound-service state `BFGS` of the process; for YouTube resume detection the helper's process, with
the user it runs as, and its boot receiver, enabled in the main profile. A switch that is off is
held to the rule all the same. With `--watch-app` it audits the watch app's debug build on a Wear OS
emulator instead: it opens the watch app, leaves it for the watch face, waits, and then fails if the
package holds an alarm, a job, a location request, a wake lock or a dynamically registered receiver,
or if a service of it is still bound or running once the widget has rendered and the Data Layer
listener's binding has ended. With `--reader` it audits the reader's own process,
`app.cue.launcher.debug:reader`, which needs the reader switched on: it opens the reader as its icon
does, leaves it with Home after 8 s, waits 10 s — past the process's own exit after a website tab
and the render thread's tidying of the window — and watches it for the run's seconds, 60 by default.
The process must be gone, or cached and holding nothing: no WebView (the WebView package's APK in
its `maps`, since every process maps WebView's loader), no binding to another app's service, such as
a renderer or the browser's Custom Tabs, or to one of the app's own, no registered receiver, no
service of the app, no established TCP connection (`/proc/<pid>/fd` against `/proc/net/tcp*`), no
thread running in all of three samples a second apart, matched by thread id, and no more CPU than
the phone's limit; a process that appears during the wait started while nothing of the reader was on
screen, and fails the run. The icon brings back the task as it was left, so leave the reader on a
website tab for the run after one, and on Articles in a process where no tab ran for the run
without. Then `BackupExportProbeReceiver` reads a backup export through the reader's bridge, which
starts the process if it is not running; 4 s after the broadcast the script samples the process and
holds it to the same rule for the run's seconds, and another pid, or a process that came up after
the sample, fails the run as well. The launcher's own process is not audited in this mode, and the
Chromium processes of the browser a Custom Tab warmed up are not the reader's. With more than one
device connected — a phone and a TV emulator side by side — it stops unless `--serial=SERIAL` or
`ANDROID_SERIAL` names the one to audit.

### What CI checks

`.github/workflows/ci.yml` runs on every pull request and every push to `main`; any other branch can
be checked by hand from the Actions tab (*Run workflow*):

```bash
./gradlew assembleDebug assembleRelease lintRelease :engine:lint :wearcontract:lint test detekt verifyDebugMergedManifest verifyReleaseMergedManifest verifyReleaseDependencyFloors licensee
./gradlew verifyDebugScreenshots
```

The release build is in there on purpose: R8 and resource shrinking only happen in release, and a
missing keep rule breaks the release build while the debug build stays green. It comes out unsigned
and goes nowhere — CI never publishes anything; a release is the separate, manual step under
[Publishing a release](#publishing-a-release). `verifyDebugMergedManifest` and
`verifyReleaseMergedManifest` check each app's merged manifest against the `mergedManifest` block of
its build script — `app/build.gradle.kts`, `tv/build.gradle.kts`, `watch/build.gradle.kts`: they
fail when a library brings a provider or startup initializer outside the allowlist, and when any
component, the app's own as much as a library's, is a boot receiver that is not declared disabled or
is exported without a permission outside `allowedExported` — an `exported` given as a resource
reference counts as `true`. `allowedExported` names every entry another app must reach — in the
phone launcher its home screen, the reader's `ReaderActivity`, *Send to Mac*, the watch's link, the
Data Layer service, the two Bluetooth receivers and `HaEventReceiver`, plus the debug build's
Compose `PreviewActivity`, which Android Studio starts to run a preview on a device.
`BootManifestTest` and `TvManifestTest` hold what the source manifests remove. The release's check
also fails when its merged manifest is debuggable, by `true` or a resource reference, leaves
`android:allowBackup` anything but `false`, or carries a component `forbiddenInRelease` names — the
phone's bridge fixtures, the reader's probe, the backup's export probe, the benchmark builds'
`ReaderBenchmarkSeedReceiver` and `PreviewActivity`, the watch app's `WidgetPreviewReceiver` and the
benchmark builds' `BenchmarkSeedReceiver`; each app's release packaging and `check` depend on it, so
`assembleRelease` runs it as well. It reads only the merged manifest, so it needs no signing key.
`verifyReleaseDependencyFloors` fails when a floor in the `dependencyFloors` block of
`app/build.gradle.kts` no longer raises anything, because the libraries that bring the module ask
for that release themselves or no longer bring it, so a floor goes with the update that made it
pointless. `licensee` (the Licensee plugin) reads the license every library in each app declares and
fails on any outside the allowed list in the same files, which hold exactly the licenses whose texts
are in `LICENSES/` — so a dependency update that switches license, or pulls in a library under a new
one, cannot slip through. All of them are named on their own because `check` would pull in the
screenshot tests as well. Lint fails the build on any error in any app, and its security checks
(unsafe intent launches, mutable pending intents, receivers without an export flag, trust-all TLS,
backup rules, among others) are promoted to errors. The shared `:engine` and `:wearcontract`, JVM
modules without variants, have no `lintRelease`: `:engine:lint` and `:wearcontract:lint` check their
sources with lint's default severities, and fail on any error just the same, while an app's lint
sees them only as compiled jars, through checks that read bytecode, trust-all TLS among them. There
is no lint baseline: an error is fixed, or suppressed at the line with the reason next to it, never
hidden in bulk. Warnings stay visible in the report; the ones a security reader will look for — the
exported `HaEventReceiver` and cleartext traffic — are deliberate and explained in
`docs/security.md`. A step of its own then runs `verifyDebugScreenshots`, described under
[Tests and checks](#tests-and-checks), and blocks like the rest; when it fails, the run carries a
`screenshots` artifact with the rendered images, the differences and the results.

A second job, beside the build, runs in a `python:3.9-slim` container pinned by digest, because 3.9
is the oldest Python the vault format's reference script supports: it installs the script's pinned
dependencies into a venv and runs `scripts/cuevault.py vectors --check fixtures/vault`, see
[The vault format and its recovery script](#the-vault-format-and-its-recovery-script). It needs no
Gradle and takes seconds. `renovate.json` lets the image take digest updates only, never another
Python.

On `main` another job submits the resolved dependency graph to GitHub, which is what lets Dependabot
alerts see vulnerable libraries in a Gradle project: the release runtime classpath of the phone, TV
and watch launchers, which takes in the modules they share; the watch face has no code and nothing
to submit. Renovate (`renovate.json`) proposes the updates themselves and opens an update with a
`security` label as soon as an advisory names a version in use. Every action in the workflow is
pinned as [When the build changes](#when-the-build-changes) describes. The workflow's token is
read-only, except for the dependency job, which needs to write the graph.

---

## Translations

User-facing text never sits in Compose code: it lives in string resources, in two locales. Every
new or changed string goes into both `app/src/main/res/values/strings.xml` (English, the default)
and `app/src/main/res/values-cs/strings.xml` (Czech), under the same key. Czech has more plural
forms, so the two files differ in length; a key missing from one of them is a bug. The TV launcher,
the watch launcher and the watch face keep pairs of their own under the same rule, in
`tv/src/main/res/`, `watch/src/main/res/` and `watchface/src/main/res/`.

The Home Assistant blueprint has a Czech twin as well, kept in step as
[Rules the code follows](#rules-the-code-follows) asks. A new language means a new
`values-<locale>/strings.xml`, an entry in `app/src/main/res/xml/locales_config.xml`, and the
blueprint question settled — open an issue first so it can be planned.

---

## Documentation

`README.md` is the user documentation, ordered from the general to the specific: what the launcher
is and how it works; *On the phone*, with its screens and settings, scenarios with the catalogs of
conditions, tile content and actions, the Home Assistant setup, the Mac bridge, the vault, the
reader, the examples and scenarios made in an AI chat; *On a TV* and *On a watch*; *Reference*, with
backups, permissions, battery, privacy and security; and *The project*, with download, the roadmap,
contributing and the license. It is written for someone using the phone — plain words, the labels
the app shows, a short example where a description alone would not do — and leaves out how the code
works. [`docs/scenario-format.md`](docs/scenario-format.md) is the reference of the scenario JSON:
every field, the notification value rules, the envelopes and the import checks. This file is the
contributor documentation. **Every change ends with a review of the README and this file**: a
behaviour a user sees is not finished until the README describes it, a change to the build, the
checks or the rules above is not finished until this file does, and a change to the scenario JSON
not until the format reference does. Anything a user has to know, set up or work around belongs in
the README; internal refactors belong in neither.

`SECURITY.md` (reporting, and the security model in brief) and `docs/security.md` (the security
model: each area's mechanism and its accepted risks, and the tests that hold its claims) are updated
wherever they describe what a change alters — a security mechanism, an entry point, a data flow or
an accepted risk — but not for every small guard that hardens a mechanism they already describe.
`PRIVACY.md` (the privacy policy, also the one the Google Play listing links to) is updated whenever
a data flow it names changes.

Prose in every `.md` file is hard-wrapped at 100 characters, counted in characters rather than
bytes. Tables, fenced blocks and diagrams stay on one line however long they get, a wrap never lands
inside a `code span` or a link, and editing a sentence means re-wrapping its whole paragraph.
Examples in the documentation are in English. Prose names the launcher "Cue: React & Act", the Mac
app of the bridge "Cue: Relay & Reply" and the Mac app of the vault
"Cue: Vault & View (for Google Drive)", or "Cue Vault" for short, so they are told apart at a
glance; a bare "Cue:" only quotes what a screen shows, such as the watch app's label or *Do Not
Disturb (Cue:)*. The phone and TV launchers are labelled "Cue: React & Act" under their icons too.

---

## When the build changes

What has to follow a change to the build, and when:

| Change | What has to follow |
|---|---|
| A dependency update — a Renovate pull request or by hand | CI green, release build included. After a Compose BOM, AGP, Kotlin or R8 update, also run the release APK on a device: a keep-rule problem can compile and only fail at runtime. Regenerate the baseline profile when Compose or anything on the startup path moved. After a Compose BOM update, check that foundation's `ContentInViewNode` still animates with `BringIntoViewSpec.scrollAnimationSpec`: the TV rows' held-arrow jump (`PinnedLeftSpec`) overrides that deprecated member, and once foundation stops reading it the rows glide on every press without any error. A Kotlin update goes in only together with a Metro release that has an adapter for that Kotlin version (Metro is a compiler plugin), and only once Room's codegen is seen to run under it with KSP: the `*Dao_Impl` classes have to be in the APK. |
| An update of the watch face validator (`watchFaceValidator`) | The `:watch` build checks the validator jar's SHA-256 before running it, so a new version fails until `watchFaceValidatorSha256` in `gradle/libs.versions.toml` is restated: take the jar's SHA-256 from the Gradle cache (`shasum -a 256`) and check its SHA-1 against the `.sha1` Google Maven publishes beside it (`https://dl.google.com/dl/android/maven2/com/google/android/wearable/watchface/validator/validator-push-cli/<version>/`). |
| An advisory on a library the app gets only through another | When the library that brings it has no release with the fix yet, a line `floor(module, first fixed version, because = advisory)` in the `dependencyFloors` block of `app/build.gradle.kts` raises it: the plugin `cue.dependency-floors` turns it into a dependency constraint, and `./gradlew :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency <module>` shows the result. The floor names the first fixed release, not the newest, so nothing has to keep it current. Whether the release APK was exposed — R8 may have stripped the affected classes, the mapping in `app/build/outputs/mapping/release/` tells — goes into [Build and supply chain](docs/security.md#build-and-supply-chain) in `docs/security.md`. `verifyReleaseDependencyFloors` fails as soon as the libraries ask for that release themselves or stop bringing the module, typically on the Renovate pull request that updates them; the floor and its note there are removed then. |
| A new library | `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` shows what it pulls in. Nothing that reports anywhere — analytics, crash reporting, ads — belongs in the app, and of Google Play services only `play-services-wearable`, for the Data Layer to the watch, with the libraries it brings: each is allowed by exact version in the `licensee` blocks of `:app` and `:watch`, on the strength of the additional permission in `NOTICE`, which names them, and `:app`'s `LicenseNoticesTest` checks that `NOTICE` names every one `:app` pins and that `:watch` pins the same ones at the same versions — it compares only these Play services pins, not the rest of the two blocks. A provider or startup initializer such a library adds to start itself, or a component it exports without a permission, fails `check` in every app until it is removed in the manifest or allowlisted in the app's `mergedManifest` block; no library may bring a boot receiver or the boot permission into the phone launcher, which `BootManifestTest` holds, and in `:tv` and `:watch` a boot receiver a library brings has to stay declared disabled, which their merged manifest checks hold. If it talks to the network, `PRIVACY.md`, `SECURITY.md` and `docs/security.md` change with it. If it needs keep rules its own artifact does not ship, they go into `app/proguard-rules.pro`, `tv/proguard-rules.pro` for the TV launcher or `watch/proguard-rules.pro` for the watch app, with the reason. Its license goes into `NOTICE`, and its license text into `LICENSES/` and the phone and TV launchers' lists of licenses (`LicenseNotice` in `:app` and in `:tv`, with its title and covers line in both languages) if it is not there yet; each of the two `LicenseNoticesTest`s keeps its list and `LICENSES/` in step. The watch app has no such list: it packages every text in `LICENSES/` as it is (`cue.license-assets`). A license that is new to the project fails `licensee` until it is added to the `licensee` block in `app/build.gradle.kts` together with its text, in `tv/build.gradle.kts` too when the TV launcher uses the library, and in `watch/build.gradle.kts` when the watch app does — its `licensee` block allows only Apache-2.0, MIT and BSD-3-Clause besides the Play services libraries it pins. |
| The reader's libraries — `androidx.webkit` and Coil in `:app`, `kxml2` and `sqlite-jdbc` in its tests | After an `androidx.webkit` update, every call behind a WebView feature still checks `WebViewFeature.isFeatureSupported` at its place, and the probe's `webdata` and `cookies` show on the emulator that clearing a website's data and the HTTP cache still works. After a Coil update, the reader's `ImageLoader` still runs on `newBuilder()` of the reader's client, with the dispatcher `ScreenBoundClient` watches and `ReaderBodyLimit`, and the TV launcher's rows move with it. After a `kxml2` update, the JVM tests still pass without asserting the cases the phone's parser reads differently, and the probe's `parser` shows them on the emulator; `sqlite-jdbc` is shared with `:tv`'s migration tests. Coil and `androidx.webkit` are Apache-2.0, covered in `NOTICE` and the phone's `LicenseNotice`; the two test libraries ship in no APK. |
| A change to the reader's process after its screen stops — a WebView, a connection, a receiver, a call of the bridge | `scripts/background-audit.sh --reader` on the emulator, once after a website tab (leave the reader on one before the run) and once without, and `SECURITY.md`, `docs/security.md` and `PRIVACY.md` when it changes what the reader fetches, keeps or deletes. |
| `compileSdk`, `compileSdkMinor` or build-tools | The `packages:` line in **both** jobs of `ci.yml` installs the same platform and build-tools. |
| The JDK | `./gradlew updateDaemonJvm --jvm-version=<n>`, `CUE_JVM_TARGET` in `build-logic/` — the bytecode level of every module and detekt's `jvmTarget` — and `java-version` in both CI jobs move together. detekt 1.23.8 cannot run on JVM 25 or newer. Renovate does not propose a new major JDK, so the move is always made by hand. |
| The Gradle version | `./gradlew wrapper --gradle-version <x> --gradle-distribution-sha256-sum <sum>`, with the sum from [gradle.org/release-checksums](https://gradle.org/release-checksums) — the task refuses to drop the `distributionSha256Sum` that pins the download — and then `./gradlew wrapper` once more, so that the new version writes its own `gradle-wrapper.jar` and scripts. Never a hand edit of the URL; a Renovate pull request does exactly that and leaves the old jar behind. |
| A Room entity or DAO query that changes the schema | The database version goes up, a migration comes with it, and the schema exported into `app/schemas/` is committed. A user's database is never thrown away. The TV launcher's Continue database holds the titles the user hid there and the YouTube history, and follows the same rule, its schema in `tv/schemas/`; a new version adds its step to `ContinueMigrationTest` (see [TV background switches](#tv-background-switches)), which runs the migrations on a real SQLite file built from the exported schemas. Its News database is a cache the next refresh fills again: its version goes up, it starts empty — the titles hidden from News, which live beside the cache and go with their shows, included — and its schema in `tv/schemas/` is committed with it. The reader's `reader.db` follows the launcher's rule — a migration with every new version, its schema in `app/schemas/app.cue.launcher.data.reader.db.ReaderDatabase/` — and its JVM tests build the database from that exported schema, so a change shows up there at once. |
| The manifest — a permission, a component, an intent filter, an `exported` flag | `SECURITY.md` (the security model in brief) and `docs/security.md` (entry points and permissions) when an entry point or a permission changes, `PRIVACY.md` when data flows change, and the README's [Permissions](README.md#permissions) table. A component exported without a permission goes into `allowedExported` in the app's `mergedManifest` block, or the merged manifest check fails; every debug-only component goes into `forbiddenInRelease`, which keeps it out of the release — nothing fails when one is forgotten there. |
| A GitHub Action, new or updated | Pinned to a full commit hash with the version as a comment, because a tag can be moved to other code and a commit cannot; Renovate keeps existing pins current. `gradle/actions` is held on v5 on purpose: from v6 its caching is a proprietary component under Gradle's own terms of use, and `renovate.json` keeps it below 6. |
| Startup or the first interactions | Regenerate the baseline profiles, see below — the phone's with `:app:generateBaselineProfile`, the TV's with `:tv:generateBaselineProfile`, the watch app's with `:watch:generateBaselineProfile`, also after a change to its stack's screens or to the seed of `watch/src/benchmark`, and the phone's after a change to the reader's start or list or to the seed of `app/src/benchmark`. Over the TV's stress set, `build/tv-seed/suite.sh` stays within the budgets under [TV performance](#tv-performance). |
| What the TV's helper and launcher say to each other — `HelperProtocol`, `HelperArgs`, the provider's calls | `HelperProtocol.VERSION` goes up; no older counterpart is ever served (see [TV background switches](#tv-background-switches)). A new class the helper runs joins the list in `HelperClassesTest`, which keeps coroutines, Metro and Compose out of them, and the entry point and its lock field stay kept in `tv/proguard-rules.pro`. A change to what the helper reads or may do updates `SECURITY.md`, `PRIVACY.md` and `docs/security.md`. |
| What the phone and the watch say to each other — `:wearcontract` | An added optional field to a message keeps `WearProtocol.VERSION`; anything else raises it, and each app then shows the other as needing an update until both are. The hello — `HelloRequest`, `HelloReply` and `WearPaths.HELLO` — is the exception: it is how each side learns the other's version, so every version, past and future, has to read it, and it never changes but by an added optional field. A new path lives under `WearPaths.PREFIX`, and each app's manifest lists every path its listener answers exactly — the phone's held by `WatchLinkManifestTest` — so neither side wakes for anything else. |
| A new condition, action or content kind | Classify it for the watch: `watchSignal` for a condition, `watchRun` for an action, `watchBlocks` for what keeps a scenario off the watch. A condition classified `SIGNALLED` needs its wake in `watchWakeOf` — exhaustive, so a new state does not compile until it is decided there — or has to be one the Mac bridge's window reports; `WatchSupportTest` fails otherwise. Then `docs/scenario-format.md`'s table under [The watch](docs/scenario-format.md#the-watch) and the README's list under [Scenarios on the watch](README.md#scenarios-on-the-watch) follow. |
| Remote Compose, Glance Wear or the watch widget's look | Glance Wear, Remote Compose and Wear Remote Material move together, so Renovate proposes them in one pull request (`wear widget`). Two restricted calls ride on `@SuppressLint("RestrictedApi")` — `createReference` in `hostElapsed` and Glance's `captureRawContent` in `CueWidget` — so check that both still exist and behave; without the second the document's size is no longer logged or guarded. After an update, check on the emulator that the widget still costs the carousel no frame while it shows a timed stack (`build/watch-perf/widget.sh`, see [Watch performance](#watch-performance)) and that its glyphs still draw: a host that repaints for the minute of the day every second, or draws a glyph's lone path, changes what `HostClock.kt` and `GlyphVectors` work around. A new look of the widget renders its three picker previews again with `WidgetPreviewReceiver` (see [The watch widget](#the-watch-widget)), and every render is checked in the watch's log, where a document that fails to capture crashes the widget's process. |
| The look of a tile, the page indicator or the reader's screens, or a library that draws them | `./gradlew verifyDebugScreenshots`. When the change is intended, `./gradlew updateDebugScreenshotTest` and the new references in the same commit, once looked through. |
| The Home Assistant blueprint | Both blueprints change together, as [Rules the code follows](#rules-the-code-follows) asks. |
| The Mac bridge protocol — `docs/bridge-protocol.md` or `fixtures/bridge/` | The paired commit in the macOS app's repository and the version, as [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app) describes. `SECURITY.md` and `docs/security.md` change with anything in the pairing or the cryptography. |
| The vault format — `docs/vault-format.md`, `scripts/cuevault.py` or `fixtures/vault/` | The format version, the regenerated vectors passing `--check` and the paired commit in Cue Vault's repository, as [The vault format and its recovery script](#the-vault-format-and-its-recovery-script) describes. |
| `scripts/cuevault-requirements.txt` | The checks of its pins under [The vault format and its recovery script](#the-vault-format-and-its-recovery-script). |
| The signing key | Never into the repository; `keystore.properties` points at it, and it is backed up in two independent places. It cannot be replaced: Play keeps signing with its enrolled copy, but a lost key means no APK on GitHub can ever update an installed copy again, and a new key would also change the certificate under [Verifying a download](README.md#verifying-a-download). The watch face's key is under the same rule, see [Release build](#release-build). |

---

## Release build

The release build is minified and shrunk by R8, and it carries the baseline profile — it behaves
differently from the debug build, so anything meant for real use is worth testing in this form. It
also strips verbose, debug and info logging, through the same rule in the `proguard-rules.pro` of
`app/`, `tv/` and `watch/`; warnings and errors stay so that a bug report still says what went
wrong.

Two settings shape what gets published. The APK carries no dependency list: by default AGP embeds
one encrypted with Google's key, which nobody else can read and which stands between a published APK
and a rebuild of the same tag; the bundle for Play keeps it, since that is where Play reads it.
And the bundle is not split by language, because the launcher switches its language at runtime and
Play would otherwise install only the strings of the device's language.

Signing is driven by `keystore.properties` in the repository root: copy
`keystore.example.properties` to it and fill it in. The file is gitignored and so is the key it
points at; neither is in the repository, and without them the release build simply comes out
unsigned. The same key signs the APK published on GitHub and the bundle for Google Play, where it is
enrolled in Play App Signing as the app's own key rather than one Google generates — so a copy from
either source updates the other, and both carry the certificate listed under
[Verifying a download](README.md#verifying-a-download).

```bash
./gradlew :app:assembleRelease :tv:assembleRelease   # APKs in app/ and tv/build/outputs/apk/release/
./gradlew :watch:assembleRelease                     # the watch launcher: watch/build/outputs/apk/release/
./gradlew :app:installRelease                        # install the phone launcher on a connected device
```

The same `keystore.properties` signs the TV launcher's release APK; without it, `:tv` too comes
out unsigned.

It signs the watch launcher's release APK too, but not the watch face that APK carries. The face is
a package of its own, and a face installed on a watch is only ever updated by an APK signed with the
key it was installed with — with any other key the watch silently keeps the old face for good — so
it has a key of its own, which can never change either. Create it once, outside the repository, and
back it up like the app's, in two independent places: lost, it cannot be replaced, and the face
already pushed to every watch can never be updated again. `keytool` asks for the store's password,
which a PKCS12 store also uses for the key:

```bash
keytool -genkeypair -keystore <outside the repository>/cue-watchface.jks -storetype PKCS12 -alias cue-watchface -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Cue: React & Act watch face"
```

Then fill in the four `watchFace*` keys of `keystore.properties`, as `keystore.example.properties`
lists them: `watchFaceStoreFile` (that file, absolute or relative to the repository root),
`watchFaceStorePassword`, `watchFaceKeyAlias` (`cue-watchface`) and `watchFaceKeyPassword` (the same
password). A release build without them carries no default face, which is what CI builds; packaging
a watch launcher signed with the app's key but without the face's fails in
`requireReleaseWatchFaceKey` instead of publishing one with an unsigned face. Compiling, tests and
lint never ask for the face's key, but a plain `assembleRelease` or `bundleRelease` packages every
module, `:watch` included, which is why the commands above name each module. The debug face is
signed with `watchface/debug-face.jks`, which the first debug build generates, git ignores and
`clean` leaves alone; what deleting it does is a trap under [The emulator pair](#the-emulator-pair).

How the debug builds install beside the release ones is under
[Build and install](#build-and-install). R8 renames classes, so
`app/build/outputs/mapping/release/mapping.txt` is what turns a stack trace from a release build
back into something readable — keep the copy that belongs to the build you are running.

### Publishing a release

1. Set `versionName` in `app/build.gradle.kts` by [Semantic Versioning](https://semver.org/):
   `1.0.1` after `1.0.0` for fixes only, `1.1.0` for new features, `2.0.0` for a change that breaks
   something users rely on — a `schemaVersion` bump of the scenario format among them. Raise
   `versionCode` by one, whatever the step: it is the number Android compares and users never see.
   Play refuses a `versionCode` it has already seen, and an installed app only updates to a higher
   one. The version codes must be unique across all three artifacts of `app.cue.launcher` on Play:
   the phone counts from 1, the TV module owns the 100000 range and the watch module the 200000
   range.
2. Run the checks under [Before a pull request](#before-a-pull-request), `verifyDebugScreenshots`
   among them whatever changed, then build both artifacts of the phone launcher,
   `./gradlew :app:bundleRelease :app:assembleRelease`.
3. Install the release APK on a device and go through what a debug build cannot show: becoming the
   home app, a Home Assistant call, an import.
4. Upload `app/build/outputs/bundle/release/app-release.aab` to the closed test's track in Play
   Console. The bundle carries its own R8 mapping, so Play deobfuscates crash reports without a
   separate upload.
5. When the watch app changed, raise its `versionCode` in `watch/build.gradle.kts`, within its range
   (step 1), and its `versionName` by the same rules, and build it with
   `./gradlew :watch:bundleRelease :watch:assembleRelease`. `keystore.properties` has to name the
   watch face's key as well (see [Release build](#release-build)). Upload
   `watch/build/outputs/bundle/release/watch-release.aab` to the Wear OS track in Play Console (the
   Wear OS form factor is added once under *Test and release → Advanced settings → Form factors*);
   like the phone's, the bundle carries its own R8 mapping. On a watch, check that the release APK
   installs over the previous one and that the face it carries is updated with it. A release of the
   watch app alone is tagged `watch-v<versionName>`.
6. When the TV launcher changed, raise its `versionCode` in `tv/build.gradle.kts`, within its range
   (step 1), and its `versionName` by the same rules, and build it with
   `./gradlew :tv:bundleRelease :tv:assembleRelease`. Play's Android TV form factor shares the
   phone's track and artifacts, so every release on that track carries both bundles: the one that
   changed and the current one of the other, which Play otherwise withdraws. Upload
   `tv/build/outputs/bundle/release/tv-release.aab` there, and on a TV, or the TV emulator, check
   that the release APK installs over the previous one. A release of the TV launcher alone is tagged
   `tv-v<versionName>` rather than `v<versionName>`.
7. Check that the APK carries the certificate published under
   [Verifying a download](README.md#verifying-a-download)
   (`apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`), tag the commit
   `v<versionName>` and attach to the GitHub release the current APK of every launcher — the
   phone's, the TV's and the watch's, the ones that did not change included — each with its SHA-256
   (`shasum -a 256`) and the `mapping.txt` of its build (`app/`, `tv/` and
   `watch/build/outputs/mapping/release/`), so the latest release always holds all three for
   someone downloading by hand and for Obtainium, which looks only at the latest one. An unchanged
   launcher's files are the ones its own release carried.
8. Read `SECURITY.md`, `PRIVACY.md` and `docs/security.md` against what the release changed.

---

## Baseline profile

The profile lives in `app/src/release/generated/baselineProfiles/` and is committed, so it reaches
the APK even for someone who never runs the benchmark. It is not rebuilt as part of a normal build;
it is regenerated on demand, after changes that move startup or the first interactions:

```bash
./gradlew :app:generateBaselineProfile                               # regenerate, writes into app/src/release/
./gradlew :baselineprofile:app:connectedBenchmarkReleaseAndroidTest  # measure cold start
```

Both need a device or a running emulator — the module uses connected devices rather than a Gradle
Managed Device, so nothing is downloaded and nothing starts on its own. Commit the two changed
`.txt` files; large diffs are normal, the order of methods differs from run to run.

The journeys profile a home screen as a user has it, not the empty one of a fresh install. Before
collecting, and before measuring, `seedHome` dismisses the onboarding and imports
`fixtures/baselineprofile/home.json` through the same `ACTION_VIEW` import a shared file takes: the
test APK serves it from a provider of its own with a read grant, and the journey confirms the
preview. The fixture is a whole configuration — bento tiles that need no trigger and no permission,
with a 2×2 stack and a 1×1 dynamic folder, a folder, the search bar and a full dock, and the widget
panel as a fresh install leaves it — and `BaselineProfileFixtureTest` keeps it so, laying it out
with the real engine. Restoring it replaces the home screen, both docks, the widget panel, the
appearance, the gestures and the drawer settings with their hidden apps, so the journey seeds only
an `app.cue.launcher` signed with the same debug key as the test APK. An import only ever adds
scenarios alongside, so it runs only while neither the folder *Tools* nor the tile *Wind down* is on
the home screen; finding one without the other fails the run with a request to uninstall
`app.cue.launcher`, and so does an import that does not end on the seeded home screen.
Cue: React & Act is started through the HOME intent, never the LAUNCHER one. Besides the cold start,
the journeys cover the widget panel, the folder, paging the 2×2 stack, the dynamic folder, the
drawer's vault, a query typed letter by letter with a typo in it and launched with Enter, and coming
back from another app the way the home button does.

The seed also switches the reader on, with two made-up feeds on a reserved domain,
`https://feeds.example.org/articles.xml` and `…/notes.xml`, and one website tab,
`https://example.com/`. No server answers the feeds: before each opening the journey calls
`ReaderBenchmarkSeedReceiver` (`app/src/benchmark/`, which the build script adds to
`nonMinifiedRelease` and `benchmarkRelease` alone, with `fixtures/reader/journey/` as their assets),
which writes both feeds from the assets through the reader's own parser and `ReaderStore`, as a
loading writes a fetched document, with their icons, the attempt made now — so the opening fetches
nothing for five minutes. It runs in the reader's process, behind `android.permission.DUMP`, which
the shell holds, and is in `forbiddenInRelease`; it answers `result=1` with what it wrote, or 0 with
the reason, which the journey checks. The articles' pictures point at `.invalid` and fail at once,
so the profile still covers the parser's choice of a picture and Coil's request; only the website
tab needs the network, and without it shows its offline screen. The test `reader` (`readerRoundTrip`
in `CueJourney.kt`) opens the reader as its icon does, flings through the list, opens Sources and
comes back, opens the website tab and ends back on Articles, inside the reader: its process ends 8 s
after its screen stops once a website ran in it, which could beat the saving of the profile at the
end of an iteration. `copyReleaseBaselineProfileIntoSrc` drops `Lapp/cue/launcher/benchmark/` from
both generated files, since no release app has the seed, and `BaselineProfileFixtureTest` holds the
seed's reader part to the reserved domain, the fixtures and what the receiver knows.
`StartupBenchmark` seeds `home-without-reader.json`, which `FixtureProvider` derives by dropping the
reader's part, so the home screen's cold start is measured with the reader off, as after a fresh
install. To try the seed by hand, install the benchmark build and the test APK with `adb`, run the
`reader` test alone with `am instrument` and `androidx.benchmark.enabledRules=BaselineProfile`, and
send the receiver:

```bash
adb -e shell am broadcast -f 0x20 -n app.cue.launcher/app.cue.launcher.benchmark.ReaderBenchmarkSeedReceiver
```

The connected test task removes the APKs it installed once the run is over, so every run starts from
a fresh install of the measured `app.cue.launcher` and seeds it again; the debug build keeps its own
data. The device's default home has to be another launcher — on the emulator the debug build. A
default home that is killed is started again by the system at once, so a cold start would not be
cold, `pressHome()` in the benchmark's setup would start the measured app itself, and the journeys'
way back home relies on the measured app sitting in an ordinary task rather than in the one the
system keeps for its home.

`:baselineprofile:app:connectedNonMinifiedReleaseAndroidTest` only collects the raw profile into
`baselineprofile/app/build/outputs/`; it is `:app:generateBaselineProfile` that merges it into the
committed files.

No journey reaches what starts the process with no home screen in it — the watch link service and
the watch's wakes, the notification listener with its badges, the Home Assistant event receiver and
the other manifest receivers — so `app/src/main/baselineProfiles/background-prof.txt` adds them by
hand with wildcard rules, together with the engine's rules, the Home Assistant read, the watch codec
and the JSON under them. AGP merges every `.txt` there with the generated profile into the APK, and
expands the wildcards before R8 renames anything (`expandReleaseArtProfileWildcards`, its result in
`app/build/intermediates/r8_art_profile/release/`). A rule that names no class is dropped without a
word, so a class renamed or moved out of those packages falls out of the profile unnoticed; check
the file after such a move.

The TV launcher has a profile of its own, in `tv/src/release/generated/baselineProfiles/`,
generated the same way by `:baselineprofile:tv` against a TV emulator or device:

```bash
./gradlew :tv:generateBaselineProfile                               # regenerate, writes into tv/src/release/
./gradlew :baselineprofile:tv:connectedBenchmarkReleaseAndroidTest  # measure cold start
```

With more than one device connected, `ANDROID_SERIAL=<serial>` in front of the command picks the
TV. Nothing is seeded: the journeys drive the home screen with the remote's keys only — along the
Continue row, through Discover and Apps, once down the settings panel — pressing OK on nothing but
the header's tabs and its gear, and each leg ends by checking that the launcher is still the
window in front, so a walk that strays fails the run instead of profiling a wrong screen. The
phone's traps hold in TV form: the measured APK is `app.cue.launcher` signed with the debug key,
so a release-signed TV build has to leave the device first — over one, the run reports BUILD
SUCCESSFUL and quietly reuses the stale profile — and the leftover of an interrupted run to
uninstall is `app.cue.launcher.tvbaselineprofile`. What the profile buys is for a TV to show (see
[TV performance](#tv-performance)): there, after `adb install`, the profile installer's broadcast
that `suite.sh` sends and `cmd package compile -m speed-profile -f` stand in for a day of
background optimisation. No journey reaches the home switch's accessibility service, which the
system binds often before any home screen ran in the process and whose `onKeyEvent` holds every key
of the TV until it returns, so `tv/src/main/baselineProfiles/` adds its package, `homeservice/`, by
hand, as on the phone.

The watch app has a profile of its own as well, in `watch/src/release/generated/baselineProfiles/`,
generated by `:baselineprofile:watch` against a Wear OS emulator or watch:

```bash
./gradlew :watch:generateBaselineProfile                               # regenerate, writes into watch/src/release/
./gradlew :baselineprofile:watch:connectedBenchmarkReleaseAndroidTest  # measure cold start
```

The connected tasks run on every device connected, and the watch app installs on no phone, so with
the phone emulator running beside the watch's, stop it or put `ANDROID_SERIAL=<watch serial>` in
front. Without a phone the stack would show nothing, so the measured build seeds itself, and only
the measured build can: the baseline profile plugin derives `nonMinifiedRelease` and
`benchmarkRelease` from `release` and copies `src/release` into them, so the release build's twin of
`DebugHooks` lives in `src/releaseHooks`, which the build script adds to `release` alone, and the
two derived builds get `src/benchmark` instead — a `DebugHooks` that, once
`files/benchmark_phone_in_range` exists, makes up only the phone's answers — the Data Layer's own
calls all run, the node list falls back to a made-up phone, and its hello, its content and its Home
Assistant states come from the hook — so the profile covers the real start path, and
`BenchmarkSeedReceiver`, exported behind `android.permission.DUMP` like the debug build's receivers,
which writes that file and stores a content of every layout, three of its cards with Home Assistant
states, through `WatchContentStore`. The made-up phone answers the hello and the content after the
delay the seed was given in milliseconds (`--el delay 1500`; 300 without it, never with -1), half
each, and the states after 120 ms, one card's text and another's light changing as they come. The
journeys send the seed with `am broadcast`, stop the process again so that a cold start stays cold,
start the app through the widget's intent, wait for the first card, which follows the skeleton once
the launch animation is over and the phone has answered, and in the second journey for its Home
Assistant state, scroll the stack down and back up twice and open it from the widget once more while
it shows; the benchmark measures the cold start to the stack, with the *Fully drawn* that
`ReportDrawnWhen` in `WatchHome` reports once the skeleton has given way. The phone's traps hold
here too: the measured APK is `app.cue.launcher` signed with the debug key, so a release build has
to leave the watch first, and the leftover of an interrupted run is
`app.cue.launcher.watchbaselineprofile`. On the emulator, macrobenchmark's capture of each iteration
takes about half a minute, and its `FrameTimingMetric` found no frames of the watch app, so the
stack's scrolling is measured by `build/watch-perf/app.sh` instead, see
[Watch performance](#watch-performance). The made-up phone lives in `src/benchmark`'s
`app.cue.launcher.watch.benchmark` package, with `DebugHooks` and `BenchmarkSeedReceiver` only
delegating to it, so that the build leaves the three out of both generated files by name once
`copyReleaseBaselineProfileIntoSrc` has written them (`benchmarkRule` in `watch/build.gradle.kts`);
a class added there that a release build has too would be left out with them. Trap: the plugin's own
`filter {}` (1.5.0) filters the baseline profile it merges but not the startup profile, which it
then merges into the baseline profile it saves, so the benchmark's classes came back through it. No
journey reaches the widget's render or the Data Layer listener, each of which starts a process of
its own, so `watch/src/main/baselineProfiles/` adds them by hand with wildcard rules — the widget,
the Data Layer, the glyphs, the codec, Glance and Remote Compose — which AGP merges with the
generated profile into the APK. To check what a watch compiles, install a `benchmarkRelease` APK and
run the commands below: `dumpsys package dexopt` then shows `status=speed-profile` rather than
`verify`, and the dumped profile in `/data/misc/profman/` carries R8's names, which
`watch/build/outputs/mapping/benchmarkRelease/mapping.txt` translates; uninstall `app.cue.launcher`
afterwards.

```bash
adb -s <watch serial> shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n app.cue.launcher/androidx.profileinstaller.ProfileInstallReceiver
adb -s <watch serial> shell cmd package compile -m speed-profile -f app.cue.launcher
adb -s <watch serial> shell dumpsys package dexopt | grep -A3 '\[app.cue.launcher\]'
adb -s <watch serial> shell cmd package dump-profiles --dump-classes-and-methods app.cue.launcher   # into /data/misc/profman/app.cue.launcher-primary.prof.txt
```

An emulator is treated as an untrusted device, so absolute timings from it mean nothing — only
before/after comparisons do. Two things in the report mislead on first reading: whichever of the two
test classes the variant disables is reported as a `<failure>` with an
`AssumptionViolatedException`, which is expected and does not fail the task, and the Gradle output
names no cause when a test really fails — that is in
`baselineprofile/app/build/outputs/androidTest-results/connected/<variant>/` (for the TV under
`baselineprofile/tv/`, for the watch under `baselineprofile/watch/`), in `TEST-<device>.xml` and the
`logcat-*.txt` next to it.

If a run fails with `Target package app.cue.launcher is not running` and that logcat shows
`Failed to mount /data_mirror/data_de/null/0/app.cue.launcher`, the emulator's storage mirror is
broken after the install/uninstall cycles the benchmark does, not the app. Reboot the emulator and
run it again.

A release build already on the device makes the install fail with
`INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match`, because the benchmark installs its
variants, signed with the debug key, under the same `app.cue.launcher`. The task still reports
`BUILD SUCCESSFUL` and **overwrites the committed profiles with the empty result**, so check
`git diff` afterwards: a run that collected nothing deletes both `.txt` files instead of rewriting
them. Run it on an emulator, or uninstall the release app first, which clears its data; a debug
build (`app.cue.launcher.debug`) is not in the way:

```bash
adb uninstall app.cue.launcher && adb uninstall app.cue.launcher.baselineprofile
./gradlew :app:generateBaselineProfile
```

---

## Commits and pull requests

- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/) and are in
  English: `feat: …`, `fix: …`, `docs: …`, `refactor: …`, `test: …`, `build: …`, `ci: …`.
- Keep a pull request to one concern. Before opening it, go through
  [Before a pull request](#before-a-pull-request).
- A change to the scenario format, a permission or a data flow is worth an issue first, since it
  touches the public contract, `SECURITY.md` or `PRIVACY.md`.
- Contributions are accepted under the project's license, GPL-3.0-or-later, including the additional
  permission (c) in `NOTICE` to combine it with the Google Play services client libraries.
