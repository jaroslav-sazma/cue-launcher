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
(`renderMode="MASK"`); an `image` is a `PartImage`; a `dynamic` node is something the generator
builds: `digits` (four positions of ten images each), `analog_clock` (the hands),
`info_icons_and_texts` (the readouts) and `date_texts`. `assets.json` holds the metrics of the digit
images, the widths of the hand strips and the icons' sizes and MDI glyphs; `layout_measured.json`
the text and icon boxes measured in the reference and their colours.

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
- **depth** (`ListConfiguration`, `tilt_model.depth`): k = 0, 1, 1.5, 2, default Medium; see
  [The tilt](#the-tilt). Off is completely still, without the glare and without the accelerometer.
- **rotation** (`ListConfiguration`, `tilt_frame.options`): 10°, 0°, −10°, default 10°. A setting
  cannot be nested in the scene, so the tree reads `[CONFIGURATION.rotation]` instead: a group that
  only turns takes its angle from it in a `Transform`, and a node whose images or mask differ per
  rotation is wrapped whole in a `Condition` with a branch per rotation.

## The generator

`GenerateWatchFace` reads the three JSON files and writes `raw/watchface.xml`, copies every image
the XML names into `drawable-nodpi/` and the two Cue Sans fonts into `font/`. It fails on an image
the design lacks, two images of one name, or digits that are not tabular. The digits are tabular,
so each position stands still and its `Condition` only picks one of ten images; the hours come from
`[HOUR_0_23]`, which keeps them at two digits. A readout's icon sits left of its number, and the
generator writes the number's width from the font's digit advances into a `Transform` on the icon.
The temperature ends in °F where `[WEATHER.TEMPERATURE_UNIT]` is 2 (Fahrenheit) and in a bare °
otherwise, as the renders show it; its two branches exclude each other, since the runtime drew the
`Default` (`--°`) whenever a first `Compare` failed and a plain second one held. The day of the week
and the date are string resources of the face, `weekday_1` (Sunday) to `weekday_7` and `date_1` to
`date_12`, so each language keeps its own order ("3. lis", "3 Nov"). The XML is written without
indentation, which in trees this deep made a third of the file.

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

## The tilt

In active mode only, the layers move with `Gyro` elements as `scene.json` gives each one: a group
or image with `translate_per_t` a moves by a·k·t, a shadow with `light_per_t` h by −h·k·t (on top
of its base offset), a sheen with `rotate_per_t` [rx, ry] turns by (rx·tx + ry·ty)·k degrees, and an
image with `alpha_per_t` p and its own alpha α takes the alpha clamp(α + p·k·tx, 0, 1); that is the
plate edge's glint, clamp(0.44 − 0.22·k·tx, 0, 1). A `Gyro` alpha multiplies the element's own, so
the glint carries no `alpha` of its own while it tilts. Masks have no `Gyro`, so they stay put in
their groups: the plate's edge rides with the dial, and the shadows slide under it. The glare is
drawn only while k > 0.

The face holds one active tree per depth in a `ListConfiguration`, with k written into each tree as
a number. A `Gyro` does accept `[CONFIGURATION.depth]`, and one tree reading k from it moved
correctly on the emulator, but the runtime samples the accelerometer (at 15 Hz) whenever the tree it
builds has a `Gyro` at all, even in a `Condition` branch it does not draw: a still tree for Off and
one tilting tree behind a `Condition` on the depth kept the sensor running at Off, measured with
`dumpsys sensorservice`. Only the options of a `ListConfiguration` it did not choose stay unbuilt,
so the four trees cost no memory, only XML: about 425 kB, after the rotation moved into `Transform`s
and the indentation went (1.28 MB before). Ambient mode has no `Gyro` and no accelerometer source,
and the runtime releases the sensor there.

`Tilt.kt` in the generator turns the accelerometer into t:

```text
θ  = deg(asin(clamp([ACCELEROMETER_ANGLE_X] / G_SCALE, −1, 1)))
d  = θ − NEUTRAL_X
tx = clamp((d − clamp(d, −DEAD_ZONE, DEAD_ZONE)) / (SIGN_X · (FULL_TILT − DEAD_ZONE)), −1, 1)
```

and ty likewise from `[ACCELEROMETER_ANGLE_Y]`. The runtime's `ACCELEROMETER_ANGLE_*` are not
degrees: each is 9 × the gravity component along that axis in m/s², G_SCALE · sin θ with
`G_SCALE` = 88.3 (9 × 9.81, measured on the emulator), so the first line turns the reading back
into the angle. Inside the dead zone of ±2° the face stands still; past it, t grows from 0 without a
jump, and it reaches ±1 at 27° from the neutral angle, beyond which nothing changes. X grows as the
9 o'clock edge rises and Y as the 12 o'clock edge does, which is why both `SIGN_X` and `SIGN_Y` are
−1: tx = +1 when the 3 o'clock edge comes towards the eyes (the layers shift right and the wall
shows on the left), ty = +1 when the 6 o'clock edge does. `NEUTRAL_X` = 0° and `NEUTRAL_Y` = 35°
are a first guess until they are measured on a wrist.

