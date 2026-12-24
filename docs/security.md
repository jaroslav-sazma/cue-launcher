# Security of Cue: React & Act

This is the maintainer's own security review of Cue: React & Act (`app.cue.launcher`) — the phone
launcher, the TV launcher and the watch app — as the code stands, not an independent audit. Area by
area, it says what is protected, the mechanism that holds it, and the risks the area accepts and why
— the current state only; how a control came to be is in the repository's history.
[`SECURITY.md`](../SECURITY.md) says how to report a vulnerability and sums up the model.

**Last reviewed:** 2026-12-16, against the code of the `main` branch. **How:** a reading of the
source of every module, the merged release manifests of the three apps, the Home Assistant
blueprints, the build and CI configuration, the resolved release dependencies and the repository's
history; the conclusions pinned down by unit tests; the background behaviour checked with
`scripts/background-audit.sh` on phone, TV and watch emulators; the Mac bridge tested on real
hardware, and the TV launcher's background switches on a TCL Google TV. **Result:** no known open
finding. What remains is listed as accepted risks under each area.

**Verifying it.** Every claim here is meant to be checked, not believed. The table at the end,
[Claims and the tests that hold them](#claims-and-the-tests-that-hold-them), names the tests that
fail when a claim stops being true, and the code is public: the component, class or constant each
section names is where to look. The three specifications beside this file —
[`bridge-protocol.md`](bridge-protocol.md), [`vault-format.md`](vault-format.md) and
[`tv-config-protocol.md`](tv-config-protocol.md) — describe their protocols in full, with shared
test vectors for the first two. The Mac apps, Cue: Relay & Reply and Cue: Vault & View (for Google
Drive), review their own sides in their repositories' `docs/security.md` ([bridge][bridge-security],
[vault][vault-security]).

## Phone launcher: entry points and permissions

**What is protected.** The launcher's process and data against every other app on the phone.

**The mechanism.** Every component in the merged manifest that another app could reach is either
guarded by a permission only the system holds, disabled until the feature that needs it is on, or
treats what it receives as untrusted. `verifyReleaseMergedManifest` fails the release build when an
export without a permission appears outside the short allowlist in `app/build.gradle.kts`.

