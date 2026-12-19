#!/usr/bin/env python3
"""Check the weapon-crate block model against the format and against itself.

    python scripts/weapon-crate/check_model.py [--model FILE | --spec]

Without options it reads the exported model. --spec audits what spec.py
produces right now instead, so a spec edit can be vetted before a Blender
round re-exports it.

What it proves:
  * the file on disk is exactly what spec.py produces (the Blender export
    has not drifted from the spec), and the texture it points at exists;
  * vanilla's rules: from/to inside [-16, 32], one rotation axis with an
    angle in {-45, -22.5, 0, 22.5, 45}, 1..6 known faces, UVs inside the
    atlas, cullface names valid;
  * the crate is a full cube: every face, rotated or not, lies inside
    [0, 16] on all three axes, and its outline is closed: above the skids
    the top and all four sides are covered edge to edge by faces lying
    flush on the block boundary. Below and behind the door, an open spot
    on the boundary must show another face to an eye looking straight in
    (the door set back in its recess, the floor over the gap between the
    skids); this is what catches a corner knocked out of the outline;
  * no see-through. A cuboid may omit faces that no eye can reach (buried
    inside another cuboid, or facing a sealed cavity). It may also omit a
    face where every line of sight runs on into the front of another face
    (a plate without edges: the eye sees the door behind it there, so the
    plate only looks thinner from the side); such faces are counted as
    `backed` and accepted. A missing face is a hole when some line of sight
    reaches the open spot and finds no face behind it, because in game back
    faces are culled and nothing else would stop the eye there;
  * no visible z-fight. Two faces in one plane with the same facing flicker
    wherever they overlap and the eye can look at them. Overlaps the eye
    cannot reach are counted but accepted;
  * no dead weight (reported, not a failure): emitted faces no eye can ever
    look at are listed, so the spec can drop them. A face only counts as
    dead when dense samples and a fine direction set agree, because a face
    seen through a slit is seen from few angles.

The geometry audits answer one question, "can an eye outside see this
point?", with rays: a ray is stopped by a face it leaves through the front
side (that face is rendered for an eye at the ray's far end); crossing a
face from behind does not stop it, as in game. For a missing face the ray
is then continued past the spot: it must run into the front side of some
face, or the eye looks straight through.
Exit status is non-zero when anything fails.
"""
import argparse
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import spec  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
ASSETS = os.path.join(ROOT, 'common', 'src', 'main', 'resources',
                      'assets', 'csgobox')
DEFAULT = os.path.join(ASSETS, 'models', 'block', spec.BLOCK_ID + '.json')
FACE_AXIS = {'east': (0, 1), 'west': (0, -1), 'up': (1, 1), 'down': (1, -1),
             'south': (2, 1), 'north': (2, -1)}
FACE_ORDER = ('down', 'up', 'north', 'south', 'west', 'east')
EPS = 1.0 / 256.0        # "just outside a face" in model units


# --------------------------------------------------------------- geometry ----
def face_quad(frm, to, face):
    """Corners in vanilla's FaceInfo order, before element rotation."""
    x0, x1, y0, y1, z0, z1 = frm[0], to[0], frm[1], to[1], frm[2], to[2]
    quads = {
        'down': [(x0, y0, z1), (x0, y0, z0), (x1, y0, z0), (x1, y0, z1)],
        'up': [(x0, y1, z0), (x0, y1, z1), (x1, y1, z1), (x1, y1, z0)],
        'north': [(x1, y1, z0), (x1, y0, z0), (x0, y0, z0), (x0, y1, z0)],
        'south': [(x0, y1, z1), (x0, y0, z1), (x1, y0, z1), (x1, y1, z1)],
        'west': [(x0, y1, z0), (x0, y0, z0), (x0, y0, z1), (x0, y1, z1)],
        'east': [(x1, y1, z1), (x1, y0, z1), (x1, y0, z0), (x1, y1, z0)],
    }
    return quads[face]


