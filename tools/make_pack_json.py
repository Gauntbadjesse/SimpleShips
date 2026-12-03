"""
Writes the JSON half of the SimpleShips resource pack (models, item
definitions, note_block blockstate, pack.mcmeta).

    python3 tools/make_pack_json.py

Custom blocks are note blocks with instrument=custom_head, powered=true:
  note 0-3 = ship helm facing N/E/S/W
  note 4-7 = passenger seat facing N/E/S/W
Keep in sync with CustomBlocks.java.
"""
import json
import os

ROOT = os.path.join(os.path.dirname(__file__), "..", "resourcepack")
W = "simpleships:item/seat_wood"
C = "simpleships:item/seat_cushion"
H = "simpleships:item/helm_wheel"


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


DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -1.5, 0], "scale": [0.45, 0.45, 0.45]},
    "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
    "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.3, 0.3, 0.3]},
    "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.3, 0.3, 0.3]},
}

# Helm: post at the north edge with the wheel standing on it, facing the pilot.
HELM = {
    "textures": {"particle": W, "wood": W, "wheel": H},
    "elements": [
        box([6, 0, 1.5], [10, 13, 4.5], "wood"),
        box([7, 16, 0], [9, 18, 3], "wood"),
        {"from": [-4, 5, 0.75], "to": [20, 29, 1.25], "faces": {
            "north": {"uv": [0, 0, 16, 16], "texture": "#wheel"},
            "south": {"uv": [16, 0, 0, 16], "texture": "#wheel"}}},
    ],
    "display": DISPLAY,
}

# Seat: four legs, plank base, red cushion, backrest on the north side.
SEAT = {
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

INSTRUMENTS = ("harp|basedrum|snare|hat|bass|flute|bell|guitar|chime|xylophone|iron_xylophone|cow_bell|"
               "didgeridoo|bit|banjo|pling|trumpet|trumpet_exposed|trumpet_oxidized|trumpet_weathered|"
               "zombie|skeleton|creeper|dragon|wither_skeleton|piglin")


def blockstate():
    parts = [{
        "when": {"OR": [{"instrument": INSTRUMENTS}, {"powered": "false"},
                        {"note": "|".join(str(n) for n in range(8, 25))}]},
        "apply": {"model": "minecraft:block/note_block"},
    }]
    for i, model in enumerate(("helm", "seat")):
        for f, rot in enumerate((0, 90, 180, 270)):
            apply = {"model": "simpleships:block/" + model}
            if rot:
                apply["y"] = rot
            parts.append({"when": {"instrument": "custom_head", "powered": "true", "note": str(i * 4 + f)},
                          "apply": apply})
    return {"multipart": parts}


if __name__ == "__main__":
    dump(HELM, "assets", "simpleships", "models", "block", "helm.json")
    dump(SEAT, "assets", "simpleships", "models", "block", "seat.json")
    dump({"model": {"type": "minecraft:model", "model": "simpleships:block/helm"}},
         "assets", "simpleships", "items", "ship_helm.json")
    dump({"model": {"type": "minecraft:model", "model": "simpleships:block/seat"}},
         "assets", "simpleships", "items", "passenger_seat.json")
    dump(blockstate(), "assets", "minecraft", "blockstates", "note_block.json")
    dump({"pack": {"description": "SimpleShips helm wheel & seats", "min_format": 65, "max_format": 1000}},
         "pack.mcmeta")
    print("pack json written to", os.path.abspath(ROOT))
