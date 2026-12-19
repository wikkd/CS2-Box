"""Build the weapon-crate scene in Blender, render previews, export the
Minecraft model and save the project.

Official Blender CLI, foreground window (Blender plugin workflow):

    blender --python scripts/weapon-crate/build_in_blender.py -- --tag r1
    blender build/tmp/weapon-crate/weapon_crate.blend \
        --python scripts/weapon-crate/build_in_blender.py -- --tag r2

The first form creates the project, the second re-opens it. Every round
rebuilds the WeaponCrate collection from spec.py, exports the block model
from the Blender objects (so the .blend is the source of truth), renders
the previews, saves the project, and only then writes the marker
build/tmp/weapon-crate/done-<tag>.txt. The window stays open on the result.

Options after "--": --tag NAME   marker name (default r1)
                    --atlas FILE  atlas PNG (default: the repo texture)
                    --model FILE  exported model JSON (default: the repo model)
                    --views LIST  comma-separated preview names (default all)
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
if HERE not in sys.path:
    sys.path.insert(0, HERE)
import mcjson_export  # noqa: E402
import spec            # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, '..', '..'))
PROJECT_DIR = os.path.join(ROOT, 'build', 'tmp', 'weapon-crate')
BLEND_PATH = os.path.join(PROJECT_DIR, 'weapon_crate.blend')
PREVIEW_DIR = os.path.join(PROJECT_DIR, 'preview')
LOG_PATH = os.path.join(PROJECT_DIR, 'build.log')
ASSETS = os.path.join(ROOT, 'common', 'src', 'main', 'resources',
                      'assets', 'csgobox')
CRATE, STUDIO = 'WeaponCrate', 'Studio'
CENTRE = Vector((spec.W / 2, spec.D / 2, spec.H / 2))

# Vanilla face shade (BlockModelRenderer): up 1.0, down 0.5, north/south
# 0.8, east/west 0.6, picked from the axis nearest the face normal.
SHADE = {(1, 1): 1.0, (1, -1): 0.5, (2, 1): 0.8, (2, -1): 0.8,
         (0, 1): 0.6, (0, -1): 0.6}


def log(msg):
    line = time.strftime('%H:%M:%S ') + msg
    print('[weapon-crate]', msg)
    os.makedirs(PROJECT_DIR, exist_ok=True)
    with open(LOG_PATH, 'a', encoding='utf-8') as f:
        f.write(line + '\n')


def parse_args():
    argv = sys.argv[sys.argv.index('--') + 1:] if '--' in sys.argv else []
    opts = dict(tag='r1',
                atlas=os.path.join(ASSETS, 'textures', 'block', spec.BLOCK_ID + '.png'),
                model=os.path.join(ASSETS, 'models', 'block', spec.BLOCK_ID + '.json'),
                views='')
    i = 0
    while i < len(argv):
        if argv[i].startswith('--'):
            opts[argv[i][2:].replace('-', '_')] = (
                argv[i + 1] if i + 1 < len(argv) else '1')
            i += 2
        else:
            i += 1
    # Blender resolves relative paths against the .blend, not the cwd.
    opts['atlas'] = os.path.abspath(opts['atlas'])
    opts['model'] = os.path.abspath(opts['model'])
    return opts


# ------------------------------------------------------------------ scene ----
def clear_previous_build():
    if not bpy.data.filepath:                 # fresh factory scene
        for obj in list(bpy.data.objects):
            bpy.data.objects.remove(obj, do_unlink=True)
    for name in (CRATE, STUDIO):
        coll = bpy.data.collections.get(name)
        if coll:
            for obj in list(coll.all_objects):
                bpy.data.objects.remove(obj, do_unlink=True)
            bpy.data.collections.remove(coll)


def _normal(corners):
    a = Vector(corners[1]) - Vector(corners[0])
    b = Vector(corners[2]) - Vector(corners[0])
    return a.cross(b)


def build_crate(mat):
    """One Blender object per cuboid of the spec, UVs and shade baked in."""
    coll = bpy.data.collections.new(CRATE)
    bpy.context.scene.collection.children.link(coll)
    n_faces = 0
    for idx, p in enumerate(spec.PARTS):
        plain = dict(p, rot=None)
        centre, _size, rot = spec.to_blender(p)
        pivot = Vector(rot[2]) if rot else Vector(centre)
        verts, faces, uvs, shades = [], [], [], []
        for f in spec.emitted_faces(p):
            world = spec.face_vertices(p, f)            # rotated, MC space
            n = _normal(spec.face_vertices(p, f))
            axis = max(range(3), key=lambda i: abs(n[i]))
            x0, y0, x1, y1 = spec.uv_px(p, f)
            base = len(verts)
            for i, (mx, my, mz) in enumerate(spec.face_vertices(plain, f)):
                b = Vector((spec.W - mx, mz, my)) - pivot   # unrotated local
                verts.append(tuple(b))
                uu = x0 if i < 2 else x1                     # vanilla corner order
                vv = y0 if i in (0, 3) else y1
                uvs.append((uu / spec.ATLAS_W, 1.0 - vv / spec.ATLAS_H))
            faces.append((base, base + 1, base + 2, base + 3))
            shades.append(SHADE[(axis, 1 if n[axis] > 0 else -1)])
        me = bpy.data.meshes.new(p['name'])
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
        ob = bpy.data.objects.new(p['name'], me)
        ob['mc_index'] = idx
        # The full cuboid in object space. Only visible faces are in the
        # mesh, so the exporter rebuilds the element from these bounds.
        half = Vector(_size) / 2
        ob['box_min'] = list(Vector(centre) - half - pivot)
        ob['box_max'] = list(Vector(centre) + half - pivot)
        coll.objects.link(ob)
        ob.location = pivot
        if rot:
            axis, angle = rot[0], rot[1]
            ob.rotation_euler = {'X': (angle, 0.0, 0.0),
                                 'Y': (0.0, angle, 0.0),
                                 'Z': (0.0, 0.0, angle)}[axis]
        n_faces += len(faces)
    return n_faces


# -------------------------------------------------------------- materials ----
def _fresh_image(path):
    name = spec.BLOCK_ID + '.png'
    old = bpy.data.images.get(name)
    if old:
        bpy.data.images.remove(old)
    img = bpy.data.images.load(path, check_existing=False)
    img.name = name
    return img


def _new_material(name):
    old = bpy.data.materials.get(name)
    if old:
        bpy.data.materials.remove(old)
    mat = bpy.data.materials.new(name)
    if mat.node_tree is None:         # 5.x materials are born with nodes, and
        mat.use_nodes = True          # use_nodes is going away in 6.0
    mat.node_tree.nodes.clear()
    return mat


def _output(mat):
    return mat.node_tree.nodes.new('ShaderNodeOutputMaterial')


def _link(mat, a, b):
    mat.node_tree.links.new(a, b)


def crate_material_mc(img):
    """In-game look: atlas x vanilla face shade, no lighting."""
    mat = _new_material('Crate_MC')
    mat.use_backface_culling = True     # the game culls back faces too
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


def crate_material_pbr(img):
    """Presentation look for the lit preview."""
    mat = _new_material('Crate_PBR')
    nt = mat.node_tree
    tex = nt.nodes.new('ShaderNodeTexImage')
    tex.image = img
    tex.interpolation = 'Closest'
    bsdf = nt.nodes.new('ShaderNodeBsdfPrincipled')
    bsdf.inputs['Roughness'].default_value = 0.78
    bsdf.inputs['Metallic'].default_value = 0.05
    bsdf.inputs['Specular IOR Level'].default_value = 0.15
    _link(mat, tex.outputs['Color'], bsdf.inputs['Base Color'])
    _link(mat, bsdf.outputs['BSDF'], _output(mat).inputs['Surface'])
    return mat


def _ground_colour(mat):
    nt = mat.node_tree
    noise = nt.nodes.new('ShaderNodeTexNoise')
    noise.inputs['Scale'].default_value = 0.55
    noise.inputs['Detail'].default_value = 3.0
    ramp = nt.nodes.new('ShaderNodeValToRGB')
    ramp.color_ramp.elements[0].color = (0.075, 0.150, 0.030, 1.0)
    ramp.color_ramp.elements[1].color = (0.135, 0.245, 0.055, 1.0)
    _link(mat, noise.outputs['Fac'], ramp.inputs['Fac'])
    return ramp.outputs['Color']


def ground_material_mc():
    mat = _new_material('Ground_MC')
    em = mat.node_tree.nodes.new('ShaderNodeEmission')
    _link(mat, _ground_colour(mat), em.inputs['Color'])
    _link(mat, em.outputs['Emission'], _output(mat).inputs['Surface'])
    return mat


def ground_material_pbr():
    mat = _new_material('Ground_PBR')
    bsdf = mat.node_tree.nodes.new('ShaderNodeBsdfPrincipled')
    bsdf.inputs['Roughness'].default_value = 0.95
    _link(mat, _ground_colour(mat), bsdf.inputs['Base Color'])
    _link(mat, bsdf.outputs['BSDF'], _output(mat).inputs['Surface'])
    return mat


def build_materials(atlas):
    img = _fresh_image(atlas)
    return dict(crate_mc=crate_material_mc(img), crate_pbr=crate_material_pbr(img),
                ground_mc=ground_material_mc(), ground_pbr=ground_material_pbr())


# ---------------------------------------------------------------- studio ----
def _aim(ob, eye, target):
    ob.rotation_euler = (Vector(target) - Vector(eye)).to_track_quat('-Z', 'Y').to_euler()


def build_studio(ground_mat):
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
        _aim(ob, ob.location, CENTRE)          # a sun shines along its -Z

    me = bpy.data.meshes.new('Ground')
    me.from_pydata([(-400, -400, 0), (400, -400, 0), (400, 400, 0), (-400, 400, 0)],
                   [], [(0, 1, 2, 3)])
    me.materials.append(ground_mat)
    ground = bpy.data.objects.new('Ground', me)
    coll.objects.link(ground)
    return cam, ground


def setup_world():
    scene = bpy.context.scene
    world = bpy.data.worlds.get('StudioWorld')
    if world is None:
        world = bpy.data.worlds.new('StudioWorld')
    scene.world = world
    if world.node_tree is None:
        world.use_nodes = True
    bg = world.node_tree.nodes.get('Background')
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
    except Exception:                            # no GPU context: CPU path
        scene.render.engine = 'CYCLES'
        scene.cycles.device = 'CPU'
        scene.cycles.samples = 8
        scene.cycles.use_denoising = False
    return scene.render.engine


def _orbit(yaw_deg, pitch_deg, dist):
    """Eye position: yaw 0 = in front of the door, positive = toward the
    viewer's left side; pitch positive = above."""
    yaw, pitch = math.radians(yaw_deg), math.radians(pitch_deg)
    return CENTRE + dist * Vector((-math.sin(yaw) * math.cos(pitch),
                                   -math.cos(yaw) * math.cos(pitch),
                                   math.sin(pitch)))


