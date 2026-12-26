# Cue: React & Act

[![CI](https://github.com/jaroslav-sazma/cue-launcher/actions/workflows/ci.yml/badge.svg)](https://github.com/jaroslav-sazma/cue-launcher/actions/workflows/ci.yml)
[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-blue)](LICENSE)

![Cue: React & Act — your rules, your triggers. A dynamic dashboard that reacts to your context.](fastlane/metadata/android/en-US/images/featureGraphic.png)

Cue: React & Act is an Android launcher that shows what you need right now, and you are the one who
decides what "right now" means. Every tile at the top of the home screen is a small scenario of your
own: a few conditions, and the tile that should appear while they hold. A meeting in your calendar
starts and a button to silence the phone is there; once the meeting ends, a button to turn the sound
back on takes its place. You come home and connect to your Wi-Fi, and a button to unlock the front
door appears, because Cue: React & Act can optionally talk to your own Home Assistant. Nothing is
guessed or learned behind your back: if a tile is on the screen, one of your rules put it there, and
when the rule stops holding, the tile goes away.

Around those tiles is a calm launcher that stays the way you set it up: apps and widgets the
launcher never rearranges, a dock, a scrollable widget page with a dock of its own, and an app
drawer with search.

- **Private by design.** No account, no ads, no telemetry. Everything happens on the phone; the only
  network traffic goes to your own Home Assistant and your own Mac, if you set them up, and to the
  feeds and websites you add to its feed reader, Cue: Feed & Follow, whose website tabs also have
  Google's Safe Browsing check the addresses they open.
- **Asks only when it needs to.** A permission is requested when you set up the thing that needs it,
  and saying no turns off just that one thing.
- **One file for everything.** Your setup, scenarios included, exports to a single file — a backup,
  or a scenario to share with someone else.
- **Open source.** Free software under GPL-3.0-or-later, in English and Czech.

> [!IMPORTANT]
> **Phones need Android 17 or newer, TVs Android TV 14 or newer, watches Wear OS 7 or newer.**
> Older versions cannot install Cue: React & Act, and no build for them is planned. The watch app
> works only together with the phone launcher.

**[More screenshots](fastlane/metadata/android/en-US/images/phoneScreenshots/) ·
[Download](#download-and-install)** · on Google Play as "Cue: React & Act" in a closed test
anyone can join

> **Why it exists.** It began with one mute button: silence the phone before a meeting, turn the
> sound back on afterwards — without two permanent tiles for it and without yet another widget on a
> pile of them. So the button became a rule, shown only while it is the thing I need. Other rules
> followed the same shape: headphones connect, so a music widget is at hand; I arrive home, so a
> button to unlock the door appears — and for that one, Home Assistant. Around those rules grew the
> launcher I wanted for myself: a home screen for what matters right now, a widget page for
> planning, work and reading, and a searchable drawer for everything else. Since I was building it
> anyway, it may as well be out here for anyone who likes this way of using a phone.
>
> **Why it is free.** I don't want anything back from it — no money and no data about you. That is
> why there are no ads, no paid version and no telemetry, and why nothing runs in the background
> unless something you switched on needs it. The GPL keeps it that way: anyone may build on
> Cue: React & Act, but what they hand out has to stay open as well, under a name of its own. So if
> anyone ever asks you to pay for Cue: React & Act or a copy of it, you can have the same thing here
> for free.

## Contents

- [How it works](#how-it-works)

**[On the phone](#on-the-phone)**

- [Finding your way around](#finding-your-way-around)
- [The home screen](#the-home-screen)
- [The widget page](#the-widget-page)
- [The app drawer](#the-app-drawer)
- [Launcher settings](#launcher-settings)
- [Scenarios](#scenarios)
- [Home Assistant](#home-assistant)
- [Mac bridge](#mac-bridge)
- [Vault](#vault)
- [Cue: Feed & Follow](#cue-feed--follow)
- [Example scenarios](#example-scenarios)
- [Creating scenarios in an AI chat](#creating-scenarios-in-an-ai-chat)

**[On a TV](#on-a-tv)**

- [Install on a TV](#install-on-a-tv)
- [The home screen](#the-home-screen-1)
- [Discover and Apps](#discover-and-apps)
- [News and Discover](#news-and-discover)
- [Filters and hiding](#filters-and-hiding)
- [The notification bell](#the-notification-bell)
- [Settings](#settings)
- [Making it the TV's home](#making-it-the-tvs-home)
- [YouTube in Continue watching](#youtube-in-continue-watching)
- [Profiles](#profiles)
- [Scenes](#scenes)
- [Manage from phone](#manage-from-phone)
- [TVs](#tvs)

**[On a watch](#on-a-watch)**

- [Install on a watch](#install-on-a-watch)
- [Scenarios on the watch](#scenarios-on-the-watch)
- [The Cue: widget](#the-cue-widget)
- [The watch app](#the-watch-app)
- [Tapping on the watch](#tapping-on-the-watch)
- [A screen lock on the watch](#a-screen-lock-on-the-watch)
- [Home Assistant states on the watch](#home-assistant-states-on-the-watch)
- [Parking from the wrist](#parking-from-the-wrist)
- [The watch face](#the-watch-face)
- [Battery on the watch](#battery-on-the-watch)
- [Removing the watch](#removing-the-watch)

**[Reference](#reference)**

- [Backups and sharing](#backups-and-sharing)
- [Scenario file format](docs/scenario-format.md)
- [Permissions](#permissions)
- [Battery and background](#battery-and-background)
- [Privacy and security](#privacy-and-security)

**[The project](#the-project)**

- [Download and install](#download-and-install)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)

---

## How it works

A **scenario** is one rule: *when* something holds, *show* this tile.

```
WHEN   a calendar event is in progress
SHOW   a small tile "Silence" — one tap switches the phone to vibrate and turns on Do Not Disturb
```

The tile appears as the meeting starts and goes away as it ends. Add a second scenario — *when the
phone is silent, show "Turn the sound on"* — put both in the same place, and the two become one
button that always offers what makes sense right now.

Everything else follows from three ideas:

- **A condition is a state or an event.** A state lasts — you are on your home Wi-Fi, the phone is
  charging — and the tile stays exactly as long as the state does. An event happens at one moment —
  a notification arrives, the doorbell rings — and the tile stays for a time you set: a minute, an
  hour, a day.
- **A tile** comes in one of three sizes and carries one or more buttons, a line of text, one of the
  launcher's own widgets (clock, calendar, media player) or any app widget.
- **Where a tile lands** is decided by its priority: the higher, the further left. A tile you want
  to find without looking can be fixed to one place instead.

A scenario without any condition is **static content**: it shows whenever nothing triggered needs
its space, so the area never sits empty. A fresh install starts with one, the clock in the large
tile.

---

# On the phone

## Finding your way around

Cue: React & Act has four places: the **home screen**, the **widget page** to its left, the **app
drawer** and the **launcher settings**.

```
                            ┌──────────────────────────────┐
                            │  large tile  4×2             │
   WIDGET PAGE         ◀────├───────────────┬──────────────┤────▶  an action you choose
   swipe left-to-right      │  medium  2×2  │  medium  2×2 │       swipe right-to-left
                            ├────┬────┬─────┴──┬───────────┤
                            │1×1 │1×1 │ 1×1    │ 1×1       │   ◀── dynamic area:
                            ╞════╧════╧════════╧═══════════╡       tiles from your scenarios
                            │  apps, folders, widgets      │
                            │  4 × 3                       │   ◀── static area:
                            ├──────────────────────────────┤       stays where you put it
                            │  dock  4                     │
                            └──────────────────────────────┘
                                 ▲ swipe up → app drawer
                                 ▼ swipe down → notifications
```

| Gesture | What it does |
|---|---|
| Swipe up, anywhere | opens the app drawer |
| Swipe down | opens the notification shade |
| Swipe from left to right | goes to the widget page |
| Swipe from right to left | runs the action you pick in the settings — opening an app you reach for often, say; nothing until you pick one |
| Long-press an empty spot | *Home screen options*: add an app, a widget or a folder, change the wallpaper, open the **Launcher settings** |
| Long-press an icon, a tile or a widget | its own menu |

On the first start Cue: React & Act offers to become the default home app, or to be just tried out
first. It does not start empty: the dock holds your phone, messages, camera and browser apps, the
large tile shows the clock and the widget page the calendar — all of it yours to change.

---

## The home screen

### The dynamic area

The top half belongs to your scenarios. Its shape never changes — one large tile (4×2), two medium
(2×2) and four small (1×1) — only what is in it does.

- **Each size is a queue.** Running scenarios fill the slots of their size from the left, the
  highest priority first. A tile in an ordinary slot is simply a button: a tap runs its action.
- **The last slot of each size takes what does not fit.** In the large and the medium size it turns
  into a **stack**: swipe up or down on it to flip through the tiles, while a `+N` badge and dots
  show how many there are. The swipe works over an app widget too — the widget keeps its taps and
  its own scrolling. The last small slot turns into a **folder**: a tap opens the remaining buttons
  as a list, because a tile that small is too fiddly to swipe.
- **Static content fills the rest.** Scenarios without conditions stand at the end of every queue,
  so a slot shows them whenever nothing triggered needs it.
- **A tile that cannot show its value does not show.** When a tile's text needs something that is
  not there right now — a Home Assistant state that will not load, a value missing from a
  notification — the tile steps aside and the slot shows whatever is next, rather than an empty or
  outdated field.
- **Closing a tile early.** A tile that an event brought up can be closed before its time runs out:
  long-press it → **Close**. A tile that follows a state stays until the state ends.

A tile from a notification also picks up the notification's **progress bar** (a delivery on its way,
a ride, a timer) and its **reply field**: long-press → **Reply**. A launcher widget in a tile has
its **Widget settings** in the same menu.

How the queue decides, and how to fix a tile to one place, is under
[Priority and position](#priority-and-position).

### The static area and the dock

Below the tiles is an ordinary home screen: a grid of 4 × 3 and a dock of four. It holds apps,
folders, app widgets and the launcher's search bar, and **the launcher never rearranges it** — not
when a tile comes or goes, and not when you uninstall an app: that leaves a gap, and reinstalling
the app does not fill it back in.

- **Add an app**: long-press an empty spot → *Add an app*, or long-press an app in the drawer → *Add
  to the home screen*.
- **Move** an icon by dragging it. **Long-press** it for the app's shortcuts, *Move to a folder* and
  *Remove*.
- **Folders**: long-press an empty spot → *New folder*; long-press the folder to rename it. Inside
  an open folder, long-press an app to move it left or right, or out of the folder.
- **Widgets**: long-press an empty spot → *Add a widget*. Only widgets that fit are offered, the
  launcher's own search bar among them.
- **Lock the layout** in *Appearance & features* once it is the way you want it: nothing can then be
  moved, added or removed by accident.

---

## The widget page

Swipe from left to right on the home screen and you are on a page just for widgets: a scrollable
column of as many as you like, in the order you like, with a dock of four apps of its own at the
bottom. The idea is to keep the home screen light and give the organised side of your day a place of
its own — mail, calendar, tasks, notes — and to keep the apps that belong with them, or the ones you
read your news in, in its dock.

- **Add a widget** with the button at the end of the column. A fresh install starts the page with
  the launcher's calendar; remove it and it stays removed.
- **Long-press a widget** to move it up or down, remove it, open its settings, or **Change the
  height**. App widgets start the full width of the page and two rows tall; the handle that appears
  under the widget makes it taller or shorter by whole rows. Hold the handle at the bottom edge and
  the page scrolls along, so a widget can grow past the fold. Tap anywhere else or press back when
  you are done. The launcher's own clock and calendar keep their size.
- **The dock** shows four dashed outlines while it is empty. Long-press one → *Add a shortcut*; the
  outlines go away with the first app.

Moving between the two pages is a step in depth: the home screen sinks back and blurs while the
widgets come forward one after another, and the wallpaper drifts a little the other way. The home
screen always shows exactly the part of the wallpaper you chose in Android's wallpaper picker; the
wallpaper only moves when the picker kept some spare width beside it, and with animations turned off
in the system settings it stays still.

---

## The app drawer

Swipe up anywhere. The search field sits right above the keyboard: type a few letters and press
Enter to launch the top result, the one marked with ↵.

- **Search is forgiving.** It ignores case and diacritics and copes with a typo or with letters
  taken from the middle of a name.
- **It learns from you, on the phone.** An app you often launch from search moves up for the letters
  you type, so `no` can find OneNote ahead of the apps that merely begin with "no". A fully typed
  name still always wins, a typo never overtakes an exact match, and a single letter is ordered by
  how a name starts. The history never leaves the phone and can be cleared in the settings.
- **Everything else is a scroll away**: below the results, all apps from A to Z, with an index along
  the side for jumping.
- **Long-press an app** to add it to the home screen or to hide it. A hidden app is gone from search
  and from the list, but its icon on the home screen stays; *Appearance & features → Hidden apps*
  brings it back.
- **Optional rows**, in *Appearance & features → Drawer*: contacts in the results, with buttons to
  call or message (asks for contacts access); an **Ask AI** row that hands the query to your
  assistant app only when you tap it; and a **Search the web** row when nothing matches.

The launcher's own entry in the drawer, **Cue: React & Act**, opens the launcher settings while it
is the default home app. Anywhere else — another launcher, the store, while you are only trying it
out — it opens the home screen of Cue: React & Act.

---

## Launcher settings

Long-press an empty spot on the home screen → **Launcher settings**. There are three tabs:

- **Scenarios** — your scenarios and the **+** button for a new one (see [Scenarios](#scenarios)).
  Its **⋮** menu holds *Import*, **Home Assistant** (see [Home Assistant](#home-assistant)), **Mac
  bridge** (see [Mac bridge](#mac-bridge)), **TVs** (see [TVs](#tvs)), **Watch** — whether a Wear
  OS watch is connected and has the watch app of Cue: React & Act, with **Install on watch** where
  it has not — **Vault** (see [Vault](#vault)) and *About*, with the version, the licences and
  *Report a bug*.
- **Appearance & features** — how the launcher looks and behaves, below.
- **Backups** — exporting and restoring (see [Backups and sharing](#backups-and-sharing)).

### Appearance & features

| Setting | What it does |
|---|---|
| **Icons** | *Native icons* as the apps draw them, an installed *Icon pack*, or *Tinted mode* — monochrome silhouettes for a calmer screen. An icon that does not suit tinting can be set back to native from its long-press menu. Tiles in the dynamic area always draw tinted glyphs, whatever is set here. |
| **Accent colour** | the colour of highlights: a lit Home Assistant entity, notification badges, the clock hands, today in the calendar, progress bars. *Main* and *Second* come from the Material You palette Android builds from your wallpaper and follow light and dark mode; *Custom* is a `#RRGGBB` colour of your own, used as it is in both. The settings screens keep the system colours. |
| **Reduced transparency** | solid surfaces instead of frosted glass, with no blur. |
| **Notification count badges** | off by default. The number of an app's notifications on its icon — on the home screen, in both docks, in an open folder and in the drawer; a closed folder shows a dot instead, and tiles never get either. Badges follow Android's own rules: nothing shows while *Notification dot on app icon* is off in the system, for an app whose dots are off, or while Do Not Disturb hides them. Asks for notification access. |
| **Drawer** | contact search, the *Ask AI* and *Search the web* rows, hidden apps, clearing the launch history. |
| **Gestures** | what the right-to-left swipe on the home screen does: any action from the [action sheet](#actions) — *Open Cue: Feed & Follow*, say — or nothing. Swiping up always opens the drawer. |
| **Lock the layout** | icons, folders and widgets can no longer be moved, added or removed. |
| **Create scenarios in an AI chat** | experimental, off by default — see [Creating scenarios in an AI chat](#creating-scenarios-in-an-ai-chat). |
| **Cue: Feed & Follow** | off by default, under *Feed reader*. Adds Cue: Feed & Follow, the feed reader that comes with Cue: React & Act, as an app of its own for your feeds and websites — see [Cue: Feed & Follow](#cue-feed--follow). Turning it off closes it and clears its cache; its sources and tabs stay. |

There is no font setting on purpose: Cue: React & Act draws its text in Google Sans Flex — a Pixel's
own cut, with the bolder text rounded the way the system rounds it, the bundled copy of the same
font on any other phone — and follows the system font size; above 120 % the icon labels step aside
rather than crowd the grid. Cue: React & Act speaks English and Czech. It takes whichever of the two
comes first in the phone's list of languages, and English when neither is there; to use the other
one for Cue: React & Act alone, pick it in *Settings → System → Languages → App languages*.

### Widget settings

The launcher's own search bar, calendar and media widget carry **Widget settings** in their
long-press menu, the same entry an app widget has:

- **Search bar** — what a tap does. By default it searches in the browser.
- **Calendar** — what a tap does (by default it opens your calendar app) and which calendars it
  reads. By default those are the ones visible in your calendar app; a pick of your own can include
  a calendar hidden there.
- **Media** — which player it follows. YouTube Music until you pick another; the list holds the apps
  that let other apps control their playback.

The settings belong to the widget, not to one copy of it, so a change applies wherever it sits: home
screen, widget page or a tile. The player is part of a backup; the calendar choice is not, because
calendars are tied to one phone.

---

## Scenarios

### Creating a scenario

*Launcher settings → Scenarios → **+***. The builder takes five steps:

1. **When it shows up** — the conditions, or none for static content, and an optional name.
2. **Which tile** — large, medium or small.
3. **What shows up** — the content, and what a tap does.
4. **Priority and position** — see [Priority and position](#priority-and-position), and with a
   watch also where it shows — see [Scenarios on the watch](#scenarios-on-the-watch).
5. **Summary** — every row reopens its step; then **Save the scenario**.

While you edit a condition, the builder tells you whether it holds right now — *✓ holds now* or *✗
does not hold now* — so you see at once whether you got it right. Leaving a scenario you have not
saved asks first. A scenario can be switched off without deleting it. Changing a scenario whose tile
is showing keeps the tile: a new priority, name, size, content or position simply redraws it.
Switching the scenario off takes the tile away, and so does changing its conditions, until they hold
again.

The list groups the scenarios by size and orders each group by priority; drag a row to change its
priority. Each row spells its conditions out as a sentence, such as *18:00–23:00 ∧ Wi-Fi Home*. An
open scenario shows how it stands right now — its conditions hold, it waits for an event, or which
condition does not hold — and which scenarios outrank it in the queue. Its menu offers *Edit*,
*Duplicate*, *Export* and *Delete*.

There is also a second way in: describe the scenario to an AI chat and paste its answer back — see
[Creating scenarios in an AI chat](#creating-scenarios-in-an-ai-chat).

### Conditions

A condition is one of two kinds:

- **A state** holds for a while: *Wi-Fi Home*, *charging*, *18:00–23:00*. The tile is there for
  exactly as long as the state lasts.
- **An event** happens at one moment: a notification from the parcel app, the doorbell, the alarm.
  It has no length of its own, so you set **how long the tile stays visible**: 30 s, 60 s, 5 min or
  any number of minutes (`1.5` works too). The same event arriving again restarts the countdown
  instead of adding a second tile. The last choice, *event*, keeps the tile until another event ends
  it instead — see [Until an event](#until-an-event).

Every state condition opens with a **Holds when** switch that turns it around: *charging* or *not
charging*, *Wi-Fi Home* or *away from Wi-Fi Home*. Turning a condition around does not help one
Cue: React & Act cannot read, though: without the permission it needs, it stays unknown either way.

**Several conditions.** From the second condition on, a switch above the list says how they combine:

- **all at once** (the default) — every condition has to hold. *18:00–23:00 **and** Wi-Fi Home* is
  an evening at home. At most one event fits here, because two events never arrive at the same
  instant.
- **any of them** — one is enough. *Charging **or** Wi-Fi Home*. Any number of events can join, and
  whichever arrives decides how long the tile stays. When a state and an event are both in, the
  event shows the tile for its time, and if the state starts holding in the meantime, the tile stays
  until the state ends.

Adding a second event to a lone event switches the scenario to *any of them* by itself.

#### Holds while the state lasts

| Condition | Holds while | Example | Needs |
|---|---|---|---|
| **Time window** | the time is between *from* and *to*, on the days you pick; a window may cross midnight | weekdays 07:00–09:00 → your transit app | — |
| **Bluetooth connected** | any device, or the one you pick, is connected. The pick offers the paired devices too, so the car does not have to be around | the car's handsfree → navigation buttons | Bluetooth permission |
| **Wi-Fi** | the phone is on any Wi-Fi, or on the network you name | Wi-Fi *Home* → buttons for the house | location, only for a named network |
| **Charging** | the phone is charging | charging → a button for the alarms | — |
| **Headphones or speaker** | an external audio output is connected | headphones → your music app | — |
| **Something is playing** | any app plays, or one of the apps you tick. A pause shorter than a minute does not count as stopping | YouTube Music plays → the media widget | notification access |
| **Ringer mode / do not disturb** | the phone is silent, on vibrate, ringing, or in Do Not Disturb | silent → "Turn the sound on" | — |
| **Calendar event** | any calendar event is in progress — or, with minutes set, from a while before it starts until a while before it ends | a meeting → "Silence" | calendar |
| **Home Assistant — state** | an entity is in one of the states you pick | the TV is `playing` or `paused` → its remote | Home Assistant connected to Cue: React & Act |
| **Mac nearby** | the Mac you paired is close to the phone | the Mac on your desk → "Silence" | the Mac bridge turned on and paired with your Mac |
| **Mac locked** | the Mac you paired is close to the phone and its screen is locked. While the Mac is away it is neither locked nor unlocked | you locked the Mac at your desk → your messages app | the Mac bridge turned on and paired with your Mac; offered only once it is |
| **Vault unlocked** | the [vault](#vault) is unlocked on the phone. With no vault set up it counts as locked | the vault is open → a button that locks it again | a vault set up on the phone |

- **Calendar event** counts an event with a start and an end time; an all-day event does not count.
  Under the choice, **Start earlier by** and **End earlier by** move it by up to a day's worth of
  minutes. With 15 minutes before the start, a meeting from 14:00 to 15:00 counts from 13:45, so a
  scenario that turns on Do Not Disturb has it on before the meeting begins; with 5 minutes before
  the end as well, it stops counting at 14:55. Left empty, the event's own times apply. Minutes that
  leave nothing of an event — 60 before the end of an hour-long meeting — mean it never counts. The
  scenario's summary names the minutes when there are any, such as *calendar event, counted from 15
  min before it starts*.
- **Home Assistant — state** is followed while the home screen is shown, and read once more when an
  event fires a scenario that also depends on it. While Home Assistant cannot be reached, does not
  answer in time or reports the entity `unavailable` or `unknown`, the condition is unknown and the
  tile stays hidden, turned around or not — see [A state as a condition](#9-a-state-as-a-condition).
- **Mac nearby** holds while the Mac you paired through the [Mac bridge](#mac-bridge) is close to
  the phone: the phone finds it over Bluetooth, and once the Mac leaves it still counts for about a
  minute, so a short gap does not end the tile. Turning the phone's Bluetooth off counts the same
  way: after about a minute the Mac is away, and once Bluetooth is back on the bridge picks up again
  by itself. With the phone locked and asleep the change can come a few minutes later, since the
  phone does not wake up just to notice it. With the Mac bridge off or no Mac paired the condition
  never holds — and turned around, as *Mac not nearby*, it always does. The builder says so and
  offers **Set up the Mac bridge**.
- **Mac locked** holds while the Mac counts as nearby, as above, and has told the phone its screen
  is locked; turned around, as *Mac not locked*, it holds while the Mac is nearby and has told the
  phone its screen is unlocked. A Mac that is away, or has not said anything about its screen yet,
  counts as neither, and the same goes while the Mac bridge is off or no Mac is paired:
  Cue: React & Act cannot tell, as with a missing permission, and the tile stays hidden, turned
  around or not — though a tile an event has already brought up is not taken down just because the
  Mac left: it ends the way an event's tile always does. The builder lists the condition only while
  the Mac bridge is on and a Mac is paired; a scenario that already has it keeps it all the same,
  and with the bridge off the builder says so and offers **Set up the Mac bridge**.
- **Vault unlocked** holds from the moment you unlock the [vault](#vault) until it locks again: with
  a tap, on its settings screen, by its automatic lock or when the phone or the launcher restarts.
  It stops holding the moment the automatic lock runs out, wherever you are: while the home screen
  or the launcher's settings are on screen the vault locks right then and a tile that depends on it
  changes with it, and away from them a scenario that checks it from then on sees it locked, even
  before the vault itself has locked. With no vault set up the condition never holds — and turned
  around, as *Vault locked*, it always does. Unlike *Mac locked* it is always listed in the builder.

#### Happens at a single moment

| Condition | Fires when | Example | Needs |
|---|---|---|---|
| **A moment in time** | the next alarm rings (*At the alarm*), or at a set time on the days you pick (*At a set time*) | the alarm rings → weather and calendar for an hour | — |
| **Bluetooth disconnected** | any device, or the one you pick, disconnects | the car disconnects → "Remember the place" | Bluetooth permission |
| **Notification from an app** | the app posts a notification — optionally only one whose text contains what you type. Up to four values can be [pulled out of its text](#values-from-a-notification) | the parcel app, *pickup* → the pickup code | notification access |
| **Notification ended** | the app's notification goes away — optionally only an ongoing one, shown for at least a while | Google Maps ends a navigation → "Remember the place" | notification access |
| **Home Assistant — event** | your Home Assistant sends an event with the pairing code | `doorbell` → "Open the gate" | [the blueprint](#3-upload-the-blueprint-for-events) in Home Assistant |
| **A place is remembered** | a tile with *Remember the place* is tapped | → "Where I parked" for three days | — |

A few of them need a word more:

- **At the alarm** means the alarm Android shows in the status bar, usually set in the clock app.
  The countdown runs from the ring, not from when you unlock the phone. A snoozed alarm restarts the
  countdown of the tile already showing; an alarm deleted or moved fires nothing; a ring missed
  because the phone was off, or still locked after a restart, gets what is left of the time. With no
  alarm set, the condition simply waits. As the end of a tile, the next ring ends it, even one the
  launcher notices only later.
- **Notification from an app** works while you are in another app too, so the tile is ready when you
  come back, and it goes away when you dismiss the notification — unless the tile waits for an end
  of its own ([Until an event](#until-an-event)). Android hides one-time codes from apps it does not
  trust: since Android 15, a notification in which the system detects a one-time password reaches
  Cue: React & Act with its content redacted, so a value in it cannot be read and its tile does not
  appear.
- **Notification ended** counts the app taking its notification down or you swiping it away; the
  system tidying up — an uninstall, a snooze, a channel switched off — does not. *Shown for at
  least* leaves out a notification that goes away sooner: Google Maps flashes one for a moment as a
  navigation starts. Maps takes its notification down when you arrive and switch the screen off or
  leave the app, when you arrive with the screen already off, and when you end the navigation early;
  walking navigation fires too. An end the launcher did not see — Android restarted it just then —
  fires nothing. The tile can show `{notif:title}` and `{notif:text}` of the notification's last
  version.
- **A place is remembered** keeps the place for as long as its tile: when the time runs out or you
  close the tile, the place is forgotten, and it is never exported. Saving again replaces the place
  and restarts the countdown. The place is looked for after the tap, while the home screen is on,
  for up to 30 seconds — [Where did I park](#7-where-did-i-park) shows how — so wait for the tile to
  change before you lock the phone; leaving earlier cancels it and nothing is saved. It needs the
  precise location. The tile can show it as `{place:lat}` and `{place:lng}`, and how precise it is
  as `{place:accuracy}`.
- **Switched on by hand** belongs to the [scenes](#scenes) of the TV launcher. The builder does not
  offer it; a scenario from a file that carries it imports as usual, but on the phone the condition
  never fires.

**An event's tile ends** when its time runs out, when you close it (long-press → Close), when the
event it waits for arrives, when the notification that brought it is dismissed — unless it waits
for an event — or, for a Home Assistant event, when an end event with the same code arrives. If
Android ends the launcher in the meantime, an event's tile comes back with the time it had left,
and every state is checked afresh whenever you return to the home screen.

#### Until an event

Instead of a time, the *event* choice under *How long it stays visible* keeps the tile until
another event ends it: **a notification arrives**, **a set time comes**, **the alarm rings**, **a
Bluetooth device disconnects** or **a Home Assistant event arrives**. Each takes the settings of the
condition of the same kind — the app and *Text contains* for a notification, the time and the days
for a set time, the device for Bluetooth, the pairing code for Home Assistant — and needs what that
condition needs.

> A child's watch app posts *Watch connected* when the watch turns on and *Watch offline* when it
> turns off. A *Notification from an app* condition for the watch app with *Text contains*
> `connected`, ending when *A notification arrives* from the same app with *Text contains*
> `offline`, shows the tile while the watch is on: *Watch offline* ends it. Dismissing *Watch
> connected* does not — with an end set, the notification only starts the tile, which stays until
> *Watch offline*, the limit below or Close.

- **The same event cannot end its own tile.** When every event that would end the tile also shows it
  — the very same event, or one the condition covers, as a condition with no *Text contains* covers
  any end from its app — a new arrival restarts the tile instead, and the builder says so; set them
  apart, as *Text contains* does above.
- **A set time** ends the tile the first time it comes on one of the days you pick, so *17:00* on a
  tile that appears at 18:00 means 17:00 the next day.
- **You can always close** a tile that waits for its end (long-press → Close).
- **Add a limit if the end could slip past.** A notification posted and dismissed again while the
  launcher could not hear it — Android had just restarted it, say — is missed, and the tile would
  stay. *At the latest after* sets a limit of 1 h, 4 h or 24 h, and whichever comes first ends the
  tile. Without a limit the tile waits for the event however long it takes; the 60-second default
  does not apply.

### What a tile shows

| Content | Size | What it is | Example |
|---|---|---|---|
| **Icon with an action** | 1×1 | one icon with a caption; a tap runs the action | *Silence* |
| **Text only** | 2×2 | one or two lines of text; the whole tile is the button | *Pickup code 482 913*, opening the carrier's app |
| **Text + 2 icons** | 2×2 | a line of text over two buttons, each with a short label | *Navigate* over *Home* and *Work* |
| **4 icons** | 2×2 | four buttons, each with a short label | *Lights*, *Heating*, *Night*, *Gate* |
| **Launcher clock** | 4×2 | a dial, the date and the next alarm; a tap opens the alarms | the clock on the charger at night |
| **Launcher calendar** | 4×2 | the month and the three nearest events, each dotted in its calendar's colour | the morning after the alarm |
| **Launcher media** | 4×2 | what the player you picked is playing, with previous, play/pause and next | headphones connected |
| **App widget** | 1×1, 2×2, 4×2 | any widget an installed app offers | a weather widget in the morning |

About a dozen characters fit a label inside a button before it is cut; an icon without one shows the
glyph alone.

**The media widget** follows only the player picked in its *Widget settings*, never anything else
that plays. A button the player does not offer right now is greyed out, and a tap outside the
buttons opens the player. While that player has nothing loaded, all three buttons are grey and a tap
only opens the app: no launcher can start playback in another app, so the first play happens there.
It needs notification access to see what is playing.

**App widgets** are bound once, through the standard Android dialog; from then on Cue: React & Act
shows and hides the widget by your conditions. While they do not hold, the widget does not exist at
all, so it costs no memory and no battery. Whenever a widget comes into view, Cue: React & Act asks
its app for fresh content — at most once every 30 seconds and never while you are not looking — but
what arrives is up to the app: one that answers shows current data at once, one that ignores the
request shows whatever it last sent. There is no widget maker: the templates stay minimal, and
anything richer is someone else's widget hosted here.

#### Values inside the text

Write `{namespace:key}` anywhere in a tile's text and the value is filled in when the tile is drawn:

| Placeholder | Source | Example |
|---|---|---|
| `{ha:temperature}` | a field from the payload of the Home Assistant event that fired | `Done in {ha:remaining} min` |
| `{ha:sensor.outside_temperature}` | a key containing a dot is an entity id — read from your instance while the tile should be visible, and followed live while the launcher is on screen | `Outside {ha:sensor.outside_temperature} °C` |
| `{notif:title}`, `{notif:text}` | the notification that fired, or the last version of the one that ended | `{notif:title}` |
| `{notif:code}` | a value pulled out of the notification, under the name its rule gives it — see [Values from a notification](#values-from-a-notification) | `Pickup code {notif:code}` |
| `{place:lat}`, `{place:lng}` | the place an *A place is remembered* tile holds, in degrees | `{place:lat}, {place:lng}` |
| `{place:accuracy}` | how precise that place is, in whole metres: you were most likely within that distance of it | `Parked, ±{place:accuracy} m` |

If a value cannot be filled in, the tile is not shown and the slot falls through to what is behind
it; a tile never shows a stale number.

### Actions

Every tap is picked from the same action sheet — the buttons of a tile, the search bar and the
calendar widget (through their *Widget settings*), and the right-to-left swipe.

| Action | What it does | Example |
|---|---|---|
| **Open an app** | launches an installed app | your music app |
| **Something in an app** | one of the things the app offers, in sections: *App shortcuts* (what you see when you hold its icon), *Shortcuts you pick in the app*, *Links into the app*, *What the app can do* (actions it publishes for assistants) and *App screens* | Outlook's calendar picked in the app; Chrome's search screen |
| **System action** | the catalog below | *Flashlight* |
| **Home Assistant action** | a service call on your instance, optionally only after a fingerprint — see [Actions and states](#8-actions-and-states) | `light.turn_off` on `light.living_room` |
| **Custom link (URI)** | opens any address an app understands | `google.navigation:q=Prague`, `spotify:search` |

App shortcuts, shortcuts you pick in the app and what the app can do need Cue: React & Act to be
**the default home app**: Android lets only the current launcher read them. Until it is, those
sections are left out and the sheet says why; links and app screens work regardless. *Shortcuts you
pick in the app* open the app first, you choose the target there — a calendar, a settings page, a
route — and the launcher keeps what comes back. One the scenario format cannot hold is turned down
with a note rather than saved half-way.

Apps of a **work profile** are offered too, with the briefcase they carry in the drawer, and the
action remembers the profile it was picked in: a swipe set to the work Outlook opens the work
Outlook, and the action reads *Open an app · Outlook (work)*. Of a work app, *Something in an app*
offers only its shortcuts — app shortcuts, shortcuts you pick in the app and what the app can do —
because Android opens links and app screens in the personal profile only. While work apps are
paused, opening a work app brings up Android's offer to turn them on, and a work shortcut asks you
to turn them on and tap again. On a phone without a work profile, such an action says its target is
no longer on the phone.

A link can also be a serialized intent starting with `intent:` or `android-app:` — the form Home
Assistant hands out, and the only one that can name a target app. So
`intent://devices/controller?hgs_device_id=…#Intent;scheme=googlehome;package=com.google.android.apps.chromecast.app;end`
opens the Google Home controller. Everything such an intent could reach beyond opening an app is
taken away first: file permission grants are stripped, a link to a `file:` or back into the launcher
itself is refused, and when the intent names a `browser_fallback_url` and its app is not installed,
that web address opens instead. A web address, as a link or as that fallback, has to be written
plainly — `https://` and the site's name, as in `https://example.com/page`: one with a `\`, an `@`
before the site's name, or a space in the site's name or in its `https:` is refused, and the
scenario builder asks you to write it plainly, while such a fallback is ignored, because a browser
could open another site than the one the link seems to name.

#### System actions

| Group | Actions | Notes |
|---|---|---|
| **Sound** | *Silent mode*, *Vibrate*, *Turn the sound on*, *Turn Do Not Disturb on*, *Turn Do Not Disturb off* | need the special *Do Not Disturb access*. Android ties the ringer to Do Not Disturb: silent mode turns it on, vibrate and sound turn it off |
| **Device** | *Flashlight*, *TV remote* | the flashlight is a toggle. *TV remote* opens the remote of the Google TV app, like that app's tile in Quick Settings: pick a TV, then control it. Without the Google TV app it is not offered, and a tile that carries it only says the app is missing |
| **Place** | *Remember the place*, *Show the remembered place* | *Remember the place* looks for where the phone is after the tap — for up to 30 seconds, on screen, never in the background — and saves it for the scenarios that wait for *A place is remembered*; if none waits, nothing is saved and it says so. It needs the precise location, asked at the first tap. *Show the remembered place* opens it in the maps app |
| **Mac** | *Lock the Mac* | locks the screen of the Mac you paired through the [Mac bridge](#mac-bridge), and is offered only while one is paired. A button that only locks the Mac follows it: a laptop while the Mac is nearby and unlocked, a greyed-out lock once it is locked, and a greyed-out crossed laptop while the Mac is away or has not reported its screen yet — greyed out, a tap does nothing. A button that does more than that is never greyed out and runs all its actions. A tap that cannot reach the Mac says why |
| **Vault** | *Unlock / lock the vault*, *Unlock the vault*, *Lock the vault* | unlock and lock the [vault](#vault). *Unlock / lock the vault* is a toggle: on an unlocked vault a tap locks it, otherwise it does what *Unlock the vault* does. *Unlock the vault* asks for your fingerprint, face or screen lock and then, unless you turned that off, opens the vault in the file manager; on a vault that is already unlocked, a tap just opens it there. A button that does nothing but one of the three shows the vault's state — a folder with a closed lock while it is locked, with an open one in the accent colour while it is unlocked — and is never greyed out. A tap the home screen cannot finish — no vault set up, the master password needed, the file to be chosen again, a file that cannot be opened — opens the vault's settings, which say what is missing |
| **Cue: Feed & Follow** | *Open Cue: Feed & Follow* | opens [Cue: Feed & Follow](#cue-feed--follow), the reader, as you left it, an article you had open included. It is offered only while the reader is switched on; a tile that carries it while the reader is off only says so |
| **Panels** | *Volume panel*, *Internet panel*, *Wi-Fi panel*, *NFC panel*, *System settings* | the system's own panels and settings |

**What "Do Not Disturb (Cue:)" is.** Since Android 15 no app can switch the system's Do Not Disturb
itself: Android creates a mode of the app's own instead, listed in *Settings → Notifications →
Modes* as *Do Not Disturb (Cue:)*. Cue: React & Act keeps it only while it is on — switching it off
in any way deletes it, and the next *Turn Do Not Disturb on* creates it again as a copy of your
ordinary *Do Not Disturb* settings. So set who may get through in the ordinary *Do Not Disturb*;
changes to *Do Not Disturb (Cue:)* last only until it is off. *Turn Do Not Disturb off* lifts only
that mode: a Do Not Disturb you switched on by hand, a bedtime schedule or the one *Silent mode*
brought along stays on. *Vibrate* and *Turn the sound on*, on the other hand, end every Do Not
Disturb, as Android does for any app — though one that another app or a schedule started is only
paused until the next restart.

Android does not let any app switch Wi-Fi or Bluetooth directly (open the panel instead) or press
another app's Quick Settings tile (use a link to that app's screen).

#### Several actions on one tap

One button can run a **list** of actions, in the order you set. That is how "silence for a meeting"
becomes one tap, although Android splits it into two switches:

```json
"action": [
  { "kind": "system", "action": "ringer_vibrate" },
  { "kind": "system", "action": "dnd_on" }
]
```

All of them run even when one fails, only the first failure is reported, and the first action
decides the icon. Two actions break the order. *Turn Do Not Disturb on* runs after the others,
because a ringer change after it would end Do Not Disturb again. *Lock the Mac* runs last of all: a
Mac out of reach can take a few seconds to give up on, and that holds up nothing else on the button.

### Priority and position

**Priority** is a whole number, 0 or more; the higher, the further left. It is only compared within
one size, and a tie goes to whichever scenario started later. Static content always stands behind
the scenarios with conditions.

> Two medium slots, and three medium scenarios running at priorities 900, 800 and 700: the first
> slot shows 900, the second — the stack — shows 800 with `+1`, and 700 is one swipe away. When 900
> ends, 800 moves to the first slot and 700 comes to the front of the stack.

**Position** is *Floating* by default: the priority places the tile. A medium or small scenario can
instead take a **Fixed position** — it always shows in the slot you picked and the rest flows around
it. That is for the one button you want to press without looking.

- **Which slots.** A small tile can be fixed to the 1st, 2nd or 3rd slot, a medium one to the 1st.
  The large size has a single slot, so there is nothing to fix. The last slot of a size is never
  offered: what does not fit needs a way in.
- **A slot is shared, never owned.** Any number of scenarios can be fixed to the same slot.
  Whichever of them is running is drawn there; when more are, the same order as in the queue decides
  — a scenario with conditions before static content, then the higher priority, then the later
  start.
- **Only while it runs.** A fixed slot is held only while its scenario is running; otherwise the
  queue fills it as usual. A scenario that loses a shared slot takes the next free one like a
  floating tile.
- **It keeps its slot even with nothing in front of it**, so a slot to its left can stay empty. That
  is the price of the tile never moving; static content usually fills the gap.
- The home screen does not mark a fixed tile. The scenario list does — *pinned to position 1* —
  because such a scenario no longer follows the list's order.

> **A toggle that never moves.** *Meeting → Silence* (a calendar event) and *Silent → Turn the sound
> on* (ringer mode: silent), both small and fixed to the first slot. During a meeting the button
> silences the phone; once it is silent, the same place offers to turn the sound back on.

### Icons and colour

A button's icon comes **from its action** — an app's own icon, a system action's glyph, the glyph
from a Home Assistant event, or, for a Home Assistant action, the icon Home Assistant itself draws
for the entity. Any of them can be replaced from the full **Material Design Icons** set, about 7,000
glyphs under the same names Home Assistant uses, so `mdi:gate` is what you would expect.

A **Home Assistant action without an icon of its own follows its entity**, the way Home Assistant's
dashboards do: a lock shows `mdi:lock` while locked and `mdi:lock-open-variant` while unlocked, a
cover of the class *gate* shows `mdi:gate` while closed and `mdi:gate-open` while open. An icon you
set on the entity in Home Assistant is used as it is, whatever the state, and so is a glyph the Home
Assistant event that raised the tile brings. The builder calls such a button *Follows the state in
Home Assistant*; choose an icon and it stays fixed, *Restore the icon from the action* brings the
changing one back. The icons come from your instance: Cue: React & Act asks for those of the kinds
of entity on your tiles once, and again after Home Assistant updates. Until then, or when your
instance cannot be reached that way, the button shows `mdi:home-assistant`. An icon newer than the
ones that come with the app gives way to the entity's usual one.

Such an icon is never guessed. While the home screen waits for the state that picks it — when you
come back to the home screen, after a restart — the button shows a quiet block of the icon's colour
where the icon will be, and works all the same; the block starts to breathe slowly only if the wait
goes on. An icon that does not wait for a state is there at once: a scene's or a button's, which
only run, one set on the entity in Home Assistant, or one Home Assistant draws the same in every
state. So is a script's, drawn as Home Assistant draws a script that is not running; while Home
Assistant reports the script running, it changes to the running one. Once Home Assistant answers,
the icon for the state takes the block's place. An entity Home Assistant reports as *unavailable* or
*unknown* is drawn the way Home Assistant draws it: the icon Home Assistant gives for that state,
usually the entity's usual one, greyed out — and so is an icon you chose for such an entity;
TalkBack reads it as *Unavailable*. When no answer comes — your instance is out of reach, the
sign-in has lapsed, the entity is gone — or it takes more than about 3 seconds, the button shows
`mdi:home-assistant` until one does. Without a Home Assistant connection, nothing waits.

All tiles share one design: the same glass, the same shape, single-colour glyphs. An app icon in a
tile is drawn tinted too, whatever the *Icons* setting says; that setting is for the home screen,
the docks and the drawer.

The **accent colour** marks a Home Assistant entity whose state is "active": a gate icon lights up
while the gate is `open`, `on`, `opening`, `playing`, `home`, `unlocked`, `heat` or `cool`, and goes
back to normal otherwise. Only the icon lights up; the caption under it keeps the colour of every
other button. Every icon answers for itself, so a tile with four Home Assistant buttons can have the
gate lit and the lamp not. An icon that is already there when its state arrives takes the accent
with a short fade.

The entity that counts is the one the action calls, unless the action names another in **Icon state
from**. That one replaces it: a door button that runs `lock.open` on `lock.front_door` with *Icon
state from* `binary_sensor.front_door_contact` lights up while the contact reports the door open,
and without an icon of its own shows the contact's door icon; the lock's own state no longer matters
for the icon. A value there that is not one valid entity id leaves the icon in the ordinary colour
and on `mdi:home-assistant`. Note that an entity behind an icon is then read from your instance, in
the same burst as the tile's other values.

A notification that declares a style — info, safe, caution, danger — passes that colour to the icons
of its tile, but a lit entity keeps the accent anyway: what is true right now outranks the mood of
the message.

### Values from a notification

A *Notification from an app* condition can pull up to four values out of the notification's title
and text and put each on the tile, so a parcel tile reads just the pickup code instead of the whole
message. A value is described by what stands before it and what it looks like — no pattern language:

```
extract:  [ { "name": "code", "after": "pickup code", "kind": "number" } ]
template: "Pickup code {notif:code}"
```

In the builder this takes no typing. Under the condition, **Pick from a notification** lists the
app's current notifications, or **Type or paste a sample** takes one by hand, with the title on the
first line. The sample turns into tappable words; tap the value you want — the code, the amount —
and the builder adds the rule that reads it, picking the kind from what the value looks like. A
value that runs on into the next sentence of the same line is offered as *text up to a marker*. The
words the rule looks for come from the same line or the line above, never from the title, so a
sender's name does not end up in the scenario. The result is shown live on the sample and, for a
picked notification, counted over the app's current notifications; every part of the rule stays
editable. A tap on the first word of a value already pulled removes its rule, a tap further inside
adds a new one. The sample lives only in the open form: it is not saved with the scenario and never
logged.

The builder offers eight kinds of value — number, code, amount, time, date, word, line and text up
to a marker. What each of them reads, with an example notification, and how the text a value follows
is matched are described in
[the scenario format](docs/scenario-format.md#values-from-a-notification).

---

## Home Assistant

Cue: React & Act works with your own [Home Assistant](https://www.home-assistant.io/) in two
independent directions, and either one works alone:

- **Home Assistant tells Cue: React & Act that something happened** — the doorbell rang, the washer
  finished — and a tile appears. This is the *Home Assistant — event* condition. It travels through
  the Home Assistant companion app you already have, so it needs no address and no sign-in in
  Cue: React & Act, and it works at home and away alike.
- **Cue: React & Act talks to Home Assistant** — a button switches off a light or opens the gate, a
  tile shows the outside temperature, a scenario waits for the TV to play. For this,
  Cue: React & Act needs your instance's address and a sign-in.

| | Channel | Used for | Needs |
|---|---|---|---|
| **Events → launcher** | the companion app fires an Android broadcast | the *Home Assistant — event* condition | the companion app, plus the pairing secret. **No** URL, **no** token |
| **Launcher → HA** | the launcher calls your instance directly | Home Assistant actions, `{ha:entity.id}` values, the *Home Assistant — state* condition, the states the watch app shows | your Home Assistant address and either a sign-in or a long-lived token |

**The shortest way:** *Launcher settings → Scenarios → ⋮ → Home Assistant* → **Find my Home
Assistant**, pick your instance → **Sign in to Home Assistant** → **Test the connection**. For
events, tap **Upload the blueprint to automations**, create an automation from it in Home Assistant,
and give a scenario the *Home Assistant — event* condition with the same pairing code. The steps
below explain each part. If you only want event tiles, the connection can be skipped: import
[`ha/launcher_event.yaml`](ha/launcher_event.yaml) into Home Assistant yourself, copy the pairing
secret from this screen into it, and go on with
[step 4](#4-create-an-automation-from-the-blueprint).

### 1. Find your instance

Tap **Find my Home Assistant**. Android shows its own picker with every Home Assistant that answers
on the local network; pick yours and the launcher fills in the **address at home** (the instance's
`internal_url`, or its address and port), the **address away from home** when the instance publishes
an `https://` `external_url`, and the instance's identity, so the launcher can tell later whether
you are home. Picking the instance is also what gives the launcher access to it — Android 17 blocks
the local network for apps without access, and a service you picked yourself is enough, with no
permission dialog. When the picker replaces an address you had already filled in, a notice under
the field names the old one until you save or edit it — anything on a network can announce an
instance, so check what the picker put in before you save.

If your instance is not on the same network (a different VLAN, a VPN, no mDNS), close the picker and
type the addresses in. The launcher then needs the **local network** permission for a local address,
and a button right under the fields asks for it.

| Field | What goes in | Notes |
|---|---|---|
| **Address at home** | `http://homeassistant.local:8123` | plain HTTP is allowed for a **local** address (a `.local` name, a private or a Tailscale IP) and only on a network the launcher recognises as yours; a public host must be `https://` here too |
| **Address away from home** | `https://your-account.ui.nabu.casa` | **must** be `https://` — Nabu Casa, a reverse proxy, or a Tailscale address |
| **Home Wi-Fi** | your network names, comma-separated | not needed once an instance is paired through the picker. May also be a BSSID as `BSSID:aa:bb:cc:dd:ee:ff`. Reading the network name needs location permission |

Either address alone is enough. With both, Cue: React & Act uses the home address at home and the
other one elsewhere, and **remembers which one actually worked** on each network, at home and away
apart, so a Tailscale-only or split-DNS setup settles after the first call. When only the away
address worked at home, the home address gets another try ten minutes later: after a moment when it
did not answer, the launcher goes back to it on its own, and a home where it never answers pays for
that with one failed try of up to 2 seconds every ten minutes.

On a Wi-Fi you did not list, the launcher asks whether the paired instance is there, which takes up
to about a second when nothing answers, and trusts the answer for half a minute. Where the instance
does not answer and the away address is filled in, the launcher asks less and less often on that
connection, down to once in five minutes, so an office or café Wi-Fi does not hold up every tap; an
instance that only turns up later on the same Wi-Fi is then noticed within those five minutes, and
until then the away address carries the calls. Listing your home Wi-Fi under **Home Wi-Fi** answers
the question without asking.

"Am I home?" has two answers, and either is enough: the Wi-Fi is one you listed, or the paired
instance answers on the local network right now. Both only decide whether an `http://` home address
may be used, and neither is proof: a network name can be copied by anyone who raises an access
point, and the instance's identity is announced openly on your home network, so someone who has seen
it there could announce it elsewhere. A `BSSID:` entry is harder to fake than a name, but only helps
while no instance is paired, since either answer is enough. An `https://` home address takes the
question off the table — TLS proves who answered, wherever you are.

### 2. Sign in (or paste a token)

The switch under the addresses picks one of two ways in:

- **Sign in** (the default) opens your instance in a browser tab; you log in as usual and the tab
  closes itself when it is done. The launcher keeps a *refresh token*, and the tokens it actually
  sends expire after 30 minutes. You can end the session at any time in **Home Assistant → your
  profile → Security → Refresh tokens**, where it shows as `http://127.0.0.1:…/cue-launcher`.
- **Token** takes a long-lived access token from **your profile → Security → Long-lived access
  tokens**, for when you would rather not sign in or the browser cannot reach your instance.

Either is stored encrypted and never exported, and saving one clears the other. A session you
replace — by signing in again or pasting a token — or remove is ended in Home Assistant too; when
the instance cannot be reached at that moment the launcher says so, and the session stays valid
until you remove it under *Refresh tokens*. A long-lived token is different: you created it and may
use it elsewhere, so replacing or removing it in the launcher only forgets it on the phone. It stays
valid until you delete it under *Long-lived access tokens*.

The address fields are stored only when you confirm them with the **Save** bar that appears once you
edit them; signing in counts as confirming. **Test the connection** reports for each address the
HTTP status, the time it took and how many entities it can see, and it sends a stored sign-in or
token only to addresses you have saved: an address you changed, typed or took from the picker reads
*Not tried — save this address first* until you tap Save, while a token you have just typed in is
tested right away. An `http://` home address is **not** contacted while you are away — the test says
so instead, because the token would otherwise travel in the clear to whatever answers that name on a
foreign network.

### 3. Upload the blueprint (for events)

On the same screen, tap **Upload the blueprint to automations**. The launcher saves the blueprint
straight into Home Assistant with your pairing secret already filled in, and it appears under
**Settings → Automations & scenes → Blueprints**, titled with the phone's name — *Cue: — event into
the launcher (Pixel 10 Pro)* — in Czech when Cue: React & Act runs in Czech, in English otherwise.
Nothing is written on the phone and no storage permission is involved. The source is in the
repository: [`ha/launcher_event.yaml`](ha/launcher_event.yaml) and its Czech twin
[`ha/launcher_event.cs.yaml`](ha/launcher_event.cs.yaml), which differs only in the text.

Each phone gets a file of its own, `blueprints/automation/cue/launcher_event_<code>.yaml` — the only
file the launcher ever writes there — so two people on one instance never overwrite each other's
blueprint. Uploading again replaces it, and Home Assistant reloads the automations built from it.
The code follows the phone, not the secret: a new phone, a factory reset or a differently signed
build gets a second blueprint under the same title, and the automations built from the old one stay
with it. Uploading needs a Home Assistant **administrator** account, Home Assistant **2024.10** or
newer and the companion app on the phone.

Above the button is the **pairing secret**, a 16-character string the launcher generates. An Android
broadcast that another app can send is open to *every* app on the phone, so an event without the
right secret is thrown away; that is what stops another app from putting a tile of its own invention
on your home screen. The blueprint carries the secret as the default of its *Pairing secret* field,
so **after the secret changes, upload the blueprint again** and every automation that left the field
alone picks up the new value; one where you typed a secret of its own has to be edited by hand.

The field is editable, which makes a **reinstall or a new phone** painless: type in the secret your
automations already use and tap *Save the secret*. It needs at least 8 characters of plain ASCII, no
comma, colon or space (the companion app splits on them) and at least one letter (a value of digits
only is read as a number and the whole event is dropped). Case matters. *Generate a new one* makes
the old secret stop working until the blueprint is uploaded again, so only reach for it if the
secret leaked.

### 4. Create an automation from the blueprint

| Blueprint field | What goes in |
|---|---|
| **Trigger** | whatever should raise the event — a doorbell press, an entity state, a finished washer |
| **Conditions** | optional; when the event actually gets sent (only when you are home, for instance) |
| **Phone** | pick the phone from the list — the notify service is derived from it |
| **Pairing secret** | already filled in by the upload — leave it as it is |
| **Pairing code** | any word, e.g. `doorbell` — **no commas, no colons**; case and surrounding spaces do not matter |
| **What the event does** | *Start* (the tile appears) or *End* (the tile disappears now) |
| **Tile icon** | optional MDI glyph name — `doorbell` or `mdi:doorbell`, the prefix is stripped for you |
| **Payload for the template** | name/value pairs: `temperature` → `38`. HA templates work in a value; a name may carry no comma and no colon, and `secret`, `code`, `op`, `icon` and `v` are taken by the event itself — see [the example](#7-example-payload) for how to fill it in |
| **Notify service** | leave empty; only for a phone whose companion service is not `notify.mobile_app_` plus its device name |

### 5. The matching scenario in the launcher

In the builder pick the condition **Home Assistant — event**, type the **same pairing code**, set
how long the tile should stay, and build the tile as usual. Payload fields become
`{ha:temperature}`, `{ha:program}` and so on.

### 6. Example: doorbell

**In Home Assistant**, from the blueprint: trigger = `binary_sensor.doorbell` turns `on`, pairing
code = `doorbell`, tile icon = `doorbell`. Written by hand, the automation is just:

```yaml
alias: "Cue: doorbell"
mode: queued
triggers:
  - trigger: state
    entity_id: binary_sensor.doorbell
    to: "on"
actions:
  - action: notify.mobile_app_pixel_10_pro
    data:
      message: command_broadcast_intent
      data:
        intent_package_name: app.cue.launcher
        intent_action: app.cue.launcher.HA_EVENT
        intent_extras: "secret:ABCD2345EFGH6789,v:1,code:doorbell,icon:doorbell"
```

`secret:` is your own pairing secret from the launcher; without it the event is rejected and shows
up in the event log as *rejected*. `v:1` is the version of the contract the blueprint was written
against.

**In Cue: React & Act**, two scenarios with the same condition, *Home Assistant — event* `doorbell`
for 60 s:

- a medium tile *"Someone is at the door"* with a Home Assistant action `lock.open` on
  `lock.front_gate`, priority 950;
- a small tile *"Open the gate"* with the same action, priority 940 — the one worth a
  [fixed position](#priority-and-position) in the first small slot, so whatever else fires at the
  same moment, the button stays where your thumb expects it.

To make the tiles go away the moment the gate opens, add a second automation from the same blueprint
with the **same code** and **End**.

### 7. Example: payload

In the blueprint's **Payload for the template** field, a small YAML editor in Home Assistant — one
value typed in and one read from a sensor when the event is sent:

```yaml
program: cotton
remaining: "{{ states('sensor.washer_remaining_minutes') }}"
```

Keep the template in quotes, or YAML reads `{{ … }}` as a mapping of its own. On the tile:

```
Tile text:   "Done in {ha:remaining} min"
Second line: "Program {ha:program}"
```

Written by hand, with the sensor at 12, the values are URL-encoded and marked as such, which lets
them contain a colon, a comma or a space:

```yaml
intent_extras: "secret:ABCD2345EFGH6789,v:1,code:washer,icon:washing-machine,program:cotton:urlencoded,remaining:12:urlencoded"
```

Since anyone on the phone can send the broadcast, an event is held to a few limits: a code of at
most 64 characters, at most 32 payload fields with names of up to 64 characters, and values cut at
1024 characters. A value is text, a number, or true/false; anything else is left unread.

### 8. Actions and states

A **Home Assistant action** takes a service, an optional entity, optional JSON data and an optional
entity for the icon's state:

| Field | Example |
|---|---|
| Service | `light.turn_off` |
| Entity | `light.living_room` |
| Data | `{"transition": 2}` |
| Icon state from | `binary_sensor.front_door` |

The entity and the service each have a menu filled from your instance: open it to browse, or type to
narrow it down by id or by name. The services offered are the ones that fit the entity, the way Home
Assistant's own action editor filters them; with no entity, every service is offered. Both fields
stay free text, so with the instance out of reach there is simply no menu and whatever you type is
taken as it is. Service names follow the app's language when Home Assistant has them translated.

**Icon state from** takes no part in the call; it only decides the icon's colour and, on a button
without an icon of its own, which icon it shows — see [Icons and colour](#icons-and-colour).

**Ask for confirmation** makes the tap raise the system prompt first — fingerprint or face, with the
screen lock as the fallback — and the call goes out only once it passes. It is per action, so the
front door can demand a fingerprint while the lamp beside it stays a plain tap. On a phone with
neither biometrics nor a screen lock, the action refuses to run and says why.

**Test it now** fires the call while you are still in the builder, so a typo in an entity id shows
straight away. It is optional: an action you would rather not fire just to check it — unlocking the
front door — can be saved untested. A slow service is reported as *sent* rather than failed, and
with two addresses a call is tried on the second one only when the first connection was never made,
so a gate cannot be opened twice.

To **show a state**, put the entity id in the tile's text:
`Outside {ha:sensor.outside_temperature} °C`. At home the launcher then follows the value live for
as long as it is on screen. Away from home it reads it when the tile appears and re-reads it slowly
while you look, which spares the battery; an action you just sent pulls the next read forward. A
state that comes back `unavailable` or `unknown` counts as unreadable, and the tile gives way to
whatever is behind it.

### 9. A state as a condition

The **Home Assistant — state** condition holds while an entity is in one of the states you pick: a
TV's `media_player` while `playing` or `paused`, a door's `binary_sensor` while `on`, a `person`
while `home`. Under the entity, the builder offers the states that kind of entity reports, the one
it is in right now and any you type, and shows what Home Assistant reports while you edit. Turned
around with **Holds when**, it holds while the entity is in none of them.

The state is read when the home screen appears and then followed like a tile's value; when you come
back, the last known state stands in until the fresh one arrives, so a TV that is still playing
keeps its tile in place. An event the same scenario waits for — a notification, an alarm, a Home
Assistant event — reads just the entities that scenario names, once, and gives up after three
seconds. While Home Assistant cannot answer, the condition is unknown and the tile stays hidden.
Without a connection set up, the builder says so and offers the way to set it up.

### Gotchas

- **Do not put the icon in the payload.** The companion app reads the text after a *second* colon as
  the value's *type*, so `icon:mdi:doorbell` arrives as the value `mdi`. That is what the
  blueprint's separate icon field is for.
- **Hand-written payloads follow the companion app's rules.** A value must contain a colon at all
  (`intent_extras: "doorbell"` throws inside the companion app and the launcher receives nothing),
  and a value that itself contains a colon has to be `name:value:urlencoded` with the value
  URL-encoded, or spell the type out (`time:20:15:String`). The blueprint does this for you.
- **A value of digits only becomes a number.** A long row of digits does not fit the companion app's
  `Int`; it throws and the whole broadcast is dropped. Keep a pairing code out of digits alone for
  the same reason the secret needs a letter. A payload value from the blueprint is safe, it is
  marked as text.
- **After a force-stop, broadcasts do not arrive** until you open the launcher once. That is
  Android's "stopped state", not a bug. When debugging, kill the process with
  `adb shell am kill app.cue.launcher` instead.

### Debugging

At the bottom of the Home Assistant screen, **Pairing codes** lists every code your scenarios use,
how many scenarios wait for it and when it last arrived — a red `!` means never. Below it, a **live
event log** records incoming events, including those with an **unknown code** (a typo on the Home
Assistant side) and those with the wrong secret, logged as **rejected** — if an automation suddenly
went quiet, that is the first row to look for. Rejected rows are capped at six a minute, so a noisy
sender cannot push your real events out of the log.

Without Home Assistant, an event can be sent from a computer — the secret is required here too:

```bash
# start, with a payload for the template (an Int arrives as a number, not as text)
adb shell am broadcast -a app.cue.launcher.HA_EVENT -p app.cue.launcher \
  --es secret ABCD2345EFGH6789 --ei v 1 --es code doorbell --es icon doorbell --ei temperature 38

# end the same tile early
adb shell am broadcast -a app.cue.launcher.HA_EVENT -p app.cue.launcher \
  --es secret ABCD2345EFGH6789 --es code doorbell --es op end
```

A debug build is the package `app.cue.launcher.debug` (see
[Build and install](CONTRIBUTING.md#build-and-install)). The blueprints address the release app
only, so events for a debug build are sent by hand, with `-p app.cue.launcher.debug`.

---

## Mac bridge

The Mac bridge connects the phone with **Cue: Relay & Reply**, a small app in the Mac's menu bar.
The phone's notifications appear on the Mac, where you can answer and close them, text you copy on
one side can be pasted on the other, and the phone can lock the Mac, which can also lock itself once
the phone leaves. The phone and the Mac talk to each other directly — over Bluetooth while they are
close, and over your own Wi-Fi for the content, or Bluetooth alone where they share no network —
with no cloud, no account and no server in between, and everything they exchange is end-to-end
encrypted between your two devices. The Mac app comes from its own repository,
[cue-bridge](https://github.com/jaroslav-sazma/cue-bridge): its README says how to install it and
describes everything on the Mac's side. This section covers what you set up and see on the phone.

The bridge is off until you turn it on, and while it is off no part of it runs on the phone. It
needs a Mac with Bluetooth, and for pairing, the phone and the Mac on the same Wi-Fi network.

Once paired, they no longer have to share a network. Where the two are close enough for Bluetooth
but cannot see each other over Wi-Fi — an office Wi-Fi that keeps its devices apart, a hotel, the
phone on mobile data — everything keeps working over Bluetooth alone, Send to Mac included, just
more slowly: a long text or a notification's details take a moment longer. With the phone on no
Wi-Fi at all it goes to Bluetooth straight away. On a Wi-Fi that cannot reach the Mac, the first
connection waits up to about 15 seconds for the Wi-Fi to fail before it switches; after that the
phone goes straight to Bluetooth for as long as the Mac stays near.

### Pairing

The order matters: a Mac that is not paired yet can be found only while it is waiting for a phone.

1. **On the Mac**, choose **Pair Phone…** in the menu of Cue: Relay & Reply and leave the window
   open, as the Mac app's [README](https://github.com/jaroslav-sazma/cue-bridge#pairing) describes.
2. **On the phone**, *Launcher settings → Scenarios → ⋮ → Mac bridge*: switch on **Connect to a
   Mac**, tap **Find Mac** and pick your Mac in the dialog Android opens.
3. Allow local network access when the screen asks. The phone then looks for the Mac on the Wi-Fi
   and connects to it by itself. If several Macs are waiting to pair at the same moment, it lists
   them by name and you tap yours; if it finds none, it says so — check that **Pair Phone…** is
   still open and the phone is on the same Wi-Fi, and tap **Search again**.
4. The phone shows a six-digit code, for example *482 913*. Type it into the window on the Mac and
   click **Pair**. The moment the Mac accepts it, both sides finish pairing on their own, with
   nothing more to tap: the phone shows the Mac you paired with, and the Mac shows **Paired**. If
   the Mac says the code is wrong, check the digits and type them again.

The code is how the Mac knows it is pairing with your phone: it accepts only the code your phone
shows. So pair on a Wi-Fi you trust, and take **Paired** on the Mac as the confirmation — if the
phone says it is paired while the Mac never got there, unpair on the phone and start again. After
pairing, the phone's Mac bridge settings show the Mac's certificate under **Mac certificate**, and
the Mac shows its own in its pairing window; the two match. If they ever differ, unpair on both
sides and pair again. If the phone says **Your Mac is already pairing with another
device**, something else asked to pair first; cancel on the Mac and start again. An attempt that
fails, or is cancelled on either side, ends the Mac's waiting — choose **Pair Phone…** again. Once
paired, keep the Mac app running. When the Mac later gets another address on the network, the phone
finds it again by its name the next time it cannot reach it, so there is no need to pair again.

The permissions come up just in time, while you pair: **nearby devices**, usually granted right in
the dialog that finds the Mac, and **local network**. Saying no stops only the bridge, and the
screen says what is missing. Without local network access the phone cannot pair, and a paired phone
reaches the Mac over Bluetooth only. Without nearby devices, the bridge works only where the phone
and the Mac share a Wi-Fi, and a notification closed or answered on the Mac, and text copied there,
reach the phone only while you are in the launcher. Showing notifications on the Mac also needs
notification access; the screen offers it while Cue: React & Act does not have it.

**Unpair** removes the pairing from the phone only, so unpair on the Mac as well, as its
[README](https://github.com/jaroslav-sazma/cue-bridge#pairing) describes. Turning the bridge off
unpairs too. To use it again, you pair again.

The phone keeps counters that make each of its messages to the Mac unique, and should it lose them,
it refuses the old pairing rather than risk repeating one: the Mac bridge screen says **Pairing
unusable — pair again** under **Connection**. Tap **Pair again**, choose **Pair Again…** on the Mac
and pair as above. The Mac guards its own pairing the same way and says so in its menu.

### Notifications on the Mac

While the Mac is nearby, a notification that arrives on the phone appears in the Mac's Notification
Center within seconds, under the app's name, even with the phone locked in your pocket. An update
replaces the Mac's copy instead of adding another. Silent notifications, ongoing ones — a timer, a
navigation, a download — media players and those of Cue: React & Act stay on the phone.

The Mac shows a notification the way your phone's lock screen would. One the lock screen does not
show at all stays on the phone. One whose content the lock screen hides — because the phone is set
to hide sensitive content on the lock screen, or you chose that for the app — arrives on the Mac as
the lock screen shows it: the short version the app offers for the lock screen, or just the app's
name over *Content hidden*. You can still answer and close it on the Mac.

**Apps kept off the Mac** on the Mac bridge screen lists your apps. Switch an app on there and its
notifications never reach the Mac: they do not appear there, and the Mac cannot answer or close
them. Switch on your banking app, say, and its one-time codes stay on the phone. The list stays
when you unpair; turning the bridge off clears it.

Close a notification on the phone, or let its app take it down, and it leaves the Mac as well. On
the Mac you can answer one you could answer on the phone, a message say, close it there and on the
phone at once, and click it to open its app or website on the Mac. While the phone is in Do Not
Disturb, the Mac app can deliver them quietly, into Notification Center without a banner or a sound.
The Mac app's [README](https://github.com/jaroslav-sazma/cue-bridge#notifications) describes all of
that, and what the Mac catches up on when the phone comes back into range.

### Clipboard

Text you copy on the Mac is on the phone's clipboard a moment later, while the two are connected and
the Mac is unlocked. **Clipboard from the Mac** on the Mac bridge screen turns this off; it is on
until you change it. While it is off, the Mac stops watching its clipboard and sends nothing at all.
The phone tells the Mac when it connects — at once while you are in the launcher, otherwise the next
time the Mac calls it in — and ignores whatever comes until then. The Mac app can stop sending from
its own side too, and keeps some texts to itself — very long ones, or a password manager's
confidential ones; its [README](https://github.com/jaroslav-sazma/cue-bridge#clipboard) says which.

While the phone is locked, a copy from the Mac waits and lands on the phone's clipboard when you
unlock it, but only while it is still fresh and the phone is still near the Mac. The slider under
the switch sets how fresh: by default a copy made more than 5 minutes ago is dropped, and you can
pick anything from 1 to 60 minutes. Say you copy an address on the Mac and lock the phone: unlock it
within five minutes and the address is ready to paste; unlock it after lunch and the phone's
clipboard is as you left it. A copy still waiting when you take the phone out of the Mac's range is
dropped about a minute later. The same limit applies to a copy that reaches the phone late for any
other reason, the phone coming back into range for example.

A long text, one too big for the quiet Bluetooth connection, comes over a connection of its own,
over Wi-Fi or, where the two share no network, over Bluetooth: the phone fetches it at once when it
is unlocked, otherwise when you unlock it, again only within the limit.

Text you copy on the phone does not go to the Mac by itself; [Send to Mac](#send-to-mac) sends it.

### Send to Mac

This is how text goes from the phone to the Mac: select it and choose **Send to Mac** in the text
selection menu, or share it and pick **Send to Mac** in the share sheet. Some apps, browsers among
them, show only a few entries in their selection menu; the share sheet always has it. The Mac puts
the text on its clipboard and shows *Press ⌘V to paste it.* Send to Mac goes over the Wi-Fi the
phone shares with the Mac or, where they share none, over Bluetooth while the Mac is nearby. It
works whether **Clipboard from the Mac** is on or off, and is offered only while a Mac is paired.

### Locking the Mac

**Lock the Mac** is a [system action](#system-actions) for a tile, offered once a Mac is paired. A
button that only locks the Mac follows it: a laptop while the Mac is nearby and unlocked, a lock
once its screen is locked, and a crossed-out laptop while it is away or has not told the phone about
its screen yet. Only the laptop can be tapped; the other two are greyed out, as there is nothing to
lock. A tile of text only is that button as a whole and greys out the same way. A button that does
more — locks the Mac and turns Do Not Disturb off, say — shows none of this: it can always be
tapped and runs all its actions, and on a Mac that is already locked the lock changes nothing. A tap
goes over Bluetooth or over the Wi-Fi the two share, and the button turns to the lock as soon as the
Mac has locked. If the Mac cannot be reached, the phone says why. The phone can only lock the Mac,
never unlock it: you unlock it on the Mac as usual. Picked for the right-to-left swipe in
*Gestures*, it locks the Mac with one swipe on the home screen as you get up from the desk.

The Mac can also lock itself a while after you walk away with the phone, with **Lock When Phone
Leaves** in the Mac app, which its
[README](https://github.com/jaroslav-sazma/cue-bridge#screen-lock) describes. By the time it does,
the phone is out of range, so the phone sees the Mac as away rather than locked until you are back.
Where macOS does not let Cue: Relay & Reply lock the screen, **Lock the Mac** on the phone changes
nothing.

### The Mac in scenarios

With a Mac paired, the condition **Mac nearby** lets a scenario follow whether the Mac is close: a
tile for your desk, or *Mac not nearby* for when you walk away from it. **Mac locked** follows
whether the Mac's screen is locked, which the Mac tells the phone while it is nearby; while the Mac
is away the phone cannot tell, so neither *Mac locked* nor *Mac not locked* holds. Give a tile with
**Lock the Mac** the condition *Mac not locked*, and it is there only while the Mac sits unlocked
beside you, without adding **Mac nearby**. The [table of conditions](#holds-while-the-state-lasts)
and the notes under it say how they behave.

### Battery

Whether the Mac is in range is watched by Android itself, through its companion-device mechanism, so
Cue: React & Act never scans for it, and while the Mac is away nothing of the bridge runs beyond
waiting for the phone's Bluetooth to be switched off or on. While it is near, the phone keeps a
quiet Bluetooth connection and wakes only for a notification or a message from the Mac, without wake
locks, so expect no noticeable battery cost; the notification listener stays connected during that
time, which Android's battery screen counts as [background time](#battery-and-background). The
connection runs at Bluetooth's slowest pace and speeds up only while it carries a long text or a
notification's details, and while the Mac's display is asleep the Mac does not call the phone in for
new notifications.

---

## Vault

The vault keeps the files you would least like to lose or to see leaked — certificates, scans of
documents, recovery codes — in one encrypted file. The Mac app Cue: Vault & View (for Google Drive),
Cue Vault for short, creates it on your Mac and is where you change what is in it; Google Drive
keeps the file and brings it to your phone. Cue: React & Act opens that file **read-only**: once you
unlock it, its files appear as **Vault** in the phone's file manager (*Files*) and in the file
picker of every app, so you can open a scanned document or attach a certificate from there. Files by
Google lists it under **Other storage** as **Cue: React & Act**, and a tap there opens it in *Files*
as well. Nothing it decrypts is ever written to the phone's storage: while the vault is unlocked,
the launcher keeps a copy of the still encrypted file in its own private storage, decrypts only the
part of a file an app is reading, and deletes the copy when the vault locks.

The Mac's side — creating the vault, adding and removing files, the master password and going back
to an earlier version — is described in the
[README](https://github.com/jaroslav-sazma/cue-vault#readme) of Cue Vault's own repository, which
also says how to [install](https://github.com/jaroslav-sazma/cue-vault#installing) it. Until you set
a vault up on the phone, nothing of it runs there: there is only its settings screen, *Launcher
settings → Scenarios → ⋮ → Vault*, its three actions in the action sheet and the condition *Vault
unlocked*.

### Setting up the vault

You need the vault file on your Google Drive, made on the Mac as Cue Vault's README describes under
[Setting up](https://github.com/jaroslav-sazma/cue-vault#setting-up), and its master password. The
launcher reads the file through Android's file picker, so it also opens a vault file that another
app offers there — one in the phone's own storage, say, or in another cloud app — but it is built
and tested for Google Drive, which the steps below assume.

1. Install the **Google Drive** app on the phone and sign in with the account that holds the file.
   Cue: React & Act never talks to Google itself: it reads the file through Android's file picker,
   from the Google Drive app. To unlock the vault without a connection, make the file available
   offline in the Google Drive app.
2. Open *Launcher settings → Scenarios → ⋮ → Vault*, tap **Choose vault file** and pick the file —
   `vault.cuevault` unless you named it otherwise — under Google Drive in the picker.
3. **Vault password** asks for the master password. Type it — the button beside the field shows what
   you typed — and tap **Unlock**. A mistake only says *Wrong password. Try again.*
4. Android then asks for your fingerprint, face or screen lock to **Remember the vault on this
   phone**, and the vault opens.

From then on your fingerprint, face or screen lock — PIN, pattern or password — unlocks the vault,
and the master password is not asked for again. The phone keeps the vault's key in Android's
Keystore, and only that check lets it out, once for each unlock. A phone without a screen lock
cannot keep the key, so it asks for the master password at every unlock. The master password comes
back by itself whenever the phone can no longer use its key: after you remove the screen lock (even
if you set up a new one later), after the password was changed on the Mac (type the new one), or
when you choose a file that holds another vault. The screen says which it is. Changing the screen
lock or adding a fingerprint keeps the key. Uninstalling Cue: React & Act removes the vault from the
phone with the rest of the launcher's data — the chosen file, the key and the settings, none of
which is backed up — so after a reinstall you set it up again as above, with the file and the master
password.

### Unlocking and locking

The **Vault** screen shows the file's name and whether the vault is locked or unlocked, and until
when, and under **Last saved on the Mac** when the Mac last wrote the file — known once the phone
has unlocked it. **Unlock** asks for your fingerprint, face or screen lock, then copies the file
into the launcher's private storage and checks all of it before anything opens; a large vault, or a
file the Google Drive app has not downloaded yet, takes longer. **Lock** locks it at once, and while
it is unlocked **Show files** opens it in the file manager. On a phone without an app that can show
it, the screen says *No app on this phone can show the vault's files* instead.

However the vault locks — with **Lock**, a tap on the home screen or its automatic lock — Android
switches it off, and an app that still has one of its files open, a PDF viewer showing a contract
from it, say, may be closed by Android at that moment. Anything unsaved in that app is lost with it.
The vault itself loses nothing, since the phone cannot change its files anyway, but finish what you
are doing in such an app before the vault locks.

From the home screen, three [system actions](#system-actions) do the same with a tap: *Unlock / lock
the vault*, *Unlock the vault* and *Lock the vault*. *Unlock / lock the vault* is the one to put on
a single button: a tap unlocks the vault as *Unlock the vault* does, and the next tap locks it. A
tap on *Unlock the vault* unlocks it, and on a vault that is already unlocked opens it in the file
manager. A button that does nothing but one of the three shows the vault's state — a folder with a
closed lock while it is locked, with an open one in the accent colour while it is unlocked — and can
always be tapped. Whatever a tap cannot finish on the home screen — no vault set up yet, the master
password needed, the file to be chosen again, a file that cannot be opened — opens the Vault screen
instead, which asks for the password or says what is wrong and offers what fixes it. Say you keep
scans of your documents in the vault: a small tile *Documents* with *Unlock / lock the vault*, shown
while you are away from home, brings them up in Files with one tap and a fingerprint, and locks them
again with the next tap.

The condition [*Vault unlocked*](#holds-while-the-state-lasts) lets a scenario follow the vault: a
tile with *Lock the vault*, say, shown only while the vault is unlocked, or one turned around as
*Vault locked*. While the home screen or the launcher's settings are on screen, it switches the
moment the vault locks, by a tap or by its automatic lock.

**Open in the file manager after unlocking**, on until you turn it off, decides whether the file
manager opens by itself after an unlock. Turn it off if you mostly reach the files from another
app's picker — when you attach a document to an email, say.

### Automatic lock

The vault locks by itself a set time after you unlocked it: 15 minutes, unless you set anything from
1 to 60 minutes with the slider under **Automatic lock**. The time counts from the unlock, not from
the last file you opened, and a new setting applies to a vault that is already unlocked too. While
the home screen or the launcher's settings are on screen, the vault locks right when the time is up,
and its buttons and the scenarios that follow it change at that moment. Nothing runs in the
background to watch the clock, though: away from the launcher the vault locks at the first moment it
is used once the time is up — when you come back to the home screen, or when an app opens, lists or
reads a file in it, a file it opened before the time ran out included. Until then a vault past its
time stays unlocked, but no app can get anything from it without locking it. Restarting the phone or
the launcher locks it as well, since the key of an unlocked vault is kept only in memory.

For example, with 15 minutes set, you unlock the vault at 9:00 and open a contract from it in a PDF
viewer. At 9:10 you pick a second file from the vault in the viewer, which still works. At 9:20 the
viewer reads more of the contract as you scroll on, or you try a third file: the vault locks at that
moment, and the viewer gets nothing more from it. Since the viewer still has the contract open,
Android may close it right then, and anything unsaved in it — a note you added, say — is lost; if
it stays open, only what it had already loaded stays on its screen.

### Another file, or forgetting the vault

**Choose another file** switches to another vault file, or to the same vault after its file moved;
the same vault opens without the master password, another one asks for its own. If Android has taken
the phone's access to the file away — after the Google Drive app was reinstalled, say — the screen
says *Cue: can no longer read the vault file* and offers **Choose the file again**. A file that
cannot be read or opened at all says why, with **Try again** and **Choose another file**.

**Forget vault** asks *Forget the vault?* and then forgets the chosen file, the vault's key and its
settings on this phone. The file itself stays on your Google Drive, and choosing it again sets the
vault up anew with the master password and the default settings.

### Recovering the vault

The vault is created, filled and given a new master password on the Mac, in Cue Vault, as its README
describes under [Setting up](https://github.com/jaroslav-sazma/cue-vault#setting-up) and
[Changing the password](https://github.com/jaroslav-sazma/cue-vault#changing-the-password); the
phone asks for the new password at its next unlock. Cue Vault keeps no copies of its own: an earlier
version of the file comes back from Google Drive's version history, as its README describes under
[Earlier versions](https://github.com/jaroslav-sazma/cue-vault#earlier-versions). A lost or reset
phone loses nothing: set it up again with the file and the master password. Should every device with
the apps be gone, the file and the master password are still enough to open the vault on any
computer; Cue Vault's README walks you through that
[recovery](https://github.com/jaroslav-sazma/cue-vault#recovering-the-vault-without-the-apps), step
by step. The master password is the one thing nobody can replace.

### What the vault protects against

- **Someone in your Google account** sees one file they cannot read, as Cue Vault's README
  [explains](https://github.com/jaroslav-sazma/cue-vault#what-it-protects-against).
- **Someone holding your unlocked phone** cannot open a locked vault without your fingerprint, face
  or screen lock.
- **The apps on your phone** cannot change or delete anything in the vault, and reach a file in it
  only when you pick it for them, and only until the vault locks: a file an app remembers from an
  earlier unlock, in its recent files say, opens nothing, and you pick it again. Nothing decrypted
  is ever written to the phone's storage.

What it does not protect against:

- **Anyone who knows your phone's PIN, pattern or password** can unlock the vault on it, just as
  they can unlock the phone.
- **An app you open a file in may keep its own copy** — a preview in its cache, a recent-files
  entry, an attachment in a draft. That the vault is read-only does not stop it.
- **The file manager may remember the names of folders and files it showed**, such as the last
  folder you opened, even after the vault locks — only the names: it cannot open them again.
- **Malware that has taken over the phone** can read the vault while it is unlocked.
- **An old copy.** The phone shows the version of the file the Google Drive app last downloaded. If
  the phone was offline, or Google Drive has not caught up yet, it may be older than the Mac's;
  compare **Last saved on the Mac** with when you last changed the vault there.

Neither the phone nor Cue Vault on the Mac sets the vault a size limit, and a large vault takes
hardly more of the phone's memory than a small one: only the parts apps read are decrypted, a little
at a time, and beyond that the phone keeps just the list of its files. That list is what limits a
vault on the phone to 100 000 files and folders; one with more says *The vault holds more files and
folders than this phone can open*. While it is unlocked, though, the launcher keeps the encrypted
file in its private storage, so the phone needs as much free space as the file is large, and the
copy is deleted when the vault locks. When the file's size is known up front, Android sets that room
aside before the copy starts, and to make it may clear other apps' caches — files they download or
build again when they need them. Without that much room, the vault says *There is not enough free
storage space on the phone to open the vault*.

---

## Cue: Feed & Follow

Cue: Feed & Follow — the reader, for short — is the feed reader that comes with Cue: React & Act, an
app of its own inside the launcher. Its first tab, **Articles**, gathers the articles of every RSS
or Atom feed you add into one list — each with its title, summary, picture and source — and a tap
opens the article in your browser. Beside it, **website tabs** each hold one website you add, shown
whole and without an address bar: a results page that has no feed, say. The reader fetches only
while you have it open, and nothing of it runs in the background. It guesses nothing either: it
reads the feeds you give it or the ones a website lists itself, and suggests none.

### Switching the reader on

The reader is off until you turn on **Cue: Feed & Follow** in *Launcher settings → Appearance &
features*, under *Feed reader*. It then shows up as an app with an icon of its own — in the drawer
and its search, where it can be hidden like any app, and in any other launcher — and goes wherever
an app goes: the home screen, either dock, a folder. The system action
[*Open Cue: Feed & Follow*](#system-actions), on the right-to-left swipe or a tile's button, opens
it too. It comes back the way you left it, an open article included, and so does its card in the
recent apps.

A fresh start opens on Articles. The tab bar along the bottom holds **Articles**, then the website
tabs, and **+** to add one. The open tab shows its name beside its icon, the others only their
icons. Tap a tab to switch to it; a tap on Articles while it is open scrolls back to the top.
Sideways swipes belong to the cards and the websites, not to the tab bar.

### Sources

A source is one feed. Add the first one from the empty Articles list, *No sources yet*, and later
ones from **⋮ → Sources** with **Add a source**. Type the address, or tap **Paste**, and then
**Continue**:

- **A feed's address** — RSS 2.0, Atom or RSS 1.0 — shows the feed's name and its three newest
  titles under *Latest articles*, and **Add** adds it.
- **A website's address** works when the site lists its feeds in its pages, as most news sites do. A
  single feed is shown right away; several come as a list to pick from — *This site lists 4 feeds.
  Pick one.*
- **A website that lists none** says *This site lists no feed.*, and offers **Add as a tab**, which
  shows the website itself in a [tab](#website-tabs), or **Try another address**.

Nothing else is tried: the reader never guesses at addresses such as `/feed` or `/rss`. An address
typed without `https://` gets it, and `http://` becomes `https://`; a feed that answers only over
plain `http` cannot be added, and neither can an address with a user name or password in it or one
on your home network — a router, a NAS or `localhost`. A new source brings its 20 newest articles;
whatever else its feed lists at that moment counts as already seen and never shows. The reader holds
up to 500 sources.

**Sources** lists them in the order you added them, each with its icon, name and address and how its
last loading went: *Not loaded yet*, *Loaded 5 min ago*, or a problem in red — *The server could not
be reached.*, *The server answered 404.* and the like. *Loaded in part* is a feed that broke off or
is broken inside: the articles before the fault are there. A source that says *The feed is gone: the
server answered 410. A pull tries it again.* is skipped when the reader opens, and only pulling the
list down tries it again. A server that asks for a pause — *The server asked to wait until 14:05.* —
is left alone until then, a day at most. Tap a source for **Rename**, which gives it a name of your
own that the feed no longer overwrites (an empty name brings back the feed's), or **Remove**, which
asks first and takes the source's articles along, except those another source lists too.

Every source and tab shows its website's icon, fetched the first time it is on the screen and
renewed every week; until then, and for a website without one, it shows the first letter of the
website's address.

### Reading

At the top of Articles the bar says how many articles of the source you picked are unread — *118
unread*, or *Nothing unread* — and its large title shrinks into a slim bar as you scroll. Under it
runs a row of **source chips**: **All** first, then your sources in the order of Sources, each with
its icon and its number of unread articles (*999+* past that). The chip you tap also shows the
source's name, and the list narrows to that source; **All** brings every source back, and its number
counts each article once, even one that two of your sources list. A source with nothing unread shows
only its icon. Past twelve sources the row ends with **More**, which opens *Choose a source*, every
source with its number; one picked there shows up right after **All**. The row scrolls sideways when
it does not fit, and a screen reader hears each chip as one choice among several, with the source's
name and number, also while the chip shows only its icon. With the phone on its side the bar stays
slim, with the chips in it, so more of the list fits.

The list comes in **days**, by the day each article came out; an article whose feed gives no date
belongs to the day the reader first saw it. Each day starts with a header — *Today*, *Yesterday* or
the weekday, with the date — which stays at the top while you scroll through that day, and which a
screen reader treats as a heading. While the day still holds something unread, the header's ✓✓ icon
**marks the day read**: every unread article of that day and of the source you picked, also those
further down, and *Day marked as read* with **Undo** brings back the whole batch.

While the phone is upright, a day can have one **big card**: the first of its articles, in the
list's order, whose picture is at least 560 pixels wide — of the source you picked, if you picked
one — with the picture across the whole card above the title; it keeps its place in the list. The
day's other articles, and every article with the phone on its side, are rows: the title in up to
three lines, the summary in up to two, then the source's icon and name and the time the article came
out, as your phone shows the time, with the picture, if any, at the side. Most feeds do not say how
large their pictures are, so the reader measures each picture the first time it shows it: an article
can become a big card at a later loading, but a card never changes size while you look at it.

A summary that every article of a feed repeats — just *Comments*, say — is left out, and so is one
that only repeats the title.

- **Tap** a card to open the article in a Custom Tab of your default browser — the browser's page,
  inside the reader, in the reader's colours — and back or ✕ returns to the same place in the list.
  The article now counts as read. A browser without Custom Tabs opens it as a page of its own; a
  card whose article has no web address has no tap at all.
- **Swipe** a card either way to mark it read or unread without opening it, and **Undo** in the
  message that follows takes it back. Under the card is only an icon; when it grows and the phone
  gives a short buzz, letting go switches the card.
- **Long-press** a card for **Share**, **Copy link**, **Open in browser** and **Mark as read** or
  **Mark as unread**. The card stays lifted and the menu opens below or above it, never over it.
  With a screen reader, each card offers the same as actions of its own.
- **Mark all as read**, at the end of the list and in **⋮**, marks every unread article the list
  holds — of every source, or of the one you picked — not only those on the screen, and **Undo**
  brings back exactly that batch.

A read article stays where it was, only quieter — a dimmer card, its title no longer bold, its
picture and icon faded and a ✓ by its time — so the list never reshuffles under your finger, and a
big card stays big. The next loading moves it to **Read today**: the clock icon at the top (*Read
today* to a screen reader) opens *Read*, which holds what you read today, by days too but without
big cards or ✓✓, and empties at midnight, as its *Gone at midnight* says. There you can open an
article again, or swipe it back to unread; the arrow or back returns to the unread list, at its top.
Once an article has left Read, it never comes back as new while its feed still lists it. An article
that two of your sources list under the same address shows once, under the source you added first,
while an item a feed repeats every day under the same address and title — a daily briefing, say —
shows anew each day.

**⋮** holds the sort — *Show newest first* or *Show oldest first*; oldest first is the default, so
today comes last — then **Mark all as read** and **Sources**, and **Clear website data** once you
have a website tab. The reader remembers the source you picked, the view and the sort.

**Loading** happens when you open the reader after at least a minute away and when you pull the list
down — never in the background and never on a timer. Coming back from anything the reader opened
over itself — an article, *Open in browser*, *Share*, a link a website tab handed to another app, or
picking a file — loads nothing within half an hour. Feeds asked in the last five minutes are not
asked again when you open the reader; a pull asks every feed except those asked within the last half
minute. Each loading first moves the read articles to Read and then adds the new ones as the feeds
answer. The list keeps your place, also when you leave the reader and come back, until a loading
brings new articles into it or you pick another source, view or sort: then it starts at its very
top. With newest first the new articles are right there, and while you stay at the top, those the
loading still brings show up there too; with oldest first they come at the end. Whenever new
articles you have not seen yet are out of sight — at the end, or below the screen when more came
than fit on it — a pill at the bottom such as *↓ 12 new* counts them and takes you to the first of
them; it moves up while a message shows. When they come while you are scrolling, swiping an article
or holding its menu open, the list goes to the top once you let go. A feed that fails leaves the
others alone: one short message says how many did, *2 sources failed to load*, and Sources says why.
Without a connection nothing is loaded or moved, and the reader says *No connection. The list stays
as it is.* When everything is read, the list says *Everything is read* and *Pull down to load new
articles.*

Each source keeps at most 200 unread articles: when a loading brings more, the oldest beyond that go
without passing through Read, and they do not come back.

### Website tabs

**+** in the tab bar asks for a website's address — type it or tap **Paste**, then **Add** — with
the same rule as a source's: `https://` is added, and `http://` becomes `https://`. The tab opens at
once, named by the website's domain, with the website's icon. An address that another tab already
has opens that tab instead. The reader holds up to 50 tabs; when they do not fit, the bar scrolls.

A website tab shows the website and nothing else: no address bar and no buttons, only a thin line of
progress while a page loads, and the page ends above the tab bar. Links open inside the tab, also to
other websites, and so does one meant for a new window; a link into another app — a phone number, a
map — opens that app, and only when you tap it. Back goes back through the website's pages, and on
the first one leaves the reader. Turning the phone keeps the page as it is; leaving the reader and
coming back loads the page you were on again, with its history, as far as the phone can keep it (see
[Known limits](#known-limits)). Switching to another tab and back loads the website from the tab's
address again, and so does a tap on the open tab. The keyboard makes the page shorter rather than
cover the field you type in, and full-screen video works.

Long-press a tab for a header with its name and address, then **Reload**, **Open in browser**,
**Edit tab**, **Move left**, **Move right** and **Remove**. The bar shows a tab's own name when you
gave it one, or else the website's domain without `www.` — `example.com` for `www.example.com` — and
a screen reader hears that name first and then the page's title. **Edit tab** has two fields:
**Name**, where an empty field shows the domain again, and **Address**. A new name alone changes
nothing on the page; a new address loads the new website and keeps the name.

When a page does not load, the reader shows a screen of its own with **Try again**: *No connection*,
*The page did not load*, or *The page stopped working* when the website's page crashed. A link to a
plain `http` address is first tried over `https`. When that comes back to `http`, or a page would
send a request over plain `http` — a form that sends what you typed to an insecure address, say — it
is stopped before anything leaves the phone, and *This page is not secure* offers **Back**. A
website never gets the camera, the microphone or your location, and cannot ask you to upload a file.
The reader downloads nothing either: a download says *The reader does not download files. The
browser can.*, with **Open in browser**.

**Website data.** Logins, cookie consents and whatever else a website keeps stay on the phone, so
you stay signed in, and are the reader's own, apart from those of your browser. **⋮ → Clear website
data** on Articles deletes all of it for every tab, after asking; the tabs themselves stay.
**Remove** deletes the data of its tab's website too — of the whole website, so for
`www.example.com` everything of `example.com` — unless another tab is on the same website, and the
question before it says which it will be. **Edit tab** does the same to the old website when the new
address is on another one. A phone whose WebView cannot delete a single website's data keeps it
until *Clear website data*, and the question says so.

### Importing and exporting OPML

OPML is the file other feed readers export their list of feeds as. **⋮** on Sources has **Import
OPML** and **Export OPML**, and the empty Articles list offers the import too.

- **Import** adds sources and never removes any. It takes every feed in the file, however deep in
  folders, and first shows how many it adds, how many you have already and how many cannot be used —
  only `https` addresses are read, with `http` turned into `https` as when you add one — and then
  **Import**. A source keeps the file's name for it until its feed sends one of its own. The new
  sources load at once, each with its 20 newest articles.
- **Export** writes all your sources into one OPML 2.0 file, `feed-and-follow-sources.opml`, under
  the names the reader shows, for any other feed reader to import.

Website tabs are not part of OPML; they travel in the launcher's [backup](#the-backups-tab).

### Switching the reader off

Turning **Cue: Feed & Follow** off in the settings closes the reader, an open article with it, and
deletes its cache: the articles' pictures and the websites' stored copies of their pages. Its
sources, tabs and articles, what you read and the websites' logins all stay, and are back when you
turn it on again; so are its icons, which leave the home screen and the docks meanwhile and return
to their places. While the reader is off, a tile or a swipe with *Open Cue: Feed & Follow* only says
*Cue: Feed & Follow is off. Turn it on in Launcher settings.*

### Known limits

- **Nothing loads in the background.** A feed lists only its latest few dozen articles, so when you
  leave the reader closed for days, the older articles of a busy website may be gone from its feed
  before the reader sees them. The 20 articles a new source brings and the 200 unread a source keeps
  are limits of the same kind.
- **Google sign-in does not work in a website tab.** Google refuses it inside an app's embedded
  browser, so a website that signs you in with Google can only be used signed out there.
- **OPML has no folders here.** The reader has none, so an import flattens them and an export writes
  none.
- **Website tabs and `http`.** A website tab is added without asking the website anything, so an
  `http`-only website gets its tab too, which then shows *The page did not load* or *This page is
  not secure*. A tab may point at a website on your home network, but it loads only when you have
  already allowed the **Local network** permission for Home Assistant, the Mac bridge or a TV — the
  reader never asks for it — and the reader fetches no icon or name from it.
- **A website tab loads again after a while away.** Once a website tab has been open, the reader
  closes completely a few seconds after you leave it, and so it does after the screen has been off a
  while. Coming back then loads the tab again: the page you were on, with its history, where the
  phone's WebView can keep it and the history is not too long, otherwise the tab's own address.
- **Some pictures stay empty.** The reader does not download a picture larger than 4 MB, so a feed
  that hands out full-size photos can show an article without its picture, and without a big card.
- **Big cards depend on the pictures.** A feed whose pictures are narrower than 560 pixels — small
  thumbnails, say — never gets a big card, and one that does not state their size gets big cards
  only from the loading after the reader first showed them.

---

## Example scenarios

From one condition to small chains. [`fixtures/scenarios/`](fixtures/scenarios/) holds about thirty
ready-made files in the same spirit, at least one for every condition and tile layout; import them
through *Launcher settings → Scenarios → ⋮ → Import* and fill in what belongs to your phone.

### 1. Music with headphones

**Headphones or speaker** → the large tile shows the **launcher media** widget. Plug the headphones
in and the player is at hand; take them out and the clock is back. One state, one widget, nothing
else to set.

### 2. In the car

**Bluetooth connected** = your car → a medium tile, *Text + 2 icons*: *"Navigate"* over *Home*
(`google.navigation:q=Home`) and *Work* (`google.navigation:q=Work`). A second scenario with the
same condition puts your music app's widget in the large tile. Both live exactly as long as the
drive.

### 3. Evening at home

**Time window** 18:00–23:00 **all at once** with **Wi-Fi** *Home* → a medium tile with **4 icons**,
each a Home Assistant action: lights off, heating, a "good night" scene, the gate. For a richer
dashboard, swap the template for the Home Assistant app's own widget in the large tile — same
conditions, different content.

### 4. A meeting, then the sound back on

**Calendar event** → a small tile *Silence* that runs *Turn Do Not Disturb on*. **Ringer mode**
*Do Not Disturb* → a small tile *Sound on* that runs *Turn the sound on*, which ends any
Do Not Disturb, the one you switched on yourself too — *Turn Do Not Disturb off* would end only the
launcher's own. Both are fixed to the first small slot, so they become
[one toggle that never moves](#priority-and-position). Set **Start earlier by** to 15 minutes and
*Silence* is there a quarter of an hour before the meeting begins. Ready in
[`fixtures/scenarios/dnd-pair.json`](fixtures/scenarios/dnd-pair.json).

### 5. Parcel pickup code

**Notification from an app** = the carrier's app, *contains* `pickup`, the code tapped in a sample
notification (a `number` after `code`), shown for a day → a medium *Text only* tile **"Pickup code
{notif:code}"** that opens the carrier's app. When you dismiss the notification after the pickup,
the tile goes with it.

### 6. The TV is on

**Home Assistant — state** = the TV's `media_player` in `playing` or `paused` → a medium tile,
*Text + 2 icons*: *"Living room TV"* over a play/pause Home Assistant action and the *TV remote*.
With Home Assistant's Google Cast integration, a Google TV shows up as such a `media_player`. Ready
in [`fixtures/scenarios/ha-state-tv.json`](fixtures/scenarios/ha-state-tv.json).

### 7. Where did I park

Two small scenarios fixed to the same slot, ready in
[`fixtures/scenarios/parking-place.json`](fixtures/scenarios/parking-place.json):

- *Save parking*: **any of them** — **Notification ended** from Google Maps (ongoing, shown for at
  least two minutes) or **Bluetooth disconnected** from any device — for 30 minutes → an icon *Save
  the spot* that runs *Remember the place*. Priority 900.
- *Where I parked*: **A place is remembered**, for three days → an icon *Show on map* that runs
  *Show the remembered place*. Priority 800.

Ending a navigation or leaving the car's Bluetooth puts *Save parking* on screen. A tap remembers
the place, the tile gives way, and *Where I parked* holds the slot until the three days are up or
you close it. Tap while you are still by the car and wait for the tile to switch before you lock the
phone. No pairing is needed, so it works in a rental car abroad too, as long as Google Maps
navigated you there.

After the tap, a bar above the dock says *Finding where you are…* and, as soon as the phone has a
first idea, how close it is: *±12 m* means you are most likely within 12 metres of the point it has.
It looks for up to 30 seconds, keeps the screen on meanwhile and stops as soon as it is within 10
metres, which under open sky takes a few seconds. **Save now** appears once the place is within 50
metres, for when you would rather not wait, and **Cancel** gives up the search, while anything else
the tile does still runs. When the time runs out, a place within 50 metres is saved and the bar says
how precise it is — *Place saved, accurate to about 40 m*; a rougher one is not saved at all, and
the phone asks you to step outside and tap again. If the location is switched off during the search,
the phone says so rather than that it found nothing. The tile can show the accuracy too, as
`{place:accuracy}`.

In a car park, tap at its entrance, out in the open, rather than by the car: under a roof the
satellites barely reach the phone, and what it finds there can be a street away. The entrance is
also the point you need to find your way back in.

On a watch, choose **Both** for the two scenarios. *Save parking* then reads where the watch is —
the phone can stay in your pocket — the widget switches to *Where I parked* as soon as the phone has
saved the place, and *Show on map* in the watch app opens walking directions in Google Maps on the
watch. The watch already holds the place, so the icon is there even in a garage without signal, but
Maps may need a data connection to plan the walking route. Without Maps on the watch it opens on the
phone instead.

### 8. Doorbell, gate, and a small state machine

The [doorbell example](#6-example-doorbell): a **Home Assistant — event** for the ring, 60 s. Add a
scenario on a *second* pairing code, `gate_opening`, that shows a small **"Close the gate"** button,
ended by a third automation once the gate has finished moving. Chained like this, scenarios work as
a small state machine without any code on the phone. The [washer example](#7-example-payload) adds
the remaining minutes from the event's payload.

**More ideas:** charging at night → a button for the alarms · the alarm rings → a weather widget and
the launcher calendar for an hour · a notification from your banking app → the amount and the shop,
pulled out of its text.

---

## Creating scenarios in an AI chat

Instead of the builder, a scenario can be talked through with the AI chat app you already use and
pasted back. It is experimental and off by default: switch on **Create scenarios in an AI chat** in
*Appearance & features*. **New scenario** then offers two ways in — **Step by step** (the builder)
and **Create in an AI chat** — and the *Backups* tab shows **Paste scenario JSON** under **Import
from a file**. Cue: React & Act has no model and no AI service of its own: it writes a description
for the chat, hands it to an app on your phone, and checks what comes back like an imported file.

1. **Choose what goes along.** **Create in an AI chat** sends nothing yet. It explains how it works
   and lets you tick what the description includes: **Bluetooth devices** (names and addresses of
   paired devices; offered only while Cue: React & Act has the Bluetooth permission), **Home
   Assistant entities and services** (only once it is set up), and **App shortcuts** — which may
   carry contacts' names, since shortcuts to contacts and conversations are among them. Your apps
   with their screens and links, and the widgets they offer, always go along: no scenario can be
   written without them. What you untick is not read at all, and the chat is told you chose not to
   share it, so it leaves a placeholder rather than guessing. **Show prompt preview** shows exactly
   what the chat would get and sends nothing.
2. **Talk it through.** **Open the AI chat** sends a file, `cue-scenario-context.md`, to your
   default assistant app — or to Gemini, when the assistant is the Google app or takes no files. The
   file explains the scenario format and lists what you shared about the phone. The chat asks about
   anything that decides what the tile shows or when — the trigger, how long it stays, which app,
   device or entity — in one message, each question with a suggested answer, then answers with the
   scenario. It writes the tile's texts in your language. If no chat app takes the file, **Save the
   description (.md)** and **Copy the message for the chat** let you use any AI chat.
3. **Paste the answer back.** After a send, the *Scenarios* tab shows a card, *Scenario from an AI
   chat*, with **Paste the answer**; it stays until you close it or use it. Paste the whole reply —
   the JSON is found in it. **Check** runs it through the same checks as an imported file and holds
   it to this phone: the apps, devices, entities, services, shortcuts and widgets it names must
   exist here. A scenario that does not pass gets a list of problems and **Copy fix for the chat**,
   a short report to paste into the same chat.
4. **Check it in the wizard.** A scenario that passes shows a summary with what a tap runs and what
   is left to do — connect Home Assistant, upload the blueprint for an event, set up the Mac bridge
   for *Mac nearby*, bind a widget, fill in a placeholder. **Check it in the wizard** opens it on
   the builder's summary, and nothing is saved until you save it there. A scenario with a
   placeholder or an unbound widget is saved switched off.

One answer holds exactly one scenario; for several tiles, finish one and ask for the next. A TV
scene in the answer is left out, as an import leaves it, and the check says so; an answer that is
only a scene does not pass. The switch, your choice of what to share and the card stay on the phone
and are never part of a backup.

---

# On a TV

Cue: React & Act also comes as a launcher for Google TV and Android TV, for TVs with Android TV 14
or newer, in English and Czech. It is a separate app from the same repository, with the same look:
its banner on the TV carries the Cue: mark, and the label under it reads **Cue: React & Act**.
Besides that look it shares only the scenario format with the phone, in which a TV reads
[scenes](#scenes); no phone scenario runs on it, and it has no Home Assistant, no Mac bridge and no
vault. It is built for the remote: once it is the TV's home, Home and OK take you back to what you
were watching, and nothing on the screen moves unless you move it.

![The TV home screen: the header, the detail of the focused title, Continue watching, the dock and News.](fastlane/metadata/android/en-US/images/tvScreenshots/1.png)

It installs from Google Play or from the signed APK under the releases;
[Install on a TV](#install-on-a-tv) walks through that. One switch in its settings then makes it the
TV's own home screen, with Google TV and its Assistant left as they are, see
[Making it the TV's home](#making-it-the-tvs-home), and another brings the YouTube videos you left
unfinished into Continue watching, see
[YouTube in Continue watching](#youtube-in-continue-watching).

## Install on a TV

On the TV, install **Cue: React & Act** from Google Play — it is the TV side of the same listing, so
the [closed test](#download-and-install) covers it too. Or sideload the signed TV APK attached to
every [release](https://github.com/jaroslav-sazma/cue-launcher/releases): turn on the developer
options on the TV and in them **USB debugging**, connect from a computer on the same network with
`adb connect <ip>:5555` — the IP address is in the TV's network settings; allow the connection when
the TV asks — and run `adb install` with the APK. Either way **Cue: React & Act** then appears among
the TV's apps, and opening it from there is enough to look around: the TV's own home screen stays as
it was until you select **Turn on Cue: as the default home screen** in its settings, see
[Making it the TV's home](#making-it-the-tvs-home).

On some TVs, an APK installed from a file may find **Cue: React & Act** greyed out in the TV's
Accessibility settings, as a *restricted setting*, which keeps the home switch from being turned on;
a copy from Google Play is not affected. This has not been seen on a TV yet. Should it happen, the
same `adb` connection ought to lift it:

```
adb shell cmd appops set app.cue.launcher ACCESS_RESTRICTED_SETTINGS allow
```

---

## The home screen

From the top, the home screen has the header, the detail of whatever has focus,
**Continue watching**, the dock, **News** and, once you turn it on, **Inputs**.

- **The header** holds your profile, **Search**, the sections **Home**, **Discover** and **Apps**,
  the gear of the launcher's **Settings**, the notification bell, and the clock; a Home Assistant
  button arrives with the Home Assistant integration. ↑ from the rows lands on the section you are
  in, ← and → walk along the bar, and nothing on the page changes until you press OK. ↓ or Back
  takes you back to the card you came from, which stays outlined while you are up there. **Search**
  opens Google TV's own search.
- **Continue watching** is what the TV itself knows you have in progress: the list behind Google
  TV's own row of that name, newest first. Apps such as Netflix, Disney+, SkyShowtime or Jellyfin
  can fill the row in; which ones do depends on the app and the TV. Each card carries the service's
  name and a bar for how far you got, and the detail above says the rest — *Season 2 · Episode 5 ·
  19 min left*. OK, or Play/Pause, opens the title in its app where the app's link points, usually
  right where you stopped. An app that does not report what you watch there does not show up in the
  row. The first time, the row is a single card, *Allow access to what you're watching*: OK on it
  brings Android's question, and saying no leaves just this row without titles. YouTube is one of
  the apps that do not report, so its videos join the row only once you turn that on, see
  [YouTube in Continue watching](#youtube-in-continue-watching).
- **The dock** below is your apps in your order, icons only, and the last item, **All apps**, opens
  the Apps section. The launcher never reorders it. Hold OK on an icon for **Move** (← and → shift
  it, OK saves, Back puts it back), **Remove from the dock** and **Add an app…**.
- **News** shows the titles added in the last month to the catalogues of one country — the TV's own
  unless you pick another under **Settings → Catalogue country**, so the Czech ones on a Czech TV —
  from the streaming services the launcher knows — Netflix, Disney+, HBO Max, Prime Video, Apple TV
  and SkyShowtime — as far as their apps are on the TV and the service is offered in that country,
  in one genre: *News · Comedy* until you pick another. A service the launcher does not know stays
  out of the row. It needs a key of your own, see [News and Discover](#news-and-discover). On a
  poster the row stays where it is and the title's detail opens above it; after a short pause its
  description and its picture fade in behind it. OK opens the title in its service's app — Netflix
  starts playing it, the only link its TV app follows — or the app itself where no link can reach
  the title, as on SkyShowtime, whose TV app takes none. ↑ brings the dock back.
- **Inputs** is a row of the TV's inputs — its HDMI ports and its other sockets, and the TV's own
  tuner — which stays off until you turn on **Settings → Inputs row**. Each tile carries the input's
  name, the one you gave it in the TV's settings where you did, and the detail above says what kind
  of input it is and whether anything is plugged in: *HDMI · Connected*. OK switches the TV to it,
  the way the TV's own list of inputs does. Inputs you hid in the TV's settings stay out, and so do
  the apps that bring channels of their own as inputs, which are among your apps anyway. A TV that
  reports no inputs has no row, and the setting says so: *On · the TV reports no inputs*.

Once Cue: React & Act is [the TV's home](#making-it-the-tvs-home), **Home** always brings you to the
first card of Continue watching, so Home and OK pick up the last thing you watched. Coming back from
an app with Home also starts every row from its beginning — Continue watching, the dock, News,
Inputs, the Discover rows and the Apps grid — so the screen looks as it does after the TV starts;
the genre you chose for News stays. Back from an app, opening the launcher from the list of apps and
waking the TV from standby with Home leave every row where you left it. Home while the screensaver
shows ends it. If the screensaver came over the launcher, that is all it does: you are back where
you were, on the same card — only a panel left open has closed — and the press does not count as
Home. If it came over an app, the same press also brings up the launcher, as coming back from that
app with Home does. **Home twice in quick succession** starts the last title, app or search you
opened from the launcher again, the way switching back to the last app works on a computer. **Back**
steps back towards the start: it closes a panel, then goes to the first card of a row, then to the
start of the section, then to Home, and never leaves the launcher.

---

## Discover and Apps

**Discover** is the News row widened into rows of their own: *Newly added · all*, then one row each
for comedy, drama, crime, animation and documentary, as far as there are new titles in them. A title
works as in News; hold OK on it to **Hide this title**.

**Apps** lists every TV app in alphabetical order, six to a row. ↑ and ↓ keep to the column, an *in
dock* badge marks what is in the dock, and holding OK offers **Add to the dock** or
**Remove from the dock**. **Search apps and games** under the grid opens the search of Google Play.

---

## News and Discover

News and Discover come from the Streaming Availability API, which needs a key of your own: from
Movie of the Night's developer platform or from RapidAPI. Enter it under **Settings →
News and Discover**: type or paste it and choose **Save key**. It stays in the profile it was
entered in, encrypted, and **Remove key** turns News and Discover off again. Without a key there is
no News row, and Discover says it needs one.

With a key, the launcher asks the API once a day what is new on the services whose apps are on the
TV, and right after you save the key or choose another country; everything else on the screen comes
from what it stored, so the home screen never waits for the network. Those requests, and the
pictures for the cards, are the only things the TV launcher fetches from the internet. The API has
no Czech, so titles and descriptions come in English, while the genres are named in the launcher's
language. A key the API turns down shows as *Off · key rejected* in the settings; enter it again.

The catalogues are those of the TV's own country, as its system language names it — Czechia on a TV
set to Czech (Czechia) — as long as the API covers that country with at least one of the services
the launcher knows. When it does not, or the TV's language names no country, News stays empty and
Discover and **Settings → Catalogue country** ask you to choose one. The list there is every country
the API covers with those services, asked for when you save a key and again every two weeks, and the
TV's own country, where it is covered, heads it as *By the TV*. Choosing another country replaces
what News held with that country's new titles, fetched right away.

---

## Filters and hiding

Continue watching and News each start with a slim filter card, left of the first card, which shows
only while you are in that row: the row moves aside to make room for it as you enter and closes up
again as you leave. ← from the first card gets there, and OK opens the filter. ↑ and ↓ change the
row as you move, → or OK go back to the filtered row, and Back undoes the change. Continue watching
filters by service, listing only those that are in the row, and by how much time you have: **Up to
30 minutes**, **Series** or **Movies**. News filters by genre. Say it is late and you have half an
hour: **Up to 30 minutes** leaves only the titles with 30 minutes or less to go.

A card with a filter on is tinted with the accent and shows how many titles are left. Back on it
clears the filter, and Home always clears the one on Continue watching; the genre of News stays,
since it is your profile's choice. Holding OK on a card offers **Only Netflix (filter)**, or
whichever service it is, as a shortcut.

Holding OK on a card of Continue watching also offers **Hide from Continue watching**. That hides it
in the launcher only, since the app keeps listing it, and the title comes back once you watch it
again. A title hidden from News or Discover stays hidden.

---

## The notification bell

The bell at the right of the header lists the TV's notifications, with a badge counting the new
ones. Only notifications you could also dismiss are listed: what reports a state that cannot be
put away — playback, a download, the system's own permanent notices, of which a TV sheds a few —
stays out, so **Clear all** really empties the panel. OK opens a notification, holding OK offers
**Open** and **Dismiss notification**. The launcher reads notifications only while its home screen
is on the screen, and keeps none of them.

The bell needs notification access. Where the TV has a screen for it, the bell's **Allow access**
opens it. Many Google TVs have none, though; the bell then says so and shows the command that
grants access once, from a computer with `adb` connected to the TV, as
[Install on a TV](#install-on-a-tv) connects one:

```
adb shell cmd notification allow_listener app.cue.launcher/app.cue.launcher.tv.notifications.TvNotificationListener
```

---

## Settings

The gear in the header opens the launcher's settings: **System settings** (the TV's own, for
network, display, apps and more), **News and Discover** for the key, **Default genre** for the News
row and **Catalogue country** for whose catalogues it shows, both once a key is in, **Inputs row**,
off to begin with, **Scenes**, **Manage from phone**, **Accent colour** with eight colours, warm
white to begin with, the two switches **Turn on YouTube resume detection** and **Turn on Cue: as the
default home screen**, both off to begin with and each with its state under it, **Open-source
licenses** to read the license texts the launcher carries, and **Close**. Apart from the daily News
refresh, the two switches are the only parts of the launcher that work while it is not on the
screen, which is why each is turned on through a page that says what it does, with **Confirm** and
**Cancel**; a home screen service turned on directly in the TV's Accessibility settings gets that
page the next time the launcher opens. [YouTube in Continue watching](#youtube-in-continue-watching)
and [Making it the TV's home](#making-it-the-tvs-home) describe them. A phone that manages the
profile cannot change them.

---

## Making it the TV's home

Google TV keeps its own home screen, and the Home button goes there however many home apps are
installed. **Settings → Turn on Cue: as the default home screen** makes Cue: React & Act answer
instead: Home, switching the TV on and waking it from standby all lead to it. Google TV's home
screen stays on behind it, so the Google Assistant keeps working, spoken or typed, and so do its
results: a title opens from them as before, and Back on the results brings you back to Cue: React &
Act rather than to Google TV's home. Whenever Google TV's home comes to the front on its own — after
standby, as you leave an app with Back, or when another app sends the TV home — Cue: React & Act
takes its place. Leaving an app the Assistant opened brings back its results, and Back there brings
Cue: React & Act; only after half an hour away from the results, or after standby, does leaving it
bring Cue: React & Act straight away. Holding Home down opens Cue: React & Act too, so the panel
Google TV opens on a long press of Home can no longer be reached that way; the TV's own settings
stay under **Settings → System settings**. As the TV starts, Google TV's home screen shows for a
moment before Cue: React & Act takes over.

The switch works through an accessibility service, the kind of app component Android lets see the
remote's buttons before anything else does. To turn it on:

1. Open the launcher's **Settings** with the gear in the header and select **Turn on Cue: as the
   default home screen**.
2. A page says what the switch does. **Confirm** opens the TV's **Accessibility** settings;
   **Cancel**, or Back, leaves the switch off.
3. Scroll down to **Services**, select **Cue: React & Act**, then **Enable**, and **OK** in the
   TV's warning.
4. Press Back twice to return to the launcher. The switch now says **On**. On a TV that keeps apps
   from starting on their own, the launcher puts up the page of **Allow it with USB debugging**
   straight away, as described below.

The TV's warning says that the service could collect the text you type, personal data included.
Android TV says that of every accessibility service, whatever it does. What this one does: every
button you press on the remote passes through it, it acts only on Home and Back and lets every other
button through untouched, and it learns which app is in front, by the app's name, and when the
screensaver starts and ends. It cannot read what is on the screen, it types nothing for you and
presses only Back, to end the screensaver when you press Home over it, and it keeps and sends
nothing, so nothing you type reaches it. It needs no USB debugging. While it is on, it stays on with
the launcher off the screen; that is the exception this switch makes to the launcher's rule of doing
nothing in the background, and switching it off ends it.

To switch it off, select the switch again: the service switches itself off at once, and Home goes to
Google TV's home screen again. When the service is not running, the same selection opens the TV's
Accessibility settings, where you turn **Cue: React & Act** off; you can always turn it off there
yourself as well. A service turned on in the Accessibility settings directly, without the launcher's
page, is fine too: the next time the launcher opens, it shows the page first, and **Confirm** keeps
the service on while **Cancel** switches it off.

Under the switch it says **Off** or **On**. *On · not running yet* means the service is on in the
TV's settings but the TV has not started it; selecting the switch and turning **Cue: React & Act**
off and on again in Accessibility usually fixes that. Some TVs, TCL's among them, start only the
apps they allow to start on their own, and until Cue: React & Act is one of them its service does
not run, however it is set. Where the launcher can tell, the switch then says *Your TV blocks Cue:
from starting automatically*; where it cannot, *On · not running yet* adds that the TV may be the
reason.
Such a TV may also start the service while the launcher is open and refuse it after its next
restart, when Home would go to Google TV's home screen again; the switch then says *On · won't start
after the TV restarts*, and when you have just turned it on, the launcher puts the page below up by
itself. In each case it offers **Allow it with USB debugging**: a page explains it, and **Confirm**
asks for USB debugging just as [YouTube in Continue watching](#youtube-in-continue-watching)
describes, with the same dialog and fingerprint. The launcher then allows itself to start, once and
for every profile on the TV that has it, and has the TV start this profile's service again if it is
not running. That is needed only once: afterwards USB debugging may be switched off again, unless
YouTube resume detection uses it. A profile other than the main one says *Your TV blocks Cue: from
starting automatically. Allow it under this switch in the TV's main profile.*, or *On · won't start
after the TV restarts. Allow it under this switch in the TV's main profile.* An attempt that fails
says *Couldn't allow Cue: to start* and offers **Try again**.

Each profile turns the service on in its own Accessibility settings, and the switch in one profile
changes nothing in another. This was tested on a TCL Google TV with Android TV 14. It should work
the same on a Google TV without a vendor's changes, such as the Chromecast with Google TV, but that
has not been tried. Should a future Google TV rename the parts of its home screen, Home keeps
working, but Back on the Assistant's results may lead to Google TV's home screen again.

---

## YouTube in Continue watching

YouTube's app for TVs does not tell the TV what you watch, so its videos never show up in Continue
watching by themselves. **Settings → Turn on YouTube resume detection** brings them in: a YouTube
video you started and did not finish appears in the row under YouTube's name, with a bar for how far
you got, and OK opens it in YouTube a few seconds before the point where you stopped. It is there as
soon as you leave YouTube — with Home, with Back or for another app — and a video you move on from
inside YouTube as soon as the next one starts. It takes part in the row like any other title: the
row's filter lists YouTube among the services, and **Hide from Continue watching** hides a video
until you watch it again.

To know which video you watch and how far you got, a small helper runs on the TV, also while the
launcher is not on the screen, and follows what the YouTube app itself reports while it plays: the
address of the video, which YouTube writes into the TV's system log, and its title, channel, length
and position, which it hands to the TV's media controls. Nothing of it leaves the TV. The only
download is the video's thumbnail, from YouTube's image server, as for any picture in the row. The
helper is the exception this switch makes to the launcher's rule of doing nothing in the background,
and switching the switch off ends it.

What it keeps, in the profile's own storage on the TV, is for each video its title, channel, length,
where you stopped and when — only for videos of at least two minutes, and only once you got at least
30 seconds in. There is one entry per video, which watching it again moves on. A video watched to
its last minute, or 95 % through, is removed at once, and so is any entry not watched for 30 days;
of the rest, the list keeps the 30 watched last. Live streams are left out. Switching the switch off
deletes the whole list right away, together with the YouTube videos hidden from the row.

Its limits:

- **One list per Google TV profile.** The launcher cannot tell YouTube's accounts apart, so all the
  accounts used in YouTube within one Google TV profile share its list. Only Google TV profiles keep
  people's videos apart.
- **A video already playing when the helper starts** — right after you turn the switch on, or as the
  TV starts — is not recorded; the next one is.
- **Ads** are left out. Leaving a video during a long ad before it, after half a minute of the ad,
  may record the ad's title and length in place of the video's.
- **Short watches.** A video you leave within its first 30 seconds is not recorded, and an earlier
  entry for it stays as it was.

The helper needs rights the launcher does not have as an app, and only the TV's own USB debugging
can start it with them. Nothing connects from outside for that: the launcher connects to its own TV.
To turn it on:

1. Turn on **USB debugging** in the TV's Developer options. To show Developer options, go to the
   TV's Settings → System → About and press **Android TV OS build** seven times.
2. In the launcher's **Settings**, select **Turn on YouTube resume detection**. A page says what it
   does and shows a fingerprint, pairs of letters and digits joined by colons; **Open Developer
   options** on it leads to the TV's switch where the TV has it.
3. Select **Confirm**. The TV asks *Allow USB debugging?* and shows the fingerprint of the key
   asking, which here is the launcher's. Check that it is the one the launcher showed, tick **Always
   allow from this computer**, and confirm.
4. The switch says *On · starting the helper…*, then *On · helper running*.

Confirm only a dialog showing the fingerprint the launcher shows. While USB debugging is on, the TV
also takes adb connections from your home network and from other apps on the TV, but only with a key
allowed in that dialog — and another app may raise the same dialog with a key of its own, which is
why the fingerprint has to match.

The TV forgets an allowed key after 7 days without a connection. The launcher renews it by itself
whenever its home screen opens in the main profile two days or more after the last one, so as long
as the TV is in use that does not happen. After a longer break — a holiday with the TV unplugged —
the dialog may come back, and ticking **Always allow from this computer** again is all it takes;
**Disable adb authorization timeout** in Developer options keeps the key from expiring at all.
USB debugging has to stay on for as long as you want YouTube videos recorded: switching it off stops
the helper at once, and it stays away until USB debugging is on again, when the launcher starts it
the next time its home screen opens, or with **Try again**. On a TV that starts only the apps it
allows to, the launcher also allows itself to start over the same connection, so that the helper
comes back after a restart.

Under the switch it says:

- *On · helper running* — everything works.
- *On · checking USB debugging…* and *On · starting the helper…* — on the way there.
- *On · helper not running* — the helper did not start, or stopped; **Try again** starts it.
- *Waiting for USB debugging approval* — the dialog is on the screen, and the fingerprint to compare
  is shown under the switch.
- *USB debugging is off* — turn it on, which **Open Developer options** leads to, then **Try
  again**.
- *USB debugging wasn't allowed* — the dialog was declined or left to time out; **Try again** brings
  it back.
- *Always allow wasn't ticked* — the connection was allowed only once; **Try again**, and tick it.
- *Permission expired* — the 7 days above ran out; **Try again** brings the dialog back.
- *Can't reach USB debugging* — the launcher could not talk to it; **Try again**.
- *YouTube can't be read on this TV* — the TV does not let the helper follow YouTube's playback.
- *YouTube reports no video · this YouTube version isn't supported* — YouTube plays videos but no
  longer logs which ones, so nothing can be recorded.
- *Turn it on in the TV's main profile first* — in another profile, while no helper runs.

Profiles: the helper belongs to the TV's main profile, the only one whose USB debugging dialog can
be confirmed, and it serves every profile that has the switch on, each with its own list. Turn the
switch on in the main profile first; in another profile, its page then only says that it works while
the same switch is on in the main profile, and no USB debugging is asked for there. Switching it off
in the main profile stops the helper for every profile and deletes the launcher's key, so turning it
on again shows a new fingerprint and the TV asks for **Always allow from this computer** once more;
another profile's list stays until that profile switches it off too. Switching off needs no USB
debugging anywhere.

This was tested on a TCL Google TV with Android TV 14. It should work the same on a Google TV
without a vendor's changes, such as the Chromecast with Google TV, but that has not been tried, and
a YouTube update may change what its app reports, which the switch then says.

---

## Profiles

Every Google TV profile is a user of its own on the TV, and the launcher runs separately in each:
its own dock, filters, genre, accent, scenes, key and paired phones, and Continue watching shows
that profile's progress only. The profile button opens *Who's watching?*: **Switch profile…** opens
Google TV's own chooser where the TV has it, and **Manage profiles…** the TV's settings for them;
the launcher never switches profiles by itself. In a child's profile — one where accounts cannot be
added, as in a restricted profile — the News row starts on *Family*, and the Apps section shows only
the apps that profile is allowed. Whether Google TV's own kids profile lets another launcher run is
not known yet.

The two switches of the settings work per profile too, as
[Making it the TV's home](#making-it-the-tvs-home) and
[YouTube in Continue watching](#youtube-in-continue-watching) describe.

---

## Scenes

A scene switches the launcher's look: which apps the dock shows, whether Continue watching, News and
Inputs are on Home, the default genre of News and the accent colour. It switches on at its time —
*Friday and Saturday 20:00–23:30* — or by hand, and with several on at once the one with the highest
priority wins; with none on, the launcher wears the look you set. A movie evening, say, can bring a
dock of the film services, a thriller row and a darker blue on Friday nights, while a scene switched
on by hand for the children leaves YouTube alone in the dock and hides Continue watching. Scenes are
made on the phone and carried to the TV by it — see [Manage from phone](#manage-from-phone) and, on
the phone, [TVs](#tvs). The format of a scene is in
[docs/scenario-format.md](docs/scenario-format.md#tv-scenes).

**Settings → Scenes** lists the profile's scenes, each with when it switches on. The one in force is
marked *In force*; another one that is on, but outranked, is marked *Active*. OK on a scene that can
be switched on by hand asks for how long — **For 1 hour**, **For 3 hours**, **Until midnight** or
**Until I switch it off** — and OK on it again switches it off. A scene switched on by hand stays on
when the TV restarts, until its time is up. When the scene also has a time — *Friday 20:00–23:30 and
switched on by hand* — it can be switched on only within that time and goes off when the time is
over, whatever was chosen: switched on one Friday until you switch it off, it goes off at 23:30 and
stays off the next Friday until you switch it on again. OK on a scene that switches on by its
conditions alone, or on one that applies when no other does, just says so. Holding OK offers
**Delete the scene**. Without any scene the page says *No scenes yet · you'll create them on your
phone*.

While a scene sets the dock, holding OK on an icon says whose dock it is and offers
**Edit the base dock**: your own dock then takes its place, with its usual options, until you leave
the dock — for a row, the header or a panel — and your changes show once the scene ends. When the
scene's dock is empty, holding OK on **All apps** offers the same. A move you are making in your own
dock is cancelled when a scene's dock takes its place. Adding and removing apps in the Apps section
changes your own dock as well. While a scene sets the accent or the genre, the settings say so under
**Accent colour** and **Default genre**, and what you choose there applies once the scene ends. The
News row shows the scene's genre in the meantime: a genre you picked on the row before comes back
when the scene ends, and one you pick on the row while the scene is on lasts only as long as the
scene. A scene that hides Continue watching lets the dock and News move up into its place. A scene
can hide Inputs too, but it cannot bring the row while it is off in the settings.

---

## Manage from phone

A phone can look after a TV profile: its scenes, the dock, the accent colour, the Inputs row and the
News settings, the key included. The TV keeps all of it and stays in charge; the phone only edits it
and carries it over, directly over your home network, with nothing in between — no account, no
server, no cloud. [TVs](#tvs) describes the phone's side.

**Settings → Manage from phone** shows a code for this profile. Scanning it with Cue: React & Act on
the phone pairs the two; the code works once, and while the page stays open it shows a new one for
the next phone. It is gone as soon as you leave the page. Below the code the page lists the phones
paired with the profile, each under the name it gave and with the day it paired, and OK on one
offers **Remove**, which ends its access at once. A profile takes up to eight phones. Each profile
pairs on its own: a phone paired with *Main profile* cannot touch the children's.

The phone reaches the TV only while the TV is on its home screen and on the same network, and only
while a phone is paired with that profile or the code is on screen; the moment you open an app, the
TV stops listening. A change made on the TV and one made on the phone never overwrite each other
unseen: when the TV's settings changed since the phone last read them, the phone is told to read
them again before it saves.

In a child's profile — one where accounts cannot be added — the page first asks for a parent PIN of
4 to 8 digits, chosen the first time and typed twice. Whoever opens the page first in that profile
chooses it, so open it yourself when you set the profile up, before a child can. After five wrong
tries it locks for half a minute, and for longer with every further wrong try; changing the TV's
clock does not shorten a lock, and restarting the TV may start it over, even one that had run out,
until the right PIN is typed. **Parent PIN for the code** on the page turns that off, for a
household where a PIN gets in the way. A forgotten PIN is reset by clearing the launcher's storage
in the TV's settings, which also removes that profile's paired phones and the rest of its settings.

---

## TVs

Cue: React & Act on the phone can look after Cue: React & Act on a TV: the scenes of a TV profile,
its dock, its accent colour, the Inputs row and the News settings. The TV keeps all of it and stays
in charge; the phone edits a copy and carries it over, directly over your home network — no
account, no server, no cloud. Open it under **Launcher settings → Scenarios → ⋮ → TVs**.

### Adding a TV

On the TV, open **Settings → Manage from phone**; it shows a code. On the phone, tap **Add a TV**,
then **Scan the code** — the camera is asked for only now, runs only while that screen shows it, and
keeps nothing it sees. If you allow it *Only this time*, Android takes the permission back a little
after you leave Cue: React & Act and restarts the launcher to do it, so the home screen loads once
more; *While using the app* avoids that. Without a camera, or if you would rather not allow it,
**Enter the code manually**: the TV shows the code only as a QR code, so read it with another QR
reader — another phone's camera, for example — and paste the text it finds, which starts with
`cuetv:pair`. Below the field the phone says whose code it is, or that it is not one; **Pair** pairs
the phone with that profile and reads its settings at once. When a pairing fails, the scanner comes
back for the next code. A code works once and only while it is on the TV's screen. Each profile
pairs on its own, so a TV with a children's profile appears twice when you pair both.

The phone needs **local network access** to reach the TV, asked for on the same screen. Without it
your edits still wait on the phone, and the screen says what is missing.

### Editing a profile

Tap a TV in the list to edit its profile:

- **Scenes** — each with its conditions, **+ New scene**, and a tap to edit or delete one.
- **Dock** — the TV's apps in order, from the apps the TV reported, with their names.
- **Look** — the accent colour, from the TV's own palette, and **Inputs row**.
- **News** — the genre, from the TV's list, and the catalogue country. **API key** shows what the
  TV says of its key — set and working, turned down, unreadable, or none — and takes a new one. The
  key goes to the TV only, which seals it on arrival; it never comes back to the phone, which keeps
  it sealed only until the TV has it.

A scene is made in the phone's own scenario builder, narrowed to what a TV measures: a **Time
window** and **Switched on by hand**, or no conditions at all for a look that applies when no other
scene holds. Below the conditions and the priority, **What the scene changes** sets each part of the
look — the dock, the rows on Home, the News genre and the accent — or leaves it as set on the TV.
For example: a scene *Afternoon* from 15:00 to 17:00 that puts two kids' apps in the dock and turns
the accent pink takes over the TV in that window, and the TV's own look comes back at five.

### Saving to the TV

Every change is kept on the phone at once, and the TV gets it with **Save to TV**, or the next time
you open **TVs** while the TV answers; nothing syncs in the background. A TV answers only while it
is on, shows the Cue: React & Act home screen and is on the same network as the phone. The chip next
to each TV says where it stands:

- **Synced** — the TV has everything edited here.
- **Waiting for the TV** — your edits are on the phone and go over at the next contact.
- **Conflict – reloaded from the TV** — the settings changed on the TV, or from another phone, after
  you started editing. The TV wins: your edits are dropped and what the TV holds now is loaded, so
  you make them again if you still want them. Nothing is merged behind your back.
- **This TV no longer knows this phone** — the phone was removed on the TV. Your edits stay; to
  manage the profile again, pair once more from the TV.

A TV that removed its last phone and has its code page closed no longer listens at all, so the phone
then sees it only as not reachable. The same goes while the TV shows another of its profiles: that
profile listens apart, on a port of its own, so the one you paired with is simply not reachable
until it is back on the screen.

Before it sends anything, the phone checks your edits against what the TV takes — at most 64
scenes, a dock of at most 40 apps without one twice, an accent from the TV's palette. Edits that
fail are not sent: they stay on the phone, and **Save to TV** says what to fix.

### Switching a scene by hand

A scene with **Switched on by hand** that is already on the TV offers **Switch on at** *the TV*:
for an hour, for three hours, until midnight or until switched off. This goes to the TV at once and
never waits in the queue — when the TV cannot be reached, nothing is switched and the phone says so.
While it is on, **Switch off** ends it.

### Unpairing

**Unpair** at the bottom of a profile removes the phone from the TV and the TV from the phone;
edits that did not reach the TV are lost. When the TV cannot be reached, the phone offers **Remove
from this phone** instead, and the TV keeps listing the phone until you remove it there too, under
**Settings → Manage from phone**.

---

# On a watch

The watch app of Cue: React & Act puts your scenarios on the wrist. It works together with the phone
launcher and does nothing on its own: the phone decides what holds, sends the watch what to show,
and runs what you tap there. On the watch you get:

- the **Cue:** widget beside the watch face, which shows the scenario that holds right now and opens
  the watch app, and the watch app's list of every scenario that holds, where you act on them;
- icons that run on the phone while it stays in your pocket — Do Not Disturb, a Home Assistant
  action, *Lock the Mac* — or open an app or a link on the watch or on the phone's screen;
- Home Assistant states kept current while the watch app is open;
- *Remember the place* read by the watch itself, and the way back to it;
- a watch face of its own, **Cue: Watch**.

It needs a watch with Wear OS 7 or newer, paired with the phone in the watch's own companion app. It
speaks English and Czech, following the watch's language, which the watch takes from the phone. To
set it up:

1. Install the watch app, see [Install on a watch](#install-on-a-watch).
2. Open it on the watch once, so that the phone learns the watch is there.
3. Add the **Cue:** widget to the watch, see [The Cue: widget](#the-cue-widget).
4. Choose **Both** or **Watch only** for a scenario in the builder, see
   [Scenarios on the watch](#scenarios-on-the-watch).
5. If you like, pick the **Cue: Watch** face, see [The watch face](#the-watch-face).

## Install on a watch

On the phone, **Watch** in the Scenarios tab's **⋮** menu lists the watches connected to the phone
and whether each has the watch app, and offers **Install on watch** where it has not. That opens
Google Play on the watch, or on the phone, where you choose the watch to install it on. The watch
app is the Wear OS side of the phone's listing on Google Play and comes from there once it is
published; the [closed test](#download-and-install) then covers it too.

Until then, or to test a build, sideload the signed watch APK attached to a
[release](https://github.com/jaroslav-sazma/cue-launcher/releases): on the watch, turn on the
developer options — tap the build number in its *About* settings seven times — and in them **ADB
debugging** and **Wireless debugging**, pair from a computer on the same Wi-Fi with
`adb pair <ip>:<port>` and the code the watch shows, connect with `adb connect <ip>:<port>` and run
`adb install` with the APK. The watch app talks only to a phone launcher signed with the same key,
which every copy from Google Play and from the releases here is.

---

## Scenarios on the watch

Scenarios can show on the watch too. Once a watch with the watch app of Cue: React & Act has
answered this phone — when you open the app on the watch, or when **Watch** in the Scenarios tab's
**⋮** menu finds it — the builder's step *Priority and position* starts with **Where it shows**:
**Phone**, **Both** or **Watch only**. Without such a watch the choice stays hidden, and a scenario
simply shows on the phone. On the watch a scenario shows in the watch app's list, and in its Cue:
widget while it comes first, in the same order as on the phone — scenarios with conditions first,
then the higher priority — but in one queue for every size. *Watch only* leaves the scenario off the
phone's home screen, so it takes no slot there and has no position. The scenario list marks a
scenario on the watch with a small watch next to its priority.

The phone decides everything and sends the watch what to show and until when, and the watch never
shows what no longer holds. So only what the phone can keep current even while you are not using it
goes to the watch; for anything else the watch choices are greyed out, with the reason under them:

- **Tiles**: an icon with an action, text only, text with two icons and four icons. The clock,
  calendar and media widgets, app widgets and large tiles stay on the phone.
- **Conditions**: every event — a set time, the alarm, a notification or its end, a Bluetooth device
  disconnecting, a Home Assistant event, a remembered place; time windows and calendar events, whose
  times the watch is told ahead; and the states whose every change the phone hears of while the
  watch is connected: a Bluetooth device connected, Do Not Disturb, the Mac nearby or locked.
- **Charging, the vault unlocked, Wi-Fi, headphones or speaker, something playing, a Home Assistant
  state** and the ringer modes other than Do Not Disturb can change without the phone hearing of
  it. They can still decide whether an event shows — a notification *while on home Wi-Fi* — as long
  as that event's tile leaves within 15 minutes: *How long it stays visible* at 15 minutes or less,
  with an end event too. For "at home", a Home Assistant zone event works on the watch.
- **Texts** may carry what the event brought — values from a notification, from a Home Assistant
  event or a remembered place — and a Home Assistant state, which the watch app keeps current while
  it is open, see [Home Assistant states on the watch](#home-assistant-states-on-the-watch). A
  notification's title and text reach the watch whatever the phone's lock screen hides of them and
  whether or not Wear OS passes that app's notifications to the watch, so show on the watch only the
  notifications you would read on your wrist.
- **Actions**: all but *Unlock the vault*, since the watch never unlocks the vault. On the watch
  *Unlock / lock the vault* and *Lock the vault* both lock, and are never greyed out: the watch does
  not know whether the vault is open, and locking a locked vault does nothing.

The watch is told the next 48 hours ahead — time windows, calendar events and set times — so it
switches tiles on and off on time by itself. A set time whose tile waits for an event to end it
reaches the watch only once the phone has shown it. Should the phone send nothing for 48 hours, the
watch drops what it was told ahead rather than show something stale. Everything else that changes
what the widget shows reaches the watch as it happens, usually within a second — a tile that an
event or a state starts or ends, a tile you close on the phone, which then stays closed on the watch
too — and so does any other change while the watch app is open and has asked the phone something
within the last minute. A change only to what a card says otherwise waits for the watch's next sync
with the phone; the watch app asks for it as it opens and each time the watch's screen comes back
on. A notification that keeps changing, such as a download's progress, reaches the watch at once and
then at most every 10 seconds, its latest state always last; a new notification, one that goes away
and a change of Do Not Disturb are never held back by it. What wakes the phone for that is listed
under [Battery and background](#battery-and-background).

If you later change a watch scenario so that it no longer qualifies, the builder says why and does
not save the change until you choose **Phone** or undo it; leaving the scenario before that asks
whether to go back and fix it or discard the changes.

> **Doorbell on the wrist.** A Home Assistant event `doorbell` for two minutes, *Someone is at the
> door* with two icons, *Camera* and *Open gate*, the gate asking before it opens. On **Both**, the
> ring shows on the phone and on the watch. Ready in
> [`fixtures/scenarios/watch-doorbell.json`](fixtures/scenarios/watch-doorbell.json).

---

## The Cue: widget

The watch shows your scenarios in one widget, **Cue:**, in the row of widgets beside the watch face.
Watches do not let an app put a widget there itself, so add it once: on the watch face swipe left to
the widgets, touch and hold one of them (or the empty page), tap **+**, scroll down to **Cue:** and
tap it. The list offers **Cue:** only while it is not in the row yet, since the row holds one of
each. That is how it goes on the Wear OS 7 emulator; a watch can word the steps a little
differently. Where the widget sits in the row is up to you. Its size depends on the watch: the
emulator adds it in one size only, and where a watch offers a small size, the icon and the name
share one line there.

The widget works like a launcher's icon for your scenarios. It shows the first scenario that holds
right now, in the watch's queue: the icon of its first button — or the Cue: mark for a tile without
buttons — in the scenario's colour, and the scenario's name. When more scenarios hold at the same
time, a round **+2** (or however many more there are) shows at its right edge. The widget has no
buttons of its own: a tap anywhere on it, its edge and the **+2** included, opens the watch app at
the top of its list, where the scenario the widget showed comes first, and you act on it there, see
[The watch app](#the-watch-app). With TalkBack, the widget reads out the scenario it shows and how
many more there are.

Keep the names and labels of scenarios meant for the watch short: the widget has two lines for the
name, one in the small size, and a longer name ends in *…*; the watch app has one line for the label
of an icon on a card — about a dozen characters on a 45 mm watch, nine or ten on a 41 mm one — and
three for a wide button's.

The widget switches scenarios on time by itself, even with the phone out of reach: a time window or
a meeting shows up and goes away on its own, on the minute: a scenario whose time starts or ends
inside a minute shows from the next whole minute and goes with the start of the minute it ends in.
The widget plans the day after the phone last sent its scenarios, which the phone does whenever
something about them changes, and otherwise about every half a day, with the first thing it does
past that; one that starts later than that shows on the widget once the phone has sent them again,
and in the watch app's list on time anyway. If the phone sends nothing for more than a day, the
widget starts its day over: it can show a meeting that is long over again at the same time of day,
hide a scenario that is still on, or keep one that has ended, until the phone sends its scenarios
again or you open the watch app. After the watch has moved to another time zone, a switch comes as
many hours early or late as the clock moved, until the phone next sends its scenarios. When the
clock goes back an hour at the end of daylight saving time, the widget can show a scenario early,
hide it early or show it once more while that hour repeats; once the hour is over, it is right
again. The widget plans the next eight timed scenarios ahead; any further one is still counted in
the **+2** and shown in the list. With no scenario holding, the widget shows the Cue: mark and
*Nothing on right now*. Without the phone in range it shows *Phone not in range* instead of any
scenario, since nothing in the list would work without the phone; it fills again when the phone is
back. The one exception is a remembered place: with Google Maps on the watch, the widget keeps the
scenario that shows it, and in the watch app *Show the remembered place* walks you there without the
phone, the other icons on its card greyed out. The watch cannot learn without the phone that you
have driven off since, so the place stays until the watch hears from the phone again: in the watch
app at most for the 48 hours it was told ahead, on the widget until the phone is back. The watch app
shows *Phone not connected* under it and **Try again** to look for the phone. If the phone has no
Cue: React & Act, or one too old or too new for the watch app, the widget says so, and tapping it
opens the watch app, which offers the install or the update.

---

## The watch app

The watch app is where you act on your scenarios. It opens on the list of every scenario that holds
now, the one the widget shows at the top, each as a card with what its tile shows on the phone — its
texts and its icons, without the scenario's name — and a scenario with the 1×1 *Icon with an action*
as that one button alone. It opens at the top whether you start it from the widget or from the
watch's list of apps, and a tap on the widget while it is open brings you back to the top. An icon
you cannot use at the moment is greyed out — *Lock the Mac* while the Mac is not nearby. Scroll with
a swipe or the crown, and swipe right or go back to close it: you are on the watch face again, even
when you came from the widget. The list follows the phone while it is open — a scenario that starts
appears and one that ends goes — and asks the phone for the latest each time it opens, unless the
phone answered less than a minute ago, and each time the watch's screen comes back on while it is
open.

While the watch opens the app, the list shows only its outline: grey shapes of the cards it last
had, each in its card's template, which start to shimmer once the opening animation is over. The
watch asks the phone for the latest at once, and the cards replace the outline as soon as the phone
has answered and the animation has ended, so you never see old scenarios passed off as current ones.
If the phone has not answered within two seconds, the list shows the scenarios the phone sent last,
under *Phone not answering · last known*, and brings them up to date once it answers. If the phone
is in range but Cue: on it does not answer at all, the list stays marked so, with **Try again** at
the bottom; with nothing from the phone yet, the watch app says the phone is not answering instead.
With no phone in range, the watch app says so as soon as the opening animation is over, or shows the
remembered places it can still open. Open the app again within a minute of the phone's answer — back
from *Remember the place*, or after a moment on the watch face — and it shows the list as it was
without asking the phone again; a change of the watch's font size or language keeps the list too,
and asks the phone again when its answer is more than a minute old. An icon the watch is still
drawing shows for a moment as a grey shape of its size.

The cards keep their tile's template, and every card of one kind is the same size whatever it says.
*Text only* is one card you tap as a whole. *Text + 2 icons* has its texts in the top half — up to
two lines of each, three when there is only one — and two equal buttons in the bottom half.
*4 icons* is four equal buttons in two rows; with three icons the fourth place stays empty. Each
button holds its icon over one line of label and, for a Home Assistant entity, a line of its state,
both centred. A text, a label or a state too long for its place ends in *…*, as it does when a
larger font size set on the watch leaves it less room; the cards themselves never grow.

> **A widget for the morning.** *Home controls* with four icons, *Watch only* and no condition, sits
> in the widget all day. A time window from 8:00 to 8:30 with *Stand-up in room 4* takes the widget
> over at 8:00 and hands it back at 8:30, and meanwhile the widget shows **+1**; a tap on it opens
> the list with the stand-up first and *Home controls* under it.

---

## Tapping on the watch

An icon in the watch app does what the same icon does on the phone, and where it does it depends on
the action. The watch only says which icon you tapped; the phone runs what its own scenario has
there now, and only if that scenario still shows on the watch and the icon is still the one you
tapped. A scenario that has just ended answers *No longer available*. If the icon changed on the
phone since the watch drew it — you renamed it, gave it other actions or put the icons in another
order, or the scenario came again with other values — nothing runs: the watch says *This changed on
your phone. Try again.* and fetches the new card. A tap is never saved for later: with the phone out
of reach it ends with *Phone not in range*, and nothing runs when the phone comes back. On a locked
watch, a tap on the widget asks you to unlock the watch before the app opens.

- **What the phone does by itself** — the ringer and Do Not Disturb, the flashlight, a Home
  Assistant action, *Lock the Mac*, locking the vault — runs on the phone without touching its
  screen. The watch app shows a progress indicator while the phone works on it and **Done** once it
  is done. If it fails, the watch says why in a line: *Home Assistant didn't respond*, *The Mac
  didn't respond*, or *Open Cue: on your phone to finish this* when the phone needs you for it — a
  permission it has not been given yet, such as access to Do Not Disturb, or the vault's settings.
- **Opening an app or a link** tries the watch first. An app installed on the watch opens there, and
  a link opens there when an app on the watch takes it: with Google Maps on the watch, a `geo:` or
  `google.navigation:` link and *Show the remembered place* start walking directions on the wrist.
  Anything the watch cannot open goes to the phone's screen, as below.
- **What needs the phone's screen** — the quick settings panels, the system settings, the TV remote,
  *Open Cue: Feed & Follow*, an app's shortcut or screen, an app in the work profile — opens on the
  phone: the watch shows *Check your phone*, the phone's screen turns on and the action runs there.
  On a locked phone the unlock prompt comes up first and the action runs once you unlock; if you do
  not unlock while the prompt shows, and within a minute of the tap at the latest, nothing runs. The
  phone does not say so: Android shows the launcher's messages only while the launcher is on the
  screen, and here the lock screen stays in front — so if nothing happened, tap the icon again. The
  watch hands the phone a link for it that works once and only for a minute, so a link left over
  from an earlier tap does nothing.
- **An action that asks you to confirm** — a Home Assistant action with confirmation — asks on the
  watch: *Open gate?* under the scenario's name. Pinch twice with your thumb and index finger to
  confirm, or turn your wrist away and back to cancel; on a watch that does not detect these
  gestures, or if you prefer, tap ✓ or ✕. The confirm button turns into a pinching hand to remind
  you of the gesture, a few times at most. This takes the place of the fingerprint the phone would
  ask for, so the watch asks only if it has a screen lock — a watch you take off locks itself — and
  without one it refuses with *Set a screen lock on this watch to confirm actions on it*. *Unlock
  the vault* is never offered on the watch.

> **The gate from the wrist.** *Doorbell on the wrist* with its two icons, *Camera* and *Open gate*,
> the gate asking to confirm. A tap on the widget opens the watch app with the doorbell on top. The
> camera's link opens on the watch if its app is there, otherwise on the phone's screen. *Open gate*
> asks *Open gate?*; a double pinch opens it, **Done** follows, and *Opening*, then *Open*, shows
> under the icon, without the phone leaving your pocket.

---

## A screen lock on the watch

The phone takes a tap on the watch for yours, as it takes a tap on its own screen. Whoever holds the
watch unlocked — or at all, on a watch without a screen lock — can therefore run every icon that
does not ask you to confirm, such as a Home Assistant action without confirmation, Do Not Disturb,
the ringer, the flashlight or *Lock the Mac*, and sees the Home Assistant states the watch app
shows. Distance does not stop them: a watch with Wi-Fi or a mobile connection of its own reaches the
phone through Google's servers when it is far from it. An action that asks you to confirm is still
refused on a watch without a screen lock.

So set a screen lock on the watch: a watch you take off then locks itself and runs nothing until it
is unlocked. If the watch is lost, **Remove watch**, below, takes every scenario off it, so a tap
from it runs nothing; unpairing it in the watch's companion app on the phone cuts it off from the
phone altogether.

---

## Home Assistant states on the watch

While the watch app is open, the Home Assistant states its cards show stay current, as on the
phone's tiles. A Home Assistant icon without an icon of its own follows its entity — the gate's icon
opens with the gate — and the state stands under its label, *Open*, *Closed*, *On* or *Off*, in the
accent colour while it is active. A text with `{ha:sensor.outside_temperature}` shows the value as
it is now. The watch asks only for the cards on the screen, 3 seconds after the last answer, and
less often while nothing changes, up to every 12 seconds; a change, a scroll that brings such a card
into view or a tap brings the 3 seconds back, and after a tap on such a card it asks every second
for 10 seconds, so the gate's *Opening* and *Open* follow your tap. The phone reads the states from
Home Assistant the way it does for its own tiles — the same addresses at home and away, the same
sign-in — once for each question, and keeps no connection open for it; the watch never talks to Home
Assistant itself. A card whose Home Assistant buttons only run scripts or scenes, with no state in
its texts, asks for nothing, and neither does a value the event itself brought. Common states are
named in the watch's language — on, off, open, closed, opening, closing, locked, unlocked,
unavailable, unknown, home, away, playing, paused, idle, heat and cool — any other as Home Assistant
names it.

The watch starts asking once the app's opening animation is over. Until the phone's first answer,
and never longer than 3 seconds after the watch asked, each state line, a text or label waiting for
its value, and a Home Assistant icon that changes with its entity's state show a shimmering grey
shape instead. An icon that waits for no state — a scene's, a script's, one set on the entity — is
there from the start, on the cards and on the widget, and an item whose state the watch does not
show, a scene's or a script's, keeps no line for one. An entity Home Assistant reports as
*unavailable* or *unknown* shows its icon greyed, with *Unavailable* or *Unknown* under it. When the
phone does not answer — it is out of reach, or Home Assistant cannot be reached from it — a changing
icon shows `mdi:home-assistant`, the state under the label goes, and a value in a text shows as *–*.
The same goes for a state Home Assistant takes longer than 2 seconds to give the phone; it shows
with the watch's next question, a few seconds later. A state is never shown more than a few seconds
after the watch was due to ask for it again. When the watch's screen goes off or dims, the app still
shows dimmed, with *–* in place of every state, and the watch stops asking; it asks again the moment
the screen comes on. Once you leave the watch app, the watch stops asking. The widget shows no
states, only the scenario's name, and a changing icon there stays on `mdi:home-assistant`.

---

## Parking from the wrist

*Remember the place* on the watch reads where the watch is, on the watch, so the phone can stay in
your pocket; [Where did I park](#7-where-did-i-park) is a ready pair of scenarios for it. A tap
shows *Asking your phone…* while the phone checks that a scenario waits for a place — if none does,
the watch says *No scenario is waiting for a place right now* — then *Finding where you are…* and,
below it, how close the watch has got, such as *±24 m*. As on the phone, it looks for up to 30
seconds, keeps the screen on meanwhile and stops as soon as it is within 10 metres; **Save now** at
the bottom edge takes the place as it is once it is within 50 metres — with a large font, scroll
down to it — and **Cancel** or swiping back gives up. *Saved, ±7 m* follows once the phone has it.
When the 30 seconds are up and the place is still rougher than 50 metres, nothing is saved, and the
watch says *No precise location. Step outside and try again*; with the watch's location switched off
meanwhile, it says *Location is off on this watch*. The first time, the watch says why it needs its
location before Android asks for it: **Continue** leads to Android's question, and swiping back
leaves it unasked. Keep **Use precise location** on: the approximate location can be kilometres off,
too far to find a car by, so with only that allowed the watch says *Precise location needed* and
offers its settings, as it does once the location has been refused for good.

The watch asks both Wear OS's location, which may come from the phone while the watch is connected
to it, and the watch's own GPS, and keeps the more precise of what they find. Leaving the screen
while it searches gives the search up. The phone then saves the place as if you had tapped the tile
there, and runs any other actions of the icon after it. An icon that also opens something on the
phone's screen, or asks you to confirm, still answers *Open Cue: on your phone to finish this*, and
you tap it there. As soon as the phone has saved the place, the widget and the list switch to the
scenario that waits for it, such as *Where I parked*.

With Google Maps on the watch, *Show the remembered place* starts walking directions on the wrist,
even with the phone out of reach, as [the widget](#the-cue-widget) describes; without Maps on the
watch it opens on the phone.

---

## The watch face

The watch app brings its own watch face, **Cue: Watch**, in English and Czech; its language follows
the watch, which takes it from the phone. Installing the watch app adds it to the watch, and
updating the app updates the face. To use it, touch and hold the current watch face, swipe to **Add
new** and pick **Cue: Watch**.

The face looks like a watch with layers under its glass: a ring of dark glass around the edge that
fades into the watch's black bezel, a dial with a sunburst finish, and on it a plate of smoky milk
glass that carries the time in large digits, the hours above the minutes. Past a darker band where
the plate meets the ring, the digits show again in the ring, whose glass magnifies them a little.
The hours always have two digits (08:15), the time is in 24 hours, and the hands sit on top. Left of
the plate are the readouts: the weather icon and the temperature, the steps, the heart rate and the
battery. The temperature is in the unit the watch takes from the phone — **Temperature** under the
phone's *Regional preferences*, or its region's default: *29°* in Celsius, *84°F* in Fahrenheit. The
weather is the one Wear OS keeps for the watch's location, which the watch learns from the phone or
the network rather than its own GPS. Without weather data the temperature reads `--°` under a
crossed-out cloud: check that location is on for the watch and the phone, and that the watch's own
weather (its Weather tile or app) shows the current conditions. Without a heart-rate reading the
heart rate reads `--`. Right of the plate are the day of the week and the date, the date in the
accent's colour.

Touch and hold the face and tap the pencil to change its settings:

| Setting | What it does |
|---|---|
| **Accent** | the colour of the minute and second hands, the hub, the heart and the date: *Mint* (the default), *Turquoise*, *Blue*, *Green*, *Orange*, *Gold*, *Pink* or *Violet*. With *Orange* the date is a lighter orange, so it stays easy to read. |
| **Dial rotation** | *Tilted right 10°* (the default), *Straight* or *Tilted left 10°*: the plate, the digits, the readouts and the date turn by that much, which reads straighter on a wrist that is rarely turned exactly towards the eyes; *Tilted left* suits the watch on the right hand. The ring and the hands stay as they are. |

When the watch dims, the face turns black and keeps only outlines: the digits, the edge of the
plate, the hour and minute hands, the readouts and the date in muted colours, and no second hand.

---

## Battery on the watch

On the watch, Cue: React & Act does nothing while you are not looking at it. The widget is drawn
when the watch shows it, from what the phone last sent, and switches scenarios on time from the plan
it was given, without waking anything; a tap on it only opens the watch app. The watch app looks for
the phone only while it is open, and asks the phone for Home Assistant states only while it is open,
its screen is on and a card on it shows one. Something new from the phone that the widget shows, or
anything new within a minute of the watch app asking the phone something, wakes the watch app for a
moment to store it; the rest, such as a card's text changing while the app is closed or has asked
nothing for a minute, waits for the watch's next sync with the phone, and the app asks for it as it
opens and each time the watch's screen comes back on while it is open. About twice a day, a step the
phone takes anyway also sends the watch its plan again, which redraws the widget. A tap lasts only
until the phone has answered, and *Remember the place* looks for one place per tap, for at most 30
seconds, only while its screen is open. The watch face runs nothing of its own: Wear OS draws it
from the time and the readings the watch already keeps. On the phone, a connected watch adds a few
short wake-ups, described under [Battery and background](#battery-and-background).

---

## Removing the watch

If you stop using the watch, **Remove watch** at the bottom of **Watch** in the Scenarios tab's
**⋮** menu makes this phone forget it. The button is there only once a watch with the watch app has
answered the phone. Before anything happens it lists what will change:

- Scenarios set to **Watch only** are deleted; the list names them, or says there are none.
- Scenarios set to **Both** stay on the phone alone.

The builder then no longer shows **Where it shows**, the phone stops the wake-ups and the sending it
did for the watch, and a watch still connected shows nothing in its Cue: widget. The phone is left
as if it never had a watch until a watch with the watch app is heard from again: when you open the
app on the watch, when the watch connects to the phone again, or when **Watch** finds it. Then
**Where it shows** comes back; the deleted scenarios do not.

---

# Reference

## Backups and sharing

### The Backups tab

*Launcher settings → Backups* exports **the whole configuration** — scenarios, the home screen, both
docks, the widget page, every setting and the reader's sources and tabs, for moving to a new phone —
or **only the scenarios**, in a form another phone can read. **Restore** takes either kind of file
and shows what it holds before anything changes. A single scenario is exported from its menu in the
scenario list, and *⋮ → Import* on the *Scenarios* tab adds scenarios from a file.

Restoring a whole configuration **replaces** the home screen, the docks, the widget page, the
appearance, the gestures, the hidden apps and the media widget's player; scenarios are only ever
**added** alongside the ones you have, never overwritten. The preview names everything that will
change, and of the hidden apps and the icons kept native it gives the number.

The part of [Cue: Feed & Follow](#cue-feed--follow), the reader, holds whether the reader is
switched on, its sources — each feed's address and name, the name you gave it with *Rename* and its
website — and its website tabs, each with its address and the name you gave it with *Edit tab*, in
the order of the tab bar. It holds no articles, nothing of what you read, no icons, logins or
website data, nor the sort, the view and the picked source. Restoring it **replaces** the reader's
sources and tabs with the file's and switches the reader on or off as the file says; a file that
does not say keeps the switch, and the preview reads *Switch unchanged, with …*. A source the reader
already has keeps its articles and what you read of them; a new one joins the list after those and
brings its 20 newest articles the first time you open the reader, since a restore downloads nothing.
A tab takes the name the file gives it, or loses yours when the file gives none; the preview shows
each name after the tab's address. A tab the file does not have is removed, with its website's data
and logins unless another tab is on the same website, and the preview says so first. A file without
the reader's part — a scenarios-only export or a shared set — leaves the reader as it is. Should the
reader not answer, everything else is restored and the message says the reader stayed as it was; an
export then saves the backup without the reader and says so.

### Placeholders and portability

Anything tied to one phone — a widget, a Bluetooth device, a Wi-Fi name — is exported as
`{{PLACEHOLDER:<key>}}`, and a short wizard asks for it after the import. A scenario with an
unfilled placeholder is imported **switched off**, with a `!` badge, rather than rejected.

**The Home Assistant addresses, the sign-in or token and the pairing secret are never part of a
file, and neither is anything of the Mac bridge or of the vault:** the bridge's pairing stays on the
phone it was made on and a restore leaves it as it is, so on a new phone or after a reinstall you
pair with the Mac again and set the vault up again with its file and master password. A *Mac nearby*
or *Vault unlocked* condition travels with its scenario. Everything else is exported as it is, and
is worth a look before you share a file: scenario names, the apps a notification condition listens
to and the text it looks for, Home Assistant entity ids and service data, links (a `tel:` link
carries the number), app shortcut ids (a messaging app's shortcut often names a contact), and — in a
whole configuration — the home screen layout, folder names, the list of hidden apps and the
addresses of the reader's feeds and website tabs, where some feeds carry a personal key of yours.

A file can come from anywhere, so the launcher takes it only when an app hands it over with access
granted, never as a `file:` path or from a web page. A file that overdoes it — a value longer than
its field allows, JSON nested absurdly deep — is refused with the field named. The preview lists
what every tile will **do**: each action with its real target — an app screen with its package and
class, a shortcut with its id, a Home Assistant call with its service, its target and every `*_id`
in its data, and a link with the app and the address it opens, its type, the first few values it
passes to the app and the names of the rest — with a link or an app screen the launcher would refuse
marked as such, and a link whose web address could open another site than it shows saying so. Text
from the file is shown on one line, with line breaks and runs of spaces turned into one space and
the invisible characters that could reorder or hide it dropped. A Home Assistant call that will run
without a confirmation prompt is marked in red, because the file decides that, and so is a *TV
remote* on a phone without the Google TV app.

### The scenario file

Every file is plain JSON in one format, `schemaVersion 1` — the same for a backup, a shared scenario
and the examples in [`fixtures/scenarios/`](fixtures/scenarios/), so a file can also be written or
edited by hand. The format, with every condition, content and action, and the checks an import runs,
is described in [docs/scenario-format.md](docs/scenario-format.md). The same format describes the
[scenes](#scenes) of the TV launcher; a phone leaves the scenes in a file out of its import and says
how many it left.

---

## Permissions

Setup asks for nothing. Every permission is requested **just in time** — when you set up the thing
that needs it — and never before the launcher has said what it reads and what for: next to the
button that asks, or in a short dialog with **Allow** (or a button to the settings screen it needs)
and **Not now**. *Not now* leaves that feature off and does not ask again until you reach for it
again. Nothing leaves the phone except the calls to your own Home Assistant, what the Mac bridge
sends to your own paired Mac, what the TV screen sends to your own paired TVs, what the reader
fetches from the feeds and websites you add to it, the Safe Browsing checks WebView makes with
Google while a website tab is in use ([PRIVACY.md](PRIVACY.md) lists what each carries) and what you
hand to another app yourself — a shared scenario, an exported file, the description for an AI chat.

Some access has no dialog at all — notification access, Do Not Disturb access, location services —
only a screen in the system settings. Wherever Cue: React & Act finds such access missing, it offers
that screen, so you never have to hunt for it. On a phone without such a screen (Android Go leaves
some out), a message says so and only the feature that needs it stays off.

**Saying no never blocks the launcher.** A denial switches off exactly the feature that depends on
it; everything else keeps working. You can change your mind in the system settings later, and the
launcher picks it up the next time you return to the home screen.

| Permission | Asked when | Without it |
|---|---|---|
| **Bluetooth** | you set up a *Bluetooth connected* or *Bluetooth disconnected* condition, or a tile that ends when a Bluetooth device disconnects | those conditions cannot be read, so their scenarios never show, and such an end never comes |
| **Nearby devices** (the same permission as *Bluetooth*) | you find your Mac for the [Mac bridge](#pairing) — usually granted right in the dialog that finds it, otherwise by a button on the same screen | a notification closed or answered on the Mac, and text copied there, reach the phone only while you are in the launcher. Notifications still appear on the Mac, and the rest of the bridge works, but only where the phone and the Mac share a Wi-Fi |
| **Location** | you pick a specific Wi-Fi network in a condition, fill in *Home Wi-Fi* for Home Assistant, or first tap a tile that remembers a place (that one needs the precise location) | Android will not reveal the network name, so conditions for a named Wi-Fi never hold; *any Wi-Fi* keeps working. For Home Assistant the launcher falls back to asking whether the paired instance answers on this network; without a paired instance it cannot tell you are home, so an `http://` home address is never used. A tile that remembers a place remembers nothing until the precise location is granted; with only the approximate one allowed, its tap asks for the switch to precise |
| **Location on the watch** | you first tap *Remember the place* on the watch, which explains why before Android asks; it needs the precise location | the watch says *Without location, Cue: can't remember the place* and remembers nothing; once refused for good, or with only the approximate location allowed, it offers the watch's settings instead. A place can still be remembered on the phone, and everything else on the watch works. With the watch's location switched off it says *Location is off on this watch* |
| **Location services** (a system switch, not a permission) | same as above | the network name cannot be read and a place cannot be remembered; such a tile opens the location settings |
| **Calendar** | you add a *Calendar event* condition or the calendar widget, tap a calendar widget without access, or choose its calendars | the condition cannot be evaluated, and the calendar widget shows *Tap to allow*: a tap asks for the access instead of running its action |
| **Contacts** | you switch on contact search in the drawer (off by default) | the drawer searches apps only |
| **Notification access** | you add a *Notification from an app*, *Notification ended* or *Something is playing* condition or a tile that ends when a notification arrives, put the media widget in a tile, tap a media widget without access, switch on notification count badges, or pair a Mac (the Mac bridge screen offers it) | those conditions never fire, a tile waiting for a notification stays until its limit or until you close it, icons carry no badges, and the media widget says it has no access, with its buttons greyed out. A sample notification for pulling a value can still be typed by hand. The Mac shows none of the phone's notifications. Home Assistant events are not affected |
| **Do Not Disturb access** | you pick *Turn Do Not Disturb on* or *off* in the builder, or tap a tile whose sound action was refused for it | that action explains what is missing and offers the settings screen; the other actions on the same tile still run |
| **Default home app** (a role, not a permission) | never — you choose it at the first start or in the system settings | Android lets only the current home app read app shortcuts, so those sections of the action sheet stay empty with a note, and long-pressing an icon offers no shortcuts. Everything else works |
| **Local network** | your Home Assistant address is a local one and you did not pick the instance in *Find my Home Assistant*, you pair a Mac, or you open [TVs](#tvs) | since Android 17 a local address cannot be reached without it: everything goes to the away address, and the launcher says why. Picking the instance in the system picker needs no permission. A Nabu Casa or other public address is unaffected. The Mac bridge cannot pair; a paired phone reaches the Mac over Bluetooth only, and the bridge screen says why when that does not work either. A TV can be neither paired nor reached; edits to a paired one wait on the phone. The reader never asks for it: a website tab on a local address loads only once it was allowed for one of these |
| **Camera** | you tap *Scan the code* while adding a [TV](#tvs) | the TV's code is typed in instead, which pairs the same way |
| **Internet** | never — granted at install, no dialog | used only to talk to Home Assistant, to your paired Mac and to your paired TVs, and by the reader for the feeds and websites you add. Without an address and a sign-in, Home Assistant actions and states do not work; events still do, since they do not use it |

No permission is needed for the launcher itself, the static area, the app search, app widgets, the
next alarm on the clock, or for the time, alarm, charging, headphones and ringer conditions, nor for
creating scenarios in an AI chat, for the [vault](#vault), which reads only the one file you pick in
Android's file picker, or for the reader, [Cue: Feed & Follow](#cue-feed--follow). Three more are
granted at install without a dialog: **biometric prompt** (to ask the system for a confirmation and
get back only yes or no, and to let the vault's key out of Android's Keystore), **network state**
(to know which network the phone is on) and **expand status bar** (for the swipe that opens the
notifications). The Mac bridge adds three of the same kind, which let Android watch for the paired
Mac and let the launcher work with it in the background while it is near; none of them does anything
until a Mac is paired.

Creating scenarios in an AI chat needs only two entries in the manifest: one that lets the launcher
see which apps can be the default assistant, next to the Gemini app the drawer's *Ask AI* row
already names, and a file provider that is not exported — it serves the one description file, and
only to the app a send grants a one-off read of it.

---

## Battery and background

While you are not looking at it, Cue: React & Act does only what cannot wait. The scenario engine,
the conditions, the widgets, the calendar and media readers and the Home Assistant connection run
only while the home screen is on screen; whatever changed in the meantime — an app installed, a
state that flipped — is caught up the moment you come back.

What still reaches the launcher in the background are the events a trigger cannot learn about later:

- a Bluetooth device disconnecting, and the next alarm changing — each switched off in the system
  while no scenario starts or ends on it and no tile on the home screen waits for it to end;
- an event from your Home Assistant;
- Android reporting that the launcher's own *Do Not Disturb (Cue:)* mode was switched off;
- notifications, while a scenario starts on one, a tile waits for one to end it, or the badges need
  them — and only then is the notification listener connected at all.

Each is handled in one short step that measures only the state the fired scenario reads, and the
launcher goes back to sleep. That measurement stays subscribed for five seconds after the last
event, so a notification that updates every second does not query everything again each time. A Home
Assistant state the scenario depends on is read in that step too — only the entities it names,
giving up after three seconds, without opening a connection that stays. Your location is never
followed: a place is looked for only after your tap, for at most 30 seconds, while you are looking.

The [Mac bridge](#mac-bridge), once paired, is the one part that stays longer. While your Mac is in
range, Android itself keeps the launcher's bridge running: it holds a quiet Bluetooth connection to
the Mac, passes the phone's notifications to it, and takes closings, replies, copied text and
whether the Mac's screen is locked from it. Android starts and ends that time as the Mac comes and
goes. While the Mac is away nothing of the bridge runs, except that, if Android has not ended that
time yet, the bridge still waits for the phone's Bluetooth to be switched off or on, which costs
nothing until it happens.

The [vault](#vault) adds no background work: its automatic lock keeps a timer only while the home
screen or the launcher's settings are on screen, and otherwise is checked only when you come back to
the home screen or an app reaches into the vault. While it is unlocked, Android wakes the launcher
when the file manager or a file picker shows the vault or opens a file from it, and only then.
Locked, or never set up, the vault is switched off, and Android does not even list it.

The reader, [Cue: Feed & Follow](#cue-feed--follow), adds no background work either. It loads only
while it is on the screen and keeps nothing open once you leave it; after a website tab, it closes
completely a few seconds later. Away from its screen it wakes only for a moment, when a backup is
made or restored and when you switch it off.

[TVs](#tvs) add nothing in the background either: the phone talks to a TV only while you have the
TVs screen open, and closes the connection as soon as you leave it; edits wait on the phone until
you open it again.

A **watch** with the watch app of Cue: React & Act adds a little, and only while it is connected to
the phone. Whatever changes what the watch shows — one of the events above, a tile you close on the
phone, your Mac coming or going — is sent to the watch as the last part of that same short step, and
the home screen sends it again each time you come back to it, which also keeps the watch's 48 hours
ahead current. Three states the watch shows reach no other part of the launcher in the background,
so for them the phone wakes only while the watch is connected and a scenario on the watch reads
them:

- a Bluetooth device connecting or disconnecting, for **Bluetooth connected** — only the devices
  those scenarios name, or any device while one of them names none;
- Do Not Disturb turning on or off, for which the notification listener stays connected;
- a change in your calendar, for **Calendar event**.

Each needs the permission its condition needs, and each is switched off in the system as soon as the
phone finds the watch gone or its app removed, the permission taken away, or no scenario on the
watch reads it any more — or you [remove the watch](#removing-the-watch). The home screen looks for
the watch only while a scenario on the watch needs one of them, and at most every 15 minutes, and
switches them on again when it finds the watch back; so does opening the app on the watch. When the
watch app checks on its phone, asks for what to show, sends a tap or, while it is open, asks for the
Home Assistant states it shows, the phone answers in one short step and goes back to sleep. A phone
without such a watch never wakes for any of it. What the watch app does on the watch itself is under
[Battery on the watch](#battery-on-the-watch).

Android's battery screen can still list **background** time for Cue: React & Act in two cases,
neither of which costs anything by itself: the time the screen is off counts as background use of
whatever was on screen when it went dark, so locking the phone on the home screen adds to it for any
launcher; and while the notification listener is connected, Android counts the whole time as a
running service, though the process sleeps between notifications — just like the launcher that comes
with the phone, which keeps one connected for its notification dots.
`adb shell dumpsys batterystats app.cue.launcher` shows where the time actually goes.

---

## Privacy and security

- [PRIVACY.md](PRIVACY.md) is the privacy policy: what the app reads, what it stores on the phone,
  and the only places it sends anything to — your own Home Assistant, your own paired Mac, your own
  paired TVs, your own paired watch and the feeds and websites you add to the reader, Cue: Feed &
  Follow.
- [SECURITY.md](SECURITY.md) explains how to report a vulnerability privately and sums up what the
  launcher protects against and what it does not. Please do not report a vulnerability in a public
  issue.
- [docs/security.md](docs/security.md) is the maintainer's own security review: for each area the
  mechanism that protects it, the risks it accepts and why, and the tests that hold each claim.
- The Mac app of the [Mac bridge](#mac-bridge) has its own privacy policy and security documents in
  its repository, [cue-bridge](https://github.com/jaroslav-sazma/cue-bridge), and so has the Mac app
  of the [vault](#vault), Cue Vault, in [cue-vault](https://github.com/jaroslav-sazma/cue-vault).

---

# The project

## Download and install

**Requirements.** A phone with **Android 17 or newer**. Older versions cannot install
Cue: React & Act — there is no build for them and none is planned. It is made for phones: the home
screen is locked to portrait and the app requires telephony hardware, so tablets, TVs and
Chromebooks are excluded. For a TV, Cue: React & Act comes as a separate launcher under the same
listing; see [On a TV](#on-a-tv). For a watch with **Wear OS 7 or newer**, a watch app joins the
phone launcher under the same listing; see [Install on a watch](#install-on-a-watch).

**Google Play.** Cue: React & Act is in a closed test that anyone can join: first the
[testers group](https://groups.google.com/g/cue-launcher-testers), then the
[opt-in](https://play.google.com/apps/testing/app.cue.launcher), both with the Google account of
the phone, and then install it from Play. Google makes a new app public only after 12 testers have
stayed in its test for 14 days, so joining helps it get there. The Play copy is signed with the same
key as the APKs here, so either updates the other.

**GitHub Releases.** Every [release](https://github.com/jaroslav-sazma/cue-launcher/releases) has
the signed APKs attached — the phone's, the TV's and, from the release that brings the watch app,
the watch's — each with its SHA-256 checksum. Download the phone APK on the phone, open it and allow
the installation when Android asks. Then make Cue: React & Act the default home app when it offers
to, or later in *Settings → Apps → Default apps → Home app*.

**Updates.** A newer APK installs over the old one and keeps all its data. Cue: React & Act does not
check for updates itself — it connects to nothing but your own Home Assistant and Mac, what you add
to the reader and, while a website tab is in use, Google's Safe Browsing — so install the next
release by hand or let an app such as [Obtainium](https://obtainium.imranr.dev/) watch the GitHub
releases for you.

**The Mac apps.** Cue: Relay & Reply, the Mac's half of the [Mac bridge](#mac-bridge), is published
in its own repository: get it from its
[releases](https://github.com/jaroslav-sazma/cue-bridge/releases), and see its
[README](https://github.com/jaroslav-sazma/cue-bridge#installing) for how to install it.
Cue: Vault & View (for Google Drive), the Mac's half of the [vault](#vault), has a repository of its
own too: get it from its [releases](https://github.com/jaroslav-sazma/cue-vault/releases), and see
its [README](https://github.com/jaroslav-sazma/cue-vault#installing) for how to install it.

### Verifying a download

Every APK attached to a release here is signed with this certificate, and so will be the copy on
Google Play:

```
CN=Jaroslav Sazma, C=CZ
SHA-256: D4:CC:29:13:A9:66:9A:7F:49:CB:B4:6A:B0:EC:CF:B6:83:F1:A0:1A:AB:9D:45:31:79:D3:9F:12:B9:3C:8C:24
```

`apksigner verify --print-certs cue-launcher-<version>.apk` (from the Android SDK build-tools)
prints it for a downloaded APK, as the same digest in lower case without colons:

```
Signer #1 certificate SHA-256 digest: d4cc2913a9669a7f49cbb46ab0eccfb683f1a01aab9d453179d39f12b93c8c24
```

The `.sha256` file next to the APK in the release checks that the download itself is intact. An APK
whose certificate differs did not come from this project, and Android refuses to install it over a
genuine copy anyway.

---

## Roadmap

None of what is listed under v2 and v3 is a promise. It is where the design work ended up, written
down so it does not have to be worked out again.

### v1 — shipped (this repository)

- The dynamic area with its priority queues, overflow stacks, the dynamic folder and fixed
  positions; the static area, the dock, the widget page and the drawer.
- Home Assistant: discovery, sign-in or token, events through the companion app with a blueprint
  uploaded from the launcher, live entity states.
- Scenarios worked out in an AI chat and checked by the launcher; export and import of single
  scenarios, sets and whole configurations.
- The Mac bridge: notifications, clipboard, Send to Mac and locking the Mac, with the Mac app in its
  own repository, [cue-bridge](https://github.com/jaroslav-sazma/cue-bridge).
- The vault: an encrypted file of your own on Google Drive, opened read-only on the phone with the
  fingerprint or the screen lock and shown in the file manager, locked again by itself, with the Mac
  app in its own repository, [cue-vault](https://github.com/jaroslav-sazma/cue-vault).
- Cue: Feed & Follow, the reader: the articles of your RSS and Atom feeds in one list, opened in
  your browser, and websites in tabs of their own, loaded only while you look, with OPML import and
  export.
- The TV launcher, described under [On a TV](#on-a-tv), with its [scenes](#scenes) and their editor
  on the phone under [TVs](#tvs).
- The watch app: the Cue: widget and the list of scenarios on a Wear OS watch, taps run on the
  phone, Home Assistant states kept current in the app, the place remembered from the wrist and the
  Cue: Watch face — see [On a watch](#on-a-watch).

### v2

- **Overlay tiles and collapse-to-chip.** The fourth size renders over the whole home screen
  (blurred backdrop, one-gesture dismiss, optional timeout) and collapses into a maximum-priority
  1×1 chip that reopens it. The size already exists in the format and is rejected on import with a
  clear message; this fills it in.
- **Camera stream as a launcher widget**, primarily through Home Assistant: **WebRTC via go2rtc** in
  a WebView authenticated by the connection the launcher already has — no second login, low latency.
  For cameras without go2rtc, HA's HLS proxy (`camera_proxy_stream`) or a periodic snapshot
  (`camera_proxy`) tapping through to the full stream. Foreground only, hardware decoding, and a
  static snapshot instead of a stream when Data Saver is on. This is what completes the doorbell
  scenario.
- **A broader deep-link recipe catalog.** The mechanism is in v1: per-app links kept as data in
  [`app/src/main/assets/deeplink_recipes.json`](app/src/main/assets/deeplink_recipes.json) and
  offered among an app's links in the action sheet, but only when the app on that phone actually
  handles them. It holds three recipes so far; what is missing is enough of them that the "Custom
  link (URI)" action stops being for power users only.
- **A scenario gallery** — ready-made scenarios importable with one tap.

### v3

- **Community scenario sharing** — "HACS for a launcher". The format is already the whole mechanism;
  what is missing is a repository and an in-app browser for it. It is also the realistic
  distribution channel: a shared scenario is the reason the next person installs the launcher.
- **The "Ask AI" drawer row** going from a plain `ACTION_SEND` hand-off to something integrated.
- **A `SYSTEM_ALERT_WINDOW` overlay** so an event can show up outside the launcher itself.
- **A handoff tile** ("continue from the tablet") and a **plugin SDK**.

---

## Contributing

Bug reports, translations and pull requests are welcome. [CONTRIBUTING.md](CONTRIBUTING.md) covers
building the app, the rules the code follows, the checks CI runs and how to report a bug or a
security issue. To report a bug from the phone, *Launcher settings → Scenarios → ⋮ → About → Report
a bug* opens a new GitHub issue in your browser with the phone model, the Android build and the app
version already filled in. The app sends nothing itself — those three values travel in the address
of the page, so GitHub sees them once the page opens, and the issue is only filed when you submit it
there. A bug in a Mac app goes to the issues of its own repository —
[cue-bridge](https://github.com/jaroslav-sazma/cue-bridge/issues) for the Mac bridge,
[cue-vault](https://github.com/jaroslav-sazma/cue-vault/issues) for the vault — whose README says
how to find the app's version.

Cue: React & Act is designed, directed and tested by its maintainer, with AI coding assistants
contributing to the code.

---

## License

Cue: React & Act is free software: you can redistribute it and/or modify it under the terms of the
GNU General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version (SPDX: `GPL-3.0-or-later`). The full text is in
[`LICENSE`](LICENSE).

[`NOTICE`](NOTICE) adds two terms that section 7 of the GPL allows: a modified version has to be
marked as different from the original, for example with its own name and application ID, and **the
GPL grants no trademark rights to the names "Cue:" and "Cue: React & Act" or to the Cue: icon and
logo**. It also gives one additional permission: the phone and watch apps may be combined with
Google Play services' libraries for the connection between the two, which are not under the GPL.
`NOTICE` also lists the third-party material the app bundles, such as the Material Design Icons font
by Pictogrammers; their license texts are in [`LICENSES/`](LICENSES/), and the phone and TV
launchers show all of them too (on the phone *Launcher settings → Scenarios → ⋮ → About →
Open-source licenses*, on the TV *Settings → Open-source licenses*); the watch app carries the texts
in its APK.

This is an independent project, not affiliated with, endorsed by, or sponsored by Home Assistant,
Nabu Casa, Google or Apple. Google, Android, Google TV, Wear OS and Google Play are trademarks of
Google LLC; Apple and Mac are trademarks of Apple Inc.; Home Assistant and Nabu Casa are trademarks
of their respective owners.

Some parts are not under the GPL: the Mac bridge's protocol,
[`docs/bridge-protocol.md`](docs/bridge-protocol.md), and its test vectors in
[`fixtures/bridge/`](fixtures/bridge/), and the vault's file format,
[`docs/vault-format.md`](docs/vault-format.md), its recovery script
[`scripts/cuevault.py`](scripts/cuevault.py) with
[`scripts/cuevault-requirements.txt`](scripts/cuevault-requirements.txt), and its test vectors in
[`fixtures/vault/`](fixtures/vault/) are dedicated to the public domain under CC0 1.0
([`LICENSES/CC0-1.0.txt`](LICENSES/CC0-1.0.txt)), so that anyone can write a bridge for another
computer, Linux or Windows say, or open a vault anywhere, under any license they like.

Use it, fork it, build on it; the copyleft is there so it cannot be closed up and resold. If the
project ever stops moving, the repository is enough for anyone to pick it up.
