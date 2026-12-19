"""Cuboid spec of the weapon-crate block.

Shared by the atlas painter (paint_atlas.py, plain Python) and the Blender
build (build_in_blender.py, bpy): one place decides where every cuboid sits
and which atlas texels each of its faces samples, so the Blender scene and
the exported Minecraft model cannot drift apart.

Crate space (all values in Minecraft model units, 16 per block):

    u  viewer's left -> right on the front (door) face
    t  top -> down
    d  front (door) plane -> back

Minecraft model space is a pure rotation of crate space
(x = W - u, y = H - t, z = d), and Blender space is another pure rotation
(bx = u, by = d, bz = H - t), so nothing is mirrored between the three.

The crate is one full cube with a door on each end. The body is a single
cuboid carrying the walls, the roof, the floor and the painted door
(shutter, lock rods, guides, bar); only what needs real depth is a cuboid
of its own:

  * the front frame (two pilasters, the rail, the sill) around the door
    recess, and the two skids under the body;
  * the two straps lying on the door;
  * the padlock, and the small plates whose detail needs more texels than
    the door has (lock rod heads, hazard window, number plate, data plate).

Everything in front of the door is mirrored onto the back, which is the
same door seen from the other side (`mirror` below). Both door faces
sample the front elevation; the back reads it mirrored in u.

Plates carry their outer face only. Their edges sit inside the door recess,
where every line of sight runs on into the door behind them, so an eye sees
the door there instead of an edge: nothing shows through. Everything lies
on a 1/8 unit grid. The front elevation carries 2 texels per unit across
and 4 down (the shutter needs the rows), a side 2 x 2, the roof 1 x 1.

Vanilla facts this file relies on (1.21.1 NeoForm sources):
  * FaceInfo / BlockFaceUV: side faces are un-mirrored seen from outside
    (texture u -> viewer's right, v -> down); up face texture top = north;
    down face texture top = south.
  * BlockElement: from/to within [-16, 32]; element rotation is a single
    axis with angle in {-45, -22.5, 0, 22.5, 45}.
"""
import math

# Registry id placeholder; the scripts derive every file name from it.
BLOCK_ID = 'weapon_crate'

W = H = D = 16.0
PW = 1.0               # pilaster width
FRAME = 0.5            # depth of the front frame = depth of the door recess
RAIL = 0.5             # top rail height
SK0, SK1 = 13.5, 15.0  # sill band; the skids run from SK1 to the ground (t = 16)

ATLAS_W = ATLAS_H = 64

# Elevations: name -> (x, y, w, h) in atlas px.
#   front  u -> x, t -> y
#   side   d -> x, t -> y, front post on the left (the u = W side seen from
#          outside)
#   top    (W - u) -> x, d -> y (texture top = front edge)
REGIONS = {
    'front': (0, 0, 32, 64),
    'side': (32, 0, 32, 32),
    'top': (48, 48, 16, 16),
}
# Texels per crate unit on each elevation: (across, down).
TEXELS = {'front': (2, 4), 'side': (2, 2), 'top': (1, 1)}

# Islands: parts too small for the elevation grid, name -> (x, y, w, h).
# They fill the rest of the south-east quarter around the roof elevation.
IX, IY = 32, 32
ISLANDS = {
    'label': (IX, IY, 19, 13),               # number plate, two lines of digits
    'strap': (IX + 19, IY, 3, 16),           # strap long faces
    'window': (IX + 22, IY, 10, 15),         # hazard window, 5 texels/unit
    'padlock_arch': (IX, IY + 16, 10, 8),    # shackle
    'padlock_body': (IX + 1, IY + 24, 8, 8), # centred under the arch
    'head': (IX + 10, IY + 16, 6, 6),        # lock rod head (bracket + cam)
    'data': (IX + 9, IY + 25, 7, 7),         # small data plate on the shutter
}
# Single-texel flats: name -> (x, y). A face maps to the middle 3/4 of its
# texel, so no filtering mode can reach the neighbouring colour.
FLATS = {name: (IX + i, IY + 13) for i, name in enumerate((
    'rail', 'shadow', 'foot', 'floor', 'rubber', 'steel', 'steel_d',
    'brass', 'brass_d'))}

PARTS = []


def box(name, u0, u1, t0, t1, d0, d1, faces=None, uv=None, rot=None,
        skip=(), **tags):
    """Append a cuboid. `faces` restricts emission (None = all six); `uv`
    overrides the default mapping per face; extra keyword tags are kept."""
    PARTS.append(dict(name=name, u0=u0, u1=u1, t0=t0, t1=t1, d0=d0, d1=d1,
                      faces=faces, uv=uv or {}, rot=rot, skip=tuple(skip),
                      **tags))
    return PARTS[-1]


