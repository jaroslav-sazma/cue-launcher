# Cue: Watch — the face's design

Cue: Watch is the watch face the watch app of Cue: React & Act installs as its default, built in
Watch Face Format 5 with no code. Everything here is the approved design in machine-readable form;
the build turns it into the face. `raw/watchface.xml` is never written by hand: the `cue.watchface`
convention plugin in `build-logic/` generates it, with the images and fonts, into
`watchface/build/generated/watchFace/`.

## The model

The face imitates a watch with several heights under its cover glass. From the top: the hands, the
ring of clear glass at the edge (r 214–228) with its inner wall, the plate of milk glass that
carries the time, the dial with its sunburst finish, and left of the plate the well, where the
readouts sit directly on the dial. All blur is baked into the PNGs; Watch Face Format has none.

`scene.json` is the source of the tree: its `active` and `ambient` lists are the layers in drawing
order. A `group` becomes a `Group`; a `mask` child makes it clip its other children
(`renderMode="MASK"`); an `image` is a `PartImage`; a `radial_shade` is a `PartDraw` filled with a
`RadialGradient` from the centre (see [The edge and the plate](#the-edge-and-the-plate)); a
`dynamic` node is something the generator builds: `digits` (four positions, each with an image per
digit it can show), `analog_clock` (the hands), `info_icons_and_texts` (the readouts) and
`date_texts`. `assets.json` holds the metrics of the digit images, the widths of the hand strips and
the icons' sizes and MDI glyphs; `layout_measured.json` the text and icon boxes measured in the
reference and their colours.

## Coordinates and rotation

Every coordinate is in display px of the 45 mm Pixel Watch 4, 456 × 456, centre (228, 228); Watch
Face Format scales the scene to any other size, 384 × 384 on 41 mm. The plate, the well, the digits,
the readouts and the date are drawn in a frame turned by the dial rotation α around the centre:
a point (u, v) of that frame lands at x = 228 + (u − 228)·cos α − (v − 228)·sin α,
y = 228 + (u − 228)·sin α + (v − 228)·cos α. Layers that carry shadows are drawn per rotation
(files ending `_r10`, `_r0`, `_rm10`, positions under `by_rotation`), since the light keeps its
direction; groups marked `"rotate_deg": "ROT"` are only turned.

## The settings

- **accent** (`ColorConfiguration`, eight options under `accent` in `scene.json`): the first colour
  tints the white of the minute and second hands, the hub and the heart icon; the second colours
  the date.
- **rotation** (`ListConfiguration`, `dial_rotation.options`): 10°, 0°, −10°, default 10°. The
  scene has one tree that reads `[CONFIGURATION.rotation]`: a group that only turns takes its angle
  from it in a `Transform`, and a node whose images or mask differ per rotation is wrapped whole in
  a `Condition` with a branch per rotation.

## The generator

`GenerateWatchFace` reads the three JSON files and writes `raw/watchface.xml`, copies every image
the XML names into `drawable-nodpi/` and the two Cue Sans fonts into `font/`. Most layers were drawn
larger than the canvas, 512 px or 640 px around it, or reach past its edge; the generator cuts such
an image to the canvas in whole pixels, every pixel kept where the scene puts it, so that nothing
the display never shows is decoded, and copies one inside a group that moves, turns or scales its
frame whole. It fails on an image the design lacks, two images of one name, an image to cut whose
PNG is not the size the scene draws it, or digits that are not tabular. The digits are tabular, so
each position stands still and its `Condition` only picks one of the images its digit can show, 0–2
for the hours' tens, 0–5 for the minutes' and 0–9 for the units; the hours come from `[HOUR_0_23]`,
which keeps them at two digits. A readout's icon sits left of its number, and the generator writes
the number's width from the font's digit advances into a `Transform` on the icon, over as many
digits as the readout can have: six for the steps, three for the heart rate and the battery. The
weather is nested the way Google's Weather sample (`WatchFaceFormat/Weather` in
[android/wear-os-samples](https://github.com/android/wear-os-samples)) nests it, and every `Compare`
reads one data source or one comparison, with the other case as its `Default`: an outer `Condition`
on `[WEATHER.IS_AVAILABLE]` alone, whose `Default` draws `--°` under a crossed-out cloud; inside it
the icon, a `Compare` per `[WEATHER.CONDITION] == n` and, where night differs, a nested one on
`[WEATHER.IS_DAY]` whose `Default` is the night icon; and the temperature, °F on
`[WEATHER.TEMPERATURE_UNIT] == 2` (Fahrenheit) and a bare ° in its `Default`, as the renders show
it. The first form chained `&&` and `!` in each `Compare` and drew the weather on the emulator, but
on a Pixel Watch 4 with Wear OS 7 both the icon and the temperature fell to their `Default` while
the watch's Weather app had data; the emulator logged no error for either form. No expression of the
face negates or chains, which `WatchFaceXmlTest` holds it to. The weather shows whenever
`[WEATHER.IS_AVAILABLE]` holds, stale data included (`[WEATHER.IS_ERROR]` is not read); `--°` under
a crossed-out cloud means the watch has no weather at all. The day of the week and the date are
string resources of the face, `weekday_1` (Sunday) to `weekday_7` and `date_1` to `date_12`, so each
language keeps its own order ("3. lis", "3 Nov"). The XML is written without indentation, which in
trees this deep made a third of the file.

One deviation from the renders, approved by the owner: the units column stands 20 px left of the
renders' u = 382, at 362, for both rows and every digit layer (fill, the ring's refracted copy,
shadow and ambient outline), set by `UNITS_SHIFT` in `Expressions.kt` while `assets.json` keeps the
measured 382. At 382 a wide units digit ran under the ring and off the round edge, so the 9 of 14:49
hardly read as a 9; the tens column and its left edge on the plate stay put. Of the candidates
checked on both emulators at 14:49, 10:08, 00:00 and 21:47 in all three rotations, −12 px still left
the 9 and the 8 cut, and −28 px made 00 and 44 overlap by 12–13 px, their ambient outlines crossing.
At −20 px a units digit reads, and only the widest pairs touch: 44 and 00 by 4–5 px, 54 by 2 and 04
by 1.

The second hand has no `Tick`, so it jumps once a second, as the design has it. Measured with
SurfaceFlinger's timestats on the emulator (`dumpsys SurfaceFlinger --timestats`), the face then
draws one frame a second; a `Tick` of 0.15 s drew about 4.8 frames a second and one of 0.07 s about
3.7, as the runtime animates the jump at 15 frames a second.

## The edge and the plate

The face stands still: nothing in it reads the motion sensor. On the watch it sits in a black bezel,
and the ring's glass and the plate are kept dark so that the face melts into it rather than ending
in a light edge, while the digits of the time show again in the ring, magnified by its glass, past a
darker band where the plate meets the ring. All of it is set in `scene.json`, which the generator
turns into alpha, a gradient and the order of the layers; the design's PNGs are as they were drawn.

- `edge_shade`, a `radial_shade` in the ring's group above its body, milk, sheen and edge, is black
  with an alpha that its `stops` give as [radius in px, alpha] pairs, linear between them: 0 up to r
  207, 0.2 at 211, 0.45 at 214, 0.85 at 218 and 1 from 222 out. It dims the plate's rim and the
  ring's inner wall only gently, and the ring's glass reads black towards the bezel. It starts
  outside the boxes of the readouts and the date, whose farthest corner lies at r 201, which
  `WatchFaceXmlTest` holds it to. Trap: the runtime ignores a `RadialGradient`'s `positions` and
  spreads its colours evenly from the centre (measured on the emulator), so the generator samples
  the stops every 2 px into 115 colours and writes the even positions the runtime uses anyway.
- The digits are drawn twice: on the plate, and as `ring_digits`, the ring's copy magnified by
  1.018, which stands above `edge_shade` at alpha 0.5. Between them the ring's inner wall shows
  without digits, the darker band that tells the ring's glass from the plate.
- `alpha` on images: the plate (`plate_*`) and its refracted copy in the ring (`ring_milk_*`) 0.4,
  so more of the dark dial shows through the milk glass; the ring's sheen 0.2 and its inner edge
  0.35.

Measured on the 45 mm emulator with the verify face: the plate reads about 34 of 255 behind the date
(the well 15), and at 10:10 the band between the plate and the ring (r 209–214) reads about 22, the
ring (r 214–218) about 14 where no digit runs and up to 113 where one does. Against the plate's
background behind the date, the contrast is about 7:1 for the digits, 13.5:1 for the text,
7.4–9.2:1 for the date in the accents, and 5.5:1 for the orange date's lighter orange, the lowest.
Outside the plate and the ring the face is drawn as the renders have it, and ambient mode keeps none
of this.

A Pixel Watch 4 showed that the first dark face, whose shade also covered the digits in the ring,
lost them at the top and the bottom, so ways of bringing them back were compared on the emulator at
10:10, 14:49 and 21:47, each a change of `scene.json` alone; the last is the face. The ring's
figures are the median of r 214–218 and the light end of the digits in it, the band's the median of
r 209–214:

| Candidate | `edge_shade` stops | The digits under the ring | Ring glass / digits | Band |
|---|---|---|---|---|
| Before | 202: 0, 207: 0.35, 212: 0.7, 217: 0.92, 221: 1 | under the shade, gone from about r 212 | 5 / 32 | 9 |
| Glass gap | as before | the ring's copy above the shade at 0.5, the wall dark between it and the plate | 5 / 105 | 10 |
| Bright glass | as before | the ring's copy above the shade at 0.85, as white as the renders draw it | 5 / 175 | 10 |
| Soft edge | 211: 0, 214: 0.55, 217: 0.85, 220: 0.97, 222: 1 | also drawn over the wall, the ring's copy at 0.6; the ring's inner rim shows as a light line | 11 / 123 | 29 |
| Unbroken | 210: 0, 212: 0.5, 214: 0.92, 217: 1 | also drawn over the wall, the ring's copy at 0.6; a thin seam where they meet reads as a second glass | 1 / 123 | 18 |
| Lighter gap, mild | 205: 0, 209: 0.25, 213: 0.55, 217: 0.88, 221: 1 | as in the glass gap | 9 / 108 | 16 |
| Lighter gap (the face) | 207: 0, 211: 0.2, 214: 0.45, 218: 0.85, 222: 1 | as in the glass gap | 14 / 113 | 22 |

The levels of the plate and the ring's other layers were chosen earlier from three, each a change of
`scene.json` alone, with the shade of the first row above:

| Level | `edge_shade` stops | `plate`, `ring_milk` | `ring_sheen` | `ring_edge` | plate / ring / last pixels | orange date |
|---|---|---|---|---|---|---|
| Light | 208: 0, 214: 0.3, 220: 0.6, 224: 0.85, 228: 1 | 0.8 | 0.6 | 0.7 | 44 / 28 / 6 | 4.9:1 |
| Medium | 202: 0, 210: 0.3, 216: 0.6, 221: 0.85, 225: 0.97, 228: 1 | 0.55 | 0.35 | 0.5 | 38 / 15 / 2 | 5.3:1 |
| Dark (chosen) | 202: 0, 207: 0.35, 212: 0.7, 217: 0.92, 221: 1, 228: 1 | 0.4 | 0.2 | 0.35 | 34 / 3 / 0 | 5.5:1 |

With the ring and the plate at full strength, as the renders draw them, the plate read about 50,
the ring 74 and its last pixels 54, and the orange date stood at 4.6:1.

## Icons and fonts

The icons are MDI glyphs from the launcher's own `mdi.ttf`, rasterized white on transparent at the
size the face draws them; the hand shadows, the hands' silhouettes blurred by 2 px (plate) and
2.5 px (well), come from the same script. Both are rebuilt with:

```bash
python3 -m venv build/py-venv && build/py-venv/bin/pip install numpy pillow fonttools pyoxipng
build/py-venv/bin/python -I watchface/design/tools/make_assets.py
```

| Readout | MDI glyph |
|---|---|
| steps / heart rate / battery | `shoe-print` / `heart` / `lightning-bolt` |
| no weather data (condition 0 or none) | `cloud-off` |
| clear (1), sunny (8) by day / by night | `white-balance-sunny` / `moon-waning-crescent` |
| cloudy (2) / fog (3) / mist (13) | `cloud` / `weather-fog` / `weather-hazy` |
| light rain (12), rain (6) / heavy rain (4) | `weather-rainy` / `weather-pouring` |
| light snow (11), snow (7) / heavy snow (5) / sleet (10) | `weather-snowy` / `weather-snowy-heavy` / `weather-snowy-rainy` |
| thunderstorm (9) / windy (15) | `weather-lightning` / `weather-windy` |
| partly cloudy (14) by day / by night | `weather-partly-cloudy` / `weather-night-partly-cloudy` |

`fonts/` holds two static instances of Google Sans Flex (weight 500, ROND 100, optical size 25 and
38), renamed Cue Sans Text and Cue Sans Temp, under the SIL Open Font License 1.1 (`fonts/OFL.txt`).
They are not subset. Besides the family and full names, the unique ID (name 3) and the variations
prefix (name 25) carry the new name, set with fontTools:

```bash
build/py-venv/bin/python -I -c '
from fontTools.ttLib import TTFont
for path, name in (("watchface/design/fonts/cuesans_text25.ttf", "CueSansText"),
                   ("watchface/design/fonts/cuesans_temp38.ttf", "CueSansTemp")):
    font = TTFont(path)
    names = font["name"]
    version = names.getDebugName(3).split(";")[0]
    names.setName(f"{version};CUE;{name}-Medium", 3, 3, 1, 0x409)
    names.setName(name, 25, 3, 1, 0x409)
    font.save(path)
'
```

The design's icons are filled Material Symbols. Where MDI has a filled glyph of the same thing, the
face takes it (`cloud`, `cloud-off`, `white-balance-sunny`, `moon-waning-crescent`); MDI draws every
other weather glyph as an outline, so rain, snow, storm, fog, mist, wind and partly cloudy stay
lighter than in the design.

## Comparing with the renders

`renders/` holds the reference as lossless WebP: `active_45mm`, `active_straight_45mm` and
`active_left_45mm` (the three rotations), `ambient_45mm`, `active_41mm` and `ambient_41mm`. They
show 10:10:48, 29° and rain, 1000 steps, 71 bpm, 100 % and "Po 3. lis", with the ring and the plate
at the full strength of their PNGs. An emulator's readouts and weather are its own, so the `verify`
build type of `:watchface` freezes the face to exactly that, Monday 3 November, under an id of its
own, `app.cue.launcher.debug.watchface.verify`, and the label "Cue: Watch verify"; nothing packs it.
The emulator's clock can be set, which shows the real face at other times:
`adb -s <watch serial> shell settings put global auto_time 0`, then `cmd alarm set-time` with the
time in epoch milliseconds, and `auto_time 1` brings the network's time back.

The verify face takes the day and the date from the face's strings like the real one, so in English
it reads "Mon 3 Nov". A watch without a phone keeps its language, but the face runtime takes one of
its own: give it Czech, then pick another face and back, so it reloads the face, and reset it with
`--locales ''` when done.

```bash
adb -s <watch serial> shell cmd locale set-app-locales com.google.wear.watchface.runtime --locales cs-CZ
```

```bash
./gradlew :watchface:assembleVerify
adb -s <watch serial> install -r watchface/build/outputs/apk/verify/watchface-verify.apk
adb -s <watch serial> exec-out screencap -p > build/shots/watch/active.png
build/py-venv/bin/python -I watchface/design/tools/compare_screenshot.py \
    build/shots/watch/active.png watchface/design/renders/active_45mm.webp build/shots/watch/active-diff.png \
    --mask=inner
```

The units digits, the ring and the plate differ from the renders by design, so the active face is
compared with `--mask=inner`, which keeps only what is left as the renders draw it: the display
inside r 202 outside the plate, whose mask `masks/mask_plate_<rotation>.png` grows by 3 px, and
`--rotation=r0` or `--rotation=rm10` picks the straight or the left render's plate. That area is
the well with its readouts and the dial left of the plate, 17 % of the display. The target there is
a mean difference of at most 10 of 255 with no layout errors; measured 9.33 on the 45 mm emulator in
Czech. The figure is high for a match because the area is mostly readouts: pixels differing by more
than 24, the outlined MDI icons and the text's edges, make 6.6 of it, and the well's grain, softened
by scaling the 454 px screenshot, most of the rest. Without the mask the active face now measures
24.74, and that is expected.

The emulator dims ambient mode to about 0.475 of the face's colours, so an ambient screenshot
compares with `--gain=2.1` and without a mask, as ambient mode keeps no ring and no plate. Before
the face was darkened the whole-face target was a mean of at most 4, of which the 454 px emulator
alone accounted for about 1.1 and the outlined MDI icons for about 0.8. Measured on the emulators
with the ring and the plate at full strength and before the units column moved: active 3.52 (45 mm,
Czech), 3.61 straight, 3.45 left and 3.29 (41 mm), ambient 2.51 and 2.35. With the units column
moved, outside the units digits' area, it matched as before: 4.10 active on 45 mm, 3.85 on 41 mm,
2.80 and 2.65 ambient. On the whole face, the moved units digits included, ambient now measures
4.70 and 4.61.

The picker's previews are screenshots of the verify face at its defaults, scaled to 456 px and
compressed with oxipng: `watchface/src/main/res/drawable-nodpi/preview.png` in English and
`drawable-cs-nodpi/preview.png` in Czech, which the watch shows in its own language.

## Memory

Google's `memory-footprint.jar`, downloaded into `build/` from the releases of
[google/watchface](https://github.com/google/watchface/releases), counts the decoded images per
configuration: 30.98 MB in active mode and 1.62 MB in ambient mode, against limits of 100 MB and
10 MB. The tool adds up the images of all three dial rotations, since they are `Condition`
branches; the runtime decodes those of one, about 21 MB by the tool's own counts, which has not
been measured.

```bash
java -jar build/memory-footprint.jar --watch-face watchface/build/outputs/apk/debug/watchface-debug.apk --verbose
```