def gui_matrix(dist):
    """Camera for the inventory icon: the block shown with vanilla's
    block/block gui transform (rotation 30, 225, 0), door on the left."""
    tilt = Euler((math.radians(30), 0.0, math.radians(-45)), 'XYZ').to_matrix().to_4x4()
    return (Matrix.Translation(CENTRE) @ tilt.inverted()
            @ Matrix.Rotation(math.radians(90), 4, 'X')
            @ Matrix.Translation((0, 0, dist)))


VIEWS = {
    # name: eye, lens, size, style. Distances leave air around the cube.
    'hero': dict(eye=_orbit(20, 10, 74), lens=85, w=1200, h=900, style='mc'),
    'hero_beauty': dict(eye=_orbit(20, 10, 74), lens=85, w=1200, h=900, style='pbr'),
    'front': dict(eye=_orbit(0, 5, 58), lens=85, w=1000, h=1000, style='mc'),
    'left': dict(eye=_orbit(80, 6, 58), lens=85, w=1000, h=1000, style='mc'),
    'right': dict(eye=_orbit(-80, 6, 58), lens=85, w=1000, h=1000, style='mc'),
    'back': dict(eye=_orbit(200, 14, 72), lens=85, w=1200, h=900, style='mc'),
    'roof': dict(eye=_orbit(-35, 62, 66), lens=85, w=1100, h=1000, style='mc'),
    'low': dict(eye=_orbit(32, -6, 74), lens=85, w=1200, h=900, style='mc'),
    'gui': dict(gui=True, w=900, h=900, style='mc'),
}


