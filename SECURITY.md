# Security policy

## Reporting a vulnerability

Report privately through GitHub's **Security → Report a vulnerability** on this repository, which
opens a private advisory only the maintainer can see. If that is not available to you, email
apps@sazmovi.cz instead. Please do not open a public issue for a vulnerability.

Useful in a report: the version of Cue: React & Act, the Android version, and the shortest sequence
of steps or the `adb` command that shows the problem. A proof of concept is welcome but not required
— a clear description of the mechanism is enough to start.

Cue: React & Act is a one-person project maintained in spare time, with no security team behind it.
Reports are handled on a best-effort basis: there is no promised response time, no paid bounty and
no guaranteed patch window. A fix lands as soon as the maintainer can make one, and the advisory is
published once it ships.

Supported: the latest release. Older versions receive no fixes.

## What Cue: React & Act is, in security terms

Cue: React & Act is an offline Android launcher. It has no accounts, no backend and no analytics,
and nothing of its own reports to its developer or to anyone else. The launcher's own network
traffic is limited to the Home Assistant instance the user set up, and only when they set one up:
calls to the addresses they typed in or picked, a search for the instance on the local network when
they ask for it, and — during sign-in — a socket on the phone's own loopback address that waits for
the browser to come back, plus the instance's sign-in page opened in a browser tab. The optional Mac
bridge, off by default, adds the user's own paired Mac: TLS connections to it on the local network,
and a Bluetooth link while it is in range, which also carries those connections where the two share
no network. The optional vault adds no traffic of its own: it reads one encrypted file the user
picked, through Android's document access, from the app that holds it — the Google Drive app.
Managing a TV from the phone adds the user's own paired TVs: connections the phone opens to them on
the local network, only while its TV screen is open, and a search of a few seconds for a TV's
advertised service when one is no longer at its last address. The TV launcher, a separate APK under
the same application id, has no Home Assistant, bridge or vault; its traffic is HTTPS requests to
the Streaming Availability API, only while the user has entered a key of their own for it, and the
pictures its rows show, fetched from the addresses apps wrote into the TV's Watch Next list or the
API returned. Only while the user has a phone paired with a TV profile, or its pairing code on
screen, does the TV launcher also listen: on the local network, only while its home screen is
started, for connections that only that phone's key or the one-time secret of the code can open. The
TV launcher has two switches, both off until the user turns them on, each through a page that says
what it does; a home switch turned on directly in the TV's settings does nothing until the launcher
has shown that page and the user confirmed it. With **Turn on YouTube resume detection** it also
loads the thumbnails of YouTube videos from `i.ytimg.com`, and it connects to the TV's own adbd on
the loopback address, with a key of its own the user allows on the TV's screen, to start a helper
process under the shell's uid that follows the YouTube app's log lines and media session and reports
to the launcher through a provider only the shell's uid may call. To find that session the helper
lists the profile's active media sessions with their apps' package names, attaching to none but
YouTube's, and it follows which app's uid comes to the foreground or leaves it, only to know when to
greet a profile's launcher and when YouTube left the screen or came back to it; it keeps neither.
With **Turn on Cue: as the default home screen** the user enables an accessibility service of the
launcher in the TV's settings, which filters the remote's keys and sees which window is in front,
never its content. On a TV whose vendor keeps the launcher from starting on its own, **Allow it with
USB debugging** uses the same adbd connection, with the same key, to grant the launcher the vendor's
`AUTO_START` app op, which starting the helper grants as well. The watch launcher, a Wear OS APK
under the same application id, talks to nothing but the phone, over the Data Layer of Google Play
services, which connects only the same app signed with the same key on paired devices. It evaluates
nothing: the phone sends it what to show, and a tap on it names a scenario and a button for the
phone to run from its own copy of that scenario. For a button that needs the phone's screen, the
watch asks the phone's Wear OS app to open a link on the phone, which carries a single-use code the
phone handed out a moment before. While the watch app is open and shows a Home Assistant state, it
asks the phone for the states every few seconds, naming only the scenarios and buttons it shows; the
phone reads them from Home Assistant itself and sends back the states, never a credential or an
address.

