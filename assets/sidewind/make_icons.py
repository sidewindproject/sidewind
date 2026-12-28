#!/usr/bin/env python3
"""Draw Sidewind's icons and write them to app/src/sidewind/res.

Sidewind's mark is a skip symbol made of two copies of NewPipe's triangle mark
and a bar, overlapped so each tip sits inside the next upright or the bar. It
keeps NewPipe's red. The files written here have the same names and sizes as
NewPipe's in app/src/main/res and are layered over them at build time (see
app/build.gradle.kts), so NewPipe's own files are never changed.

Run from the repository root after changing the drawing:

    python3 assets/sidewind/make_icons.py

Needs Pillow. The TV banner's text uses Noto Sans Bold; pass another bold
font with --font if it is somewhere else.
"""
import argparse
import os
from PIL import Image, ImageDraw, ImageFont

RED = (0xCD, 0x20, 0x1F, 255)
WHITE = (255, 255, 255, 255)
CLEAR = (0, 0, 0, 0)

# NewPipe's mark (drawable/splash_foreground.xml, 100-unit viewport). It is
# all straight lines, so it is an exact polygon.
GLYPH = [(23.909, 10.211), (23.909, 89.08), (36.309, 81.743), (36.309, 31.686),
         (66.73, 49.581), (44.234, 62.815), (44.234, 77.053), (90.762, 49.581),
         (43.467, 21.715)]
G_LEFT, G_RIGHT, G_TOP, G_BOTTOM = 23.909, 90.762, 10.211, 89.08
RIBBON = 12.4   # width of the mark's upright
STEP = 54.6     # second mark starts here: the first tip ends inside its upright
GAP = -12.2     # bar starts here after the second tip: the tip ends inside it

WIDTH = STEP + (G_RIGHT - G_LEFT) + GAP + RIBBON   # in mark units
HEIGHT = G_BOTTOM - G_TOP

# On the 108dp adaptive icon canvas: centred, and every corner within the
# 33dp radius that all launcher shapes show.
ADAPTIVE_SCALE = 0.455

MAIN = "app/src/main/res"
OUT = "app/src/sidewind/res"
DENSITIES = ["mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"]
SS = 8  # supersampling


def mark(cx, cy, scale):
    """The mark's three polygons, centred on (cx, cy), `scale` units per mark unit."""
    x0 = cx - WIDTH * scale / 2 - G_LEFT * scale
    y0 = cy - (G_TOP + G_BOTTOM) / 2 * scale
    polys = [[(x0 + (x + i * STEP) * scale, y0 + y * scale) for x, y in GLYPH]
             for i in range(2)]
    bx = x0 + (G_RIGHT + STEP + GAP) * scale
    top, bottom = y0 + G_TOP * scale, y0 + G_BOTTOM * scale
    polys.append([(bx, top), (bx + RIBBON * scale, top),
                  (bx + RIBBON * scale, bottom), (bx, bottom)])
    return polys


def canvas(w, h, fill=CLEAR):
    im = Image.new("RGBA", (w * SS, h * SS), fill)
    return im, ImageDraw.Draw(im)


def draw_polys(d, polys, k, fill=WHITE):
    for p in polys:
        d.polygon([(x * k, y * k) for x, y in p], fill=fill)


def done(im, w, h):
    return im.resize((w, h), Image.LANCZOS)


def size_of(path):
    with Image.open(path) as im:
        return im.size


def save(im, rel):
    path = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    im.save(path, optimize=True)


def foreground(px):
    """Adaptive icon foreground (and monochrome layer): 108dp canvas."""
    im, d = canvas(px, px)
    draw_polys(d, mark(54, 54, ADAPTIVE_SCALE), px * SS / 108)
    return done(im, px, px)


def legacy(px, newpipe_png):
    """Pre-Android 8 launcher icon: NewPipe's red circle and shadow, our mark.
    The circle stands for the 72dp an adaptive icon shows."""
    with Image.open(newpipe_png) as src:
        base = src.convert("RGBA")
    reds = [(x, y) for y in range(px) for x in range(px)
            if base.getpixel((x, y))[:3] == RED[:3]]
    left = min(x for x, _ in reds); right = max(x for x, _ in reds)
    top = min(y for _, y in reds); bottom = max(y for _, y in reds)
    cx, cy = (left + right + 1) / 2, (top + bottom + 1) / 2
    r = (right - left + 1) / 2
    im, d = canvas(px, px)
    k = SS
    rr = r - 0.6  # cover NewPipe's mark, stay inside its circle's soft edge
    d.ellipse([(cx - rr) * k, (cy - rr) * k, (cx + rr) * k, (cy + rr) * k], fill=RED)
    dp = 2 * r / 72  # px per dp
    draw_polys(d, mark(cx, cy, ADAPTIVE_SCALE * dp), k)
    base.alpha_composite(done(im, px, px))
    return base


