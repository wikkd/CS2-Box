#!/usr/bin/env python3
"""Paint the weapon-crate atlas (textures/block/weapon_crate.png).

Plain Python + numpy + Pillow (run with the system Python, not Blender).
Nothing here is random: every surface is flat colour plus deliberate
one-texel shading, so the crate has no speckle to shimmer in the distance.

Layout (64x64, see spec.py for the numbers):
    front elevation 32x64   2 texels/unit across, 4 down    left half
    side elevation  32x32   2 x 2                            top-right
    roof elevation  16x16   1 x 1                            bottom-right corner
    islands + single-texel flats                             the rest of the
                                                               bottom-right quarter

Elevations are painted in crate units, so a part lands on the texels its
geometry covers. The frame (pilasters, rail, sill on the flanks and the
roof) is painted on the body; the door's shutter, rods, guides and bar are
painted on the body's front. Parts with detail too fine for their
elevation (window, number plate, rod heads, padlock, straps) are cuboids
sampling an island.

Both ends of the crate are door ends: the back samples the front elevation
too (mirrored in u, see spec.py) and carries the same relief as geometry,
so the door is drawn once.

Usage:
    python scripts/weapon-crate/paint_atlas.py [--out FILE] [--preview DIR]
"""
import argparse
import os
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import spec  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
DEFAULT_OUT = os.path.join(ROOT, 'common', 'src', 'main', 'resources',
                           'assets', 'csgobox', 'textures', 'block',
                           spec.BLOCK_ID + '.png')

# ---------------------------------------------------------------- palette ----
VOID = (12, 12, 13)        # deepest shadow, glass, keyhole
POST = (47, 49, 53)
CAST = (64, 66, 71)
RAIL = (52, 54, 58)
RAIL_D = (30, 31, 34)
EDGE_M = (65, 68, 73)
EDGE_D = (17, 18, 20)
DOOR = (24, 25, 28)        # shutter background, seen between the slats
PANEL = (45, 47, 51)       # right door leaf
PANEL_D = (35, 36, 39)     # inside a recess
PANEL_L = (62, 65, 70)     # lit lip of a recess
WALL = (40, 42, 45)
WALL_D = (34, 36, 39)
ROOF = (38, 40, 43)
ROOF_D = (23, 24, 26)
SLAT_HI = (78, 81, 87)     # lit top of a slat
SLAT = (66, 69, 74)
SLAT_D = (54, 57, 62)      # shaded lower part of a slat
STEEL_L = (138, 142, 148)
STEEL_M = (98, 102, 108)
STEEL_D = (54, 58, 64)
GLASS = (9, 9, 10)
GLASS_L = (24, 24, 27)
ORANGE = (226, 106, 26)
ORANGE_D = (188, 82, 16)
BRASS_L = (226, 194, 132)
BRASS = (190, 154, 92)
BRASS_D = (108, 80, 40)
BRASS_XD = (76, 56, 28)
WHITE = (212, 212, 206)
WHITE_L = (238, 238, 234)
WHITE_D = (150, 150, 146)
INK = (26, 26, 28)
RUBBER = (18, 18, 20)
RUBBER_M = (28, 28, 31)
RUBBER_L = (40, 41, 45)
FOOT = (35, 36, 39)
FOOT_D = (20, 21, 23)
FLOOR = (22, 23, 25)
PLATE = (168, 170, 166)
PLATE_L = (200, 202, 198)
PLATE_D = (120, 122, 120)

# Colour of every single-texel flat (spec.FLATS).
FLAT_COLOURS = {
    'rail': RAIL, 'shadow': VOID, 'foot': FOOT_D, 'floor': FLOOR,
    'rubber': RUBBER, 'steel': STEEL_L, 'steel_d': STEEL_D,
    'brass': BRASS, 'brass_d': BRASS_D,
}

FX, FY = spec.TEXELS['front']   # front texels per unit: across, down
ROD_X = [int(round(uc * FX - 0.5)) for uc in spec.ROD_UC]   # rod columns