def rotate(p, rot, inverse=False):
    """Element rotation about its origin (BlockElement.getRotation)."""
    if not rot:
        return p
    ox, oy, oz = rot['origin']
    a = math.radians(rot['angle'])
    if inverse:
        a = -a
    c, s = math.cos(a), math.sin(a)
    x, y, z = p[0] - ox, p[1] - oy, p[2] - oz
    if rot['axis'] == 'z':
        x, y = x * c - y * s, x * s + y * c
    elif rot['axis'] == 'x':
        y, z = y * c - z * s, y * s + z * c
    else:
        z, x = z * c - x * s, z * s + x * c
    return (ox + x, oy + y, oz + z)


def _sub(a, b):
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def _cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0])


def _dot(a, b):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def world_faces(el):
    """[(face, poly, plane)] of an element's emitted faces, rotation applied.
    `plane` is the coordinate on the face normal's axis, None for a face
    that the element rotation tilted."""
    rot = el.get('rotation')
    out = []
    for face in FACE_ORDER:
        if face not in el['faces']:
            continue
        poly = [rotate(p, rot) for p in face_quad(el['from'], el['to'], face)]
        axis = FACE_AXIS[face][0]
        vals = [p[axis] for p in poly]
        out.append((face, poly, vals[0] if max(vals) - min(vals) < 1e-6 else None))
    return out


def inside(box, q):
    """q strictly inside an element's cuboid."""
    frm, to, rot = box
    p = rotate(q, rot, inverse=True)
    return all(frm[k] + 1e-7 < p[k] < to[k] - 1e-7 for k in range(3))


def project(poly, axis):
    others = [k for k in range(3) if k != axis]
    return [(p[others[0]], p[others[1]]) for p in poly]


def strictly_inside(poly2, p, margin):
    """p inside a convex polygon, farther than `margin` from every edge."""
    sign = 0
    for i in range(len(poly2)):
        x0, y0 = poly2[i]
        x1, y1 = poly2[(i + 1) % len(poly2)]
        c = (x1 - x0) * (p[1] - y0) - (y1 - y0) * (p[0] - x0)
        if abs(c) <= margin:
            return False
        s = 1 if c > 0 else -1
        if sign and s != sign:
            return False
        sign = s
    return True


def overlaps(a, b):
    """Convex polygons overlap with positive area (separating axis test)."""
    def normals(poly):
        return [(-(poly[(i + 1) % len(poly)][1] - poly[i][1]),
                 poly[(i + 1) % len(poly)][0] - poly[i][0])
                for i in range(len(poly))]
    for nx, ny in normals(a) + normals(b):
        pa = [p[0] * nx + p[1] * ny for p in a]
        pb = [p[0] * nx + p[1] * ny for p in b]
        if max(pa) <= min(pb) + 1e-7 or max(pb) <= min(pa) + 1e-7:
            return False
    return True


def grid(n, lengths):
    """Fractions (s, t) across a quad: an n*n interior grid and, given the
    quad's two edge `lengths`, a line of points 1/32 unit inside every edge
    (a face may show only along one edge, like the sill of the door recess).
    The 0.37 offset keeps the samples off the midpoints and seams the
    layout is built from."""
    k = 0.37
    pts = [((i + k) / n, (j + k) / n) for i in range(n) for j in range(n)]
    if lengths:
        es = min(0.4, 1.0 / 32.0 / lengths[0])
        et = min(0.4, 1.0 / 32.0 / lengths[1])
        pts += [((i + k) / n, et) for i in range(n)]
        pts += [((i + k) / n, 1.0 - et) for i in range(n)]
        pts += [(es, (i + k) / n) for i in range(n)]
        pts += [(1.0 - es, (i + k) / n) for i in range(n)]
    return pts


