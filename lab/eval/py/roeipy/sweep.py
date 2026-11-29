"""Groottereeks en WhatsApp-simulatie: verkleinde en opnieuw gecodeerde varianten in lab/eval/out/py/sweep/.

- Groottereeks: clip 31 (2x close) en coach-clip j2 (Jeroen 18.39.56, crew close), eerste 8 s, roeierhoogte ~60/50/40/30/20 px.
- WhatsApp-simulatie: n06 en n07 (originele 1080p) -> 848x478, H.264 op WhatsApp-achtige bitrate, eerste 8 s.
Bitrate: 0.1 bit per pixel per frame (848x480 @30 fps = 1.2 Mbit/s; de echte WhatsApp-bestanden hier zijn 1.0-1.8 Mbit/s)."""
from __future__ import annotations

import json
import subprocess

import numpy as np

from . import models, video
from .clips import OUT, all_clips
from .detect import Detector

TARGETS = [60, 50, 40, 30, 20]
BPP = 0.1


def measure_height(clip, det: Detector, seconds: float = 8.0, n: int = 10) -> float:
    """Mediaan van de kaderhoogte van de roeier (ROI-hint of grootste kader met hoge score) over n frames."""
    info = video.probe(clip.path)
    hs = []
    step = max(1, int(seconds * 30 / n))
    for i, _, img in video.grid_frames(clip.path, 30.0, min(info.duration, seconds)):
        if i % step:
            continue
        d = det(img)
        d = d[d[:, 4] >= 0.5]
        if clip.roi:
            r = clip.roi
            cx0, cy0 = (r['x'] + r['w'] / 2) * info.width, (r['y'] + r['h'] / 2) * info.height
            d = d[np.argsort(np.hypot((d[:, 0] + d[:, 2]) / 2 - cx0, (d[:, 1] + d[:, 3]) / 2 - cy0))] if len(d) else d
            if len(d):
                hs.append(float(d[0, 3] - d[0, 1]))
        elif len(d):
            hs.append(float((d[:, 3] - d[:, 1]).max()))
    return float(np.median(hs))


def encode(src: str, dst, w: int, h: int, seconds: float, fps: float = 30.0) -> None:
    br = int(max(120_000, BPP * w * h * fps))
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', src, '-t', str(seconds), '-vf', f'scale={w}:{h}:flags=bicubic',
                    '-r', str(int(fps)), '-c:v', 'libx264', '-preset', 'medium', '-b:v', str(br), '-maxrate', str(int(br * 1.5)),
                    '-bufsize', str(br * 2), '-pix_fmt', 'yuv420p', '-g', '60', '-an', '-movflags', '+faststart', str(dst)], check=True)


def make() -> list[dict]:
    d = OUT / 'sweep'
    d.mkdir(parents=True, exist_ok=True)
    clips = {c.id: c for c in all_clips(False)}
    det = Detector(str(models.fetch('rtmdet-m-640-person')), tiles=(1, 1))
    index = []
    for cid in ('31', 'j2'):
        c = clips[cid]
        info = video.probe(c.path)
        h0 = measure_height(c, det)
        print(f'{cid}: roeierhoogte {h0:.1f} px op {info.width}x{info.height}', flush=True)
        for label, target in [('orig', None)] + [(f'h{t}', t) for t in TARGETS]:
            s = 1.0 if target is None else target / h0
            w, h = max(32, round(info.width * s / 2) * 2), max(32, round(info.height * s / 2) * 2)
            f = f'{cid}-{label}.mp4'
            encode(c.path, d / f, w, h, 8.0)
            index.append(dict(id=f'{cid}-{label}', file=f, group='sweep', boat=c.boat, distance='sweep', roi=c.roi,
                              notes=f'groottereeks van {cid}', base=cid, target_px=target if target else round(h0), width=w, height=h,
                              base_height_px=h0, bitrate=int(max(120_000, BPP * w * h * 30))))
    for cid in ('n06', 'n07'):
        c = clips[cid]
        f = f'{cid}-wa.mp4'
        encode(c.path, d / f, 848, 478, 8.0)
        index.append(dict(id=f'{cid}-wa', file=f, group='wa', boat=c.boat, distance=c.distance, roi=None,
                          notes=f'WhatsApp-simulatie van {cid}', base=cid, width=848, height=478,
                          bitrate=int(BPP * 848 * 478 * 30)))
    (d / 'index.json').write_text(json.dumps(index, indent=1))
    return index


if __name__ == '__main__':
    make()
