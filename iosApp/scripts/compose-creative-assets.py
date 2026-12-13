#!/usr/bin/env python3
"""App Store Connect creative assets (optional "Header and Search Results", visible on iOS 27 and later).

Usage: compose-creative-assets.py <plain screenshot dir> <output dir> <work dir for the fonts> [--debug]
Input: <plain dir>/01-speler.jpeg and 02-o-diagram.jpeg (1320 x 2868, from ios-screenshots.yml, without caption).
Output: header-3840x1646.png and search-3840x2560.png, RGB without alpha (sRGB). With --debug also header-debug.png and search-debug.png with the art safe areas drawn in.

Apple art safe areas (centred): header 1646 x 661 at (1097, 493); search results 2168 x 1030 at (836, 765). Everything outside is only atmosphere
(gradient, glow, water lines) because those parts are cropped on some devices. Text and the key app UI stay inside the safe area; the phones run on below it and fade out softly (no cut line).
The skeleton motif is drawn as vectors from the joint positions of the app icon (iosApp/Assets.xcassets/AppIcon.appiconset), not scaled up from the PNG.
Fonts, colours and wrap() come from compose-store-captions.py. No photos and no real people: illustration and synthetic app UI only. Requires Pillow, fontTools and brotli.
"""
import importlib.util
import math
import os
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

_here = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("captions", os.path.join(_here, "compose-store-captions.py"))
captions = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(captions)
MARINE, PRIMARY, ACCENT, WHITE, SOFT = captions.MARINE, captions.PRIMARY, captions.ACCENT, captions.WHITE, captions.SOFT

SS = 2
HEADER = dict(size=(3840, 1646), safe=(1097, 493, 1646, 661))
SEARCH = dict(size=(3840, 2560), safe=(836, 765, 2168, 1030))

# joints of the app icon in its 1024 x 1024 coordinate space
J = dict(head=(603, 138), shoulder=(525, 295), elbow=(721, 374), hand=(918, 466), hip=(342, 663), knee=(642, 453), ankle=(709, 753))
BONES = [("head", "shoulder", 120), ("shoulder", "hip", 140), ("hip", "knee", 130), ("knee", "ankle", 130), ("shoulder", "elbow", 100), ("elbow", "hand", 100)]
ICON_BOX = (190, 20, 1010, 890)  # icon area with the skeleton and the water line
HALO, BONE, JOINT, OUTLINE, WATER = (40, 114, 196), WHITE, (98, 200, 255), (11, 42, 74), (85, 182, 236)