def render_views(scene, cam, ground, mats, names):
    crate_objs = [o for o in bpy.data.collections[CRATE].all_objects if o.type == 'MESH']
    for name in names:
        v = VIEWS[name]
        if v.get('gui'):
            cam.matrix_world = gui_matrix(80)
            cam.data.type = 'ORTHO'
            cam.data.ortho_scale = 25.5
        else:
            cam.data.type = 'PERSP'
            cam.data.lens = v['lens']
            cam.location = v['eye']
            _aim(cam, v['eye'], CENTRE)
        style = v['style']
        for ob in crate_objs:
            ob.data.materials[0] = mats['crate_' + style]
        ground.data.materials[0] = mats['ground_' + style]
        ground.hide_render = bool(v.get('gui'))
        scene.render.film_transparent = bool(v.get('gui'))
        scene.render.resolution_x, scene.render.resolution_y = v['w'], v['h']
        scene.render.filepath = os.path.join(PREVIEW_DIR, name + '.png')
        t = time.time()
        bpy.ops.render.render('EXEC_DEFAULT', write_still=True)
        log('render %s (%s, %.1fs)' % (name, style, time.time() - t))
    for ob in crate_objs:
        ob.data.materials[0] = mats['crate_mc']
    ground.data.materials[0] = mats['ground_mc']


