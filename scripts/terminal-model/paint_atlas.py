#!/usr/bin/env python3
"""Paint the terminal item atlas (textures/item/terminal_palette.png).

One 256x256 atlas, 16 texels per model unit. Every region is painted at the
exact pixel size its cuboid face samples, with a PAD-pixel bleed border
replicated from the edge texels so mipmapping never pulls neighbour colours
into a face.

Layout, colours and the handprint emblem follow the official CS2 Dead Hand
Terminal icon (512/1024 px economy image): flat blue shell with a soft
left-to-right gradient, indigo back band along the far edge, thin indigo
spine with a brass hinge clamp, light latch at the far left, cream sleeve
wall with a blue trim stripe, amber chip in a recessed frame at the near
right corner, and the cream-and-ink handprint disc in the middle.

Usage:
    python scripts/terminal-model/paint_atlas.py [--out FILE] [--preview DIR]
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
                           'assets', 'csgobox', 'textures', 'item',
                           'terminal_palette.png')

# ------------------------------------------------------------------ palette ---
# Sampled from the official 512/1024 px icon after perspective rectification.
SHELL_LEFT = (106, 134, 165)
SHELL_RIGHT = (130, 151, 180)
SHELL_TOP = (112, 140, 172)
SHELL_BOTTOM = (97, 125, 157)
SHELL_EDGE_HI = (186, 198, 216)
SHELL_EDGE_DK = (86, 113, 146)
GROOVE_HI = (148, 168, 194)
GROOVE_LO = (100, 128, 160)

BAND_TOP = (46, 60, 76)
BAND_TOP_L = (57, 72, 89)
BAND_N = (38, 50, 67)
BAND_S = (31, 42, 58)
BAND_SEAM = (28, 37, 50)
BAND_EDGE = (72, 88, 112)

SPINE_TOP = (44, 56, 71)
SPINE_W = (35, 45, 58)
SPINE_E = (74, 90, 114)
SPINE_S = (39, 51, 66)

LATCH_TOP = (61, 78, 98)
LATCH_HI = (96, 112, 132)
LATCH_N = (52, 67, 84)
LATCH_S = (40, 52, 68)
LATCH_E = (78, 95, 118)
LATCH_W = (46, 59, 76)

HINGE_TOP = (156, 126, 102)
HINGE_HI = (190, 152, 120)
HINGE_N = (126, 102, 84)
HINGE_S = (104, 84, 70)
HINGE_E = (150, 122, 100)
HINGE_W = (96, 78, 66)

CHIP_TOP = (251, 191, 110)
CHIP_TOP_HI = (253, 208, 128)
CHIP_TOP_DK = (240, 174, 92)
CHIP_FRAME = (196, 205, 220)
CHIP_FRAME_DK = (118, 142, 172)
CHIP_SIDE = (224, 165, 88)

WALL = (131, 117, 104)
WALL_HI = (150, 134, 118)
WALL_DK = (102, 90, 80)
WALL_STRIPE = (64, 110, 157)
WALL_STRIPE_HI = (93, 136, 184)
WALL_PORT = (39, 38, 39)
WALL_PORT_HI = (66, 64, 64)
WALL_RIM = (112, 108, 106)

DISC_RING_DK = (60, 60, 60)
DISC_RING = (82, 80, 79)
DISC_RING_HI = (100, 97, 94)
CREAM = (233, 226, 211)
CREAM_HI = (242, 236, 222)
CREAM_DK = (212, 203, 184)
INK = (62, 60, 60)
INK_HI = (96, 92, 88)
INK_SOFT = (150, 144, 136)
INK_LIGHT = (214, 206, 189)

UNDER = (22, 25, 30)
UNDER_HI = (34, 39, 46)
UNDER_EDGE = (56, 66, 82)

# 36x54 one-bit handprint mask, extracted from the 1024 px official icon
# (cream disc interior, luminance < 145, resampled cell means > 0.42).
# Columns run west -> east, rows north -> south.
HAND_ROWS = [
    '..................##....................',
    '.................####...................',
    '.................####...................',
    '.................####...................',
    '...........##....####...................',
    '..........####...####...................',
    '..........####...#++#....##.............',
    '..........####...####...####............',
    '..........####...####...####............',
    '..........####...####...####............',
    '..........#++#...####...#++#............',
    '..........####...####...####............',
    '..........####...####...####............',
    '....##....####...####...####............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...####...####...#++#...####............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...#++#...####...####...####............',
    '...####...#++#...####...#++#............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...####...####...####...####............',
    '...#++#...####...####...####............',
    '...####...####...####...####.....#####..',
    '...####...####...####...####....#####...',
    '...####...####...####...####...#####....',
    '..##########################..#####.....',
    '..##########################.#####......',
    '..###############################.......',
    '..##############################........',
    '..######----###################.........',
    '..################---#########..........',
    '...##########################...........',
    '...##########################...........',
    '...##########################...........',
    '....#########----############...........',
    '....########################............',
    '.....#######################............',
    '.....#######################............',
    '......#####################.............',
    '.......##----##############.............',
    '........##################..............',
    '.........#################..............',
    '..........#######---#####...............',
    '...........##############...............',
    '............############................',
    '.............##########.................',
    '..............########..................',
    '...............######...................',
    '.................##.....................',
]


def canvas(w, h, rgb):
    a = np.zeros((h, w, 3), np.float32)
    a[..., :] = rgb
    return a


def clamp(v):
    return int(max(0, min(255, round(v))))


def lerp(a, b, t):
    return tuple(clamp(a[i] + (b[i] - a[i]) * t) for i in range(3))


def pack_pixels(a, x0, y0, w, h, rgb):
    """Fill a pixel rect with a flat colour."""
    a[y0:y0 + h, x0:x0 + w] = rgb


def vline(a, x, y0, y1, rgb, width=1):
    y0, y1 = int(y0), int(y1)
    a[max(y0, 0):max(y1, 0), x:x + width] = rgb


def hline(a, x0, x1, y, rgb, height=1):
    a[y:y + height, max(int(x0), 0):max(int(x1), 0)] = rgb


def paint_shell_top(w, h):
    """Blue shell: left->right and top->bottom gradient, grooves, emblem."""
    a = np.zeros((h, w, 3), np.float32)
    for yy in range(h):
        for xx in range(w):
            tx, ty = xx / max(w - 1, 1), yy / max(h - 1, 1)
            base = lerp(SHELL_LEFT, SHELL_RIGHT, tx ** 0.85)
            # slight vertical shading: brighter top, darker bottom
            v = (ty - 0.5) * 0.10
            a[yy, xx] = (clamp(base[0] * (1 - v)), clamp(base[1] * (1 - v)),
                         clamp(base[2] * (1 - v)))
    # Outer bevel: the north edge meets the band (shadowed seam); the south
    # (near) and east rims carry a lit bevel lip like the official icon.
    hline(a, 0, w, 0, SHELL_EDGE_DK)
    hline(a, 0, w, 1, lerp(SHELL_TOP, SHELL_EDGE_DK, 0.45))
    hline(a, 0, w, h - 2, SHELL_EDGE_HI, 2)
    hline(a, 0, w, h - 4, lerp(SHELL_BOTTOM, SHELL_EDGE_HI, 0.55), 1)
    vline(a, w - 2, 0, h, SHELL_EDGE_HI, 2)
    vline(a, w - 4, 0, h, lerp(SHELL_RIGHT, SHELL_EDGE_HI, 0.45), 1)

    # Engraved groove lines (official icon layout, mapped to model units).
    # Coordinates are model units; convert to this region's pixel grid.
    ux = w / (spec.X1 - spec.XS)
    uz = h / (spec.Z1 - spec.ZB)

    def gx(x):
        return int(round((x - spec.XS) * ux))

    def gz(z):
        return int(round((z - spec.ZB) * uz))

    def groove(x=None, z=None, x0=None, x1=None, z0=None, z1=None):
        if x is not None:
            px = gx(x)
            y0 = gz(z0 if z0 is not None else spec.ZB)
            y1 = gz(z1 if z1 is not None else spec.Z1)
            vline(a, px, y0, y1, GROOVE_HI, 2)
            vline(a, px + 2, y0, y1, GROOVE_LO, 1)
        else:
            pz = gz(z)
            xa, xb = gx(x0), gx(x1)
            hline(a, xa, xb, pz, GROOVE_HI, 2)
            hline(a, xa, xb, pz + 2, GROOVE_LO, 1)

    # Left group: 4 vertical grooves with the short caps of the middle one.
    groove(x=3.10, z0=6.19, z1=11.95)
    groove(x=3.59, z0=5.49, z1=11.96)
    groove(x=4.24, z0=5.49, z1=6.72)
    groove(x=4.24, z0=10.71, z1=11.96)
    groove(x=4.86, z0=5.47, z1=11.95)
    # Right group: 3 long grooves, one split around the chip, one frame.
    groove(x=11.03, z0=5.35, z1=11.9)
    groove(x=11.64, z0=5.38, z1=6.85)
    groove(x=11.64, z0=10.48, z1=11.9)
    groove(x=12.24, z0=5.35, z1=11.9)
    # Chip recessed frame: a bright L-shaped border around the amber chip.
    cx0, cx1 = 12.55, 13.5
    cz0, cz1 = 9.18, 11.25
    fx0, fx1 = gx(cx0), gx(cx1)
    fz0, fz1 = gz(cz0), gz(cz1)
    vline(a, fx0 - 3, fz0 - 3, fz1 + 3, CHIP_FRAME, 2)
    vline(a, fx0 - 5, fz0, fz1 + 3, CHIP_FRAME_DK, 1)
    hline(a, fx0 - 5, fx1 + 3, fz0 - 4, CHIP_FRAME, 2)
    hline(a, fx0 - 5, fx1 + 3, fz0 - 2, CHIP_FRAME_DK, 1)
    hline(a, fx0 - 3, fx1 + 3, fz1 + 3, CHIP_FRAME, 2)

    # Emblem: outer dark ring + cream disc + handprint, centre matches the
    # official face (model x 7.77, z 8.54; ring radius 2.32 units).
    ecx = (7.73 - spec.XS) * ux
    ecz = (8.20 - spec.ZB) * uz
    r_out = 2.32 * ux
    r_in = 1.92 * ux
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    dx, dz = xx + 0.5 - ecx, yy + 0.5 - ecz
    # Circular in MODEL units (not pixels) so the on-model emblem is round.
    dz_u = dz / uz
    dx_u = dx / ux
    r_u = np.sqrt(dx_u * dx_u + dz_u * dz_u)
    ring = (r_u <= 2.32) & (r_u > 1.92)
    disc = r_u <= 1.92
    shade = np.clip((dx_u * 0.6 + dz_u * 0.8) / (2.32 * 1.6) + 0.5, 0, 1)
    for mask, base, hi, dk in (
            (ring, DISC_RING, DISC_RING_HI, DISC_RING_DK),
            (disc, CREAM, CREAM_HI, CREAM_DK)):
        ys, xs = np.where(mask)
        for yy0, xx0 in zip(ys, xs):
            t = shade[yy0, xx0]
            col = (lerp(dk, hi, t) if t > 0.5
                   else lerp(hi, dk, t * 2))
            col = lerp(dk, hi, t)
            a[yy0, xx0] = col

    # Handprint: paste the clean 40x54 hand art, scaled to the official ink box.
    rows = len(HAND_ROWS)
    cols = len(HAND_ROWS[0])
    # official ink box on the face: x 181..288, y 103..257 of the 480x373
    # rectified image -> model units (460 px = shell X span, 302 px = Z span).
    ink_x0 = spec.XS + (181 - 19) * (spec.X1 - spec.XS) / 460.0
    ink_x1 = spec.XS + (288 - 19) * (spec.X1 - spec.XS) / 460.0
    ink_z0 = spec.ZB + (103 - 41) * (spec.Z1 - spec.ZB) / 302.0
    ink_z1 = spec.ZB + (257 - 41) * (spec.Z1 - spec.ZB) / 302.0
    ix0, ix1 = int(round((ink_x0 - spec.XS) * ux)), int(round((ink_x1 - spec.XS) * ux))
    iz0, iz1 = int(round((ink_z0 - spec.ZB) * uz)), int(round((ink_z1 - spec.ZB) * uz))
    for ry in range(rows):
        py0 = iz0 + round(ry * (iz1 - iz0) / rows)
        py1 = iz0 + round((ry + 1) * (iz1 - iz0) / rows)
        if py1 <= py0:
            py1 = py0 + 1
        for rx in range(cols):
            ch = HAND_ROWS[ry][rx]
            if ch == '.':
                continue
            px0 = ix0 + round(rx * (ix1 - ix0) / cols)
            px1 = ix0 + round((rx + 1) * (ix1 - ix0) / cols)
            if px1 <= px0:
                px1 = px0 + 1
            if ch == '#':
                col = INK
            elif ch == '+':
                col = INK_SOFT
            elif ch == '-':
                col = INK_LIGHT
            else:
                continue
            a[py0:py1, px0:px1] = col
    return a


def paint_shell_s(w, h):
    """Thin blue top lip above the cream sleeve wall: light bevel + beige."""
    a = canvas(w, h, WALL)
    for yy in range(h):
        t = yy / max(h - 1, 1)
        a[yy, :] = lerp(WALL_HI, WALL, t)
    hline(a, 0, w, 0, SHELL_EDGE_HI)
    hline(a, 0, w, 1, lerp(SHELL_BOTTOM, WALL_HI, 0.55))
    hline(a, 0, w, h - 1, WALL_DK)
    return a


def paint_shell_e(w, h):
    """East lip of the blue shell above the cream sleeve."""
    a = canvas(w, h, WALL)
    for yy in range(h):
        t = yy / max(h - 1, 1)
        a[yy, :] = lerp(WALL_HI, WALL_DK, t)
    hline(a, 0, w, 0, SHELL_EDGE_HI)
    hline(a, 0, w, h - 1, WALL_DK)
    return a


def paint_band_top(w, h):
    a = canvas(w, h, BAND_TOP)
    for xx in range(w):
        t = xx / max(w - 1, 1)
        a[:, xx] = lerp(BAND_TOP, BAND_TOP_L, t ** 1.2)
    # light lip along the side facing the shell
    hline(a, 0, w, h - 1, BAND_EDGE)
    hline(a, 0, w, h - 2, lerp(BAND_TOP, BAND_EDGE, 0.35))
    # latch shadow at the west end
    pack_pixels(a, 0, 0, 2, h, BAND_SEAM)
    return a


def paint_band_n(w, h):
    a = canvas(w, h, BAND_N)
    hline(a, 0, w, h - 1, BAND_SEAM, 2)
    hline(a, 0, w, 0, BAND_EDGE)
    return a


def paint_band_s(w, h):
    # south face of the band is mostly covered by the shell; paint the seam.
    a = canvas(w, h, BAND_SEAM)
    return a


def paint_band_e(w, h):
    a = canvas(w, h, BAND_N)
    hline(a, 0, w, 0, BAND_EDGE)
    hline(a, 0, w, h - 1, BAND_SEAM)
    return a


def paint_band_w(w, h):
    a = canvas(w, h, BAND_S)
    hline(a, 0, w, 0, BAND_EDGE)
    return a


def paint_spine_top(w, h):
    a = canvas(w, h, SPINE_TOP)
    for xx in range(w):
        a[:, xx] = lerp(SPINE_TOP, (61, 78, 99), xx / max(w - 1, 1))
    # bright edge toward the shell and dark edge on the outside
    vline(a, w - 1, 0, h, SPINE_E)
    vline(a, 0, 0, h, (30, 39, 51))
    # the model hinge clamp sits on rows HZ0..HZ1: keep a thin shadow seam
    # along its south edge so the strap reads as resting on the spine
    hhline = int(round((spec.HZ1 - spec.ZB) * h / (spec.Z1 - spec.ZB)))
    if 0 <= hhline < h:
        hline(a, 0, w, hhline, (30, 39, 51))
    return a


def paint_spine_side(w, h, base, hi, lo, edge_top=True):
    a = canvas(w, h, base)
    if edge_top:
        hline(a, 0, w, 0, hi)
    hline(a, 0, w, h - 1, lo)
    return a


def paint_latch_top(w, h):
    a = canvas(w, h, LATCH_TOP)
    # top face: slightly lighter with a latch tongue toward the south
    for yy in range(h):
        a[yy, :] = lerp(lerp(LATCH_TOP, LATCH_HI, 0.45), LATCH_TOP, yy / max(h - 1, 1))
    hline(a, 0, w, 0, LATCH_HI)
    hline(a, 0, w, h - 1, LATCH_S)
    vline(a, w - 1, 0, h, LATCH_E)
    vline(a, w - 2, 0, h, LATCH_HI)
    # small notch line
    hline(a, 1, w - 1, int(round(h * 0.55)), LATCH_S)
    return a


def paint_latch_side(w, h, base, hi, lo):
    a = canvas(w, h, base)
    hline(a, 0, w, 0, hi)
    hline(a, 0, w, h - 1, lo)
    return a


def paint_hinge_top(w, h):
    """Copper clamp strap: flat brass top with a bright lip and dark edge."""
    a = canvas(w, h, HINGE_TOP)
    # flat copper face, slight lightening toward the shell (east)
    for xx in range(w):
        t = xx / max(w - 1, 1)
        a[:, xx] = lerp(HINGE_TOP, (166, 133, 106), t)
    hline(a, 0, w, 0, HINGE_HI)
    hline(a, 0, w, h - 1, HINGE_S)
    vline(a, 0, 0, h, HINGE_W)
    vline(a, w - 1, 0, h, HINGE_E)
    return a


def paint_chip_top(w, h):
    a = canvas(w, h, CHIP_TOP)
    # amber chip with a light upper-left face and subtle darker lower edge
    for yy in range(h):
        t = yy / max(h - 1, 1)
        col = lerp(CHIP_TOP_HI, CHIP_TOP, min(1.0, t * 1.6)) if t < 0.5 else lerp(CHIP_TOP, CHIP_TOP_DK, (t - 0.5) * 2)
        a[yy, :] = col
    # faint horizontal contact-grid lines
    for yy in range(3, h - 2, 4):
        hline(a, 2, w - 2, yy, CHIP_TOP_DK)
    hline(a, 0, w, 0, CHIP_TOP_HI)
    hline(a, 0, w, h - 1, CHIP_TOP_DK)
    vline(a, w - 1, 0, h, CHIP_TOP_DK)
    return a


def paint_chip_side(w, h, base):
    a = canvas(w, h, base)
    hline(a, 0, w, 0, lerp(base, (255, 240, 210), 0.3))
    hline(a, 0, w, h - 1, lerp(base, (120, 80, 30), 0.35))
    return a


def paint_chassis_s(w, h):
    """Near wall: cream sleeve band + blue stripe + dark port slots."""
    a = canvas(w, h, WALL)
    # rows: seam shadow top, beige body, blue stripe, beige shadow bottom
    for yy in range(h):
        t = yy / max(h - 1, 1)
        a[yy, :] = lerp(WALL_HI, WALL, min(1.0, t * 1.5)) if t < 0.55 else lerp(WALL, WALL_DK, (t - 0.55) / 0.45)
    hline(a, 0, w, 0, WALL_RIM)
    hline(a, 0, w, 1, lerp(WALL_HI, WALL_RIM, 0.4))
    sy = int(round(h * 0.44))
    hline(a, 0, w, sy, WALL_STRIPE, max(2, int(round(h * 0.20))))
    hline(a, 0, w, sy - 1, WALL_STRIPE_HI)
    hline(a, 0, w, sy + max(2, int(round(h * 0.20))), WALL_DK, 1)
    # ports: main long port under the chip area, corner port at east end
    ux = w / (spec.X1 - spec.X0)

    def gx(x):
        return int(round((x - spec.X0) * ux))

    py0 = int(round(h * 0.36))
    ph = max(2, int(round(h * 0.34)))
    pack_pixels(a, gx(11.30), py0, gx(12.55) - gx(11.30), ph, WALL_PORT)
    hline(a, gx(11.30), gx(12.55), py0, WALL_PORT_HI)
    pack_pixels(a, gx(13.05), py0, max(2, gx(13.60) - gx(13.05)), ph, WALL_PORT)
    hline(a, gx(13.05), gx(13.60), py0, WALL_PORT_HI)
    return a


def paint_chassis_e(w, h):
    a = canvas(w, h, WALL)
    for yy in range(h):
        t = yy / max(h - 1, 1)
        a[yy, :] = lerp(WALL_HI, WALL_DK, t)
    hline(a, 0, w, 0, WALL_RIM)
    return a


def paint_chassis_side(w, h, base, hi, lo):
    a = canvas(w, h, base)
    hline(a, 0, w, 0, hi)
    hline(a, 0, w, h - 1, lo)
    return a


def paint_chassis_down(w, h):
    """Underside: deep graphite with a few panel lines and screw dots."""
    a = canvas(w, h, UNDER)
    for yy in range(h):
        for xx in range(w):
            # soft centre glow
            d = abs(xx / (w - 1) - 0.5) * 2
            a[yy, xx] = lerp(UNDER, UNDER_HI, max(0.0, 1 - d) * 0.35)
    hline(a, 0, w, 0, UNDER_EDGE)
    hline(a, 0, w, h - 1, UNDER_EDGE)
    vline(a, 0, 0, h, UNDER_EDGE)
    vline(a, w - 1, 0, h, UNDER_EDGE)
    # panel seams
    hline(a, 6, w - 6, h // 2, (16, 18, 22), 2)
    vline(a, w // 2, 6, h - 6, (16, 18, 22), 2)
    # four rubber feet / screw dots
    for cx, cy in ((8, 8), (w - 9, 8), (8, h - 9), (w - 9, h - 9)):
        pack_pixels(a, cx - 1, cy - 1, 3, 3, (48, 54, 64))
        pack_pixels(a, cx, cy, 1, 1, (78, 86, 98))
    return a


# ------------------------------------------------------------------ driver ---
REGION_PAINTERS = {
    'shell_top': paint_shell_top,
    'shell_s': paint_shell_s,
    'shell_e': paint_shell_e,
    'band_top': paint_band_top,
    'band_n': paint_band_n,
    'band_s': paint_band_s,
    'band_e': paint_band_e,
    'band_w': paint_band_w,
    'spine_top': paint_spine_top,
    'spine_w': lambda w, h: paint_spine_side(w, h, SPINE_W, (55, 68, 86), SPINE_S),
    'spine_e': lambda w, h: paint_spine_side(w, h, SPINE_E, (92, 110, 136), SPINE_TOP),
    'spine_s': lambda w, h: paint_spine_side(w, h, SPINE_S, SPINE_E, (28, 38, 51)),
    'latch_top': paint_latch_top,
    'latch_n': lambda w, h: paint_latch_side(w, h, LATCH_N, (68, 84, 104), LATCH_S),
    'latch_s': lambda w, h: paint_latch_side(w, h, LATCH_S, LATCH_E, (32, 42, 55)),
    'latch_e': lambda w, h: paint_latch_side(w, h, LATCH_E, LATCH_HI, LATCH_S),
    'latch_w': lambda w, h: paint_latch_side(w, h, LATCH_W, LATCH_N, (36, 47, 60)),
    'hinge_top': paint_hinge_top,
    'hinge_n': lambda w, h: paint_latch_side(w, h, HINGE_N, HINGE_TOP, HINGE_S),
    'hinge_s': lambda w, h: paint_latch_side(w, h, HINGE_S, HINGE_E, HINGE_S),
    'hinge_e': lambda w, h: paint_latch_side(w, h, HINGE_E, HINGE_HI, HINGE_S),
    'hinge_w': lambda w, h: paint_latch_side(w, h, HINGE_W, HINGE_N, HINGE_W),
    'chip_top': paint_chip_top,
    'chip_n': lambda w, h: paint_chip_side(w, h, CHIP_SIDE),
    'chip_s': lambda w, h: paint_chip_side(w, h, lerp(CHIP_SIDE, (150, 100, 40), 0.35)),
    'chip_e': lambda w, h: paint_chip_side(w, h, lerp(CHIP_SIDE, (255, 220, 160), 0.2)),
    'chip_w': lambda w, h: paint_chip_side(w, h, lerp(CHIP_SIDE, (180, 125, 60), 0.2)),
    'chassis_s': paint_chassis_s,
    'chassis_n': lambda w, h: paint_chassis_side(w, h, WALL, WALL_HI, WALL_DK),
    'chassis_e': paint_chassis_e,
    'chassis_w': lambda w, h: paint_chassis_side(w, h, WALL, WALL_HI, WALL_DK),
    'chassis_down': paint_chassis_down,
}


def build_atlas():
    atlas = np.zeros((spec.ATLAS, spec.ATLAS, 3), np.uint8)
    # Fill the whole atlas with the shell panel colours' midpoint so any
    # stray texel outside a region cannot flash magenta.
    atlas[..., :] = (108, 136, 168)
    for name, (x, y, w, h) in spec.REGIONS.items():
        painter = REGION_PAINTERS[name]
        img = painter(w, h)
        img = np.clip(img, 0, 255).astype(np.uint8)
        atlas[y:y + h, x:x + w] = img
        # bleed border: replicate edge texels PAD pixels outward
        p = spec.PAD
        top = np.repeat(img[0:1, :, :], p, axis=0)
        bot = np.repeat(img[-1:, :, :], p, axis=0)
        left = np.repeat(img[:, 0:1, :], p, axis=1)
        right = np.repeat(img[:, -1:, :], p, axis=1)
        atlas[y - p:y, x:x + w] = top
        atlas[y + h:y + h + p, x:x + w] = bot
        atlas[y:y + h, x - p:x] = left
        atlas[y:y + h, x + w:x + w + p] = right
        atlas[y - p:y, x - p:x] = img[0, 0]
        atlas[y - p:y, x + w:x + w + p] = img[0, -1]
        atlas[y + h:y + h + p, x - p:x] = img[-1, 0]
        atlas[y + h:y + h + p, x + w:x + w + p] = img[-1, -1]
    return Image.fromarray(atlas, 'RGB')


# Palette budget for the shipped PNG: the flat-painted atlas has ~970 unique
# colours, almost all from the smooth shell gradient. Snapping to 160
# MAXCOVERAGE colours (kmeans refined) keeps every channel within 2/255 of
# the painted source while shrinking the file by ~40% (indexed PNG, 3.5 KB
# vs 6.0 KB truecolour). Deterministic for a given Pillow version.
PALETTE_COLORS = 160


def quantize_atlas(img):
    """RGB atlas -> indexed ('P') PNG image with a small shared palette."""
    return img.quantize(colors=PALETTE_COLORS,
                        method=Image.Quantize.MAXCOVERAGE,
                        dither=Image.Dither.NONE, kmeans=5)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--out', default=DEFAULT_OUT)
    ap.add_argument('--preview', default='')
    args = ap.parse_args()
    img = build_atlas()
    pal = quantize_atlas(img)
    os.makedirs(os.path.dirname(args.out), exist_ok=True)
    pal.save(args.out, optimize=True)
    print('wrote %s (%dx%d, %d bytes, %d colours)' % (
        args.out, pal.width, pal.height, os.path.getsize(args.out),
        len(pal.getpalette()) // 3))
    if args.preview:
        os.makedirs(args.preview, exist_ok=True)
        pal.convert('RGB').resize((pal.width * 2, pal.height * 2),
                                  Image.NEAREST).save(
            os.path.join(args.preview, 'terminal_atlas_2x.png'))


if __name__ == '__main__':
    main()
