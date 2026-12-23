"""Cuboid spec of the terminal item model (Dead Hand Terminal redraw).

Shared by the atlas painter (paint_atlas.py), the validator (check_model.py)
and the preview renderer (render_preview.py). Seven cuboids carry real depth
(chassis, blue top shell, back band, left spine, latch, hinge, amber chip);
every colour, groove and the handprint emblem live in one 256x256 atlas at
16 texels per model unit.

Model space follows Minecraft's item convention:

    x  0 (west)  -> 16 (east)     long axis
    y  0 (down)  -> 16 (up)       thickness (the card lies flat in XZ)
    z  0 (north) -> 16 (south)    short axis; the south edge is the near
                                  edge in the GUI and carries the ports

The GUI display rotation [40, 327, 0] shows up + south + east exactly like
the CS2 inventory icon of the Dead Hand Terminal (latch at the far left,
navy band along the far edge, spine along the left, amber chip at the near
right corner).

The emitted JSON is kept compact for a small on-disk footprint: element
names and the credit line are omitted (vanilla ignores both), display
fields equal to the vanilla defaults are left out, `particle` points at
`#0`, and faces use the bare texture key `0` instead of `#0` (both forms
resolve identically in every supported MC version).

Vanilla face UV rules (verified on the 1.21.1 recompile classes):
  * side faces are seen un-mirrored from outside (u -> viewer's right,
    v -> down);
  * the up face puts texture top at north and texture left at west;
  * the down face puts texture top at south.

All coordinates sit on a 1/100 grid so the emitted JSON needs no float
precision trimming.
"""

TEXTURE_NAME = 'csgobox:item/terminal_palette'
ATLAS = 256
PAD = 2                 # empty + replicated border around every region
PX = 16                 # texels per model unit

# ---------------------------------------------------------------- geometry ---
X0, X1 = 2.40, 13.60    # long axis (west -> east)
Z0, Z1 = 4.00, 12.00    # short axis (north -> south)
Y0, Y1, Y2 = 7.46, 7.98, 8.30   # bottom, chassis/shell seam, shell top
Y3, Y4 = 8.42, 8.54             # raised band / spine / chip, latch top

XS = 2.82               # spine east edge (x)
ZB = 4.96               # back band south edge (z)

LX1, LZ1 = 3.10, 5.04   # latch east / south edges
CX0, CX1, CZ0, CZ1 = 12.72, 13.50, 9.37, 10.97   # amber chip
HX0, HX1, HZ0, HZ1 = 2.30, 2.88, 11.58, 11.78    # hinge clamp wraps the spine top
HY0, HY1 = 8.42, 8.54


def _px(units):
    return max(1, int(round(units * PX)))


# Region sizes in texels (w, h), derived from the geometry so the texel
# density is uniform at PX texels per unit everywhere.
REGION_SIZE = {
    'shell_top': (_px(X1 - XS), _px(Z1 - ZB)),
    'shell_s': (_px(X1 - XS), _px(Y2 - Y1)),
    'shell_e': (_px(Z1 - ZB), _px(Y2 - Y1)),
    'band_top': (_px(X1 - X0), _px(ZB - Z0)),
    'band_n': (_px(X1 - X0), _px(Y3 - Y1)),
    'band_s': (_px(X1 - X0), _px(Y3 - Y1)),
    'band_e': (_px(ZB - Z0), _px(Y3 - Y1)),
    'band_w': (_px(ZB - Z0), _px(Y3 - Y1)),
    'spine_top': (_px(XS - X0), _px(Z1 - ZB)),
    'spine_w': (_px(Z1 - ZB), _px(Y3 - Y1)),
    'spine_e': (_px(Z1 - ZB), _px(Y3 - Y1)),
    'spine_s': (_px(XS - X0), _px(Y3 - Y1)),
    'latch_top': (_px(LX1 - X0), _px(LZ1 - Z0)),
    'latch_n': (_px(LX1 - X0), _px(Y4 - Y3)),
    'latch_s': (_px(LX1 - X0), _px(Y4 - Y3)),
    'latch_e': (_px(LZ1 - Z0), _px(Y4 - Y3)),
    'latch_w': (_px(LZ1 - Z0), _px(Y4 - Y3)),
    'hinge_top': (_px(HX1 - HX0), _px(HZ1 - HZ0)),
    'hinge_n': (_px(HX1 - HX0), _px(HY1 - HY0)),
    'hinge_s': (_px(HX1 - HX0), _px(HY1 - HY0)),
    'hinge_e': (_px(HZ1 - HZ0), _px(HY1 - HY0)),
    'hinge_w': (_px(HZ1 - HZ0), _px(HY1 - HY0)),
    'chip_top': (_px(CX1 - CX0), _px(CZ1 - CZ0)),
    'chip_n': (_px(CX1 - CX0), _px(Y3 - Y2)),
    'chip_s': (_px(CX1 - CX0), _px(Y3 - Y2)),
    'chip_e': (_px(CZ1 - CZ0), _px(Y3 - Y2)),
    'chip_w': (_px(CZ1 - CZ0), _px(Y3 - Y2)),
    'chassis_s': (_px(X1 - X0), _px(Y1 - Y0)),
    'chassis_n': (_px(X1 - X0), _px(Y1 - Y0)),
    'chassis_e': (_px(Z1 - Z0), _px(Y1 - Y0)),
    'chassis_w': (_px(Z1 - Z0), _px(Y1 - Y0)),
    'chassis_down': (64, 48),
}

