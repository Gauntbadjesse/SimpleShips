"""
Regenerates every SimpleShips resource-pack texture (nautical old-wood theme).

    python3 tools/make_pack_textures.py            # redraw PNGs
    python3 tools/make_pack_textures.py --build    # redraw, then zip + print sha1
    python3 tools/make_pack_textures.py --preview BACKUP_DIR   # before/after sheet

Each texture is written to BOTH textures/block/ and textures/item/ (the models
reference both and the two sets were always identical).  Sizes/names match the
originals: six 16x16 textures and a 32x32 helm_wheel.  Fully deterministic
(hash noise, no RNG state), so re-runs give byte-identical PNGs.
"""
import hashlib
import math
import os
import sys
import zipfile
from PIL import Image

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
PACK = os.path.join(ROOT, "resourcepack")
TEX = os.path.join(PACK, "assets", "simpleships", "textures")
ZIP_OUT = os.path.join(ROOT, "build", "SimpleShips-resourcepack.zip")

# ---- palettes, dark -> light -------------------------------------------------
WOOD = [(38, 22, 12), (58, 34, 18), (80, 49, 26), (102, 64, 34),
        (126, 82, 44), (150, 101, 56), (174, 123, 71)]
BRASS = [(74, 52, 14), (122, 88, 24), (168, 124, 36), (208, 164, 58),
         (238, 200, 96), (255, 235, 160)]
CUSHION = [(58, 10, 16), (88, 16, 24), (118, 24, 32), (146, 36, 42), (172, 56, 58)]
ROPE = [(110, 88, 54), (148, 122, 80), (186, 160, 112), (212, 190, 140)]
OUTLINE = (30, 17, 9)


def rgba(c):
    return c + (255,)


def clampi(v, n):
    return max(0, min(n - 1, v))


def h(x, y, s=0):
    """Deterministic hash noise in [0,1)."""
    n = (x * 374761393 + y * 668265263 + s * 2147483647) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n ^= n >> 16
    return (n & 0xFFFF) / 65536.0


