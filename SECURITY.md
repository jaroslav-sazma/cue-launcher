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

## Security model in brief

Cue: React & Act is an offline launcher for an Android phone, with a TV launcher and a watch app
beside it. It has no accounts, no backend and no analytics, and nothing of its own reports to its
developer or to anyone else. Everything it keeps stays in its private storage, out of cloud backup
and device-to-device transfer, but for what its watch scenarios show: the phone puts that content
into the Data Layer of Google Play services, and the watch app keeps it on the watch. Its
credentials and keys are sealed with keys held in the Android Keystore; the one secret kept in plain
text, the pairing secret of Home Assistant events, authorizes nothing off the device. It talks to
the network only for features the user turns on:

- **Home Assistant**, once set up: the addresses the user typed or picked; a search on the local
  network when the user asks for one, and, for an instance picked in the system's list, an mDNS
  query on the Wi-Fi before a call, to tell whether the phone is at home; and a loopback socket on
  the phone while the user signs in.
- **The Mac bridge**, off by default: the user's own paired Mac, over mutually authenticated, pinned
  TLS on the local network and an end-to-end encrypted Bluetooth link.
- **The vault**: no traffic of its own. It reads one encrypted file the user picked, through
  Android's document access, from the Google Drive app.
- **The reader**, Cue: Feed & Follow, off by default: while its screen is open, the feeds the user
  added, the pictures of their articles and the icons and page heads of the websites, over `https`
  alone and never at a private, local or loopback address; the system's WebView for the website
  tabs, which loads what those websites load — a website on the local network too, once the launcher
  was allowed to reach it for something else — and checks addresses with Google Safe Browsing; and
  the default browser for an article the user opens.
- **Managing a TV**: the user's own paired TVs on the local network, only while the phone's TV
  screen is open.
- **The watch**: the Data Layer of Google Play services, which connects only the same app signed
  with the same key on a paired watch, and may relay through Google's servers while the watch is
  away from Bluetooth.
- **The TV launcher**: the Streaming Availability API with the user's own key, pictures for its
  rows, a listener for the paired phone while its home screen is started, and — only with its
  switches turned on past a page that explains them — YouTube thumbnails and the TV's own adbd on
  the loopback address.

It is built to hold against:

- **Another app on the same device.** Every exported entry point is either guarded by a permission
  only the system holds, or treats what it receives as untrusted: the Home Assistant event broadcast
  needs a pairing secret, a file to import lands in a preview, the vault's files reach another app
  only through the system's picker, and the reader's activity takes nothing from the intent that
  opens it, while its bridge for backups is not exported at all.
- **A hostile file, link or pasted text.** Scenario files and scenarios pasted from an AI chat pass
  the same bounded import gate and a preview that shows what every tap would do before anything is
  saved; links are checked so that none can reach into the launcher itself or name one site and open
  another. Feeds, page heads, OPML files and the reader's part of a backup are capped, feeds and
  OPML files are read without a DTD, and every address they bring passes one rule.
- **A hostile local network or radio.** A Home Assistant address away from home must be `https://`,
  a cleartext one is used only at home; once paired, the Mac bridge, the phone's channel to a TV and
  the watch's link accept only the peer paired with them, and an address found on the network passes
  the same checks as a typed one. The reader's own fetcher refuses every private, local and loopback
  address, after each lookup and each redirect.
- **Someone with the user's Google account.** The vault file there is encrypted with a key only the
  master password unwraps, and a tampered file is refused before anything of it is shown. A copy of
  the file can be attacked offline, guess after guess, so it is only as strong as the master
  password.
- **A lost or stolen phone with a screen lock.** Credentials and keys are sealed with Keystore keys
  that never leave the device, and the vault's key opens only after a fingerprint, face or
  screen-lock check for each use.
- **A hostile website in a reader tab.** It runs as in a browser, but gets no bridge into the app,
  no file, camera, microphone or location, no download of its own and no plain `http` page — not
  even a form's POST leaves — and a link into another app opens only on a tap, as a plain view of
  its address. A renderer that crashes takes only its page.
- **Other apps on a TV.** Watch Next rows, notifications and the YouTube helper's channel are
  untrusted input, and the helper's provider admits the shell's uid alone.

It does not hold against, by design:

- **A rooted device, or anyone with `adb` or the unlocked screen.** Android's app sandbox is the
  boundary; Cue: React & Act does not try to be a second one. Whoever knows the phone's screen lock
  can also open the vault.
- **A user approving a foreign key in the TV's *Allow USB debugging?* dialog**, and code running
  inside the TV launcher once its own key is allowed, which then acts as the shell.
- **The peers the user trusts**: their Home Assistant instance, their paired Mac, their paired TV,
  their paired watch — including a watch without a screen lock, which runs every button that asks
  for no confirmation — and the feeds and websites they add to the reader.
- **A website in a reader tab reaching the local network** once the user granted the launcher the
  local network permission, for Home Assistant, the Mac bridge or a TV: the permission belongs to
  the whole app, and the reader's address filter holds only its own fetcher. With a system proxy,
  names resolve at the proxy, out of that filter's sight.
- **Process separation as a file boundary.** The reader runs in a process of its own, which keeps a
  crash, a hang or a website's memory out of the home screen's, but under the same uid as the
  launcher.
- **Someone who impersonates the home network** against a cleartext `http://` home address; an
  `https://` address is not exposed to this.
- **Someone present at the moment of pairing**: a device on the Wi-Fi where the Mac bridge is being
  paired that runs the pairing itself, and anyone who sees a TV's pairing code while it is on screen
  and reaches the TV's network first. The README asks for pairing the Mac on a Wi-Fi the user
  trusts, and the TV's page lists every paired phone.
- **What other apps do** with a vault file opened in them, and a malicious icon pack or app widget,
  which run as their own apps.

Where to read more:

- [`docs/security.md`](docs/security.md) — how each area holds, the risks it accepts and why, and
  the tests that hold every claim;
- [`PRIVACY.md`](PRIVACY.md) — what the launcher reads, stores and sends, and to whom;
- [`docs/bridge-protocol.md`](docs/bridge-protocol.md),
  [`docs/vault-format.md`](docs/vault-format.md) and
  [`docs/tv-config-protocol.md`](docs/tv-config-protocol.md) — the Mac bridge's protocol, the
  vault's file format and the phone's channel to a TV;
- the security of the two Mac apps, in their own repositories: Cue: Relay & Reply's
  [`docs/security.md`][bridge-security] and Cue: Vault & View (for Google Drive)'s
  [`docs/security.md`][vault-security].

[bridge-security]: https://github.com/jaroslav-sazma/cue-bridge/blob/main/docs/security.md
[vault-security]: https://github.com/jaroslav-sazma/cue-vault/blob/main/docs/security.md