def samples(poly, n, ring=False):
    """Points inside a quad (bilinear between its corners)."""
    a, b, c, d = poly
    lengths = None
    if ring:
        lengths = [math.sqrt(sum((b[i] - a[i]) ** 2 for i in range(3))),
                   math.sqrt(sum((d[i] - a[i]) ** 2 for i in range(3)))]
    out = []
    for s, t in grid(n, lengths):
        out.append(tuple(a[k] * (1 - s) * (1 - t) + b[k] * s * (1 - t)
                         + c[k] * s * t + d[k] * (1 - s) * t
                         for k in range(3)))
    return out


# ------------------------------------------------------------- visibility ----
def _sphere(n):
    """n directions spread over the sphere (Fibonacci lattice, poles on z:
    the horizontal rays, the ones that look along a face into a slit, land
    about every degree)."""
    out = []
    ga = math.pi * (3.0 - math.sqrt(5.0))
    for i in range(n):
        z = 1.0 - 2.0 * (i + 0.5) / n
        r, a = math.sqrt(max(0.0, 1.0 - z * z)), ga * i
        out.append((r * math.cos(a), r * math.sin(a), z))
    return out


def _directions():
    """26 lattice directions plus 64 spread over the sphere."""
    dirs = [(float(x), float(y), float(z))
            for x in (-1, 0, 1) for y in (-1, 0, 1) for z in (-1, 0, 1)
            if x or y or z]
    return dirs + _sphere(64)


DIRS = _directions()
FINE = _sphere(256)             # second opinion before a face is called unused
DENSE = DIRS + FINE


def ray_hit(origin, direction, poly, front=True):
    """The ray crosses the quad through its front side: leaving it when
    `front` (the face is drawn for an eye at the ray's far end), entering
    it otherwise (an eye at the ray's origin sees it where the ray passes)."""
    a, b, c, d = poly
    face = _dot(_cross(_sub(b, a), _sub(c, a)), direction)
    if face <= 1e-9 if front else face >= -1e-9:
        return False                                    # tilted the other way
    for tri in ((a, b, c), (a, c, d)):
        e1, e2 = _sub(tri[1], tri[0]), _sub(tri[2], tri[0])
        pvec = _cross(direction, e2)
        det = _dot(e1, pvec)
        if abs(det) < 1e-12:
            continue
        s = _sub(origin, tri[0])
        u = _dot(s, pvec) / det
        if u < -1e-9 or u > 1 + 1e-9:
            continue
        qvec = _cross(s, e1)
        v = _dot(direction, qvec) / det
        if v < -1e-9 or u + v > 1 + 1e-9:
            continue
        if _dot(e2, qvec) / det > 1e-7:
            return True
    return False


