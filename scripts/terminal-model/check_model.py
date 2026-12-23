#!/usr/bin/env python3
"""Validate the terminal item model and its atlas.

    python scripts/terminal-model/check_model.py [--model FILE] [--texture FILE]

Checks:
  * the JSON parses and carries exactly the seven spec cuboids;
  * every element sits inside vanilla's [-16, 32] box with positive size and
    at least one face; face names are the six vanilla ones;
  * every UV rect lies inside 0..16 and maps back onto the matching atlas
    region (so the atlas and the model cannot drift apart);
  * the atlas is 256x256 and every region plus its bleed border is fully
    inside it;
  * element bounding boxes do not overlap (no hidden interior geometry);
  * display transforms use only valid keys and 3-number vectors.
"""
import argparse
import itertools
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import spec  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
DEFAULT_MODEL = os.path.join(ROOT, 'common', 'src', 'main', 'resources',
                             'assets', 'csgobox', 'models', 'item', 'terminal.json')
DEFAULT_TEXTURE = os.path.join(ROOT, 'common', 'src', 'main', 'resources',
                               'assets', 'csgobox', 'textures', 'item',
                               'terminal_palette.png')

FACES = {'down', 'up', 'north', 'south', 'west', 'east'}
DISPLAY_KEYS = {'thirdperson_righthand', 'thirdperson_lefthand',
                'firstperson_righthand', 'firstperson_lefthand',
                'gui', 'ground', 'fixed', 'head'}


def fail(msg):
    raise SystemExit('check_model: ' + msg)


def boxes_overlap(a, b):
    """True when two axis-aligned boxes share positive volume."""
    for i in range(3):
        if a['to'][i] <= b['from'][i] or b['to'][i] <= a['from'][i]:
            return False
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--model', default=DEFAULT_MODEL)
    ap.add_argument('--texture', default=DEFAULT_TEXTURE)
    args = ap.parse_args()

    model = json.load(open(args.model, encoding='utf-8'))
    elements = model.get('elements', [])
    expected = spec.build_model()
    if len(elements) != len(expected['elements']):
        fail('expected %d elements, found %d'
             % (len(expected['elements']), len(elements)))
    for i, (got, want) in enumerate(zip(elements, expected['elements'])):
        if got != want:
            fail('element %d differs from spec:\n  model %s\n  spec  %s'
                 % (i, json.dumps(got), json.dumps(want)))
    if model.get('display') != expected['display']:
        fail('display transforms differ from spec')

    known_faces = set()
    for el in elements:
        name = el.get('name', '?')
        frm, to = el['from'], el['to']
        for axis in range(3):
            if not -16 <= frm[axis] < to[axis] <= 32:
                fail('%s: bad bounds on axis %d: %s..%s'
                     % (name, axis, frm[axis], to[axis]))
        faces = el.get('faces', {})
        if not faces or not set(faces) <= FACES:
            fail('%s: bad face set %s' % (name, sorted(faces)))
        for face, data in faces.items():
            uv = data.get('uv', [])
            if len(uv) != 4 or not all(0.0 <= v <= 16.0 for v in uv):
                fail('%s.%s: uv outside 0..16: %s' % (name, face, uv))
            if data.get('texture') not in ('0', '#0'):
                fail('%s.%s: texture must be 0 or #0' % (name, face))
            if uv[0] >= uv[2] or uv[1] >= uv[3]:
                fail('%s.%s: degenerate uv %s' % (name, face, uv))
            known_faces.add(face)

    # No two cuboids may share volume.
    for a, b in itertools.combinations(elements, 2):
        if boxes_overlap(a, b):
            fail('%s and %s overlap' % (a.get('name'), b.get('name')))

    # Atlas geometry.
    for name, (x, y, w, h) in spec.REGIONS.items():
        if x < spec.PAD or y < spec.PAD:
            fail('region %s touches the atlas edge' % name)
        if x + w + spec.PAD > spec.ATLAS or y + h + spec.PAD > spec.ATLAS:
            fail('region %s + bleed leaves the atlas' % name)
    for a, b in itertools.combinations(spec.REGIONS.items(), 2):
        ax, ay, aw, ah = a[1]
        bx, by, bw, bh = b[1]
        if ax < bx + bw and bx < ax + aw and ay < by + bh and by < ay + ah:
            fail('regions %s and %s overlap' % (a[0], b[0]))

    # Texture file: 256x256 PNG.
    if os.path.exists(args.texture):
        from PIL import Image
        im = Image.open(args.texture)
        if (im.width, im.height) != (spec.ATLAS, spec.ATLAS):
            fail('atlas size %dx%d, expected %d'
                 % (im.width, im.height, spec.ATLAS))
    else:
        fail('missing atlas ' + args.texture)

    # Display vectors.
    for key, value in model['display'].items():
        if key not in DISPLAY_KEYS:
            fail('unknown display context %s' % key)
        for field in ('rotation', 'translation', 'scale'):
            default = [1, 1, 1] if field == 'scale' else [0, 0, 0]
            vec = value.get(field, default)
            if len(vec) != 3 or not all(isinstance(v, (int, float)) for v in vec):
                fail('display.%s.%s is not a 3-vector: %s' % (key, field, vec))
        if any(v <= 0 for v in value.get('scale', [1, 1, 1])):
            fail('display.%s has non-positive scale' % key)

    print('OK: %d elements, %d faces, %d regions, atlas %dx%d'
          % (len(elements), sum(len(e['faces']) for e in elements),
             len(spec.REGIONS), spec.ATLAS, spec.ATLAS))
    print('faces used:', ', '.join(sorted(known_faces)))


if __name__ == '__main__':
    main()
