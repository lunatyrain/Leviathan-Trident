#!/usr/bin/env python3
"""
Generates the standalone Leviathan resource pack (textures, models, item definitions)
into resourcepack/. The plugin jar does not contain or load this pack - install it on the server yourself.

    python tools/gen_pack.py          (needs Pillow)

"""
import json, math, os, random
from collections import Counter
from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
PACK = os.path.join(ROOT, "resourcepack")
NS = "leviathan"
TEX = os.path.join(PACK, "assets", NS, "textures", "item")
MODELS = os.path.join(PACK, "assets", NS, "models", "item")
ITEMS = os.path.join(PACK, "assets", NS, "items")
for d in (TEX, MODELS, ITEMS):
    os.makedirs(d, exist_ok=True)


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


# ───────────────────────────── trident shape (canonical space) ─────────────────────────────
# s = distance along the weapon (0 = pommel, 100 = centre tip), t = lateral offset (+ = left/top side)
PAL = {
    "pommel": hexc("#c9e6e2"), "pommel_dk": hexc("#8fbcb9"),
    "shaft_a": hexc("#4aa58a"), "shaft_b": hexc("#2c6f60"),
    "shaft_hi": hexc("#74c9ab"), "shaft_dk": hexc("#22584f"),
    "wrap_a": hexc("#1c5f5c"), "wrap_b": hexc("#27736b"), "wrap_dk": hexc("#123f3f"),
    "metal": hexc("#a9d6d2"), "metal_hi": hexc("#e3faf6"), "metal_dk": hexc("#5f9aa0"),
    "prong": hexc("#cdeee9"), "prong_hi": hexc("#f6fffc"), "prong_dk": hexc("#86c4c9"),
    "gem": hexc("#17c4ff"), "gem_hi": hexc("#c4f8ff"), "gem_dk": hexc("#0a6fd0"),
}
SPIKES = [(-38, 15), (-20, 23), (-5, 30), (10, 28), (26, 22), (40, 15)]  # (angle deg, length)
BASE_S = 68.0


def shape(s, t):
    """Palette key for a canonical point, or None."""
    # gem + socket
    dg = math.hypot(s - 67.0, t)
    if dg <= 3.4:
        if dg <= 1.5 and t > 0.1 and s > 66.5:
            return "gem_hi"
        return "gem_dk" if (s - 67.0) + (-t) * 0.7 < -1.4 else "gem"
    if dg <= 4.6:
        return "metal_dk" if t < 0 else "metal_hi"
    # head collar
    if 60.0 <= s <= 73.0 and abs(t) <= 6.0 - 0.22 * abs(s - 66.5):
        if t > 3.2:
            return "metal_hi"
        if t < -3.6:
            return "metal_dk"
        return "metal"
    # crystal prongs: sharp, tapering to a point, lit from the top-left
    for ang, length in SPIKES:
        a = math.radians(ang)
        bt = math.copysign(1.6, ang)
        ds, dt = s - BASE_S, t - bt
        d = ds * math.cos(a) + dt * math.sin(a)
        p = -ds * math.sin(a) + dt * math.cos(a)
        if 0 <= d <= length:
            w = (2.9 if abs(ang) < 15 else 2.4) * (1 - d / length) ** 0.85 + 0.15
            if abs(p) <= w:
                if d > length * 0.82:
                    return "prong_hi"
                if abs(p) < 0.30 * w:
                    return "prong_hi"
                return "prong_dk" if p < -0.40 * w else "prong"
    # thick wrapped section
    if 38.0 <= s <= 52.0 and abs(t) <= 3.2:
        if t < -1.9:
            return "wrap_dk"
        if s < 39.6 or s > 50.4:
            return "wrap_b"
        return "wrap_a" if int((s - 38.0) / 2.4) % 2 == 0 else "wrap_b"
    # banded shaft
    if 6.0 <= s < 62.0 and abs(t) <= 1.9:
        if t < -1.1:
            return "shaft_dk"
        if t > 0.9:
            return "shaft_hi"
        return "shaft_a" if int(s / 5.0) % 2 == 0 else "shaft_b"
    # boxy pommel
    if 0.0 <= s < 7.0 and abs(t) <= 5.2:
        if s < 1.4 or t < -3.2:
            return "pommel_dk"
        return "pommel"
    return None


