#!/usr/bin/env python3
"""Optimise the terminal item model (1021-cube voxel model -> culled + merged).

The model was converted mechanically from a Bedrock voxel geometry: one
element per voxel run, six faces per element, no face culling and no
neighbour merging. That leaves 3302 of 6126 authored faces completely hidden
behind adjacent cuboids, and 1021 elements where far fewer would do.

This script rebuilds the model from the same voxel grid, losslessly:

 1. Snap every element onto the model's voxel lattice. The lattice origin and
    step are recovered per axis from the element coordinates; an element that
    does not snap aborts the run instead of guessing. Overlapping or
    degenerate elements also abort.
 2. Recompute face exposure from voxel occupancy. A unit face is kept only
    when the neighbouring lattice cell is empty, which is exactly the surface
    the current model shows.
 3. Merge cuboids greedily along each axis. Two adjacent cuboids merge when
    their cross-sections match and every face parallel to the merge axis has
    the identical appearance, so a merged face never spans a colour or
    exposure boundary.
 4. Verify by exploding both models into unit quads: the visible quad set of
    the old model must equal the quad set of the new model exactly. Nothing
    is written unless that check passes.

The palette texture needs no change: every face samples a 30x30 solid colour
block, so a stretched face keeps the identical colour.

Usage:
    python scripts/optimize-terminal-model.py [--dry-run|--write]
"""

import json
import os
import sys
from collections import defaultdict

PATH = os.path.normpath(os.path.join(
    os.path.dirname(os.path.abspath(__file__)),
    "..", "common", "src", "main", "resources",
    "assets", "csgobox", "models", "item", "terminal.json"))

# Face name -> (axis, low_side). low_side means the face sits on from[axis].
FACES = {
    "west": (0, True), "east": (0, False),
    "down": (1, True), "up": (1, False),
    "north": (2, True), "south": (2, False),
}
# Neighbour offset per face, in lattice cells.
DELTA = {"west": (-1, 0, 0), "east": (1, 0, 0),
         "down": (0, -1, 0), "up": (0, 1, 0),
         "north": (0, 0, -1), "south": (0, 0, 1)}
FACE_ORDER = ("down", "up", "north", "south", "west", "east")
PARALLEL = {axis: tuple(name for name in FACE_ORDER
                        if FACES[name][0] != axis) for axis in range(3)}
ALONG = {axis: tuple(name for name in FACE_ORDER
                     if FACES[name][0] == axis) for axis in range(3)}


def fail(msg):
    raise SystemExit("optimize-terminal-model: " + msg)


def face_key(face):
    """Identity of a face's painted appearance."""
    return (tuple(face["uv"]), face["texture"])


def detect_lattice(elements):
    """Recover (origin, step) per axis from the element coordinates."""
    origin, step = [], []
    for axis in range(3):
        values = sorted({v for e in elements
                         for v in (e["from"][axis], e["to"][axis])})
        lo, span = values[0], values[-1] - values[0]
        best = None
        for cells in range(2, 256):
            unit = span / cells
            residual = max(abs((v - lo) / unit - round((v - lo) / unit))
                           for v in values)
            if best is None or residual < best[0]:
                best = (residual, unit, cells)
        residual, unit, cells = best
        if residual > 0.02:
            fail("axis %d does not sit on a voxel lattice "
                 "(residual %.4f cells)" % (axis, residual))
        origin.append(lo)
        step.append(unit)
        print("  axis %d: origin %.4f step %.6f cells %d residual %.5f"
              % (axis, lo, unit, cells, residual))
    return origin, step


def to_cells(origin, step, element, index):
    lo, hi = [], []
    for axis in range(3):
        lo.append(round((element["from"][axis] - origin[axis]) / step[axis]))
        hi.append(round((element["to"][axis] - origin[axis]) / step[axis]))
        for raw, cell in ((element["from"][axis], lo[axis]),
                          (element["to"][axis], hi[axis])):
            if abs((raw - origin[axis]) / step[axis] - cell) * step[axis] > 1e-3:
                fail("element %d coordinate %.4f is off-grid" % (index, raw))
        if hi[axis] <= lo[axis]:
            fail("element %d is degenerate on axis %d" % (index, axis))
    return tuple(lo), tuple(hi)


