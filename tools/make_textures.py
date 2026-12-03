"""
Generates the SimpleShips resource-pack textures.

    python3 tools/make_textures.py

Writes PNGs into resourcepack/assets/simpleships/textures/item/.
Re-run after tweaking colours; the pack is zipped into the jar by Gradle.
"""
import math
import os
import random
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "resourcepack", "assets", "simpleships", "textures", "item")
os.makedirs(OUT, exist_ok=True)
random.seed(7)

# Warm oak/teak palette, dark -> light
WOOD = [(74, 44, 22), (98, 60, 31), (124, 78, 42), (148, 96, 54), (170, 116, 68)]
BRASS = [(110, 80, 20), (170, 128, 36), (214, 172, 64), (246, 216, 120)]
CUSHION = [(92, 18, 22), (122, 28, 32), (150, 40, 42), (176, 58, 56)]
ROPE = [(150, 124, 80), (186, 160, 110)]


def wood_at(x, y, base=2):
    """Grain: stripes along x with a little noise."""
    g = (math.sin(y * 1.7 + math.sin(x * 0.35) * 1.3) + 1) / 2
    i = base + (1 if g > 0.72 else 0) - (1 if g < 0.18 else 0)
    if random.random() < 0.08:
        i -= 1
    return WOOD[max(0, min(len(WOOD) - 1, i))]


def helm_wheel():
    """32x32 ship's wheel: rim, 8 spokes, 8 handles, brass hub."""
    S = 32
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    px = img.load()
    c = (S - 1) / 2
    for y in range(S):
        for x in range(S):
            dx, dy = x - c, y - c
            r = math.hypot(dx, dy)
            a = math.atan2(dy, dx)
            # nearest spoke angle (8 spokes)
            spoke = round(a / (math.pi / 4)) * (math.pi / 4)
            off = abs(math.sin(a - spoke)) * r  # distance from spoke centreline
            col = None
            if r <= 2.6:  # brass hub
                col = BRASS[3] if (dx < 0 and dy < 0) else BRASS[2] if r < 1.6 else BRASS[1]
            elif r <= 4.0:  # wooden hub ring
                col = WOOD[1] if dy > 0 else WOOD[3]
            elif 9.2 <= r <= 11.8:  # rim
                shade = 3 if (dx + dy) < 0 else 2
                if r > 11.0 or r < 9.8:
                    shade -= 1
                col = wood_at(int(a * 20), int(r * 3), shade)
                # brass band where spokes cross the rim
                if off < 1.1:
                    col = BRASS[2] if r < 10.6 else BRASS[1]
            elif r < 9.2 and off < 0.95:  # spokes
                col = WOOD[3] if off < 0.45 else WOOD[2]
            elif 11.8 < r <= 15.4 and off < 1.25:  # handles
                if r > 14.4:
                    col = WOOD[4] if off < 0.6 else WOOD[3]
                else:
                    col = WOOD[3] if off < 0.6 else WOOD[2]
            if col is not None:
                px[x, y] = col + (255,)
    # dark outline for readability
    out = img.copy()
    op = out.load()
    for y in range(S):
        for x in range(S):
            if px[x, y][3] == 0:
                for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                    if 0 <= nx < S and 0 <= ny < S and px[nx, ny][3] and px[nx, ny][:3] not in BRASS:
                        op[x, y] = (46, 26, 12, 255)
                        break
    out.save(os.path.join(OUT, "helm_wheel.png"))