def render_trident(w, h, origin, direction, length_px, wscale, outline, subs=4):
    dx, dy = direction
    n = math.hypot(dx, dy)
    dx, dy = dx / n, dy / n
    nx, ny = dy, -dx  # "left" of travel
    s_scale = length_px / 100.0
    t_scale = s_scale * wscale
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    px = img.load()
    for y in range(h):
        for x in range(w):
            votes = []
            for sy in range(subs):
                for sx in range(subs):
                    X = x + (sx + 0.5) / subs
                    Y = y + (sy + 0.5) / subs
                    rx, ry = X - origin[0], Y - origin[1]
                    s = (rx * dx + ry * dy) / s_scale
                    t = (rx * nx + ry * ny) / t_scale
                    k = shape(s, t)
                    if k:
                        votes.append(k)
            if len(votes) >= (subs * subs) * 0.45:
                px[x, y] = PAL[Counter(votes).most_common(1)[0][0]]
    if outline:
        src = img.copy()
        sp = src.load()
        for y in range(h):
            for x in range(w):
                if sp[x, y][3] == 0:
                    for ox, oy in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1), (1, -1), (-1, 1)):
                        xx, yy = x + ox, y + oy
                        if 0 <= xx < w and 0 <= yy < h and sp[xx, yy][3] > 0:
                            px[x, y] = outline
                            break
    return img


def save(img, name):
    img.save(os.path.join(TEX, name + ".png"))


# The Leviathan's three sprites are pixel-exact copies of the new design, stored in tools/ref/:
#   leviathan_held.png  256x256  diagonal sprite shown in hand (tip top-right)
#   leviathan_icon.png  16x16   gui / ground / item frames
#   thrown.png          512x128 horizontal sprite for the thrown trident (tip on the right)
REF = os.path.join(os.path.dirname(os.path.abspath(__file__)), "ref")
held = Image.open(os.path.join(REF, "leviathan_held.png")).convert("RGBA")
save(held, "leviathan_held")
icon = Image.open(os.path.join(REF, "leviathan_icon.png")).convert("RGBA")
save(icon, "leviathan_icon")
thrown = Image.open(os.path.join(REF, "thrown.png")).convert("RGBA")
save(thrown, "thrown")


# ───────────────────────────── effect textures ─────────────────────────────
def smooth(e0, e1, x):
    t = max(0.0, min(1.0, (x - e0) / (e1 - e0)))
    return t * t * (3 - 2 * t)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


DEEP, MID, LIGHT, FOAM = (10, 90, 214), (30, 170, 240), (120, 235, 255), (240, 255, 255)


def vortex(name, arms, twist, seed):
    rnd = random.Random(seed)
    n = 128
    img = Image.new("RGBA", (n, n))
    px = img.load()
    c = (n - 1) / 2.0
    for y in range(n):
        for x in range(n):
            dx, dy = (x - c) / c, (y - c) / c
            r = math.hypot(dx, dy)
            if r > 1.0:
                px[x, y] = (0, 0, 0, 0)
                continue
            th = math.atan2(dy, dx)
            v = math.cos(arms * th - twist * r * math.pi)
            band = ((v + 1) / 2) ** 5
            edge = 1.0 - smooth(0.86, 1.0, r)
            core = 0.35 * (1 - smooth(0.0, 0.22, r))
            a = (0.18 + 0.78 * band) * edge + core
            a *= 0.55 + 0.45 * smooth(0.04, 0.3, r)
            col = lerp(DEEP, LIGHT, min(1.0, band * 0.9 + (1 - r) * 0.35))
            if band > 0.82 and rnd.random() < 0.25:
                col = FOAM
                a = min(1.0, a + 0.15)
            px[x, y] = (*col, int(max(0, min(1, a)) * 255))
    save(img, name)


vortex("vortex", 3, 7.0, 11)
vortex("vortex2", 2, -6.0, 23)


