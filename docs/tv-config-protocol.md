# Cue: TV configuration protocol

`tvConfigProtocolVersion: 1`

This document describes how Cue: React & Act on a phone manages the configuration of Cue: React &
Act on a TV: the scenes, the base dock, News and the look of one TV profile. It is an internal
document of this repository and, like the rest of it, GPL-3.0-or-later; both ends live here, so
unlike [the bridge protocol](bridge-protocol.md) it is no cross-repository contract.

The model is fixed: the configuration lives on the TV, which is the source of truth, and the phone
is its editor and courier. A phone pairs with one TV profile by scanning the code that profile
shows; everything travels over the local network, directly between the two, with no server and no
cloud. The TV listens only while its home screen is started.

The key words MUST, MUST NOT, SHOULD and MAY are to be read as described in RFC 2119 and RFC 8174
when, and only when, they appear in all capitals.

## Conventions

The conventions are those of the bridge protocol: big-endian integers, `‖` for concatenation,
`lp(x) = u16be(len(x)) ‖ x`, SHA-256, HKDF-SHA256 (RFC 5869), X25519 (RFC 7748) and
ChaCha20-Poly1305 (RFC 8439). Base64url is RFC 4648 §5 without padding. JSON follows RFC 8259.

## Roles and lifetime

| Term | Meaning |
|---|---|
| TV | The TV launcher in one Android user, that is one Google TV profile. It is the TCP server. |
| Phone | The phone launcher. It is the TCP client and opens every connection. |
| Pairing secret | 32 random bytes the TV shows in its code. It authenticates one pairing and is then used up. |
| Pair key | 32 bytes both sides derive during a pairing and keep; it authenticates every later connection. |
| Pairing connection | A connection authenticated by the pairing secret. It pairs and does nothing else. |
| Session | A connection authenticated by a pair key. It carries the requests. |

The TV listens on TCP while its home screen is started and a phone is paired with the profile or the
code page (*Settings → Manage from phone*) is open, and at no other time. When the screen stops, the
listener and every open connection close. The listener binds every interface — loopback included —
on the port it had the last time when that port is free, on any port otherwise. The pairing secret
exists only while the code page is open and the screen started; a new one is drawn whenever the page
opens and after every pairing that completes with it.

A phone that cannot connect therefore says that the TV has to be on, on its home screen, and on the
same network.

## Discovery

While it listens, the TV advertises one DNS-SD service:

| Property | Value |
|---|---|
| Service type | `_cuetv._tcp` |
| Instance name | The TV's device name |
| Port | The listener's port |
| TXT record | `v=1`, the protocol version as decimal digits |