# ---------------------------------------------------------------- helpers ----
def canvas(w, h, rgb):
    a = np.zeros((h, w, 4), np.uint8)
    a[..., :3] = rgb
    a[..., 3] = 255
    return a


def fill(a, x0, y0, x1, y1, rgb):
    """Fill texels [x0, x1) x [y0, y1)."""
    a[y0:y1, x0:x1, :3] = rgb


def hline(a, x0, x1, y, rgb):
    fill(a, x0, y, x1, y + 1, rgb)


def vline(a, x, y0, y1, rgb):
    fill(a, x, y0, x + 1, y1, rgb)


def recess(a, x0, y0, x1, y1):
    """A panel set back into the leaf: dark along its top and left, where
    the leaf shades it, lit along its bottom and right lips."""
    fill(a, x0, y0, x1, y1, PANEL_D)
    hline(a, x0, x1, y0, EDGE_D)
    vline(a, x0, y0, y1, EDGE_D)
    hline(a, x0, x1, y1 - 1, PANEL_L)
    vline(a, x1 - 1, y0, y1, PANEL_L)


GLYPHS = {   # 3x5 digits
    '0': ("XXX", "X.X", "X.X", "X.X", "XXX"),
    '1': (".X.", "XX.", ".X.", ".X.", "XXX"),
    '2': ("XXX", "..X", "XXX", "X..", "XXX"),
    '3': ("XXX", "..X", ".XX", "..X", "XXX"),
    '4': ("X.X", "X.X", "XXX", "..X", "..X"),
    '5': ("XXX", "X..", "XXX", "..X", "XXX"),
    '6': ("XXX", "X..", "XXX", "X.X", "XXX"),
    '7': ("XXX", "..X", "..X", "..X", "..X"),
    '8': ("XXX", "X.X", "XXX", "X.X", "XXX"),
    '9': ("XXX", "X.X", "XXX", "..X", "XXX"),
}


def stamp(a, text, x, y, rgb, adv=4):
    for ch in text:
        for j, row in enumerate(GLYPHS[ch]):
            for i, c in enumerate(row):
                if c == 'X':
                    a[y + j, x + i, :3] = rgb
        x += adv


