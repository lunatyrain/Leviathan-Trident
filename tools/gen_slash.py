#!/usr/bin/env python3
"""
Procedural textures for the Leviathan's revamped abilities (called from gen_pack.py, or run standalone
for a preview sheet:  python tools/gen_slash.py).

  impact_00 .. impact_19   Tidal Impact: the triple-claw water slash that plays when a throw lands.
                           One texture per animation frame (the plugin swaps frames every 2 ticks, so
                           every impact starts at frame 0 no matter when it happens).
  swoosh                   Crescent water ribbon that orbits the trident while it flies.

Style: flat luminous cyan ribbons with a white-hot spiky base, bright droplets and a soft blue halo,
drawn on transparent. Everything is procedural and seeded, so re-running gives identical pixels.
"""
import math
import os
import random

import numpy as np
from PIL import Image, ImageFilter

FRAMES = 20          # impact animation length (plugin shows each frame for 2 ticks = 2 s total)
OUT = 256            # impact texture size (square; the claws' base sits near the bottom centre)
SS = 2               # supersampling factor

# palette (0..1)
DEEP = np.array((10, 90, 214)) / 255.0
MID = np.array((30, 170, 240)) / 255.0
BODY = np.array((60, 188, 240)) / 255.0
LIGHT = np.array((130, 236, 255)) / 255.0
WHITE = np.array((245, 255, 255)) / 255.0
EDGE = np.array((22, 130, 226)) / 255.0


# ───────────────────────────── helpers ─────────────────────────────
def smooth(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def _hash(ix, iy, seed):
    n = (ix.astype(np.int64) * 374761393 + iy.astype(np.int64) * 668265263 + int(seed) * 2246822519) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n = n ^ (n >> 16)
    return (n & 0xFFFF) / 65535.0


def vnoise(x, y, seed=0):
    """Smooth value noise in 0..1."""
    xi, yi = np.floor(x), np.floor(y)
    fx, fy = x - xi, y - yi
    fx, fy = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy)
    a, b = _hash(xi, yi, seed), _hash(xi + 1, yi, seed)
    c, d = _hash(xi, yi + 1, seed), _hash(xi + 1, yi + 1, seed)
    return (a + (b - a) * fx) * (1 - fy) + (c + (d - c) * fx) * fy


def mix(c0, c1, t):
    t = np.asarray(t)[..., None]
    return c0 * (1 - t) + c1 * t


def over(dst, col, a):
    """Premultiplied 'over': dst (H,W,4) premult, col (H,W,3) straight, a (H,W)."""
    a = np.clip(a, 0.0, 1.0)
    src = np.concatenate([col * a[..., None], a[..., None]], axis=-1)
    return src + dst * (1.0 - a[..., None])


def under(dst, col, a):
    """Composite a layer *behind* dst."""
    a = np.clip(a, 0.0, 1.0)
    src = np.concatenate([col * a[..., None], a[..., None]], axis=-1)
    return dst + src * (1.0 - dst[..., 3:4])


def blur_alpha(a, radius):
    img = Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8), "L").filter(ImageFilter.GaussianBlur(radius))
    return np.asarray(img).astype(np.float64) / 255.0


def finish(canvas, out_w, out_h):
    """Premultiplied float canvas -> straight RGBA PIL image at out size (box downsample)."""
    h, w = canvas.shape[:2]
    fy, fx = h // out_h, w // out_w
    small = canvas.reshape(out_h, fy, out_w, fx, 4).mean(axis=(1, 3))
    a = small[..., 3]
    rgb = np.where(a[..., None] > 1e-4, small[..., :3] / np.maximum(a[..., None], 1e-4), 0.0)
    out = np.concatenate([np.clip(rgb, 0, 1), np.clip(a, 0, 1)[..., None]], axis=-1)
    return Image.fromarray((out * 255 + 0.5).astype(np.uint8), "RGBA")


# ───────────────────────────── claw geometry ─────────────────────────────
# Base positions / headings in normalised canvas space (x right, y up). The fan leans right like the
# reference: three claws, each longer and flatter than the last, each hooking over at the tip.
CLAWS = [
    dict(x0=0.15, y0=0.13, th0=76.0, L=0.50, curl=0.95, seed=11),
    dict(x0=0.29, y0=0.11, th0=63.0, L=0.60, curl=1.05, seed=23),
    dict(x0=0.43, y0=0.09, th0=51.0, L=0.66, curl=1.10, seed=37),
]
PATH_N = 360