def flat(name):
    return ('flat', name)


def mirror(p, name):
    """The twin of a part that stands in front of the door, on the back door:
    the same cuboid after a half turn about the vertical through the cube's
    centre (u -> W - u, d -> D - d), so the back reads like the front. Face
    names follow the sides (north <-> south, east <-> west) and keep their UV
    rules; a rotation keeps its axis and its angle changes sign."""
    swap = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east',
            'up': 'up', 'down': 'down'}
    q = dict(p)
    q.update(name=name, u0=W - p['u1'], u1=W - p['u0'],
             d0=D - p['d1'], d1=D - p['d0'],
             faces=tuple(swap[f] for f in p['faces']) if p['faces'] else None,
             uv={swap[f]: rule for f, rule in p['uv'].items()},
             skip=tuple(swap[f] for f in p['skip']), rot=None)
    if p['rot']:
        r = p['rot']
        q['rot'] = dict(axis=r['axis'], angle=-r['angle'],
                        origin=(W - r['origin'][0], r['origin'][1],
                                D - r['origin'][2]))
    return q


# ---------------------------------------------------------------- layout ----
ROD_UC = (2.25, 6.25, 9.25, 12.25)   # lock rod centres; a rod is 1/2 wide

# Depth layers inside the front recess (front -> back)
D_STRAP = (0.125, 0.375)             # straps lying on the door
D_PADLOCK = (0.125, 0.375)           # padlock body
D_ARCH = (0.25, FRAME)               # its shackle, against the door
D_PLATE = (0.375, FRAME)             # plates lying on the door

# ---- body: walls, roof, floor and the painted door -------------------------
# It stops half a unit short of both ends: a door recess on every side.
box('body', 0.0, W, 0.0, SK1, FRAME, D - FRAME, uv={'down': flat('floor')})

# ---- front frame around the door recess -------------------------------------
# The pilasters stand on the skids and their backs lie on the body, so they
# need neither a bottom nor a back face.
box('pilaster_l', 0.0, PW, 0.0, SK1, 0.0, FRAME,
    faces=('north', 'east', 'west', 'up'))
box('pilaster_r', W - PW, W, 0.0, SK1, 0.0, FRAME,
    faces=('north', 'west', 'east', 'up'))
box('rail_front', PW, W - PW, 0.0, RAIL, 0.0, FRAME,
    faces=('north', 'up', 'down'), uv={'down': flat('shadow')})
box('sill', PW, W - PW, SK0, SK1, 0.0, FRAME,
    faces=('north', 'up', 'down'), uv={'up': flat('rail'),
                                        'down': flat('shadow')})

# two skid beams under the body, each from the front face to the back face:
# they are the crate's only feet, so both bottom corners of every side are
# closed. Their sides sample the foot band of the side elevation (uniform),
# so no rule has to mind which end is the front; front and back faces take
# the feet of the front elevation (the default rules).
SKID_BAND = (0, 30, 32, 32)
SKID_UV = {'down': flat('foot'), 'east': ('rect',) + SKID_BAND,
           'west': ('rect',) + SKID_BAND}
box('skid_l', 0.0, 7.0, SK1, H, 0.0, D, skip=('up',), uv=SKID_UV)
box('skid_r', 9.0, W, SK1, H, 0.0, D, skip=('up',), uv=SKID_UV)

# ---- plates on the door: fronts only (see the module docstring) -------------
box('hazard_window', 12.5, 14.5, 1.5, 4.5, *D_PLATE, faces=('north',),
    uv={'north': ('island', 'window')})
box('label_plate', 12.5, 14.5, 5.5, 6.5, *D_PLATE, faces=('north',),
    uv={'north': ('island', 'label')})
box('data_plate', 3.25, 4.5, 11.0, 12.25, *D_PLATE, faces=('north',),
    uv={'north': ('island', 'data')})

# ---- lock rod heads: one plate on top of every painted rod ------------------
for i, uc in enumerate(ROD_UC):
    box('rod_head_%d' % i, uc - 0.5, uc + 0.5, RAIL, 1.5, *D_PLATE,
        faces=('north',), uv={'north': ('island', 'head')})

# ---- padlock on the junction rod -------------------------------------------
PU = ROD_UC[2]
box('padlock_body', PU - 0.375, PU + 0.375, 7.625, 8.5, *D_PADLOCK,
    faces=('north', 'east', 'west', 'up', 'down'),
    uv={'north': ('island', 'padlock_body'), 'east': flat('brass_d'),
        'west': flat('brass_d'), 'up': flat('brass'), 'down': flat('brass_d')})