# Deterministic shelf packing: tall/wide pieces first so the atlas stays
# dense and stable across runs.
_PACK_ORDER = sorted(REGION_SIZE, key=lambda name: (-REGION_SIZE[name][1],
                                                   -REGION_SIZE[name][0], name))


def pack_regions():
    """name -> (x, y, w, h) of the painted interior (excludes the PAD border).

    MaxRects / best-short-side-fit: shelf packing leaves rows too empty for
    these very flat 256-texel-wide strips.
    """
    placed = {}
    free = [(0, 0, ATLAS, ATLAS)]          # x, y, w, h
    for name in _PACK_ORDER:
        w, h = REGION_SIZE[name]
        cw, ch = w + 2 * PAD, h + 2 * PAD
        best = None
        for fx, fy, fw, fh in free:
            if cw <= fw and ch <= fh:
                score = (min(fw - cw, fh - ch), max(fw - cw, fh - ch))
                if best is None or score < best[0]:
                    best = (score, fx, fy)
        if best is None:
            raise SystemExit('atlas overflow at region %s (%d,%d)' % (name, w, h))
        _, px, py = best
        placed[name] = (px + PAD, py + PAD, w, h)
        # split every free rect against the placed cell (MaxRects)
        ncw, nch = cw, ch
        split = []
        for fx, fy, fw, fh in free:
            if px >= fx + fw or px + ncw <= fx or py >= fy + fh or py + nch <= fy:
                split.append((fx, fy, fw, fh))
                continue
            if px > fx:
                split.append((fx, fy, px - fx, fh))
            if px + ncw < fx + fw:
                split.append((px + ncw, fy, fx + fw - (px + ncw), fh))
            if py > fy:
                split.append((fx, fy, fw, py - fy))
            if py + nch < fy + fh:
                split.append((fx, py + nch, fw, fy + fh - (py + nch)))
        # drop rectangles contained in another
        pruned = []
        for i, a in enumerate(split):
            if any(i != j and b[0] <= a[0] and b[1] <= a[1]
                   and b[0] + b[2] >= a[0] + a[2]
                   and b[1] + b[3] >= a[1] + a[3]
                   for j, b in enumerate(split)):
                continue
            pruned.append(a)
        free = pruned
    return placed


REGIONS = pack_regions()


def _n(value):
    value = float(value)
    return int(value) if value.is_integer() else round(value, 4)


def uv_units(rect):
    """Atlas pixel rect -> Minecraft UV (0..16 spans the whole texture)."""
    x, y, w, h = rect
    s = 16.0 / ATLAS
    return [_n(x * s), _n(y * s), _n((x + w) * s), _n((y + h) * s)]


