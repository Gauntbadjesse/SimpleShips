"""
Writes the JSON half of the SimpleShips resource pack (models, item
definitions, blockstates, names, pack.mcmeta).

    python3 tools/make_pack_json.py

Placed helms and seats are vanilla blocks that can't be obtained in
survival, renamed and redrawn by this pack (keep in sync with
CustomBlocks.java):
  petrified_oak_slab (type=double)   -> "Ship Helm"      console block
  infested_chiseled_stone_bricks     -> "Passenger Seat" seat block
The parts that need to face a direction (the wheel, the backrest) are
item display entities using the *_part item models, rendered with their
origin at the top-centre of the block (model y=8 is the block's top).
"""
import json
import os
import shutil

ROOT = os.path.join(os.path.dirname(__file__), "..", "resourcepack")
T = "simpleships:item/"
W, C, H = T + "seat_wood", T + "seat_cushion", T + "helm_wheel"


def path(*p):
    full = os.path.join(ROOT, *p)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    return full


def dump(obj, *p):
    with open(path(*p), "w") as f:
        json.dump(obj, f, indent=1)


def box(f, t, tex):
    return {"from": f, "to": t,
            "faces": {d: {"texture": "#" + tex} for d in ("north", "south", "east", "west", "up", "down")}}


def wheel_plane(z, y0):
    """The 24x24 ship's wheel, standing upright at depth z."""
    return {"from": [-4, y0, z], "to": [20, y0 + 24, z + 0.5], "faces": {
        "north": {"uv": [0, 0, 16, 16], "texture": "#wheel"},
        "south": {"uv": [16, 0, 0, 16], "texture": "#wheel"}}}


DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -1.5, 0], "scale": [0.45, 0.45, 0.45]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.3, 0.3, 0.3]},
}

# ---- inventory icons (unchanged look) ---------------------------------
HELM_ITEM = {
    "textures": {"particle": W, "wood": W, "wheel": H},
    "elements": [
        box([6, 0, 1.5], [10, 13, 4.5], "wood"),
        box([7, 16, 0], [9, 18, 3], "wood"),
        wheel_plane(0.75, 5),
    ],
    "display": DISPLAY,
}
SEAT_ITEM = {
    "textures": {"particle": W, "wood": W, "cushion": C},
    "elements": [box(f, t, "wood") for f, t in (
        ([1, 0, 1], [3, 6, 3]), ([13, 0, 1], [15, 6, 3]),
        ([1, 0, 13], [3, 6, 15]), ([13, 0, 13], [15, 6, 15]))] + [
        box([0, 6, 0], [16, 8, 16], "wood"),
        box([1, 8, 1], [15, 10, 15], "cushion"),
        box([0, 8, 0], [16, 22, 2], "wood"),
        box([2, 10, 2], [14, 20, 3], "cushion"),
    ],
    "display": dict(DISPLAY, gui={"rotation": [30, 45, 0], "translation": [0, -1, 0], "scale": [0.55, 0.55, 0.55]}),
}

# ---- placed blocks: full textured cubes -------------------------------
# Block models must use textures from textures/block/ (the blocks atlas);
# textures/item/ ones show up purple on placed blocks.
B = "simpleships:block/"
BR = T + "brass"


def faces(f, t, up, side):
    return {"from": f, "to": t, "faces": {
        "up": {"texture": "#" + up}, "down": {"texture": "#" + side},
        "north": {"texture": "#" + side}, "south": {"texture": "#" + side},
        "east": {"texture": "#" + side}, "west": {"texture": "#" + side}}}


def rot(el, axis, angle, origin):
    el["rotation"] = {"axis": axis, "angle": angle, "origin": origin}
    return el


# Helm block: the parts that look the same from every side (base plate,
# pedestal, brass ring, cap).  The base plate covers the whole floor so
# the deck under it never shows through.
HELM_CONSOLE = {
    "textures": {"particle": B + "helm_console_side", "side": B + "helm_console_side",
                 "top": B + "helm_console_top", "wood": B + "seat_wood", "brass": B + "brass"},
    "elements": [
        faces([0, 0, 0], [16, 2, 16], "top", "side"),
        box([5, 2, 5], [11, 10, 11], "wood"),
        box([4.5, 9, 4.5], [11.5, 10, 11.5], "brass"),
        faces([4, 10, 4], [12, 12, 12], "top", "side"),
    ],
}
SEAT_BASE = {"parent": "minecraft:block/cube_bottom_top",
             "textures": {"top": B + "seat_cushion", "bottom": B + "seat_wood",
                          "side": B + "seat_base_side", "particle": B + "seat_wood"}}