# Wider than the body below it, so its underside shows beside it.
box('padlock_arch', PU - 0.5, PU + 0.5, 6.75, 7.625, *D_ARCH,
    faces=('north', 'east', 'west', 'up', 'down'),
    uv={'north': ('island', 'padlock_arch'), 'east': flat('steel_d'),
        'west': flat('steel_d'), 'up': flat('steel'),
        'down': flat('steel_d')})

# ---- straps on the door ------------------------------------------------------
STRAP_UV = {'north': ('island', 'strap'), 'east': flat('rubber'),
            'west': flat('rubber')}
# Strap A runs diagonally. Both ends sit inside the rail and the sill (a
# tilted end is out of sight there); it emerges from under them. The three
# numbers are on the 1/64 grid, where the exporter snaps them too:
#   HH  half length  = 13.5 / (2 cos 22.5 deg)  = 7.3066 -> 7.3125
#   CU  centre u     = 3.5 + 7 tan 22.5 deg     = 6.3995 -> 6.40625
# (3.5 is where the strap meets the roof, the middle of its line there.)
STRAP_T = 7.0                       # rotation centre (crate t)
STRAP_HH = 7.3125                   # half length before rotation
STRAP_CU = 6.40625                  # rotation centre (crate u)
box('strap_a_front', STRAP_CU - 0.625, STRAP_CU + 0.625,
    STRAP_T - STRAP_HH, STRAP_T + STRAP_HH, *D_STRAP,
    rot=dict(axis='z', angle=-22.5, origin=(STRAP_CU, STRAP_T, 0.25)),
    faces=('north', 'east', 'west'), uv=STRAP_UV)
# Strap B is vertical and butts the rail above and the sill below.
SB = (9.875, 11.125)
box('strap_b_front', *SB, RAIL, SK0, *D_STRAP,
    faces=('north', 'east', 'west'), uv=STRAP_UV)

# ---- the back door -----------------------------------------------------------
# Everything in front of the door lies within the depth of the front frame
# (d <= FRAME); the skids and the body run through. Each of those parts gets
# its twin on the back door.
for _p in list(PARTS):
    if _p['d1'] <= FRAME + 1e-9:
        _name = _p['name'].replace('_front', '_back')
        PARTS.append(mirror(_p, _name if _name != _p['name']
                            else _p['name'] + '_back'))


# ------------------------------------------------------------------ UV ------
def _r(name):
    x, y, _w, _h = REGIONS[name]
    return x, y


def default_rule(p, face):
    if face == 'north':
        return ('front',)
    if face == 'south':
        return ('frontmirror',)          # the back door, read from behind
    if face == 'east':
        return ('sideflip',)
    if face == 'west':
        return ('side',)
    if face == 'up':
        return ('top',)
    return flat('shadow')              # undersides: ceilings of recesses


def uv_px(p, face):
    """Atlas pixel rect [x0, y0, x1, y1] a face samples (top-left origin)."""
    rule = p['uv'].get(face) or default_rule(p, face)
    kind = rule[0]
    u0, u1, t0, t1, d0, d1 = p['u0'], p['u1'], p['t0'], p['t1'], p['d0'], p['d1']
    if kind in ('front', 'frontmirror'):
        x, y = _r('front')
        ku, kt = TEXELS['front']
        a, b = (u0, u1) if kind == 'front' else (W - u1, W - u0)
        return (x + a * ku, y + t0 * kt, x + b * ku, y + t1 * kt)
    if kind in ('side', 'sideflip'):
        x, y = _r('side')
        kd, kt = TEXELS['side']
        a, b = (d0, d1) if kind == 'side' else (D - d1, D - d0)
        return (x + a * kd, y + t0 * kt, x + b * kd, y + t1 * kt)
    if kind == 'top':                 # texture top = front edge, x runs toward u = 0
        x, y = _r('top')
        ku, kd = TEXELS['top']
        return (x + (W - u1) * ku, y + d0 * kd, x + (W - u0) * ku, y + d1 * kd)
    if kind == 'rect':
        x, y = _r('side')
        return (x + rule[1], y + rule[2], x + rule[3], y + rule[4])
    if kind == 'island':
        x, y, w, h = ISLANDS[rule[1]]
        return (x, y, x + w, y + h)
    if kind == 'flat':
        x, y = FLATS[rule[1]]
        return (x + 0.125, y + 0.125, x + 0.875, y + 0.875)
    raise ValueError(kind)


FACES = ('down', 'up', 'north', 'south', 'west', 'east')


def emitted_faces(p):
    faces = p['faces'] or FACES
    return [f for f in FACES if f in faces and f not in p['skip']]