Sensitive data it can hold, all of it inside the app's private storage, kept out of cloud backup and
out of device-to-device transfer when moving to a new phone:

- the Home Assistant credential — the refresh token of a signed-in session, or a long-lived token —
  encrypted with an AES-GCM key held in the Android Keystore;
- the pairing secret for incoming Home Assistant events, which also goes into the user's own Home
  Assistant when they upload the blueprint from the launcher;
- the Home Assistant addresses, and the home Wi-Fi names or BSSIDs that tell the launcher it is at
  home;
- the Mac bridge's pairing: the paired Mac's certificate fingerprint, name and address, and the key
  that seals its Bluetooth frames, itself sealed with an AES-GCM key held in the Android Keystore.
  The phone's own TLS key is generated inside the Keystore and never leaves it. All of it is deleted
  when the bridge is turned off or unpaired. Notifications and clipboard text pass through memory on
  their way between the phone and the Mac and are not stored; a clip from the Mac that arrives while
  the phone is locked waits in memory until the unlock, until the phone has been out of the Mac's
  range for about a minute or until the companion service's window closes, whichever comes first;
- the TV pairings, per paired TV profile: its address and names, the pair key, sealed with an
  AES-GCM key held in the Android Keystore (`cue.tv.pairs`), the TV's last configuration and
  description, the user's edits not yet sent, and a News key the user entered, sealed the same way
  until the TV has taken it. Unpairing deletes the entry, and the last one gone takes the Keystore
  key with it;
- the vault: the reference to the vault file the user picked, with its persisted read grant, and the
  vault's content key (CEK), sealed with an AES-256-GCM key held in the Android Keystore that opens
  only after a biometric or screen-lock authentication for that one use; the file's vault and key
  ids beside it. While the vault is unlocked, a copy of the still encrypted file sits in the app's
  private storage, outside every backup, and the CEK in memory; only what an app reads is decrypted,
  into that read's buffer and a cache of at most sixteen 64 KiB segments. The lock, the automatic
  lock or the end of the process deletes the copy and drops the key and the cache; nothing decrypted
  is ever written to storage. *Forget vault* deletes the reference, the sealed key and the Keystore
  key, and resets the vault's settings;
- notification titles and texts: a notification that activates a scenario has its title and text
  stored with the tile it raised, until that tile ends (after 60 seconds unless the scenario sets
  its own duration or an event that ends it) or — when no such event is set and no state the
  scenario also checks holds the tile — the notification goes away, together with any values the
  scenario's rules pulled out of it. While the notification listener is bound, the title and text of
  each posted notification from an app a scenario listens to are also held in memory, to tell
  whether one is still there when another is dismissed; other apps' notifications are not kept, once
  the scenarios are loaded shortly after the listener binds. A notification shown as a sample while
  building such a rule is held only by the open form. Notification count badges, when switched on,
  keep in memory only each notification's key and a few flags — never its title or text;
- a remembered place: its coordinates, their accuracy and the time it was saved, looked for after
  the user's tap, for at most 30 seconds, and stored with the tile that shows it until that tile
  expires or is closed; never exported;
- the Home Assistant event log (the last 100 events with their payloads, clearable), the apps the
  user hid, and per app the time of its last launch and how often it was opened from search
  (clearable);
- read but not stored: contacts and calendar entries, only after the user granted the matching
  permission and only while a feature needs them, and what the media widget's player is playing —
  title, artist, cover — held in memory only while the widget is on screen;
- the last description written for an AI chat, when the user creates a scenario that way: the
  scenario format plus an inventory of the phone — app labels and packages with their links,
  activities, widget providers and the system actions the phone cannot run, and only the parts the
  user ticked: the apps' shortcuts with their capabilities, paired Bluetooth device names and
  addresses, Home Assistant entity ids, names and services. It is one file in the app's cache,
  replaced by the next, and leaves the app only when the user shares it with an app of their choice
  or saves it.