class Shell:
    """The emitted faces as ray targets. Axis-aligned faces sit in buckets
    by (axis, sign); the ones an element rotation tilted are tested alone.
    Every record carries its index in `faces`, so one face can be left out
    of the shell (see `free`)."""

    def __init__(self, model):
        self.faces = []       # (element index, face, poly, plane)
        self.buckets = {}     # (axis, sign) -> [(plane, i1, i2, lo0, hi0, lo1, hi1, idx)]
        self.tilted = []
        for i, el in enumerate(model['elements']):
            for face, poly, plane in world_faces(el):
                idx = len(self.faces)
                self.faces.append((i, face, poly, plane))
                if plane is None:
                    self.tilted.append((idx, poly))
                    continue
                axis, sign = FACE_AXIS[face]
                i1, i2 = [k for k in range(3) if k != axis]
                p2 = project(poly, axis)
                # A rotated element can keep a face on one plane (the
                # diagonal strap's front) while turning its outline, so its
                # box is only a first test; the quad itself decides then.
                self.buckets.setdefault((axis, sign), []).append(
                    (plane, i1, i2, min(p[0] for p in p2), max(p[0] for p in p2),
                     min(p[1] for p in p2), max(p[1] for p in p2), idx,
                     poly if el.get('rotation') else None))

    def free(self, o, v, skip=None):
        """No face fronts an eye at the far end of the ray from o along v.
        `skip` is the index of one face to leave out."""
        for (axis, sign), recs in self.buckets.items():
            va = v[axis]
            if sign * va <= 1e-9:
                continue                 # seen from behind there: culled
            oa = o[axis]
            for rec in recs:
                plane, i1, i2, lo0, hi0, lo1, hi1, idx, exact = rec
                if idx == skip:
                    continue
                t = (plane - oa) / va
                if t <= 1e-7:
                    continue
                h = o[i1] + v[i1] * t
                if h < lo0 - 1e-7 or h > hi0 + 1e-7:
                    continue
                h = o[i2] + v[i2] * t
                if lo1 - 1e-7 <= h <= hi1 + 1e-7:
                    if exact is not None and not ray_hit(o, v, exact):
                        continue
                    return False
        return not any(ray_hit(o, v, poly)
                       for idx, poly in self.tilted if idx != skip)

    def fronts(self, o, v):
        """The ray from o along v runs into the front side of a face: an
        eye behind o, looking along v, sees that face where the ray passes."""
        for (axis, sign), recs in self.buckets.items():
            va = v[axis]
            if sign * va >= -1e-9:
                continue                 # parallel, or leaving a front side
            oa = o[axis]
            for rec in recs:
                plane, i1, i2, lo0, hi0, lo1, hi1, idx, exact = rec
                t = (plane - oa) / va
                if t <= 1e-7:
                    continue
                h = o[i1] + v[i1] * t
                if h < lo0 - 1e-7 or h > hi0 + 1e-7:
                    continue
                h = o[i2] + v[i2] * t
                if lo1 - 1e-7 <= h <= hi1 + 1e-7:
                    if exact is not None and not ray_hit(o, v, exact,
                                                         front=False):
                        continue
                    return True
        return any(ray_hit(o, v, poly, front=False)
                   for _idx, poly in self.tilted)


def _see_through(shell, s, dirs):
    """Some line of sight reaches the open spot s and, continued past it,
    finds no face: the eye looks straight through the model there."""
    for v in dirs:
        if shell.free(s, v) and not shell.fronts(s, (-v[0], -v[1], -v[2])):
            return True
    return False


def seen(shell, o, normal=None, skip=None, dense=False):
    """An eye outside can look at o. With `normal` = (axis, sign), only
    from the side that direction points to, where such a face is seen from.
    `dense` adds the fine direction set."""
    first = []
    axis = sign = 0
    if normal is not None:
        axis, sign = normal
        v = [0.0, 0.0, 0.0]
        v[axis] = float(sign)
        first.append(tuple(v))
    for v in first + (DENSE if dense else DIRS):
        if normal is not None:
            length = math.sqrt(v[0] ** 2 + v[1] ** 2 + v[2] ** 2)
            if v[axis] * sign <= 0.1 * length:
                continue
        if shell.free(o, v, skip):
            return True
    return False


# ----------------------------------------------------------------- audits ----
def audit_holes(model, boxes, shell):
    """Missing faces an eye outside can look at: ([see-through], [backed]).
    A face is backed when every open spot on it is reached only by lines of
    sight that run on into another face; the fine direction set is asked
    before a face counts as backed, since a line through a slit is nearly
    horizontal."""
    holes, backed = [], []
    for i, el in enumerate(model['elements']):
        rot = el.get('rotation')
        for face in FACE_ORDER:
            if face in el['faces']:
                continue
            axis, sign = FACE_AXIS[face]
            open_spot = through = False
            for s0 in samples(face_quad(el['from'], el['to'], face), 3):
                s = list(rotate(s0, rot))
                s[axis] += sign * EPS                 # just outside the face
                if any(inside(b, s) for b in boxes):
                    continue                          # buried in a cuboid
                s = tuple(s)
                if not any(shell.free(s, v) for v in DIRS):
                    continue                          # sealed off
                open_spot = True
                if _see_through(shell, s, DIRS) or _see_through(shell, s, FINE):
                    holes.append((i, face, s))
                    through = True
                    break
            if open_spot and not through:
                backed.append((i, face))
    return holes, backed