def grid(elements, origin, step):
    """Map every lattice cell to (owner element, its per-face appearance)."""
    cells = {}
    for index, element in enumerate(elements):
        if "rotation" in element:
            fail("element %d carries a rotation; expected a pure voxel grid"
                 % index)
        lo, hi = to_cells(origin, step, element, index)
        painted = {name: face_key(face)
                   for name, face in element["faces"].items()}
        for x in range(lo[0], hi[0]):
            for y in range(lo[1], hi[1]):
                for z in range(lo[2], hi[2]):
                    key = (x, y, z)
                    if key in cells:
                        fail("elements %d and %d overlap at %s"
                             % (cells[key][0], index, key))
                    cells[key] = (index, painted)
    print("  %d elements -> %d occupied cells" % (len(elements), len(cells)))
    return cells


def build_boxes(cells):
    """One single-cell cuboid per voxel, carrying only its exposed faces."""
    boxes = []
    for cell, (_index, painted) in cells.items():
        faces = {}
        for name in FACE_ORDER:
            if name not in painted:
                continue
            dx, dy, dz = DELTA[name]
            if (cell[0] + dx, cell[1] + dy, cell[2] + dz) in cells:
                continue  # neighbour occupies this side: the face is interior
            faces[name] = painted[name]
        boxes.append((cell, tuple(c + 1 for c in cell), faces))
    return boxes


def merge(boxes):
    """Greedy slab merge. Repeat over all three axes until nothing changes."""
    boxes = list(boxes)
    total = 0
    while True:
        merges = 0
        for axis in range(3):
            others = [a for a in range(3) if a != axis]
            low_face, high_face = ALONG[axis]
            groups = defaultdict(list)
            for box in boxes:
                lo, hi, faces = box
                key = (lo[others[0]], lo[others[1]],
                       hi[others[0]], hi[others[1]],
                       tuple((name, faces.get(name)) for name in PARALLEL[axis]))
                groups[key].append(box)
            rebuilt = []
            for group in groups.values():
                group.sort(key=lambda box: box[0][axis])
                run = [group[0]]
                for box in group[1:]:
                    prev = run[-1]
                    if prev[1][axis] == box[0][axis]:
                        run.append(box)
                    else:
                        rebuilt.extend(split_run(run, axis))
                        run = [box]
                rebuilt.extend(split_run(run, axis))
            if len(rebuilt) != len(boxes):
                merges += len(boxes) - len(rebuilt)
            boxes = rebuilt
        if not merges:
            break
        total += merges
    print("  merged %d cuboid pairs" % total)
    return boxes


def split_run(run, axis):
    """Collapse one contiguous slab run into a single box (or leave it)."""
    if len(run) == 1:
        return list(run)
    low_face, high_face = ALONG[axis]
    # Only the run's end caps may be painted; an interior seam must be bare,
    # otherwise merging would swallow a face the original model draws.
    for position, box in enumerate(run):
        if position > 0 and low_face in box[2]:
            fail("interior seam carries a %s face at %s" % (low_face, box[0]))
        if position < len(run) - 1 and high_face in box[2]:
            fail("interior seam carries a %s face at %s" % (high_face, box[0]))
    first, last = run[0], run[-1]
    faces = dict(first[2])
    if high_face in last[2]:
        faces[high_face] = last[2][high_face]
    return [(tuple(first[0]), tuple(last[1]), faces)]


def unit_quads(boxes):
    """Explode cuboids into (face, plane, u, v, colour) unit quads."""
    quads = set()
    for lo, hi, faces in boxes:
        for name, colour in faces.items():
            axis, low_side = FACES[name]
            plane = lo[axis] if low_side else hi[axis]
            u_axis, v_axis = [a for a in range(3) if a != axis]
            for u in range(lo[u_axis], hi[u_axis]):
                for v in range(lo[v_axis], hi[v_axis]):
                    quads.add((name, plane, u, v, colour))
    return quads