- on a TV, per Android user (each TV profile): the Streaming Availability key, sealed with an
  AES-256-GCM key held in the Android Keystore — without user authentication, since the daily
  refresh opens it unattended — and sent only in a request header to the API host its prefix
  selects; the Watch Next titles hidden from the Continue row, each with its last engagement time,
  and the News titles hidden; and the News cache, public catalogue data together with the time each
  service was last fetched, which tells which services' apps are installed; the phones paired with
  the profile, each with a pair key sealed under a Keystore key, and in a child's profile the parent
  PIN, kept as an HMAC under another Keystore key, not in plain text. Watch Next rows and the TV's
  notifications are read only while the home screen is started and are not stored: the notifications
  are held in memory until the screen stops. With YouTube resume detection on, the profile's list of
  unfinished YouTube videos — id, title, channel, length, position and time, at most 30 and none
  older than 30 days — deleted when the switch goes off; and in the main profile its adb key, RSA
  2048 generated in the Android Keystore and never exportable, the first time a confirmation page
  that shows its fingerprint opens there, with the time it last got through to adbd. Both are
  deleted when YouTube resume detection is switched off, unless the home switch's *Allow it with USB
  debugging* was asked and has not got through — then once it gets through, or is dropped by
  switching the home switch off, while YouTube resume detection is still off — and when a
  confirmation page that showed the key is left without its Confirm, by Cancel, Back, Home or
  closing the settings, while YouTube resume detection is off and the key never got through.

Exported scenario and configuration files carry neither the credential, the Home Assistant
addresses, the pairing secret nor anything of the Mac bridge, and the Bluetooth MAC addresses and
Wi-Fi network names inside them are replaced with placeholders. The rest is exported as it is —
scenario names, notification filters, Home Assistant entity ids, links, app shortcut ids, the home
screen layout and the list of hidden apps — and is worth a look before a file is shared.

## Threat model

What Cue: React & Act defends against:

- **Another app on the same device.** It can send the launcher's event broadcast, and it can hand
  the launcher a file to import. Both paths are treated as untrusted input. Until the secret
  matches, a broadcast is read for nothing but the pairing secret and — for the log of a rejected
  one — its code, both as plain values, so a malformed one is dropped rather than able to crash the
  home screen, and rejected broadcasts are rate-limited. A file is accepted only as a `content:`
  link the sender granted, and lands in a preview that shows what every imported tile would do
  before the user confirms anything. The file provider that hands an AI chat its description is not
  exported: it serves that one cached file, and only to the app a send grants a one-off read. While
  a Mac is paired, an app can also hand *Send to Mac* a text, as the selection menu and the share
  sheet do; the text goes to the user's own Mac clipboard, read as plain text only and capped at
  100 KB, and the Mac announces it. While the vault is unlocked, its documents provider is exported,
  but guarded by `MANAGE_DOCUMENTS`, which only the system's document UI holds: another app reaches
  a vault file only through the read grant a picker hands it for the file the user picked, never the
  whole vault, and only until the vault locks: document ids hold for one unlock, so a grant the app
  kept, or a link it stored, finds nothing in a later one, and the lock revokes every such grant.
  Nothing in it can be written, created, renamed or deleted.
- **Scenario JSON pasted from an AI chat.** It is untrusted input, treated like an imported file:
  the same import gate, then a check against the phone — installed apps, their shortcuts and
  screens, paired devices, Home Assistant entities and services, widget providers, the system
  actions it can run. What the scenario's taps would run — Home Assistant calls, link targets, every
  action — is listed before anything else happens, and nothing is saved until the user saves it in
  the builder.