| Component | Reachable by | Why it is exported, and what guards it |
|---|---|---|
| `MainActivity` (`HOME`, `MAIN`) | any app | it is the launcher; an explicit start does what pressing Home does, and background-start limits apply to the sender |
| `MainActivity` (`VIEW`, `SEND`) | any app | file import: the filters take `application/json` over `content:` only, and since an explicit intent skips them, the code checks the `content:` scheme again; the file lands in the import preview, nothing is applied on arrival |
| `HaEventReceiver` | any app | the Home Assistant companion app is signed by someone else, so no permission can single it out; the pairing secret is the control, see below |
| `BluetoothDisconnectReceiver`, `WatchBluetoothReceiver` | the Bluetooth module | it sends `ACL_DISCONNECTED` and the other connection broadcasts under its own uid, which an unexported receiver never hears; the actions are protected broadcasts no app can send, any other action is dropped, and each receiver is disabled while no scenario needs it |
| `ReaderActivity` (`MAIN`, `LAUNCHER`) | any app | the icon of the reader, Cue: Feed & Follow; declared disabled and enabled only while the user has the reader switched on, it reads nothing from the intent that starts it, see [The reader](#the-reader) |
| `ProcessTextActivity` | any app in the foreground | *Send to Mac* from the selection menu and the share sheet; enabled only while the Mac bridge is on and paired, plain text only, capped at 100 KB, and the Mac announces it |
| `WatchOpenActivity` (`cue://<applicationId>/watch/open`) | any app or web page | the phone's Wear OS app opens it as a link; it runs nothing without a single-use token, see [The watch](#the-watch) |
| `WatchLinkService` | Google Play services | the Data Layer listener; the library's binder admits Play services alone, which binds it only for the same app with the same key on a paired watch |
| `CueNotificationListener`, `BridgeCompanionService` | the system | guarded by `BIND_NOTIFICATION_LISTENER_SERVICE` and `BIND_COMPANION_DEVICE_SERVICE`; the companion service is disabled while the bridge is off |
| `SafeDocumentsProvider` | the system's document UI | guarded by `MANAGE_DOCUMENTS`; enabled only from the vault's unlock to its lock, see [The vault](#the-vault) |
| `ProfileInstallReceiver` (`androidx.profileinstaller`) | the shell, or an app granted `DUMP` | guarded by `android.permission.DUMP` |
| `ReaderProbeReceiver`, `BackupExportProbeReceiver` (debug builds), `ReaderBenchmarkSeedReceiver` (benchmark builds) | the shell, or an app granted `DUMP` | guarded by `android.permission.DUMP`, and absent from the release, which `forbiddenInRelease` holds |
| `NextAlarmReceiver`, `ZenModeStatusReceiver`, `AiChatFileProvider`, `WatchCalendarJob`, `ReaderConfigProvider` | nobody | not exported, and the reader's bridge grants no URI permission either, see [The reader](#the-reader); the alarm receiver is disabled while no scenario needs it and reads the alarm back from `AlarmManager`, never from the intent; the watch's calendar job carries `BIND_JOB_SERVICE`, so only the system binds it |

*The Home Assistant event broadcast.* The pairing secret, 16 characters from `SecureRandom` (about
79 bits), is compared in constant time and kept out of the event's fields. The receiver never calls
the generic `Bundle.get`, which could instantiate a class the sender names: until the secret matches
it reads only the secret and the code through typed getters, then at most 32 capped fields of text,
numbers or booleans. An event only creates or removes a tile, and tile actions run only on the
user's tap, so no path leads from a broadcast to an action; the most it causes is one bounded read
of the states its scenario's own conditions name. Rejected broadcasts share a budget of six log rows
a minute.

*Receivers registered at run time* pass an explicit export flag. Three are exported, for protected
broadcasts that a system component sends under its own uid, which an unexported receiver would not
hear: the Bluetooth receivers of `BluetoothConditions` and of the bridge's window, and the bridge's
`USER_PRESENT` receiver, which SystemUI sends.

*Absent on purpose:* dynamic code loading, `Runtime.exec` and `ProcessBuilder` in the phone app, and
a `WebView` anywhere but the reader's process, where it shows the website tabs under the settings in
[The reader](#the-reader); world-readable files, external storage, raw SQL, `sendBroadcast` and any
`PendingIntent` the app creates. One method is called through reflection, a fixed system method that
opens the notification shade; beside it, `java.lang.reflect.Array` only reads the elements of an
array an event's extras carry.

*Permissions.* Each permission is matched to the feature that needs it and requested just in time,
after the launcher has said what it reads and why; a denial stops only that feature. There is no
`QUERY_ALL_PACKAGES`, `BLUETOOTH_SCAN`, background location, foreground service, exact alarm, SMS,
call-log or all-files access, and no accessibility service on the phone. `RECEIVE_BOOT_COMPLETED` is
declared only with `tools:node="remove"`, so no library can make the launcher start at boot. The
companion-device permissions act only for an association the user created in the system's own
dialog.

**Accepted risks.**

- **An explicit `HOME` intent brings the launcher to the front.** Any app can start it; it does what
  pressing Home does, and background-start limits keep that from being used to interrupt the user.
- **The pairing secret is readable with root or `adb`.** It is stored unencrypted: it authorizes
  nothing off the device, it has to be shown to be carried to a new phone, and sealing it would turn
  a Keystore failure into silently dropped events. Home Assistant keeps it in plain text too, as
  every automation input. A hand-typed secret, which a move to a new phone needs, is held to 8
  characters, not to entropy.
- **A malicious icon pack or app widget** runs as its own app; the launcher only draws it, and an
  icon that fails to load costs only that icon.

## Scenarios, import and actions

**What is protected.** The user, against a scenario file, a pasted scenario or a link that would
decide what a tap does without their knowing, and the launcher, against input built to exhaust or
crash it.

**The mechanism.**

- **Import is bounded.** A file is read only from a `content:` link the sender granted, never a
  `file:` path, which would be read with the launcher's own rights. Reads stop at 4 MB, a file
  brings at most 500 scenarios (the rest are counted, never decoded), JSON nested deeper than 128
  levels fails the parse, and every free-text field has a length cap — a scenario over one is
  rejected by naming the field. Parsing runs off the main thread and the preview is a lazy list.
- **Nothing is applied before the user confirms, and the preview shows what would run.** The preview
  lists each action in full rather than its label — an app screen's package and class, a shortcut's
  id, a Home Assistant call's service, target and every entity id, marked in red when it will run
  without the confirmation prompt, which the file decides — and a link as the executor's own parser
  reads it, its target, address, MIME type and extras before the raw text. Every text from the file
  is shown on one line without bidi controls or invisible characters, so a file can neither reorder
  a line nor push its end out of view. Scenarios that still hold placeholders, and every concrete
  `appWidgetId`, arrive disabled and unbound, and nothing in the format can touch the Home Assistant
  addresses, credential or pairing secret.
- **What a tap can reach is confined.** Activities start through `ComponentName`, under Android's
  export rules. An app screen of the launcher itself is refused, as is a deep link into it. A deep
  link may be a serialized intent (`intent:`, `android-app:`); it is parsed, then cut down before it
  starts: URI permission grants are cleared, the selector is dropped, and an intent aimed at the
  launcher or at `file:` is refused. A web address passes only in the form Android's `Uri` and a
  browser read alike — `http://` or `https://` with a plain host and at most a port, no `\`, user
  info, whitespace, control or format character in it, and a scheme written plainly — so a link
  cannot name one site in the preview and open another; `browser_fallback_url` passes the same check
  or counts as absent. Shortcuts and capabilities go through `LauncherApps`, and a shortcut picker's
  result is never run as the intent the app handed back: it is pinned by package, id and profile, or
  mapped to a plain link or component without extras. Values from an event's payload fill tile text
  only — a tile's action is never templated. A work-profile action starts only what `LauncherApps`
  starts there.
- **Notification value rules cannot stall.** A rule that pulls a value out of a notification is a
  short description — an anchor, one of eight fixed kinds, a name — read by plain character scans
  over at most 2 000 characters, with no regular-expression engine on the path, so no rule, typed or
  imported, can make the evaluation backtrack. At most four rules run per notification, each value
  is capped at 200 characters, and a rule cannot overwrite the notification's own title or text.
- **Other apps' data.** The inline reply sends its text only from the reply dialog's *Send*, to the
  notification found again by its listener key, which neither an import nor an event can set. The
  media widget reads only the picked player's session; a cover is read from a `content:` link only
  when the player's own uid could read it, never from `file:`, and scaled to at most 1 024 px, so a
  player can neither borrow the launcher's permissions nor bring the home screen down.

**Accepted risks.**

- **The confirmation on a marked Home Assistant action is a gate, not a lock.** It stops a stray tap
  and a passer-by. Whoever holds the phone unlocked can switch the flag off, and the prompt unlocks
  no key, so code inside the sandbox is not held by it — the unlocked- and rooted-device cases left
  out of the model. An imported file decides the flag for its own actions, and the preview marks
  every call that runs without it.

## Notifications

**What is protected.** The content of other apps' notifications, which the notification listener can
read.

**The mechanism.** `CueNotificationListener` is exported only behind
`BIND_NOTIFICATION_LISTENER_SERVICE` and is bound only while a scenario, the count badges, the Mac
bridge's mirroring or a watch scenario needs it, and released otherwise. While bound it holds in
memory the title and text of posted notifications only from apps a scenario listens to; other apps'
notifications are not kept once the scenarios are loaded. The count badges keep only each
notification's key and a few flags. A notification that activates a scenario is stored with the tile
it raised — its title, text, the values its rules pulled out and, where the notification's removal
ends the tile, its key — until the tile ends or the notification goes away. Values pulled from
notifications and reply texts are never logged. A sample notification used to build a rule is held
only by the open form, and the text a rule looks for is never taken from the sample's title line, so
a sender's name does not end up in a scenario.

**Accepted risks.**

- **Notification text reaches the activation store.** A notification that activates a scenario
  persists its title and text in the app's private database for as long as its tile lives. This is
  the feature working; it is bounded by the tile's lifetime and the app sandbox, and excluded from
  backup and transfer.

## Home Assistant

**What is protected.** The credential to the user's instance, the user's network, and the instance
itself against calls the user did not make.

**The mechanism.**

- **Addresses are parsed the way the client connects.** An address with user info, a query, a
  fragment, a backslash, whitespace, an empty host or a bad port — anything a validator and the HTTP
  client could read as two hosts — is refused. The address away from home must be `https://`; a
  cleartext `http://` one only reaches a local host — a `.local` name, a single label, a private,
  link-local or carrier-grade-NAT address (Tailscale's), a numeric host only in canonical form. An
  address discovered over mDNS passes the same check, and the address itself is kept only once the
  user taps *Save*; the instance's identity is kept at the pick, see below.
- **A cleartext address is used only at home.** "At home" means a Wi-Fi network the user listed, by
  SSID or BSSID, or the instance the user paired in the system picker answering on the local network
  by the `uuid` it publishes. A positive answer holds for half a minute, a negative one on the same
  Wi-Fi connection up to five minutes, and either only for the Wi-Fi network it came from. Elsewhere
  a cleartext address is dropped rather than tried, even from the cache of the endpoint that worked
  last. *Test the connection* keeps the same rule and sends a stored credential only to an address
  saved with it.
- **Credentials.** The preferred one is a session from Home Assistant's own OAuth flow, its callback
  on a loopback socket, so no redirect leaves the device: a random `state` is checked in constant
  time, each connection is held to 5 seconds and 8 KB, and only the matching callback, the
  180-second deadline or cancelling ends the wait. Only the refresh token is kept. A long-lived
  token is the alternative. Either is sealed with an AES-GCM key generated in the Android Keystore,
  with no plaintext fallback, sent only as a bearer header, and never logged or exported. A replaced
  or removed session is revoked on the instance.
- **Transport.** TLS is the platform's: no custom `TrustManager` or `HostnameVerifier`, the user
  certificate store not trusted, certificate transparency left on. A service call is never retried
  once it may have left the phone: only a failure that provably came before the request — a refused
  connection, an unknown host, a failed handshake — lets it try the other address.
- **What the launcher writes to the instance.** Service calls the user taps, and, on an explicit tap
  only, the blueprint upload: `blueprint/save` of one of the two YAML files packaged in the APK to
  the fixed path `cue/launcher_event_<code>.yaml`, where the code is the first 32 bits of a SHA-256
  over the app-scoped Android ID behind a fixed, public prefix (`cue-blueprint:`), so the ID itself
  never leaves and the upload can only ever replace that phone's own blueprint. The two values it
  fills in, the validated pairing secret and the device name stripped of control characters, cannot
  add keys of their own. Everything else is a read, kept in memory or, for the default icons,
  outside the backups under a digest of the instance's identity, never its address.
- **Confirmation.** A Home Assistant action marked for it asks the system's `BiometricPrompt` —
  Class 3 biometrics, or the screen lock — on every tap on the phone, receives only a yes or a no,
  and fails closed on a device without either. A tap from the watch takes the watch's own
  confirmation instead, see [The watch](#the-watch).

**Accepted risks.**

- **"At home" can be impersonated.** None of the signals is secret: an SSID can be copied, and the
  instance's `uuid` is published to anyone on the home network. An attacker who raises them
  elsewhere and answers the address there receives a cleartext home address's credential. Picking an
  instance in the system's list keeps its `uuid` at once, before *Save*, so a rogue entry picked
  even once stands for "at home" until another instance is picked. It takes a targeted attacker who
  knows the home network, it concerns only an `http://` home address, and an `https://` one removes
  it; the README says so where the fields are described.
- **Uploading the blueprint needs an administrator's credential on the phone.** Home Assistant
  writes blueprints for administrators only, so a user who wants the upload keeps an administrator's
  token in the launcher, where stealing it means full control of the instance. It is sealed like any
  credential, and nothing else needs those rights.
- **A blueprint follows the phone, not the secret.** A new phone or a build signed with another key
  uploads a second one, and automations built from the first no longer follow a changed secret; a
  stale default only makes events fail the check, as the README says.
- **A credential can outlive its removal.** Revoking a session needs the instance to answer; when it
  does not, the user is told to end it in Home Assistant. A long-lived token the user created and
  may use elsewhere is never revoked by the launcher, only its copy deleted, as the README says.
- **Another app can slow a sign-in down.** The callback socket handles one connection at a time for
  up to 5 seconds each, so a local app that keeps opening silent connections delays the browser's
  callback, up to the deadline. It cannot read the callback or end the wait.
- **Responses from Home Assistant are not size-capped.** HTTP bodies and WebSocket messages are read
  whole; only the endpoint the launcher already trusts with its credential can send one.
- **Home Assistant itself is trusted.** The secret authenticates the channel, not each automation;
  whoever controls the user's instance can already do more than any launcher event allows.

## Mac bridge

**What is protected.** The link between the phone and the user's own Mac, running Cue: Relay &
Reply: that only the paired Mac reads what the phone mirrors and acts on the phone, over the local
network and over Bluetooth. The protocol — pairing, pinning, the record and frame crypto, the replay
window, what crosses — is specified in [`bridge-protocol.md`](bridge-protocol.md), and both sides
test against the shared vectors in `fixtures/bridge/`. The Mac's own side is in the Bridge
repository's [`docs/security.md`][bridge-security].

**The mechanism.**

- **Off means absent.** The bridge is off by default, and its two components are enabled by
  `BridgeComponentGate` only while it is on and paired. Turning it off or unpairing deletes the
  pairing, the keys and the sequence state and removes the companion-device association, in a wipe
  that leaving the screen cannot cut short. The system, not the launcher, watches for the Mac.
- **Pairing trusts nothing it finds.** Both sides accept any certificate on the pairing connection.
  The phone commits to a fresh X25519 key before it learns the Mac's, itself fresh for every
  attempt; both derive, over the two observed certificate fingerprints and both keys, a six-digit
  code, the frame key `K_ble` and a confirmation key. The Mac's user types the code the phone shows,
  so a party in between makes the codes agree with a chance of one in a million, and every attempt
  ends pairing mode. Each side then proves the shared secret with an HMAC the other checks in
  constant time.
- **Sessions accept only the pinned peer.** Over the network: TLS 1.3 with mutual authentication,
  without session resumption or 0-RTT, each side accepting only the leaf certificate it pinned. The
  phone's key lives inside the Android Keystore, and a spoofed Bonjour record costs one failed
  handshake. Over Bluetooth, an L2CAP channel derives its ChaCha20-Poly1305 record keys from a fresh
  X25519 exchange together with `K_ble`, so possession of the pairing key is the authentication and
  a recorded channel stays unreadable even if that key leaks later. The phone reads no frame body or
  sidecar larger than 1 MiB each, and no body nested deeper than 64 levels.
- **Bluetooth frames cannot be replayed.** Signals are sealed with ChaCha20-Poly1305 under `K_ble`,
  with a nonce of the direction and a sequence number. Sequence numbers are reserved in blocks whose
  bound is on disk before the first of them leaves, so none is used twice under a key; the
  receiver's 64-entry window, checked in one place (`BridgeReplayGuard`) for every path, accepts
  each number at most once. A foreign Bluetooth device can connect and subscribe but reads nothing:
  the Mac counts a subscriber as the phone only once a frame it wrote itself has opened, and the
  phone counts a connection as the Mac's only once a frame from the Mac has.
- **The Mac reaches only what it was shown.** The phone mirrors only what the filter lets through —
  nothing of an app kept off the Mac, nothing the lock screen hides, a redacted notification as the
  lock screen shows it. Closings and replies are resolved through the ledger of what was mirrored,
  so a notification never shown is answered as one that is gone. A clip from the Mac is applied only
  while the user takes clips, after the unlock and within the user's age limit; the bridge never
  reads the phone's clipboard.
- **Remote lock goes one way.** Locking the Mac's screen is the one thing the phone can make the Mac
  do, only from the user's own tap, never by a scenario itself; nothing unlocks it from the phone.

**Accepted risks.**

- **The paired Mac is trusted as the user's own device**: whoever controls it reads what is
  mirrored, can close and answer it, and can set the phone's clipboard. That is the feature.
- **The phone completes on the Mac's proof.** The code binds the Mac's side of the pairing; the
  phone pins the peer whose proof verifies on the pairing connection, so a device on the pairing
  network that runs the ceremony itself could become the phone's pinned peer. The certificate prefix
  shown on both sides is how the two pins are compared, and the README asks the user to pair on a
  Wi-Fi they trust and to take **Paired** on the Mac as the confirmation: with a party in between,
  the real Mac never gets there.
- **An app in the foreground can put text on the Mac's clipboard.** `ProcessTextActivity` has to be
  exported for the selection menu and the share sheet, so while a Mac is paired, an app the user has
  in front can send it a text of its choosing. Background-start limits keep an unseen app from doing
  so, and the Mac shows a notice for every such text.
- **The Mac's presence is unauthenticated.** *Mac nearby* follows the system's companion-device
  presence, so a device advertising the bridge's service under the Mac's address makes the Mac look
  present until the 60-second debounce runs out. It is never shown as connected and reads nothing; a
  sealed `lock` it captures and relays can lock the real Mac once, every further copy dropped as a
  replay.
- **Smaller costs.** The Bluetooth advertisement carries the bridge's fixed service UUID, so a
  scanner nearby can tell that a Mac running the bridge is in range, though not whose, and the
  Bonjour record the Mac's host name, which macOS announces anyway. A device in radio range can keep
  the Mac's two L2CAP handshake slots busy by opening channel after channel, each new one evicting
  the oldest, a denial of service only. A frame more than 64 numbers out of order is dropped; every
  connection begins with a full state-sync.
- **A lost sequence state costs a pairing**, rather than counting from zero under the old key.
- **The lock screen's sensitive-content switch is an undocumented setting.** Should a release refuse
  to let apps read it, an app's own private notifications would cross in full, while the user's
  per-channel choices and secret notifications still hold; the refusal is logged.

## The vault

**What is protected.** The content of the user's vault — one encrypted file that Cue: Vault & View
(for Google Drive) writes on the Mac and the phone only reads — against anyone in the Google
account, a lost or stolen phone, and other apps on the phone. The file format is specified in
[`vault-format.md`](vault-format.md) and its reader in `engine/safe/` is tested against the shared
vectors in `fixtures/vault/`. The Mac's side is in the Vault repository's
[`docs/security.md`][vault-security].

**The mechanism.**

- **The file is hostile input.** Nothing of the vault runs until the user picks a file, which is
  kept with a persisted read grant alone and opened read-only through the Google Drive app's
  provider. The header's magic, version and key-derivation iterations (100 000 to 10 000 000) are
  checked before any key is tried, the length and segment layout before any payload is decrypted,
  and the index is limited to 100 000 entries. Each 64 KiB segment is AES-256-GCM under the content
  key, with the whole header as additional data and a nonce carrying its index and a last-segment
  flag, so a changed header, a reordered, forged or missing segment and a truncated file all fail.
  The unlock verifies every segment and checks the archive against the format's profile before a
  session opens; anything that fails shows no partial content.
- **Keys.** The master password derives, with PBKDF2-HMAC-SHA256, the key that unwraps the content
  key; the phone keeps neither. It keeps the content key sealed under an AES-256-GCM Keystore key —
  in StrongBox where there is one — that needs a fingerprint, face or screen-lock authentication for
  every single use. A lost key falls back to the password, and the byte arrays the launcher owns are
  overwritten after use.
- **Plaintext never reaches storage.** While unlocked, a copy of the still encrypted file sits in
  `noBackupFilesDir/safe/` without a name, so the end of the process frees it. Reads decrypt and
  verify the segments they touch into their own buffer and a cache of at most 16 segments, wiped as
  they leave it and at the lock.
- **Other apps reach a file only through the picker, and only until the lock.**
  `SafeDocumentsProvider` is guarded by `MANAGE_DOCUMENTS`, so another app gets a file only through
  the per-document read grant a picker hands it. It is read-only — no create, write, delete, rename,
  search or tree access — and enabled only from the unlock to the lock. Document ids carry a 128-bit
  token drawn at every unlock and a number, never a path, so a grant or a stored link from one
  unlock names nothing in the next; the lock also revokes every grant below the authority before it
  disables the component.
- **Automatic lock without background work.** The limit, 1 to 60 minutes from the unlock, is
  enforced by one timer while `ForegroundSession.run()` runs, and checked at every start of the home
  screen's session, on every provider call and before every read of a descriptor the provider handed
  out; a read past the limit fails. Nothing else waits in the background to lock the vault.
- **Actions only from the user.** Unlocking, locking and opening the vault run only when the user
  starts the item that carries them; a scenario only reads whether the vault is unlocked, and an
  unlock always passes the Keystore prompt or the password.

**Accepted risks.**

- **The file is only as strong as its master password.** Anyone who copies it from the Google
  account can guess offline: PBKDF2 with 600 000 iterations still allows tens of thousands of
  guesses a second on one GPU, so a short or dictionary password falls, as
  [`vault-format.md`](vault-format.md) says. The password is the user's choice, and a long
  passphrase is recommended.
- **The vault opens with the screen lock**, so whoever knows the phone's PIN, pattern or password
  unlocks it there. Biometrics alone would lock out a user whose fingerprint stops working and buy
  nothing against someone who holds the unlocked phone and its PIN.
- **A vault file opened in another app is that app's.** A viewer or a mail app may cache or copy a
  file it opened, beyond the launcher's reach, as the README says.
- **File names can outlive the lock in a picker's recents.** An id resolves to nothing once the
  vault locks, but a picker has to show a name to pick, and the system's document UI may keep the
  names it showed. None of the content stays there.
- **The lock closes apps still reading the vault.** Disabling the provider makes the system kill
  every process holding a descriptor from it, so such an app may lose what it had unsaved, as the
  README says; the read-only vault loses nothing.
- **An unlocked vault can outlive its limit.** Away from the home screen the limit is checked only
  on the next use, so an untouched vault stays unlocked until then or the end of the process.
  Nothing reads it meanwhile, and a timer would mean background work for a vault no one uses.
- **The phone may show an old version**, the one the Google Drive app last downloaded; the settings
  screen shows when the Mac wrote it.
- **Some copies of secrets cannot be wiped**: the content key in the platform's cipher objects while
  unlocked, and the `String` the password's normalization makes. Root or a debugger can read an
  unlocked vault — the rooted-device case.

## The reader

**What is protected.** The phone and the launcher against what the reader, Cue: Feed & Follow, reads
from outside — feeds, web pages, icons and pictures from servers the user named, OPML files and the
reader's part of a backup — and against the websites it shows in its tabs; the devices on the user's
network against requests a feed or a redirect would aim at them; and the launcher's process and data
against the reader's own.

**The mechanism.**

- **Entry points.** `ReaderActivity` is exported with `MAIN` and `LAUNCHER` only, as an app's icon
  is, and declared disabled: it is enabled only while the user has the reader switched on, and it
  reads nothing from the intent that starts it, so another app can only open it.
  `ReaderConfigProvider`, the launcher's bridge into the reader's data, is not exported and grants
  no URI permission, so only the app's own uid reaches it; it knows three calls — export, replace
  and disable — and returns nothing but the sources' `url`, `title`, `name` and `siteUrl` and the
  tabs' `url` and `name`. Those travel in a transfer file in `noBackupFilesDir/reader-transfer`
  under a random name, which the reader takes only as a bare name of exactly that shape — no path,
  no `..` — and at most 16 MB; the file is renamed when taken and deleted after reading or a
  failure, and before every export and replace the launcher deletes what earlier calls left there
  once it is older than a minute. The launcher waits 5 s for a call, over an unstable client, so a
  hung or dying reader neither blocks nor kills the launcher. The reader's probes and benchmark seed
  are in the table above. The reader uses the app's `INTERNET` permission and never asks for
  `ACCESS_LOCAL_NETWORK`.
- **One client, `https` only, public addresses only.** Feeds, pages, icons and pictures go through
  one OkHttp client with `MODERN_TLS` alone, which refuses plain `http` by itself, although
  `network_security_config.xml` permits cleartext app-wide for Home Assistant. It follows no
  redirect on its own: `ReaderRedirects` follows at most five and passes every step, the first
  included, through `ReaderAddressGuard`, which refuses anything but `https`, credentials in the
  address and a host written as an address that is not public — OkHttp connects to such a literal
  without asking `Dns`, and of the forms a resolver would read as an address only a plain dotted
  quad and IPv6 are accepted, so `127.1` or `2130706433` are refused outright. Names go through
  `PublicDns`, which keeps only the public addresses a lookup returns and fails when none is left.
  `PublicAddresses` refuses the whole lists, not `isSiteLocalAddress`: in IPv4 `0/8`, `10/8`,
  `100.64/10`, `127/8`, `169.254/16`, `172.16/12`, `192.0.0/24`, `192.0.2/24`, `192.168/16`,
  `198.18/15`, `198.51.100/24`, `203.0.113/24` and `224/4` and above; in IPv6 `::/96`, `100::/64`,
  `2001:db8::/32`, `64:ff9b:1::/48`, `fc00::/7`, `fe80::/10`, `fec0::/10` and `ff00::/8`, and the
  IPv4 address inside `::ffff:0:0/96`, `64:ff9b::/96` and `2002::/16` judged by the IPv4 list.
- **Addresses from the user and from files.** Every address the reader stores — typed, from a page's
  head, an OPML file or a backup — passes `ReaderAddress` in `:engine`: `https` only (what is typed,
  an OPML file and a page's head go through `normalize`, which rewrites `http://` and adds a missing
  scheme; a backup's address is refused instead), no user name or password, no whitespace, control
  character, backslash or lone surrogate, a host converted to ASCII by `IDN`, where an `xn--` label
  is kept only when `IDN.toUnicode` decodes it to something other than itself, and at most 2048
  characters in the stored form, which `ReaderUrlForm` writes exactly as OkHttp's `HttpUrl` would.
  The import preview shows those ASCII forms, so a look-alike Unicode host cannot hide behind its
  rendering, and lists every tab.
- **Feeds, pages and OPML are hostile input.** The platform's `XmlPullParser` runs with
  `FEATURE_PROCESS_DOCDECL` off, checked after it is set, so no DTD is read and no entity expanded;
  it reads decoded text whose reader fails any single tag over 64 k characters, so a document of a
  hundred thousand attributes fails in milliseconds. Caps: 5 MB a feed body, 2 MB an OPML file, 256
  kB of a page's head, 512 kB an icon, 4 MB a picture (`ReaderBodyLimit`, also for a body that does
  not declare its length), 2000 items read and 200 kept, 32 k characters of raw text a field, and
  lengths on titles, summaries and keys. Texts are stored as plain text, markup stripped before
  entities are decoded, with entity lookups bounded by the longest name. An article's address must
  be `http` or `https` to be opened at all, and a picture `https`. A failure in one feed fails that
  feed, and an exception never reaches a dispatcher's thread, where it would end the process.
- **The backup's part.** `checkReaderConfig` in `:engine` holds it to the same caps and address rule
  before anything is applied — 500 sources, 50 tabs, 200 characters a name — and the first breach
  refuses the whole configuration. A restore downloads nothing; feeds load only when the user opens
  the reader.
- **The website tabs.** Each is a `WebView` in the reader's process, and its settings are the
  boundary: no JavaScript interface, file and content access off, geolocation off, no windows opened
  by script, media only after a gesture, mixed content never allowed, third-party cookies refused,
  Safe Browsing on, and WebView's usage metrics opted out in the manifest (`MetricsOptOut`). Camera,
  microphone and location requests are denied, file uploads refused, and a certificate error
  cancelled, with the reader's own error screen in place of the page. `WebRules` decides every
  navigation: a main frame loads only over `https` — a plain `http` one is tried once as `https`,
  and a second time, or from a redirect, gets the *not secure* screen — a subframe is let through
  over `http` or `https`, though in practice it loads only over `https`, since
  `shouldInterceptRequest` empties every plain `http` request outside the main frame; `javascript:`,
  `file:`, `content:`, `data:`, `blob:`, `about:`, `chrome:`, `view-source:`, `filesystem:` and
  WebSockets are never handed on; any other scheme reaches the system only with a user gesture, as
  an `ACTION_VIEW` with `CATEGORY_BROWSABLE` carrying the address and at most the package an
  `intent:` link names, never its component, selector, flags or extras; an `intent:` link's inner
  target is read as `Intent.parseUri` reads it and judged by the same rules — a web address loading
  in the tab, a `file:` or a nested `intent:` blocked — and judged again after parsing, and its
  `browser_fallback_url` loads in the tab when it is a web address. Because `onPageStarted` comes
  only after the response, `shouldInterceptRequest` answers every main frame that is not `https` and
  every plain `http` subresource with an empty response before anything is sent, a form's POST
  included. A download never starts by itself: the reader offers to open it in the browser, for an
  `https` address only, on the user's tap. A renderer that dies takes only its page, and a launch
  that fails is caught, so no page can end the reader's process.
- **Website data.** Cookies and storage live in the reader's own WebView directory,
  `app_webview_reader`, apart from the browser's. Removing a tab, or moving it to another website,
  deletes the data of its registrable domain unless another tab is on it, after its WebView is gone
  so no page is left to write it again; a restore that drops a tab does the same; *Clear website
  data* deletes all of it. Switching the reader off deletes its HTTP cache and the pictures' cache,
  not the logins.
- **Articles in the browser.** An article opens in a Custom Tab of the default browser, which then
  holds the address and whatever the browser does with it; the reader hands it only the address.
  *Share* and *Copy link* pass the article's title beside it.
- **Process separation.** The reader runs in `:reader`, with its own Room database, graph and
  WebView directory, and `CueApplication` builds nothing of the launcher there;
  `ReaderProcessBoundaryTest` keeps the code apart. This protects memory and stability — a crash or
  a hang of the reader or a website's renderer does not take the home screen along, and the
  launcher's process holds no WebView — not files: both processes run under the same uid and could
  read each other's storage.
- **Nothing in the background.** The reader fetches only while its screen is started and cancels
  every call when it stops. Once Chromium has been started in its process (`ReaderWebViews.loaded`)
  — by a website tab, by the deletion of a dropped tab's site data after a restore, or by the HTTP
  cache a switching off clears — it ends the process 8 s after its screen stopped or the last bridge
  call ended, closing Chromium's connections. Away from its screen only the bridge's three calls
  start it.

**Accepted risks.**

- **A website in a tab can reach the local network** once the user granted the launcher
  `ACCESS_LOCAL_NETWORK` for Home Assistant, Mac bridge or TVs: the permission belongs to the whole
  app, and a WebView, unlike the reader's own client, has no address filter to hold it off. It can
  then probe devices on the network as it could in a browser. The reader never asks for the
  permission, and fetches no icon or name for a tab on a local address.
- **With a system proxy**, names are resolved by the proxy, out of `PublicDns`'s sight, so a feed's
  name that points at a local address reaches the proxy; a host written as an address is still
  refused by the guard.
- **The websites are the user's choice.** A website in a tab runs its scripts, sets its cookies and
  tracks as it would in a browser; the reader gives it no bridge into the app, nothing of the
  phone's sensors or files, and keeps its data apart from the browser's.
- **Safe Browsing talks to Google**, as WebView's own feature, to check addresses; what it sends is
  WebView's and Google's matter, which `PRIVACY.md` links to.
- **Per-site deletion needs a capable WebView.** On a WebView without `DELETE_BROWSING_DATA`, a
  removed tab's website keeps its data until *Clear website data*, and the confirmation says so.
- **A late answer of the bridge.** A reader that took a restore's transfer file and answers after
  the launcher stopped waiting still finishes the replacing, and the launcher, which can no longer
  withdraw the file, reports it done; the narrow window in which another call of the bridge could
  clean up the taken file between the rename and the read is accepted.

## The watch

**What is protected.** The phone's actions, against other apps and web pages on the phone, and
against a tap that no longer means what the wearer saw; and the watch, against content it did not
get from the paired phone.

**The mechanism.**

- **Only the same app on the paired watch can talk.** Both sides speak over the Data Layer of Google
  Play services, which delivers only between apps of the same package signed with the same key on
  paired devices. `WatchLinkService` on the phone and `WatchListenerService` on the watch admit Play
  services alone, and each message is decoded as the protocol's (`:wearcontract`) or dropped;
  payloads are read into typed messages, so no nesting can reach the stack's depth.
- **A tap names, it does not command.** A tap carries a scenario, a button's index and the button's
  key — a hash over the scenario, the label and the actions as the phone made them — never an
  action. The phone builds that scenario's card afresh from its own scenarios and runs the button
  only if the scenario shows on the watch now, the button is enabled and runs without the phone's
  screen, and its key still matches; otherwise the tap is answered as stale and runs nothing. So a
  card drawn before the user edited the scenario never runs the button that took its place. A button
  that asks for confirmation runs only with the watch's confirmation, and the vault's unlock never
  runs from the watch.
- **What needs the phone's screen goes through a single-use link.** `WatchOpenActivity` is exported
  and `BROWSABLE` for the phone's Wear OS app, so any app or web page can open it — but it runs
  nothing without a token the phone handed out over the Data Layer for one button: 128 random bits,
  in memory only, good once and for 60 seconds. Even a good token runs only that unchanged button,
  as a tap on the home screen would, fingerprint prompt included, and on a locked phone only if the
  user unlocks within the minute.
- **A place and Home Assistant states are checked as a tap.** A place for *Remember the place* is
  taken only for an unchanged button that remembers it, while a scenario waits for one, as a real
  point no rougher than 50 m stamped around now, and saved as a place read on the phone. A request
  for states names scenarios and button keys, never an entity: the phone reads only what its own
  scenarios on the watch name, through its tiles' gateway and rules, at most three requests a
  second, and changes nothing. The log names kinds, counts and results, never actions, coordinates,
  entities or states.
- **The watch runs nothing it receives.** It stores a content only of its own protocol version and
  not older than the one it has — unless the stored one is dated more than five minutes past the
  watch's clock, as after the phone's clock went back — draws its texts and glyphs, and opens on the
  watch only a launchable app's own entry or a plain link — never a serialized intent, a `file:` or
  a `content:` link. Every other tap goes back to the phone as above. It reads location only on its
  own place screen, with the wearer's permission, for at most 30 seconds. The pushed default watch
  face has no code and is installed by the system only with the validation token its validator
  issued for exactly that APK, signed with a key of its own; a release without the face's key
  carries none.

**Accepted risks.**

- **A confirmation on the watch is not a fingerprint.** On the watch, a double pinch or the confirm
  button confirms a protected action, and the phone skips its own prompt for that call. It proves
  that the wearer of an unlocked watch meant it, not who they are; the watch confirms only with a
  screen lock set, which Wear OS keeps locked off the wrist. The phone takes the word of the
  same-key app on the paired watch for both. Off-body locking could not be checked on the emulator.
- **A watch without a screen lock runs the unprotected buttons, from anywhere.** Whoever holds an
  unlocked watch, or one without a screen lock, runs every button that asks for no confirmation — Do
  Not Disturb, the flashlight, *Lock the Mac*, a Home Assistant action without it — and sees the
  states its cards show, far from the phone if the watch has Wi-Fi or LTE. That is the owner's
  choice, as a phone without a lock is; the README asks for a screen lock and names the way out for
  a lost watch: *Remove watch*, or unpairing it.
- **Google's relay carries the watch's traffic.** Away from Bluetooth, Play services may carry the
  content, the taps and the states over Wi-Fi or through Google's servers; that transport and its
  protection are Google's, and the launcher adds no encryption of its own. `PRIVACY.md` says so.
- **Others can set off the watch's wakes.** An app that writes the calendar, or a device that
  connects nearby, makes the phone run a watch wake again and again; each is one short step that
  runs nothing, so the cost is battery, and only while a watch with Cue: is connected.
- **A stolen phone keeps its watch** until the watch is unpaired or reset — the pairing is Wear OS's
  — but reaches nothing there beyond the app's cards and what they open.
- **A single-use link can be lost to another app.** Any app may also claim the
  `cue://<applicationId>/watch/open` link; the user then chooses, and the app chosen holds a token
  it can redeem only for the button it was issued for. An App Link with a verified domain would
  close this, and would need a domain.

## The AI chat hand-off

**What is protected.** What the phone's inventory reveals, and the phone against a scenario an AI
chat wrote.

**The mechanism.** The feature is off by default. The launcher contains no model and no AI client,
and opens no connection for it but to the user's own Home Assistant, to read its entity and service
lists. On the user's tap it hands one app a description of the scenario format and of the phone, and
later reads back what the user pastes.

- **The user decides what the description holds.** The labels and packages of launchable apps, their
  links and some exported screens, the widget providers and the system actions the phone cannot run
  always go. Three parts go only while ticked: the apps' shortcuts, whose labels may carry contacts'
  names; paired Bluetooth devices; and Home Assistant entities and services. A part unticked is
  never read for the description. The check of a pasted answer, below, reads the whole phone, and
  what it reads stays on the phone. The inventory is read only from the user's tap, kept for at most
  two minutes while the screen is in front, and cleared when it is left.
- **It leaves only to the app the user's tap sends it to.** An explicit `ACTION_SEND` to one package
  — the assistant role holder, or the Gemini app — confirmed to take a `text/plain` share, with a
  read grant for that app alone. `AiChatFileProvider` is not exported and serves only the one cached
  file, overwritten by every send. Without a taker nothing is sent.
- **Pasted text is untrusted.** The clipboard is read only on *Paste from clipboard*, and at most
  32 768 characters of it are kept. The scenario cut out of the text passes exactly the import gate,
  must be a single scenario, and is then checked against the whole phone — installed apps, their
  shortcuts and screens, paired devices, Home Assistant entities and the services whose target
  filter takes them, widget providers. A candidate that passes shows the import preview's disclosure
  and is saved only from the builder's summary, where the user saves it; one that fails names each
  problem. In a release build none of this writes a log line.

**Accepted risks.** None recorded: what leaves the phone is what the user chose to share, to the app
they chose, on their tap.

## The TV launcher

**What is protected.** The TV and its profiles against other apps on the TV and against the network;
the user's Streaming Availability key; and, with the background switches on, the shell access those
switches use. The TV launcher is the `:tv` module, a separate APK under the same application id,
with no Home Assistant, Mac bridge or vault.

**The mechanism.**

| Component | Reachable by | Why it is exported, and what guards it |
|---|---|---|
| `HomeActivity` (`HOME`, `MAIN`, `LEANBACK_LAUNCHER`) | any app | it is the launcher; it reads only the action, the `HOME` category and three plain extras of its own home service, which a sender can use at most to make or break a double press of Home or keep the rows where they were; background-start limits apply to the sender |
| `HelperProvider` | the shell's uid | the YouTube helper reports through it; its manifest permission, `android.permission.DUMP`, can be granted to any app that declares it, so `call` refuses every caller but the shell's uid itself, and the other provider methods do nothing |
| `CueHomeService` | the system | the home switch's accessibility service, guarded by `BIND_ACCESSIBILITY_SERVICE` and bound only while the user enables it in the TV's settings |
| `TvNotificationListener` | the system | guarded by `BIND_NOTIFICATION_LISTENER_SERVICE`, with the system's own binding of it turned off |
| `SystemJobService` (`androidx.work`) | the system | guarded by `BIND_JOB_SERVICE`; runs the News job and, after a boot with YouTube resume detection on, the helper's boot worker |
| `DiagnosticsReceiver` (`androidx.work`), `ProfileInstallReceiver` | the shell, or an app granted `DUMP` | guarded by `android.permission.DUMP` |
| `HelperBootReceiver`, `RescheduleReceiver` and WorkManager's other components | nobody | not exported; the two boot receivers are declared disabled, the helper's enabled only while YouTube resume detection is on in the main profile and WorkManager's only while it has work scheduled |

- **Nothing in the background but the News job and the two switches.** Everything else lives only
  while the home screen is started; the News job exists only while a usable key is stored, and both
  switches are off until the user turns them on past a page that says what they do.
- **Untrusted input from other apps.** Any app can write Watch Next rows: a row's badge names the
  package that wrote it, its title is only shown, and its `intent_uri` loses its selector and grant
  flags and is refused when it points into the launcher, falling back to the writing app's launch
  intent; its artwork is never loaded from `file:`. A scene is read through the phone's import gate
  and changes only the look. The notification listener is bound only while the home screen is
  started, and a binding nobody asked for is released at once and reads nothing; notifications are
  held in memory only, and opened or cleared only on the user's OK.
- **The network and the key.** The Streaming Availability client follows no redirect, gives up an
  answer past 4 MiB and decodes typed classes; a title's link is followed only over `https:`, by the
  service's own app. The key is printable ASCII, so it cannot inject a header, goes only to the host
  its prefix selects, and is sealed under a Keystore key without user authentication, since the
  daily job opens it unattended. Pictures are cut off at 15 seconds or 8 MiB. Cleartext is refused,
  and nothing else makes a call of its own — no Play services, analytics or update check.
- **The home switch.** `CueHomeService` filters keys and sees which package and class comes to the
  front, never window content. It swallows Home, and Back on the Assistant's results, lets every
  other key through, and starts the launcher when Google TV's home comes up. It stores only the
  user's consent and a boot count, sends nothing, and does nothing until the user has confirmed the
  launcher's page.
- **The adb client and its key.** YouTube resume detection, and *Allow it with USB debugging* on a
  TV whose vendor keeps the launcher from starting on its own, connect to the TV's own adbd on
  `127.0.0.1:5555`, only while USB debugging is on — adb authenticates the client, never the daemon,
  so with debugging off nothing is dialled — and run only fixed commands, every word taken from the
  system checked or quoted. The key is RSA 2048, non-exportable in the main profile's Keystore, made
  only when a confirmation page that shows its fingerprint opens. Only the user's Confirm or Try
  again offers it, raising *Allow USB debugging?*, and the page shows the fingerprint as that dialog
  does; everything automatic only signs. Switching YouTube resume detection off deletes the key, or
  does so once a pending *Allow it with USB debugging* is through or dropped, and so does leaving
  the page unconfirmed while the key never got through.
- **The YouTube helper.** It runs `HelperMain` from the launcher's APK under the shell's uid, in
  adbd's process group, so turning USB debugging off stops it at once. It takes binder calls only
  from the launcher's app id, and reports only to a provider of the package and signer it was told.
  It reads `logcat` only for the YouTube app's own uids and tag, which logd attributes by the
  writer's socket, so no other app can feed it a video, follows YouTube's media session alone, and
  stores and sends nothing off the TV. The provider validates every field and stores a record only
  while the profile's switch is on; switching off deletes the history.
- **Logs.** No notification, Watch Next or YouTube title, no video id and nothing of the keys, the
  pairing secret or the PIN reaches logcat; a failed adb command's line may carry the fixed command,
  which is no secret.

**Accepted risks.**

- **A Watch Next row may open another app's activity**, as the writing app could itself while on
  screen; the card names that app. Narrowing the link to its package waits until real services' rows
  are known to point into their own.
- **Pictures tell their servers when a row is shown**, to an app that runs on the TV anyway.
- **The News cache outlives the key**: public catalogue data, unread until a key returns or the
  storage is cleared.
- **An allowed adb key makes code in the launcher a shell.** Once the user has allowed it, the
  launcher's process can run commands as the shell's uid, and code running inside the process would
  inherit that; its network surfaces — the phone channel, the API's answers, decoded pictures — are
  where a flaw would have to be. The key cannot leave the Keystore; switching YouTube resume
  detection off deletes it, and *Revoke USB debugging authorizations* takes it back.
- **USB debugging opens port 5555 to the network and to other apps**, and only keys allowed in the
  TV's dialog get in; a user who confirms a dialog that shows another fingerprint has given that
  device or app the shell.
- **adb does not authenticate the daemon.** On a TV where USB debugging is on but adbd does not hold
  the loopback port, another app could pass for adbd, learn the fixed commands and have the key sign
  tokens of its choosing, useful only against an adbd on another port that takes that key. It gets
  no shell from the launcher, and the YouTube switch shows the helper as not running.
- **YouTube resume detection can be stopped.** Anyone with the shell can stand in for the helper or
  feed it made-up records, and any app can take the socket name that keeps a second helper out; the
  switch then shows it as not running, and nothing is read from the launcher. The `AUTO_START` op's
  name is known only from a TCL; elsewhere the grant may change nothing, and the home switch says
  so.
- **The home service sees every key.** Every key of the remote passes through it, as through any
  accessibility service that filters keys, and its window events name what comes to the front.
  Neither is stored or sent, but a flaw in the launcher's process would see them as well.

## Managing a TV from the phone

**What is protected.** A TV profile's configuration against strangers on the network, and the phone
against a forged pairing code or a hostile TV. The protocol is specified in
[`tv-config-protocol.md`](tv-config-protocol.md); its handshake, records and frames are the same
code on both sides, in `:engine`.

**The mechanism.**

- **The TV listens only while it has to.** The listener runs only while the TV's home screen is
  started and a phone is paired with the profile or the pairing code is on screen. It takes four
  connections at a time and closes one that has not finished its handshake and `hello` within 20
  seconds of its accept, however slowly its bytes come.
- **Every connection is keyed by a secret the two already share.** Each is an ephemeral X25519
  exchange whose record keys mix in either the code's pairing secret — 32 random bytes, good for one
  pairing and only while the page shows it — or the phone's pair key, sealed under a Keystore key on
  both sides. A device without that key can neither read nor forge a record, and nothing names the
  profile or the phone before the first record opens. Removing a phone ends its access at once.
  Frames are capped at 4 MiB and 131 levels of nesting.
- **Writes are checked like an import.** A phone reads the configuration and writes it whole over
  the version it read. A scene passes the import gate, the dock takes package names only, the accent
  one of the palette, and a phone's name is shown only as cleaned text. A News key arrives inside
  the channel, is sealed on arrival and is never sent back.
- **A child's profile keeps the page closed.** In a profile that forbids changing accounts, as a
  supervised Google TV kids profile does, the code page asks for a parent PIN first. The PIN is kept
  as an HMAC under a Keystore key, and five wrong tries lock it for a growing while that runs on the
  time since boot, so neither the clock nor a restart shortens it.
- **The phone trusts neither the code nor the TV.** A scanned or typed code is accepted only whole,
  of this version, with a 32-byte secret and, as the host, an IPv4 address in a private or
  link-local range — never a host name — so a forged code cannot send the phone, or the News key it
  carries later, anywhere else; a TV found on the network is tried only in those ranges too. Answers
  are typed, capped and cleaned, and a scene passes the import gate. The phone contacts a TV only
  from its TV screen, closing every socket as the screen stops, and asks for the camera only from
  the scanner's button.

**Accepted risks.**

- **Whoever sees the code can pair.** Anyone who photographs it while it is on screen and reaches
  the TV's network first can pair a phone and rewrite the profile's configuration. The code is good
  once, paired phones are listed on the same page, and removing one ends its access.
- **The PIN can be reset or taken first.** Clearing the launcher's storage resets it with every
  pairing — the way back for a parent who forgot it, out of a supervised profile's reach — and
  whoever opens the page first chooses it; opening it once when the profile is set up closes that
  gap.
- **A device on the network can hold the listener's slots**, for 20 seconds at a time, and so keep a
  phone out while the screen is on. It learns and changes nothing, and the TV's own settings stay
  usable.
- **A paired TV is trusted.** Whoever controls it sees what the phone sends — the configuration and
  a News key typed on the phone — and can answer with a configuration of its own, which the phone
  only shows and sends back.

## Backups, storage and logs

**What is protected.** What the launcher keeps, against other apps, a backup or transfer that would
carry it elsewhere, and the system log.

**The mechanism.** Everything lives in the app's private storage. `android:allowBackup="false"`
keeps it out of cloud and `adb` backup, and since that attribute does not stop a device-to-device
transfer, `android:dataExtractionRules` excludes every storage domain from both; the same holds for
the TV launcher and the watch app. Nothing moves to another phone. The one exception is what the
watch scenarios show: the phone puts that content into the Data Layer of Google Play services, which
holds it on the phone and the watch until it is deleted, and the watch app keeps a copy. Secrets are
sealed with keys that never leave the Android Keystore:

| Store | Holds | Kept until |
|---|---|---|
| settings | Home Assistant addresses and instance id, the credential sealed with a Keystore key, the pairing secret in plain text, the home networks, appearance and feature switches | changed |
| scenarios, layout, folders, hidden apps, widget bindings | what the user configured, Bluetooth addresses and Wi-Fi names in conditions included | changed |
| activations | per active tile its trigger: a notification's title, text, pulled-out values and key; a remembered place's coordinates and time; an event's fields | the tile ends |
| event log, pairing codes seen, launch history | the last 100 Home Assistant events, 10 of them rejected; codes only a scenario waits for; per app its last launch and searches | capped; clearable |
| Mac bridge | the Mac's name, address and pinned fingerprint, `K_ble` sealed with a Keystore key, the sequence state; the TLS key lives inside the Keystore | the bridge is turned off or unpaired, which deletes the Keystore keys too |
| vault (`safe.json`) | the file's link and read grant; the content key sealed under a per-use authenticated Keystore key, with the file's ids | another file is chosen or the vault is forgotten |
| vault copy (`no_backup/safe/`) | the vault file, still encrypted, without a name | the lock, a failed unlock or the end of the process |
| Home Assistant icons (`no_backup/`) | default icon names, and per entity drawn with an icon its `device_class` and `icon`, never its state | another instance is set up or the connection removed |
| TV pairings (`tv-manage.json`) | per TV profile its address, names, last configuration, unsent edits, and the pair key and a waiting News key sealed with a Keystore key | the profile is unpaired; the last one takes the Keystore key |
| watch | a hash of the last content put with what the watch's widget draws of it, the Bluetooth addresses its wake listens for, when tiles were closed | *Remove watch*; the closings nine days at most |
| watch app, and the Data Layer item it comes in | the last content the phone put: the cards' names and texts — a notification's title, text and pulled-out values, an event's fields — the buttons' labels and what they open, a remembered place's walking link; whether the phone's app is ready, when the widget was drawn, whether location was refused. Home Assistant states stay in memory | *Remove watch* on the phone, which deletes the item and makes the watch app drop its copy as soon as it hears of it; uninstalling the watch app |
| reader (`reader.db`, in the reader's process) | the sources' addresses, names, websites and the state of their last loading, the website tabs' addresses and names, the articles' titles, summaries, addresses and picture addresses, with a shown picture's measured size in pixels and when they were read, the keys of the items seen, the sites' icons, the sort order, the view and the picked source | an article read before today goes at the next loading; an unread one beyond 200 a source at once; a seen item's key 14 days after its feed stops listing it; the rest until removed |
| reader's caches (`cache/reader-images`, `cache/webview_reader`) | the articles' pictures, 24 MB at most, and the websites' HTTP cache, capped at 32 MB where WebView's own quota is larger and lets the reader set it | a picture goes with its article; switching the reader off clears both |
| reader's website data (`app_webview_reader`) | the cookies and storage of the websites in the tabs | removing a tab or moving it to another website, for its website unless another tab is on it; a restore that drops a tab; *Clear website data* |
| reader's transfer (`no_backup/reader-transfer`) | the reader's part of a backup on its way between the two processes | read and deleted within the call; what an earlier call left, once older than a minute, deleted before the next export or replace |
| AI chat description, in the cache | the scenario format and the inventory the user chose to share | overwritten by the next send |
| TV launcher | the Streaming Availability key sealed with a Keystore key; hidden titles; the News cache; with YouTube resume detection on, at most 30 unfinished videos of the last 30 days and, in the main profile, the adb key inside the Keystore; paired phones with sealed pair keys; the parent PIN as an HMAC | the key is removed; the switch goes off; the phone is unpaired |

Contacts, calendar entries, media metadata, Home Assistant states, notification badges, reply texts,
the bridge's mirror and clips, and the AI chat's inventory are held in memory only. Exported
scenario and configuration files carry no credential, address, pairing secret or anything of the
bridge; Bluetooth and Wi-Fi identifiers and widget ids in them are replaced by placeholders. What
they carry as it is — names, notification filters, entity ids, links, shortcut ids, the layout, the
hidden apps, the reader's sources with their addresses, titles, names and websites, and the tabs'
addresses and names — is listed in the README and `PRIVACY.md`; the reader's articles and the
websites' data are never in them.

*Logs.* The release builds of all three apps strip verbose, debug and info logging with an R8 rule
(`app/proguard-rules.pro` and its TV and watch twins). What remains are warnings and errors, and
none prints a token, the pairing secret, a Home Assistant address, an entity id or service name,
notification or reply text, a contact or calendar entry, a Wi-Fi name, a Bluetooth address, a link
or a shortcut id; an exception that may quote such a value is logged by its class only. The Mac
bridge's protocol log, under `CueBridge`, is debug-level and stripped from release, and even there
carries message types, key hashes and fingerprint prefixes only. The reader's warnings name a feed
by OkHttp's `redact()`, which keeps its scheme and host and drops its path and query. Reading the
log takes `READ_LOGS` or `adb`.

**Accepted risks.** The pairing secret in plain text and notification text in the activation store,
described under
[Phone launcher: entry points and permissions](#phone-launcher-entry-points-and-permissions) and
[Notifications](#notifications).

## Build and supply chain

**What is protected.** That what ships is what the source says: no self-starting library code, no
open export, no debug component, no tracking, and known-vulnerable libraries caught.

**The mechanism.**

- **Release builds.** R8 minifies and shrinks them, and none is debuggable. The signing key and
  `keystore.properties` are gitignored, so CI and every other clone build an unsigned release. One
  RSA 4096 key, valid until 2054, signs the APKs published on GitHub; Play is planned with the same
  key under Play App Signing, so every channel delivers the certificate the README publishes under
  *Verifying a download*. The history of every ref was searched for keys, property files, tokens and
  passwords; none was ever committed.
- **Merged manifests.** In each app, `verifyDebugMergedManifest` and `verifyReleaseMergedManifest`,
  wired into `check`, fail the build when the merged manifest gains a library's provider or
  `androidx.startup` initializer, or a component exported without a permission, outside the
  allowlists in the app's build script — for exports, the phone's components named in its table
  above, the reader's `ReaderActivity` among them (plus Compose's `PreviewActivity` in debug), the
  TV's `HomeActivity`, and the watch's `MainActivity` and `WatchListenerService` — and when a boot
  receiver is not declared `enabled="false"`. The release's task, on which packaging depends, also
  fails on a debuggable manifest, on `allowBackup` other than `false`, and on a component the build
  script names in `forbiddenInRelease`: the phone's `PreviewActivity`, the bridge's debug fixture
  receivers, the reader's probe and the backup's export probe, and its benchmark builds' reader
  seed, the watch's benchmark seed and widget preview receivers; the TV names none. It needs no
  signing key, so it runs on every clone.
- **Dependencies.** The release runtime has no analytics, crash reporting or advertising code and no
  Firebase; of Google Play services it carries only `play-services-wearable`, the watch's Data
  Layer, with the libraries it brings. The network library is Ktor over OkHttp; the reader has a
  client of its own on the same OkHttp, which its pictures' Coil shares, and `androidx.webkit` for
  its website tabs, over the system's WebView. A library the app gets only through another, named by
  an advisory before the other has a fixed release, is raised by a dependency floor in
  `app/build.gradle.kts`; `verifyReleaseDependencyFloors` fails once the floor is no longer needed.
  Each floor says whether a release was exposed. Today one floor exists: Guava, which arrives only
  through CameraX, is raised to 33.7.2 past GHSA-xxph-c9ww-hj94, a memory exhaustion in the Java
  deserialization of its collections; R8 keeps nothing of Guava but `ListenableFuture`, and the app
  deserializes no Java object from outside data, so no release was exposed.
- **CI.** It builds debug and release, runs lint with its security checks promoted to errors and no
  baseline, the unit tests, detekt, the merged manifest and dependency floor checks and the license
  check, and the vault's reference vectors. Its token is read-only but for the one job that submits
  the dependency graph; every action is pinned to a commit hash; on `main` the resolved release
  dependencies of the phone, TV and watch launchers go to GitHub, so that Dependabot alerts cover
  what ships, and Renovate proposes updates and flags those an advisory names. The Gradle wrapper is
  pinned by checksum.

**Accepted risks.**

- **The watch face validator is held to a checksum, not a signature.** `validator-push-cli` comes
  from Google's Maven repository and runs in the build that reads the signing keys, so `:watch`
  checks its SHA-256 against `watchFaceValidatorSha256` in `gradle/libs.versions.toml`, restated by
  hand at every update. Other build dependencies keep Gradle's ordinary resolution, without
  `verification-metadata.xml`.
- **Play App Signing will put a copy of the key with Google**, which lets Google sign what Play
  delivers; whoever obtained it could sign an APK that installs over a genuine copy outside Play,
  but not publish to Play.

## What this review does not cover

- **Dynamic testing and independent review.** No fuzzing, runtime instrumentation or exploit
  attempt; libraries checked for how they are used and against known advisories, not scanned
  independently; standard constructions — AES-GCM, the platform's TLS, X25519, HKDF, HMAC,
  ChaCha20-Poly1305, PBKDF2 — checked against known-answer and shared vectors, without independent
  cryptanalysis.
- **The signed release artifact in full.** The R8 mapping, the merged release manifest, the resolved
  dependencies and the certificate were read; a decompiled APK and what Play delivers were not, and
  builds are not verified to be reproducible.
- **Home Assistant itself.** The blueprint was reviewed as the launcher's contract; hardening an
  instance is out of scope.
- **WebView and the websites.** The reader's website tabs rest on the system's WebView, its Chromium
  sandbox and its Safe Browsing, which were not reviewed; the websites themselves are the user's
  choice. The reader was exercised on an emulator, against real feeds and websites, not on a phone.
- **The Mac apps**, reviewed in their own repositories; here each Mac is only the peer its
  specification describes.
- **The TV launcher on real TVs.** Its background behaviour and traffic were checked on a TV
  emulator, against placeholder apps and a local mock of the Streaming Availability API; real
  streaming apps' rows, a vendor's own Watch Next provider and the live API were not examined. The
  phone channel was exercised between emulators, not on a real home network. The background switches
  were checked on the emulator with a stand-in for YouTube, and on a real TV only on a TCL Google
  TV.

## Claims and the tests that hold them

Each row is a property this review relies on, and the test classes that fail when it stops being
true. Run them with `./gradlew test detekt`; CI runs them on every change, with the release build,
lint and the merged manifest checks.

| Claim | Tests |
|---|---|
| **Phone entry points and manifest** | |
| The manifest, both blueprints and the README agree; the receiver checks the secret before it delivers and never decodes an extra through the generic getter | `HaEventContractTest` |
| An event is accepted only with the matching secret, which never reaches a template; fields are capped; rejected broadcasts share one log budget; a generated secret is never digits only and a typed one printable ASCII; an unreadable sealed token reads as empty | `HaEventRulesTest`, `HaEventLogTest`, `HaEventSecretTest` |
| No boot permission or receiver survives the phone's manifest merge; the disconnect receiver hears `ACL_DISCONNECTED` alone and stays exported for the Bluetooth module | `BootManifestTest`, `BluetoothDisconnectManifestTest` |
| The merged manifest check fails a debuggable or backed-up release, an unlisted open export and a forbidden component, and reads only a literal `false` as off | `VerifyMergedManifestTest` |
| **Import, actions and notifications** | |
| Only a `content:` link is taken for import | `IncomingDocumentTest` |
| A file brings at most its cap of scenarios; every length cap rejects by naming the field; deep nesting is refused; a widget id arrives unbound; links arrive trimmed | `ImportSafetyTest` |
| The preview discloses every action in full, flags a Home Assistant call without confirmation, shows a padded `intent:` link as its intent with its extras, names no address for a refused link, and puts every text on one line without bidi or invisible characters, within a read budget | `ImportDisclosureTest` |
| A web address Android and a browser could read differently, a scheme not written plainly, a `file:` link and a screen of the launcher are refused — by the executor, the preview, the builder, a legacy shortcut result and the watch alike — while ordinary links pass | `DeepLinkIntentTest`, `ActionRoutingTest`, `ActionFormTest`, `ShortcutConfigTest`, `WatchContentMappingTest` |
| A tap asks for confirmation exactly when a marked Home Assistant action is in it, and the builder's test sends nothing until the prompt passes | `ActionRoutingTest`, `ActionFormTest` |
| Notification value rules read what they promise, hold their caps, never run when invalid or overwrite title or text, and finish at once on a worst-case text | `ExtractAnchorTest`, `ExtractFieldsTest`, one class per kind (`ExtractNumberTest` … `ExtractUntilTest`) |
| A rule built from a sample reads exactly the tapped value, and the title line never becomes the text a rule looks for; a notification counts as a match only when a scenario listens to it | `InferExtractRuleTest`, `SampleTokensTest`, `ExtractNameTest`, `ExtractMatchTest`, `NotificationRoutingTest` |
| A media cover of any shape is scaled to at most 1 024 px along its longest edge and never below one pixel along the other | `NowPlayingTest` |
| **Home Assistant** | |
| The away address must be `https://`; cleartext only to a local host in canonical form; an address hiding its host is refused; a cleartext home address needs a home network or a paired instance; what an instance publishes over mDNS is validated like typing | `HaConfigTest`, `HaInstanceTest` |
| A cleartext home address is never used off the home network, not even from the cache; the instance's answer holds only for the Wi-Fi it came from; a call is retried on the other address only when it provably never left | `HaEndpointTest`, `HaEndpointMemoryTest`, `HaPresenceMemoryTest`, `SystemStateReadingsTest` |
| A stored credential goes only to saved addresses, the token refresh included, and an untried address is never remembered as working | `HaConnectionTesterTest` |
| The sign-in callback holds its size and time caps, lets only the exact `state` through, and survives hundreds of junk connections | `HaCallbackServerTest`, `HaSessionTest` |
| A long-lived token is never traded; access tokens live in memory; revocation reports a session it could not end; the live channel sends the token only when asked and subscribes to the tiles' entities alone | `HaAccessTest`, `HaLiveTest` |
| The upload writes only the phone's own blueprint, under a code that hides the device id, and neither the secret nor the device name can add YAML | `HaBlueprintTest` |
| Service names and icons are asked for narrowly, taken from the answer and nothing else, and kept per instance only, under a digest that holds no address | `HaServiceNamesTest`, `HaServiceNamesCacheTest`, `HaIconsTest`, `HaIconReaderTest` |
| Icon attributes are kept only for entities drawn with an icon and only for their instance, never a state; service names and entity ids cannot reach into a request path | `HaIconAttributeStoreTest`, `HaStateReaderTest`, `HaServiceCallTest`, `HaStateRulesTest` |
| **Mac bridge** | |
| Both bridge components are declared disabled and switched together; only the system binds the companion service; nothing scans; *Send to Mac* takes plain text alone | `CompanionManifestTest`, `ProcessTextManifestTest` |
| The bridge stores nothing while off; `K_ble` is kept only sealed; a pairing opens only with its own key's sequence state; numbers are reserved before use and each incoming one accepted once; off or unpaired wipes everything | `BridgeConfigRepositoryTest`, `BridgeSequencesTest` |
| A wipe runs every step even when cancelled or failing, and what waits for it starts only after; with the bridge off nothing of the presence or lock state is built | `TeardownQueueTest`, `BridgeConditionsTest` |
| The Mac's lock state is applied only in order, under the current key, while the Mac is present; a lock-only button works only on a Mac known to be unlocked; a `lock` reaches the Mac on every carrier | `MacLockCacheTest`, `MacLockRulesTest`, `BridgeMacLockTest`, `BridgeLockMacTest` |
| Only the pinned leaf is trusted on a session; a pairing connection takes any; the phone trusts no client | `PinnedServerTrustTest` |
| Only a Mac advertising this protocol and the pairing flag is a target; the phone commits before it sees the Mac's key, aborts on a bad key, proof, order or timeout, completes only on the Mac's verified proof, and both sides derive the vectors' code and keys | `BridgeBrowserTest`, `PhonePairingCeremonyTest`, `PairingVectorsTest` |
| Primitives, frames and messages match their vectors; tampered tags, small-order keys and deep nesting are refused; the replay window decides every shared case | `CryptoVectorsTest`, `BleFrameVectorsTest`, `BridgeMessageVectorsTest` |
| The L2CAP channel matches its vectors, aborts on a low-order key, fails a record from another pairing and ends on a bad record or a silent Mac | `L2capChannelTest`, `L2capVectorsTest` |
| TCP goes first unless Bluetooth carried the last connection, no route means no Bluetooth attempt, a cancelled dial closes its socket, and *Send to Mac* reports the Mac unreachable only when neither carrier took the text | `BridgeCarriersTest`, `L2capDialTest`, `SendToMacCarriersTest` |
| A frame is accepted exactly once whichever path brings it, a failed one records nothing, and sends leave in sequence order | `BridgeReplayGuardTest`, `GattSenderTest` |
| A bare GATT connection never counts as the Mac nor holds it present past the debounce; a GATT write the stack never answers gives up after five seconds | `PresenceMachineTest`, `GattPingsTest`, `GattWriteTimeoutTest` |
| The mirror filter follows the shared table and the lock screen's view; clips respect the size cap, keep their sensitivity while waiting and expire by age | `MirrorFilterVectorsTest`, `MirrorReadTest`, `ClipboardHoldTest` |
| A closing or reply acts only on a key the ledger holds, and one never mirrored is answered like one that is gone | `MirrorCommandsTest`, `SessionLoopbackTest` |
| The specification's version, types, labels, reasons and UUIDs match the code | `BridgeSpecParityTest` |
| **Vault** | |
| Every shared vector opens to exactly its entries and every negative one fails with its category, in the order the phone checks; a length past 2^32 segments fails before any crypto; reads at any offset match; a segment changed after the unlock fails and is never cached; the cache wipes what leaves it; an archive past the profile or the entry limit is refused | `VaultVectorsTest`, `VaultReaderTest`, `VaultArchiveTest` |
| Nothing is set up until a file is chosen; a wrong, foreign or lost key falls back to the password; a new key is kept only after the file opened; nothing damaged opens or leaves a copy; the copy has no name; a lock or forgetting stops an unlock at once | `SafeVaultTest`, `SafeCopiesTest` |
| The vault locks at its limit and only then, by the timer or on the next use; a descriptor reads only until its session's limit; the condition turns false at the limit | `SafeAutoLockTest`, `SafeVaultTest` |
| The provider is declared disabled and reachable only through `MANAGE_DOCUMENTS`, read-only; a document id carries a 128-bit per-unlock token and a number, never a path, and an earlier unlock's id is no document; a read never runs past its file | `SafeManifestTest`, `SafeDocumentsTest` |
| **Watch** | |
| The link's listener answers exactly the protocol's paths, the link to the phone's screen reaches `WatchOpenActivity` alone at the build's own host, and a payload that is not the message reads as none, deep nesting skipped without overflow | `WatchLinkManifestTest`, `WearCodecTest` |
| A tap runs only an enabled, unchanged button of a scenario that shows now — a protected one only confirmed, nothing that needs the screen, never the vault's unlock; a token opens its button once and within its minute | `WatchTapsTest`, `WatchTapTest` |
| On the watch, a tap ends within its budget, and a button the content changed under is stale before it is sent | `PhoneTapsTest`, `TapRouteTest` |
| A place from the watch is taken only as specified, and the watch asks the phone first, sends nothing after a denial or a stopped screen, and keeps only fresh fixes no rougher than 50 m | `WatchTapsTest`, `PlaceSessionTest`, `PlaceFixTest` |
| Home Assistant states for the watch are paced, limited to scenarios that show now, built from the phone's own scenarios, and asked for by the watch only while its screen is on | `WatchHaStatesTest`, `WatchLiveTest`, `LiveFollowTest`, `StackModelTest` |
| **Reader** | |
| The reader's code imports nothing of the launcher and names none of its stores, the launcher reaches the reader only through `ReaderLink`, and `CueApplication` builds nothing in the reader's process | `ReaderProcessBoundaryTest`, `CueApplicationTest` |
| The bridge's authority is the manifest's; a call that fails, hangs past its wait or finds no provider is no answer; a reader that never ran is not started for an export; a late replace is reported as it ended | `ReaderBridgeTest`, `ReaderBridgeCallsTest` |
| A transfer file is taken once, only by a bare name of its own shape, at most 16 MB, and deleted whatever it held; a withdrawn one is never taken | `ReaderTransferTest` |
| The backup's part holds its caps and the address rule, is refused as a whole on a breach, comes out of the check with its addresses in the stored ASCII form, and is stored one to one as the check passed it; the preview does not repeat a website on a feed's own host | `ReaderConfigFormatTest`, `ReaderAddressTest`, `ReaderBackupTest`, `ConfigBackupReaderTest`, `ImportReaderPreviewTest` |
| The stored form of an address is the one OkHttp gives, and the reader stores no other | `ReaderUrlsTest` |
| Private, shared, local, multicast and reserved addresses are refused, after a lookup and as a literal, before the first request and after every redirect; at most five redirects, never to `http`; the client is TLS only | `PublicAddressesTest`, `ReaderNetTest` |
| No DTD is read and no entity expanded; a huge tag fails fast; a feed's body, the 2000 items read and the 200 kept, the 32 k characters of a field, a page's head, a 512 kB icon and a 4 MB picture hold their caps; OPML is read through the address rule and capped | `FeedParserTest`, `ReaderCapsTest`, `ReaderTextTest`, `ReaderBodyLimitTest`, `HtmlHeadTest`, `IconCapTest`, `OpmlTest` |
| A website tab loads only `https`, hands nothing of the app's own schemes on, hands a link to the system only on a gesture and only when it is neither the app's own nor a web address, judges an `intent:` link's target as Android reads it, and answers a non-`https` main frame or an `http` subresource before it is sent | `WebRulesTest` |
| A removed tab's website loses its data only when no other tab is on it | `SiteDataTest`, `ReaderTabsTest` |
| A read article goes the day after, a key 14 days after its feed drops it, an unread one beyond 200 a source at once; a new source brings 20 | `ReaderStoreTest`, `ReaderRulesTest`, `ReaderLoaderTest` |
| **AI chat** | |
| The switch is off by default, and an export is the same byte for byte whatever the user chose to share | `LauncherSettingsSerializerTest`, `AiChatPendingTest`, `LauncherConfigTest` |
| A pasted answer passes exactly the import gate, is one scenario, is cut at 32 768 characters, and is checked only on the user's tap | `CandidateCheckTest`, `PastedScenarioTest`, `PasteStateTest` |
| Invented packages, devices, entities, services, actions and widgets are named, against the whole phone | `ScenarioGroundingTest`, `ProblemMessageTest`, `AiChatMessagesTest` |
| A part the user kept back is never read for the description, which says so; every read starts from the user's tap; a preview never sends | `AiChatContextTest`, `AiChatInventoryTest`, `HandoffStateTest`, `CachedInventoryTest` |
| The share is an explicit `ACTION_SEND` to one package with a read grant, and nothing starts without a taker | `AiChatHandoffTest` |
| **TV launcher** | |
| The TV manifest removes the self-starting initializers and exports only the home screen and the system-guarded services and provider; the helper's boot receiver is declared disabled | `TvManifestTest` |
| The notification listener is bound only while a screen is started, and a binding nobody wants reads nothing | `ShadeLinkTest` |
| Watch Next artwork comes only from a server or provider address, repeated keys collapse, and a bad link falls back rather than throws | `WatchNextRowsTest`, `ContinueLaunchTest` |
| The key goes only to its provider's host and header; an answer past 4 MiB, a redirect and a key no header can carry are refused; links are followed only over `https:`; a picture past 8 MiB fails | `NewsApiTest`, `NewsRefreshTest`, `NewsTextTest`, `NewsKeyTest`, `TvImageLoaderTest` |
| The home service swallows only Home and Back on the Assistant's results, does nothing without the consent, keeps its key path to plain state, and quotes what it writes over adb | `HomeGuardTest`, `HomeServiceTest` |
| Nothing is dialled while USB debugging is off; a bad message ends the connection; the key is offered only on the user's step and made only on a page that shows it; its format matches adb's byte for byte | `AdbMessageTest`, `AdbClientTest`, `AdbKeyFormatTest`, `AdbLinkTest` |
| The adb key is deleted when its switch goes off or its page is left unconfirmed, as specified, and a secondary profile deletes nothing | `ScreenFeaturesKeyTest`, `KeyUnneededTest`, `FeatureSwitchesTest` |
| The helper refuses malformed arguments, takes calls only from the launcher and a stop only from the main profile, attaches only the same build, and its boot receiver follows the switch | `HelperArgsTest`, `HelperRosterTest`, `HelperStartTest`, `HelperBootTest`, `HelperClassesTest` |
| Only YouTube's own navigation lines name a video; the tracker never reports another video's data and stays bounded; a record out of shape is never stored | `HelperLogTest`, `HelperTrackerTest`, `HelperTrackerOracleTest`, `YoutubeProgressTest`, `ContinueMigrationTest` |
| **Managing a TV** | |
| The channel opens only under a paired phone's key or the code's secret, matches the bridge's L2CAP vectors, cuts off a slow handshake, ends on a bad record or deep nesting; the code pairs once; a removed phone is refused; writes are checked and never touch the background switches; the key arrives sealed; the PIN is salted and its lockout survives a reboot | `ManageChannelTest`, `ManageConnectionTest`, `PairKeyCacheTest`, `TvConfigTest`, `PinGateTest`, `PairingOfferTest` |
| The phone refuses a code with a host name, a public address or any malformed field, cleans what a TV shows, tries discovered TVs only at possible ports, sends only edits its own check passes, and reads a camera frame only as a whole code | `PairingOfferTest` (phone), `TvLinkTest`, `TvSyncFlowTest`, `TvStateCodecTest`, `TvSceneDraftTest`, `QrDecoderTest`, `TvDiscoveryTest` |

[bridge-security]: https://github.com/jaroslav-sazma/cue-bridge/blob/main/docs/security.md
[vault-security]: https://github.com/jaroslav-sazma/cue-vault/blob/main/docs/security.md