The offsets are not rounded to whole pixels, so the layers glide rather than step. The price is
that sensor noise past the dead zone redraws the face: on the emulator, whose sensor holds still, a
tilting depth draws no more frames than Off, one a second for the second hand, but on a wrist the
dead zone is the only guard. Whether that costs battery is a check on the real watch (step 5 below).

## Calibrating the tilt

The `calibrate` build type is a face of its own, "Cue: Watch calibrate", that prints
`[ACCELEROMETER_ANGLE_X]` and `[ACCELEROMETER_ANGLE_Y]` in large type, under each the angle in
degrees that `Tilt.kt` makes of it, below them tx and ty as `Tilt.kt` computes them now, and a dot
that tx and ty move to the edge of a circle at full tilt. Install it beside the real face and pick
it on the watch:

```bash
./gradlew :watchface:assembleCalibrate
adb -s <watch serial> install -r watchface/build/outputs/apk/calibrate/watchface-calibrate.apk
adb -s <watch serial> shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation set-watchface --es watchFaceId app.cue.launcher.debug.watchface.calibrate
```

1. Check the scale first. Stand the watch on its 9 o'clock edge, the display upright: X must read
   about 88 and its degrees about 90 (on the 3 o'clock edge −88 and −90). Set `G_SCALE` to the X
   the watch shows there. Then lean it back to about half-way, 45°: with the scale of the
   emulator, X reads about 62 and its degrees about 45. If X itself reads about 45 there, the
   runtime reports degrees and needs no conversion: set `G_SCALE` to `null`.
2. Read the watch as usual a few times, standing and sitting, and note the degrees of X and Y each
   time. Their means are `NEUTRAL_X` and `NEUTRAL_Y`.
3. Bring the edge at 3 o'clock towards the eyes: tx must go towards +1 and the dot to the right.
   Bring the edge at 6 o'clock towards the eyes: ty must go towards +1 and the dot down. Where one
   goes the other way, flip that axis's `SIGN_X` or `SIGN_Y`.
4. Hold the watch as you read it: tx and ty must stay at 0. If the dot trembles, widen
   `DEAD_ZONE`; if a full tilt feels too far or too near, change `FULL_TILT`.
5. Wear the real face at the default Medium for an hour and compare the battery it takes with an
   hour at Off (the target is under 3.2 % an hour). If Medium takes clearly more while the hand
   rests, widen `DEAD_ZONE` first; rounding the offsets to whole pixels would stop redraws from
   sub-pixel noise too, but the layers would then move in steps.

All seven numbers live in one place, `object Tilt` in
`build-logic/src/main/kotlin/app/cue/conventions/watchface/Tilt.kt`. Rebuild, check them once more
on the calibrate face, then reinstall `:watch`, which brings the real face with them, and remove
the calibrate face (`adb -s <watch serial> uninstall app.cue.launcher.debug.watchface.calibrate`).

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
`active_left_45mm` (the three rotations), `ambient_45mm`, `active_41mm` and `ambient_41mm`, and the
tilt grids `tilt_{subtle,medium,strong}_grid` (rows ty = −1, 0, 1, columns tx = −1, 0, 1). They
show 10:10:48, 29° and rain, 1000 steps, 71 bpm, 100 % and "Po 3. lis"; all but the grids without
the glare, as the depth Off draws the face. An emulator's clock cannot be set, so the `verify` build
type of `:watchface` freezes the face to exactly that, Monday 3 November, with the depth at Off,
under an id of its own, `app.cue.launcher.debug.watchface.verify`, and the label
"Cue: Watch verify"; nothing packs it.

The verify face takes the day and the date from the face's strings like the real one, so in English
it reads "Mon 3 Nov". A watch without a phone keeps its language, but the face runtime takes one of
its own: give it Czech, then pick another face and back, so it reloads the face, and reset it with
`--locales ''` when done.

```bash
adb -s <watch serial> shell cmd locale set-app-locales com.google.wear.watchface.runtime --locales cs-CZ
```

For the grids, pick the depth in the face's settings and set the emulator's accelerometer before
waking its screen (a change while it is on sends it to ambient): x = −4.454, 0, 4.454 for
tx = −1, 0, 1 and y = 8.663, 5.627, 1.364 for ty = −1, 0, 1, which are 27° either side of the
neutral 0° and 35° (62°, 35° and 8°), with z making the vector 9.81 long; at rest the neutral
reading posture is `0:5.627:8.036`. `--cell=<row>,<column>` compares with that cell of a grid.

```bash
./gradlew :watchface:assembleVerify
adb -s <watch serial> install -r watchface/build/outputs/apk/verify/watchface-verify.apk
adb -s <watch serial> exec-out screencap -p > build/shots/watch/active.png
build/py-venv/bin/python -I watchface/design/tools/compare_screenshot.py \
    build/shots/watch/active.png watchface/design/renders/active_45mm.webp build/shots/watch/active-diff.png
```

```bash
adb -s <watch serial> emu sensor set acceleration 4.454:1.364:8.633   # tx = +1, ty = +1
adb -s <watch serial> shell input keyevent KEYCODE_WAKEUP
adb -s <watch serial> exec-out screencap -p > build/shots/watch/strong.png
build/py-venv/bin/python -I watchface/design/tools/compare_screenshot.py \
    build/shots/watch/strong.png watchface/design/renders/tilt_strong_grid.webp --cell=2,2
```

The target is a mean difference of at most 4 of 255 with no layout errors; the 454 px emulator alone
accounts for about 1.1 and the outlined MDI icons for about 0.8. The emulator dims ambient mode to
about 0.475 of the face's colours, so an ambient screenshot compares with `--gain=2.1`. Measured on
the emulators before the units column moved: active 3.52 (45 mm, Czech), 3.61 straight, 3.45 left
and 3.29 (41 mm), ambient 2.51 and 2.35, the tilt grids 3.57 to 4.26 per cell (Subtle 3.57–4.25,
Medium 3.57–4.26, Strong 3.57–3.84). Since the move the units digits differ from the renders by
design, and the whole-face means are 13.58 active (45 mm), 13.37 (41 mm), and 4.70 and 4.61 ambient.
Outside the units digits' area, at the old and the new place, the face matches as before, 4.10
against 4.11 active on 45 mm, 3.85 on 41 mm, and 2.80 and 2.65 ambient before and after alike.

The picker's previews are screenshots of the verify face at its defaults, scaled to 456 px and
compressed with oxipng: `watchface/src/main/res/drawable-nodpi/preview.png` in English and
`drawable-cs-nodpi/preview.png` in Czech, which the watch shows in its own language.

## Memory

Google's `memory-footprint.jar`, downloaded into `build/` from the releases of
[google/watchface](https://github.com/google/watchface/releases), counts the decoded images per
configuration: 38.65 MB in active mode with the depth Off and 38.90 MB with any other depth (the
glare), 1.62 MB in ambient mode, against limits of 100 MB and 10 MB. The tool adds up the images of
all three dial rotations, since they are `Condition` branches; the runtime decodes those of one,
an estimated 27 MB, which has not been measured.

```bash
java -jar build/memory-footprint.jar --watch-face watchface/build/outputs/apk/debug/watchface-debug.apk --verbose
```