Nothing identifies a profile or a pairing before a connection is authenticated, so a phone that
knows several TVs tries the saved endpoint first and then each instance it finds at an IPv4 address
of the ranges in [The code](#the-code); a TV that holds none of the phone's keys closes the
connection after the phone's first record (see [Handshake](#handshake)). The advertisement only says
where to look; trust never derives from it.

## The code

The code is a QR code of a URI:

```
cuetv:pair?v=1&h=<host>&p=<port>&s=<secret>&tv=<TV name>&pr=<profile name>
```

| Field | Meaning |
|---|---|
| `v` | The protocol version, `1` |
| `h` | The TV's IPv4 address on its network as a dotted quad without leading zeros, private (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`) or link-local (`169.254.0.0/16`), a site-local one first |
| `p` | The listener's port |
| `s` | The pairing secret, base64url of exactly 32 bytes |
| `tv` | The TV's device name, percent-encoded UTF-8 |
| `pr` | The profile's name as the TV calls it, percent-encoded UTF-8: *Main profile*, *Kids profile* or *Profile n* |

A phone refuses a code whose scheme, version, host, port or secret is not as above — a host name or
an address outside those ranges included: the phone sends the TV the News key, so no code may point
it at a host on the internet. A TV without such an address shows no code. In a child's profile — one
where accounts cannot be added — the page shows the code only after the parent PIN, unless the
parent turned that off on the page; nothing of the PIN travels in the protocol.

## Handshake

Every connection starts the same way, the construction of the bridge's
[L2CAP transport](bridge-protocol.md#l2cap-transport) with another key mixed into the salt:

1. The phone sends its fresh ephemeral X25519 public key, 32 raw bytes.
2. The TV answers with its fresh ephemeral X25519 public key, 32 raw bytes.
3. Both derive the record keys; the phone then sends its first record, which carries `hello`.

```
ss       = X25519(own ephemeral private key, peer ephemeral public key)
salt     = SHA-256(lp(K) ‖ lp(pkPhone) ‖ lp(pkTv))
okm      = HKDF-SHA256(IKM = ss, salt = salt, info = label, L = 64)
K_pt     = okm[0..31]      the phone → TV record key
K_tp     = okm[32..63]     the TV → phone record key
K_pair   = HKDF-SHA256(IKM = ss, salt = salt, info = UTF-8 "app.cue.tv/pair-key/v1", L = 32)
```

- On a pairing connection `K` is the pairing secret and `label` is `app.cue.tv/pairing/v1`; on a
  session `K` is the pair key and `label` is `app.cue.tv/session/v1`. `K_pair` is derived on a
  pairing connection only.
- The TV does not know which key the phone holds. It tries, on the phone's first record, the key of
  every phone paired with the profile and, while the code is on screen, the pairing secret; the one
  under which the record opens says which phone or which code this is. A record that opens under
  none ends the connection without a reply. The TV pairs at most 8 phones per profile, so the trial
  stays short.
- Mixing `K` into the salt is the authentication: without the pairing secret or a pair key nobody
  can produce or open a record, whatever ephemeral keys they swap in. The fresh ephemeral keys give
  every connection forward secrecy, and `K_pair` comes from the pairing's own exchange: a pairing
  secret seen after the pairing opens nothing that was recorded under the pair key.
- A side whose X25519 result is all zeros closes the connection. Each side wipes `ss` once the keys
  are derived. The phone closes when any wait for the TV lasts more than 15 seconds. The TV holds
  every connection to one deadline of 20 seconds from its accept, however its bytes trickle in: a
  session has to have its `hello` answered by then, and a pairing connection has to be over; one
  that is not is closed. Past its `hello` a session waits for requests as [Sessions](#sessions)
  says.

## Records and frames

After the handshake each direction is a sequence of records, exactly the bridge's L2CAP records:

```
record     = length ‖ ciphertext
length     = u16be, 17 ≤ length ≤ 16_400
ciphertext = ChaCha20-Poly1305(key = the direction's key, nonce, aad = empty, plaintext)
nonce      = 00 00 00 00 ‖ u64be(counter)
```

Each direction counts its records from 0; the keys are new on every connection, so a counter never
repeats under a key. A record that does not open with the next counter ends the connection. The
concatenated plaintexts form a stream of frames, the bridge's TCP framing without its sidecar:

```
frame  = length ‖ body
length = u32be, 1 ≤ length ≤ 4_194_304
body   = a UTF-8 JSON object with a string member "type"
```

Record boundaries carry no meaning. A malformed frame — a length out of range, a body that is not
UTF-8 or not a JSON object, a missing `type` — ends the connection without a reply. A receiver MAY
also take a body that nests objects and arrays more than 131 levels deep, the body itself counting
as the first, for a malformed frame; that leaves room for a scene nested as deep as a scenario file
may be, three levels down in a `config-put`. Unknown members are ignored; an absent optional member
and `null` mean the same.

## Connections

Each side's first frame is `hello`. The phone sends its own first; the TV answers once that frame
has opened.

| Member | Sender | Meaning |
|---|---|---|
| `v` | both | The protocol version, `1` |
| `tv` | TV | The TV's device name |
| `profile` | TV | The profile's name, as in the code |
| `kid` | TV | Whether this is a child's profile |

A TV that receives another version answers `bye` with the `reason` `version-mismatch` and closes; a
phone whose `hello` comes back with another `v` closes as well.

### Pairing

On a pairing connection the phone's next frame is `pair-request` with `name`, the name the phone
shows for itself, which the TV lists under the paired phones (control characters dropped, at most 40
characters). A profile that has 8 phones answers `too-many-phones` and leaves the code as it is;
otherwise the TV uses up the code, stores the phone with its pair key and answers:

| Answer | Meaning |
|---|---|
| `pair-ok` with `pairId`, `tv`, `profile` | Paired. `pairId` is 16 hex digits naming the pairing on the TV |
| `error` `pairing-expired` | The code was used by another phone or left the screen meanwhile |
| `error` `too-many-phones` | The profile has 8 phones paired; one has to be removed first |
| `error` `storage-failed` | The TV could not store the pairing |

Both sides then keep `K_pair`: the TV sealed under a Keystore key of the profile, the phone as it
keeps its own secrets. The phone sends `bye` and closes; a pairing connection never turns into a
session.

### Sessions

On a session the phone sends requests and the TV answers each with exactly one frame, in order. A
request MAY carry `id`, a string, a number or a boolean, which the answer repeats; an `id` of
another type is not repeated. The TV closes a session after 60 seconds without a request, when its
screen stops, and at once when the phone is removed on the TV. The phone ends a session with `bye`.

| Request | Members | Answer |
|---|---|---|
| `state` | — | `state` |
| `config-get` | — | `config` with `version` and `config` |
| `config-put` | `ifVersion` (long), `config` (object) | `put-ok` with the new `version`, or `error` |
| `scene-activate` | `scene` (string) and `duration`, or `off: true` | `ok`, or `error` |
| `unpair` | — | `ok`; the TV forgets the phone and closes |
| `bye` | — | none; the TV closes |

Any other `type` is answered with `error` `unknown-request`, so a newer phone learns what an older
TV does not know.

### `state`

| Member | Meaning |
|---|---|
| `v` | The protocol version |
| `configVersion` | The configuration's version, see [Versions](#versions) |
| `tv`, `profile` (`name`, `kid`) | As in `hello` |
| `launcher` (`version`, `code`) | The TV launcher's version name and code |
| `apps` | The TV apps in the Apps section's order, each `package`, `label` and `banner` (whether it has a banner of its own) |
| `genres` | The genres a default genre may name, each `id` and `name` in the TV's language |
| `accents` | The accents the base accent may take, `#RRGGBB` |
| `country` | `chosen` (the profile's choice or `null`), `tv` (the TV's own country or `null`), `applied` (the catalogue in force or `null`), `supported` (the countries the News key covers, or `null` without that list) |
| `scenes` | `count`, `digest` (16 hex digits that change with any scene) and `manual` — the scene switched on by hand, `id` and `until` (an instant or `null` for until switched off), or `null` |

### The configuration

`config-get` answers with the whole of what a phone may change, and `config-put` sends the whole of
it back:

| Member | Type | Meaning |
|---|---|---|
| `scenes` | array of objects | The profile's scenes, each one scenario document of the [scenario format](scenario-format.md#tv-scenes); at most 64 |
| `dock` | array of strings or `null` | The base dock, package names in order, at most 40; `null` while it was never set up, and in a put it leaves the dock as it is |
| `accent` | string | The base accent, `#RRGGBB`, one of the `accents` of `state` |
| `rows` | object | `inputs`: whether the Inputs row is on |
| `news` | object | `genre`: the default genre — `null` for the profile's default, `"*"` for all, or a genre id; `country`: a two-letter country code or `null` for the TV's own; `keyStatus`: `unset`, `usable`, `rejected` or `unreadable` |

The News key never leaves the TV. A put MAY carry `news.setKey`, the key in plain text of printable
ASCII without spaces (`!` to `~`) and of at most 200 characters, which the TV seals under its
Keystore on arrival — the same as typing it in on the TV — or `news.removeKey: true`; not both. A
put ignores `keyStatus`. A new key or another country starts the same refresh of News as the TV's
own settings page.

A put is checked whole before anything changes: every member has to be present and of its type,
every scene has to pass the same validator as a scenario file imported on the phone and be one valid
scene, and no two scenes may share an `id`. Otherwise the answer is `error` `invalid-payload` with
`problems`, each a `path` (`accent`, `scenes[2]`, `news.country` …) and a `detail` meant for a log,
and nothing is applied. A valid put replaces the settings in one transaction and then the scene set.
A scene switched on by hand that the put removes is switched off with it. The phone checks what it
can before it sends a put — at most 64 scenes and no `id` twice, the dock's length, duplicates and
package names, and the accent against `state` — and does not send one that fails: the edits stay on
the phone for the user to fix.

### Versions

The TV counts every change of the configuration in `configVersion`, whoever made it: a phone's put,
and on the TV a change of the accent, the dock, the key, the genre, the country, the Inputs row, or
a scene added or deleted. Switching a scene on or off is no change of the configuration. A put names
the version it was made over in `ifVersion`; when that is no longer the TV's, the answer is `error`
`version-conflict` with the TV's `version`, nothing is applied, and the phone reads the
configuration again before it decides. The TV checks the version once more inside the settings'
transaction, so of two puts over one version exactly one applies. A put whose scenes then fail to be
written answers `error` `storage-failed` with the version already moved on, so the phone reads what
is there.

### `scene-activate`

With `scene` and `duration` the scene is switched on by hand, as on the TV's Scenes page; `duration`
is `one-hour`, `three-hours`, `until-midnight` or `until-off`. Only a scene with a `manual`
condition can be: another answers `error` `not-switchable`, an unknown `scene` `error`
`unknown-scene`. With `off: true` the scene switched on by hand, if any, is switched off.

### Errors

An `error` carries `code` and, for some codes, `message` for a log:

| Code | Meaning |
|---|---|
| `bad-request` | A request lacks a member or has one of the wrong type |
| `unknown-request` | The TV does not know the request's `type` |
| `version-conflict` | The configuration changed since `ifVersion`; `version` is the TV's |
| `invalid-payload` | A put that does not pass; `problems` lists why |
| `unknown-scene` | No scene of that `id` |
| `not-switchable` | The scene cannot be switched on by hand |
| `key-failed` | The TV's Keystore could not seal the new key; nothing was applied |
| `storage-failed` | The TV could not store what was asked |
| `pairing-expired`, `too-many-phones` | See [Pairing](#pairing) |

## Unpairing

Either side may unpair. On the TV, *Settings → Manage from phone* lists the profile's phones and
removing one forgets its pair key and ends its open session at once; the phone finds out on its next
connection, whose first record then opens under no key. The phone unpairs with `unpair`, after which
the TV forgets it the same way. Re-pairing takes a new code.

## Test coverage

Both ends share the wire — the handshake, the records, the frames and the code's URI — in
`engine/src/main/kotlin/app/cue/launcher/system/tvmanage/`. The TV's side is in
`tv/src/main/kotlin/app/cue/launcher/tv/manage/`; its tests in
`tv/src/test/kotlin/app/cue/launcher/tv/manage/` run the protocol's phone side, the phone's own
handshake among it, against it over loopback, and check the salt and the records against the
bridge's own vectors in `fixtures/bridge/l2cap.json`, since both constructions are that transport's,
and the record keys and `K_pair` under this protocol's own labels against known answers worked out
apart from the code over the RFC 7748 §6.1 keys. The phone's side is in
`app/src/main/kotlin/app/cue/launcher/system/tvmanage/`; its tests in
`app/src/test/kotlin/app/cue/launcher/system/tvmanage/` run it against a TV built from the shared
handshake over loopback, check its first bytes and its first record against the same vectors, and
hold the code's parsing to the rules of [The code](#the-code).