def frame_viewport():
    """Show the crate in material preview from the hero angle."""
    if bpy.app.background:
        return
    for screen in bpy.data.screens:
        for area in screen.areas:
            if area.type != 'VIEW_3D':
                continue
            for space in area.spaces:
                if space.type != 'VIEW_3D':
                    continue
                space.shading.type = 'MATERIAL'
                space.overlay.show_floor = False
                r3d = space.region_3d
                r3d.view_perspective = 'PERSP'
                r3d.view_location = CENTRE
                r3d.view_distance = 46
                r3d.view_rotation = (CENTRE - _orbit(22, 14, 60)).to_track_quat('-Z', 'Y')


# ------------------------------------------------------------------ main ----
def main():
    opts = parse_args()
    marker = os.path.join(PROJECT_DIR, 'done-%s.txt' % opts['tag'])
    if os.path.exists(marker):
        os.remove(marker)
    t0 = time.time()
    log('=== round %s (blend=%s) ===' % (opts['tag'], bpy.data.filepath or '<new>'))
    clear_previous_build()
    mats = build_materials(opts['atlas'])
    n_faces = build_crate(mats['crate_mc'])
    scene = bpy.context.scene
    cam, ground = build_studio(mats['ground_mc'])
    engine = setup_world()
    log('built %d objects / %d faces, engine %s' % (len(spec.PARTS), n_faces, engine))

    # Export from the Blender objects, then prove it equals the spec.
    bpy.context.view_layer.update()          # matrix_world of the new objects
    elements = mcjson_export.export_collection(CRATE)
    expected = spec.build_model()
    same = json.loads(json.dumps(elements)) == expected['elements']
    log('export equals spec: %s (%d elements)' % (same, len(elements)))
    if not same:
        for i, (a, b) in enumerate(zip(elements, expected['elements'])):
            if a != b:
                log('first difference at element %d:\n  blender %s\n  spec    %s'
                    % (i, json.dumps(a), json.dumps(b)))
                break
    os.makedirs(os.path.dirname(opts['model']), exist_ok=True)
    mcjson_export.write_model(opts['model'], elements, expected)

    os.makedirs(PREVIEW_DIR, exist_ok=True)
    names = [n for n in opts['views'].split(',') if n] or list(VIEWS)
    render_views(scene, cam, ground, mats, names)

    scene.frame_set(1)
    frame_viewport()
    os.makedirs(PROJECT_DIR, exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=BLEND_PATH, relative_remap=True)
    with open(marker, 'w', encoding='utf-8') as f:
        json.dump(dict(tag=opts['tag'], objects=len(spec.PARTS), faces=n_faces,
                       engine=engine, export_equals_spec=same,
                       model=opts['model'], atlas=opts['atlas'],
                       views=names, seconds=round(time.time() - t0, 1)), f, indent=1)
    log('done in %.1fs -> %s' % (time.time() - t0, marker))


if __name__ == '__main__':
    try:
        main()
    except Exception:
        log('FAILED\n' + traceback.format_exc())
        raise
