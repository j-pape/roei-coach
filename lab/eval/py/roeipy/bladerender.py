"""Overlay-video met drie panelen (volledig beeld, roeier-inset, blad-inset) en evaluatieplaten voor de blad-prototype."""
from __future__ import annotations

import json
import subprocess
from pathlib import Path

import cv2
import numpy as np

from . import video
from .blade import Landmarks, OneEuro, Track, fill, median_smooth

OUT_W, OUT_H = 1280, 720       # het volledige beeld vult het kader; de twee insets liggen er vast bovenop (picture-in-picture)
FULL_W = OUT_W
INS_W = 448
INS_H = int(round(INS_W * 270 / 640))
MARGIN = 8
GREEN, RED, YELLOW, WHITE = (80, 220, 80), (70, 70, 255), (0, 220, 255), (255, 255, 255)


def crop_fixed(img: np.ndarray, cx: float, cy: float, w: float, h: float, out_w: int, out_h: int) -> np.ndarray:
    """Uitsnede met vaste afmeting rond (cx,cy), buiten het beeld opgevuld met grijs (zo blijft de zoom constant)."""
    M = np.array([[out_w / w, 0, out_w / 2 - cx * out_w / w], [0, out_h / h, out_h / 2 - cy * out_h / h]], np.float32)
    return cv2.warpAffine(img, M, (out_w, out_h), flags=cv2.INTER_CUBIC, borderMode=cv2.BORDER_CONSTANT, borderValue=(60, 60, 60))


def load_events(path: str | None, t1: float) -> list[tuple[str, float]]:
    if not path or not Path(path).exists():
        return []
    d = json.loads(Path(path).read_text())
    return [(e['type'], float(e['timeSec'])) for e in d['events'] if e['timeSec'] <= t1]


def sample_sets(t0: float, t1: float, events, fps: float, n_uniform: int = 30, n_marks: int = 5):
    uni = sorted({int(round(t * fps)) for t in np.linspace(t0 + 0.3, t1 - 0.3, n_uniform)})
    marks = []
    for typ in ('catch', 'finish'):
        ev = [t for ty, t in events if ty == typ and t0 + 0.4 < t < t1 - 0.4][:n_marks]
        for t in ev:
            for dt in (-0.2, 0.0, 0.2):
                marks.append((typ, t, dt, int(round((t + dt) * fps))))
    return uni, marks