def visible_quads(boxes, cells):
    """The quads an actual render shows: authored quads whose neighbour is empty."""
    out = set()
    for lo, hi, faces in boxes:
        for name, colour in faces.items():
            axis, low_side = FACES[name]
            plane = lo[axis] if low_side else hi[axis]
            # The owning cell sits on the low side of a low face and just
            # inside a high face, so the neighbour follows from that cell.
            own = plane if low_side else plane - 1
            u_axis, v_axis = [a for a in range(3) if a != axis]
            dx, dy, dz = DELTA[name]
            for u in range(lo[u_axis], hi[u_axis]):
                for v in range(lo[v_axis], hi[v_axis]):
                    cell = [own if a == axis else (u if a == u_axis else v)
                            for a in range(3)]
                    if (cell[0] + dx, cell[1] + dy, cell[2] + dz) in cells:
                        continue
                    out.add((name, plane, u, v, colour))
    return out


def emit(model, boxes, origin, step):
    def coord(cell, axis):
        return round(origin[axis] + cell * step[axis], 4)

    elements = []
    for lo, hi, faces in boxes:
        elements.append({
            "from": [coord(lo[a], a) for a in range(3)],
            "to": [coord(hi[a], a) for a in range(3)],
            "faces": {name: {"uv": list(faces[name][0]),
                             "texture": faces[name][1]}
                      for name in FACE_ORDER if name in faces},
        })
    out = dict(model)
    out["elements"] = elements
    return out


def main():
    write = "--write" in sys.argv
    model = json.load(open(PATH, encoding="utf-8"))
    elements = model["elements"]
    before_bytes = os.path.getsize(PATH)
    print("before: %d elements, %d faces, %d bytes"
          % (len(elements), sum(len(e["faces"]) for e in elements), before_bytes))

    origin, step = detect_lattice(elements)
    cells = grid(elements, origin, step)
    boxes = build_boxes(cells)
    print("  after culling: %d faces, %d cuboids"
          % (sum(len(b[2]) for b in boxes), len(boxes)))
    merged = merge(boxes)
    print("  after merging: %d elements, %d faces"
          % (len(merged), sum(len(b[2]) for b in merged)))

    new_model = emit(model, merged, origin, step)

    old_quads = model_quads_of(elements, origin, step, cells)
    new_quads = unit_quads([(b[0], b[1], b[2]) for b in merged])
    missing = old_quads - new_quads
    extra = new_quads - old_quads
    if missing or extra:
        fail("surface mismatch: %d missing, %d extra quads"
             % (len(missing), len(extra)))
    print("  surface check OK: %d visible unit quads identical" % len(old_quads))

    text = json.dumps(new_model, separators=(",", ":"), ensure_ascii=False)
    data = text.encode("utf-8")
    print("after:  %d bytes raw (%.1f%%)" % (len(data), len(data) * 100.0 / before_bytes))
    if write:
        with open(PATH, "w", encoding="utf-8", newline="") as handle:
            handle.write(text)
        print("written: %s" % PATH)
    else:
        print("dry run; pass --write to apply")


def model_quads_of(elements, origin, step, cells):
    """Visible unit quads of the original model."""
    quads = set()
    for index, element in enumerate(elements):
        lo, hi = to_cells(origin, step, element, index)
        painted = {name: face_key(face)
                   for name, face in element["faces"].items()}
        for name, colour in painted.items():
            axis, low_side = FACES[name]
            plane = lo[axis] if low_side else hi[axis]
            own = plane if low_side else plane - 1
            u_axis, v_axis = [a for a in range(3) if a != axis]
            dx, dy, dz = DELTA[name]
            for u in range(lo[u_axis], hi[u_axis]):
                for v in range(lo[v_axis], hi[v_axis]):
                    cell = [own if a == axis else (u if a == u_axis else v)
                            for a in range(3)]
                    if (cell[0] + dx, cell[1] + dy, cell[2] + dz) in cells:
                        continue
                    quads.add((name, plane, u, v, colour))
    return quads


if __name__ == "__main__":
    main()