def audit_zfight(model, shell):
    """([visible], [unreachable]): coplanar, same-facing, overlapping pairs."""
    groups = {}
    for rec in shell.faces:
        if rec[3] is not None:
            key = (FACE_AXIS[rec[1]][0], FACE_AXIS[rec[1]][1], round(rec[3], 6))
            groups.setdefault(key, []).append(rec)
    visible, unreachable = [], []
    for (axis, sign, plane), recs in groups.items():
        for a in range(len(recs)):
            for b in range(a + 1, len(recs)):
                p2a, p2b = project(recs[a][2], axis), project(recs[b][2], axis)
                if not overlaps(p2a, p2b):
                    continue
                x0 = max(min(p[0] for p in p2a), min(p[0] for p in p2b))
                x1 = min(max(p[0] for p in p2a), max(p[0] for p in p2b))
                y0 = max(min(p[1] for p in p2a), min(p[1] for p in p2b))
                y1 = min(max(p[1] for p in p2a), max(p[1] for p in p2b))
                pts = [(x0 + (i + 0.5) / 4 * (x1 - x0), y0 + (j + 0.5) / 4 * (y1 - y0))
                       for i in range(4) for j in range(4)]
                pts = [p for p in pts if strictly_inside(p2a, p, 1e-9)
                       and strictly_inside(p2b, p, 1e-9)] or [((x0 + x1) / 2, (y0 + y1) / 2)]
                hit = False
                for p in pts:
                    s = [0.0, 0.0, 0.0]
                    s[axis] = plane + sign * EPS
                    i1, i2 = [k for k in range(3) if k != axis]
                    s[i1], s[i2] = p
                    if seen(shell, tuple(s), (axis, sign)):
                        hit = True
                        break
                (visible if hit else unreachable).append((recs[a], recs[b], axis, plane))
    return visible, unreachable


CELL = 8          # outline samples per unit (the spec lies on a 1/8 grid)


def audit_envelope(model, shell):
    """The block boundary, one cell per 1/8 unit on each of its six planes.

    The top and both flanks must be flush with faces everywhere above the
    skids, and both flanks below them too: an open cell there is a notch in
    the outline, whatever may be behind it. The two door faces above the
    skids may be open where the recess has a face behind it. Under the
    body, open cells are the gap between the skids: from below an eye must
    see the floor there, and on both door faces the gap may only open where
    it runs straight through from one to the other.
    Returns ([problems], cells backed by a face)."""
    problems, backed = [], 0
    n = int(16 * CELL)
    y_skid = int(round((16.0 - spec.SK1) * CELL))   # body bottom, in MC y cells
    under = [[False] * n for _ in range(n)]         # open cells of the floor
    for face in FACE_ORDER:                         # the floor comes first
        axis, sign = FACE_AXIS[face]
        bound = 16.0 if sign > 0 else 0.0
        i1, i2 = [k for k in range(3) if k != axis]
        cover = [[False] * n for _ in range(n)]
        for _i, f, poly, plane in shell.faces:
            if f != face or plane is None or abs(plane - bound) > 1e-6:
                continue
            p2 = project(poly, axis)
            c0 = [int(math.floor(min(p[k] for p in p2) * CELL + 1e-6))
                  for k in range(2)]
            c1 = [int(math.ceil(max(p[k] for p in p2) * CELL - 1e-6))
                  for k in range(2)]
            for a in range(max(c0[0], 0), min(c1[0], n)):
                for b in range(max(c0[1], 0), min(c1[1], n)):
                    cover[a][b] = True

        def looks_at_face(a, b):
            o = [0.0, 0.0, 0.0]
            o[axis] = bound - sign * EPS            # just inside the cube
            o[i1] = (a + 0.5) / CELL
            o[i2] = (b + 0.5) / CELL
            v = [0.0, 0.0, 0.0]
            v[axis] = -float(sign)                  # straight into the block
            return shell.fronts(tuple(o), tuple(v))

        gaps, see_through = [], []
        for a in range(n):
            for b in range(n):
                if cover[a][b]:
                    continue
                y = None if axis == 1 else (a if i1 == 1 else b)   # up the side
                if face == 'down':
                    under[a][b] = True
                    kind = 'backed' if looks_at_face(a, b) else 'see-through'
                elif face in ('east', 'west', 'up'):
                    kind = 'gap'
                elif y >= y_skid:                   # a door face, in its recess
                    kind = 'backed' if looks_at_face(a, b) else 'see-through'
                elif all(under[a][z] for z in range(n)):
                    kind = 'backed'                 # i1 is MC x: a gap through
                else:
                    kind = 'gap'                    # a pocket or a corner knocked out
                if kind == 'backed':
                    backed += 1
                else:
                    (gaps if kind == 'gap' else see_through).append((a, b))
        if gaps:
            problems.append('outline gap: %s side of the block boundary is open '
                            'at %d cells, e.g. x=%s y=%s'
                            % (face, len(gaps), round((gaps[0][0] + 0.5) / CELL, 3),
                               round((gaps[0][1] + 0.5) / CELL, 3)))
        if see_through:
            problems.append('see-through: %s side of the block boundary has '
                            '%d open cells with nothing behind, e.g. x=%s y=%s'
                            % (face, len(see_through),
                               round((see_through[0][0] + 0.5) / CELL, 3),
                               round((see_through[0][1] + 0.5) / CELL, 3)))
    return problems, backed