def render(video_path: str, lm: Landmarks, tr: Track, events, out_mp4: Path, t0: float, t1: float, sheet_dir: Path, clip: str,
           blade_w_T: float = 6.0, rower_w_T: float = 8.5) -> dict:
    fps = lm.fps
    S, H = fill(lm.xy('sho')), fill(lm.xy('hip'))
    torso_c = (S + H) / 2
    Tmed = float(np.nanmedian(tr.torso))
    bw, bh = blade_w_T * Tmed, blade_w_T * Tmed * INS_H / INS_W
    rw, rh = rower_w_T * Tmed, rower_w_T * Tmed * INS_H / INS_W
    f_rower = OneEuro(min_cutoff=0.8, beta=5 / 1920)
    uni, marks = sample_sets(t0, t1, events, fps)
    want = set(uni) | {m[3] for m in marks}
    cells: dict[int, tuple[np.ndarray, np.ndarray]] = {}
    tmp = out_mp4.with_suffix('.tmp.mp4')
    vw = cv2.VideoWriter(str(tmp), cv2.VideoWriter_fourcc(*'mp4v'), fps, (OUT_W, OUT_H))
    info = video.probe(video_path)
    ev_t = [t for _, t in events]
    for i, mt, img in video.grid_frames(video_path, fps, min(t1, info.duration)):
        if mt < t0 - 1 / fps or i >= len(tr.t):
            continue
        t = lm.t[i]
        cr = f_rower(torso_c[i], t)
        c = tr.centre[i]
        rower = crop_fixed(img, cr[0], cr[1], rw, rh, INS_W, INS_H)
        blade = crop_fixed(img, c[0], c[1], bw, bh, INS_W, INS_H)
        if i in want:
            prior_c = tr.prior[i]
            cells[i] = (blade.copy(), crop_fixed(img, prior_c[0], prior_c[1], bw, bh, INS_W, INS_H))
        full = cv2.resize(img, (OUT_W, OUT_H), interpolation=cv2.INTER_AREA)
        s = OUT_W / img.shape[1]
        # kaders van de twee insets in het volledige beeld
        col = {'vision': GREEN, 'held': YELLOW, 'prior': RED}[tr.src[i]]

        def thin_box(im, p1, p2, colr):  # dunne omlijning met donkere rand (coach: discreet)
            cv2.rectangle(im, p1, p2, (20, 20, 20), 3)
            cv2.rectangle(im, p1, p2, colr, 1)
        thin_box(full, (int((cr[0] - rw / 2) * s), int((cr[1] - rh / 2) * s)), (int((cr[0] + rw / 2) * s), int((cr[1] + rh / 2) * s)), (255, 200, 60))
        thin_box(full, (int((c[0] - bw / 2) * s), int((c[1] - bh / 2) * s)), (int((c[0] + bw / 2) * s), int((c[1] + bh / 2) * s)), col)
        # flits bij de handmatige catch/finish van de coach
        flash = None
        for typ, te in events:
            if abs(t - te) <= 0.12:
                flash = (typ, te)
        for panel, nm in ((rower, 'roeier'), (blade, 'blad')):
            cv2.putText(panel, nm, (8, 20), cv2.FONT_HERSHEY_SIMPLEX, 0.6, WHITE, 2, cv2.LINE_AA)
        cv2.putText(blade, {'vision': 'zicht', 'held': 'vast', 'prior': 'voorspelling'}[tr.src[i]], (INS_W - 120, 20), cv2.FONT_HERSHEY_SIMPLEX, 0.55, col, 2, cv2.LINE_AA)
        if flash:
            fc = GREEN if flash[0] == 'catch' else RED
            for panel in (rower, blade):
                cv2.rectangle(panel, (0, 0), (INS_W - 1, INS_H - 1), fc, 3)
            cv2.putText(full, ('INPIK / CATCH' if flash[0] == 'catch' else 'UITPIK / FINISH'), (16, 78), cv2.FONT_HERSHEY_DUPLEX, 1.1, (20, 20, 20), 4, cv2.LINE_AA)
            cv2.putText(full, ('INPIK / CATCH' if flash[0] == 'catch' else 'UITPIK / FINISH'), (16, 78), cv2.FONT_HERSHEY_DUPLEX, 1.1, fc, 2, cv2.LINE_AA)
            cv2.putText(full, f'coach: {flash[1]:.2f}s', (16, 104), cv2.FONT_HERSHEY_SIMPLEX, 0.6, fc, 2, cv2.LINE_AA)
        # HUD linksboven
        cv2.putText(full, f'{clip}  t={t:5.2f}s', (16, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.7, (20, 20, 20), 4, cv2.LINE_AA)
        cv2.putText(full, f'{clip}  t={t:5.2f}s', (16, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.7, WHITE, 1, cv2.LINE_AA)
        # tijdlijn met de coach-marks
        if events:
            x_of = lambda tt: int(16 + (tt - t0) / (t1 - t0) * 360)
            cv2.line(full, (16, 50), (376, 50), (220, 220, 220), 1)
            for typ, te in events:
                if t0 <= te <= t1:
                    cv2.line(full, (x_of(te), 44), (x_of(te), 56), GREEN if typ == 'catch' else RED, 1)
            cv2.circle(full, (x_of(t), 50), 3, WHITE, -1)
        # vaste inzetten: roeier linksonder, blad rechtsonder (springen nooit van kant)
        y0 = OUT_H - INS_H - MARGIN
        full[y0:y0 + INS_H, MARGIN:MARGIN + INS_W] = rower
        full[y0:y0 + INS_H, OUT_W - MARGIN - INS_W:OUT_W - MARGIN] = blade
        for x in (MARGIN, OUT_W - MARGIN - INS_W):
            cv2.rectangle(full, (x, y0), (x + INS_W - 1, y0 + INS_H - 1), (230, 230, 230), 1)
        vw.write(full)
    vw.release()
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(tmp), '-c:v', 'libx264', '-crf', '24', '-preset', 'fast', '-pix_fmt', 'yuv420p', str(out_mp4)], check=True)
    tmp.unlink()
    # evaluatieplaten: 5 kolommen
    sheet_dir.mkdir(parents=True, exist_ok=True)

    def sheet(items, which: int, name: str):
        if not items:
            return
        cw, ch = 320, 135
        cols = 5
        rows = (len(items) + cols - 1) // cols
        im = np.full((rows * ch, cols * cw, 3), 30, np.uint8)
        for k, (label, i) in enumerate(items):
            if i not in cells:
                continue
            cell = cv2.resize(cells[i][which], (cw, ch), interpolation=cv2.INTER_AREA)
            cv2.putText(cell, f'{k + 1}: {label}', (4, 14), cv2.FONT_HERSHEY_SIMPLEX, 0.45, (0, 255, 255), 1, cv2.LINE_AA)
            cv2.rectangle(cell, (0, 0), (cw - 1, ch - 1), (90, 90, 90), 1)
            r, c = divmod(k, cols)
            im[r * ch:(r + 1) * ch, c * cw:(c + 1) * cw] = cell
        cv2.imwrite(str(sheet_dir / name), im)

    uni_items = [(f't={lm.t[i]:.2f}', i) for i in uni]
    mark_items = [(f'{typ[:1].upper()}{dt:+.1f} {t:.1f}', i) for typ, t, dt, i in marks]
    sheet(uni_items, 0, f'{clip}-sheet-uniform-vision.png')
    sheet(uni_items, 1, f'{clip}-sheet-uniform-prior.png')
    sheet(mark_items, 0, f'{clip}-sheet-marks-vision.png')
    sheet(mark_items, 1, f'{clip}-sheet-marks-prior.png')
    return dict(uniform=[(lm.t[i], i) for i in uni], marks=[(typ, t, dt, i) for typ, t, dt, i in marks])