# ------------------------------------------------------------- front view ----
def paint_front():
    """The door side, seen from the front: x = u * 2, y = t * 4. The frame
    around the door is geometry (pilasters, rail, sill, skids) and samples
    the same texels, so the front reads as one drawing."""
    w, h = spec.REGIONS['front'][2:]
    a = canvas(w, h, VOID)
    door_t0, door_t1 = int(spec.RAIL * FY), int(spec.SK0 * FY)   # rows 2..54
    # door opening: shutter background first
    fill(a, int(spec.PW * FX), door_t0, int((spec.W - spec.PW) * FX), door_t1,
         DOOR)
    # left leaf (u 1.5..7.5): a shutter of 13 slats, each a unit high, three
    # texels of steel over one texel of shadow: lit top, face, shaded base
    x0, x1 = int(1.5 * FX), int(7.5 * FX)
    for k in range(13):
        y = door_t0 + 4 * k
        hline(a, x0, x1, y, SLAT_HI)
        hline(a, x0, x1, y + 1, SLAT)
        hline(a, x0, x1, y + 2, SLAT_D)
    # right leaf (u 8.5..14.5): a solid panel with two recesses
    fill(a, 17, door_t0, 29, door_t1, PANEL)
    vline(a, 17, door_t0, door_t1, EDGE_D)        # contact shadow of the bar
    hline(a, 18, 29, door_t0, PANEL_D)            # shadow under the top rail
    hline(a, 18, 29, door_t1 - 1, PANEL_D)        # shadow over the sill
    recess(a, 24, 4, 29, 28)                      # holds the window and plate
    recess(a, 19, 36, 29, 50)
    hline(a, 18, 29, 32, PANEL_D)                 # seam across the leaf (t = 8)
    hline(a, 18, 29, 33, PANEL_L)
    # door bar between the leaves: lit left side, shaded right side
    vline(a, 15, door_t0, door_t1, EDGE_M)
    vline(a, 16, door_t0, door_t1, EDGE_D)
    # guide strips the shutter runs in: steel, a joint every 1 1/2 units
    for x in (2, 29):
        vline(a, x, door_t0, door_t1, STEEL_M)
        for y in range(6, door_t1, 6):
            a[y, x, :3] = EDGE_D
    # lock rods: a steel line from under the head down to the sill
    for x in ROD_X:
        vline(a, x, int(1.5 * FY), door_t1, STEEL_L)
    # pilasters with a casting on top, lit on their outer column
    for x in (0, 30):
        fill(a, x, 0, x + 2, int(spec.SK1 * FY), POST)
        fill(a, x, 0, x + 2, int(spec.RAIL * FY), CAST)
    vline(a, 0, 2, int(spec.SK1 * FY), EDGE_M)
    vline(a, 31, 2, int(spec.SK1 * FY), EDGE_M)
    # top rail between the castings, its underside shaded
    hline(a, 2, 30, 0, RAIL)
    hline(a, 2, 30, 1, RAIL_D)
    # sill: lit top edge, a steel catch under every lock rod
    y0, y1 = int(spec.SK0 * FY), int(spec.SK1 * FY)
    hline(a, 2, 30, y0, EDGE_M)
    fill(a, 2, y0 + 1, 30, y1 - 2, RAIL)
    fill(a, 2, y1 - 2, 30, y1, RAIL_D)
    for x in ROD_X:
        vline(a, x, y0 + 1, y0 + 3, STEEL_M)
        vline(a, x, y0 + 3, y0 + 5, STEEL_D)
    # skid feet under the sill, open ground between them
    for u0, u1 in ((0.0, 7.0), (9.0, spec.W)):
        x0, x1 = int(u0 * FX), int(u1 * FX)
        fill(a, x0, y1, x1, h - 1, FOOT)
        hline(a, x0, x1, h - 1, FOOT_D)
    return a


# -------------------------------------------------------------- side view ----
def paint_side():
    """A flank seen from outside, front post on the left: x = d * 2,
    y = t * 2. The body carries the frame painted on it: posts, rail, sill,
    the shadow of their former relief."""
    w, h = spec.REGIONS['side'][2:]
    a = canvas(w, h, FOOT_D)
    wall_b = int(spec.SK0 * 2)                 # row 27
    # wall: a rib every unit, shaded where the frame shelters it
    fill(a, 2, 1, 30, wall_b, WALL)
    for x in (3, 5, 7, 9, 11, 13, 18, 20, 22, 24, 26, 28):
        vline(a, x, 1, wall_b, WALL_D)
    hline(a, 2, 30, 1, WALL_D)
    hline(a, 2, 30, wall_b - 1, WALL_D)
    vline(a, 2, 1, wall_b, RAIL_D)            # the frame's shadow on the wall
    vline(a, 29, 1, wall_b, RAIL_D)
    # stencil padlock, orange paint: arch over a body with a keyhole, on
    # the wall's upper half between the frame shadows.
    fill(a, 12, 5, 20, 6, ORANGE)             # arch top
    fill(a, 12, 6, 14, 10, ORANGE)            # arch legs
    fill(a, 18, 6, 20, 10, ORANGE)
    fill(a, 11, 10, 21, 18, ORANGE)           # body
    hline(a, 11, 21, 17, ORANGE_D)
    fill(a, 14, 12, 17, 14, VOID)             # keyhole head
    vline(a, 15, 14, 17, VOID)                # keyhole slot
    # rail band with a casting on every corner post
    hline(a, 0, 32, 0, RAIL)
    fill(a, 0, 0, 2, 1, CAST)
    fill(a, 30, 0, 32, 1, CAST)
    # sill band: lit top edge
    hline(a, 2, 30, wall_b, EDGE_M)
    hline(a, 2, 30, wall_b + 1, RAIL)
    hline(a, 2, 30, wall_b + 2, RAIL_D)
    # posts down to the skids, lit on their outer column
    for x in (0, 30):
        fill(a, x, 1, x + 2, int(spec.SK1 * 2), POST)
    vline(a, 0, 1, int(spec.SK1 * 2), EDGE_M)
    vline(a, 31, 1, int(spec.SK1 * 2), EDGE_M)
    # skid: a foot band from the front to the back
    fill(a, 0, h - 2, w, h - 1, FOOT)
    hline(a, 0, 32, h - 1, FOOT_D)
    return a