- **A link the user pasted in.** A deep link may be a serialized intent, which is a target and not
  just an address. It is parsed, but never started as it arrived: permission grants are stripped
  from it, a selector is dropped, and a link aimed at the launcher's own components or at a `file:`
  is refused, as is an app screen of the launcher itself, so pasting a link found on the web cannot
  turn into a way into Cue: React & Act itself. A web address passes only in the form Android and a
  browser read alike — `https://` and a plain host, with no `\`, user info or invisible character in
  it, and a scheme with no space or tab in it — so a link cannot name one site in the import preview
  and open another.
- **Another app on a TV, through Watch Next.** Any app can write rows into the TV's Watch Next list,
  so every row is untrusted input. The provider records the package that wrote a row, and the badge
  on its card is that package's own name, or none where the launcher cannot see the app, so a row
  cannot borrow another app's; its title is only shown, and rows are deduplicated by key, so a
  repeated one cannot crash the row. Its link (`intent_uri`) is parsed but never started as it
  arrived: a selector is dropped, permission grants are stripped, and a link aimed at the launcher
  itself is refused; a link that does not parse or start falls back to the writing app's own launch
  intent, and when that fails too the launcher says so in a toast — nothing the row holds can crash
  the home screen. Its artwork is loaded only from an `https:`, `http:`, `content:` or
  `android.resource:` address, never a `file:` one, and the release build's network policy refuses
  cleartext `http:`.
- **The Streaming Availability API's answers.** An answer longer than 4 MiB is given up as it
  arrives, as a failure to try again later; the rest are parsed as typed JSON with unknown fields
  ignored, and the cache keeps only what the rows show. A title's link is followed only when it is
  `https:`, and only by the service's own app, to whose package the intent is addressed, so it never
  opens a browser; its pictures are loaded only from `http(s):` addresses.
- **Other apps' notifications on a TV.** The TV's notification listener is exported but guarded by
  `BIND_NOTIFICATION_LISTENER_SERVICE`, which only the system holds. It reaches every app's
  notifications, and so it is bound only while the home screen is started: the manifest turns off
  the system's own binding of it, the launcher asks for the binding when the screen starts and
  releases it when the screen stops, and a binding that arrives while nobody wants it — after the
  process restarted, say — is released at once without reading anything. While bound, it holds each
  notification's app, title, text and time in memory to show them, and drops them when the screen
  stops; nothing is stored or sent. A notification is cleared or opened only on the user's OK, and
  opened by sending its own intent, with the launcher's allowance to start activities from the
  background lent to it, as the system's own panel does.
- **Other apps on a TV, against the YouTube helper's way in.** The helper reports through
  `HelperProvider`, which is exported. Its manifest permission, `android.permission.DUMP`, keeps out
  apps that do not ask for it but is no real gate — it is a development permission that
  `adb shell pm grant` gives any app that declares it — so the provider checks that its caller is
  the shell's uid and refuses everyone else. Only that uid can say hello and hand over a binder, and
  a record it delivers is checked field by field — an 11-character video id, texts cut to length,
  numbers within range — and stored only while the profile's switch is on. The helper, for its part,
  takes calls on its binder only from the launcher's own app id, a stop only from the main profile,
  and calls a profile's provider only while it belongs to the package that started it, signed with
  the key it was told, so that a provider another app takes over after an uninstall gets nothing.
  The helper reads only the `cobalt` lines of the YouTube app's own uids that name a navigation —
  logcat drops every other line before it reaches the helper — and logd attributes them by the
  writer's socket, so no other app can feed it a video by logging as YouTube.
- **The home network and other apps, while USB debugging is on.** YouTube resume detection, and
  allowing the launcher to start on a TV that blocks it, need USB debugging, and while it is on the
  TV's adbd listens on port 5555 of every interface, not only on the loopback address the launcher
  uses, and any app on the TV can connect to `127.0.0.1:5555` as the launcher does. adbd admits only
  keys the user allowed on the TV's screen, so the launcher offers its public key — and with it the
  *Allow USB debugging?* dialog — only from the user's own Confirm or Try again, never on its own,
  and shows the key's fingerprint, in the dialog's own format, with the advice to confirm only a
  dialog showing it: a dialog raised at the same moment from the network, or by another app with a
  key of its own, shows another one. The port cannot be closed while YouTube resume detection
  works: the helper stays in adbd's process group, which the system ends with adbd, so turning USB
  debugging off closes the port and stops the helper at once. The launcher then dials nothing: adb
  authenticates the client, never the daemon, so whatever app listened on the free port could pass
  for adbd and have the launcher's key sign tokens of its choosing. While USB debugging is on, adbd
  holds the port; on a TV that keeps it from listening there, another app could take it and pass for
  adbd all the same — it could make the link look ready, though no helper would run, and learn the
  fixed commands the launcher runs, nothing secret, but it would gain no shell.
- **The TV's accessibility service.** The home switch's service is exported only behind
  `BIND_ACCESSIBILITY_SERVICE`, which only the system holds, and the system binds it only while the
  user has it enabled in the TV's settings. It asks for key filtering and window state changes,
  never window content, and does only this: it swallows Home and, on the Assistant's results, Back,
  starts the launcher, performs one Back when Home is pressed over the screensaver, which the
  screensaver takes and ends, and lets every other key through untouched. It keeps nothing of what
  it sees and sends nothing; deciding on a key, it only compares and assigns.
- **The home network, against a TV's phone channel.** A paired phone manages a TV profile over a
  plain TCP connection on the local network, and the TV listens only while its home screen is
  started and a phone is paired or the pairing code is on screen. Every connection is an ephemeral
  X25519 exchange whose record keys mix in a key the phone and the TV already share — the pairing
  code's secret or the phone's pair key — so a device in the middle, without that key, can neither
  read nor forge a single record, and nothing names the profile or the phone before the first record
  opens. The TV takes at most four connections at a time and closes one that has not got through its
  handshake and `hello` within 20 seconds of its accept, however slowly its bytes come, so a
  stranger cannot hold the listener's slots for longer. The code's secret is good for one pairing
  and only while the page shows it, so whoever sees the code can pair, which is what the code is
  for; in a child's profile — one the TV marks as a profile where accounts cannot be added or
  removed, as it does a supervised kids profile — a parent PIN keeps the page closed, five wrong
  tries lock it for a growing while that changing the TV's clock or restarting it cannot shorten,
  and the PIN is checked against an HMAC under a Keystore key. What a phone writes is checked as a
  file import is, and a News key it sends is sealed on arrival and never sent back. The phone, for
  its part, takes a scanned or pasted code as untrusted input — only a whole code of this version
  with a port, a 32-byte secret and, as the host, an IPv4 address of a private or link-local range,
  the names stripped of control and direction characters — and reads what a TV answers the same way:
  frames capped at 4 MiB, every member checked for its type and left out when wrong, names
  sanitized, lists capped, a pairing id taken only as 16 hex digits. A host name or an address on
  the internet is refused, so a forged code cannot send the phone, or the News key it carries later,
  anywhere else, and a TV found on the network is tried only in those ranges too. It reaches a TV
  only from its TV screen, and a socket that screen leaves is closed at once.
- **The network and the radio between the phone and the Mac.** Pairing trusts nothing it is told:
  the phone finds the Mac by a Bonjour flag that only says where to look, and both sides accept any
  certificate on the pairing connection. The phone shows a six-digit code derived from both
  certificate fingerprints and both ephemeral X25519 keys; the Mac's user types it in, and the Mac
  compares it with its own in constant time, so the code is what binds the Mac's side of the pairing
  to the phone that showed it. The phone commits to its key before it learns the Mac's, the Mac's
  key is fresh for each attempt, and each attempt ends the Mac's pairing mode. A second device that
  asks to pair while a pairing runs is told the Mac is busy. Each side's `pair-confirm` carries an
  HMAC proof keyed by the shared secret and checked in constant time: the phone sends its own right
  after revealing its key, and the Mac sends its own once it has accepted the typed code and
  completes once the phone's has verified too. The phone completes the pairing when the Mac's proof
  verifies and pins the certificate it observed on the pairing connection. Both sides show the first
  eight characters of the Mac's certificate — the phone in its bridge settings, the Mac in its
  pairing window — so the two can be compared. After pairing, every connection over the network is
  TLS 1.3 with mutual authentication, and each side accepts only the leaf certificate it pinned. A
  connection over the Bluetooth L2CAP channel, which the phone uses where the two share no network,
  is authenticated by possession of the pairing key instead: each side sends a fresh X25519 key, and
  the record keys are derived from that exchange together with the pairing key, so a device without
  the pairing can neither seal nor open a single record, and a recorded connection stays unreadable
  even if the pairing key leaks later. Its records are sealed with ChaCha20-Poly1305 under a key per
  direction and a counter that never repeats under it. Bluetooth frames are sealed with
  ChaCha20-Poly1305 under a key derived during pairing, with a nonce bound to the direction and a
  sequence number that is never used twice under the key and accepted at most once, so a frame that
  is forged, replayed or reflected back is dropped. A foreign Bluetooth device can connect,
  subscribe and open the channel, but reads nothing and is never taken for the phone: the Mac counts
  a subscriber as the phone only once a frame that subscriber wrote itself has opened, and sends a
  stranger nothing but a sealed wake-up call — never a closing, a reply or a clip. The phone,
  likewise, counts a Bluetooth connection as one to the Mac only once a frame from the Mac has
  opened over it. While the bridge is off its companion service and the *Send to Mac* entry are
  disabled components, so nothing of it can be reached or bound.
- **A hostile network.** The address away from home is forced to `https://`, and a cleartext
  `http://` address is only accepted at all when its host is a local one — a `.local` name, a
  private or a Tailscale address — since being at home cannot protect a connection that leaves the
  network. Such an address is then contacted only while the device is at home: on a Wi-Fi network
  the user named, or with the paired instance answering on the local network, so the credential is
  not sent in the clear to whatever answers that name on a foreign LAN. The same rule holds for an
  address that arrives from the mDNS record of a discovered instance, and testing the connection
  obeys it instead of probing. A discovered address never replaces a filled-in one silently — a
  notice under the field names the old address until it is saved or edited — and the test sends a
  stored credential only to addresses the user has saved: any other address is reported as untried
  and nothing is sent.
