"""Build the terminal item model in Blender for visual review.

Official CLI workflow (foreground window, one persistent project):

    blender --python scripts/terminal-model/build_in_blender.py -- --tag r1
    blender build/tmp/terminal-model/terminal.blend \
        --python scripts/terminal-model/build_in_blender.py -- --tag r2

The script rebuilds the TERMINAL collection from the shipped Minecraft item
model (assets/csgobox/models/item/terminal.json) and its atlas
(terminal_palette.png): one Blender object per cuboid, visible faces only,
vanilla face shade baked into a colour attribute. It renders preview
images, saves the project and writes build/tmp/terminal-model/done-<tag>.txt
only after save and renders succeed. The window stays open on the result.
"""
import json
import math
import os
import sys
import time
import traceback

import bpy
from mathutils import Euler, Matrix, Vector

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
PROJECT_DIR = os.path.join(ROOT, 'build', 'tmp', 'terminal-model')
BLEND_PATH = os.path.join(PROJECT_DIR, 'terminal.blend')
PREVIEW_DIR = os.path.join(PROJECT_DIR, 'preview')
LOG_PATH = os.path.join(PROJECT_DIR, 'build.log')
ASSETS = os.path.join(ROOT, 'common', 'src', 'main', 'resources', 'assets', 'csgobox')
MODEL = os.path.join(ASSETS, 'models', 'item', 'terminal.json')
ATLAS = os.path.join(ASSETS, 'textures', 'item', 'terminal_palette.png')

TERMINAL, STUDIO = 'Terminal', 'Studio'
CENTRE = Vector((8.0, 8.0, 8.0))

FACE_CORNERS = {
    'down':  [(0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)],
    'up':    [(0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)],
    'north': [(1, 1, 0), (1, 0, 0), (0, 0, 0), (0, 1, 0)],
    'south': [(0, 1, 1), (0, 0, 1), (1, 0, 1), (1, 1, 1)],
    'west':  [(0, 1, 0), (0, 0, 0), (0, 0, 1), (0, 1, 1)],
    'east':  [(1, 1, 1), (1, 0, 1), (1, 0, 0), (1, 1, 0)],
}
UV_CORNERS = [(0, 0), (0, 1), (1, 1), (1, 0)]
SHADE = {'up': 1.0, 'down': 0.5, 'north': 0.8, 'south': 0.8,
         'west': 0.6, 'east': 0.6}


def log(msg):
    line = time.strftime('%H:%M:%S ') + msg
    print('[terminal-model]', msg)
    os.makedirs(PROJECT_DIR, exist_ok=True)
    with open(LOG_PATH, 'a', encoding='utf-8') as handle:
        handle.write(line + '\n')


def parse_args():
    argv = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
    opts = {'tag': 'r1'}
    i = 0
    while i < len(argv):
        if argv[i].startswith('--') and i + 1 < len(argv):
            opts[argv[i][2:].replace('-', '_')] = argv[i + 1]
            i += 2
        else:
            i += 1
    return opts


def mc_to_blender(p):
    """MC item space (x east, y up, z south) -> Blender (proper rotation)."""
    return Vector((16.0 - p[0], p[2], p[1]))


def clear_previous_build():
    if not bpy.data.filepath:
        for obj in list(bpy.data.objects):
            bpy.data.objects.remove(obj, do_unlink=True)
    for name in (TERMINAL, STUDIO):
        coll = bpy.data.collections.get(name)
        if coll:
            for obj in list(coll.all_objects):
                bpy.data.objects.remove(obj, do_unlink=True)
            bpy.data.collections.remove(coll)


def _normal(corners):
    a = Vector(corners[1]) - Vector(corners[0])
    b = Vector(corners[2]) - Vector(corners[0])
    return a.cross(b)


def build_terminal(mat):
    model = json.load(open(MODEL, encoding='utf-8'))
    coll = bpy.data.collections.new(TERMINAL)
    bpy.context.scene.collection.children.link(coll)
    n_faces = 0
    for idx, el in enumerate(model['elements']):
        x0, y0, z0 = el['from']
        x1, y1, z1 = el['to']
        verts, faces, uvs, shades = [], [], [], []
        for face, fdata in el['faces'].items():
            corners = FACE_CORNERS[face]
            poly = [(x1 if c[0] else x0, y1 if c[1] else y0, z1 if c[2] else z0)
                    for c in corners]
            n = _normal(poly)
            axis = max(range(3), key=lambda i: abs(n[i]))
            # vanilla face shade follows the face name, not the normal sign
            base = len(verts)
            for c, (cu, cv) in zip(poly, UV_CORNERS):
                verts.append(tuple(mc_to_blender(c)))
                u0, v0, u1, v1 = fdata['uv']
                u = (u0 + (u1 - u0) * cu) / 16.0
                v = (v0 + (v1 - v0) * cv) / 16.0
                uvs.append((u, 1.0 - v))
            faces.append((base, base + 1, base + 2, base + 3))
            shades.append(SHADE[face])
        me = bpy.data.meshes.new(el.get('name', 'element_%d' % idx))
        me.from_pydata(verts, [], faces)
        me.update()
        uv = me.uv_layers.new(name='UVMap')
        for i, t in enumerate(uvs):
            uv.data[i].uv = t
        col = me.color_attributes.new(name='shade', type='FLOAT_COLOR',
                                      domain='CORNER')
        for pi, s in enumerate(shades):
            for k in range(4):
                col.data[pi * 4 + k].color = (s, s, s, 1.0)
        me.materials.append(mat)
        ob = bpy.data.objects.new(el.get('name', 'element_%d' % idx), me)
        coll.objects.link(ob)
        n_faces += len(faces)
    log('built %d objects / %d faces' % (len(model['elements']), n_faces))
    return model