# --------------------------------------------------------------- roof view ----
def paint_top():
    """The roof from above, front edge at the top: x = W - u, y = d.
    Painted frame ring with castings, panel with two seams, and four strap
    lines running straight from the top rail in front to the one behind."""
    w, h = spec.REGIONS['top'][2:]
    a = canvas(w, h, RAIL)
    fill(a, 1, 1, w - 1, h - 1, ROOF)
    # shadow of the frame along the panel's edge
    for x in range(1, w - 1):
        a[1, x, :3] = ROOF_D
        a[h - 2, x, :3] = ROOF_D
    for y in range(1, h - 1):
        a[y, 1, :3] = ROOF_D
        a[y, w - 2, :3] = ROOF_D
    hline(a, 2, w - 2, 5, ROOF_D)               # seams at d = 5 and 10
    hline(a, 2, w - 2, 10, ROOF_D)
    # straps: a rubber line each, straight from the top rail in front to
    # the one behind. The front straps meet the roof at u = 3.5 and 10.5,
    # the back straps (the same door, mirrored) at u = 12.5 and 5.5
    # (column x = W - 1 - u).
    for u0 in (3.0, 10.0, 12.0, 5.0):
        vline(a, int(spec.W - 1 - u0), 1, h - 1, RUBBER)
    # castings on the four corners
    for x, y in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        a[y, x, :3] = CAST
    return a


# ---------------------------------------------------------------- islands ----
def paint_window():
    """Hazard window: steel frame, black glass, orange triangle in the
    upper right with a darker band along its edge."""
    w, h = 8, 13                             # glass area
    a = canvas(10, 15, STEEL_D)
    hline(a, 0, 10, 0, STEEL_M)
    vline(a, 0, 0, 15, STEEL_M)
    for y in range(h):
        for x in range(w):
            k = h * (x + 0.5) - w * (y + 0.5)     # signed distance-ish
            if k > 8:
                c = ORANGE
            elif k > 0:
                c = ORANGE_D
            elif k > -7:
                c = GLASS_L
            else:
                c = GLASS
            a[1 + y, 1 + x, :3] = c
    return a


def paint_head():
    """Lock rod head: a bevelled steel block with a dark latch square."""
    a = canvas(6, 6, STEEL_M)
    hline(a, 0, 6, 0, STEEL_L)
    vline(a, 0, 0, 6, STEEL_L)
    hline(a, 0, 6, 5, STEEL_D)
    vline(a, 5, 0, 6, STEEL_D)
    fill(a, 2, 2, 4, 4, STEEL_D)
    return a


def paint_padlock():
    """Shackle arch over a brass body, one 10x16 canvas: the arch is
    rows 0..7, the body columns 1..8 of rows 8..15 (spec.ISLANDS has both
    rects)."""
    a = canvas(10, 16, VOID)
    hline(a, 2, 8, 0, STEEL_M)                     # chamfered shoulders
    hline(a, 1, 9, 1, STEEL_M)
    fill(a, 1, 2, 3, 8, STEEL_M)                   # legs
    fill(a, 7, 2, 9, 8, STEEL_M)
    hline(a, 2, 8, 0, STEEL_L)
    vline(a, 1, 1, 8, STEEL_L)
    vline(a, 8, 1, 8, STEEL_D)
    for row, c in enumerate((BRASS_L, BRASS_L, BRASS_L, BRASS, BRASS, BRASS,
                             BRASS_D, BRASS_D)):
        hline(a, 1, 9, 8 + row, c)
    vline(a, 1, 8, 16, BRASS_L)
    vline(a, 8, 8, 16, BRASS_XD)
    hline(a, 1, 9, 15, BRASS_XD)
    fill(a, 4, 10, 7, 12, BRASS_XD)                # keyhole head
    vline(a, 5, 12, 15, BRASS_XD)                  # keyhole slot
    return a


