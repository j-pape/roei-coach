#!/usr/bin/env python3
"""Draws the cartoon rower video behind the skeleton of the store screenshots (phase 9e). Only for the CI; the output is not in git.

An illustration, no photo and no real person: a boat on water with a rower drawn from joint angles. The geometry and the stroke timing are the same as `ScreenshotRower`
(android/shared/src/iosMain/kotlin/nl/roeicoach/demo/ScreenshotRower.kt): keep the two in step, the skeleton the app computes from the synthetic landmarks has to sit on this drawing.

Usage: render-demo-rower.py <output.mp4> <seconds> <spm> [crew]
  crew: draws a second rower (shifted by CREW_DX, lag 0.05 s) like the crew session of `ScreenshotData`.
Requires Pillow and ffmpeg. With the environment variable ROWER_DUMP=<dir> only a few frames are written as PNG there (to look at the drawing without ffmpeg).
"""
import os
import math
import subprocess
import sys

from PIL import Image, ImageDraw

W, H = 1280, 720
SS = 2  # supersampling
FPS = 30
ANKLE_X, ANKLE_Y, SEAT_Y = 1010.0, 470.0, 395.0
THIGH, SHIN, TORSO, ARM = 165.0, 150.0, 160.0, 175.0
DRIVE_FRACTION = 0.40
CREW_DX = -0.26 * W
CREW_LAG = 0.05


def smooth(x):
    c = min(1.0, max(0.0, x))
    return c * c * (3 - 2 * c)


def ease_out(x):
    return math.sin(math.pi / 2 * min(1.0, max(0.0, x)))


def clamp01(x):
    return min(1.0, max(0.0, x))


def progress(u):
    f = u - math.floor(u)
    if f < DRIVE_FRACTION:
        d = f / DRIVE_FRACTION
        return ease_out(d / 0.62), smooth((d - 0.1) / 0.8), smooth((d - 0.45) / 0.55)
    r = (f - DRIVE_FRACTION) / (1 - DRIVE_FRACTION)
    return 1 - clamp01((r - 0.35) / 0.65) ** 1.6, 1 - clamp01((r - 0.1) / 0.9) ** 1.6, 1 - smooth(r / 0.32)


def phase(t, spm, lag=0.0):
    x = t - lag
    return x * spm / 60.0 + 0.04 * math.sin(2 * math.pi * x / 11.0)


def joints(u, dx=0.0):
    legs, trunk, arms = progress(u)
    ax = ANKLE_X + dx
    ankle = (ax, ANKLE_Y)
    dist = 105.0 + (300.0 - 105.0) * legs
    hip = (ax - dist, SEAT_Y)
    ddx, ddy = ankle[0] - hip[0], ankle[1] - hip[1]
    d = min(math.hypot(ddx, ddy), THIGH + SHIN - 1.0)
    a = (THIGH * THIGH - SHIN * SHIN + d * d) / (2 * d)
    h = math.sqrt(max(0.0, THIGH * THIGH - a * a))
    mx, my = hip[0] + a * ddx / d, hip[1] + a * ddy / d
    knee = (mx + h * ddy / d, my - h * ddx / d)
    lean = (25.0 - 55.0 * trunk) * math.pi / 180.0
    shoulder = (hip[0] + TORSO * math.sin(lean), hip[1] - TORSO * math.cos(lean))
    hand_catch = (shoulder[0] + ARM * 0.97, shoulder[1] + 28.0)
    hand_finish = (shoulder[0] + 38.0, shoulder[1] + 62.0)
    hand = (hand_catch[0] + (hand_finish[0] - hand_catch[0]) * arms, hand_catch[1] + (hand_finish[1] - hand_catch[1]) * arms)
    elbow = ((shoulder[0] + hand[0]) / 2 - 6 * arms, (shoulder[1] + hand[1]) / 2 + 34.0 * arms + 6.0)
    head = (shoulder[0] + 22 * math.sin(lean) + 6, shoulder[1] - 52.0)
    return dict(hip=hip, knee=knee, ankle=ankle, shoulder=shoulder, elbow=elbow, hand=hand, head=head)


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def background(t, boat_x0, boat_x1):
    img = Image.new("RGB", (W * SS, H * SS))
    dr = ImageDraw.Draw(img)
    horizon = 330
    for y in range(0, horizon * SS, 2):  # sky
        dr.rectangle([0, y, W * SS, y + 2], fill=lerp((150, 196, 232), (222, 236, 246), y / (horizon * SS)))
    # far shore: trees as dark rounded bumps, slowly drifting
    off = (-t * 6.0) % 160
    for k in range(-2, 12):
        cx = (k * 160 - off) * SS
        hgt = 38 + 14 * math.sin(k * 1.7)
        dr.ellipse([cx - 90 * SS, (horizon - hgt) * SS, cx + 90 * SS, (horizon + 40) * SS], fill=(52, 96, 70))
    dr.rectangle([0, (horizon + 14) * SS, W * SS, (horizon + 20) * SS], fill=(90, 120, 96))
    for y in range((horizon + 20) * SS, H * SS, 2):  # water
        dr.rectangle([0, y, W * SS, y + 2], fill=lerp((78, 128, 160), (28, 70, 104), (y - (horizon + 20) * SS) / ((H - horizon - 20) * SS)))
    for k in range(26):  # ripples, drifting to the right (the boat moves to the left, bow first: the rower faces the stern with the feet at the right)
        y = 372 + (k * 37) % 330
        x = ((k * 211) + t * (30 + (k % 5) * 14)) % (W + 200) - 100
        dr.line([x * SS, y * SS, (x + 60 + (k % 4) * 20) * SS, y * SS], fill=(150, 190, 215), width=2 * SS)
    # hull
    top, wl = 484, 512
    dr.polygon([((boat_x0 - 40) * SS, (top - 6) * SS), ((boat_x0 + 120) * SS, (top - 2) * SS), (boat_x1 * SS, (top - 8) * SS), ((boat_x1 - 20) * SS, (wl + 12) * SS), ((boat_x0 + 90) * SS, (wl + 14) * SS)], fill=(236, 238, 240))
    dr.line([(boat_x0 + 20) * SS, (top + 10) * SS, (boat_x1 - 10) * SS, (top + 6) * SS], fill=(30, 62, 120), width=5 * SS)
    dr.rectangle([boat_x0 * SS, (wl + 10) * SS, boat_x1 * SS, (wl + 15) * SS], fill=(60, 110, 140))
    return img, dr