def claw_path(c):
    pts = np.zeros((PATH_N, 2))
    ang = np.zeros(PATH_N)
    x, y = c["x0"], c["y0"]
    ds = c["L"] / (PATH_N - 1)
    for i in range(PATH_N):
        u = i / (PATH_N - 1)
        th = math.radians(c["th0"] - 16.0 * u - c["curl"] * 70.0 * float(smooth(0.66, 1.0, u)))
        pts[i] = (x, y)
        ang[i] = th
        x += math.cos(th) * ds
        y += math.sin(th) * ds
    return pts, ang


def claw_field(c, X, Y):
    """Per pixel: u (0..1 along the claw, -1 = outside) and d (signed lateral distance)."""
    pts, ang = claw_path(c)
    tx, ty = np.cos(ang), np.sin(ang)
    H, W = X.shape
    u = np.full((H, W), -1.0)
    d = np.zeros((H, W))
    step = 16
    for y0 in range(0, H, step):
        xs = X[y0:y0 + step, :, None]
        ys = Y[y0:y0 + step, :, None]
        dx, dy = xs - pts[None, None, :, 0], ys - pts[None, None, :, 1]
        d2 = dx * dx + dy * dy
        idx = d2.argmin(axis=2)
        pdx = np.take_along_axis(dx, idx[..., None], axis=2)[..., 0]
        pdy = np.take_along_axis(dy, idx[..., None], axis=2)[..., 0]
        ttx, tty = tx[idx], ty[idx]
        along = pdx * ttx + pdy * tty
        lat = -pdx * tty + pdy * ttx           # + = left of travel (the upper / outer side)
        uu = idx / (PATH_N - 1.0)
        bad = ((idx == PATH_N - 1) & (along > 0.0)) | ((idx == 0) & (along < 0.0))
        uu = np.where(bad, -1.0, uu)
        u[y0:y0 + step] = uu
        d[y0:y0 + step] = lat
    return u, d, pts


# ───────────────────────────── impact frames ─────────────────────────────
FLAME_LAYERS = [  # (lateral offset, spikes per claw length, phase, half-width)
    (0.000, 6, 0.00, 0.040),
    (0.012, 8, 0.37, 0.032),
    (-0.010, 9, 0.61, 0.028),
    (0.026, 7, 0.18, 0.026),
    (-0.020, 10, 0.83, 0.020),
]


def build_droplets():
    rnd = random.Random(404)
    drops = []
    for _ in range(120):
        ci = rnd.choice([0, 1, 1, 2, 2, 2])
        u0 = rnd.random() ** 0.8
        lat = rnd.uniform(-0.075, 0.075)
        speed = rnd.uniform(0.012, 0.075)
        spread = rnd.uniform(-0.9, 0.9)
        drops.append(dict(
            claw=ci, u=u0, lat=lat, speed=speed, spread=spread,
            birth=int(rnd.random() ** 1.4 * 9), life=rnd.randint(7, 16),
            r=rnd.choice([2.5, 3.0, 3.5, 4.5, 6.0]) * SS * 0.5, stretch=rnd.uniform(1.0, 2.4),
        ))
    return drops


def draw_droplet(canvas, cx, cy, ang, ra, rb, alpha, S):
    """Elliptical bright droplet at pixel (cx, cy), ra along ang, rb across."""
    ext = int(max(ra, rb) * 1.6 + 2)
    x0, x1 = max(0, int(cx) - ext), min(S, int(cx) + ext + 1)
    y0, y1 = max(0, int(cy) - ext), min(S, int(cy) + ext + 1)
    if x0 >= x1 or y0 >= y1:
        return canvas
    yy, xx = np.mgrid[y0:y1, x0:x1]
    dx, dy = xx + 0.5 - cx, yy + 0.5 - cy
    ca, sa = math.cos(ang), math.sin(ang)
    al = dx * ca + dy * sa
    pe = -dx * sa + dy * ca
    q = (al / ra) ** 2 + (pe / rb) ** 2
    a = (1.0 - smooth(0.55, 1.0, q)) * alpha
    core = 1.0 - smooth(0.0, 0.65, q)
    col = mix(MID * 0.9 + LIGHT * 0.1, WHITE, core)
    canvas[y0:y1, x0:x1] = over(canvas[y0:y1, x0:x1], col, a)
    return canvas