def _new_material(name):
    old = bpy.data.materials.get(name)
    if old:
        bpy.data.materials.remove(old)
    mat = bpy.data.materials.new(name)
    if mat.node_tree is None:
        mat.use_nodes = True
    mat.node_tree.nodes.clear()
    return mat


def _output(mat):
    return mat.node_tree.nodes.new('ShaderNodeOutputMaterial')


def _link(mat, a, b):
    mat.node_tree.links.new(a, b)


def terminal_material_mc(img):
    """In-game look: atlas x vanilla face shade, no lighting."""
    mat = _new_material('Terminal_MC')
    mat.use_backface_culling = True
    nt = mat.node_tree
    tex = nt.nodes.new('ShaderNodeTexImage')
    tex.image = img
    tex.interpolation = 'Closest'
    tex.extension = 'EXTEND'
    attr = nt.nodes.new('ShaderNodeAttribute')
    attr.attribute_name = 'shade'
    mul = nt.nodes.new('ShaderNodeVectorMath')
    mul.operation = 'MULTIPLY'
    em = nt.nodes.new('ShaderNodeEmission')
    _link(mat, tex.outputs['Color'], mul.inputs[0])
    _link(mat, attr.outputs['Color'], mul.inputs[1])
    _link(mat, mul.outputs['Vector'], em.inputs['Color'])
    _link(mat, em.outputs['Emission'], _output(mat).inputs['Surface'])
    return mat


def terminal_material_pbr(img):
    mat = _new_material('Terminal_PBR')
    nt = mat.node_tree
    tex = nt.nodes.new('ShaderNodeTexImage')
    tex.image = img
    tex.interpolation = 'Closest'
    bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled')
    bsdf.inputs['Roughness'].default_value = 0.62
    bsdf.inputs['Metallic'].default_value = 0.1
    _link(mat, tex.outputs['Color'], bsdf.inputs['Base Color'])
    _link(mat, bsdf.outputs['BSDF'], _output(mat).inputs['Surface'])
    return mat


def _fresh_image(path):
    name = 'terminal_palette.png'
    old = bpy.data.images.get(name)
    if old:
        bpy.data.images.remove(old)
    img = bpy.data.images.load(path, check_existing=False)
    img.name = name
    return img


def _aim(ob, eye, target):
    ob.rotation_euler = (Vector(target) - Vector(eye)).to_track_quat('-Z', 'Y').to_euler()


def build_studio():
    coll = bpy.data.collections.new(STUDIO)
    bpy.context.scene.collection.children.link(coll)
    cam_data = bpy.data.cameras.new('StudioCamera')
    cam_data.clip_end = 2000
    cam = bpy.data.objects.new('StudioCamera', cam_data)
    coll.objects.link(cam)
    bpy.context.scene.camera = cam
    key = bpy.data.lights.new('Key', 'SUN')
    key.energy = 4.0
    key.angle = math.radians(4)
    fill = bpy.data.lights.new('Fill', 'SUN')
    fill.energy = 1.4
    fill.angle = math.radians(20)
    rim = bpy.data.lights.new('Rim', 'SUN')
    rim.energy = 2.5
    rim.angle = math.radians(6)
    for light, direction in ((key, (-0.55, -0.9, 1.25)), (fill, (0.9, -0.5, 0.5)),
                             (rim, (0.4, 1.0, 0.6))):
        ob = bpy.data.objects.new(light.name, light)
        coll.objects.link(ob)
        ob.location = CENTRE + Vector(direction) * 60
        _aim(ob, ob.location, CENTRE)
    return cam