# ---- facing parts (item display entities) -------------------------------
# Default orientation = facing north.
#
# Helm wheel part: its entity sits at the top-centre of the helm block (to
# stay lit), so model y = block y - 8.  The pilot sits south of the helm
# looking north, so the wheel faces south.  Everything stays inside the
# one block: angled side braces and a strut carry an axle housing out to
# a 14px wheel on the pilot's side, topping out level with the block top.
HELM_WHEEL_PART = {
    "textures": {"particle": W, "wood": W, "wheel": H, "brass": BR},
    "elements": [
        box([6.5, 0, 11], [9.5, 3, 14.5], "wood"),                                   # axle housing
        rot(box([3.5, -6, 10], [5, 3.5, 11.5], "wood"), "z", 22.5, [4.25, -6, 10.75]),   # left brace
        rot(box([11, -6, 10], [12.5, 3.5, 11.5], "wood"), "z", -22.5, [11.75, -6, 10.75]),  # right brace
        rot(box([7, 2, 7.5], [9, 4, 13], "wood"), "x", -22.5, [8, 3, 10.25]),        # strut from the cap
        box([6, -0.5, 13.5], [10, 3.5, 14.5], "brass"),                              # brass collar
        box([7, 0, 14.5], [9, 2, 15.75], "brass"),                                   # hub
        {"from": [1, -6, 14.75], "to": [15, 8, 15.25], "faces": {                    # the wheel
            "north": {"uv": [0, 0, 16, 16], "texture": "#wheel"},
            "south": {"uv": [16, 0, 0, 16], "texture": "#wheel"}}},
    ],
}
# Pilot chair: entity at the centre of the block above the deck, so model
# coordinates are block coordinates.  Pilot faces north, backrest south.
PILOT_SEAT_PART = {
    "textures": {"particle": W, "wood": W, "cushion": C, "brass": BR},
    "elements": [box(f, t, "wood") for f, t in (
        ([3, 0, 3], [5, 7, 5]), ([11, 0, 3], [13, 7, 5]),
        ([3, 0, 11], [5, 7, 13]), ([11, 0, 11], [13, 7, 13]))] + [
        box([5, 2, 3.5], [11, 3, 4.5], "wood"),             # front crossbar
        box([5, 2, 11.5], [11, 3, 12.5], "wood"),           # back crossbar
        box([2, 7, 2], [14, 8.5, 14], "wood"),              # seat board
        box([2.5, 8.5, 2.5], [13.5, 9.5, 13], "cushion"),   # cushion
        box([2.5, 8.5, 13], [4, 18, 14.5], "wood"),         # backrest posts
        box([12, 8.5, 13], [13.5, 18, 14.5], "wood"),
        box([4, 11, 13.25], [12, 17, 14.25], "cushion"),    # backrest pad
        rot(box([2, 17.5, 12.75], [14, 19, 14.75], "wood"), "x", 22.5, [8, 18.25, 13.75]),  # top rail
        box([2, 9.5, 5], [3.5, 12, 6.5], "brass"),          # armrest knobs
        box([12.5, 9.5, 5], [14, 12, 6.5], "brass"),
        box([2, 12, 5], [3.5, 13, 13], "wood"),             # armrests
        box([12.5, 12, 5], [14, 13, 13], "wood"),
    ],
}
# Seat: backrest along the north edge, sitter faces south.
SEAT_BACK_PART = {
    "textures": {"particle": W, "wood": W, "cushion": C},
    "elements": [
        box([0, 8, 0], [16, 22, 2], "wood"),
        box([2, 9, 2], [14, 20, 3], "cushion"),
    ],
}


def item_def(model):
    return {"model": {"type": "minecraft:model", "model": model}}


if __name__ == "__main__":
    # drop files from the old note-block approach
    old = os.path.join(ROOT, "assets", "minecraft", "blockstates", "note_block.json")
    if os.path.exists(old):
        os.remove(old)
    for stale in ("helm.json", "seat.json"):
        p = os.path.join(ROOT, "assets", "simpleships", "models", "block", stale)
        if os.path.exists(p):
            os.remove(p)

    dump(HELM_ITEM, "assets", "simpleships", "models", "item", "ship_helm.json")
    dump(SEAT_ITEM, "assets", "simpleships", "models", "item", "passenger_seat.json")
    dump(HELM_CONSOLE, "assets", "simpleships", "models", "block", "helm_console.json")
    dump(SEAT_BASE, "assets", "simpleships", "models", "block", "seat_base.json")
    dump(HELM_WHEEL_PART, "assets", "simpleships", "models", "item", "helm_wheel_part.json")
    dump(SEAT_BACK_PART, "assets", "simpleships", "models", "item", "seat_back_part.json")
    dump(PILOT_SEAT_PART, "assets", "simpleships", "models", "item", "pilot_seat_part.json")
    dump(item_def("simpleships:item/pilot_seat_part"), "assets", "simpleships", "items", "pilot_seat_part.json")

    dump(item_def("simpleships:item/ship_helm"), "assets", "simpleships", "items", "ship_helm.json")
    dump(item_def("simpleships:item/passenger_seat"), "assets", "simpleships", "items", "passenger_seat.json")
    dump(item_def("simpleships:item/helm_wheel_part"), "assets", "simpleships", "items", "helm_wheel_part.json")
    dump(item_def("simpleships:item/seat_back_part"), "assets", "simpleships", "items", "seat_back_part.json")

    # The base blocks: redraw, rename, and give them our icons (Jade shows these)
    dump({"variants": {"": {"model": "simpleships:block/helm_console"}}},
         "assets", "minecraft", "blockstates", "petrified_oak_slab.json")
    dump({"variants": {"": {"model": "simpleships:block/seat_base"}}},
         "assets", "minecraft", "blockstates", "infested_chiseled_stone_bricks.json")
    dump(item_def("simpleships:item/ship_helm"), "assets", "minecraft", "items", "petrified_oak_slab.json")
    dump(item_def("simpleships:item/passenger_seat"), "assets", "minecraft", "items", "infested_chiseled_stone_bricks.json")
    dump({"block.minecraft.petrified_oak_slab": "Ship Helm",
          "block.minecraft.infested_chiseled_stone_bricks": "Passenger Seat"},
         "assets", "minecraft", "lang", "en_us.json")

    dump({"pack": {"description": "SimpleShips helm wheel & seats", "min_format": 65, "max_format": 1000}},
         "pack.mcmeta")
    print("pack json written to", os.path.abspath(ROOT))