- **Someone in the user's Google account.** The vault file in Google Drive is encrypted on the Mac
  with a key that only the master password unwraps, so the account yields one unreadable file;
  changing the password changes the key, so an old password that leaked opens only the copies from
  before the change. An offline attack on the file is limited by PBKDF2 with 600 000 iterations and
  the password's own strength. A file tampered with in the account is detected before anything of it
  is shown: the phone opens only a file whose every segment authenticates.
- **A lost or stolen device, offline.** The credential, the bridge's frame key, the TV's Streaming
  Availability key, its phones' pair keys and the phone's TV pair keys are sealed with Keystore keys
  that never leave the device, the bridge's TLS key lives in the Keystore itself, and nothing is
  written to a backup or carried over to a new device. The vault's content key is sealed with a
  Keystore key that every use has to unlock with the user's fingerprint, face or screen lock, so a
  locked vault stays closed to whoever holds the phone without them; while it is locked, nothing of
  its content is on the phone at all.
- **Other apps and web pages, against the watch's way into the phone.** Only the Data Layer carries
  a tap, and it connects only Cue: React & Act signed with the same key on the paired watch. A tap
  names a scenario and a button, never an action: the phone builds that scenario's card afresh from
  its own scenarios and runs what it holds there only if the scenario shows on the watch at that
  moment, the button is enabled and runs without the phone's screen, and the button is still the one
  the watch drew — the tap carries a key of the button (a SHA-256 over the scenario, its label and
  its actions, as the phone made it) and a tap whose key differs from the phone's own, or carries
  none, runs nothing and is answered as stale. So a tap on a card drawn before the user edited,
  reordered or re-triggered the scenario never runs the button that took its place. The vault's
  unlock never runs from the watch, whatever arrives. A place the watch read for *Remember the
  place* comes the same way, on a request of its own that names the button too: the phone takes it
  only for a button that still remembers the place and is otherwise unchanged, only while a scenario
  waits for a place, and only as a real point that states its accuracy, no rougher than 50 m, and is
  stamped around now, and saves it as it saves a place read on the phone — so the worst a forged one
  could do is mark a wrong spot, which the phone trusts the paired watch not to send, as it trusts
  its confirmation. What needs the phone's screen runs only through a link to `WatchOpenActivity`,
  which is exported and `BROWSABLE` because the phone's Wear OS app opens it as a link. Any app or
  web page can therefore open that link, but it runs nothing without a code the phone handed out
  over the Data Layer for one button: 128 random bits, good once and for a minute, held in memory
  only, spent as the link arrives. An unknown, used or expired code finishes the activity without a
  trace, and even a good one runs only that button, and only if it is still the same, as a tap on
  the phone would, fingerprint prompt included. The button runs only within that minute: on a locked
  phone it asks for the unlock first and runs nothing unless the user unlocks within it, and a
  screen that does not come on in time runs nothing either. The codes are not secrets from the
  user's own devices — the phone's Wear OS app carries them, and the system's activity dump shows
  the last one to whoever has `adb` — which is why each is spent at its first use. A link is scoped
  to its build's application id, so a debug build's link never opens the release build beside it. A
  request for Home Assistant states comes the same way and names only scenarios and the keys of
  their buttons, never an entity: the phone reads the entities its own scenarios name, only for
  scenarios that show on the watch at that moment, through the same connection and rules as its
  tiles, answers at most three requests in any second, and changes nothing in Home Assistant for it.

