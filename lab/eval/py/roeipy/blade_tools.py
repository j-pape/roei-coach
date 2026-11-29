"""Hulpfuncties voor de blad-prototype: frames op tijdstip, rasterafbeeldingen om handmatig labels af te lezen."""
from __future__ import annotations

import cv2
import numpy as np


def grab(path: str, t: float) -> np.ndarray:
    import av
    c = av.open(path)
    s = c.streams.video[0]
    c.seek(int(t / float(s.time_base)), stream=s, backward=True)
    best = None
    for fr in c.decode(s):
        tt = float(fr.pts) * float(s.time_base)
        if tt > t + 0.001 and best is not None:
            break
        best = fr.to_ndarray(format='bgr24')
        if tt >= t - 1e-3:
            break
    c.close()
    return best


def grid_crop(img: np.ndarray, cx: int, cy: int, w: int = 640, h: int = 360, step: int = 40, label: str = '') -> np.ndarray:
    x0, y0 = max(0, cx - w // 2), max(0, cy - h // 2)
    crop = img[y0:y0 + h, x0:x0 + w].copy()
    for x in range((x0 // step + 1) * step, x0 + w, step):
        cv2.line(crop, (x - x0, 0), (x - x0, h), (0, 255, 255), 1)
        cv2.putText(crop, str(x), (x - x0 + 2, 12), cv2.FONT_HERSHEY_SIMPLEX, 0.35, (0, 255, 255), 1)
    for y in range((y0 // step + 1) * step, y0 + h, step):
        cv2.line(crop, (0, y - y0), (w, y - y0), (0, 255, 255), 1)
        cv2.putText(crop, str(y), (2, y - y0 - 2), cv2.FONT_HERSHEY_SIMPLEX, 0.35, (0, 255, 255), 1)
    cv2.putText(crop, label, (w - 150, h - 8), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (255, 255, 255), 1)
    return crop
