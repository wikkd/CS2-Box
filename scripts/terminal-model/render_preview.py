#!/usr/bin/env python3
"""Software renderer for the terminal item model (no Minecraft needed).

Renders the model with nearest-neighbour texture sampling, vanilla face
shading and the item `display` transforms so the atlas, UV orientation and
silhouette can be checked in a couple of seconds:

    python scripts/terminal-model/render_preview.py --out DIR

Views:
  gui        vanilla inventory icon (display.gui transform, orthographic,
             y up like Minecraft's item model space)
  gui_sheet  four neighbouring GUI rotations side by side
  hero       isometric orbit at yaw 35, pitch 35
  top/front/back/left/right  flat orthographic views of the model

Only the `display.gui` rotation is used for the icon view; the other views
project model space directly.
"""
import argparse
import json
import math
import os
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import spec  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
MODEL = os.path.join(ROOT, 'common', 'src', 'main', 'resources', 'assets',
                     'csgobox', 'models', 'item', 'terminal.json')
TEXTURE = os.path.join(ROOT, 'common', 'src', 'main', 'resources', 'assets',
                       'csgobox', 'textures', 'item', 'terminal_palette.png')

# Vanilla FaceInfo corner order, unit cube (0/1 per axis).
FACE_CORNERS = {
    'down':  [(0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)],
    'up':    [(0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)],
    'north': [(1, 1, 0), (1, 0, 0), (0, 0, 0), (0, 1, 0)],
    'south': [(0, 1, 1), (0, 0, 1), (1, 0, 1), (1, 1, 1)],
    'west':  [(0, 1, 0), (0, 0, 0), (0, 0, 1), (0, 1, 1)],
    'east':  [(1, 1, 1), (1, 0, 1), (1, 0, 0), (1, 1, 0)],
}
# Corner uv indices matching BlockFaceUV (u0,v0),(u0,v1),(u1,v1),(u1,v0).
UV_CORNERS = [(0, 0), (0, 1), (1, 1), (1, 0)]
FACE_SHADE = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8,
              'west': 0.6, 'east': 0.6}


def rot_matrix(rx, ry, rz):
    """JOML Quaternionf.rotationXYZ: rotation equals Rx @ Ry @ Rz."""
    ax, ay, az = map(math.radians, (rx, ry, rz))
    cx, sx = math.cos(ax), math.sin(ax)
    cy, sy = math.cos(ay), math.sin(ay)
    cz, sz = math.cos(az), math.sin(az)
    Rx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]])
    Ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    Rz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]])
    return Rx @ Ry @ Rz


def model_faces(model, atlas):
    """[(face_name, poly (4x3 model units), uv_px (4x2), shade)]."""
    tex = np.array(atlas.convert('RGB'))
    th, tw = tex.shape[:2]
    out = []
    for el in model['elements']:
        x0, y0, z0 = el['from']
        x1, y1, z1 = el['to']
        for face, f in el['faces'].items():
            corners = FACE_CORNERS[face]
            poly = np.array([(x1 if c[0] else x0, y1 if c[1] else y0,
                              z1 if c[2] else z0) for c in corners],
                            dtype=np.float64)
            u0, v0, u1, v1 = f['uv']
            uv = []
            for cu, cv in UV_CORNERS:
                u = u0 + (u1 - u0) * cu
                v = v0 + (v1 - v0) * cv
                uv.append((u / 16.0 * tw - 0.5, v / 16.0 * th - 0.5))
            out.append((face, poly, np.array(uv, dtype=np.float64),
                        FACE_SHADE[face]))
    return out, tex


