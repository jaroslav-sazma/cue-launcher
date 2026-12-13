#!/usr/bin/env python3
"""Rebuilds the derived PNGs of the Cue: Watch design: the MDI icons and the hand shadows.

  build/py-venv/bin/python -I watchface/design/tools/make_assets.py

Run from the repository root with a venv that has numpy and pillow. Icons come from the launcher's own
MDI font (designsystem/src/main/res/font/mdi.ttf) by the glyph names in assets.json, white on
transparent at the size the face draws them. The hand shadows are the hands' own silhouettes, black
and blurred as the design specifies (plate 2 px, well 2.5 px); the second hand's shadow stops at
+208 px, without the tip. Both are written losslessly; nothing else in the design is touched.
"""
import json
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.getcwd()
DESIGN = os.path.join(ROOT, 'watchface', 'design')
MDI_FONT = os.path.join(ROOT, 'designsystem', 'src', 'main', 'res', 'font', 'mdi.ttf')
MDI_INDEX = os.path.join(ROOT, 'designsystem', 'src', 'main', 'assets', 'mdi_glyphs.txt')
SUPERSAMPLE = 16
MDI_UNITS_PER_EM = 512
MDI_ASCENT = 448
CANVAS = 456
CENTER = 228
SECOND_SHADOW_END = 208


def mdi_codepoints():
    codepoints = {}
    with open(MDI_INDEX, encoding='utf-8') as index:
        for line in index:
            if line.startswith('#') or not line.strip():
                continue
            name, code = line.split()
            codepoints[name] = int(code, 16)
    return codepoints


def icon(codepoint, size):
    big = size * SUPERSAMPLE
    font = ImageFont.truetype(MDI_FONT, big)
    coverage = Image.new('L', (big, big))
    baseline = big * MDI_ASCENT / MDI_UNITS_PER_EM
    ImageDraw.Draw(coverage).text((0, baseline), chr(codepoint), font=font, fill=255, anchor='ls')
    alpha = coverage.resize((size, size), Image.BOX)
    out = Image.new('RGBA', (size, size), (255, 255, 255, 0))
    out.putalpha(alpha)
    return out


def write_icons(meta):
    codepoints = mdi_codepoints()
    for name, spec in meta['icons'].items():
        icon(codepoints[spec['mdi']], spec['size_px']).save(
            os.path.join(DESIGN, 'icons', name + '.png'), optimize=True)


def hand_shadow(hand, width, blur, cut_above=None):
    source = np.asarray(Image.open(os.path.join(DESIGN, 'hands', hand + '.png')).convert('RGBA'))
    alpha = source[..., 3].astype(np.float64)
    if cut_above is not None:
        alpha[:cut_above] = 0
    pad = (width - alpha.shape[1]) // 2
    padded = np.zeros((CANVAS, width))
    padded[:, pad:pad + alpha.shape[1]] = alpha
    blurred = Image.fromarray(padded.round().astype(np.uint8)).filter(ImageFilter.GaussianBlur(blur))
    out = Image.new('RGBA', (width, CANVAS), (0, 0, 0, 0))
    out.putalpha(blurred)
    return out


def write_hand_shadows(meta):
    blur = {'plate': 2.0, 'well': 2.5}
    for surface in ('plate', 'well'):
        for hand in ('hour', 'minute', 'second'):
            name = f'shadow_{surface}_{hand}'
            cut = CENTER - SECOND_SHADOW_END if hand == 'second' else None
            hand_shadow(hand, meta['hands'][name]['width_px'], blur[surface], cut).save(
                os.path.join(DESIGN, 'hands', name + '.png'), optimize=True)


def main():
    with open(os.path.join(DESIGN, 'assets.json'), encoding='utf-8') as file:
        meta = json.load(file)
    write_icons(meta)
    write_hand_shadows(meta)


if __name__ == '__main__':
    sys.exit(main())
