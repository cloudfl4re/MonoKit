import argparse
import json
import math
import shutil
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MODELS = {
    'profile': ('Profile_Pixel', 1 / 72, [0, 38, 0], -90, 0),
    'laser': ('Laser_Pixel', 1 / 40, [0, 14, 0], 0, 180),
    'q7': ('Q7_Pixel', 1 / 64, [0, 24, 1.5], 0, 0),
    'line': ('Line_Pixel', 1 / 136, [0, 19.25, 0], -90, 0),
    'truss': ('Truss_Horizontal_Pixel', [4 / 108, 1 / 14.5, 1 / 14.5], [0, 0, 0], 0, 0),
    'truss_vertical': ('Truss_Vertical_Pixel', [1 / 14.5, 4 / 108, 1 / 14.5], [0, 0, 0], 0, 0),
    'short_speaker': ('Short_Speaker_Pixel', 1 / 35, [0, 0, 0], 0, 180),
    'long_speaker': ('Long_Speaker_Pixel', 1 / 35, [0, 0, 0], 0, 180),
    'stack_speaker': ('Stack_Speaker_Pixel', 1 / 32, [0, 0, 0], 0, 180),
    'sub_speaker': ('Sub_Speaker_Pixel', 1 / 32, [0, 15.5, 0], 0, 180),
    'speaker': ('Speaker_Pixel', 1 / 32, [0, 0, 0], 0, 180),
    'mic_stand': ('Mic_Stand_Pixel', 1 / 32, [0, 0, 0], 0, 180),
    'handheld_mic': ('Handheld_Mic_Pixel', 1 / 32, [0, 0, 0], 0, 180),
}
FACES = {
    'north': ([1, 0, 2, 3], [0, 0, -1]),
    'south': ([4, 5, 7, 6], [0, 0, 1]),
    'east': ([5, 1, 3, 7], [1, 0, 0]),
    'west': ([0, 4, 6, 2], [-1, 0, 0]),
    'up': ([0, 1, 5, 4], [0, 1, 0]),
    'down': ([6, 7, 3, 2], [0, -1, 0]),
}


def rotate(p, angles, origin=(0, 0, 0)):
    x, y, z = [p[i] - origin[i] for i in range(3)]
    for axis, degrees in enumerate(angles):
        a = math.radians(degrees)
        c, s = math.cos(a), math.sin(a)
        if axis == 0:
            y, z = y * c - z * s, y * s + z * c
        elif axis == 1:
            x, z = x * c + z * s, -x * s + z * c
        else:
            x, y = x * c - y * s, x * s + y * c
    return [x + origin[0], y + origin[1], z + origin[2]]


def axis_box(points):
    mins = [min(p[i] for p in points) for i in range(3)]
    maxs = [max(p[i] for p in points) for i in range(3)]
    if any(maxs[i] - mins[i] < 1e-5 for i in range(3)):
        return None
    for p in points:
        if any(min(abs(p[i] - mins[i]), abs(p[i] - maxs[i])) > 1e-4 for i in range(3)):
            return None
    return (mins[0], mins[1], mins[2], maxs[0], maxs[1], maxs[2])


def face_covered(quad_pts, norm, owner_idx, boxes):
    eps = 1e-4
    axis = max(range(3), key=lambda i: abs(norm[i]))
    if abs(norm[axis]) < 0.999:
        return False
    sign = 1 if norm[axis] > 0 else -1
    plane = sum(p[axis] for p in quad_pts) / 4
    if any(abs(p[axis] - plane) > eps for p in quad_pts):
        return False
    u_ax, v_ax = [i for i in range(3) if i != axis]
    u0, u1 = min(p[u_ax] for p in quad_pts), max(p[u_ax] for p in quad_pts)
    v0, v1 = min(p[v_ax] for p in quad_pts), max(p[v_ax] for p in quad_pts)
    if u1 - u0 < eps or v1 - v0 < eps:
        return False
    rects = []
    for idx, box in boxes:
        if idx == owner_idx:
            continue
        bmin = (box[0], box[1], box[2])
        bmax = (box[3], box[4], box[5])
        if sign > 0:
            if bmin[axis] > plane + eps or bmax[axis] <= plane + eps:
                continue
        else:
            if bmax[axis] < plane - eps or bmin[axis] >= plane - eps:
                continue
        ru0, ru1 = max(u0, bmin[u_ax]), min(u1, bmax[u_ax])
        rv0, rv1 = max(v0, bmin[v_ax]), min(v1, bmax[v_ax])
        if ru1 - ru0 > eps and rv1 - rv0 > eps:
            rects.append((ru0, ru1, rv0, rv1))
    if not rects:
        return False
    us = sorted({u0, u1} | {r[0] for r in rects} | {r[1] for r in rects})
    vs = sorted({v0, v1} | {r[2] for r in rects} | {r[3] for r in rects})
    for ui in range(len(us) - 1):
        if us[ui + 1] - us[ui] < eps:
            continue
        um = (us[ui] + us[ui + 1]) * 0.5
        for vi in range(len(vs) - 1):
            if vs[vi + 1] - vs[vi] < eps:
                continue
            vm = (vs[vi] + vs[vi + 1]) * 0.5
            if not any(r[0] - eps <= um <= r[1] + eps and r[2] - eps <= vm <= r[3] + eps for r in rects):
                return False
    return True