What it does not defend against, by design:

- **Whoever wears an unlocked watch, and the watch's word for it.** A Home Assistant action that
  asks for confirmation takes the fingerprint, the face or the screen lock on the phone, but on the
  watch a deliberate gesture or a tap on the confirm button: a double pinch confirms, a turn of the
  wrist or the cancel button dismisses. The two prove different things — the fingerprint who is
  asking, the gesture that the wearer of an unlocked watch meant it — as with payments from the
  watch. The phone skips its prompt only for a tap that came over the Data Layer marked as
  confirmed, and the watch asks only when it has a screen lock, so a watch taken off the wrist locks
  and confirms nothing until it is unlocked; without a screen lock it refuses to confirm at all. The
  phone cannot check either: it takes the watch's word that the wearer confirmed and that the watch
  has a screen lock, and it trusts that word only because it comes from Cue: React & Act signed with
  the same key on the paired watch. Whoever holds the watch unlocked on their wrist can confirm what
  its app offers, as they could tap it on an unlocked phone, and sees the Home Assistant states its
  cards show.

- **A watch without a screen lock, or a lost one.** The phone runs what a tap from the paired
  watch's app names, within the checks above, without knowing who tapped: whoever holds an unlocked
  watch, or any watch without a screen lock, can run every button that does not ask for confirmation
  — a Home Assistant action without it, Do Not Disturb, the ringer, the flashlight, *Lock the Mac* —
  and sees the Home Assistant states its cards show. Distance does not limit this: a watch with
  Wi-Fi or a mobile connection of its own reaches the phone through Google's servers, where the Data
  Layer relays it. A button that asks for confirmation is still refused on a watch without a screen
  lock. A watch without one is the owner's choice, as a phone without one is: the phone runs the
  same buttons for whoever holds it, and the watch app adds no lock requirement the phone does not
  have. The defence is the watch's own screen lock, which the README asks the user to set; a lost
  watch is cut off by *Remove watch* (**⋮** → **Watch**), which takes every scenario off the watch
  so that no tap from it names one that shows there, and for good by unpairing it in the watch's
  companion app.