def render(faces, tex, width, height, matrix, scale, centre=None,
           bg=(35, 35, 35), ortho=True, light=0.0):
    if centre is None:
        centre = (width / 2, height / 2)
    img = np.zeros((height, width, 3), np.float32)
    img[:] = bg
    zbuf = np.full((height, width), -1e9, np.float32)
    th, tw = tex.shape[:2]
    for face, poly, uv, shade in faces:
        p = (poly / 16.0 - 0.5) @ matrix.T
        if ortho:
            # model +Y is up, image +y is down
            sx = p[:, 0] * scale + centre[0]
            sy = -p[:, 1] * scale + centre[1]
            sz = p[:, 2]
        else:
            sx, sy, sz = p[:, 0], p[:, 1], p[:, 2]
        # degenerate face culling (facing away from camera along +Z)
        a, b, c = p[0], p[1], p[2]
        n = np.cross(b - a, c - a)
        if n[2] <= 1e-9:
            continue
        for tri in ((0, 1, 2), (0, 2, 3)):
            i0, i1, i2 = tri
            x0 = int(max(math.floor(min(sx[i0], sx[i1], sx[i2])), 0))
            x1 = int(min(math.ceil(max(sx[i0], sx[i1], sx[i2])), width - 1)) + 1
            y0 = int(max(math.floor(min(sy[i0], sy[i1], sy[i2])), 0))
            y1 = int(min(math.ceil(max(sy[i0], sy[i1], sy[i2])), height - 1)) + 1
            if x1 <= x0 or y1 <= y0:
                continue
            den = (sy[i1] - sy[i2]) * (sx[i0] - sx[i2]) + (sx[i2] - sx[i1]) * (sy[i0] - sy[i2])
            if abs(den) < 1e-9:
                continue
            ys, xs = np.mgrid[y0:y1, x0:x1]
            px, py = xs + 0.5, ys + 0.5
            w0 = ((sy[i1] - sy[i2]) * (px - sx[i2]) + (sx[i2] - sx[i1]) * (py - sy[i2])) / den
            w1 = ((sy[i2] - sy[i0]) * (px - sx[i2]) + (sx[i0] - sx[i2]) * (py - sy[i2])) / den
            w2 = 1 - w0 - w1
            inside = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
            if not inside.any():
                continue
            z = w0 * sz[i0] + w1 * sz[i1] + w2 * sz[i2]
            sub = zbuf[y0:y1, x0:x1]
            hit = inside & (z > sub)
            if not hit.any():
                continue
            u = (w0 * uv[i0, 0] + w1 * uv[i1, 0] + w2 * uv[i2, 0])
            v = (w0 * uv[i0, 1] + w1 * uv[i1, 1] + w2 * uv[i2, 1])
            tx = np.clip(np.floor(u + 0.5).astype(int), 0, tw - 1)
            ty = np.clip(np.floor(v + 0.5).astype(int), 0, th - 1)
            col = tex[ty, tx].astype(np.float32) * shade
            if light:
                col = col * (0.85 + 0.15 * light)
            sub[hit] = z[hit]
            img[y0:y1, x0:x1][hit] = col[hit]
    return Image.fromarray(np.clip(img, 0, 255).astype(np.uint8))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--model', default=MODEL)
    ap.add_argument('--texture', default=TEXTURE)
    ap.add_argument('--out', required=True)
    ap.add_argument('--size', type=int, default=512)
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    model = json.load(open(args.model, encoding='utf-8'))
    atlas = Image.open(args.texture)
    faces, tex = model_faces(model, atlas)
    S = args.size

    gui = model['display']['gui']
    R = rot_matrix(*gui.get('rotation', [0, 0, 0]))
    sc = gui.get('scale', [1, 1, 1])[0]
    # inventory icon: ItemTransform = T(translation) R S; then -0.5; image y down.
    # The GUI pose's scale(1,-1,1) flips y so the item's +Y maps to screen
    # up; a pure rotation is correct here.
    icon = render(faces, tex, S, S, R * sc, S * 1.05)
    icon.save(os.path.join(args.out, 'terminal_gui.png'))

    # four rotations sheet, to pick the icon orientation
    tiles = []
    for ry in (225, 315, 45, 135):
        tiles.append(render(faces, tex, S // 2, S // 2,
                            rot_matrix(30, ry, 0) * 0.74, S * 0.55))
    sheet = Image.new('RGB', (S * 2, S * 2), (35, 35, 35))
    for i, t in enumerate(tiles):
        sheet.paste(t, ((i % 2) * S, (i // 2) * S))
    sheet.save(os.path.join(args.out, 'terminal_gui_sheet.png'))

    # orthographic flat views (image y down = -Y model? show model with y up)
    def flat(rx, ry, name, size=S):
        mat = rot_matrix(rx, ry, 0)
        im = render(faces, tex, size, size, mat, size * 0.95)
        im.save(os.path.join(args.out, 'terminal_%s.png' % name))
    flat(0, 0, 'north')       # looking at the north face (from -z)
    flat(0, 180, 'south')     # south face (near wall)
    flat(0, 90, 'west')
    flat(0, 270, 'east')
    flat(90, 0, 'top')
    flat(-90, 0, 'bottom')

    # hero: isometric orbit looking at the card from above/front
    def hero(yaw, pitch, name):
        # camera direction; rotate model by yaw then pitch, orthographic
        Rm = rot_matrix(pitch, 0, 0) @ rot_matrix(0, -yaw, 0)
        im = render(faces, tex, S, S, Rm, S * 1.1)
        im.save(os.path.join(args.out, 'terminal_%s.png' % name))
    hero(35, 35, 'hero')
    hero(148, 35, 'hero_b')
    hero(35, -20, 'low')
    print('rendered to', args.out)


if __name__ == '__main__':
    main()