def audit_unused(model, shell):
    """Emitted faces no eye outside can look at. A face is dispensable when
    every spot of it stays out of view with the face itself left out of the
    shell: nothing behind it shows there either, so it is never drawn.
    Samples are dense and a face only counts as unused when the fine
    direction set agrees: a face seen through a slit is seen from few
    angles, and dropping one of those opens a hole."""
    unused = []
    for idx, (i, face, poly, plane) in enumerate(shell.faces):
        el = model['elements'][i]
        rot = el.get('rotation')
        a, b, c, _d = poly
        n = _cross(_sub(b, a), _sub(c, a))
        ln = math.sqrt(_dot(n, n))
        n = [k / ln for k in n]
        normal = FACE_AXIS[face] if plane is not None else None
        pts = [tuple(rotate(s0, rot)[k] + n[k] * EPS for k in range(3))
               for s0 in samples(face_quad(el['from'], el['to'], face), 6, ring=True)]
        if any(seen(shell, s, normal, skip=idx) for s in pts):
            continue                       # in view: usually the first ray
        if not any(seen(shell, s, normal, skip=idx, dense=True) for s in pts):
            unused.append((i, face))
    return unused


# ------------------------------------------------------------------- main ----
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--model', default=DEFAULT)
    ap.add_argument('--spec', action='store_true',
                    help='audit spec.build_model() instead of the file')
    args = ap.parse_args()
    problems = []

    with open(args.model, encoding='utf-8') as f:
        on_disk = json.load(f)
    wanted = spec.build_model()
    model = wanted if args.spec else on_disk
    names = [p['name'] for p in spec.PARTS]
    if len(set(names)) != len(names):
        problems.append('duplicate part names in spec')

    def name(i):
        return names[i] if i < len(names) else '#%d' % i

    if not args.spec:
        if on_disk['elements'] != wanted['elements']:
            problems.append('the model file differs from spec.py: re-run the '
                            'Blender build to re-export (--spec audits the spec)')
        texture = model['textures'].get('particle')
        if texture != 'csgobox:block/' + spec.BLOCK_ID:
            problems.append('particle texture is %r' % texture)
        png = os.path.join(ASSETS, 'textures', 'block', spec.BLOCK_ID + '.png')
        if not os.path.isfile(png):
            problems.append('missing texture ' + os.path.relpath(png, ROOT))
        else:
            try:
                from PIL import Image
                with Image.open(png) as img:
                    if list(img.size) != model['texture_size']:
                        problems.append('texture is %s, model says texture_size %s'
                                        % (list(img.size), model['texture_size']))
            except ImportError:
                print('(Pillow missing: texture size not checked)')

    quads = 0
    by_face = {}
    for i, el in enumerate(model['elements']):
        for v in el['from'] + el['to']:
            if not -16.0 <= v <= 32.0:
                problems.append('element %d %s: coordinate %s outside [-16, 32]'
                                % (i, name(i), v))
        fs = el['faces']
        if not 1 <= len(fs) <= 6:
            problems.append('element %d %s: %d faces' % (i, name(i), len(fs)))
        rot = el.get('rotation')
        if rot and (rot['axis'] not in 'xyz'
                    or min(abs(rot['angle'] - a) for a in (-45, -22.5, 0, 22.5, 45)) > 1e-6):
            problems.append('element %d %s: illegal rotation %s' % (i, name(i), rot))
        for face, f in fs.items():
            if face not in FACE_AXIS:
                problems.append('element %d %s: unknown face %s' % (i, name(i), face))
                continue
            uv = f['uv']
            if len(uv) != 4 or min(uv) < 0 or max(uv) > 16:
                problems.append('element %d %s %s: uv outside the atlas: %s'
                                % (i, name(i), face, uv))
            if uv[0] >= uv[2] or uv[1] >= uv[3]:
                problems.append('element %d %s %s: degenerate uv %s' % (i, name(i), face, uv))
            if 'cullface' in f and f['cullface'] not in FACE_AXIS:
                problems.append('element %d %s %s: bad cullface' % (i, name(i), face))
        for face, poly, _plane in world_faces(el):
            quads += 1
            by_face[face] = by_face.get(face, 0) + 1
            for p in poly:
                if any(c < -1e-6 or c > 16 + 1e-6 for c in p):
                    problems.append('element %d %s %s: leaves the block cube at %s'
                                    % (i, name(i), face, tuple(round(c, 4) for c in p)))

    shell = Shell(model)
    boxes = [(el['from'], el['to'], el.get('rotation')) for el in model['elements']]
    holes, backed = audit_holes(model, boxes, shell)
    for i, face, s in holes:
        problems.append('see-through: element %d %s has no %s face and an eye '
                        'looks straight in at %s'
                        % (i, name(i), face, tuple(round(c, 4) for c in s)))
    outline, env_backed = audit_envelope(model, shell)
    problems.extend(outline)
    visible, unreachable = audit_zfight(model, shell)
    for ra, rb, axis, plane in visible:
        problems.append('z-fight: %s %s / %s %s share %s=%s in view'
                        % (name(ra[0]), ra[1], name(rb[0]), rb[1], 'xyz'[axis], plane))
    unused = audit_unused(model, shell)

    print('model      %s' % ('spec.py' if args.spec else os.path.relpath(args.model, ROOT)))
    print('elements   %d   quads %d   %s' % (
        len(model['elements']), quads,
        ' '.join('%s=%d' % kv for kv in sorted(by_face.items()))))
    print('rotated    %d   cullfaces %d' % (
        sum(1 for el in model['elements'] if 'rotation' in el),
        sum(1 for el in model['elements'] for f in el['faces'].values() if 'cullface' in f)))
    print('holes      %d see-through missing faces' % len(holes))
    print('backed     %d omitted faces an eye sees the surface behind'
          ' (accepted)' % len(backed))
    print('envelope   %s, %d open cells backed by a face (door recess, under'
          ' the skids)' % ('closed' if not outline else 'OPEN', env_backed))
    print('z-fight    %d pairs in view, %d unreachable (accepted)'
          % (len(visible), len(unreachable)))
    print('unused     %d faces never in view%s' % (
        len(unused), ': ' + ', '.join('%s %s' % (name(i), f) for i, f in unused)
        if unused else ''))
    if problems:
        print('FAILED (%d):' % len(problems))
        for p in problems:
            print('  - ' + p)
        return 1
    print('OK: format, cube bounds, shell closed, no z-fight in view'
          + ('' if args.spec else ', file matches spec'))
    return 0


if __name__ == '__main__':
    sys.exit(main())