def seat_wood():
    """16x16 dark planks with nail heads."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        plank = y // 4
        for x in range(16):
            seam = (y % 4 == 3)
            col = WOOD[0] if seam else wood_at(x + plank * 5, y, 2 if plank % 2 else 1)
            px[x, y] = col + (255,)
        for nx in (1, 14):
            if y % 4 == 1:
                px[nx, y] = BRASS[1] + (255,)
    img.save(os.path.join(OUT, "seat_wood.png"))


def seat_cushion():
    """16x16 red tufted cushion with a rope trim."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            edge = x in (0, 15) or y in (0, 15)
            if edge:
                col = ROPE[(x + y) % 2]
            else:
                # soft pillow shading towards the centre, tufts at 4/11
                d = max(abs(x - 7.5), abs(y - 7.5)) / 7.5
                i = 3 - int(d * 2.6)
                if (x, y) in ((4, 4), (11, 4), (4, 11), (11, 11), (7, 7), (8, 8)):
                    i = 0
                col = CUSHION[max(0, min(3, i))]
            px[x, y] = col + (255,)
    img.save(os.path.join(OUT, "seat_cushion.png"))


def helm_console_side():
    """16x16 dark planks framed by brass bands and corner posts."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y in (0, 15) or x in (0, 15):
                col = BRASS[2] if (x + y) % 5 else BRASS[3]
                if y == 15 or x == 15:
                    col = BRASS[1]
            elif y in (1, 14) or x in (1, 14):
                col = WOOD[0]
            else:
                col = WOOD[0] if y % 4 == 1 else wood_at(x + (y // 4) * 5, y, 1)
            px[x, y] = col + (255,)
    for x, y in ((3, 3), (12, 3), (3, 12), (12, 12)):
        px[x, y] = BRASS[3] + (255,)
    img.save(os.path.join(OUT, "helm_console_side.png"))


def helm_console_top():
    """16x16 planks with a brass compass rose."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    c = 7.5
    for y in range(16):
        for x in range(16):
            dx, dy = x - c, y - c
            r = math.hypot(dx, dy)
            if x in (0, 15) or y in (0, 15):
                col = BRASS[1]
            elif 5.2 <= r <= 6.4:
                col = BRASS[2]
            elif r < 5.2 and (abs(dx) < 0.8 or abs(dy) < 0.8):
                col = BRASS[3] if r < 4.6 else BRASS[2]
            elif r < 1.6:
                col = BRASS[1]
            else:
                col = WOOD[0] if y % 4 == 3 else wood_at(x + (y // 4) * 5, y, 2)
            px[x, y] = col + (255,)
    px[7, 2] = px[8, 2] = (196, 40, 36, 255)  # north marker
    img.save(os.path.join(OUT, "helm_console_top.png"))


def seat_base_side():
    """16x16 wooden box side with the cushion and rope trim along the top."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            if y <= 2:
                col = CUSHION[2] if y < 2 else CUSHION[0]
            elif y == 3:
                col = ROPE[(x) % 2]
            elif x in (0, 15) or y == 15:
                col = WOOD[0]
            else:
                col = WOOD[0] if y % 4 == 3 else wood_at(x + (y // 4) * 5, y, 2)
            px[x, y] = col + (255,)
    for x in (2, 13):
        px[x, 6] = px[x, 12] = BRASS[1] + (255,)
    img.save(os.path.join(OUT, "seat_base_side.png"))


def brass():
    """16x16 polished brass with a highlight."""
    img = Image.new("RGBA", (16, 16))
    px = img.load()
    for y in range(16):
        for x in range(16):
            i = 2
            if (x + y) % 7 == 0:
                i = 3
            if x in (0, 15) or y in (0, 15):
                i = 1
            px[x, y] = BRASS[i] + (255,)
    img.save(os.path.join(OUT, "brass.png"))


if __name__ == "__main__":
    brass()
    helm_wheel()
    seat_wood()
    seat_cushion()
    helm_console_side()
    helm_console_top()
    seat_base_side()
    # Block models need their textures under textures/block/ (blocks atlas);
    # item models use textures/item/.  Keep a copy of every texture in both.
    import shutil
    BLOCK_OUT = os.path.join(OUT, "..", "block")
    os.makedirs(BLOCK_OUT, exist_ok=True)
    for name in os.listdir(OUT):
        if name.endswith(".png"):
            shutil.copyfile(os.path.join(OUT, name), os.path.join(BLOCK_OUT, name))
    print("textures written to", os.path.abspath(OUT))
