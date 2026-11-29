"""Eenvoudige ByteTrack-achtige tracker: constante snelheid (alfa-beta), IoU-koppeling in twee rondes
(hoge en lage detectiescores), Hongaarse toewijzing. Werkt op xyxy-kaders in pixels."""
from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np
from scipy.optimize import linear_sum_assignment

from .detect import iou_matrix


@dataclass
class Track:
    tid: int
    cx: float
    cy: float
    w: float
    h: float
    vx: float = 0.0
    vy: float = 0.0
    score: float = 0.0
    hits: int = 1
    misses: int = 0  # opeenvolgende detectierondes zonder koppeling
    detected: bool = True  # in dit frame door een detectie bevestigd
    age: int = 0
    first_frame: int = 0
    history: list = field(default_factory=list)

    @property
    def box(self) -> np.ndarray:
        return np.array([self.cx - self.w / 2, self.cy - self.h / 2, self.cx + self.w / 2, self.cy + self.h / 2])

    def predict(self, dt_frames: float = 1.0) -> None:
        self.cx += self.vx * dt_frames
        self.cy += self.vy * dt_frames

    def update(self, box: np.ndarray, score: float, dt_frames: float) -> None:
        # dt_frames = frames sinds de vorige update; we hebben al voorspeld, dus de residu is t.o.v. de voorspelling
        zcx, zcy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
        a, b = 0.7, 0.3
        rx, ry = zcx - self.cx, zcy - self.cy
        self.cx += a * rx
        self.cy += a * ry
        self.vx += b * rx / max(dt_frames, 1.0)
        self.vy += b * ry / max(dt_frames, 1.0)
        self.w += 0.6 * ((box[2] - box[0]) - self.w)
        self.h += 0.6 * ((box[3] - box[1]) - self.h)
        self.score = score
        self.hits += 1
        self.misses = 0
        self.detected = True


class ByteTracker:
    def __init__(self, high_thr: float = 0.4, low_thr: float = 0.1, iou_thr: float = 0.15, iou_thr_low: float = 0.25,
                 max_misses: int = 12):
        self.high_thr, self.low_thr = high_thr, low_thr
        self.iou_thr, self.iou_thr_low = iou_thr, iou_thr_low
        self.max_misses = max_misses
        self.tracks: list[Track] = []
        self._next = 1
        self._last_det_frame = 0

    def coast(self) -> None:
        """Frame zonder detectie: alleen voorspellen."""
        for t in self.tracks:
            t.predict(1.0)
            t.detected = False

    def step(self, dets: np.ndarray, frame_idx: int) -> None:
        """Detectieronde. dets: (N,5) xyxy+score. Werkt de tracks bij (na voorspelling)."""
        dt = max(1, frame_idx - self._last_det_frame)
        self._last_det_frame = frame_idx
        for t in self.tracks:
            t.predict(1.0)  # dit frame (de tussenliggende frames zijn al via coast() voorspeld)
            t.detected = False
        high = dets[dets[:, 4] >= self.high_thr] if len(dets) else dets
        low = dets[(dets[:, 4] >= self.low_thr) & (dets[:, 4] < self.high_thr)] if len(dets) else dets
        unmatched_tracks = list(range(len(self.tracks)))
        unmatched_high = list(range(len(high)))

        def associate(tr_idx: list[int], det_arr: np.ndarray, det_idx: list[int], thr: float):
            if not tr_idx or not det_idx:
                return [], tr_idx, det_idx
            tb = np.stack([self.tracks[i].box for i in tr_idx])
            iou = iou_matrix(tb, det_arr[det_idx, :4])
            r, c = linear_sum_assignment(1 - iou)
            pairs = [(tr_idx[i], det_idx[j]) for i, j in zip(r, c) if iou[i, j] >= thr]
            mt = {p[0] for p in pairs}; md = {p[1] for p in pairs}
            return pairs, [i for i in tr_idx if i not in mt], [j for j in det_idx if j not in md]

        pairs, unmatched_tracks, unmatched_high = associate(unmatched_tracks, high, unmatched_high, self.iou_thr)
        for ti, di in pairs:
            self.tracks[ti].update(high[di, :4], float(high[di, 4]), dt)
        pairs2, unmatched_tracks, _ = associate(unmatched_tracks, low, list(range(len(low))), self.iou_thr_low)
        for ti, di in pairs2:
            self.tracks[ti].update(low[di, :4], float(low[di, 4]), dt)
        for ti in unmatched_tracks:
            self.tracks[ti].misses += 1
        for di in unmatched_high:
            b, s = high[di, :4], float(high[di, 4])
            t = Track(self._next, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, b[2] - b[0], b[3] - b[1], score=s, first_frame=frame_idx)
            self._next += 1
            self.tracks.append(t)
        self.tracks = [t for t in self.tracks if t.misses <= self.max_misses]
        self._dedupe()

    def _dedupe(self) -> None:
        """Twee tracks op dezelfde persoon (bijv. kader met en zonder riem): houd de oudste/sterkste."""
        order = sorted(self.tracks, key=lambda t: (-t.hits, t.tid))
        kept: list[Track] = []
        for t in order:
            b = t.box
            dup = False
            for k in kept:
                kb = k.box
                ix = max(0.0, min(b[2], kb[2]) - max(b[0], kb[0])); iy = max(0.0, min(b[3], kb[3]) - max(b[1], kb[1]))
                inter = ix * iy
                aa, ab = t.w * t.h, k.w * k.h
                if inter / (aa + ab - inter + 1e-9) > 0.5 or inter / (min(aa, ab) + 1e-9) > 0.75:
                    dup = True
                    break
            if not dup:
                kept.append(t)
        self.tracks = sorted(kept, key=lambda t: t.tid)

    def active(self, min_hits: int = 3) -> list[Track]:
        return [t for t in self.tracks if t.hits >= min_hits]
