"""Persoonsdetectie met RTMDet-m (640x640) via rtmlib, met optionele tegels (SAHI-achtig) voor kleine boten."""
from __future__ import annotations

import numpy as np
from rtmlib import RTMDet


def iou_matrix(a: np.ndarray, b: np.ndarray) -> np.ndarray:
    """a (N,4), b (M,4) xyxy -> (N,M)."""
    if len(a) == 0 or len(b) == 0:
        return np.zeros((len(a), len(b)))
    x1 = np.maximum(a[:, None, 0], b[None, :, 0]); y1 = np.maximum(a[:, None, 1], b[None, :, 1])
    x2 = np.minimum(a[:, None, 2], b[None, :, 2]); y2 = np.minimum(a[:, None, 3], b[None, :, 3])
    inter = np.clip(x2 - x1, 0, None) * np.clip(y2 - y1, 0, None)
    aa = (a[:, 2] - a[:, 0]) * (a[:, 3] - a[:, 1]); ab = (b[:, 2] - b[:, 0]) * (b[:, 3] - b[:, 1])
    return inter / (aa[:, None] + ab[None, :] - inter + 1e-9)


def nms_merge(dets: np.ndarray, iou_thr: float = 0.5, ios_thr: float = 0.8) -> np.ndarray:
    """Greedy NMS op (N,5) [x1,y1,x2,y2,score]; onderdrukt ook kaders die grotendeels binnen een sterker kader liggen."""
    if len(dets) == 0:
        return dets
    order = np.argsort(-dets[:, 4])
    keep: list[int] = []
    for i in order:
        ok = True
        for j in keep:
            a, b = dets[i, :4], dets[j, :4]
            ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
            inter = ix * iy
            aa = (a[2] - a[0]) * (a[3] - a[1]); ab = (b[2] - b[0]) * (b[3] - b[1])
            if inter / (aa + ab - inter + 1e-9) > iou_thr or inter / (min(aa, ab) + 1e-9) > ios_thr:
                ok = False
                break
        if ok:
            keep.append(int(i))
    return dets[keep]


class Detector:
    def __init__(self, onnx_path: str, score_thr: float = 0.1, tiles: tuple[int, int] = (1, 1), overlap: float = 0.2,
                 also_full: bool = True):
        self.net = RTMDet(onnx_path, model_input_size=(640, 640), backend='onnxruntime', device='cpu',
                          nms_thr=0.45, score_thr=score_thr)
        self.score_thr = score_thr
        self.tiles = tiles
        self.overlap = overlap
        self.also_full = also_full or tiles == (1, 1)

    def _run(self, img: np.ndarray) -> np.ndarray:
        padded, ratio = self.net.preprocess(img)
        out = self.net.inference(padded)
        dets = out[0][0].astype(np.float32).copy()  # (N,5) in invoerpixels van 640x640
        dets[:, :4] /= ratio
        h, w = img.shape[:2]
        dets[:, [0, 2]] = dets[:, [0, 2]].clip(0, w)
        dets[:, [1, 3]] = dets[:, [1, 3]].clip(0, h)
        return dets[dets[:, 4] >= self.score_thr]

    def tile_rects(self, w: int, h: int) -> list[tuple[int, int, int, int]]:
        cols, rows = self.tiles
        rects = []
        tw = w / cols * (1 + self.overlap * (cols > 1)); th = h / rows * (1 + self.overlap * (rows > 1))
        for r in range(rows):
            for c in range(cols):
                x0 = 0 if cols == 1 else (w - tw) * c / (cols - 1)
                y0 = 0 if rows == 1 else (h - th) * r / (rows - 1)
                rects.append((int(round(x0)), int(round(y0)), int(round(min(w, x0 + tw))), int(round(min(h, y0 + th)))))
        return rects

    def __call__(self, img: np.ndarray) -> np.ndarray:
        h, w = img.shape[:2]
        parts = []
        if self.also_full:
            parts.append(self._run(img))
        if self.tiles != (1, 1):
            for x0, y0, x1, y1 in self.tile_rects(w, h):
                d = self._run(img[y0:y1, x0:x1])
                d[:, [0, 2]] += x0
                d[:, [1, 3]] += y0
                parts.append(d)
        dets = np.concatenate(parts, 0) if parts else np.zeros((0, 5), np.float32)
        return nms_merge(dets) if len(parts) > 1 else dets