def skeleton(scale):
    """RGBA layer with the icon skeleton (halo, bones, joints, water line) drawn as vectors; returns the layer."""
    x0, y0, x1, y1 = ICON_BOX
    s = scale * SS
    w, h = round((x1 - x0) * s), round((y1 - y0) * s)
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    def p(name):
        return ((J[name][0] - x0) * s, (J[name][1] - y0) * s)

    def disc(c, r, fill):
        d.ellipse([c[0] - r, c[1] - r, c[0] + r, c[1] + r], fill=fill)

    for a, b, width in BONES:
        d.line([p(a), p(b)], fill=HALO, width=round(width * s))
        disc(p(a), width * s / 2, HALO)
        disc(p(b), width * s / 2, HALO)
    disc(p("head"), 110 * s, HALO)
    for a, b, _ in BONES:
        d.line([p(a), p(b)], fill=BONE, width=round(26 * s))
    for name in J:
        disc(p(name), 50 * s, OUTLINE)
        disc(p(name), 38 * s, JOINT)
    d.rounded_rectangle([(168 - x0) * s, (842 - y0) * s, (856 - x0) * s, (875 - y0) * s], 17 * s, fill=WATER)
    return layer.resize((w // SS, h // SS), Image.LANCZOS)


def background(size, glow_at):
    """Marine -> primary gradient (top to bottom), a soft accent glow, and calm water lines."""
    w, h = size
    grad = Image.linear_gradient("L").resize((w, h), Image.BILINEAR).point(lambda v: int(255 * (v / 255) ** 1.6 * 0.75))
    img = Image.composite(Image.new("RGB", size, PRIMARY), Image.new("RGB", size, MARINE), grad)
    glow = Image.new("L", size, 0)
    gx, gy, gr = glow_at
    ImageDraw.Draw(glow).ellipse([gx - gr * 1.6, gy - gr, gx + gr * 1.6, gy + gr], fill=90)
    glow = glow.filter(ImageFilter.GaussianBlur(gr * 0.45))
    img.paste(Image.new("RGB", size, ACCENT), (0, 0), glow.point(lambda v: int(v * 0.35)))
    return img


def waves(img, y_values, amp, length, alpha, width=5):
    """Water lines: sine curves across the whole width, thin and transparent (atmosphere only)."""
    over = Image.new("RGBA", img.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(over)
    for i, y in enumerate(y_values):
        pts = [(x, y + amp * math.sin(2 * math.pi * x / length + i * 1.3)) for x in range(0, img.width + 20, 20)]
        d.line(pts, fill=(*ACCENT, alpha), width=width, joint="curve")
    img.paste(over, (0, 0), over)


def fit_text(draw, text, path, size, max_w):
    while True:
        font = ImageFont.truetype(path, size)
        if draw.textlength(text, font=font) <= max_w or size < 20:
            return font
        size -= 2


def check_inside(box, safe, what):
    x0, y0, x1, y1 = box
    sx, sy, sw, sh = safe
    if x0 < sx or y0 < sy or x1 > sx + sw or y1 > sy + sh:
        sys.exit(f"{what} {box} falls outside the safe area {safe}")


def draw_debug(img, safe, path):
    out = img.copy()
    sx, sy, sw, sh = safe
    ImageDraw.Draw(out).rectangle([sx, sy, sx + sw - 1, sy + sh - 1], outline=(255, 60, 60), width=6)
    out.save(path, "PNG")


def header(fonts):
    size, safe = HEADER["size"], HEADER["safe"]
    sx, sy, sw, sh = safe
    img = background(size, (size[0] / 2, size[1] / 2, 520))
    waves(img, [150, 260, 370, 1290, 1400, 1510], 22, 900, 38)
    waves(img, [1190], 14, 1300, 24)
    d = ImageDraw.Draw(img)
    skel = skeleton(0.62)
    gap = 70
    title, phrase = "Roei-coach", "Roeitechniek met je camera"
    max_text = sw - 60 - skel.width - gap
    f_title = fit_text(d, title, fonts["bold"], 190, max_text)
    f_phrase = fit_text(d, phrase, fonts["regular"], 70, max_text)
    tw = max(d.textlength(title, font=f_title), d.textlength(phrase, font=f_phrase))
    group_w = skel.width + gap + tw
    gx = sx + (sw - group_w) / 2
    cy = sy + sh / 2
    img.paste(skel, (round(gx), round(cy - skel.height / 2)), skel)
    tx = gx + skel.width + gap
    th = f_title.size + 40 + f_phrase.size
    ty = cy - th / 2
    d.text((tx, ty), title, font=f_title, fill=WHITE, anchor="lt")
    d.text((tx + 4, ty + f_title.size + 40), phrase, font=f_phrase, fill=SOFT, anchor="lt")
    check_inside((gx, cy - max(skel.height, th) / 2, gx + group_w, cy + max(skel.height, th) / 2), safe, "header content")
    return img


def phone(shot, width, fade_from):
    """RGBA phone (bezel, edge, the whole screenshot) that fades out towards its bottom from `fade_from` px on, so there is no hard cut line."""
    bez = 12
    sw = width - 2 * bez
    screen = shot.resize((sw, round(shot.height * sw / shot.width)), Image.LANCZOS)
    ph = screen.height + bez
    r_out, r_in = 92, 80
    big = Image.new("RGBA", (width * SS, (ph + 400) * SS), (0, 0, 0, 0))
    ImageDraw.Draw(big).rounded_rectangle([0, 0, width * SS - 1, (ph + 400) * SS - 1], r_out * SS, fill=(8, 14, 24, 255), outline=(52, 72, 98, 255), width=3 * SS)
    body = big.resize((width, ph + 400), Image.LANCZOS)
    m = Image.new("L", (sw * SS, screen.height * SS), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, sw * SS - 1, screen.height * SS - 1], r_in * SS, fill=255)
    body.paste(screen, (bez, bez), m.resize(screen.size, Image.LANCZOS))
    body = body.crop((0, 0, width, ph))
    fade = Image.new("L", (width, ph), 255)
    fd = ImageDraw.Draw(fade)
    for y in range(fade_from, ph):
        fd.line([(0, y), (width, y)], fill=round(255 * (1 - (y - fade_from) / (ph - fade_from)) ** 1.5))
    body.putalpha(ImageChops.multiply(body.getchannel("A"), fade))
    return body


def search(fonts, plain):
    size, safe = SEARCH["size"], SEARCH["safe"]
    sx, sy, sw, sh = safe
    img = background(size, (size[0] * 0.6, size[1] / 2, 700))
    waves(img, [180, 300, 420, 540, 2020, 2140, 2260, 2380], 26, 1100, 34)
    d = ImageDraw.Draw(img)
    pw = 640
    shot1 = Image.open(os.path.join(plain, "01-speler.jpeg")).convert("RGB")
    shot2 = Image.open(os.path.join(plain, "02-o-diagram.jpeg")).convert("RGB")
    overlap = 90
    phones_w = 2 * pw - overlap
    inset = 50
    text_w = sw - phones_w - 90 - inset
    # phones: top, left and right inside the safe area; they run on below it and fade out softly (the part inside the safe area is complete)
    p2 = phone(shot2, pw, sh - 70)
    p1 = phone(shot1, pw, sh)
    px = sx + sw - phones_w
    for ph_img, x, y in ((p2, px, sy + 70), (p1, px + pw - overlap, sy)):
        shadow = Image.new("L", size, 0)
        ImageDraw.Draw(shadow).rounded_rectangle([x - 10, y, x + ph_img.width + 10, y + ph_img.height * 0.5], 92, fill=200)
        shadow = shadow.filter(ImageFilter.GaussianBlur(36))
        img.paste(Image.new("RGB", size, (2, 10, 22)), (0, 0), shadow.crop((0, 0) + size))
        img.paste(ph_img, (x, y), ph_img)
    d = ImageDraw.Draw(img)
    title, sub = "Analyseer je roeihaal", "Zie benen, rug en armen per haal, uit je eigen video"
    f_sub = ImageFont.truetype(fonts["regular"], 58)
    t_lines = captions.wrap(d, title, ImageFont.truetype(fonts["bold"], 150), text_w) if d.textlength(title, font=ImageFont.truetype(fonts["bold"], 150)) > text_w else [title]
    f_title = ImageFont.truetype(fonts["bold"], 150)
    s_lines = captions.wrap(d, sub, f_sub, text_w)
    th = len(t_lines) * 168 + 36 + len(s_lines) * 80
    y = sy + (sh - th) / 2
    top = y
    for line in t_lines:
        d.text((sx + inset, y), line, font=f_title, fill=WHITE, anchor="lt")
        y += 168
    y += 36
    for line in s_lines:
        d.text((sx + inset, y), line, font=f_sub, fill=SOFT, anchor="lt")
        y += 80
    widest = max([d.textlength(l, font=f_title) for l in t_lines] + [d.textlength(l, font=f_sub) for l in s_lines])
    check_inside((sx + inset, top, sx + inset + widest, y), safe, "search text")
    check_inside((px, sy, sx + sw, sy + 1), safe, "search phones (top, left, right)")
    return img


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    debug = "--debug" in sys.argv
    plain, out, work = args
    os.makedirs(out, exist_ok=True)
    fonts = captions.make_fonts(work)
    for name, img, safe in (("header-3840x1646", header(fonts), HEADER["safe"]), ("search-3840x2560", search(fonts, plain), SEARCH["safe"])):
        img = img.convert("RGB")
        img.save(os.path.join(out, name + ".png"), "PNG")
        if debug:
            draw_debug(img, safe, os.path.join(out, name.split("-")[0] + "-debug.png"))
        print("composed", name)


if __name__ == "__main__":
    main()