- **A rooted or physically unlocked device.** Anything with root, `adb` or the unlocked screen can
  read the app's private storage and therefore the pairing secret. Android's app sandbox is the
  boundary; Cue: React & Act does not try to be a second one.
- **Whoever knows the phone's screen lock.** The vault's key opens with the fingerprint, the face or
  the screen lock alike, so anyone who knows the PIN, pattern or password can unlock the vault on
  that phone, as they can unlock the phone itself.
- **What other apps do with a vault file.** A file the user opens from the vault in another app — a
  viewer, a mail draft — is that app's to keep: a cache, a recent-files entry, a copy. The vault
  being read-only does not stop copying, and while it is unlocked, code that has taken over the
  phone can read it. The system's file picker and file manager may also keep the names of vault
  files they showed among their recent files after the lock: the ids beside them name no path and
  resolve to nothing once the vault locks, but a file's name is what a picker shows, so it stays
  readable there.
- **An outdated copy.** The phone reads the version of the file the Google Drive app last
  downloaded, which can be older than the Mac's; the vault screen shows when the Mac last wrote the
  file it opened, so the user can tell.
- **Someone who deliberately impersonates the home network.** "At home" is decided by a network name
  or BSSID and by the paired instance's identity, none of which is a secret. An attacker who copies
  them on another network can receive a cleartext home address's credential. An `https://` home
  address is not exposed to this.