def render_impact(i, S, fields, drops):
    X, Y = fields["X"], fields["Y"]
    canvas = np.zeros((S, S, 4))
    e = float(smooth(7.0, 17.5, i))                # dissolve 0 -> 1
    fl = 1.0 - float(smooth(3.0, 11.0, i))         # base-flame strength
    grow = [0.0, 0.72, 1.0][i] if i < 3 else 1.0
    master = 1.0 - 0.9 * float(smooth(15.5, 19.5, i))

    # ground glow
    gq = ((X - 0.44) / 0.36) ** 2 + ((Y - 0.075) / 0.06) ** 2
    ga = 0.55 * np.exp(-gq * 1.5) * (1.0 - float(smooth(1.0, 16.0, i)))
    canvas = under(canvas, mix(DEEP, MID, np.exp(-gq * 4.0)), ga)

    # droplets behind everything
    for dr in drops:
        age = i - dr["birth"]
        if age < 0 or age >= dr["life"]:
            continue
        fields_c = fields["claws"][dr["claw"]]
        pts = fields_c["pts"]
        k = int(min(PATH_N - 1, dr["u"] * (PATH_N - 1)))
        px, py = pts[k]
        th = fields_c["ang"][k]
        # drift outward along the claw heading, slightly fanned
        a2 = th + dr["spread"] * 0.8
        t = age / 9.0
        px += -math.sin(th) * dr["lat"] + math.cos(a2) * dr["speed"] * t * 2.0
        py += math.cos(th) * dr["lat"] + math.sin(a2) * dr["speed"] * t * 2.0 - 0.02 * t * t
        alpha = (1.0 - (age / dr["life"]) ** 2) * min(1.0, (age + 1) / 2.0)
        canvas = draw_droplet(canvas, px * S, (1.0 - py) * S, -a2, dr["r"] * dr["stretch"], dr["r"], alpha * master, S)

    for ci, c in enumerate(CLAWS):
        f = fields["claws"][ci]
        u, d = f["u"], f["d"]
        seed = c["seed"]
        valid = u >= 0.0

        # ── ribbon ──
        if grow > 0.0:
            wmax = 0.040
            w = wmax * smooth(0.0, 0.62, u) ** 0.75
            w = w * (1.0 + 0.40 * smooth(0.78, 0.94, u))                   # swollen curled head
            w = w * np.sqrt(np.clip(1.0 - smooth(0.945, 1.0, u) ** 2, 0, 1))  # rounded end
            w = w * (1.0 + 0.22 * (vnoise(u * 16.0, np.zeros_like(u) + seed, seed) - 0.5) * 2.0)
            w = w * (1.0 - e) ** 1.1
            w = np.maximum(w, 1e-5)
            inside = 1.0 - smooth(w - 0.003, w + 0.003, np.abs(d))
            on = smooth(0.30, 0.52, u) * (1.0 - smooth(grow - 0.05, grow + 0.0001, u)) if grow < 1.0 else smooth(0.30, 0.52, u)
            streak = vnoise(u * 9.0, d * 70.0, seed + 5)
            keep = smooth(e * 0.85 - 0.04, e * 0.85 + 0.06, streak) if e > 0 else np.ones_like(u)
            ra = inside * on * keep * valid
            rel = np.clip(np.abs(d) / w, 0, 1)
            col = mix(BODY, EDGE, rel ** 2.5 * 0.9)
            sn = vnoise(u * 5.0, d * 130.0, seed + 9)
            col = mix(col, LIGHT, smooth(0.60, 0.88, sn) * 0.75)
            hi = smooth(0.35, 1.0, d / w) * smooth(0.45, 0.9, u)             # lit upper edge
            col = mix(col, WHITE, hi * 0.65)
            tip = smooth(0.90, 0.99, u) * smooth(0.0, 0.7, d / w)
            col = mix(col, WHITE, tip * 0.5)
            canvas = over(canvas, col, ra * master)

        # ── white-hot spiky base ──
        if fl > 0.01:
            umax = 0.52 * (0.45 + 0.55 * fl) + 0.24 * (1.0 - float(smooth(0.0, 2.0, i)))
            fa = np.zeros_like(u)
            fc = np.zeros_like(u)
            lim0 = valid * (u <= umax) * (1.0 - smooth(umax * 0.78, umax, u)) * smooth(0.0, 0.07, u)
            # solid hot core strip with a ragged edge
            sw = 0.013 * min(1.0, fl * 1.2) * (1.0 - 0.6 * smooth(0.05, umax, u)) * (0.6 + 0.8 * vnoise(u * 34.0, np.zeros_like(u) + seed, seed + 2))
            sw = np.maximum(sw, 1e-5)
            fa = np.maximum(fa, (1.0 - smooth(sw - 0.0025, sw + 0.0025, np.abs(d))) * lim0)
            fc = np.maximum(fc, (1.0 - smooth(sw * 0.2, sw * 0.9, np.abs(d))) * lim0)
            for k, (off, n, ph, wf) in enumerate(FLAME_LAYERS):
                raw = u * n + ph + 0.30 * vnoise(u * 20.0, d * 40.0 + k * 7.0, seed + k)
                frac = raw % 1.0
                par = np.floor(raw) % 2.0
                sgn = 1.0
                # leaf blade: starts as a point, swells, tapers to a forward-pointing tip, splayed outward
                width = wf * min(1.0, fl * 1.15) * np.sin(math.pi * frac ** 0.5) ** 1.2
                width = width * (1.0 - 0.45 * smooth(0.1, umax, u))
                width = np.maximum(width, 1e-5)
                centre = off + sgn * 2.2 * wf * frac - 0.012
                dd = np.abs(d - centre)
                m = (1.0 - smooth(width - 0.0025, width + 0.0025, dd)) * lim0
                cr = (1.0 - smooth(0.10 * width, 0.80 * width, dd)) * m
                fa = np.maximum(fa, m)
                fc = np.maximum(fc, cr)
            fcol = mix(mix(MID, LIGHT, np.clip(fc * 1.4, 0, 1)), WHITE, smooth(0.45, 1.0, fc))
            canvas = over(canvas, fcol, fa * master)

        # ── late: beaded filaments ──
        fil = float(smooth(0.30, 0.70, e)) * (1.0 - 0.45 * float(smooth(0.9, 1.0, e)))
        if fil > 0.01:
            jit = (vnoise(u * 28.0, np.zeros_like(u) + seed, seed + 1) - 0.5) * 0.012
            line = np.exp(-(((d - jit) / 0.0036) ** 2)) * valid * smooth(0.02, 0.1, u) * (1.0 - smooth(0.96, 1.0, u))
            beads = smooth(0.55, 0.80, vnoise(u * 75.0, np.zeros_like(u) + seed, seed + 3))
            la = line * (0.30 + 0.70 * beads) * fil
            canvas = over(canvas, mix(MID, WHITE, beads * 0.9), la * master)

    # soft halo hugging the whole effect
    halo = blur_alpha(canvas[..., 3], 7 * SS) * 0.55 * master
    canvas = under(canvas, mix(DEEP, MID, 0.35 * np.ones_like(halo)), halo)
    return canvas