def notification(px):
    """Status bar icon: white on transparent, 24dp with a 2dp margin."""
    im, d = canvas(px, px)
    scale = 22 / WIDTH
    draw_polys(d, mark(12, 12, scale), px * SS / 24)
    return done(im, px, px)


def update(px):
    """'New version' notification icon: the mark with a download badge."""
    im, d = canvas(px, px)
    k = px * SS / 24
    scale = 22 / WIDTH
    h = HEIGHT * scale
    draw_polys(d, mark(12, 1.5 + h / 2, scale), k)
    bx, by, br = 17.5, 17.5, 6.0
    cut = br + 1.6
    d.ellipse([(bx - cut) * k, (by - cut) * k, (bx + cut) * k, (by + cut) * k], fill=CLEAR)
    d.ellipse([(bx - br) * k, (by - br) * k, (bx + br) * k, (by + br) * k], fill=WHITE)
    ir = br - 1.6
    d.ellipse([(bx - ir) * k, (by - ir) * k, (bx + ir) * k, (by + ir) * k], fill=CLEAR)
    d.rectangle([(bx - 0.75) * k, (by - 3.2) * k, (bx + 0.75) * k, (by + 0.6) * k], fill=WHITE)
    d.polygon([((bx - 2.6) * k, (by + 0.2) * k), ((bx + 2.6) * k, (by + 0.2) * k),
               (bx * k, (by + 2.9) * k)], fill=WHITE)
    return done(im, px, px)


def tv_banner(w, h, font_path, name="Sidewind"):
    """Android TV banner: red, the mark and the app's name."""
    im, d = canvas(w, h, RED)
    k = SS
    font = ImageFont.truetype(font_path, 40 * k)
    tl, tt, tr, tb = d.textbbox((0, 0), name, font=font)
    mark_h = 52
    scale = mark_h / HEIGHT
    mark_w = WIDTH * scale
    space = 16
    total = mark_w + space + (tr - tl) / k
    x = (w - total) / 2
    draw_polys(d, mark(x + mark_w / 2, h / 2, scale), k)
    tx = (x + mark_w + space) * k - tl
    ty = h / 2 * k - (tt + tb) / 2
    d.text((tx, ty), name, font=font, fill=WHITE)
    return done(im, w, h)


def vector(polys, size=100):
    paths = "\n".join(
        "    <path\n        android:fillColor=\"#ffffff\"\n        android:pathData=\"M"
        + " L".join(f"{x:.3f},{y:.3f}" for x, y in p) + " Z\" />"
        for p in polys)
    return ("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            "<!-- Sidewind's mark. Generated by assets/sidewind/make_icons.py. -->\n"
            "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
            f"    android:width=\"{size}dp\"\n    android:height=\"{size}dp\"\n"
            f"    android:viewportWidth=\"{size}\"\n    android:viewportHeight=\"{size}\">\n"
            f"{paths}\n</vector>\n")


def svg(size=512):
    """Master drawing for the README and store listings."""
    r = size / 2
    polys = mark(r, r, ADAPTIVE_SCALE * size / 72)
    shapes = "\n".join(
        '  <polygon fill="#ffffff" points="'
        + " ".join(f"{x:.2f},{y:.2f}" for x, y in p) + '"/>' for p in polys)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" '
            f'viewBox="0 0 {size} {size}">\n'
            f'  <circle cx="{r}" cy="{r}" r="{r}" fill="#CD201F"/>\n{shapes}\n</svg>\n')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--font", default="/usr/share/fonts/truetype/noto/NotoSans-Bold.ttf")
    args = ap.parse_args()

    for dens in DENSITIES:
        rel = f"mipmap-{dens}/ic_launcher_foreground.png"
        save(foreground(size_of(os.path.join(MAIN, rel))[0]), rel)
        rel = f"mipmap-{dens}/ic_launcher.png"
        src = os.path.join(MAIN, rel)
        save(legacy(size_of(src)[0], src), rel)
        for name, fn in (("ic_newpipe_triangle_white", notification),
                         ("ic_newpipe_update", update)):
            rel = f"drawable-{dens}/{name}.png"
            save(fn(size_of(os.path.join(MAIN, rel))[0]), rel)

    rel = "mipmap-xhdpi/newpipe_tv_banner.png"
    save(tv_banner(*size_of(os.path.join(MAIN, rel)), args.font), rel)

    path = os.path.join(OUT, "drawable/splash_foreground.xml")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        f.write(vector(mark(50, 50, 84 / WIDTH)))

    with open("assets/sidewind/icon.svg", "w") as f:
        f.write(svg())


if __name__ == "__main__":
    main()