# ---------------------------------------------------------------- elements ---
# name -> (from, to, {face: region})
ELEMENTS = [
    ('chassis', (X0, Y0, Z0), (X1, Y1, Z1), {
        'down': 'chassis_down',
        'north': 'chassis_n', 'south': 'chassis_s',
        'east': 'chassis_e', 'west': 'chassis_w',
    }),
    ('shell', (XS, Y1, ZB), (X1, Y2, Z1), {
        'up': 'shell_top', 'south': 'shell_s', 'east': 'shell_e',
    }),
    ('back_band', (X0, Y1, Z0), (X1, Y3, ZB), {
        'up': 'band_top', 'north': 'band_n', 'south': 'band_s',
        'east': 'band_e', 'west': 'band_w',
    }),
    ('spine', (X0, Y1, ZB), (XS, Y3, Z1), {
        'up': 'spine_top', 'west': 'spine_w', 'east': 'spine_e',
        'south': 'spine_s',
    }),
    ('latch', (X0, Y3, Z0), (LX1, Y4, LZ1), {
        'up': 'latch_top', 'north': 'latch_n', 'south': 'latch_s',
        'east': 'latch_e', 'west': 'latch_w',
    }),
    ('hinge', (HX0, HY0, HZ0), (HX1, HY1, HZ1), {
        'up': 'hinge_top', 'north': 'hinge_n', 'south': 'hinge_s',
        'east': 'hinge_e', 'west': 'hinge_w',
    }),
    ('chip', (CX0, Y2, CZ0), (CX1, Y3, CZ1), {
        'up': 'chip_top', 'north': 'chip_n', 'south': 'chip_s',
        'east': 'chip_e', 'west': 'chip_w',
    }),
]

DISPLAY = {
    'thirdperson_righthand': {'rotation': [70, 225, 0],
                              'translation': [0, 2, 0],
                              'scale': [0.5, 0.5, 0.5]},
    'thirdperson_lefthand': {'rotation': [70, 135, 0],
                             'translation': [0, 2, 0],
                             'scale': [0.5, 0.5, 0.5]},
    'firstperson_righthand': {'rotation': [75, -20, 0],
                              'translation': [1, 3.5, 0],
                              'scale': [0.55, 0.55, 0.55]},
    'firstperson_lefthand': {'rotation': [75, 20, 0],
                             'translation': [-1, 3.5, 0],
                             'scale': [0.55, 0.55, 0.55]},
    'gui': {'rotation': [40, 327, 0],
            'translation': [0, 0, 0],
            'scale': [1.0, 1.0, 1.0]},
    'ground': {'rotation': [0, 0, 0],
               'translation': [0, 3, 0],
               'scale': [0.45, 0.45, 0.45]},
    'fixed': {'rotation': [90, 0, 0],
              'translation': [0, 0, 0],
              'scale': [0.6, 0.6, 0.6]},
    'head': {'rotation': [90, 0, 0],
             'translation': [0, 14.5, 0]},
}


def element_json(name, frm, to, faces):
    out_faces = {}
    for face in ('down', 'up', 'north', 'south', 'west', 'east'):
        if face in faces:
            out_faces[face] = {'uv': uv_units(REGIONS[faces[face]]),
                               'texture': '0'}
    return {
        'from': [_n(v) for v in frm],
        'to': [_n(v) for v in to],
        'faces': out_faces,
    }


_DISPLAY_DEFAULTS = {'rotation': [0, 0, 0], 'translation': [0, 0, 0],
                     'scale': [1, 1, 1]}


def compact_display():
    """Drop display fields that equal vanilla's ItemTransform defaults."""
    out = {}
    for context, transform in DISPLAY.items():
        kept = {}
        for field in ('rotation', 'translation', 'scale'):
            value = [_n(v) for v in transform.get(field,
                                                  _DISPLAY_DEFAULTS[field])]
            if value != _DISPLAY_DEFAULTS[field]:
                kept[field] = value
        out[context] = kept
    return out


def build_model():
    elements = []
    for name, frm, to, faces in ELEMENTS:
        elements.append(element_json(name, frm, to, faces))
    return {
        'texture_size': [ATLAS, ATLAS],
        'textures': {'0': TEXTURE_NAME, 'particle': '#0'},
        'elements': elements,
        'display': compact_display(),
    }


if __name__ == '__main__':
    import json
    import sys
    sys.stdout.write(json.dumps(build_model(), separators=(',', ':'),
                                ensure_ascii=False))