def make_fields(S):
    ys, xs = np.mgrid[0:S, 0:S]
    X = (xs + 0.5) / S
    Y = 1.0 - (ys + 0.5) / S
    claws = []
    for c in CLAWS:
        u, d, pts = claw_field(c, X, Y)
        _, ang = claw_path(c)
        claws.append(dict(u=u, d=d, pts=pts, ang=ang))
    return dict(X=X, Y=Y, claws=claws)


# ───────────────────────────── orbiting swoosh ─────────────────────────────
SW_W, SW_H, SW_SS = 192, 96, 3


def crescent(X, Y, s0, s1, arch, wmax, peak, base_y, seed, bright=1.0):
    """A leaf/crescent ribbon from X=s0 to X=s1 (isotropic units), arching up by `arch`."""
    s = (X - s0) / (s1 - s0)
    inb = (s >= 0) & (s <= 1)
    sc = np.clip(s, 0, 1)
    yc = base_y + arch * np.sin(math.pi * sc ** 0.85)
    dyc = arch * np.cos(math.pi * sc ** 0.85) * math.pi * 0.85 * np.maximum(sc, 1e-3) ** -0.15 / (s1 - s0)
    d = (Y - yc) / np.sqrt(1.0 + np.nan_to_num(dyc) ** 2)
    # width: rises to `peak`, tapers to a needle at both ends (needle at the head is hidden by the foam)
    prof = np.where(sc < peak, smooth(0, peak, sc) ** 0.8, smooth(1.0, peak, sc) ** 0.9)
    w = np.maximum(wmax * prof, 1e-5)
    mask = (1.0 - smooth(w - 0.004, w + 0.004, np.abs(d))) * inb
    rel = np.clip(d / w, -1, 1)                           # -1 = lower edge (toward the axis), +1 = upper
    col = mix(BODY, EDGE, np.clip(rel, 0, 1) ** 2.2 * 0.95)  # darker rim on the outer edge
    sn = vnoise(X * 7.0 + seed, Y * 90.0, seed)
    col = mix(col, LIGHT, smooth(0.58, 0.88, sn) * 0.8)
    col = mix(col, WHITE, smooth(-0.35, -1.0, rel) * 0.85 * bright)  # white-hot inner edge
    col = mix(col, WHITE, smooth(0.6, 1.0, sc) * smooth(-0.6, 0.4, rel) * 0.3)
    return mask, col, yc