def ripple():
    n = 128
    img = Image.new("RGBA", (n, n))
    px = img.load()
    c = (n - 1) / 2.0
    for y in range(n):
        for x in range(n):
            r = math.hypot((x - c) / c, (y - c) / c)
            ring1 = math.exp(-((r - 0.86) / 0.055) ** 2)
            ring2 = 0.55 * math.exp(-((r - 0.62) / 0.04) ** 2)
            fill = 0.10 * (1 - smooth(0.0, 0.95, r))
            a = min(1.0, ring1 + ring2 + fill) * (1 - smooth(0.93, 1.0, r))
            col = lerp(MID, FOAM, min(1.0, ring1 * 0.9 + ring2))
            px[x, y] = (*col, int(a * 255))
    save(img, "ripple")


ripple()


def column():
    w, h = 32, 64
    img = Image.new("RGBA", (w, h))
    px = img.load()
    rnd = random.Random(5)
    for y in range(h):
        for x in range(w):
            u = x / (w - 1)
            v = y / (h - 1)
            side = math.sin(math.pi * u) ** 0.8
            flow = 0.5 + 0.5 * math.sin(u * math.pi * 6 + v * 9.0)
            flow2 = 0.5 + 0.5 * math.sin(u * math.pi * 11 - v * 5.0)
            vert = smooth(0.0, 0.12, v) * (1 - smooth(0.82, 1.0, v))
            a = side * vert * (0.28 + 0.45 * flow * flow2)
            col = lerp(DEEP, LIGHT, 0.25 + 0.6 * flow)
            if rnd.random() < 0.03 and a > 0.2:
                col, a = FOAM, min(1.0, a + 0.3)
            px[x, y] = (*col, int(max(0, min(1, a)) * 255))
    save(img, "column")


column()


def streak():
    w, h = 64, 16
    img = Image.new("RGBA", (w, h))
    px = img.load()
    rnd = random.Random(9)
    for y in range(h):
        for x in range(w):
            u = x / (w - 1)  # tail (0) -> head (1)
            v = (y - (h - 1) / 2.0) / ((h - 1) / 2.0)
            body = math.exp(-(v / (0.10 + 0.32 * u)) ** 2)
            fade = smooth(0.0, 0.85, u) * (1 - 0.3 * smooth(0.92, 1.0, u))
            a = body * fade * 0.85
            col = lerp(MID, FOAM, body * u)
            if rnd.random() < 0.04 and abs(v) < 0.8 and u > 0.2:
                col, a = FOAM, max(a, 0.5 * u)
            px[x, y] = (*col, int(max(0, min(1, a)) * 255))
    save(img, "streak")


streak()


def splash():
    n = 64
    img = Image.new("RGBA", (n, n))
    px = img.load()
    c = (n - 1) / 2.0
    rays = 12
    for y in range(n):
        for x in range(n):
            dx, dy = (x - c) / c, (y - c) / c
            r = math.hypot(dx, dy)
            th = math.atan2(dy, dx)
            k = (th / (2 * math.pi) * rays) % 1.0
            width = abs(k - 0.5) * 2  # 0 at ray centre
            length = 0.92 if int(round(th / (2 * math.pi) * rays)) % 2 == 0 else 0.62
            ray = (1 - smooth(0.0, 0.32, width)) * (1 - smooth(length - 0.25, length, r))
            glow = (1 - smooth(0.0, 0.5, r)) * 0.9
            drop = 0.0
            for i in range(rays):
                ang = (i + 0.5) / rays * 2 * math.pi
                for rr in (0.78, 0.95):
                    px_, py_ = math.cos(ang) * rr, math.sin(ang) * rr
                    drop = max(drop, math.exp(-(((dx - px_) ** 2 + (dy - py_) ** 2) / 0.0035)))
            a = min(1.0, max(ray * 0.9, glow, drop * 0.9))
            if r > 1.0:
                a = 0
            col = lerp(MID, FOAM, min(1.0, glow + ray * 0.6))
            px[x, y] = (*col, int(a * 255))
    save(img, "splash")


splash()