def setup_world():
    scene = bpy.context.scene
    world = bpy.data.worlds.get('StudioWorld')
    if world is None:
        world = bpy.data.worlds.new('StudioWorld')
    scene.world = world
    if world.node_tree is None:
        world.use_nodes = True
    bg = None
    for node in world.node_tree.nodes:
        if node.bl_idname == 'ShaderNodeBackground':
            bg = node
            break
    if bg is None:
        raise RuntimeError('world node tree has no Background node')
    bg.inputs['Color'].default_value = (0.40, 0.44, 0.50, 1.0)
    bg.inputs['Strength'].default_value = 1.0
    scene.view_settings.view_transform = 'Standard'
    scene.view_settings.look = 'None'
    scene.view_settings.exposure = 0.0
    scene.view_settings.gamma = 1.0
    scene.render.image_settings.file_format = 'PNG'
    scene.render.image_settings.color_mode = 'RGBA'
    scene.render.resolution_percentage = 100
    try:
        scene.render.engine = 'BLENDER_EEVEE'
        scene.eevee.taa_render_samples = 24
    except Exception:
        scene.render.engine = 'CYCLES'
        scene.cycles.device = 'CPU'
        scene.cycles.samples = 8
        scene.cycles.use_denoising = False
    return scene.render.engine


def _orbit(yaw_deg, pitch_deg, dist):
    yaw, pitch = math.radians(yaw_deg), math.radians(pitch_deg)
    return CENTRE + dist * Vector((-math.sin(yaw) * math.cos(pitch),
                                   -math.cos(yaw) * math.cos(pitch),
                                   math.sin(pitch)))


def render_views(scene, cam, mats, names):
    objs = [o for o in bpy.data.collections[TERMINAL].all_objects if o.type == 'MESH']
    views = {
        'hero_mc': dict(eye=_orbit(28, 28, 42), lens=70, w=1200, h=900, style='mc'),
        'hero_pbr': dict(eye=_orbit(28, 28, 42), lens=70, w=1200, h=900, style='pbr'),
        'top': dict(eye=_orbit(0, 89, 40), lens=70, w=1000, h=1000, style='mc'),
        'front': dict(eye=_orbit(0, 6, 40), lens=70, w=1200, h=600, style='mc'),
    }
    for name in names:
        v = views[name]
        cam.data.type = 'PERSP'
        cam.data.lens = v['lens']
        cam.location = v['eye']
        _aim(cam, v['eye'], CENTRE)
        style = v['style']
        for ob in objs:
            ob.data.materials[0] = mats['terminal_' + style]
        scene.render.film_transparent = True
        scene.render.resolution_x, scene.render.resolution_y = v['w'], v['h']
        scene.render.filepath = os.path.join(PREVIEW_DIR, name + '.png')
        t = time.time()
        bpy.ops.render.render('EXEC_DEFAULT', write_still=True)
        log('render %s (%s, %.1fs)' % (name, style, time.time() - t))
    for ob in objs:
        ob.data.materials[0] = mats['terminal_mc']


def frame_viewport():
    if bpy.app.background:
        return
    hero_eye = _orbit(28, 28, 42)
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type != 'VIEW_3D':
                continue
            for space in area.spaces:
                if space.type != 'VIEW_3D':
                    continue
                space.shading.type = 'MATERIAL'
                space.overlay.show_floor = False
                space.overlay.show_axis_x = False
                space.overlay.show_axis_y = False
                r3d = space.region_3d
                r3d.view_perspective = 'PERSP'
                r3d.view_location = CENTRE
                r3d.view_distance = 26
                r3d.view_rotation = (CENTRE - hero_eye).to_track_quat('-Z', 'Y')


def main():
    opts = parse_args()
    tag = opts['tag']
    marker = os.path.join(PROJECT_DIR, 'done-%s.txt' % tag)
    if os.path.exists(marker):
        os.remove(marker)
    t0 = time.time()
    log('=== round %s (blend=%s) ===' % (tag, bpy.data.filepath or '<new>'))
    clear_previous_build()
    img = _fresh_image(ATLAS)
    mats = dict(terminal_mc=terminal_material_mc(img),
                terminal_pbr=terminal_material_pbr(img))
    build_terminal(mats['terminal_mc'])
    scene = bpy.context.scene
    cam = build_studio()
    engine = setup_world()
    log('engine %s' % engine)
    os.makedirs(PREVIEW_DIR, exist_ok=True)
    render_views(scene, cam, mats, ['hero_mc', 'hero_pbr', 'top', 'front'])
    scene.frame_set(1)
    frame_viewport()
    os.makedirs(PROJECT_DIR, exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=BLEND_PATH, relative_remap=True)
    with open(marker, 'w', encoding='utf-8') as f:
        json.dump(dict(tag=tag, model=MODEL, atlas=ATLAS, engine=engine,
                       seconds=round(time.time() - t0, 1)), f, indent=1)
    log('done in %.1fs -> %s' % (time.time() - t0, marker))


if __name__ == '__main__':
    try:
        main()
    except Exception:
        log('FAILED\n' + traceback.format_exc())
        raise