def render_swoosh():
    W, H = SW_W * SW_SS, SW_H * SW_SS
    ys, xs = np.mgrid[0:H, 0:W]
    X = (xs + 0.5) / H           # isotropic units: X in [0, 2], Y in [0, 1]
    Y = 1.0 - (ys + 0.5) / H
    canvas = np.zeros((H, W, 4))

    # trailing sparkle spray (behind)
    rnd = random.Random(77)
    for _ in range(38):
        px = rnd.uniform(0.05, 1.7)
        py = 0.5 + rnd.uniform(0.0, 0.42)
        r = rnd.choice([1.2, 1.6, 2.2, 3.0]) * SW_SS * 0.5
        canvas = _spray(canvas, px, py, r, H, W)

    # main crescent + a thin secondary one
    m2, c2, _ = crescent(X, Y, 0.34, 1.62, 0.12, 0.034, 0.55, 0.50, 5, 0.8)
    canvas = over(canvas, c2, m2 * 0.9)
    m1, c1, yc1 = crescent(X, Y, 0.10, 1.78, 0.23, 0.100, 0.60, 0.50, 3, 1.0)
    canvas = over(canvas, c1, m1 * 0.96)

    # foam balls at the head (reference: bubble cluster on the ribbon end)
    head_y = 0.50 + 0.23 * math.sin(math.pi * 0.985 ** 0.85)
    for (bx, by, br) in ((1.80, head_y + 0.015, 0.060), (1.70, head_y + 0.075, 0.036), (1.86, head_y - 0.06, 0.028), (0.12, 0.515, 0.030), (0.20, 0.57, 0.018)):
        q = np.sqrt((X - bx) ** 2 + (Y - by) ** 2) / br
        a = 1.0 - smooth(0.92, 1.0, q)
        rim = smooth(0.55, 0.95, q)
        col = mix(mix(LIGHT, WHITE, 0.35), EDGE, rim * 0.55)
        hl = np.exp(-(((X - bx + 0.35 * br) ** 2 + (Y - by - 0.4 * br) ** 2) / (0.22 * br) ** 2))
        col = mix(col, WHITE, np.clip(hl * 1.3, 0, 1))
        canvas = over(canvas, col, a)

    halo = blur_alpha(canvas[..., 3], 5 * SW_SS) * 0.5
    canvas = under(canvas, mix(DEEP, MID, 0.3 * np.ones_like(halo)), halo)
    return finish(canvas, SW_W, SW_H)


def _spray(canvas, px, py, r, H, W):
    """Small round bright dot (isotropic units -> pixels)."""
    cx, cy = px * H, (1.0 - py) * H
    ext = int(r * 2 + 2)
    x0, x1 = max(0, int(cx) - ext), min(W, int(cx) + ext + 1)
    y0, y1 = max(0, int(cy) - ext), min(H, int(cy) + ext + 1)
    if x0 >= x1 or y0 >= y1:
        return canvas
    yy, xx = np.mgrid[y0:y1, x0:x1]
    q = ((xx + 0.5 - cx) ** 2 + (yy + 0.5 - cy) ** 2) / (r * r)
    a = 1.0 - smooth(0.5, 1.0, q)
    core = 1.0 - smooth(0.0, 0.6, q)
    canvas[y0:y1, x0:x1] = over(canvas[y0:y1, x0:x1], mix(MID, WHITE, core), a * 0.9)
    return canvas


# ───────────────────────────── entry points ─────────────────────────────
def run(tex_dir, only_preview=False):
    S = OUT * SS
    fields = make_fields(S)
    drops = build_droplets()
    frames = []
    for i in range(FRAMES):
        img = finish(render_impact(i, S, fields, drops), OUT, OUT)
        frames.append(img)
        if not only_preview:
            img.save(os.path.join(tex_dir, f"impact_{i:02d}.png"))
    sw = render_swoosh()
    if not only_preview:
        sw.save(os.path.join(tex_dir, "swoosh.png"))
    return frames, sw


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    frames, sw = run(None, only_preview=True)
    cols = 5
    rows = (len(frames) + cols - 1) // cols
    sheet = Image.new("RGBA", (cols * OUT, rows * OUT + 120), (4, 6, 18, 255))
    for k, f in enumerate(frames):
        sheet.alpha_composite(f, ((k % cols) * OUT, (k // cols) * OUT))
    sheet.alpha_composite(sw, (10, rows * OUT + 12))
    sheet.save(os.path.join(here, "..", "preview_fx.png"))
    print("wrote preview_fx.png")
