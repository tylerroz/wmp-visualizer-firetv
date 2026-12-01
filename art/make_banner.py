#!/usr/bin/env python3
"""Generate the Fire TV launcher banner (and a large master copy).

Draws a spectrum "starburst" ring with fading echo rings, the same look as
the in-app presets, next to the app name.

Usage: python make_banner.py <font.ttf> <out_dir>
  Requires Pillow and numpy. Font: Outfit (SIL OFL), https://github.com/Outfitio/Outfit-Fonts
Outputs:
  <out_dir>/banner-1280x720.png   master (also usable as Appstore background art)
  <out_dir>/banner.png            320x180 launcher banner
  <out_dir>/icon-512.png          square app icon master (Appstore icon size)
  <out_dir>/drawable-*/ic_launcher.png  launcher icons per density
"""
import colorsys
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1280, 720
SS = 2                                   # supersampling for smooth edges
CX, CY = 0.25 * W, 0.5 * H               # ring center
R_IN = 72                                # inner radius of the bars
N_BARS = 64
ICON_SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def hsv_rgb(h, s, v):
    return np.array(colorsys.hsv_to_rgb(h % 1.0, s, v))


def spectrum(n):
    """A pleasing, deterministic 'music' shape: strong lows, a mid bump, airy highs."""
    x = np.linspace(0, 1, n)
    base = 0.95 * np.exp(-3.2 * x) + 0.45 * np.exp(-((x - 0.45) / 0.12) ** 2) + 0.18
    wobble = 0.12 * np.sin(x * 37.0) + 0.08 * np.sin(x * 91.0 + 1.3)
    return np.clip(base + wobble, 0.15, 1.1)


