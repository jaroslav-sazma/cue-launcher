# Privacy Policy — Cue: React & Act

*Last updated: 2026-12-24. Applies to the Android app `app.cue.launcher`, on phones, on Wear OS
watches and on TVs, developed by Jaroslav Sazma ([contact](#contact)).*

**Cue: React & Act itself sends nothing to its developer or to any third party.** The app has no
telemetry, no analytics, no ads, no crash reporting and no accounts. Everything it reads is
processed on your device. The only data the app sends goes to your own Home Assistant, if you set
one up, to your own Mac, if you pair one through the optional Mac bridge, to your own TV, if you
manage one from the phone, to your own watch, if you pair one with Cue: React & Act on it, and to
the feeds and websites you add to its feed reader, Cue: Feed & Follow, if you turn it on; on a TV,
to the streaming catalogue you ask with a key of your own, if you turn News on, and to the servers
the pictures in its rows come from. All of it is listed below; the reader under
[The reader](#the-reader), the watch under [A Wear OS watch](#a-wear-os-watch), the TV under
[On a TV](#on-a-tv).

## On-device processing

To evaluate the rules you create, the app can — each only after you grant the permission — read
Bluetooth connection state, the Wi-Fi network name, the local network (to find the Home Assistant
instance you pick and to tell whether you are at home), calendar events and the list of your
calendars (so you can pick which ones the calendar widget reads), contacts (for the drawer's contact
search), notifications (for notification triggers, including the end of one, for showing you an
app's current notifications as a sample when you build a rule that pulls a value out of them, and,
if you switch them on, the count badges on app icons), what the music player you picked for the
media widget is playing — title, artist, cover — so the widget can show and control it, and the
phone's location at the moment you tap a tile that remembers a place (or the watch's, for a tap on
the watch, below). This information is used solely to decide which tiles to show, what to display on
them and which icons carry a badge, and to open a remembered place in your maps app when you ask for
it. The location is looked for only after such a tap, for at most 30 seconds while the screen that
asked is open, never in the background and never followed. A sample notification is held only while
the rule's form is open and is never saved; the rule keeps only the word or two it looks for, never
anything from the notification's title, where a sender's name usually is. Denying a permission only
disables the feature that needs it.

To scan a TV's pairing code the app uses the camera, after you allow it, and only while the
scanner is on screen: each frame is searched for the code on the phone and dropped, and nothing of
it is saved or sent; only the text of the code found is kept, to pair.

If you mark a Home Assistant action as needing confirmation, the app asks Android's biometric prompt
and receives only whether the check passed. Unlocking the vault goes through the same prompt, which
lets the vault's key out of the Android Keystore for that one unlock. No fingerprint, face or
screen-lock data ever reaches the app.

## Creating scenarios in an AI chat

This is optional, marked experimental and off by default: it takes switching on *Create scenarios in
an AI chat* in *Launcher settings → Appearance & features*. When you then choose *Create in an AI
chat*, nothing is sent yet: you first tick what the description may include. The app then assembles,
on the phone, a description of its scenario format and of this phone. It always holds the installed
apps with their screens and links, and the widgets they offer — all defined by the apps themselves.
Only where you leave them ticked does it hold the shortcuts your apps publish, which include
shortcuts to contacts and conversations and may carry contacts' names, together with the
capabilities that come with them; the names and addresses of paired Bluetooth devices, offered only
while the app has the Bluetooth permission; and your Home Assistant entities and the services your
instance offers, offered only once you set one up. What you untick, and what is not offered, is not
read at all for the description. The app hands the description to an app your phone chooses through
Android's sharing, or, if you ask, saves it as a file where you choose. For it, Cue: React & Act
itself contacts nothing but your own Home Assistant, if you set one up and leave it ticked, to read
its entity and service lists, and sends nothing anywhere. A scenario you paste back is checked
against all of it, unticked parts included: on the phone, asking nothing but your own Home
Assistant, if you set one up. It becomes one of your scenarios only if you save it in the builder.

## The Mac bridge

The Mac bridge is optional and off by default. When you turn it on and pair the phone with
Cue: Relay & Reply on your own Mac, Cue: React & Act sends to that one Mac, and to nothing else:

- the notifications on the phone that the bridge shows on the Mac — the app's name, package name and
  icon, the title and text, the time, the conversation it belongs to and whether it can be answered,
  and whether the phone was in Do Not Disturb when it sent it — and the moment each one goes away.
  Silent, ongoing and media notifications and the app's own are not sent, nor are those of apps you
  keep off the Mac or those your lock screen does not show; one whose content your lock screen hides
  goes the way the lock screen shows it, without that content;
- for each reply you type on the Mac, whether the phone could hand it to the app;
- text you send with *Send to Mac*. Text you copy on the phone is never sent by itself;
- whether *Clipboard from the Mac* is on, so that the Mac sends no copied text while it is off;
- a request to lock the Mac's screen, each time you run *Lock the Mac* yourself — with a tap on a
  tile, a swipe or anywhere else you put it — and never by itself.

From the Mac it receives which notifications you closed there, the replies you typed, which it hands
to the notification's own app, text you copied on the Mac, which it puts on the phone's clipboard
while *Clipboard from the Mac* is on, and whether the Mac's screen is locked, which the phone keeps
in memory only while the Mac is in range; the Mac sends no copied text while
*Send Clipboard to Phone* is off in its Settings. Text that arrives while the phone is locked waits
in memory until you unlock it, and is dropped then if it was copied longer ago than the limit you
set; it is also dropped about a minute after the phone leaves the Mac's range.

The phone and the Mac talk to each other directly, over your local network and over Bluetooth;
nothing passes through a server or the internet. When you pair them, each device learns the other's
key: you confirm the pairing by typing the six-digit code the phone shows into the Mac, and both
devices then show the Mac's certificate so you can compare it. From then on every connection is
mutually authenticated and end-to-end encrypted, and the phone talks to no other device in the
bridge's name. Apart from a few seconds' look on the local network while you pair, the phone does
not search for the Mac: Android watches for the paired Mac's Bluetooth signal on the app's behalf.
On the Mac, notifications appear in Notification Center and copied text on its clipboard. So that
macOS can show a notification as a message from a person, the Mac app also hands macOS's Siri &
Suggestions on that Mac the sender's name (the notification's title), the app's name, package name
and icon and an identifier of the conversation — never the text; this stays on the Mac and is
removed when you unpair there. The Mac app passes nothing on to anyone else; what it stores is
described in its own
[privacy policy](https://github.com/jaroslav-sazma/cue-bridge/blob/main/PRIVACY.md).

## Managing a TV

On the phone, *TVs* in the launcher settings manages Cue: React & Act on your TVs, and only once you
pair one by scanning or typing in the code it shows. The phone then connects to that TV directly
over your home network — never through the internet or the developer — and only while the *TVs*
screen is open: when it opens, when you tap *Sync* or *Save to TV*, or when you switch a scene, and
never in the background. Over that connection the phone receives what the TV describes under
[On a TV](#on-a-tv) — the profile's configuration, the TV's and the profile's names, the list of the
TV's apps with their names, and the genres and countries News can use — and sends back your changes
to that configuration, a scene you switch on or off, and the News key if you enter it, together with
the phone's device name, which the TV lists among its paired phones. Everything on the connection is
encrypted with keys only the two devices hold. If the TV is not at its last address, the phone
looks for it on the home network for a few seconds by the service it announces.

## A Wear OS watch

Cue: React & Act also comes as an app for Wear OS watches. It works only together with the app on
the phone the watch is paired with and evaluates nothing itself: what it shows comes from the phone,
and what you tap on it goes back to the phone. The two exchange the version of each app, so that
each can tell whether the other has Cue: React & Act installed and up to date, and, once you have
scenarios that show on the watch, what the watch is to show: for each such scenario its name, the
texts of its tile — with what the event that started it brought, such as a notification's title and
text, and a dash in place of a Home Assistant state — the labels of its buttons, the names of their
icons, whether each button runs on the phone or opens an app or a link on the watch and which, and
the times from and until which the tile shows. A notification's title and text go to the watch this
way whatever the phone's lock screen hides of them and whether or not Wear OS passes that app's
notifications to the watch: what reaches the watch is what the scenarios you put on it show, so
choose them with that in mind. If a button shows a place you saved, its coordinates go with it, and
only as part of that tile: they leave the watch with the tile, when the place's scenario ends or you
close it — with the phone out of reach, once the watch hears from it again, and at the latest after
the 48 hours the watch is told ahead. The phone sends this whenever it changes and while the watch
app is open, and only to the paired watch; a phone without a watch with the app sends nothing. Of
the exchange the phone remembers that a watch with the app has answered once, so that the scenario
builder offers the watch, a fingerprint of what it last sent, so that it does not send the same
again, and when you last closed each tile, so that a closed tile does not come back on the watch; it
forgets those closings after nine days. *Remove watch* on its Watch screen forgets all three at
once, deletes the scenarios that show only on the watch and leaves the ones that show on both on the
phone alone.

The phone and the watch talk through the Wear OS Data Layer of Google Play services, the channel
Wear OS gives apps for this, and only with each other: the Data Layer connects only the same app,
signed with the same key, on the phone and on the watches paired with it. Google Play services
carries the messages over Bluetooth and, when the watch is not connected to the phone over
Bluetooth, may carry them over Wi-Fi or relay them through Google's servers; that transport is
Google's, under Google's own privacy policy. Google Play services keeps the last content the phone
sent on both devices until the next replaces it, or until *Remove watch* deletes it, which clears it
on the watch too. The watch app contacts nothing else and keeps only the last content the phone
sent, so that it can show it without the phone, what it last learnt about the phone's app — whether
it is installed and whether its version fits the watch app's — so that the widget can say so without
asking again, and whether you have refused its precise location, so that it offers the watch's
settings rather than ask in vain. *Install on watch* asks the watch to open the Play Store there, or
opens it on the phone instead.

A tap on the watch sends the phone only which scenario and which button you tapped, a short
fingerprint of that button as the phone drew it (made from its label and actions, so the phone can
tell it changed), and whether you confirmed it on the watch; the phone runs what its own scenario
has there and answers whether it worked. Nothing is queued: with the phone out of reach the tap is
simply refused. A button that opens something on the phone's screen first gets a single-use link
from the phone, a random code that the phone keeps in memory for at most a minute and that names
nothing; the watch hands it to the phone's Wear OS companion app, which opens it on the phone. An
app or a link the watch can open itself opens on the watch, and nothing about it reaches the phone.
*Remember the place* tapped on the watch looks for the watch's location after that tap, for at most
30 seconds and only while its screen is in front: the watch first asks the phone whether a scenario
waits for a place, asks for its precise location permission if it does not have it yet, with the
reason shown first, and then sends the phone the most precise position it found — latitude,
longitude, its accuracy and when it was taken — over the same Data Layer, together with which button
you tapped. The phone saves it as it saves a place read on the phone, in the scenario the save
starts, and the watch keeps nothing of it but the tile that then shows the place. It asks both Wear
OS's location, which may come from the phone while the watch is connected to it, and the watch's own
GPS. Denying the permission on the watch only stops remembering the place from the watch; everything
else works. A button whose other actions need the phone's screen still asks you to do it in Cue: on
the phone.

While the watch app is open, the watch's screen is on and a scenario on the screen shows a Home
Assistant state — a value in its text, or a button that follows its entity — the app asks the phone
for the states of the scenarios on the screen every 3 seconds, less often while they stay the same
(every 6, then every 12 seconds), and every second for 10 seconds after you tap such a scenario. The
question names only the scenarios and the fingerprints of their buttons. The phone reads the states
from your Home Assistant, as it does for its own tiles, and answers with them: each state, the name
of the icon it draws, whether it is active or Home Assistant has no state for it, and the scenario's
texts and labels with the values filled in. The watch keeps the answer in memory only, shows it for
at most 19 seconds after it arrives, and forgets it when the screen goes off or you leave the app;
the watch app never contacts Home Assistant itself, and while it is closed or its screen is off
nothing is asked.

The watch face the watch app brings, Cue: Watch, is a package of images and text with no code at
all: Wear OS draws it and fills in the time, the date, the battery level, the step count, the heart
rate and the weather the watch already has. The face only shows them; it stores nothing, sends
nothing and contacts nothing.

## The vault

The vault is optional, and nothing of it runs until you set it up. Its file is the one the Mac app
Cue: Vault & View (for Google Drive), Cue Vault for short, creates on your Mac, encrypted there with
your master password and synced by Google Drive. Cue: React & Act reads that one file, read-only,
through Android's document access: you pick it in the system's file picker, and the Google Drive app
hands it over. The app itself never contacts Google or any other server for it; downloading the file
is the Google Drive app's work, under Google's own privacy policy. What Cue Vault keeps on the Mac
is described in its own
[privacy policy](https://github.com/jaroslav-sazma/cue-vault/blob/main/PRIVACY.md).

The vault is decrypted on the phone, in memory and a piece at a time as you open its files: nothing
decrypted is ever written to the phone's storage. Only the file itself, still encrypted, is copied
into the launcher's private storage, which is never backed up, for as long as the vault is unlocked;
locking the vault, its automatic lock or a restart of the phone or the launcher deletes that copy
and drops what was decrypted. While it is unlocked, its files are offered read-only to the system
file manager and to the file pickers of other apps; an app receives a file only when you pick it for
that app, and can read it only until the vault locks; what that app then does with it is up to that
app. Nothing of the vault leaves the phone through Cue: React & Act.

## The reader

The reader, Cue: Feed & Follow, is optional and off until you turn on *Cue: Feed & Follow* in
*Launcher settings → Appearance & features*. It then talks directly, from the phone, to the servers
you chose, and to no server of the developer's:

- **Feeds.** Only while the reader is on the screen — when you open it after a while away, pull its
  list down or add a source — it fetches each feed you added, and, to show a source's or a tab's
  icon and name, the head of the website's page and its icon. It fetches an article's picture when
  the article's card comes on the screen. Each request goes over HTTPS straight to the address you
  added or the feed names, never to a private or local address; like any browser, it shows that
  server the phone's IP address and a `User-Agent` naming the app and its version, and sends no
  cookie. The only other thing it sends back is what the server itself gave it last time — the
  `ETag` and `Last-Modified` values of a feed or an icon — so the server can answer that nothing
  changed.
- **Articles.** An article you tap opens in your default browser, in a Custom Tab, so the browser
  fetches it and its own privacy policy applies. Share and Copy link hand the article's address and
  title to the app or clipboard you choose.
- **Website tabs.** A website you add as a tab is loaded by the system's WebView, directly from the
  phone, the way a browser would load it: the website and whatever it embeds receive what a
  browser's visit gives them, and its cookies and storage stay on the phone, in the reader's own
  storage, apart from your browser's. Cookies of other sites embedded in a page are refused. A
  website never gets your location, camera, microphone or files, and downloads go to your browser
  only when you ask. WebView's own Safe Browsing is on: to warn you of dangerous pages it checks the
  addresses the tabs load with Google, as described in
  [Android's WebView documentation][webview-safe-browsing] and under
  [Google's privacy policy](https://policies.google.com/privacy). WebView's usage metrics, which it
  would otherwise send to Google, are switched off.

Nothing runs in the background: the reader fetches nothing while you are not looking at it. What it
keeps, and for how long, is listed under [Stored on your device](#stored-on-your-device).

## On a TV

Cue: React & Act also comes as a home screen for Google TV and Android TV, an app of its own under
the same name. It, too, has no account, collects nothing and sends nothing to its developer.
Everything below applies to each profile on the TV separately.

What it reads stays on the TV:

- **Your TV apps**, to show the dock and the Apps grid.
- **What you are watching.** Once you let it read TV listings — it asks the first time the Continue
  row needs to — it reads the titles your streaming apps put in the TV's *Watch Next* list: the
  title, the picture, how far you got and how to open it. It reads them only while its home screen
  is on the screen, and keeps nothing of them but the titles you hide from the row, each with the
  time you last watched it, so that a hidden title comes back once you watch it again; it is
  forgotten when its app drops it from the list.
- **Inputs.** Only if you turn on its Inputs row, it reads the TV's list of inputs — their names,
  kinds and whether anything is plugged in — while its home screen is on the screen, to show them as
  tiles; OK asks the TV to switch to one. Nothing of it is stored or sent anywhere.
- **Notifications.** Once you give it notification access in the TV's settings, the bell in the
  header shows the TV's notifications — the app, the title and text, the time — and lets you open or
  clear them as the TV's own notification panel would. It listens only while its home screen is on
  the screen and stops the moment you leave it. Notifications are only shown: never stored and never
  sent anywhere.
- **The YouTube videos you watch.** Only if you turn on *Turn on YouTube resume detection*, a small
  helper on the TV follows the YouTube app while it plays, whether or not the launcher is on the
  screen: what the YouTube app hands the TV's media controls — the video's title, channel, length
  and position — and, of the lines YouTube writes into the TV's system log, only those it writes as
  it moves between pages, which name the video by its YouTube id; the TV filters out YouTube's other
  lines before they reach the helper. It follows no other app's log lines and no other app's
  playback. To find YouTube's media controls it looks through those of every app playing something
  in the profile, by the apps' package names, and it notices when any app comes to the front, by the
  app's numeric id, only to know when to reach the launcher in a profile; it keeps neither. From
  what YouTube's controls and lines tell, it keeps, in the profile's own storage, an entry for each
  video you started and did not finish — its id, title, channel, length, where you stopped and when
  — to show it in the Continue row. It keeps only videos of at least two minutes that you got at
  least 30 seconds into, deletes a video once you finish it, any entry not watched for 30 days and
  all but the 30 watched last, and deletes the whole list when you switch the switch off. YouTube's
  accounts are not told apart: everyone using YouTube in one Google TV profile shares that profile's
  list. Nothing of it is sent anywhere.
- **Which app is in front, and the remote's buttons.** Only if you turn on *Turn on Cue: as the
  default home screen* and then enable its accessibility service in the TV's settings, that service
  learns which app's window comes to the front — by the app's package and window name, never what
  the window shows — and when the screensaver starts and ends, and sees each button of the remote as
  it passes. It acts on Home and on Back over the Assistant's results, lets every other button
  through untouched, cannot read the screen, presses nothing for you but Back to end the screensaver
  you press Home over, and stores and sends nothing.

On its own, the TV launcher contacts no one. Two things reach the internet, both to show you
something:

- **News and Discover**, and only if you turn them on with a key of your own for the Streaming
  Availability API by Movie of the Night, bought from them or through RapidAPI. The launcher then
  asks the API, when you save the key and again every two weeks, which countries it covers with
  which services, and then what was newly added to one country's catalogues of the streaming
  services whose apps are on the TV — of Netflix, Disney+, HBO Max, SkyShowtime, Prime Video and
  Apple TV — the country of the TV's system settings unless you choose another — in the TV's
  language where the API speaks it, English otherwise. Each request carries your key, that country,
  those services and that language, and goes over HTTPS to the provider your key belongs to and
  nowhere else. It runs once a day in the background, and when you save the key or choose another
  country, or the home screen finds nothing fetched for that country yet — a few requests each time,
  and only while a key is saved that the API has not turned down. Removing the key stops it. What
  the API keeps of your requests is a matter of Movie of the Night's, or RapidAPI's, own privacy
  policy.
- **Pictures.** The posters and stills in the rows are loaded from the addresses their source gave:
  for a title in the Continue row, wherever its streaming app points — usually that service's own
  servers, or the app itself on the TV — for News and Discover, the API's image servers, and for a
  YouTube video, YouTube's image server, `i.ytimg.com`, asked for that video's thumbnail. As with
  any picture on a web page, that server sees the TV's internet address and which picture it sends.

One more connection exists only if you ask for it: **managing a profile from your phone**. Under
*Settings → Manage from phone* the TV shows a code; once Cue: React & Act on your phone has scanned
it, the phone connects to the TV directly over your home network — never through the internet or the
developer — whenever you edit that profile on it, and only while the TV's home screen is on the
screen. Over that connection the TV sends the profile's configuration — its scenes, the dock, the
accent colour, the Inputs row, the News genre and country, and whether a News key is set, never the
key itself — together with the TV's and the profile's names, the launcher's version, the list of the
TV's apps with their names, and the countries and genres News can use. The phone sends back changes
to that configuration, and the News key if you enter it on the phone, which the TV encrypts as soon
as it arrives. Everything on that connection is encrypted with keys only the two devices hold, and
the code works once. While the TV listens it announces itself on the home network by its device
name, as Cast devices do. Removing the phone on the same page ends the pairing.

Opening a title hands it to the streaming app it belongs to, with the link that app or the API gave;
a YouTube video opens in the YouTube app at the point where you stopped.

YouTube resume detection uses the TV's own USB debugging, which you turn on in its Developer
options, and so does *Allow it with USB debugging* where a TV keeps the launcher from starting by
itself: the launcher connects to it on the TV itself, never over the network, with a key it keeps in
the Android Keystore, to start its helper or to let itself start; while USB debugging is off it does
not try. While USB debugging is on, the TV also accepts debugging connections from your home network
and from other apps on the TV, but only with a key you allowed in the TV's *Allow USB debugging?*
dialog, which is why the launcher shows its key's fingerprint for you to compare.

In its private storage on the TV, never backed up and never carried over to another device, it
keeps:

- the dock and its order, the accent colour, the News default genre, the row's filter and the
  catalogue country you chose, whether the Inputs row is on, and whether you once declined access to
  TV listings;
- your Streaming Availability key, encrypted with a key in the Android Keystore;
- the scenes of the profile, and the phones you paired with it — each phone's name, the day it was
  paired and the key of the pairing, encrypted with a key in the Android Keystore — and in a child's
  profile the parent PIN, kept only as a check value made with another Keystore key;
- the titles you hid from Continue and from News;
- with YouTube resume detection on, the list of YouTube videos described above;
- whether YouTube resume detection is on and whether you confirmed the home switch's page — the home
  switch itself is the TV's own accessibility setting — the TV's start count the home service last
  ran in, and, in the TV's main profile, the launcher's own key for USB debugging, made the first
  time a page showing its fingerprint opens and kept in the Android Keystore, never exportable, with
  the time it last reached the TV's USB debugging — both deleted when you switch YouTube resume
  detection off (or, if *Allow it with USB debugging* was still waiting on them then, once it has
  got through or you switch the home switch off), and when you leave that page without Confirm, by
  Cancel, Back, Home or closing the settings, while YouTube resume detection is off and before the
  key was ever allowed;
- the News cache: what the API returned for the last 31 days — titles, descriptions, years, genres,
  picture addresses and links — the country it is for and when each service was last asked, and the
  list of countries the API covers with their services;
- the pictures it loaded, as a cache of up to 100 MB.

Removing the key stops News, Discover and the daily request; the News cache stays on the TV, unused,
until you clear the launcher's storage or uninstall it, either of which removes everything it
stored.

## Stored on your device

On a phone, the app keeps its data in its private storage (for a TV, see [On a TV](#on-a-tv)):

- your scenarios, home screen layout, settings and the list of apps you hid;
- the Bluetooth device addresses and Wi-Fi network names your scenarios refer to, and the home Wi-Fi
  names you gave for Home Assistant;
- the title and text of a notification that activated one of your scenarios, kept with the tile it
  raised until that tile ends (after 60 seconds unless the scenario sets its own duration or an
  event that ends it), and — unless the scenario waits for such an event, or a state it also checks
  holds the tile — the identifier Android gave the notification, by which the tile also ends when
  the notification goes away; for a scenario that fires when a notification ends, its last title and
  text, kept until the tile ends;
- a place you asked the app to remember — its coordinates, how precise they are and when you saved
  it — kept with the tile that shows it and deleted when that tile expires or you close it. It is
  never exported;
- per app, when you last opened it and how often you opened it from search, to order search results
  — clearable in *Launcher settings → Appearance & features*, under *Drawer*;
- the last 100 events your Home Assistant sent, with their contents — clearable on the Home
  Assistant screen;
- your Home Assistant addresses, the pairing secret, and the credential, which is encrypted with a
  key in the Android Keystore;
- the list of default icons your Home Assistant uses, read from it when a tile needs one and again
  after it updates;
- for each Home Assistant entity a tile's or a watch card's icon is drawn for, and for no other
  entity, its id with its device class and the icon set on it in Home Assistant — never its state —
  so the right icon is known before the first read lands. It belongs to the instance it was read
  from and is deleted when you remove the connection or connect another instance; an entity no
  scenario draws an icon for any more is dropped the next time the list changes;
- for the Mac bridge, the paired Mac's name, address and certificate fingerprint, and the key for
  its Bluetooth messages, encrypted with a key in the Android Keystore, where the phone's own bridge
  key is kept as well. Turning the bridge off or unpairing deletes all of it. The list of apps you
  keep off the Mac stays when you unpair and is deleted when you turn the bridge off. Notifications
  and copied text sent to the Mac are not stored on the phone;
- for each TV profile you manage, in a file of its own: the TV's and the profile's names and
  address, the key of the pairing, encrypted with a key in the Android Keystore, the last
  configuration and description the TV sent, your edits that have not reached it yet, and a News
  key you entered, encrypted the same way, until the TV has taken it. Unpairing or removing the TV
  deletes all of it, and removing the last one also the Keystore key;
- for the reader, in a database of its own: your sources — each feed's address, its name and the
  name you gave it, its website and how its last loading went — and your website tabs' addresses and
  names; the articles of your feeds, each with its title, summary, address, picture addresses — with
  a picture's size in pixels once the reader has shown it — and when you read it; the keys of the
  items the feeds listed, so a read article never comes back as new; the websites' icons; and the
  sort order, the view and the picked source you chose. A read article stays until the first loading
  after the day you read it; each source keeps at most 200 unread articles and a new one only its 20
  newest; a key goes 14 days after the feed stops listing its item; removing a source removes its
  articles and keys, except those another source lists too. The articles' pictures are cached, 24 MB
  at most, each deleted with its article;
- for the reader's website tabs, the cookies and storage of those websites — your logins and
  consents among them — and their cached pages. Removing a tab, or moving it to another website,
  deletes its website's data unless another tab is on the same website — on a phone whose WebView
  cannot delete a single website's data, it stays until *Clear website data* — and *Clear website
  data* deletes it all. Turning the reader off deletes the cached pictures and pages but keeps your
  sources, tabs, articles and the websites' logins;
- for the vault, in a file of its own: the reference to the vault file you chose, with its name and
  the time the Mac last wrote it, the automatic lock and file manager settings, and the vault's key,
  encrypted with a key in the Android Keystore that only your fingerprint, face or screen lock
  opens, together with the vault's two identifiers. *Forget vault* deletes the reference and the
  key. While the vault is unlocked, the encrypted copy of its file described above is stored as
  well, until it locks;
- the last description assembled for an AI chat, as a file in the app's cache, replaced by the next
  one, and, in the settings, what you chose to include and whether a pasted answer is still awaited.

Contacts, calendar entries and what is playing are read when needed and not stored. None of the
above is included in Android's cloud backup or carried over when you move to a new phone.

Exporting scenarios or the configuration writes a file to the place you choose. The file never
contains the Home Assistant addresses, the credential, the pairing secret or anything of the Mac
bridge, and Bluetooth addresses and Wi-Fi names in it are replaced with placeholders. It does
contain your scenarios as written — names, the apps a notification rule listens to and the text it
looks for, Home Assistant entities and the data sent with them, links, and app shortcut ids (a
messaging app's shortcut often names a contact) — and, for a whole configuration, the home screen
layout, the list of hidden apps, whether the reader is on, the addresses and names of its sources
and the addresses of its website tabs with the names you gave them — some feeds carry a personal key
in their address. It never contains the reader's articles, what you read, or the websites' logins
and data. The reader's own OPML export likewise holds the addresses and names of your sources, their
websites' addresses and the time of the export, and nothing else.

## Network

On a phone, the app's own network traffic goes only to your Home Assistant instance, to the Mac you
paired, to the TVs you manage and, from the reader, to the feeds and websites you add, and only if
you set them up; what a TV contacts is described under [On a TV](#on-a-tv), and what goes to a
paired watch travels through Google Play services as described under
[A Wear OS watch](#a-wear-os-watch). What goes to the Mac, to a TV and to what you add to the reader
is described under *The Mac bridge*, *Managing a TV* and *The reader* above; for Home Assistant:

- **Finding the instance.** When you tap *Find my Home Assistant*, Android searches the local
  network for Home Assistant instances and shows you the ones it finds; the app learns only the one
  you pick.
- **Signing in** happens in a browser tab against your own instance. The browser hands the result
  back to the app on the phone itself; it never passes through another server.
- **Using it.** The app sends the service calls you configured, reads the states of the entities
  your tiles show and your scenarios' conditions watch while the home screen is visible and, while
  you are also at home, follows those entities live. When an event — a notification, an alarm, a
  Bluetooth disconnect, a Home Assistant event — fires a scenario that also holds itself to such a
  state, the app reads the states of only the entities the fired scenarios' conditions name, once,
  and gives up after three seconds. While the watch app is open, the phone reads the states its
  cards show once each time the watch asks, every few seconds, as described under
  [A Wear OS watch](#a-wear-os-watch). While you edit a Home Assistant action or condition it also
  reads the list of your entities once, and for an action the services your instance offers — with
  their Czech names too when the app is in Czech — to offer them in the form, and for a condition
  the current state of the one entity you typed in, to show it to you as you edit; the lists stay in
  memory only while that form is open, the Czech service names, which are Home Assistant's own
  translations, for up to a day. Creating a scenario in an AI chat reads the same two lists for the
  description and to check the scenario you paste back, and keeps them in memory only while that
  screen is open, for at most two minutes. Each request carries your credential and goes only to the
  address you configured.
- **Uploading the blueprint.** When you tap *Upload the blueprint to automations*, the app writes
  its event blueprint into your instance's configuration, with your pairing secret and the phone's
  name filled in. Its file name carries a code derived from the device's Android ID by a salted
  one-way hash, so that each phone's blueprint can be told apart; the code stays the same for this
  phone and app, but the Android ID itself is not sent.
- **Ending a session.** When you replace or remove the connection, the app asks your instance to end
  the old session.

All of this travels over HTTPS, with one exception you choose yourself: the address at home may be
plain HTTP when it is a local one — a `.local` name, a name without a dot, or a private, link-local
or Tailscale IP address. The app then contacts that address only while it recognises your home
network, by a Wi-Fi name you listed or by the paired instance answering on the local network;
anywhere else it uses the address away from home, which the app accepts only as HTTPS.

No other servers are contacted by the app itself, but for the Safe Browsing checks the WebView of
the reader's website tabs makes with Google. Two rows in the app drawer can pass what you typed to
another app when you tap them: the web row opens a Google search in your browser, and the assistant
row hands the text to the Gemini app. From there, that app's own privacy policy applies. *Report a
bug* in the About sheet only opens GitHub's new-issue form in your browser, with the phone model,
the Android build and the app version in the page address: GitHub receives them when the page opens,
which happens only after you tap the button, and nothing is filed until you submit the form.
GitHub's own privacy statement applies to that page.

## Retention and deletion

All app data lives on your device. Clearing the launch history or the event log in the app deletes
them; deleting a scenario deletes what it stored. Uninstalling the app removes everything. What the
app wrote into your Home Assistant — the blueprint and the sign-in session — stays there until you
remove it in Home Assistant. Turning the Mac bridge off or unpairing deletes the pairing on the
phone; notifications already shown on the Mac stay there until you close them or unpair the Mac too.
Removing a reader source deletes its articles, and removing a website tab its website's data, as
described above; turning the reader off deletes its cache and keeps the rest. Forgetting the vault
deletes its key and the reference to its file on the phone; the file itself stays on your Google
Drive. Unpairing a TV on the phone deletes its pairing and its copy on the phone and the phone's
pairing on the TV; removing it on the phone only leaves the TV listing the phone until you remove it
there too. On a TV, removing the News key deletes the key, and switching off YouTube resume
detection deletes its list of videos and, in the main profile, the launcher's key for USB debugging;
clearing the launcher's storage or uninstalling it there removes the rest.

## Contact

Cue: React & Act is developed by Jaroslav Sazma. Questions about this policy: apps@sazmovi.cz

[webview-safe-browsing]: https://developer.android.com/develop/ui/views/layout/webapps/managing-webview#safe-browsing
