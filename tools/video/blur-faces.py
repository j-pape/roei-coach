#!/usr/bin/env python3
"""Maakt een kopie van een testclip met onscherpe gezichten (alleen het hoofd, de rest blijft zichtbaar).

Hoofdposities komen uit de pose-landmarks van onze eigen pijplijn (golden-bestanden, per beeld, alle roeiers in beeld):
neus, ogen, oren en mond (landmarks 0-10) geven het midden en de grootte van het hoofd; romplengte (schouder-heup) is de ondergrens.
Midden en straal worden in de tijd gladgestreken (mediaan) en met een ruime marge vergroot.

Gebruik: blur-faces.py <in.mp4> <out.mp4> <golden-slag.json> [<golden-ploeg.json>] [--debug <map>]
"""
import sys, json, subprocess
import numpy as np, cv2

src, dst, g1 = sys.argv[1:4]
g2 = sys.argv[4] if len(sys.argv) > 4 and not sys.argv[4].startswith('--') else None
debug = sys.argv[sys.argv.index('--debug') + 1] if '--debug' in sys.argv else None

def person_series(frames, getter):
    """-> array [n, 4] (cx, cy, r, ok) in genormaliseerde x/y, r in pixels"""
    out = []
    for f in frames:
        p = getter(f)
        out.append(p)
    return out

d1 = json.load(open(g1))
W, H = d1['video']['width'], d1['video']['height']
series = []  # per persoon: dict i -> 33 x (x,y,v) genormaliseerd
s = {}
for f in d1['input']['frames']:
    if f['persons']:
        a = np.array(f['persons'][0], dtype=float).reshape(33, -1)[:, :3]
        s[f['i']] = a
series.append(s)
if g2:
    d2 = json.load(open(g2))
    s = {}
    for f in d2['bow']['frames']:
        if f['p']:
            s[f['i']] = np.array(f['p'], dtype=float).reshape(33, -1)[:, :3]
    series.append(s)

N = d1['video']['frameCount']
def head(a):
    pts = a[:11]
    ok = pts[:, 2] > 0.3
    if ok.sum() < 2:
        return None
    xy = pts[ok, :2] * [W, H]
    c = xy.mean(0)
    spread = np.linalg.norm(xy - c, axis=1).max() if len(xy) > 1 else 0
    sh = a[[11, 12], :2].mean(0) * [W, H]; hp = a[[23, 24], :2].mean(0) * [W, H]
    torso = np.linalg.norm(sh - hp)
    r = max(spread * 1.5, 0.42 * torso, 14) * 1.35 + 6
    return c[0], c[1], r

tracks = []  # per persoon [N,3] gladgestreken
for s in series:
    arr = np.full((N, 3), np.nan)
    for i, a in s.items():
        h = head(a)
        if h and i < N:
            arr[i] = h
    # vul gaten (lineair), glad met mediaan over 7 beelden, daarna max-houden van de straal over 9
    idx = np.arange(N)
    for k in range(3):
        m = ~np.isnan(arr[:, k])
        if m.sum() == 0:
            raise SystemExit('geen hoofdpunten voor een persoon')
        arr[:, k] = np.interp(idx, idx[m], arr[m, k])
    sm = arr.copy()
    for i in range(N):
        lo, hi = max(0, i - 3), min(N, i + 4)
        sm[i, :2] = np.median(arr[lo:hi, :2], axis=0)
        lo, hi = max(0, i - 6), min(N, i + 7)
        sm[i, 2] = arr[lo:hi, 2].max()
    tracks.append(sm)

cap = cv2.VideoCapture(src)
fps = cap.get(cv2.CAP_PROP_FPS)
ff = subprocess.Popen(['ffmpeg', '-y', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'bgr24', '-s', f'{W}x{H}', '-r', f'{fps}', '-i', '-',
                       '-c:v', 'libx264', '-crf', '14', '-preset', 'medium', '-pix_fmt', 'yuv420p', '-an', dst], stdin=subprocess.PIPE)
n = 0
while True:
    ok, frame = cap.read()
    if not ok:
        break
    t = n / fps
    i = min(N - 1, int(round(t * 30)))
    mask = np.zeros((H, W), np.uint8)
    for tr in tracks:
        cx, cy, r = tr[i]
        cv2.ellipse(mask, (int(cx), int(cy)), (int(r), int(r * 1.15)), 0, 0, 360, 255, -1)
    if mask.any():
        big = cv2.GaussianBlur(frame, (0, 0), 14)
        pix = cv2.resize(cv2.resize(frame, (W // 10, H // 10), interpolation=cv2.INTER_AREA), (W, H), interpolation=cv2.INTER_NEAREST)
        soft = cv2.GaussianBlur(mask, (0, 0), 3).astype(np.float32)[..., None] / 255
        blurred = cv2.addWeighted(big, 0.5, pix, 0.5, 0)
        frame = (frame * (1 - soft) + blurred * soft).astype(np.uint8)
    if debug and n % 60 == 0:
        cv2.imwrite(f'{debug}/blur-{n:05d}.jpg', frame)
    ff.stdin.write(frame.tobytes())
    n += 1
ff.stdin.close(); ff.wait()
print(f'{n} beelden, {len(tracks)} personen onscherp gemaakt -> {dst}')