def paint_label():
    """Number plate: two lines of digits with a texel between them and a
    lit top and shaded bottom margin (the digits take the full width)."""
    a = canvas(19, 13, WHITE)
    hline(a, 0, 19, 0, WHITE_L)
    hline(a, 0, 19, 12, WHITE_D)
    stamp(a, '25200', 0, 1, INK)
    stamp(a, '42350', 0, 7, INK)
    return a


def paint_data():
    """Small riveted plate with three lines of microprint."""
    a = canvas(7, 7, PLATE)
    hline(a, 0, 7, 0, PLATE_L)
    vline(a, 0, 0, 7, PLATE_L)
    hline(a, 0, 7, 6, PLATE_D)
    vline(a, 6, 0, 7, PLATE_D)
    hline(a, 2, 6, 2, INK)
    hline(a, 2, 5, 3, INK)
    hline(a, 2, 6, 4, INK)
    return a


def paint_strap():
    """Long face of a strap: dark rubber, lit centre, a stitch every
    eighth texel."""
    a = canvas(3, 16, RUBBER)
    vline(a, 1, 0, 16, RUBBER_M)
    a[3, 1, :3] = RUBBER_L
    a[11, 1, :3] = RUBBER_L
    return a


# ----------------------------------------------------------------- atlas ----
def blit(atlas, img, x, y):
    atlas[y:y + img.shape[0], x:x + img.shape[1]] = img


def build_atlas():
    atlas = canvas(spec.ATLAS_W, spec.ATLAS_H, VOID)
    views = {'front': paint_front(), 'side': paint_side(), 'top': paint_top()}
    for name, img in views.items():
        x, y, _w, _h = spec.REGIONS[name]
        blit(atlas, img, x, y)
    painters = {'window': paint_window, 'head': paint_head,
                'padlock_arch': paint_padlock, 'data': paint_data,
                'strap': paint_strap, 'label': paint_label}
    for name, (x, y, _w, _h) in spec.ISLANDS.items():
        if name == 'padlock_body':
            continue                       # part of the padlock canvas
        blit(atlas, painters[name](), x, y)
    for name, (x, y) in spec.FLATS.items():
        atlas[y, x, :3] = FLAT_COLOURS[name]
    return atlas, views


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', default=DEFAULT_OUT)
    ap.add_argument('--preview', default=None,
                    help='write upscaled crops of every view here')
    args = ap.parse_args()
    atlas, views = build_atlas()
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    # An exact palette: the atlas has far fewer than 256 colours, so an
    # indexed PNG is lossless and about a fifth of the truecolour bytes.
    rgb = atlas[..., :3]
    colours, index = np.unique(rgb.reshape(-1, 3), axis=0,
                               return_inverse=True)
    if len(colours) > 256:
        raise SystemExit('%d colours: more than a palette PNG can hold'
                         % len(colours))
    pal = np.zeros((256, 3), np.uint8)
    pal[:len(colours)] = colours
    img = Image.fromarray(index.reshape(rgb.shape[:2]).astype(np.uint8), 'P')
    img.putpalette(pal.reshape(-1).tolist())
    img.save(args.out, optimize=True)
    print('wrote', args.out, os.path.getsize(args.out), 'bytes,',
          len(colours), 'colours')
    if args.preview:
        os.makedirs(args.preview, exist_ok=True)
        Image.fromarray(atlas, 'RGBA').resize(
            (spec.ATLAS_W * 8, spec.ATLAS_H * 8), Image.NEAREST).save(
                os.path.join(args.preview, 'atlas_x8.png'))
        for name, view in views.items():
            Image.fromarray(view, 'RGBA').resize(
                (view.shape[1] * 12, view.shape[0] * 12), Image.NEAREST).save(
                os.path.join(args.preview, name + '.png'))
        print('previews in', args.preview)


if __name__ == '__main__':
    main()