def bubble():
    n = 16
    img = Image.new("RGBA", (n, n))
    px = img.load()
    c = (n - 1) / 2.0
    for y in range(n):
        for x in range(n):
            dx, dy = (x - c) / c, (y - c) / c
            r = math.hypot(dx, dy)
            if r > 1.0:
                px[x, y] = (0, 0, 0, 0)
                continue
            rim = smooth(0.62, 0.92, r) * (1 - smooth(0.92, 1.0, r))
            a = 0.16 + 0.8 * rim
            col = lerp(MID, FOAM, rim)
            hl = math.exp(-(((dx + 0.38) ** 2 + (dy + 0.4) ** 2) / 0.03))
            if hl > 0.4:
                col, a = FOAM, 1.0
            px[x, y] = (*col, int(a * 255))
    save(img, "bubble")


bubble()

# Revamped abilities: the triple-claw landing slash (impact_00..19) and the orbiting swoosh.
import sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_slash

gen_slash.run(TEX)


# ───────────────────────────── models / item definitions ─────────────────────────────
def write(path, data):
    with open(path, "w", newline="\n") as f:
        json.dump(data, f, indent=2)
        f.write("\n")


def tex_ref(name):
    return f"{NS}:item/{name}"


def flat_quad_model(texture):
    return {
        "textures": {"0": tex_ref(texture), "particle": tex_ref(texture)},
        "elements": [{
            "from": [0, 8, 0], "to": [16, 8, 16], "shade": False,
            "faces": {
                "up": {"uv": [0, 0, 16, 16], "texture": "#0"},
                "down": {"uv": [0, 16, 16, 0], "texture": "#0"},
            },
        }],
    }


def billboard_quad_model(texture):
    return {
        "textures": {"0": tex_ref(texture), "particle": tex_ref(texture)},
        "elements": [{
            "from": [0, 0, 8], "to": [16, 16, 8], "shade": False,
            "faces": {
                "north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                "south": {"uv": [0, 0, 16, 16], "texture": "#0"},
            },
        }],
    }


