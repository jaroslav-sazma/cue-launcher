#!/usr/bin/env python3
"""Compares a screenshot of the watch or the emulator with a reference render.

  adb -s <serial> exec-out screencap -p > build/shots/watch/active.png
  build/py-venv/bin/python -I watchface/design/tools/compare_screenshot.py \
      build/shots/watch/active.png watchface/design/renders/active_45mm.webp build/shots/watch/active-diff.png

The screenshot is resized to the reference's size when they differ. Prints the mean and maximum
difference inside the display circle (0-255) and the share of pixels differing by more than 24, and
optionally writes reference | screenshot | difference x6 side by side. --gain=<f> multiplies the
screenshot first: the Wear OS emulator dims ambient mode to about 0.475 of the face's own colours,
so an ambient screenshot compares with --gain=2.1. --cell=<row>,<col> compares with one cell of a
tilt grid (rows ty = -1, 0, 1, columns tx = -1, 0, 1). The renders show 10:10:48,
29 °C rain, 1000 steps, heart rate 71, battery 100 % and "Po 3. lis"; the verify build of the face
draws exactly that while the face runtime's language is Czech.
"""
import sys

import numpy as np
from PIL import Image


GRID_CELL = 456
GRID_GAP = 20


def main(shot, ref, out=None, gain=1.0, cell=None):
    reference = Image.open(ref).convert('RGB')
    if cell is not None:
        left, top = (index * (GRID_CELL + GRID_GAP) for index in reversed(cell))
        reference = reference.crop((left, top, left + GRID_CELL, top + GRID_CELL))
    screenshot = Image.open(shot).convert('RGB')
    if screenshot.size != reference.size:
        screenshot = screenshot.resize(reference.size, Image.LANCZOS)
    if gain != 1.0:
        scaled = np.clip(np.asarray(screenshot).astype(float) * gain, 0, 255).round().astype(np.uint8)
        screenshot = Image.fromarray(scaled)
    n = reference.size[0]
    yy, xx = np.mgrid[0:n, 0:n]
    inside = np.hypot(xx - (n - 1) / 2, yy - (n - 1) / 2) < n / 2 - 2
    diff = np.abs(np.asarray(screenshot).astype(int) - np.asarray(reference).astype(int)).max(2) * inside
    share = (diff > 24).sum() / inside.sum() * 100
    print(f'mean {diff[inside].mean():.2f}, max {diff.max()}, pixels over 24: {share:.2f} %')
    if out:
        sheet = Image.new('RGB', (n * 3, n))
        sheet.paste(reference, (0, 0))
        sheet.paste(screenshot, (n, 0))
        sheet.paste(Image.fromarray(np.clip(diff * 6, 0, 255).astype(np.uint8)).convert('RGB'), (2 * n, 0))
        sheet.save(out)


if __name__ == '__main__':
    gains = [float(a.split('=', 1)[1]) for a in sys.argv[1:] if a.startswith('--gain=')]
    cells = [tuple(map(int, a.split('=', 1)[1].split(','))) for a in sys.argv[1:] if a.startswith('--cell=')]
    paths = [a for a in sys.argv[1:] if not a.startswith('--')]
    if len(paths) < 2:
        print(__doc__)
        sys.exit(1)
    main(*paths[:3], gain=gains[0] if gains else 1.0, cell=cells[0] if cells else None)
