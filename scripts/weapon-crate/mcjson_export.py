"""Export Blender cuboid objects to a Minecraft Java block model.

Run inside Blender (build_in_blender.py does it after every build; it can
also be run on its own once the project has been edited by hand):

    blender build/tmp/weapon-crate/weapon_crate.blend \
        --python scripts/weapon-crate/mcjson_export.py -- --out FILE

The rules are the format's, not ours: every exported object must be a mesh
of at most six quads whose vertices form one axis-aligned box in object
space, and object rotation may use one axis in 22.5 degree steps. Face UVs
are read from the active UV layer (Blender's bottom-up v is flipped to
Minecraft's top-down v); a face flush on the block boundary gets a matching
cullface. Whole numbers are written as ints (`16`, not `16.0`). Blender
space maps to Minecraft space by a pure rotation
(mc_x = 16 - bx, mc_y = bz, mc_z = by), so nothing is mirrored.
"""
import json
import math

import bpy
from mathutils import Vector

FACE_OF = {(1, 0, 0): 'east', (-1, 0, 0): 'west', (0, 1, 0): 'up',
           (0, -1, 0): 'down', (0, 0, 1): 'south', (0, 0, -1): 'north'}


def b2mc(p):
    """Blender world point -> Minecraft model point."""
    return Vector((16.0 - p.x, p.z, p.y))


def _snap(v, step=1.0 / 64.0):
    return round(round(v / step) * step, 6)


def _n(v):
    """An integral value goes out as an int: `15` reads exactly like `15.0`
    and is two bytes shorter, a few hundred times over."""
    v = float(v)
    return int(v) if v.is_integer() else v


def object_rotation(obj):
    """None or (mc_axis, mc_angle): single-axis 22.5-degree rotation."""
    e = obj.rotation_euler
    used = [(a, math.degrees(getattr(e, a))) for a in ('x', 'y', 'z')
            if abs(math.degrees(getattr(e, a))) > 1e-6]
    if not used:
        return None
    if len(used) != 1:
        raise ValueError('%s: rotation must use a single axis, got %s'
                         % (obj.name, used))
    axis, angle = used[0]
    if abs(abs(angle) - round(abs(angle) / 22.5) * 22.5) > 1e-4:
        raise ValueError('%s: rotation angle %s is not a 22.5 degree step'
                         % (obj.name, angle))
    # Blender +X is Minecraft -X; Blender +Y is Minecraft +Z; +Z is +Y.
    return ({'x': 'x', 'y': 'z', 'z': 'y'}[axis],
            angle if axis in ('y', 'z') else -angle)


def face_name(obj, poly):
    """Minecraft face of a polygon: its object-space normal (from the
    vertex order, not the cached loop normals), snapped to the nearest axis."""
    co = [obj.data.vertices[i].co for i in poly.vertices]
    n = (co[1] - co[0]).cross(co[2] - co[0])
    if obj.matrix_world.to_3x3().determinant() < 0:   # mirrored object
        n.negate()
    mc = (-n.x, n.z, n.y)
    key = max(FACE_OF, key=lambda k: k[0] * mc[0] + k[1] * mc[1] + k[2] * mc[2])
    return FACE_OF[key]


def export_element(obj):
    me = obj.data
    if len(me.polygons) > 6 or any(len(p.loop_indices) != 4 for p in me.polygons):
        raise ValueError('%s: expected up to six quads, got %d faces'
                         % (obj.name, len(me.polygons)))
    if me.uv_layers.active is None:
        raise ValueError('%s: no active UV layer' % obj.name)
    rot = object_rotation(obj)
    mw = obj.matrix_world
    loc, rotm, _scale = mw.decompose()
    rotm = rotm.to_matrix()
    def world(c):
        p = mw @ c
        if rot:                       # unrotate about the object's own origin
            p = loc + rotm.transposed() @ (p - loc)
        return b2mc(p)

    pts = [world(v.co) for v in me.vertices]
    # The mesh only carries the visible faces; the full cuboid lives in the
    # object's box_min / box_max properties (object space). Objects created
    # by hand without them fall back to the mesh bounds.
    lo = obj.get('box_min')
    hi = obj.get('box_max')
    box = ([world(Vector((x, y, z))) for x in (lo[0], hi[0])
            for y in (lo[1], hi[1]) for z in (lo[2], hi[2])]
           if lo is not None and hi is not None else pts)
    frm = [_n(_snap(min(p[i] for p in box))) for i in range(3)]
    to = [_n(_snap(max(p[i] for p in box))) for i in range(3)]

    uv_layer = me.uv_layers.active
    faces = {}
    for poly in me.polygons:
        mc_face = face_name(obj, poly)
        own = [pts[i] for i in poly.vertices]      # this face's corners only
        us, vs = [], []
        for li in poly.loop_indices:
            u, v = uv_layer.data[li].uv
            us.append(u * 16.0)
            vs.append((1.0 - v) * 16.0)
        face = {'uv': [_n(_snap(min(us), 1.0 / 512.0)), _n(_snap(min(vs), 1.0 / 512.0)),
                       _n(_snap(max(us), 1.0 / 512.0)), _n(_snap(max(vs), 1.0 / 512.0))],
                'texture': '#0'}
        axis, sign = {'east': (0, 16.0), 'west': (0, 0.0), 'up': (1, 16.0),
                      'down': (1, 0.0), 'south': (2, 16.0), 'north': (2, 0.0)}[mc_face]
        if not rot and all(abs(p[axis] - sign) < 1e-5 for p in own):
            face['cullface'] = mc_face   # flush on the block boundary
        faces[mc_face] = face
    el = {'from': frm, 'to': to, 'faces': faces}
    if rot:
        el['rotation'] = {'origin': [_n(_snap(c)) for c in b2mc(loc)],
                          'axis': rot[0], 'angle': round(rot[1], 4)}
    return el


def export_collection(name='WeaponCrate'):
    coll = bpy.data.collections.get(name)
    if coll is None:
        raise ValueError('collection %r not found' % name)
    objs = [o for o in coll.all_objects if o.type == 'MESH']
    objs.sort(key=lambda o: (o.get('mc_index', 1 << 30), o.name))
    return [export_element(o) for o in objs]


def write_model(path, elements, template):
    """Write the model; `template` supplies everything but the elements.
    Elements are compact (one per line, no padding: the file is read by the
    game, not by people), which keeps diffs reviewable at a fifth of the
    padded size."""
    lines = ['{']
    for k, v in template.items():
        if k != 'elements':
            lines.append('\t%s: %s,' % (json.dumps(k), json.dumps(v)))
    lines.append('\t"elements": [')
    lines.append(',\n'.join('\t\t' + json.dumps(e, separators=(',', ':'))
                            for e in elements))
    lines.append('\t]')
    lines.append('}')
    with open(path, 'w', encoding='utf-8', newline='\n') as f:
        f.write('\n'.join(lines) + '\n')
    return path