def cross_model(texture):
    return {
        "textures": {"0": tex_ref(texture), "particle": tex_ref(texture)},
        "elements": [
            {"from": [0, 0, 8], "to": [16, 16, 8], "shade": False,
             "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                       "south": {"uv": [0, 0, 16, 16], "texture": "#0"}}},
            {"from": [8, 0, 0], "to": [8, 16, 16], "shade": False,
             "faces": {"east": {"uv": [0, 0, 16, 16], "texture": "#0"},
                       "west": {"uv": [0, 0, 16, 16], "texture": "#0"}}},
        ],
    }


def axis_model(texture):
    """Planes that contain the model's Z axis. The 'tip' of the 64x16 texture is on the right, which
    maps to -Z (north) on the east face, so the tip points north; the display renderer flips it forward."""
    elems = []
    for ang in (0, 45, -45):
        e = {"from": [8, 6, 0], "to": [8, 10, 16], "shade": False,
             "faces": {"east": {"uv": [0, 0, 16, 16], "texture": "#0"},
                       "west": {"uv": [16, 0, 0, 16], "texture": "#0"}}}
        if ang:
            e["rotation"] = {"angle": ang, "axis": "z", "origin": [8, 8, 8]}
        elems.append(e)
    return {"textures": {"0": tex_ref(texture), "particle": tex_ref(texture)}, "elements": elems}


def swoosh_model(texture):
    """Double-sided plane that contains the model's Z axis (the flight axis). The plugin spins it
    around Z, so the crescent drawn above the centre line orbits the trident."""
    return {
        "textures": {"0": tex_ref(texture), "particle": tex_ref(texture)},
        "elements": [{
            "from": [8, 0, 0], "to": [8, 16, 16], "shade": False,
            "faces": {"east": {"uv": [0, 0, 16, 16], "texture": "#0"},
                      "west": {"uv": [16, 0, 0, 16], "texture": "#0"}},
        }],
    }


def impact_model(texture):
    """Upright quad whose bottom edge sits on the impact point (the claws' base is 90% of the way
    down the texture). Rendered with a vertical billboard so it always faces the viewer."""
    return {
        "textures": {"0": tex_ref(texture), "particle": tex_ref(texture)},
        "elements": [{
            "from": [0, 6.4, 8], "to": [16, 22.4, 8], "shade": False,
            "faces": {"north": {"uv": [0, 0, 16, 16], "texture": "#0"},
                      "south": {"uv": [0, 0, 16, 16], "texture": "#0"}},
        }],
    }


def item_def(model):
    return {"model": {"type": "minecraft:model", "model": f"{NS}:item/{model}"}}


HELD_DISPLAY = {
    "thirdperson_righthand": {"rotation": [0, -90, 55], "translation": [0, 5.5, 0.5], "scale": [1.45, 1.45, 1.0]},
    "thirdperson_lefthand": {"rotation": [0, 90, -55], "translation": [0, 5.5, 0.5], "scale": [1.45, 1.45, 1.0]},
    "firstperson_righthand": {"rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [1.05, 1.05, 0.7]},
    "firstperson_lefthand": {"rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [1.05, 1.05, 0.7]},
}

write(os.path.join(MODELS, "leviathan_icon.json"),
      {"parent": "minecraft:item/generated", "textures": {"layer0": tex_ref("leviathan_icon")}})
write(os.path.join(MODELS, "leviathan_held.json"),
      {"parent": "minecraft:item/handheld", "textures": {"layer0": tex_ref("leviathan_held")},
       "display": HELD_DISPLAY})
write(os.path.join(MODELS, "thrown.json"), axis_model("thrown"))
write(os.path.join(MODELS, "streak.json"), axis_model("streak"))
write(os.path.join(MODELS, "vortex.json"), flat_quad_model("vortex"))
write(os.path.join(MODELS, "vortex2.json"), flat_quad_model("vortex2"))
write(os.path.join(MODELS, "ripple.json"), flat_quad_model("ripple"))
write(os.path.join(MODELS, "column.json"), cross_model("column"))
write(os.path.join(MODELS, "splash.json"), billboard_quad_model("splash"))
write(os.path.join(MODELS, "bubble.json"), billboard_quad_model("bubble"))
write(os.path.join(MODELS, "swoosh.json"), swoosh_model("swoosh"))
for _i in range(gen_slash.FRAMES):
    write(os.path.join(MODELS, f"impact_{_i:02d}.json"), impact_model(f"impact_{_i:02d}"))

# The Leviathan: small icon in GUI / on the ground / in frames, the big long sprite in hands.
write(os.path.join(ITEMS, "leviathan.json"), {
    "model": {
        "type": "minecraft:select",
        "property": "minecraft:display_context",
        "cases": [{"when": ["gui", "ground", "fixed"],
                   "model": {"type": "minecraft:model", "model": f"{NS}:item/leviathan_icon"}}],
        "fallback": {"type": "minecraft:model", "model": f"{NS}:item/leviathan_held"},
    }
})
for m in ["thrown", "streak", "vortex", "vortex2", "ripple", "column", "splash", "bubble", "swoosh"] + \
        [f"impact_{_i:02d}" for _i in range(gen_slash.FRAMES)]:
    write(os.path.join(ITEMS, m + ".json"), item_def(m))

write(os.path.join(PACK, "pack.mcmeta"), {
    "pack": {
        "description": "Leviathan - built-in models",
        "pack_format": 46,
        "supported_formats": [46, 300],
        "min_format": 46,
        "max_format": 300,
    }
})

files = []
for base, _, names in os.walk(PACK):
    for n in names:
        files.append(os.path.relpath(os.path.join(base, n), PACK).replace(os.sep, "/"))
files.sort()

# preview sheet (not shipped)
prev = Image.new("RGBA", (16 * 8 + 32 * 8 + 64 * 4 + 40, 16 * 8 + 20), (40, 60, 70, 255))
prev.paste(icon.resize((128, 128), Image.NEAREST), (10, 10), icon.resize((128, 128), Image.NEAREST))
prev.paste(held.resize((256, 256), Image.NEAREST).crop((0, 0, 256, 128)), (150, 10))
print("pack files:", len(files))