def render_art():
    w, h = W * SS, H * SS
    ys, xs = np.mgrid[0:h, 0:w].astype(np.float32) / SS
    dx, dy = xs - CX, ys - CY
    r = np.hypot(dx, dy)
    ang = (np.arctan2(dy, dx) / (2 * math.pi) + 0.25) % 1.0   # 0 at top, clockwise

    img = np.zeros((h, w, 3), np.float32)

    # Background: deep indigo glow behind the ring, near-black at the edges
    bg = np.exp(-(r / 520.0) ** 2)
    img += bg[..., None] * np.array([0.10, 0.05, 0.22]) + np.array([0.012, 0.008, 0.03])

    # Hue per angle (rainbow wheel, rotated so warm colors sit at the top)
    hue = (ang + 0.92) % 1.0
    # Vectorized HSV -> RGB with saturation 0.75, value 1
    hh = hue * 6.0
    k = lambda n: (n + hh) % 6.0
    f = lambda n: 1.0 - 0.75 * np.clip(np.minimum(k(n), 4.0 - k(n)), 0.0, 1.0)
    color = np.stack([f(5.0), f(3.0), f(1.0)], -1)

    # Echo rings (feedback-trail look), fading outward
    echo = np.zeros_like(r)
    for i in range(1, 7):
        radius = R_IN + 125 + i * 40
        width = 2.2
        echo += np.clip(1.0 - np.abs(r - radius) / width, 0, 1) * (0.55 * 0.68 ** i)
    img += echo[..., None] * color * 0.9

    # Spectrum bars, mirrored left/right so the ring is symmetric
    spec = spectrum(N_BARS // 2)
    slot = ang * N_BARS
    idx = np.floor(slot).astype(int) % N_BARS
    mirror = np.where(idx < N_BARS // 2, idx, N_BARS - 1 - idx)
    length = 30 + 140 * spec[mirror]
    frac = slot - np.floor(slot)
    bar_w = np.clip(1.0 - np.abs(frac - 0.5) / 0.30, 0, 1) * 1.6     # soft angular edges
    radial = np.clip((r - R_IN) / 3.0, 0, 1) * np.clip((R_IN + length - r) / 3.0, 0, 1)
    tip_fade = 0.55 + 0.45 * np.clip(1.0 - (r - R_IN) / np.maximum(length, 1), 0, 1)
    bars = np.clip(bar_w, 0, 1) * radial * tip_fade
    bars_rgb = bars[..., None] * color

    # Inner ring line
    ring = np.clip(1.0 - np.abs(r - (R_IN - 10)) / 2.5, 0, 1)
    bars_rgb += ring[..., None] * color * 0.9

    img += bars_rgb

    # Glow: blurred copy of the bright parts
    glow_src = Image.fromarray((np.clip(bars_rgb, 0, 1) * 255).astype(np.uint8))
    glow = np.asarray(glow_src.filter(ImageFilter.GaussianBlur(22 * SS)), np.float32) / 255
    img += glow * 1.1

    # Core: warm white center
    core = np.exp(-(r / 38.0) ** 2)
    img += core[..., None] * np.array([1.0, 0.92, 0.98]) * 0.95

    img = 1.0 - np.exp(-img * 1.15)        # soft tone-map so highlights don't clip harshly
    out = Image.fromarray((np.clip(img, 0, 1) * 255).astype(np.uint8))
    return out.resize((W, H), Image.LANCZOS)


KICKER = "Tyler\u2019s WMP"   # small line above the title
TITLE = "Visualizer"


def fit_font(d, font_path, text, weight, start, max_w):
    size = start
    while True:
        font = ImageFont.truetype(font_path, size)
        font.set_variation_by_name(weight)
        bbox = d.textbbox((0, 0), text, font=font)
        if bbox[2] - bbox[0] <= max_w or size <= 40:
            return font, bbox
        size -= 2


def draw_title(img, font_path):
    d = ImageDraw.Draw(img)
    x0 = int(0.475 * W)
    max_w = W - x0 - 90                    # keep a right margin
    title_font, tb = fit_font(d, font_path, TITLE, "SemiBold", 150, max_w)
    kick_font, kb = fit_font(d, font_path, KICKER, "Medium", 84, max_w)

    gap = 18
    kick_h, title_h = kb[3] - kb[1], tb[3] - tb[1]
    block_h = kick_h + gap + title_h
    top = CY - block_h / 2 - 10
    ky = int(top - kb[1])
    ty = int(top + kick_h + gap - tb[1])

    # Subtle glow behind the text for legibility on any tile background
    shadow = Image.new("L", img.size, 0)
    sd = ImageDraw.Draw(shadow)
    sd.text((x0, ky), KICKER, font=kick_font, fill=200)
    sd.text((x0, ty), TITLE, font=title_font, fill=200)
    shadow = shadow.filter(ImageFilter.GaussianBlur(14))
    img.paste((20, 8, 40), (0, 0), shadow.point(lambda v: v * 0.6))

    d.text((x0 - 2, ky), KICKER, font=kick_font, fill=(214, 200, 255))
    d.text((x0, ty), TITLE, font=title_font, fill=(255, 255, 255))

    # Thin rainbow underline echoing the ring colors
    tw = tb[2] - tb[0]
    uy = ty + tb[3] + 20
    for i in range(tw):
        c = hsv_rgb(0.92 + i / tw * 0.8, 0.75, 1.0)
        d.line([(x0 + i, uy), (x0 + i, uy + 5)], fill=tuple(int(v * 255) for v in c))
    return img


def main():
    font_path, out_dir = sys.argv[1], sys.argv[2]
    os.makedirs(out_dir, exist_ok=True)
    art = render_art()

    # Square app icon: the ring, cropped from the art before the title is added
    half = 280
    icon = art.crop((int(CX) - half, int(CY) - half, int(CX) + half, int(CY) + half))
    icon = icon.resize((512, 512), Image.LANCZOS)
    icon.save(os.path.join(out_dir, "icon-512.png"), optimize=True)
    for density, px in ICON_SIZES.items():
        d = os.path.join(out_dir, "drawable-" + density)
        os.makedirs(d, exist_ok=True)
        icon.resize((px, px), Image.LANCZOS).save(os.path.join(d, "ic_launcher.png"), optimize=True)

    img = draw_title(art, font_path)
    master = os.path.join(out_dir, "banner-1280x720.png")
    img.save(master, optimize=True)
    img.resize((320, 180), Image.LANCZOS).save(os.path.join(out_dir, "banner.png"), optimize=True)
    print("wrote banner-1280x720.png, banner.png, icon-512.png and drawable-*/ic_launcher.png to", out_dir)


if __name__ == "__main__":
    main()