def to_mc(p):
    """Crate-space cuboid -> Minecraft model element fields."""
    frm = [W - p['u1'], H - p['t1'], p['d0']]
    to = [W - p['u0'], H - p['t0'], p['d1']]
    rot = None
    if p['rot']:
        r = p['rot']
        rot = dict(origin=[W - r['origin'][0], H - r['origin'][1], r['origin'][2]],
                   axis=r['axis'], angle=r['angle'])
    return frm, to, rot


def cullface(p, face):
    """Block boundary a face lies flush on (hidden behind an opaque neighbour)."""
    if p['rot']:
        return None
    lim = {'east': ('u0', 0.0), 'west': ('u1', W),
           'down': ('t1', H), 'up': ('t0', 0.0),
           'north': ('d0', 0.0), 'south': ('d1', D)}[face]
    if abs(p[lim[0]] - lim[1]) < 1e-9:
        return face
    return None


def face_vertices(p, face):
    """World (crate space) corners of a face in vanilla's FaceInfo order,
    element rotation applied."""
    x0, x1 = W - p['u1'], W - p['u0']
    y0, y1 = H - p['t1'], H - p['t0']
    z0, z1 = p['d0'], p['d1']
    v = {
        'down': [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)],
        'up': [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)],
        'north': [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)],
        'south': [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
        'west': [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)],
        'east': [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
    }[face]
    if p['rot']:
        r = p['rot']
        ox, oy, oz = W - r['origin'][0], H - r['origin'][1], r['origin'][2]
        a = math.radians(r['angle'])
        c, s = math.cos(a), math.sin(a)
        out = []
        for x, y, z in v:
            dx, dy, dz = x - ox, y - oy, z - oz
            if r['axis'] == 'z':
                dx, dy = dx * c - dy * s, dx * s + dy * c
            elif r['axis'] == 'x':
                dy, dz = dy * c - dz * s, dy * s + dz * c
            else:
                dz, dx = dz * c - dx * s, dx * s + dz * c
            out.append((ox + dx, oy + dy, oz + dz))
        return out
    return v


def to_blender(p):
    """Crate-space cuboid -> (centre, size, rotation) in Blender axes
    (bx = u, by = d, bz = H - t)."""
    cu = (p['u0'] + p['u1']) / 2
    cd = (p['d0'] + p['d1']) / 2
    ct = (p['t0'] + p['t1']) / 2
    size = (p['u1'] - p['u0'], p['d1'] - p['d0'], p['t1'] - p['t0'])
    rot = None
    if p['rot']:
        r = p['rot']
        pivot = (r['origin'][0], r['origin'][2], H - r['origin'][1])
        # MC +Z -> Blender +Y, MC +X -> Blender -X, MC +Y -> Blender +Z.
        ang = {'x': -r['angle'], 'y': r['angle'], 'z': r['angle']}[r['axis']]
        ax = {'x': 'X', 'y': 'Z', 'z': 'Y'}[r['axis']]
        rot = (ax, math.radians(ang), pivot)
    return (cu, cd, H - ct), size, rot


def uv_units(px_rect):
    """Atlas pixel rect -> Minecraft UV (0..16 spans the whole texture)."""
    x0, y0, x1, y1 = px_rect
    return [round(x0 * 16.0 / ATLAS_W, 6), round(y0 * 16.0 / ATLAS_H, 6),
            round(x1 * 16.0 / ATLAS_W, 6), round(y1 * 16.0 / ATLAS_H, 6)]


def model_json(p):
    """Minecraft element for one cuboid."""
    frm, to, rot = to_mc(p)
    faces = {}
    for f in emitted_faces(p):
        face = {'uv': uv_units(uv_px(p, f)), 'texture': '#0'}
        cf = cullface(p, f)
        if cf:
            face['cullface'] = cf
        faces[f] = face
    el = {'from': [round(v, 6) for v in frm], 'to': [round(v, 6) for v in to],
          'faces': faces}
    if rot:
        el['rotation'] = {'origin': [round(v, 6) for v in rot['origin']],
                          'axis': rot['axis'], 'angle': rot['angle']}
    return el


def build_model():
    return {
        'credit': 'CS2-Box weapon crate (scripts/weapon-crate)',
        'texture_size': [ATLAS_W, ATLAS_H],
        'parent': 'minecraft:block/block',
        'textures': {'0': 'csgobox:block/' + BLOCK_ID,
                     'particle': 'csgobox:block/' + BLOCK_ID},
        'elements': [model_json(p) for p in PARTS],
    }


if __name__ == '__main__':
    import json
    import sys
    sys.stdout.write(json.dumps(build_model(), indent=1))