def compile_model(kind, folder, scale, pivot, tilt, yaw):
    path = ROOT / 'models' / folder
    model = json.loads((path / (folder + '.bbmodel')).read_text(encoding='utf-8'))
    groups = {g['uuid']: g for g in model['groups']}
    ancestry = {}
    def visit(nodes, parents):
        for node in nodes:
            if isinstance(node, str):
                ancestry[node] = parents
            else:
                group = groups[node['uuid']]
                if any(group.get('rotation', [0, 0, 0])):
                    raise ValueError('Group rotation requires explicit baking: ' + group['name'])
                visit(node.get('children', []), parents + [group['name']])
    visit(model['outliner'], [])
    scale = scale if isinstance(scale, list) else [scale] * 3
    shift = [1.5, .25 / 14.5, 0] if kind == 'truss' else ([0.5, 0, 0] if kind == 'sub_speaker' else [0, 0, 0])
    def position(p):
        rotated = rotate(p, [0, yaw, 0])
        return [rotated[i] * scale[i] + shift[i] for i in range(3)]
    parts = {key: {'body': [], 'lens': []} for key in ('base', 'pan', 'head')}
    panel_face = {'profile': 'up', 'laser': 'south', 'q7': 'north', 'line': 'up'}.get(kind)
    emitters = []
    cubes = []
    boxes_by_part = {key: [] for key in ('base', 'pan', 'head')}
    for elem_idx, cube in enumerate(model['elements']):
        if cube.get('export') is False:
            continue
        if cube['type'] != 'cube':
            raise ValueError('Unsupported element ' + cube['type'])
        ancestors = ancestry[cube['uuid']]
        if any(n in ancestors for n in ('Tilt_Head', 'Lamp_Head_Tilt', 'Tilting_Light_Bar', 'Woofer_Driver')):
            part = 'head'
        elif kind == 'laser' and 'Hanging_Yoke' not in ancestors:
            part = 'head'
        elif 'Pan_Yoke' in ancestors or kind == 'q7' and 'Yoke' in ancestors:
            part = 'pan'
        else:
            part = 'base'
        name = cube['name']
        luminous = name in ('Pixel_Objective', 'Laser_Glass', 'LED_68x28_Pixel_Matrix', 'Pixel_Optic')
        x0, y0, z0 = cube['from']
        x1, y1, z1 = cube['to']
        rotation = cube.get('rotation', [0, 0, 0])
        if luminous and kind in ('profile', 'laser'):
            center = [(x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2]
            if kind in ('profile', 'line'):
                center[1] = y1 + .05
            elif kind == 'laser':
                center[2] = z1 + .05
            else:
                center[2] = z0 - .05
            emitters.append(position(rotate(center, rotation, cube.get('origin', [0, 0, 0]))))
        corners = [[x0,y1,z0],[x1,y1,z0],[x0,y0,z0],[x1,y0,z0],[x0,y1,z1],[x1,y1,z1],[x0,y0,z1],[x1,y0,z1]]
        points = [position(rotate(p, rotation, cube.get('origin', [0, 0, 0]))) for p in corners]
        box = None if luminous else axis_box(points)
        if box is not None:
            boxes_by_part[part].append((elem_idx, box))
        cubes.append((elem_idx, cube, part, luminous, rotation, points))

    total_faces = 0
    culled_faces = 0
    for elem_idx, cube, part, luminous, rotation, points in cubes:
        for face_name, (indices, normal) in FACES.items():
            face = cube['faces'][face_name]
            if face.get('texture') is None:
                continue
            total_faces += 1
            u0, v0, u1, v1 = face['uv']
            uv = [[u0,v0],[u1,v0],[u1,v1],[u0,v1]]
            steps = int(face.get('rotation', 0) / 90) % 4
            uv = uv[-steps:] + uv[:-steps] if steps else uv
            norm = rotate(rotate(normal, rotation), [0, yaw, 0])
            norm = [norm[i] / scale[i] for i in range(3)]
            magnitude = math.sqrt(sum(v * v for v in norm))
            norm = [v / magnitude for v in norm]
            emits = luminous and (panel_face is None or face_name == panel_face)
            quad_pts = [points[indices[i]] for i in (0, 3, 2, 1)]
            if not emits and face_covered(quad_pts, norm, elem_idx, boxes_by_part[part]):
                culled_faces += 1
                continue
            e1 = [quad_pts[1][k] - quad_pts[0][k] for k in range(3)]
            e2 = [quad_pts[2][k] - quad_pts[0][k] for k in range(3)]
            cross = [e1[1]*e2[2] - e1[2]*e2[1], e1[2]*e2[0] - e1[0]*e2[2], e1[0]*e2[1] - e1[1]*e2[0]]
            if sum(cross[k] * norm[k] for k in range(3)) < 0:
                raise ValueError(f'Inward winding on {kind} {face_name}')
            target = parts[part]['lens' if emits else 'body']
            for i in (0, 3, 2, 1):
                index = indices[i]
                target.extend(round(v, 6) for v in points[index] + [uv[i][0] / model['resolution']['width'], uv[i][1] / model['resolution']['height']] + norm)
    for part in parts.values():
        part['emission'] = part['lens'].copy()
        if kind == 'line' and part['lens']:
            vertices = [part['lens'][i:i + 8] for i in range(0, len(part['lens']), 8)]
            left = min(vertex[0] for vertex in vertices)
            right = max(vertex[0] for vertex in vertices)
            panel = [v.copy() for v in vertices[:4]]
            mid = (min(v[0] for v in panel) + max(v[0] for v in panel)) * 0.5
            for vertex in panel:
                vertex[0] = left if vertex[0] < mid else right
            part['emission'] = [value for vertex in panel for value in vertex]
    asset = ROOT / 'src/client/resources/assets/monokit'
    (asset / 'pixel').mkdir(parents=True, exist_ok=True)
    (asset / 'textures/fixture').mkdir(parents=True, exist_ok=True)
    output = {'pivot': position(pivot), 'neutralTilt': tilt, 'emitters': emitters, 'parts': parts}
    (asset / 'pixel' / (kind + '.json')).write_text(json.dumps(output, separators=(',', ':')), encoding='utf-8')
    shutil.copyfile(path / (folder + '_Atlas.png'), asset / 'textures/fixture' / (kind + '.png'))
    print(f'{kind}: {len(cubes)} cubes, {total_faces} -> {total_faces - culled_faces} quads (culled {culled_faces}, {culled_faces*100/max(1,total_faces):.1f}%), {len(emitters)} emitters')


parser = argparse.ArgumentParser()
parser.add_argument('--source', type=Path)
parser.add_argument('--only', nargs='*')
args = parser.parse_args()
optics_path = ROOT / 'src/common/resources/monokit-optics.json'
optics = json.loads(optics_path.read_text(encoding='utf-8')) if optics_path.exists() else {}
selected = set(args.only) if args.only else None
for kind, (folder, scale, pivot, tilt, yaw) in MODELS.items():
    if selected is not None and kind not in selected:
        continue
    if args.source:
        target = ROOT / 'models' / folder
        target.mkdir(parents=True, exist_ok=True)
        for suffix in ('.bbmodel', '_Atlas.png'):
            shutil.copyfile(args.source / folder / (folder + suffix), target / (folder + suffix))
    compile_model(kind, folder, scale, pivot, tilt, yaw)
    exported = json.loads((ROOT / 'src/client/resources/assets/monokit/pixel' / (kind + '.json')).read_text(encoding='utf-8'))
    optics[kind] = {key: exported[key] for key in ('pivot', 'neutralTilt', 'emitters')}
optics_path.write_text(json.dumps(optics, separators=(',', ':')), encoding='utf-8')