def line(dr, a, b, color, width):
    dr.line([a[0] * SS, a[1] * SS, b[0] * SS, b[1] * SS], fill=color, width=int(width * SS))
    r = width * SS / 2
    for p in (a, b):
        dr.ellipse([p[0] * SS - r, p[1] * SS - r, p[0] * SS + r, p[1] * SS + r], fill=color)


def rower(dr, j, jersey, shorts):
    skin = (226, 178, 140)
    seat = (j["hip"][0], SEAT_Y + 14)
    dr.rectangle([(seat[0] - 40) * SS, seat[1] * SS, (seat[0] + 40) * SS, (seat[1] + 9) * SS], fill=(40, 44, 52))
    rail_l, rail_r = j["hip"][0] - 230, j["ankle"][0] - 60
    dr.rectangle([rail_l * SS, (SEAT_Y + 24) * SS, rail_r * SS, (SEAT_Y + 30) * SS], fill=(70, 74, 84))
    for px in (rail_l + 20, rail_r - 20):
        dr.rectangle([(px - 5) * SS, (SEAT_Y + 30) * SS, (px + 5) * SS, 486 * SS], fill=(70, 74, 84))
    ax, ay = j["ankle"]
    dr.polygon([(x * SS, y * SS) for x, y in [(ax - 14, ay + 12), (ax + 44, ay + 6), (ax + 44, ay + 22), (ax - 22, ay + 22)]], fill=(30, 30, 36))  # shoe
    line(dr, j["knee"], j["ankle"], skin, 26)  # shin
    line(dr, j["hip"], j["knee"], shorts, 40)  # thigh
    line(dr, j["hip"], j["shoulder"], jersey, 56)  # trunk
    line(dr, j["shoulder"], j["elbow"], jersey, 24)  # upper arm
    line(dr, j["elbow"], j["hand"], skin, 20)  # forearm
    hx, hy = j["head"]
    dr.ellipse([(hx - 28) * SS, (hy - 32) * SS, (hx + 28) * SS, (hy + 32) * SS], fill=skin)
    dr.pieslice([(hx - 30) * SS, (hy - 36) * SS, (hx + 30) * SS, (hy + 20) * SS], 180, 360, fill=(52, 44, 40))


def main():
    out, seconds, spm = sys.argv[1], float(sys.argv[2]), float(sys.argv[3])
    crew = len(sys.argv) > 4 and sys.argv[4] == "crew"
    n = int(seconds * FPS)
    dump = os.environ.get("ROWER_DUMP")
    ff = None if dump else subprocess.Popen(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
         "-c:v", "libx264", "-profile:v", "main", "-pix_fmt", "yuv420p", "-g", "15", "-movflags", "+faststart", out],
        stdin=subprocess.PIPE)
    for i in range(n):
        t = i / FPS
        x0, x1 = (60, 1250) if crew else (250, 1190)
        img, dr = background(t, x0, x1)
        if crew:
            rower(dr, joints(phase(t, spm, CREW_LAG), CREW_DX), (36, 112, 176), (28, 34, 52))
        rower(dr, joints(phase(t, spm)), (232, 120, 32), (28, 34, 52))
        frame = img.resize((W, H), Image.LANCZOS)
        if dump:
            if i in (0, 12, 24, 36, 48, 60):
                frame.save(os.path.join(dump, f"frame{i:03d}.png"))
            continue
        ff.stdin.write(frame.tobytes())
    if ff:
        ff.stdin.close()
        if ff.wait() != 0:
            sys.exit("ffmpeg failed")


if __name__ == "__main__":
    main()
