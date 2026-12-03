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
HELM_CONSOLE = {"parent": "minecraft:block/cube_bottom_top",
                "textures": {"top": B + "helm_console_top", "bottom": B + "seat_wood",
                             "side": B + "helm_console_side", "particle": B + "helm_console_side"}}
SEAT_BASE = {"parent": "minecraft:block/cube_bottom_top",
             "textures": {"top": B + "seat_cushion", "bottom": B + "seat_wood",
                          "side": B + "seat_base_side", "particle": B + "seat_wood"}}

# ---- facing parts drawn on top (origin = top-centre of the block) ----
# Default orientation = facing north.  Helm: the pilot sits south of the
# console looking north, so the wheel is mounted on the console's south face.
# It is 16px across and centred 1/4 block below the console top, so it only
# rises 1/4 block above the console and the pilot can see over it.
HELM_WHEEL_PART = {
    "textures": {"particle": W, "wood": W, "wheel": H},
    "elements": [
        box([7, 3, 16], [9, 5, 17.5], "wood"),     # axle out of the console face
        {"from": [0, -4, 17], "to": [16, 12, 17.5], "faces": {
            "north": {"uv": [0, 0, 16, 16], "texture": "#wheel"},
            "south": {"uv": [16, 0, 0, 16], "texture": "#wheel"}}},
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
