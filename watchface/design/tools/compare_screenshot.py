#!/usr/bin/env python3
"""Compares a screenshot of the watch or the emulator with a reference render.

  adb -s <serial> exec-out screencap -p > build/shots/watch/active.png
  build/py-venv/bin/python -I watchface/design/tools/compare_screenshot.py \
      build/shots/watch/active.png watchface/design/renders/active_45mm.webp build/shots/watch/active-diff.png

The screenshot is resized to the reference's size when they differ. Prints the mean and maximum
difference inside the display circle (0-255) and the share of pixels differing by more than 24, and
optionally writes reference | screenshot | difference x6 side by side. --gain=<f> multiplies the
screenshot first: the Wear OS emulator dims ambient mode to about 0.475 of the face's own colours,
so an ambient screenshot compares with --gain=2.1. --mask=inner compares only inside r 202 (of the
456 px face) and outside the plate, whose mask for --rotation=r10 (default), r0 or rm10 comes from
masks/mask_plate_<rotation>.png, grown by 3 px: the part of the active face that the darkened ring
and plate leave as the renders draw it. The renders show 10:10:48, 29 °C rain, 1000 steps, heart
rate 71, battery 100 % and "Po 3. lis"; the verify build of the face draws exactly that while the
face runtime's language is Czech.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

DESIGN_SIZE = 456
INNER_RADIUS = 202
PLATE_MASK_OFFSET = 28
PLATE_MARGIN = 3


def inner_area(n, rotation):
    mask = Image.open(Path(__file__).resolve().parent.parent / 'masks' / f'mask_plate_{rotation}.png')
    plate = mask.getchannel('A').crop(
        (PLATE_MASK_OFFSET, PLATE_MASK_OFFSET, PLATE_MASK_OFFSET + DESIGN_SIZE, PLATE_MASK_OFFSET + DESIGN_SIZE)
    ).point(lambda alpha: 255 if alpha else 0).filter(ImageFilter.MaxFilter(2 * PLATE_MARGIN + 1))
    if n != DESIGN_SIZE:
        plate = plate.resize((n, n), Image.NEAREST)
    yy, xx = np.mgrid[0:n, 0:n]
    centre = np.hypot(xx - (n - 1) / 2, yy - (n - 1) / 2) < INNER_RADIUS * n / DESIGN_SIZE
    return centre & (np.asarray(plate) == 0)


def main(shot, ref, out=None, gain=1.0, mask=None, rotation='r10'):
    reference = Image.open(ref).convert('RGB')
    screenshot = Image.open(shot).convert('RGB')
    if screenshot.size != reference.size:
        screenshot = screenshot.resize(reference.size, Image.LANCZOS)
    if gain != 1.0:
        scaled = np.clip(np.asarray(screenshot).astype(float) * gain, 0, 255).round().astype(np.uint8)
        screenshot = Image.fromarray(scaled)
    n = reference.size[0]
    yy, xx = np.mgrid[0:n, 0:n]
    inside = np.hypot(xx - (n - 1) / 2, yy - (n - 1) / 2) < n / 2 - 2
    if mask == 'inner':
        inside &= inner_area(n, rotation)
    elif mask is not None:
        sys.exit(f'unknown mask {mask}')
    diff = np.abs(np.asarray(screenshot).astype(int) - np.asarray(reference).astype(int)).max(2) * inside
    share = (diff > 24).sum() / inside.sum() * 100
    print(f'mean {diff[inside].mean():.2f}, max {diff.max()}, pixels over 24: {share:.2f} %')
    if out:
        sheet = Image.new('RGB', (n * 3, n))
        sheet.paste(reference, (0, 0))
        sheet.paste(screenshot, (n, 0))
        sheet.paste(Image.fromarray(np.clip(diff * 6, 0, 255).astype(np.uint8)).convert('RGB'), (2 * n, 0))
        sheet.save(out)


def option(name, default=None):
    values = [a.split('=', 1)[1] for a in sys.argv[1:] if a.startswith(f'--{name}=')]
    return values[0] if values else default


if __name__ == '__main__':
    paths = [a for a in sys.argv[1:] if not a.startswith('--')]
    if len(paths) < 2:
        print(__doc__)
        sys.exit(1)
    main(*paths[:3], gain=float(option('gain', 1.0)), mask=option('mask'), rotation=option('rotation', 'r10'))