- **Home Assistant itself.** Whoever controls the user's HA instance can already do more than any
  launcher event would allow.
- **The paired Mac itself.** The bridge trusts the Mac the user paired as the user's own device:
  whoever controls it sees the mirrored notifications and can close them, reply through the phone's
  apps and set the phone's clipboard. It reaches only the notifications it was shown: those of apps
  the user keeps off the Mac and those the lock screen does not show are out of its reach.
- **A paired TV itself.** Whoever controls a TV the user paired sees what the phone sends it — the
  profile's configuration and a News key entered on the phone — and can answer with a configuration
  of its own, which the phone only shows and sends back. It reaches nothing else on the phone.
- **Code running inside the TV launcher, once USB debugging is allowed.** Once the user has allowed
  the launcher's adb key, the launcher's process can run commands as the shell's uid, which reaches
  much more of the TV than an app — other apps' logs, their data through `run-as` in debuggable
  builds, installing and removing apps. Whoever runs code inside that process inherits it, so a flaw
  that lets the network run code there would escalate to the shell: the TV launcher's network
  surfaces are its phone channel under *Manage from phone*, the answers of the Streaming
  Availability API, and pictures decoded from addresses that apps, the API or YouTube's image server
  supplied, each fetch cut off after 15 seconds or 8 MiB. The key cannot leave the Keystore, but the
  process can use it while it exists. Switching YouTube resume detection off ends the helper and
  deletes the key, unless the home switch's *Allow it with USB debugging* was asked and has not got
  through, which then deletes it once it gets through or is dropped, while YouTube resume detection
  is still off; revoking the key takes *Revoke USB debugging authorizations* in Developer options,
  and turning USB debugging off closes adbd altogether, the helper with it. A deleted key's public
  half, like an uninstalled launcher's, stays in the TV's list of allowed keys until revoked there,
  harmless without its private half.
- **Anyone with the shell's uid.** Whoever reaches the TV's adbd with an allowed key, or as the
  helper, is already beyond what the launcher can guard. Such a client can say hello to the
  launcher's provider in the helper's place and so cut the real helper off, or feed it made-up
  YouTube records, and any app can take the abstract socket name that keeps a second helper out, so
  the helper cannot start. Each of these stops YouTube resume detection, which the switch then shows
  as not running; none of them reads anything from the launcher.
- **What a Watch Next row opens.** A row's link is confined as described above but not narrowed to
  the app that wrote the row: it can open any activity another app exports, as the writing app could
  itself while on screen. The card names the writing app wherever the launcher can see it.
- **A malicious icon pack or app widget.** Both run as their own app with their own permissions.
  Cue: React & Act only asks the system to draw them. An icon pack's drawables are loaded in the
  launcher's process, where one that fails to load — a bitmap too large for the heap or XML nested
  too deep included — costs only that icon.

## Audit

[`docs/security-audit.md`](docs/security-audit.md) records what a security review of the launcher
covered and what the state of each area is. The Mac app's own side of the bridge — what it stores,
its signing and its residual risks — is described in its repository's
[`docs/security.md`](https://github.com/jaroslav-sazma/cue-bridge/blob/main/docs/security.md). The
vault's Mac side — the Mac app Cue: Vault & View (for Google Drive), which creates and writes the
vault file — is described in the same way in its repository's
[`docs/security.md`](https://github.com/jaroslav-sazma/cue-vault/blob/main/docs/security.md).
