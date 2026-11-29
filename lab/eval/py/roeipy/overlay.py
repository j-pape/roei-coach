"""Overlay-PNG's: links het volledige frame met alle tracks (kader + id), rechts een vergrote uitsnede van de roeier."""
from __future__ import annotations

import cv2
import numpy as np

COCO_EDGES = [(0, 1), (0, 2), (1, 3), (2, 4), (5, 6), (5, 7), (7, 9), (6, 8), (8, 10), (5, 11), (6, 12), (11, 12),
              (11, 13), (13, 15), (12, 14), (14, 16)]
HALPE_EDGES = COCO_EDGES + [(15, 24), (15, 20), (15, 22), (24, 20), (16, 25), (16, 21), (16, 23), (25, 21)]
PALETTE = [(255, 160, 0), (0, 200, 255), (80, 220, 80), (255, 80, 200), (200, 120, 255), (0, 128, 255), (255, 255, 0),
           (150, 255, 255), (60, 60, 255), (255, 120, 120)]
# links = oranje/blauw zoals gebruikelijk: linker lichaamshelft warm, rechter koel
LEFT = {1, 3, 5, 7, 9, 11, 13, 15, 20, 22, 24}


def _color(tid: int) -> tuple[int, int, int]:
    return PALETTE[tid % len(PALETTE)]


def draw_persons(img: np.ndarray, persons: list[dict], scale: float, offset: tuple[float, float], edges, thr: float = 0.3,
                 labels: bool = True, th: int = 1) -> None:
    ox, oy = offset
    for p in persons:
        col = _color(p['tid']) if not p.get('rejected') else (150, 150, 150)
        x1, y1, x2, y2 = [(v - o) * scale for v, o in zip(p['box'], (ox, oy, ox, oy))]
        cv2.rectangle(img, (int(x1), int(y1)), (int(x2), int(y2)), col, th)
        if labels:
            txt = f"#{p['tid']}" + (f" {p['rejected']}" if p.get('rejected') else '') + ('' if p.get('detected', True) else '~')
            cv2.putText(img, txt, (int(x1), max(10, int(y1) - 3)), cv2.FONT_HERSHEY_SIMPLEX, 0.45, col, 1, cv2.LINE_AA)
        if p.get('kpts') is None or p.get('rejected'):
            continue
        k, s = np.asarray(p['kpts']), np.asarray(p['scores'])
        for a, b in edges:
            if a < len(k) and b < len(k) and s[a] >= thr and s[b] >= thr:
                pa = ((k[a][0] - ox) * scale, (k[a][1] - oy) * scale); pb = ((k[b][0] - ox) * scale, (k[b][1] - oy) * scale)
                cv2.line(img, (int(pa[0]), int(pa[1])), (int(pb[0]), int(pb[1])), col, th, cv2.LINE_AA)
        for j in range(len(k)):
            c = (60, 60, 255) if j in LEFT else (255, 200, 60)
            if s[j] < thr:
                c = (128, 128, 128)
            cv2.circle(img, (int((k[j][0] - ox) * scale), int((k[j][1] - oy) * scale)), 1 if th == 1 else 3, c, -1, cv2.LINE_AA)


def render(frame: np.ndarray, persons: list[dict], focus_tid: int | None, edges, title: str) -> np.ndarray:
    h, w = frame.shape[:2]
    s_full = min(1.0, 900 / w)
    left = cv2.resize(frame, (int(w * s_full), int(h * s_full)), interpolation=cv2.INTER_AREA)
    draw_persons(left, persons, s_full, (0, 0), edges)
    # uitsnede rond de roeier
    foc = next((p for p in persons if p['tid'] == focus_tid), None) or (persons[0] if persons else None)
    if foc is not None:
        x1, y1, x2, y2 = foc['box']
        bw, bh = x2 - x1, y2 - y1
        side = max(bw, bh) * 1.8 + 12
        cx, cy = (x1 + x2) / 2, (y1 + y2) / 2
        rx1, ry1 = int(max(0, cx - side * 0.75)), int(max(0, cy - side / 2))
        rx2, ry2 = int(min(w, cx + side * 0.75)), int(min(h, cy + side / 2))
        crop = frame[ry1:ry2, rx1:rx2]
        sc = 480 / max(1, crop.shape[0])
        sc = min(sc, 900 / max(1, crop.shape[1]))
        right = cv2.resize(crop, (max(1, int(crop.shape[1] * sc)), max(1, int(crop.shape[0] * sc))), interpolation=cv2.INTER_CUBIC)
        draw_persons(right, persons, sc, (rx1, ry1), edges, labels=False, th=2)
    else:
        right = np.zeros((240, 320, 3), np.uint8)
    H = max(left.shape[0], right.shape[0]) + 22
    canvas = np.full((H, left.shape[1] + right.shape[1] + 6, 3), 32, np.uint8)
    canvas[22:22 + left.shape[0], :left.shape[1]] = left
    canvas[22:22 + right.shape[0], left.shape[1] + 6:] = right
    cv2.putText(canvas, title, (4, 15), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1, cv2.LINE_AA)
    return canvas
