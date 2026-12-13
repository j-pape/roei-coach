#!/usr/bin/env python3
"""Store screenshots with a headline (phase 9e): puts every plain 6.9-inch screenshot in a self-drawn phone frame on a brand-coloured background with a Dutch headline and subline.

Usage: compose-store-captions.py <plain dir> <output dir> <work dir for the fonts>
Input: <plain dir>/NN-name.jpeg (1320 x 2868, the six of the store); output: <output dir>/NN-name.jpeg, 1320 x 2868, RGB without alpha.
Typography and colours: docs/huisstijl.md (Ubuntu Sans, licence in website/public/fonts/LICENCE-UbuntuFontLicence.txt, which allows embedding; marine #0B2A4A, primary #0B5CAD, accent #5CC8FF).
The font file of the website is a variable WOFF2: it is turned into two static TTF files (weights 700 and 400) with fontTools. The phone frame is drawn here (a rounded rectangle with a bezel, shadow and
side buttons); no device artwork or other material of Apple is used. Requires Pillow, fontTools and brotli.
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1320, 2868
SS = 2  # supersampling for the shapes
MARINE, PRIMARY, ACCENT, WHITE, SOFT = (11, 42, 74), (11, 92, 173), (92, 200, 255), (255, 255, 255), (214, 234, 248)

# the captions: truthful about what the app does (docs/app-store/store-listing.md, app-privacy.md)
CAPTIONS = {
    "01-speler": ("Zie hoe de haal wordt opgebouwd", "Benen, rug en armen per haal, uit je eigen video"),
    "02-o-diagram": ("Elke haal in één diagram", "Het O-diagram laat zien wie wanneer werk doet"),
    "03-ploeg": ("Ook voor ploegen", "Vergelijk de timing van alle roeiers in de boot"),
    "04-krachtcurve": ("Krachtcurve naast de video", "Concept2 PM5 en WaterRower via Bluetooth"),
    "05-kerngetallen": ("Alle kerngetallen op een rij", "Tempo, stuwtijd, haallengte en meer"),
    "06-start": ("Alles blijft op je iPhone", "Geen account, geen advertenties, geen internet nodig"),
}


def make_fonts(work):
    """Static TTF files from the variable WOFF2 of the website (weights 700 and 400)."""
    from fontTools.ttLib import TTFont
    from fontTools.varLib import instancer
    here = os.path.dirname(os.path.abspath(__file__))
    src = os.path.join(here, "..", "..", "website", "public", "fonts", "UbuntuSans-latin-wght.woff2")
    os.makedirs(work, exist_ok=True)
    out = {}
    for name, wght in (("bold", 700), ("regular", 400)):
        path = os.path.join(work, f"UbuntuSans-{name}.ttf")
        if not os.path.exists(path):
            font = TTFont(src)
            font.flavor = None
            instancer.instantiateVariableFont(font, {"wght": wght}, inplace=True)
            font.save(path)
        out[name] = path
    return out


def wrap(draw, text, font, max_w):
    """Lines that fit `max_w`; when it takes two lines they are balanced (no single word on the second line)."""
    if draw.textlength(text, font=font) <= max_w:
        return [text]
    words = text.split()
    best = None
    for i in range(1, len(words)):
        l1, l2 = " ".join(words[:i]), " ".join(words[i:])
        w = max(draw.textlength(l1, font=font), draw.textlength(l2, font=font))
        if w <= max_w and (best is None or w < best[0]):
            best = (w, [l1, l2])
    if best:
        return best[1]
    lines, cur = [], ""
    for w in words:
        t = (cur + " " + w).strip()
        if draw.textlength(t, font=font) <= max_w or not cur:
            cur = t
        else:
            lines.append(cur)
            cur = w
    lines.append(cur)
    return lines


def background():
    img = Image.new("RGB", (W, H), MARINE)
    px = img.load()
    # vertical gradient marine -> a slightly lighter blue at the bottom, plus a soft glow behind the phone
    for y in range(H):
        t = y / (H - 1)
        c = tuple(int(MARINE[i] + (PRIMARY[i] - MARINE[i]) * (t ** 1.6) * 0.75) for i in range(3))
        for x in range(W):
            px[x, y] = c
    glow = Image.new("L", (W, H), 0)
    ImageDraw.Draw(glow).ellipse([W * 0.5 - 620, 1250 - 520, W * 0.5 + 620, 1250 + 900], fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(160))
    img.paste(Image.new("RGB", (W, H), ACCENT), (0, 0), glow.point(lambda v: int(v * 0.35)))
    return img


def rounded_mask(size, radius):
    m = Image.new("L", (size[0] * SS, size[1] * SS), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] * SS - 1, size[1] * SS - 1], radius * SS, fill=255)
    return m.resize(size, Image.LANCZOS)


def compose(shot_path, out_path, title, sub, fonts):
    img = background()
    d = ImageDraw.Draw(img)
    f_title = ImageFont.truetype(fonts["bold"], 112)
    f_sub = ImageFont.truetype(fonts["regular"], 52)
    margin = 90
    y = 150
    for line in wrap(d, title, f_title, W - 2 * margin):
        d.text((W / 2, y), line, font=f_title, fill=WHITE, anchor="mt")
        y += 128
    y += 18
    for line in wrap(d, sub, f_sub, W - 2 * margin):
        d.text((W / 2, y), line, font=f_sub, fill=SOFT, anchor="mt")
        y += 68
    # phone: the screenshot scaled down inside a bezel
    shot = Image.open(shot_path).convert("RGB")
    sw = 990
    sh = round(shot.height * sw / shot.width)
    shot = shot.resize((sw, sh), Image.LANCZOS)
    bez = 20
    pw, ph = sw + 2 * bez, sh + 2 * bez
    px0 = (W - pw) // 2
    py0 = H - ph - 60
    r_out, r_in = 150, 150 - bez
    # shadow
    shadow = Image.new("L", (W, H), 0)
    ImageDraw.Draw(shadow).rounded_rectangle([px0 + 10, py0 + 40, px0 + pw - 10, py0 + ph + 40], r_out, fill=210)
    shadow = shadow.filter(ImageFilter.GaussianBlur(46))
    img.paste(Image.new("RGB", (W, H), (2, 10, 22)), (0, 0), shadow)
    # side buttons (left: volume, right: power)
    d = ImageDraw.Draw(img)
    for yy, hh in ((py0 + 330, 90), (py0 + 450, 150), (py0 + 630, 150)):
        d.rounded_rectangle([px0 - 8, yy, px0 + 4, yy + hh], 5, fill=(26, 38, 54))
    d.rounded_rectangle([px0 + pw - 4, py0 + 520, px0 + pw + 8, py0 + 520 + 230], 5, fill=(26, 38, 54))
    # body: dark bezel with a thin lighter edge
    body = Image.new("RGB", (pw, ph), (8, 14, 24))
    img.paste(body, (px0, py0), rounded_mask((pw, ph), r_out))
    edge = Image.new("L", (pw, ph), 0)
    ImageDraw.Draw(edge).rounded_rectangle([0, 0, pw - 1, ph - 1], r_out, outline=255, width=3)
    img.paste(Image.new("RGB", (pw, ph), (52, 72, 98)), (px0, py0), edge)
    img.paste(shot, (px0 + bez, py0 + bez), rounded_mask((sw, sh), r_in))
    img.save(out_path, "JPEG", quality=94, subsampling=0)


def main():
    plain, out, work = sys.argv[1:4]
    os.makedirs(out, exist_ok=True)
    fonts = make_fonts(work)
    for stem, (title, sub) in CAPTIONS.items():
        src = os.path.join(plain, stem + ".jpeg")
        if not os.path.exists(src):
            sys.exit(f"missing {src}")
        compose(src, os.path.join(out, stem + ".jpeg"), title, sub, fonts)
        print("captioned", stem)


if __name__ == "__main__":
    main()