def wood(x, y, p_off=0, tone=0):
    """Horizontal plank pixel, 4px planks: light top edge, dark seam, grain, joints."""
    p = y // 4 + p_off
    r = y % 4
    base = 3 + tone + (1 if h(p, 1, 5) > 0.55 else 0) - (1 if h(p, 2, 5) < 0.25 else 0)
    jx = (p * 7 + 3) % 16                      # butt joint, staggered per plank
    if r == 3:
        return WOOD[clampi(base - 3, 7)]       # seam
    if x == jx:
        return WOOD[clampi(base - 2, 7)]       # joint
    i = base + (1 if r == 0 else 0)
    streak = h((x + p * 5) // 3, y, 9)         # short horizontal grain streaks
    if streak > 0.74:
        i += 1
    elif streak < 0.22:
        i -= 1
    if h(x, y, 3) > 0.93:                      # sparse speckle
        i -= 1
    return WOOD[clampi(i, 7)]


def img16(fn):
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for y in range(16):
        for x in range(16):
            px[x, y] = rgba(fn(x, y))
    return im, px


# ---- textures ----------------------------------------------------------------
def seat_wood():
    im, px = img16(lambda x, y: wood(x, y))
    for y in (1, 5, 9, 13):                    # brass nail heads, one per plank
        for x in (1, 14):
            px[x, y] = rgba(BRASS[3] if y in (1, 9) else BRASS[2])
    return im


def brass():
    def f(x, y):
        i = 3
        i += 1 if (x + y) % 8 in (0, 1) else 0       # diagonal polish streaks
        i -= 1 if (x + y) % 8 == 4 else 0
        if x == 0 or y == 0:
            i = 4                                    # bevel light
        if x == 15 or y == 15:
            i = 1                                    # bevel shade
        if x in (1,) and y in (1,) or (x, y) in ((14, 1), (1, 14), (14, 14)):
            i = 5                                    # rivets
        if (x, y) in ((2, 2), (13, 2), (2, 13), (13, 13)):
            i = 1
        return BRASS[clampi(i, 6)]
    im, px = img16(f)
    for (x, y) in ((1, 1), (14, 1), (1, 14), (14, 14)):
        px[x, y] = rgba(BRASS[5])
    return im


def seat_cushion():
    def f(x, y):
        if x in (0, 15) or y in (0, 15):             # rope welt, twisted
            return ROPE[(x + y) % 2 + (1 if (x + y) % 4 < 2 else 0)]
        if x in (1, 14) or y in (1, 14):
            return CUSHION[0]                        # welt shadow
        d = max(abs(x - 7.5), abs(y - 7.5)) / 6.5    # pillow bulge
        i = 4 - int(d * 2.4)
        i += 1 if (x + y) < 15 and d < 0.7 else 0    # top-left light
        if (x, y) in ((4, 4), (11, 4), (4, 11), (11, 11), (7, 7), (8, 8), (7, 8), (8, 7)):
            i = 0                                    # tufting buttons
        elif (x, y) in ((3, 4), (4, 3), (10, 4), (11, 3), (3, 11), (4, 10), (10, 11), (11, 10),
                        (6, 7), (7, 6), (9, 8), (8, 9)):
            i = 1                                    # pinch shadow around buttons
        return CUSHION[clampi(i, 5)]
    return img16(f)[0]


def helm_console_side():
    def f(x, y):
        if x in (0, 15) or y in (0, 15):             # brass frame, bevelled
            return BRASS[4] if (x == 0 or y == 0) else BRASS[1]
        if x in (1, 14) or y in (1, 14):
            return WOOD[0]
        if (x, y) in ((3, 3), (12, 3), (3, 12), (12, 12)):
            return BRASS[4]                          # rivets
        return wood(x, y, p_off=2, tone=-1)
    return img16(f)[0]


def helm_console_top():
    c = 7.5

    def f(x, y):
        dx, dy = x - c, y - c
        r = math.hypot(dx, dy)
        if x in (0, 15) or y in (0, 15):
            return BRASS[4] if (x == 0 or y == 0) else BRASS[1]
        if x in (1, 14) or y in (1, 14):
            return WOOD[0]
        if 5.0 <= r <= 6.3:                          # compass ring
            return BRASS[4] if (dx + dy) < 0 else BRASS[2]
        if r < 5.0:
            if abs(dx) < 0.9 or abs(dy) < 0.9:       # N/E/S/W points
                return BRASS[4] if r < 4.2 else BRASS[3]
            if abs(abs(dx) - abs(dy)) < 0.8 and r < 3.6:     # diagonal points
                return BRASS[2]
            if r < 1.7:
                return BRASS[3]
            return wood(x, y, p_off=1, tone=-2)      # dark inlay between points
        return wood(x, y, p_off=1, tone=0)
    im, px = img16(f)
    px[7, 2] = px[8, 2] = rgba((200, 44, 38))        # north marker
    px[7, 3] = px[8, 3] = rgba((150, 28, 28))
    return im


def seat_base_side():
    def f(x, y):
        if y <= 1:
            return CUSHION[3] if y == 0 else CUSHION[2]
        if y == 2:
            return CUSHION[0]
        if y == 3:
            return ROPE[1 + (x % 2) * 2 // 2 + (1 if x % 4 < 2 else 0)]
        if x in (0, 15) or y == 15:
            return WOOD[0]
        if y == 4:
            return WOOD[1]                           # shadow under the cushion
        return wood(x, y, p_off=3)
    im, px = img16(f)
    for (x, y) in ((2, 7), (13, 7), (2, 12), (13, 12)):
        px[x, y] = rgba(BRASS[3])
    return im


def helm_wheel():
    """32x32 ship's wheel: bevelled rim, 8 spokes, knobbed handles, brass hub + ferrules."""
    S = 32
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    px = im.load()
    c = (S - 1) / 2
    L = (-0.7071, -0.7071)                           # light from top-left
    R_RIM, W_RIM = 10.6, 1.75

    def shade(base, lum, x, y):
        i = base + round(lum * 1.6)
        n = h(x, y, 11)
        if n > 0.9:
            i -= 1
        elif n < 0.08:
            i += 1
        return WOOD[clampi(i, 7)]

    for y in range(S):
        for x in range(S):
            dx, dy = x - c, y - c
            r = math.hypot(dx, dy)
            if r == 0:
                continue
            ux, uy = dx / r, dy / r
            a = math.atan2(dy, dx)
            spoke = round(a / (math.pi / 4)) * (math.pi / 4)
            sx, sy = math.cos(spoke), math.sin(spoke)
            along = dx * sx + dy * sy
            perp = -dx * sy + dy * sx                # signed offset from spoke centreline
            col = None
            if along > 0:
                if 3.4 <= along <= 15.6 and abs(perp) <= (0.95 if along < 11.5 else 1.35):
                    half = 0.95 if along < 11.5 else 1.35
                    s = perp / half
                    lum = s * (-sy * L[0] + sx * L[1])
                    col = shade(5 if along > 11.5 else 4, lum, x, y)
                    if along > 14.3:                   # handle knob end, lighter
                        col = shade(6, lum * 0.6, x, y)
                    if 11.7 <= along <= 12.9 and abs(perp) <= 1.5:   # brass ferrule
                        col = BRASS[3] if perp * (-sy * L[0] + sx * L[1]) < 0 else BRASS[2]
            if abs(r - R_RIM) <= W_RIM:             # rim torus
                t = (r - R_RIM) / W_RIM
                lum = t * (ux * L[0] + uy * L[1])
                col = shade(4, lum, x, y)
                if abs(t) > 0.8:
                    col = WOOD[clampi(col and WOOD.index(col) - 1, 7)]
            if r <= 4.2:                             # hub
                if r <= 2.4:
                    t = (dx * L[0] + dy * L[1]) / 2.4
                    col = BRASS[clampi(3 - round(t * 2), 6)]
                    if r < 0.9:
                        col = BRASS[0]               # pin hole
                else:
                    t = (dx * L[0] + dy * L[1]) / 4.2
                    col = shade(3, -t, x, y)
                    if r > 3.6:
                        col = BRASS[clampi(2 - round(t * 2), 6)]
            if col is not None:
                px[x, y] = rgba(col)
    # 1px dark outline (not on brass) for readability at small sizes
    src = im.copy().load()
    for y in range(S):
        for x in range(S):
            if src[x, y][3] == 0:
                for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
                    if 0 <= nx < S and 0 <= ny < S and src[nx, ny][3]:
                        px[x, y] = rgba(OUTLINE)
                        break
    return im


TEXTURES = {
    "brass": brass, "helm_console_side": helm_console_side, "helm_console_top": helm_console_top,
    "helm_wheel": helm_wheel, "seat_base_side": seat_base_side,
    "seat_cushion": seat_cushion, "seat_wood": seat_wood,
}


def generate():
    for name, fn in TEXTURES.items():
        im = fn()
        for sub in ("block", "item"):
            d = os.path.join(TEX, sub)
            os.makedirs(d, exist_ok=True)
            im.save(os.path.join(d, name + ".png"), optimize=True)
        print("wrote", name, im.size)


def build_zip():
    os.makedirs(os.path.dirname(ZIP_OUT), exist_ok=True)
    files = []
    for dp, _, fns in os.walk(PACK):
        for fn in fns:
            if fn != ".DS_Store":
                full = os.path.join(dp, fn)
                files.append((os.path.relpath(full, PACK).replace(os.sep, "/"), full))
    files.sort()
    with zipfile.ZipFile(ZIP_OUT, "w", zipfile.ZIP_DEFLATED) as z:
        for arc, full in files:
            zi = zipfile.ZipInfo(arc, (1980, 1, 1, 0, 0, 0))
            zi.compress_type = zipfile.ZIP_DEFLATED
            zi.external_attr = 0o644 << 16
            with open(full, "rb") as f:
                z.writestr(zi, f.read())
    sha = hashlib.sha1(open(ZIP_OUT, "rb").read()).hexdigest()
    print(ZIP_OUT, os.path.getsize(ZIP_OUT), "bytes\nsha1", sha)


def preview(backup):
    scale, pad, label_h = 8, 12, 0
    names = sorted(TEXTURES)
    W = 32 * scale
    sheet = Image.new("RGBA", (pad * 3 + 2 * W, pad + len(names) * (W + pad)), (54, 58, 66, 255))
    for row, n in enumerate(names):
        for col, base in enumerate((os.path.join(backup, "assets", "simpleships", "textures", "item"),
                                    os.path.join(TEX, "item"))):
            im = Image.open(os.path.join(base, n + ".png")).convert("RGBA")
            im = im.resize((im.width * scale, im.height * scale), Image.NEAREST)
            sheet.alpha_composite(im, (pad + col * (W + pad) + (W - im.width) // 2,
                                       pad + row * (W + pad) + (W - im.height) // 2))
    out = os.path.join(ROOT, "resourcepack-preview.png")
    sheet.save(out)
    print("wrote", out, "(rows alphabetical:", ", ".join(names), "| left=before right=after)")


if __name__ == "__main__":
    if "--preview" in sys.argv:
        preview(sys.argv[sys.argv.index("--preview") + 1])
    else:
        generate()
        if "--build" in sys.argv:
            build_zip()
