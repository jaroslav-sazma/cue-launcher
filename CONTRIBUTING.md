# Contributing to Cue: React & Act

Thank you for looking into it. This file is for anyone who wants to build Cue: React & Act, change
it or help with a release; what the launcher does and how to use it is in the [README](README.md).

## Contents

- [Reporting bugs and security issues](#reporting-bugs-and-security-issues)
- [Building](#building)
- [Rules the code follows](#rules-the-code-follows)
- [Translations](#translations)
- [Documentation](#documentation)
- [Tests and checks](#tests-and-checks)
- [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app)
- [The vault format and its recovery script](#the-vault-format-and-its-recovery-script)
- [When the build changes](#when-the-build-changes)
- [Release build](#release-build)
- [Baseline profile](#baseline-profile)
- [Repository layout](#repository-layout)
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

## Building

Cue: React & Act is Kotlin and Jetpack Compose (Material 3 Expressive), built for Android 17 and
newer (minSdk and targetSdk 37), in the Gradle module `:app`. Its scenario engine, the scenario
model the engine evaluates and the scenario format — the reader, the validator and the envelopes of
an import — live in `:engine`, plain Kotlin on the JVM without the Android SDK, which the TV
launcher shares for its scenes: one contract, read and checked by one parser. The design system core
— tokens, contrast, type, motion, glyphs and the theme — lives in `:designsystem`, which the phone
launcher shares with `:tv`, the TV launcher. That one is a separate APK under the same
applicationId, built with Compose for TV for Android TV 14 and newer (minSdk 34). Its v0 is complete
and has passed the design's acceptance test on the TV emulator, the child's profile included; what
is left is what only a real TV can show. The design handoff was the owner's and is archived — its
`tokens.json` lives on as the test resource `tv/src/test/resources/design/tokens.json`, which
`TvTokensContractTest` holds the TV tokens to — and what the launcher does for its user is in the
README under [On a TV](README.md#on-a-tv).

```bash
./gradlew assembleDebug      # APKs in app/build/outputs/apk/debug/ and tv/build/outputs/apk/debug/
./gradlew :app:installDebug  # install the phone launcher on a connected device
adb -e install -r tv/build/outputs/apk/debug/tv-debug.apk   # the TV launcher, on a TV emulator
```

The debug packages differ (`app.cue.launcher.debug` on the phone, `app.cue.launcher.tv.debug` on the
TV), but a bare `installDebug` still installs both APKs on every connected device; name the module.
Release version codes must be unique across both artifacts of `app.cue.launcher` on Play: the phone
counts from 1, the TV module owns the 100000 range. With a phone and a TV emulator running at once,
`adb -e` fails, since it finds more than one emulator; this file's `adb -e` commands then take
`adb -s <serial>` instead, with the serial from `adb devices`.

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

The emulator's Home key belongs to the Google TV home, as a TV's does until **Turn on Cue: as the
default home screen** is on. With it on, Home reaches this launcher from its accessibility service,
which swallows the key and starts `HomeActivity` with a `HOME` intent; `am start` with that intent
stands in for the key, and two in one `adb shell` call arrive some 30 ms apart, well inside the 450
ms of 2× Home, which starts the last launched title or app again. The service's start carries the
press's own time in `cue.pressed_at`, which 2× Home counts by; a start without it, `am start`'s
among them, counts by its arrival. Any `MAIN` intent counts as a press, except a start carrying the
service's `cue.rescue` extra. Only a `HOME` one also starts every row from its first item, and only
when it reaches a screen that stopped while the TV was on: start another app first, as below, since
one sent over the launcher in front is a Home in the launcher, and a screen that standby stopped
(`input keyevent KEYCODE_SLEEP`) keeps its rows. The service adds `cue.in_cue` to its Home when the
launcher is in front, and that keeps the rows too. `input keyevent` is no stand-in for the remote:
an injected key skips the accessibility service's key filter, so `input keyevent KEYCODE_HOME` lands
on Google TV's home — which a bound service then replaces with the launcher, as a rescue rather than
a press. The screensaver cannot be started from the shell, as `cmd dreams` wants root; it comes on
its own once the emulator stops keeping the screen on and the screen-off timeout is short. Those
three settings differ between images, so the block below keeps their values in a file on the device
before it changes them and puts them back from it afterwards. Ending the screensaver may count as
undimming the screen, after which the system keeps it on for ten minutes (`UndimDetectorWakeLock` in
`dumpsys power`), so no screensaver comes meanwhile. The emulator runs Google TV's screensaver, as a
TCL does, and the service's Home over it, a key from `uinput` below, ends it: over the launcher that
is all, with no `HOME` intent, so the screen comes back as it was, focus included; over another app
the launcher then starts as a return.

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
stress set under [TV performance](#tv-performance) — installs them and runs them. It is kept out of
git like the rest of `build/`, and so is the instrumentation's source beside it,
`build/tv-seed/services/Seed.java`, so rewrite both when they are missing. It replaces the code-less
SkyShowtime placeholder of the News setup below, which is signed with another key. Each run deletes
its app's rows and writes them anew with a fresh last engagement, which the Continue row takes for
watching them again: a title hidden there stays hidden only until its last engagement moves on, so a
run brings back what was hidden from that app, and the launcher drops the record of a hidden title
that left Watch Next. The titles hidden from News stay in `news.db`: with the launcher stopped,
removing it brings them back, along with the cache that the next refresh fills again.

```bash
sh build/tv-seed/services.sh                                                       # build, install, seed
adb -e shell am instrument -w org.jellyfin.androidtv/cz.cue.seed.Seed              # rewrite one app's rows, hidden ones come back
adb -e shell am instrument -w -e clear 1 org.jellyfin.androidtv/cz.cue.seed.Seed   # remove one app's rows
```

Its TV apps are few as well: Live TV, Settings, the Play Store and YouTube, so the dock starts with
YouTube alone, the only one of its default apps there, and the Apps grid fills a single row. The
dock lives in the same settings file; without its `dock` entry the next start picks the defaults
again. To try the grid's column rules on more rows, install a few placeholder TV apps: an APK with
no code — `android:hasCode="false"` on its `application` — whose manifest declares
`android.app.Activity` with a `LEANBACK_LAUNCHER` filter and a label is enough, linked with
`aapt2 link --target-sdk-version 34` and signed with any throwaway key. The target SDK matters:
Android 14 refuses to install an APK that targets anything below 23, and `aapt2` writes none unless
asked. The launcher picks installs and removals up while it is on screen.

The bell in the header lists the TV's notifications once the launcher has notification access. The
emulator's TV settings have the access screen, which the bell's card opens; many Google TVs lack it,
and on others a sideloaded build finds its switch greyed out as a restricted setting. Access is then
granted once over adb, with the command the card spells out under its button, which is also the
quick way here. The listener is bound only while the launcher is on screen, so a grant from adb is
picked up when the bell opens or the screen starts, and `dumpsys notification` lists it among the
live listeners only meanwhile. The shell posts plain notifications itself, but none that opens
anything: `-c` fails, as the shell may not create a PendingIntent for another package.
`build/tv-seed/notify.sh` builds and runs a code-only instrumentation, `cz.cue.notify`, that posts
one whose OK opens the system settings and cancels itself, and an ongoing one, which the bell
leaves out — it lists only what the user could also dismiss. It is kept out of git like the rest
of `build/`, and so is its source beside it, `build/tv-seed/notify/Notify.java`, so rewrite both
when they are missing. The shell's own
notifications go with the bell's *Clear all*.

```bash
adb -e shell cmd notification allow_listener app.cue.launcher.tv.debug/app.cue.launcher.tv.notifications.TvNotificationListener      # grant
adb -e shell cmd notification disallow_listener app.cue.launcher.tv.debug/app.cue.launcher.tv.notifications.TvNotificationListener   # revoke
adb -e shell "cmd notification post -t 'Doorbell' doorbell 'Someone is at the front door'"   # a plain one, from the shell
sh build/tv-seed/notify.sh          # one that opens the settings, and an ongoing one
sh build/tv-seed/notify.sh clear    # removes those two
adb -e shell dumpsys notification | grep -A6 'Live notification listeners'   # the launcher's only while it is on screen
```

The News row and Discover need a Streaming Availability key and at least one of the streaming
services' apps, of which the emulator has none. Placeholder apps under the services' package names
fill the gap — the same kind of code-less APK as above, under `com.netflix.ninja`,
`com.disney.disneyplus`, `com.wbd.stream` and `com.skyshowtime.skyshowtime.google`. Giving the
Netflix one a `VIEW` filter for `https://www.netflix.com` lets OK on a card take the title's link;
the others show the fallback to the app's own launch intent.

To spend no quota while working on News, point the debug build at a mock of the API. Only the debug
build reads `files/news-host.txt`: with a base URL there its refresh goes to that host, and its
network configuration lets it reach `10.0.2.2` over plain HTTP. The release build always talks to
the real API. The mock is a small Node script, `build/mock-sa/server.mjs`, kept out of git like the
rest of `build/`, so rewrite it when it is missing. It answers `/changes` with the documented page —
`changes`, `shows`, `hasMore`, `nextCursor`, 25 changes a page, newest first — for about fifty
deterministic shows spread over the last 31 days across the six mapped services, with every fourth
lacking an overview and every eleventh its images; it serves generated PNG posters and backdrops
under `/img/`, refuses an `output_language` the real API does not offer, and switches with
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
`cache/artwork`, so remove that with the app stopped. It takes any key in either header. Running it
binds a port, so it runs outside the sandbox.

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

### TV scenes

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

### TV management from a phone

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

A development client also speaks the phone's side, for what the phone's screens do not offer — a
raw request, or a change that moves the TV's version under a phone's edits:
`build/tv-manage/client.py`, a Python script kept out of git like the rest of `build/`, so rewrite
it from the protocol when it is missing. It speaks the phone's side of the handshake and records
with `cryptography` (X25519 and ChaCha20-Poly1305) and the standard library's HMAC for HKDF, keeps
the pairing it made — the `pairId`, the pair key and the endpoint — in `pairing.json` beside itself,
and takes the commands `pair <URI> [--name NAME]`, `state`, `config-get`,
`config-put FILE [--if-version N]` (the file holds the `config` object; without the flag it reads
the version first), `activate SCENE DURATION`, `off`, `unpair` and `raw '<request JSON>'`. A venv
with `cryptography` runs it; `build/cuevault-venv`, made for the vault script, serves.

The TV listens on the emulator's network, which the host does not reach, so the port is forwarded
with `adb forward` — a step that asks for approval, like every forward. The code's URI is in the QR
code on *Settings → Manage from phone*, and the debug build also writes it into
`files/manage-pairing.txt` while that page is open and started, so the client pairs without a
camera; the TV keeps its port from one start to the next, so the forward stays valid. Pair with the
page open; after that the listener runs whenever the launcher is on screen. Leave the emulator
without pairings: `unpair`, or **Remove** on the page, and drop the forward.

```bash
python3 -m venv build/tv-manage/venv && build/tv-manage/venv/bin/pip install cryptography
adb -s emulator-5554 shell run-as app.cue.launcher.tv.debug cat files/manage-pairing.txt   # with the code page open
adb -s emulator-5554 forward tcp:PORT tcp:PORT                                             # PORT from the URI's p=
build/tv-manage/venv/bin/python -I build/tv-manage/client.py pair 'cuetv:pair?v=1&h=…' --name 'Dev client'
build/tv-manage/venv/bin/python -I build/tv-manage/client.py config-get > config.json
build/tv-manage/venv/bin/python -I build/tv-manage/client.py config-put new-config.json
build/tv-manage/venv/bin/python -I build/tv-manage/client.py activate tv-evening one-hour
build/tv-manage/venv/bin/python -I build/tv-manage/client.py unpair
adb -s emulator-5554 forward --remove tcp:PORT
adb -s emulator-5554 shell "cat /proc/net/tcp6" | awk '$4 == "0A"'                        # listening sockets; the launcher's uid in column 8
```

The phone launcher pairs with the TV emulator the same way, through the host: with the TV's port
forwarded as above, the phone emulator reaches the host at `10.0.2.2`, so its code is the TV's URI
with `h=` changed to `10.0.2.2`, typed into **Enter the code manually** — the emulator's camera
shows a rendered room, not the TV, and the two emulators share no network the TV's advertisement
could cross, so a contact goes to the saved address only. The phone asks for local network access
on the TV screen first. **Save to TV** with the TV's launcher sent behind its own home screen shows
the queue; a colour picked on the TV between an edit and its save shows the conflict.

```bash
URI=$(adb -s emulator-5554 shell run-as app.cue.launcher.tv.debug cat files/manage-pairing.txt | sed 's/h=[^&]*/h=10.0.2.2/')
adb -s emulator-5556 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5556 shell "input text '$URI'"   # with the code field focused
adb -s emulator-5556 logcat -s CueTv
```

The parent PIN shows only in a child's profile, which the restricted profile described under
[Building](#building) stands in for, the one `pm create-user --restricted` makes: create it, install
the launcher into it, switch to it and open the page; `adb shell input text` types the PIN into the
focused field. Switch back and remove the user afterwards.

### TV background switches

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
nor towards 2× Home. Over anything else (`HomeAction.Wake`) the launcher starts after the Back.
Either way a screensaver that ended between the key and its answer takes no Back. A screensaver
already on when the service connects is known only by its window, and stands over nothing known:
Home over it counts as a return. Contract: every key of the TV waits for `onKeyEvent`, so it only
compares and assigns — no I/O, no allocation, no lock — and what it asks for starts after it
returns. Google TV's activity names are constants in one place and no public API: a version that
renames them leaves Home working, and Back on the Assistant's results unguarded. The service opens
the launcher when it connects only in the boot after one it ran in with the consent, told by
`Settings.Global.BOOT_COUNT` kept in the settings, or after the launcher's own crash or update in
front; never when it is first enabled. Where a vendor's app op keeps the launcher from starting on
its own, the main profile can grant it over adb for every profile, **Allow it with USB debugging**.
A TCL names the op `AUTO_START`, which `checkOpNoThrow` reads as `ignore` until it is allowed; it
binds the service while the launcher runs and refuses it after a restart, so the switch warns of a
blocked op with the service connected too, and turning the switch on puts the Allow page up as soon
as the screen is back and reads the op as blocked. The other names in `AUTO_START_OPS` are guesses.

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
  for `Navigated to …#/watch?v=<id>` — logd filters by the writing socket's uid, so no other app can
  log as YouTube, and `-e` keeps YouTube's other lines out of the helper; the pattern is not
  anchored, since Cobalt's own prefix (`… shell.cc:688]`) comes before it — and `HelperMedia`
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
still open YouTube. The stand-in, `build/tv-seed/ytstub.sh` with its source in
`build/tv-seed/ytstub/`, is kept out of git like the rest of `build/`, so rewrite it when it is
missing. What it has to do is what the helper reads of YouTube: log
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

### TV performance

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
installed. The debug build needs the mock's host and a saved key first, as above. `stress.sh off`
writes the demo rows again, removes the ten apps and refills the cache from the mock's fifty shows;
the shell's notifications go with the bell's *Clear all*.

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
never every row, the dock and the header. Where ↑ and ↓ lead out of a row follows the other rows'
remembered cards, so it is asked for when focus moves (`rowEdges`), not read while composing.
Anything derived from the titles — the filter panels' lines, the genres, Discover's rows — is
derived once per change of the titles, not per read or per filter step, which `DerivationMemoTest`
holds; the 800 News items themselves are built off the main thread. The debug build logs any disk or
network access on the main thread under the tag `StrictMode`.

The build needs JDK 21 — Gradle fetches it by itself through the toolchain resolver
(`gradle/gradle-daemon-jvm.properties`) — and the Android SDK with `platforms;android-37.1` and
`build-tools;37.0.0`. Android Studio writes the SDK's location into `local.properties` by itself; on
the command line `ANDROID_HOME` does the same.

What the modules' build scripts have in common lives in six convention plugins in `build-logic/`, a
build that `settings.gradle.kts` includes: `cue.jvm-target` sets the bytecode level of every module,
`cue.detekt` applies detekt with `config/detekt/detekt.yml`, `cue.junit5` runs the unit tests on
JUnit Jupiter and adds its libraries, `cue.manifest-verify` adds the merged manifest check of both
apps, each keeping its allowlist in its own build script, `cue.dependency-floors` turns an app's
dependency floors into constraints and checks that each still raises something, and
`cue.license-assets` packages `LICENSE`, `NOTICE` and `LICENSES/` into both apps' assets, where
their lists of licenses read them. They take their versions from `gradle/libs.versions.toml`, as the
modules do; whatever only one module needs stays in its build script.

The debug build is the package `app.cue.launcher.debug`, labelled *Cue: debug*. It installs next to
the release app instead of over it, with data of its own, so a phone that runs the release launcher
every day keeps it while a debug build is tried out; either can be picked as the home app.

---

## Rules the code follows

These are the conventions a change is reviewed against. Most of them exist because the launcher
runs all day on someone's phone.

- **Android 17 is the floor.** `minSdk` and `targetSdk` are both 37, so a runtime version check has
  no reason to exist, and nothing is kept working below it. The TV launcher is the one exception:
  its floor is Android TV 14 (`minSdk 34`), so `:designsystem`, which it shares, uses no API newer
  than 34 either.
- **Visuals come from the design system.** Colours, dimensions, shapes and motion are tokens in the
  `designsystem` package; feature code uses no literal colour or size. Text takes its style from a
  `TypeSpec` token through `toTextStyle()` or from the theme's Material type scale. Only
  `designsystem/Type.kt` names a typeface — the device's own Google Sans Flex where it has one (a
  Pixel), the bundled OFL release of the same font otherwise (NOTICE), `sans-serif` as the last
  net. The bundled icon font and the monospace used for codes and secrets are the only other
  fonts, and `TypeContractTest` fails when anything else names one.
- **Material 3 Expressive for the settings and dialogs.** The theme is `MaterialExpressiveTheme` on
  the alpha Compose BOM on purpose, so a new piece of UI reaches for the expressive component first
  — `ToggleButton` with the connected button-group shapes rather than `SegmentedButton`,
  `FloatingToolbar` rather than a hand-made bar, the expressive motion schemes rather than raw
  springs, and a button passes `shapes = ButtonDefaults.shapes()` so it morphs when pressed. Opting
  into `@ExperimentalMaterial3ExpressiveApi` is expected. The launcher surface itself — home screen,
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
  by one that died unlocked, disables it. The README section
  [Battery and background](README.md#battery-and-background) describes the result as a user sees it,
  and `scripts/background-audit.sh` checks it on an emulator. The TV launcher has one background
  path of its own: the WorkManager job that refreshes the News cache once a day while a usable key
  is stored, and once more when a key is saved, each run a few requests and done. WorkManager starts
  on demand rather than at process start, and the job is cancelled with the key: by the settings
  when the key is removed, by the screen when it finds the key turned down or unreadable, and by the
  job's own next run when the key is gone any other way. Its notification listener is no background
  path: unlike the phone's, it is bound only while the home screen is started. `TvNotifications`
  asks for the binding when the screen starts and releases it when the screen stops, the manifest
  keeps the system from binding it on its own, and a binding that arrives while nobody wants it is
  released at once. Its scenes add no background path either: the scene in force is worked out only
  while the home screen is started — when it starts, on the minute ticks of a receiver registered
  meanwhile, on a change of the scenes or of a switch by hand, and at the end of a switch by hand,
  waited for exactly while the screen is on. That end is stored as a moment, not set as an alarm, so
  a switch that ran out while the screen was away is found ended when it starts again. Management
  from a phone adds none: its listener runs only while the home screen is started and a phone is
  paired or the code page is open, owned by a `LifecycleStartEffect` in `ManageEffect`, and the
  code's secret only while that page is open and started; the screen's stop closes the listener,
  every connection and the DNS-SD advertisement. Its two switches each bring one exception, and only
  while the user has them on (see [TV background switches](#tv-background-switches)): the home
  switch's accessibility service, which the system binds while it is enabled in the TV's settings,
  reacts only to Home, to Back on the Assistant's results and to Google TV's home coming to the
  front, and holds one receiver, of the screen going off and the screensaver starting and stopping,
  while it is bound; and, for YouTube resume detection, the helper — a process under the shell's uid
  outside the launcher's, one per device and package, which the main profile starts over the TV's
  adbd and stops over its binder, and which ends by itself once nothing needs it — with its
  provider, each call one short step admitted for the shell's uid alone, and its boot receiver,
  enabled only while the switch is on in the main profile. Connections to adbd are short and made
  only by the user's **Confirm**, **Try again** or **Allow it with USB debugging**, by a start of
  the main profile's screen that brings the helper back or keeps the authorization from lapsing, by
  the settings' main page showing with YouTube on while neither the link nor the helper is known
  (`ScreenFeatures.watchFromSettings`), by a previous build's helper saying hello after an update,
  which starts this build's own, and by the boot worker. With both switches off, nothing of either
  exists. `scripts/background-audit.sh --tv` checks the TV launcher on a TV emulator, the switches'
  exceptions included.
- **The scenario format is a public contract.** `schemaVersion 1` is frozen: adding an optional
  field or an enum value is fine and keeps the version; removing or renaming anything needs the
  maintainer's agreement and a `schemaVersion` bump. Exported files people keep and share depend on
  it, and [docs/scenario-format.md](docs/scenario-format.md) describes it, so a change to the format
  updates that file too.
- **The Home Assistant blueprint stays in step.** `ha/launcher_event.yaml` and its Czech twin
  `ha/launcher_event.cs.yaml` are packaged into the APK straight from the repository. Both
  blueprints, the manifest receiver and `HA_EVENT_ACTION` have to match, and the two blueprints may
  differ only in their text; `HaEventContractTest` fails otherwise.
- **Comments are for what the code cannot say.** A workaround, a trap or a contract that is not
  obvious gets a comment; a description of what a function does does not, and there is no
  descriptive KDoc.
- **English everywhere except the UI text.** Code, identifiers, comments, commit messages,
  documentation, test names and assertion messages are in English.

---

## Translations

User-facing text never sits in Compose code: it lives in string resources, in two locales. Every
new or changed string goes into both `app/src/main/res/values/strings.xml` (English, the default)
and `app/src/main/res/values-cs/strings.xml` (Czech), under the same key. Czech has more plural
forms, so the two files differ in length; a key missing from one of them is a bug.

The Home Assistant blueprint has a Czech twin as well (see above), and a change to its text goes
into both files. A new language means a new `values-<locale>/strings.xml`, an entry in
`app/src/main/res/xml/locales_config.xml`, and the blueprint question settled — open an issue first
so it can be planned.

---

## Documentation

`README.md` is the user documentation, ordered from the general to the specific: what the launcher
is, its screens and settings, scenarios with the catalogs of conditions, tile content and actions,
the Home Assistant setup, the Mac bridge, the vault and examples, then permissions, battery,
download and the roadmap. It is written for someone using the phone — plain words, the labels the
app shows, a short example where a description alone would not do — and leaves out how the code
works. [`docs/scenario-format.md`](docs/scenario-format.md) is the reference of the scenario JSON:
every field, the notification value rules and the import checks. This file is the contributor
documentation. **Every change ends with a review of the README and this file**: a behaviour a user
sees is not finished until the README describes it, a change to the build, the checks or the rules
above is not finished until this file does, and a change to the scenario JSON not until the format
reference does. Anything a user has to know, set up or work around belongs in the README; internal
refactors belong in neither.

`SECURITY.md` (reporting and the threat model), `docs/security-audit.md` (what a review covered)
and `PRIVACY.md` (the privacy policy, also the one the planned Google Play listing will link to)
change whenever a control or a data flow they name changes.

Prose in every `.md` file is hard-wrapped at 100 characters, counted in characters rather than
bytes. Tables, fenced blocks and diagrams stay on one line however long they get, a wrap never lands
inside a `code span` or a link, and editing a sentence means re-wrapping its whole paragraph.
Examples in the documentation are in English. Prose names the launcher "Cue: React & Act", the Mac
app of the bridge "Cue: Relay & Reply" and the Mac app of the vault
"Cue: Vault & View (for Google Drive)", or "Cue Vault" for short, so they are told apart at a
glance; a bare "Cue:" only quotes what a screen shows, such as the label under the icon or *Do Not
Disturb (Cue:)*.

---

## Tests and checks

```bash
./gradlew test detekt                     # unit tests + static analysis
./gradlew lintRelease                     # Android lint on the release variant, both apps
./gradlew :engine:lint                    # Android lint on the shared engine, a JVM module
./gradlew verifyDebugMergedManifest       # no library starts code of its own, in either app
./gradlew verifyReleaseDependencyFloors   # every dependency floor still raises something
./gradlew licensee                        # every library's license has its text in LICENSES/
scripts/background-audit.sh               # on an emulator: nothing may run behind the home screen
scripts/background-audit.sh --tv          # the same for the TV launcher, on a TV emulator
scripts/background-audit.sh --tv --switches-on   # with a background switch on: its exceptions reported
build/cuevault-venv/bin/python scripts/cuevault.py vectors --check fixtures/vault   # vault vectors
```

Unit tests are JUnit (Jupiter) and run on the JVM; the fixtures in `fixtures/scenarios/` double as
round-trip tests of the scenario format, and some tests read the README, the blueprints, the bug
report form and the Mac bridge protocol to keep them in step with the code. The engine's tests live
in `:engine`, beside the fakes, scenario builders and vault fixtures in its `src/testFixtures/`,
which the phone launcher's tests use as well. The bridge vectors in `fixtures/bridge/` are shared:
the Kotlin codec is tested against them here, and the macOS app's tests in its own repository read
an identical copy of them. Two of them belong to one side only: `filters.json` is the phone's
mirror-filter decision table, which `MirrorFilterVectorsTest` runs the filter against, and
`state-sync.json` holds the Mac's state-sync diff cases. The TV's phone channel reuses the L2CAP
transport's construction, so `ManageChannelTest` checks its salt and records against `l2cap.json` as
well, and a change there reaches the TV's tests too. Gradle does not see such reads, so the files
are listed as inputs of the test task in `app/build.gradle.kts`, `tv/build.gradle.kts` and
`engine/build.gradle.kts` (`testedRepositoryFiles`); a test that reads another one adds it there, or
a change to only that file leaves the tests up to date. Screenshot tests
(`./gradlew validateDebugScreenshotTest`) render the settings screens through layoutlib.

`scripts/background-audit.sh [seconds] [--with-listener] [--vault-unlocked] [--serial=SERIAL]` sends
a debug build of the launcher behind Settings on a connected emulator and reposts a notification
every two seconds, the way a progress notification is updated. It then fails if the process holds a
content observer, a registered receiver, a binding to another app's service or one of its own other
than the notification listener, keeps the listener bound although the need it stored says nothing
wants it, is in another state than the one the listener calls for — a bound service while it is
bound, otherwise the home state or a cached one — or spent more than 0.3 s of CPU a minute. The one
receiver it lets through is the Mac bridge's single registration for the Bluetooth adapter's state
and nothing else, and only while the system binds the companion service. `--with-listener` grants
notification access for the run; the listener binds only while badges are on, a scenario watches
notifications or a running tile waits for one to end it. The vault's provider must be disabled and
its reading thread absent, unless `--vault-unlocked` says the vault was unlocked on the emulator
before the run, with an automatic lock longer than the run; then both must be there, and content
observers under `<package>.vault/document/` pass too — the cursor a file manager keeps on a vault
folder it shows, which lives in the launcher's process until the file manager lets it go or the
vault locks. The reposted notification stays in the shade under the tag `cue-audit`, as the shell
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
held to the rule all the same. With more than one device connected — a phone and a TV emulator side
by side — it stops unless `--serial=SERIAL` or `ANDROID_SERIAL` names the one to audit.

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

### What CI checks

`.github/workflows/ci.yml` runs on every pull request and every push to `main`; any other branch can
be checked by hand from the Actions tab (*Run workflow*):

```bash
./gradlew assembleDebug assembleRelease lintRelease :engine:lint test detekt verifyDebugMergedManifest verifyReleaseDependencyFloors licensee
```

The release build is in there on purpose: R8 and resource shrinking only happen in release, and a
missing keep rule breaks the release build while the debug build stays green. It comes out unsigned
and goes nowhere — CI never publishes anything; a release is the separate, manual step under
[Publishing a release](#publishing-a-release). `verifyDebugMergedManifest` fails when a library
brings a provider or startup initializer into the merged manifest outside the allowlist in
`app/build.gradle.kts`; the TV launcher's own, in `tv/build.gradle.kts`, also fails on a boot
receiver that is not declared disabled and on a component exported without a permission other than
its home screen, and `TvManifestTest` holds what its source manifest removes.
`verifyReleaseDependencyFloors` fails when a floor in the `dependencyFloors` block of
`app/build.gradle.kts` no longer raises anything, because the libraries that bring the module ask
for that release themselves or no longer bring it, so a floor goes with the update that made it
pointless. `licensee` (the Licensee plugin) reads the license every library in either app declares
and fails on any outside the allowed list in the same files, which hold exactly the licenses whose
texts are in `LICENSES/` — so a dependency update that switches license, or pulls in a library under
a new one, cannot slip through. All three are named on their own because `check` would pull in the
screenshot tests as well.
Lint fails the build on any error in either app, and its security checks (unsafe intent launches,
mutable pending intents, receivers without an export flag, trust-all TLS, backup rules, among
others) are promoted to errors. The shared `:engine`, a JVM module without variants, has no
`lintRelease`: `:engine:lint` checks its sources with lint's default severities, and fails on any
error just the same, while an app's lint sees the engine only as a compiled jar, through checks that
read bytecode, trust-all TLS among them. There is no lint baseline: an error is fixed, or suppressed
at the line with the reason next to it, never hidden in bulk. Warnings stay visible in the report;
the ones a security reader will look for — the exported `HaEventReceiver` and cleartext traffic —
are deliberate and explained in `SECURITY.md` and `docs/security-audit.md`. Screenshot tests run too
but do not block yet, until rendering on Linux and macOS is known to match.

A second job, beside the build, runs in a `python:3.9-slim` container pinned by digest, because 3.9
is the oldest Python the vault format's reference script supports: it installs the script's pinned
dependencies into a venv and runs `scripts/cuevault.py vectors --check fixtures/vault`, see
[The vault format and its recovery script](#the-vault-format-and-its-recovery-script). It needs no
Gradle and takes seconds. `renovate.json` lets the image take digest updates only, never another
Python.

On `main` another job submits the resolved dependency graph to GitHub, which is what lets Dependabot
alerts see vulnerable libraries in a Gradle project. Renovate (`renovate.json`) proposes the updates
themselves and opens an update with a `security` label as soon as an advisory names a version in
use. Every action in the workflow is pinned to a full commit hash with the version as a comment,
because a tag can be moved to other code and a commit cannot; Renovate keeps the pins current.
`gradle/actions` is held on v5 on purpose: from v6 its caching is a proprietary component under
Gradle's own terms of use, and `renovate.json` keeps it below 6. The workflow's token is read-only,
except for the dependency job, which needs to write the graph.

---

## The Mac bridge and its macOS app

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
  version, types, labels, reasons and UUIDs in step with the code. The macOS repository keeps an
  identical copy of the JSON vectors, not the directory's README, so a clone of it tests on its own,
  and its tests read that copy. Vectors change here only; the macOS repository's
  `tools/sync-vectors.sh` then copies them over, and its parity test fails on any JSON file that
  differs by a single byte while a checkout of this repository sits beside it. Each side also
  asserts that its own protocol version equals the spec's header, so a version drift fails a test
  rather than a demo.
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

---

## The vault format and its recovery script

The vault is one encrypted `.cuevault` file that the Mac app Cue: Vault & View (for Google Drive),
Cue Vault for short, creates and writes and the launcher reads. Cue Vault lives in a repository of
its own, [cue-vault](https://github.com/jaroslav-sazma/cue-vault). Its format is shared the way the
bridge protocol is, and lives here too.

- **One spec, kept here.** [`docs/vault-format.md`](docs/vault-format.md) is the only normative
  description of the container, at format version 1: the header, the key derivation and wrapping,
  the segments, the ustar profile, the limits, the error categories and the password rules. Like the
  bridge spec, it is CC0-1.0, and so are `scripts/cuevault.py`, its requirements file and
  `fixtures/vault/` (`NOTICE`); a contribution to any of them is made under the same dedication.
  Format version 1 is frozen: a change to any byte it describes is a new format version.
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

  The pins are the newest versions that still support Python 3.9. Renovate cannot tell which
  release of a package still does, so `renovate.json` holds back the cffi and pycparser releases
  that dropped it and caps cryptography below 51 and typing-extensions below 4.17. Lifting a cap, or
  landing any update of the file, means checking on PyPI that every pinned version still declares
  Python 3.9 support (`Requires-Python`) and that the hashes cover the CPython wheels for macOS
  arm64, manylinux x86_64 and aarch64 and Windows x86_64. CI installs the file on Python 3.9 and
  fails when a pin no longer supports it, but only on Linux x86_64.
- **Vectors change here only.** `fixtures/vault/` holds the canonical vectors: `vectors.json` with
  every input and expected value, and the `*.cuevault` files. A vector changes by editing the inputs
  in `vectors.json`, then
  `build/cuevault-venv/bin/python scripts/cuevault.py vectors fixtures/vault` rewrites the expected
  values and the files, and `… vectors --check fixtures/vault` verifies them, as CI does;
  `fixtures/vault/README.md` describes the schema. Cue Vault's repository keeps an identical copy of
  `vectors.json` and the `*.cuevault` files, not the README, refreshed by its
  `tools/sync-vectors.sh`, and its parity test fails on any file that differs while a checkout of
  this repository sits beside it. Cue Vault's Swift writer has to reproduce the positive files byte
  for byte; a format change lands as a pair of commits, one in each repository.
- **The launcher's reader.** `engine/safe/` reads a vault in plain Kotlin, without the Android
  framework, so `VaultVectorsTest` opens the vectors in place on the JVM, through the same
  random-access reader the phone uses: every positive case with its password and with its stored
  key, every accepted case to exactly its entries, and every negative case with exactly its category
  — or, in the order the phone checks a pipe, whose length it learns only from its copy, the
  credential before the length, the alternative a case names for a reader that learns the length
  late. `SafeVaultTest` runs the negative cases through the whole unlock as well, with the
  descriptor's length (exactly the category) and as a pipe (the alternative allowed). A format
  change updates it in the same commit.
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

---

## When the build changes

What has to follow a change to the build, and when:

| Change | What has to follow |
|---|---|
| A dependency update — a Renovate pull request or by hand | CI green, release build included. After a Compose BOM, AGP, Kotlin or R8 update, also run the release APK on a device: a keep-rule problem can compile and only fail at runtime. Regenerate the baseline profile when Compose or anything on the startup path moved. After a Compose BOM update, check that foundation's `ContentInViewNode` still animates with `BringIntoViewSpec.scrollAnimationSpec`: the TV rows' held-arrow jump (`PinnedLeftSpec`) overrides that deprecated member, and once foundation stops reading it the rows glide on every press without any error. A Kotlin update goes in only together with a Metro release that has an adapter for that Kotlin version (Metro is a compiler plugin), and only once Room's codegen is seen to run under it with KSP: the `*Dao_Impl` classes have to be in the APK. |
| An advisory on a library the app gets only through another | When the library that brings it has no release with the fix yet, a line `floor(module, first fixed version, because = advisory)` in the `dependencyFloors` block of `app/build.gradle.kts` raises it: the plugin `cue.dependency-floors` turns it into a dependency constraint, and `./gradlew :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency <module>` shows the result. The floor names the first fixed release, not the newest, so nothing has to keep it current. Whether the release APK was exposed — R8 may have stripped the affected classes, the mapping in `app/build/outputs/mapping/release/` tells — goes into `docs/security-audit.md`. `verifyReleaseDependencyFloors` fails as soon as the libraries ask for that release themselves or stop bringing the module, typically on the Renovate pull request that updates them; the floor and the audit's note are removed then. |
| A new library | `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` shows what it pulls in. Nothing that reports anywhere — analytics, crash reporting, ads, Play Services — belongs in the app. A provider or startup initializer such a library adds to start itself fails `check` until it is removed in the manifest or allowlisted, and no library may bring a boot receiver or the boot permission into the phone launcher, which `BootManifestTest` holds; in `:tv` a boot receiver a library brings has to stay declared disabled, which its `verifyDebugMergedManifest` holds. If it talks to the network, `PRIVACY.md`, `SECURITY.md` and the audit change with it. If it needs keep rules its own artifact does not ship, they go into `app/proguard-rules.pro`, or `tv/proguard-rules.pro` for the TV launcher, with the reason. Its license goes into `NOTICE`, and its license text into `LICENSES/` and both apps' lists of licenses (`LicenseNotice` in `:app` and in `:tv`, with its title and covers line in both languages) if it is not there yet; each app's `LicenseNoticesTest` keeps its list and `LICENSES/` in step. A license that is new to the project fails `licensee` until it is added to the `licensee` block in `app/build.gradle.kts` together with its text, and in `tv/build.gradle.kts` too when the TV launcher uses the library. |
| `compileSdk`, `compileSdkMinor` or build-tools | The `packages:` line in **both** jobs of `ci.yml` installs the same platform and build-tools. |
| The JDK | `./gradlew updateDaemonJvm --jvm-version=<n>`, `CUE_JVM_TARGET` in `build-logic/` — the bytecode level of every module and detekt's `jvmTarget` — and `java-version` in both CI jobs move together. detekt 1.23.8 cannot run on JVM 25 or newer. Renovate does not propose a new major JDK, so the move is always made by hand. |
| The Gradle version | `./gradlew wrapper --gradle-version <x> --gradle-distribution-sha256-sum <sum>`, with the sum from [gradle.org/release-checksums](https://gradle.org/release-checksums) — the task refuses to drop the `distributionSha256Sum` that pins the download — and then `./gradlew wrapper` once more, so that the new version writes its own `gradle-wrapper.jar` and scripts. Never a hand edit of the URL; a Renovate pull request does exactly that and leaves the old jar behind. |
| A Room entity or DAO query that changes the schema | From the first public release on: the database version goes up, a migration comes with it, and the schema exported into `app/schemas/` is committed. A user's database is never thrown away. The TV launcher's Continue database holds the titles the user hid there and the YouTube history, and follows the same rule, its schema in `tv/schemas/`; `ContinueMigrationTest` runs its migrations on a real SQLite file built from the exported schemas, through the test-only `org.xerial:sqlite-jdbc`, so a new version adds its step there. Its News database is a cache the next refresh fills again: its version goes up, it starts empty — the titles hidden from News, which live beside the cache and go with their shows, included — and its schema in `tv/schemas/` is committed with it. |
| The manifest — a permission, a component, an intent filter, an `exported` flag | `SECURITY.md` (the threat model), `docs/security-audit.md` (entry points, permissions), `PRIVACY.md` when data flows change, and the README's [Permissions](README.md#permissions) table. |
| A GitHub Action, new or updated | Pinned to a full commit hash with the version as a comment. Renovate keeps existing pins current. |
| Startup or the first interactions | Regenerate the baseline profiles, see below — the phone's with `:app:generateBaselineProfile`, the TV's with `:tv:generateBaselineProfile`. Over the TV's stress set, `build/tv-seed/suite.sh` stays within the budgets under [TV performance](#tv-performance). |
| What the TV's helper and launcher say to each other — `HelperProtocol`, `HelperArgs`, the provider's calls | `HelperProtocol.VERSION` goes up. A launcher replaces a helper of another protocol or build by itself, so no older counterpart is ever served. A new class the helper runs joins the list in `HelperClassesTest`, which keeps coroutines, Metro and Compose out of them, and the entry point and its lock field stay kept in `tv/proguard-rules.pro`. A change to what the helper reads or may do updates `SECURITY.md`, `PRIVACY.md` and the audit. |
| The Home Assistant blueprint | Both `ha/launcher_event.yaml` and `ha/launcher_event.cs.yaml`, the receiver and `HA_EVENT_ACTION` stay in agreement; `HaEventContractTest` fails otherwise. |
| The Mac bridge protocol — `docs/bridge-protocol.md` or `fixtures/bridge/` | The paired commit in the macOS app's repository with the same `bridgeProtocolVersion`, bumped unless the change is additive, carrying the vectors copied over by its `tools/sync-vectors.sh` — its parity test fails until they match — see [The Mac bridge and its macOS app](#the-mac-bridge-and-its-macos-app). `SECURITY.md` and the audit change with anything in the pairing or the cryptography. |
| The vault format — `docs/vault-format.md`, `scripts/cuevault.py` or `fixtures/vault/` | Format version 1 is frozen: new vectors and changes that leave every byte as it is keep it, anything else is a new format version. The vectors are regenerated and pass `--check`, and the paired commit in Cue Vault's repository carries the Swift codec and the copy its `tools/sync-vectors.sh` makes — its parity test fails until they match — see [The vault format and its recovery script](#the-vault-format-and-its-recovery-script). |
| `scripts/cuevault-requirements.txt` | Every pinned version still supports Python 3.9, the system Python of macOS, and every hash comes from PyPI, covering the CPython wheels for macOS arm64, manylinux x86_64 and aarch64 and Windows x86_64; a fresh venv installs the file with `--require-hashes`. |
| The signing key | Never into the repository; `keystore.properties` points at it, and it is backed up in two independent places. It cannot be replaced: once Cue: React & Act is on Play, Play keeps signing with its enrolled copy, but a lost key means no APK on GitHub can ever update an installed copy again, and a new key would also change the certificate under [Verifying a download](README.md#verifying-a-download). |

---

## Release build

The release build is minified and shrunk by R8, and it carries the baseline profile — it behaves
differently from the debug build, so anything meant for real use is worth testing in this form. It
also strips verbose, debug and info logging (`app/proguard-rules.pro`); warnings and errors stay so
that a bug report still says what went wrong.

Two settings shape what gets published. The APK carries no dependency list: by default AGP embeds
one encrypted with Google's key, which nobody else can read and which stands between a published APK
and a rebuild of the same tag; the bundle for Play keeps it, since that is where Play reads it.
And the bundle is not split by language, because the launcher switches its language at runtime and
Play would otherwise install only the strings of the device's language.

Signing is driven by `keystore.properties` in the repository root: copy
`keystore.example.properties` to it and fill it in. The file is gitignored and so is the key it
points at; neither is in the repository, and without them the release build simply comes out
unsigned. The same key signs the APK published on GitHub and will sign the bundle for Google Play,
where a release is planned; it gets enrolled in Play App Signing as the app's own key rather than
one Google generates — so a copy from either source will update the other, and both carry the
certificate listed under [Verifying a download](README.md#verifying-a-download).

```bash
./gradlew assembleRelease      # APKs in app/build/outputs/apk/release/ and tv/build/outputs/apk/release/
./gradlew installRelease       # install on a connected device
```

The same `keystore.properties` signs the TV launcher's release APK; without it, `:tv` too comes
out unsigned.

Debug and release have different application ids and install side by side, each with its own data,
settings and widgets. R8 renames classes, so `app/build/outputs/mapping/release/mapping.txt` is what
turns a stack trace from a release build back into something readable — keep the copy that belongs
to the build you are running.

### Publishing a release

1. Set `versionName` in `app/build.gradle.kts` by [Semantic Versioning](https://semver.org/):
   `1.0.1` after `1.0.0` for fixes only, `1.1.0` for new features, `2.0.0` for a change that breaks
   something users rely on — a `schemaVersion` bump of the scenario format among them. Raise
   `versionCode` by one, whatever the step: it is the number Android compares and users never see.
   Play refuses a `versionCode` it has already seen, and an installed app only updates to a higher
   one.
2. Run the full check, then both artifacts:
   `./gradlew test detekt lintRelease :engine:lint bundleRelease assembleRelease`.
3. Install the release APK on a device and go through what a debug build cannot show: becoming the
   home app, a Home Assistant call, an import.
4. Once Cue: React & Act is on Play, upload `app/build/outputs/bundle/release/app-release.aab`
   there. The bundle carries its own R8 mapping, so Play deobfuscates crash reports without a
   separate upload.
5. Check that the APK carries the certificate published under
   [Verifying a download](README.md#verifying-a-download)
   (`apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`), tag the commit
   `v<versionName>` and attach to the GitHub release the APK, its SHA-256 (`shasum -a 256`) and the
   `mapping.txt` of that build.
6. Read `SECURITY.md`, `PRIVACY.md` and `docs/security-audit.md` against what the release changed.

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
background optimisation.

An emulator is treated as an untrusted device, so absolute timings from it mean nothing — only
before/after comparisons do. Two things in the report mislead on first reading: whichever of the two
test classes the variant disables is reported as a `<failure>` with an
`AssumptionViolatedException`, which is expected and does not fail the task, and the Gradle output
names no cause when a test really fails — that is in
`baselineprofile/app/build/outputs/androidTest-results/connected/<variant>/` (for the TV under
`baselineprofile/tv/`), in `TEST-<device>.xml` and the `logcat-*.txt` next to it.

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

## Repository layout

| Path | Contents |
|---|---|
| `app/` | the phone launcher, Cue: React & Act |
| `designsystem/` | the design system core shared by the phone and the TV launcher: tokens, contrast engine, type, motion, MDI glyphs, theme |
| `engine/` | the scenario engine, the scenario model it evaluates and the scenario format, plain Kotlin on the JVM without the Android SDK, in the packages they had in the phone launcher: `engine` (the vault reader in `engine/safe/`), the model with the TV scenes' `Scene` and the format — `ScenarioFormat`, its reader, the validator and the length caps, the whole-configuration envelope — in `data.scenario`, and the few `data.calendar` and `data.ha` types it reads, the bridge's `X25519`, `Hkdf` and `ChaCha20Poly1305` in `system.bridge`, the license texts' `reflowLicense` in `system.licenses` (new with the TV launcher — the phone had it in `feature.settings`), and over them, in `system.tvmanage`, the wire of the TV configuration protocol both launchers speak — handshake, records, frames and the pairing code's `PairingOffer`; the phone launcher uses all of it, the TV launcher the model, the format and the evaluation rules for its scenes. Its tests' fakes, scenario builders and vault fixtures sit in `src/testFixtures/`, shared with the phone launcher's tests. The Compose compiler runs over it with `app/compose-stability.conf`, so the model's classes stay as stable in the phone launcher's composables as they were inside it |
| `tv/` | the TV launcher, a separate APK under the same applicationId, minSdk 34; it follows `:app`'s Metro conventions — the singletons live in `di/TvGraph`, which `TvApplication` holds as `CueApplication` holds `AppGraph`, the home screen gets its sources as one unscoped `TvHomeServices`, and WorkManager builds the News worker through `TvWorkerFactory`, so the worker's class name is the job's stored key; `TvTokens` holds only the TV layer of the design system, `AccentRoles` derives the accent family from the accent each profile picks, and `TvTokensContractTest` keeps both to the design's `tokens.json` (the test resource `tv/src/test/resources/design/tokens.json`) — the derived family by feeding the design's accent through the derivation, and the few values the owner overrode by its list of overrides; `continuewatching/` reads Watch Next behind `ContinueWatchingSource` for the Continue row, adds the YouTube videos the helper reports (`YoutubeProgress`, `YoutubeContinue`) and keeps those and the titles hidden from the row in a Room database of its own (schema in `tv/schemas/`), `adb/` is the minimal adb client the background switches reach the TV's own adbd with, its key in the Keystore, `helper/` the helper of YouTube resume detection that runs under the shell's uid, with the provider it reports to, its boot path and the binder link to it, `homeservice/` the home switch's accessibility service and its decisions (`HomeGuard`), `apps/` lists the TV apps and holds the dock's order rules and the Apps grid's column rules, `settings/` is the per-profile store with the Streaming Availability key sealed under a Keystore key and the TV's `LicenseNotice` list, `news/` is the News data — the Streaming Availability client, the Room cache with the titles hidden from it (schema in `tv/schemas/`), the daily WorkManager refresh and the rules, applied at read, for which titles the row shows and in which genre, `system/` the system screens the header opens (search, Google TV's profile chooser, settings) in their order of fallbacks and the minute ticks, `scenes/` the scenes — `SceneStore` keeps the documents as files read through the shared format, `SceneRules` picks the scene in force with the engine's rules over the clock and the switch by hand stored in the settings, `TvScenes` works it out while the screen collects it, and `HomeRows` with its siblings turns the winner's look into the dock, the rows, the genre and the accent — `manage/` the management from a phone — `ManageServer` and `ManageConnection` the listener and one connection of `docs/tv-config-protocol.md` over the wire shared in `:engine`, `TvConfig` the configuration a phone reads and writes, `PinGate` the parent PIN of a child's profile and `TvManage` what ties them to the screen — `notifications/` the notification listener behind the header's bell (`ShadeLink` binds it only while the screen is started) with the access screens it tries in order, and `home/` is the screen: header, hero, Continue row, dock, News row with its detail, Apps grid, the Discover page, the rows' filter cards with the filter panel (`HomeFilters`, the News row's genres derived in `NewsFeed`) and the options, profile, settings and notification panels, with `TvHomeState` moving focus between them and keeping the anchor focus returns to from the header; the glass blurs live through Haze on the header, the dock's tray and the side panels only (`home/Glass.kt`, the backdrop and the scrolling content as its two sources), and `TvAppearance` turns it opaque and every move into a jump when the animator duration scale is zero, Android TV having no reduce-transparency switch; its baseline profile is generated into `tv/src/release/generated/baselineProfiles/` by `:baselineprofile:tv` |
| `README.md` | the user documentation |
| `CONTRIBUTING.md` | this file: the contributor documentation |
| `docs/scenario-format.md` | the reference of the scenario JSON, `schemaVersion 1` |
| `docs/bridge-protocol.md` | the normative protocol between the launcher and the macOS bridge app, `bridgeProtocolVersion 1`; `BridgeSpecParityTest` keeps its version, message and frame types, derivation labels, close and abort reasons, GATT UUIDs and MTU floor and vector catalog in step with the code; CC0-1.0, not GPL |
| `docs/tv-config-protocol.md` | the protocol by which a paired phone manages a TV profile's configuration, version 1 — the code, the handshake and records reused from the bridge's L2CAP transport, the requests and their errors; internal, GPL like the rest |
| `docs/vault-format.md` | the normative vault container format, format version 1, which Cue Vault, the launcher and `scripts/cuevault.py` implement; CC0-1.0, not GPL |
| `LICENSE`, `NOTICE`, `LICENSES/` | the GPL text; the license notice with its section 7 terms, the CC0 dedication of the bridge and vault specs, their vectors and the vault's recovery script, and the third-party material; the license texts that material and the dedication need. All three are packaged into both APKs by the `licenseAssets` task of `cue.license-assets` and shown in both apps, reflowed by `reflowLicense` in `:engine` |
| `art/icon/`, `fastlane/metadata/android/` | the icon master files; the store listing texts, screenshots and graphics. They are GPL files like the rest, but the GPL grants no trademark rights to the name and icon, see `NOTICE` |
| `fixtures/scenarios/` | example scenarios in the JSON contract, a TV scene among them; also used by round-trip tests |
| `fixtures/bridge/` | the bridge protocol's test vectors, CC0-1.0 like the spec; the canonical copy, whose JSON files the macOS app's repository mirrors with its `tools/sync-vectors.sh` and checks byte for byte |
| `fixtures/vault/` | the vault format's test vectors, `vectors.json` and the `*.cuevault` files, CC0-1.0 like the spec; the canonical copy, which Cue Vault's repository mirrors with its `tools/sync-vectors.sh` and checks byte for byte |
| `fixtures/baselineprofile/` | the whole configuration the baseline profile journeys seed the measured app with; packaged into the test APK only, not an example to import |
| `ha/launcher_event.yaml`, `ha/launcher_event.cs.yaml` | the Home Assistant blueprint in English and Czech, packaged into the APK straight from here |
| `baselineprofile/app/` | baseline profile generator for the phone launcher |
| `baselineprofile/tv/` | baseline profile generator for the TV launcher |
| `config/detekt/detekt.yml` | deviations from the default detekt config |
| `scripts/background-audit.sh` | emulator check that nothing needless runs while the home screen is not shown |
| `scripts/cuevault.py`, `scripts/cuevault-requirements.txt` | the vault format's reference implementation and recovery tool (`extract`, `create`, `vectors`), and its dependencies pinned with hashes; CC0-1.0, not GPL |
| `gradle/libs.versions.toml` | version catalog |
| `build-logic/` | the convention plugins the modules apply: `cue.jvm-target` (the bytecode level, `CUE_JVM_TARGET`), `cue.detekt` (detekt and its pinned `jvmTarget`), `cue.junit5` (JUnit Jupiter and its libraries), `cue.manifest-verify` (the merged manifest check, with each app's allowlist in its own build script), `cue.dependency-floors` (dependency floors and the check that each is still needed) and `cue.license-assets` (`LICENSE`, `NOTICE` and `LICENSES/` packaged into an app's assets); an included build that reads the version catalog |
| `keystore.example.properties` | the template for the gitignored `keystore.properties` that signs the release build |
| `.github/workflows/ci.yml` | CI: build, lint, tests, detekt, merged manifest and license checks; the vault vectors; dependency graph for Dependabot |
| `.github/ISSUE_TEMPLATE/`, `.github/pull_request_template.md` | the forms for bug reports and feature requests, and the pull request checklist; *About → Report a bug* fills the bug form's `device`, `android` and `version` fields by their ids and opens it at `REPOSITORY_URL` (`feature/scenarios/AboutLinks.kt`), which a fork points at its own repository; `AboutLinksTest` fails if an id goes missing |
| `renovate.json` | dependency and action updates, security updates labelled |
| `SECURITY.md` | how to report a vulnerability, and the threat model the launcher is built against |
| `docs/security-audit.md` | what a security audit covered and what it found |
| `PRIVACY.md` | the privacy policy: what the app reads, stores and sends, and to whom |
| `CLAUDE.md` | conventions for AI executors working in this repo |

---

## Commits and pull requests

- Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/) and are in
  English: `feat: …`, `fix: …`, `docs: …`, `refactor: …`, `test: …`, `build: …`, `ci: …`.
- Keep a pull request to one concern. Before opening it, run
  `./gradlew test detekt lintRelease :engine:lint verifyDebugMergedManifest licensee` (with
  `verifyReleaseDependencyFloors` when a dependency changed), check both locales and review the
  README and this file as described under [Documentation](#documentation).
- A change to the scenario format, a permission or a data flow is worth an issue first, since it
  touches the public contract, `SECURITY.md` or `PRIVACY.md`.
- Contributions are accepted under the project's license, GPL-3.0-or-later.
