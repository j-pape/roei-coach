"""Fase 1e.5: bootverplaatsing uit meerdere onafhankelijke schatters met vertrouwen en fusie.

Schatters (elk: per frame translatie (tx, ty) + vertrouwen 0..1 + source-naam):
  hull    KLT op de lichte romp-strook (alleen romp, geen structuur)
  rigger  KLT op donkere neutrale structuur rond de roeier (dolhalsband, rigger-buizen, rails), zonder het onderlichaam
  pin     dol uit de riemlijnen (vaste draaipunt-snijding over een venster van +-W frames; onafhankelijk van het beeld van de romp)
Fusie: kandidaten met vertrouwen > 0.2; referentie = het sterkste; alleen kandidaten binnen `agree` px van de referentie doen mee
(gewogen gemiddelde); geen kandidaat -> vasthouden met de beweging van het heupgemiddelde (vertrouwen 0). Nieuwe KLT-punten krijgen hun
bootcoördinaat uit de gefuseerde verplaatsing (herverankering: alle schatters delen daardoor hetzelfde bootkader en driften niet uit elkaar).
Uitvoer past op Estimate {value, confidence, source}: per frame `estimators.<naam> = {tx, ty, conf}` en gefuseerd `tx, ty, conf, source`.
"""
from __future__ import annotations

import json
from pathlib import Path

import cv2
import numpy as np
from scipy.ndimage import uniform_filter1d

from . import video
from .blade import Landmarks, fill, median_smooth
from .hull import LK

NAMES = ['hull', 'rigger', 'pin', 'marker']
PRIOR = dict(hull=0.6, rigger=0.5, pin=0.4, marker=1.0)  # betrouwbaarheidsprior per schatter: een kleurblob is minder dubbelzinnig dan randen op een witte romp


def kind_mask(kind: str, gray, bgr, hip, T, body, margin=0.45):
    shape = gray.shape
    m = np.zeros(shape[:2], np.uint8)
    if kind == 'hull':
        x0, x1 = int(max(0, hip[0] - 6 * T)), int(min(shape[1], hip[0] + 6 * T))
        y0, y1 = int(max(0, hip[1] + 0.3 * T)), int(min(shape[0], hip[1] + 0.75 * T))
        if y1 > y0 and x1 > x0:
            g = gray[y0:y1, x0:x1]
            sat = cv2.cvtColor(bgr[y0:y1, x0:x1], cv2.COLOR_BGR2HSV)[..., 1]
            # romp = licht en neutraal (laag verzadigd); groen/bruin riet en kleurig water vallen af
            bright = ((g > np.percentile(g, 62)) & (sat < 60)).astype(np.uint8) * 255
            m[y0:y1, x0:x1] = cv2.dilate(bright, np.ones((5, 5), np.uint8))
    else:
        sy0, sy1 = int(max(0, hip[1] - 0.5 * T)), int(min(shape[0], hip[1] + 0.3 * T))
        sx0, sx1 = int(max(0, hip[0] - 2.8 * T)), int(min(shape[1], hip[0] + 2.8 * T))
        if sy1 > sy0 and sx1 > sx0:
            hsv = cv2.cvtColor(bgr[sy0:sy1, sx0:sx1], cv2.COLOR_BGR2HSV)
            dark = ((hsv[..., 1] < 70) & (hsv[..., 2] < 110)).astype(np.uint8) * 255
            m[sy0:sy1, sx0:sx1] = cv2.dilate(dark, np.ones((3, 3), np.uint8))
    if np.isfinite(body).all():
        bx0, by0 = body[:2] - margin * T
        bx1, by1 = body[2:] + margin * T
        m[int(max(0, by0)):int(max(0, by1)), int(max(0, bx0)):int(max(0, bx1))] = 0
    return m


class KLTSet:
    def __init__(self, kind: str, max_pts=200, quality=0.02, min_eig=0.01, gate=80.0):
        self.kind, self.max_pts, self.quality, self.min_eig, self.gate = kind, max_pts, quality, min_eig, gate
        self.img = np.zeros((0, 2), np.float32)
        self.b = np.zeros((0, 2), np.float32)
        self.bank = []   # opnieuw-verankering: beeldfragmenten (25x25) met hun bootcoördinaat, om na een gat dezelfde punten terug te vinden
        self.frame_i = 0

    def update_bank(self, gray, max_bank=150, every=8):
        self.frame_i += 1
        if self.frame_i % every or len(self.img) < 8:
            return
        h = 12
        for p, b in list(zip(self.img, self.b))[::3]:
            x, y = int(p[0]), int(p[1])
            if x - h < 0 or y - h < 0 or x + h + 1 > gray.shape[1] or y + h + 1 > gray.shape[0]:
                continue
            if any(abs(e['b'][0] - b[0]) < 10 and abs(e['b'][1] - b[1]) < 10 for e in self.bank[-60:]):
                continue
            patch = gray[y - h:y + h + 1, x - h:x + h + 1]
            if patch.std() < 8:
                continue
            self.bank.append(dict(patch=patch.copy(), b=b.copy()))
        if len(self.bank) > max_bank:
            self.bank = self.bank[-max_bank:]

    def reacquire(self, gray, t_pred, search=75, thr=0.8):
        """Zoek bankfragmenten terug rond hun voorspelde positie; consensus over de gevonden verplaatsingen."""
        found_img, found_b = [], []
        for e in self.bank[-120:]:
            c = e['b'] + t_pred
            x0, y0 = int(c[0] - search - 12), int(c[1] - search - 12)
            x1, y1 = int(c[0] + search + 13), int(c[1] + search + 13)
            if x0 < 0 or y0 < 0 or x1 > gray.shape[1] or y1 > gray.shape[0]:
                continue
            res = cv2.matchTemplate(gray[y0:y1, x0:x1], e['patch'], cv2.TM_CCOEFF_NORMED)
            _, mx, _, loc = cv2.minMaxLoc(res)
            if mx >= thr:
                found_img.append([x0 + loc[0] + 12, y0 + loc[1] + 12]); found_b.append(e['b'])
        if len(found_img) < 4:
            return None
        found_img, found_b = np.array(found_img, np.float32), np.array(found_b, np.float32)
        d = found_img - found_b
        tm = np.median(d, axis=0)
        inl = np.hypot(*(d - tm).T) < 2.5
        if inl.sum() < 4:
            return None
        tm = np.median(d[inl], axis=0)
        self.img, self.b = found_img[inl], found_b[inl]
        return tm, float(min(1.0, inl.sum() / 15.0) * 0.6), int(inl.sum())

    def step(self, prev, gray, t_ref, t_pred=None):
        """LK + consensus; geeft (t, conf, ninl) of None."""
        r = self._step(prev, gray, t_ref)
        if r is None and t_pred is not None and self.bank:
            r = self.reacquire(gray, t_pred)
        if r is not None:
            self.update_bank(gray)
        return r

    def _step(self, prev, gray, t_ref):
        if prev is None or len(self.img) < 5:
            self.img = np.zeros((0, 2), np.float32); self.b = np.zeros((0, 2), np.float32)
            return None
        nxt, st, _ = cv2.calcOpticalFlowPyrLK(prev, gray, self.img.reshape(-1, 1, 2), None, **LK, minEigThreshold=self.min_eig)
        back, st2, _ = cv2.calcOpticalFlowPyrLK(gray, prev, nxt, None, **LK, minEigThreshold=self.min_eig)
        nxt, back = nxt.reshape(-1, 2), back.reshape(-1, 2)
        keep = (st.ravel() == 1) & (st2.ravel() == 1) & (np.hypot(*(back - self.img).T) < 1.5) & (nxt[:, 0] > 0) & (nxt[:, 1] > 0) & (nxt[:, 0] < gray.shape[1]) & (nxt[:, 1] < gray.shape[0])
        self.img, self.b = nxt[keep], self.b[keep]
        if len(self.img) < 4:
            return None
        d = self.img - self.b
        cand = np.hypot(*(d - t_ref).T) < self.gate
        if cand.sum() < 4:
            self.img = np.zeros((0, 2), np.float32); self.b = np.zeros((0, 2), np.float32)
            return None
        tm = np.median(d[cand], axis=0)
        inl = np.zeros(len(d), bool)
        for _ in range(3):
            inl = (np.hypot(*(d - tm).T) < 2.5) & cand
            if inl.sum() < 4:
                break
            tm = np.median(d[inl], axis=0)
        if inl.sum() < 4:
            self.img = np.zeros((0, 2), np.float32); self.b = np.zeros((0, 2), np.float32)
            return None
        self.img, self.b = self.img[inl], self.b[inl]
        mad = float(np.median(np.hypot(*(d[inl] - tm).T)))
        conf = float(min(1.0, inl.sum() / 15.0) * np.exp(-mad / 2.0))
        return tm, conf, int(inl.sum())

    def seed(self, gray, bgr, hip, T, body, t_fused):
        if len(self.img) >= 0.7 * self.max_pts:
            return
        m = kind_mask(self.kind, gray, bgr, hip, T, body)
        for p in self.img:
            cv2.circle(m, (int(p[0]), int(p[1])), 8, 0, -1)
        new = cv2.goodFeaturesToTrack(gray, maxCorners=self.max_pts - len(self.img), qualityLevel=self.quality, minDistance=6, blockSize=7, mask=m)
        if new is not None:
            new = new.reshape(-1, 2).astype(np.float32)
            self.b = np.concatenate([self.b, (new - t_fused).astype(np.float32)])
            self.img = np.concatenate([self.img, new])


class MarkerTrack:
    """Gekleurde markering op de romp (boegstreep, bal, letters): grootste verzadigde kleurblob in de rompstrook; de blob wordt gevolgd via zijn
    bootcoördinaat (gate rond de voorspelling) en de kleur (tint) van de eerste waarneming."""

    def __init__(self, gate=60.0):
        self.gate, self.b, self.hue, self.lost = gate, None, None, 0

    def step(self, bgr, hip, T, body, t_pred, t_fused_ok):
        y0, y1 = int(max(0, hip[1] + 0.2 * T)), int(min(bgr.shape[0], hip[1] + 0.75 * T))
        x0, x1 = int(max(0, hip[0] - 9 * T)), int(min(bgr.shape[1], hip[0] + 9 * T))
        if y1 <= y0 or x1 <= x0:
            return None
        hsv = cv2.cvtColor(bgr[y0:y1, x0:x1], cv2.COLOR_BGR2HSV)
        m = (hsv[..., 1] > (130 if self.hue is None else 95)) & (hsv[..., 2] > (140 if self.hue is None else 110))
        if self.hue is not None:
            dh = np.abs(hsv[..., 0].astype(int) - self.hue)
            m &= np.minimum(dh, 180 - dh) <= 14
        else:
            m &= ~((hsv[..., 0] >= 35) & (hsv[..., 0] <= 85))   # geen groen (riet)
        if np.isfinite(body).all():
            bx0, by0 = body[:2] - 0.3 * T
            bx1, by1 = body[2:] + 0.3 * T
            m[max(0, int(by0) - y0):max(0, int(by1) - y0), max(0, int(bx0) - x0):max(0, int(bx1) - x0)] = False
        n, lab, stats, cen = cv2.connectedComponentsWithStats(m.astype(np.uint8), connectivity=8)
        best = None
        for k in range(1, n):
            area = stats[k, cv2.CC_STAT_AREA]
            if area < 15:
                continue
            c = cen[k] + np.array([x0, y0])
            if self.b is not None:
                dist = float(np.hypot(*(c - (self.b + t_pred))))
                if dist > min(130.0, self.gate + 1.5 * self.lost):   # na verlies wordt het zoekgebied groter (de voorspelling loopt uit)
                    continue
                score = area / (1 + dist / 20)
            else:
                score = area
            if best is None or score > best[0]:
                best = (score, c, area, k)
        if best is None:
            self.lost += 1
            return None
        self.lost = 0
        _, c, area, k = best
        if self.b is None:
            if not t_fused_ok:
                return None
            self.b = c - t_pred
            self.hue = int(np.median(hsv[..., 0][lab == k]))
        t = c - self.b
        return t, float(min(1.0, area / 60.0)), int(area)


def pin_estimates(hand, tip, ok, score, win=6, min_score=20.0):
    """Dol per frame uit de riemlijnen (hand -> schachteinde) in een venster; vertrouwen uit de hoekdiversiteit en de restfout."""
    n = len(hand)
    pin = np.full((n, 2), np.nan); conf = np.zeros(n)
    d = tip - hand
    L = np.hypot(d[:, 0], d[:, 1])
    good = ok & (score >= min_score) & (L > 20)
    u = np.where(good[:, None], d / np.maximum(L, 1e-9)[:, None], np.nan)
    nrm = np.stack([-u[:, 1], u[:, 0]], 1)
    for i in range(n):
        idx = np.flatnonzero(good[max(0, i - win):i + win + 1]) + max(0, i - win)
        if len(idx) < 5:
            continue
        N = nrm[idx]
        M = N.T @ N
        ev = np.linalg.eigvalsh(M)
        if ev[0] < 1.0:      # lijnen bijna evenwijdig: dol niet bepaald
            continue
        b = (N * (N * hand[idx]).sum(1)[:, None]).sum(0)
        p = np.linalg.solve(M, b)
        r = np.abs((N * (p - hand[idx])).sum(1))
        pin[i] = p
        conf[i] = float(min(1.0, ev[0] / (len(idx) * 0.12)) * np.exp(-np.median(r) / 6.0))
    return pin, conf


def track_boat(video_path: str, lm: Landmarks, v1: dict | None, t0: float, t1: float, agree: float = 12.0, log=print, use=('hull', 'rigger', 'pin', 'marker')) -> dict:
    n = len(lm.t)
    Hp, Sp = fill(lm.xy('hip')), fill(lm.xy('sho'))
    T = median_smooth(np.linalg.norm(Sp - Hp, axis=1)[:, None], 15)[:, 0]
    lower = np.stack([fill(lm.xy(k)) for k in ('sho', 'hip', 'knee', 'ank', 'foot', 'heel', 'wri', 'elb')], 1)  # hele lichaam (armen en romp horen niet bij de boot)
    body = np.concatenate([lower.min(1), lower.max(1)], 1)
    win = int(round(2.4 * lm.fps))
    ref = np.stack([uniform_filter1d(Hp[:, 0], win, mode='nearest'), uniform_filter1d(Hp[:, 1], win, mode='nearest')], 1)
    sets = {k: (KLTSet(k, quality=0.004, min_eig=1e-4) if k == 'hull' else KLTSet(k, quality=0.02, min_eig=0.01)) for k in ('hull', 'rigger') if k in use}
    marker = MarkerTrack() if 'marker' in use else None
    pin_img, pin_conf = (pin_estimates(v1['hand'], v1['tip'], v1['ok'], v1['score']) if (v1 is not None and 'pin' in use) else (np.full((n, 2), np.nan), np.zeros(n)))
    est = {k: dict(tx=np.full(n, np.nan), ty=np.full(n, np.nan), conf=np.zeros(n), n=np.zeros(n, int)) for k in NAMES}
    fused = dict(tx=np.zeros(n), ty=np.zeros(n), conf=np.zeros(n), source=['']*n, ok=np.zeros(n, bool))
    pin_b_samples = []
    since_ok = 0
    disagree = {k: 0 for k in sets}
    prev = None
    first = None
    t_prev = np.zeros(2)
    ref0 = None
    info = video.probe(video_path)
    for i, mt, img in video.grid_frames(video_path, lm.fps, min(t1, info.duration)):
        if i >= n or mt < t0 - 1 / lm.fps:
            continue
        gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
        if first is None:
            first, ref0 = i, ref[i].copy()
        t_ref = ref[i] - ref0
        cands = []
        if i == first:
            fused['ok'][i] = True; fused['conf'][i] = 1.0; fused['source'][i] = 'ref'
        else:
            for k, S in sets.items():
                r = S.step(prev, gray, t_ref, t_pred=t_prev)
                if r is not None:
                    tm, c, ninl = r
                    est[k]['tx'][i], est[k]['ty'][i], est[k]['conf'][i], est[k]['n'][i] = tm[0], tm[1], c, ninl
                    cands.append((k, tm, c))
            if 'pin' in use and np.isfinite(pin_img[i]).all() and pin_b_samples:
                pb = np.median(np.array(pin_b_samples[-200:]), axis=0)
                tm = pin_img[i] - pb
                if np.hypot(*(tm - t_ref)) < 150:
                    est['pin']['tx'][i], est['pin']['ty'][i], est['pin']['conf'][i] = tm[0], tm[1], 0.5 * pin_conf[i]
                    cands.append(('pin', tm, 0.5 * pin_conf[i]))
            if marker is not None:
                r = marker.step(img, Hp[i], T[i], body[i], t_prev, fused['conf'][i - 1] > 0.5 if i > first else True)
                if r is not None:
                    tm, c, ninl = r
                    est['marker']['tx'][i], est['marker']['ty'][i], est['marker']['conf'][i], est['marker']['n'][i] = tm[0], tm[1], c, ninl
                    cands.append(('marker', tm, c))
            cands = [(k, t_, c_ * PRIOR[k]) for k, t_, c_ in cands]
            cands = [c for c in cands if c[2] > 0.15]
            mk = next((c for c in cands if c[0] == 'marker' and c[2] > 0.3), None)
            if mk is not None:   # hiërarchie: de kleurmarkering is het minst dubbelzinnig; de KLT-sets worden aan die verplaatsing herverankerd
                tf = mk[1]
                fused['ok'][i] = True
                fused['conf'][i] = float(min(1.0, mk[2]))
                names_ok = ['marker'] + [c[0] for c in cands if c[0] != 'marker' and np.hypot(*(c[1] - tf)) <= 8.0]
                fused['source'][i] = '+'.join(names_ok)
                for k, S in sets.items():
                    if len(S.img) and np.isfinite(est[k]['tx'][i]) and np.hypot(*(np.array([est[k]['tx'][i], est[k]['ty'][i]]) - tf)) > 6.0:
                        S.b = (S.img - tf).astype(np.float32)
                t_prev = tf
            elif cands:
                refc = max(cands, key=lambda c: c[2])
                agree_set = [c for c in cands if np.hypot(*(c[1] - refc[1])) <= agree]
                w = np.array([c[2] for c in agree_set])
                tf = (np.stack([c[1] for c in agree_set]) * w[:, None]).sum(0) / w.sum()
                fused['ok'][i] = True
                fused['conf'][i] = float(min(1.0, w.sum()))
                fused['source'][i] = '+'.join(c[0] for c in agree_set)
                names_ok = {c[0] for c in agree_set}
                for k in sets:   # herverankering: een KLT-set die lang van de fusie afwijkt wordt gewist en opnieuw gezaaid vanuit de gefuseerde verplaatsing
                    if fused['conf'][i] >= 0.7 and k not in names_ok and np.isfinite(est[k]['tx'][i]):
                        disagree[k] += 1
                        if disagree[k] > 10:
                            sets[k].img = np.zeros((0, 2), np.float32); sets[k].b = np.zeros((0, 2), np.float32); sets[k].bank = []
                            disagree[k] = 0
                    else:
                        disagree[k] = 0
            else:
                tf = t_prev + (ref[i] - ref[i - 1])
                fused['source'][i] = 'hold'
            t_prev = tf
        fused['tx'][i], fused['ty'][i] = t_prev
        if np.isfinite(pin_img[i]).all() and pin_conf[i] > 0.4 and fused['conf'][i] > 0.5:
            pin_b_samples.append(pin_img[i] - t_prev)
        for k, S in sets.items():
            S.seed(gray, img, Hp[i], T[i], body[i], t_prev)
        prev = gray
        if i % 150 == 0:
            log(f'  boat frame {i}: ' + ' '.join(f'{k}:{est[k]["n"][i]}' for k in sets) + f' src={fused["source"][i]}')
    return dict(t=lm.t, est=est, fused=fused, first=first, torso_img=T)


def save_json(path: Path, clip: str, R: dict, fps: float, t0: float, t1: float, video_name: str) -> None:
    n = len(R['t'])
    sel = [i for i in range(R['first'], n) if R['t'][i] <= t1 and R['t'][i] >= t0 - 1e-6]
    fz, est = R['fused'], R['est']
    nz = lambda x: None if not np.isfinite(x) else round(float(x), 3)
    frames = []
    for i in sel:
        frames.append(dict(index=i, timeSec=round(float(R['t'][i]), 6), s=1.0, theta=0.0, tx=round(float(fz['tx'][i]), 3), ty=round(float(fz['ty'][i]), 3),
                           inliers=int(max(est['hull']['n'][i], est['rigger']['n'][i])), ok=bool(fz['ok'][i]), conf=round(float(fz['conf'][i]), 3), source=fz['source'][i],
                           estimators={k: dict(tx=nz(est[k]['tx'][i]), ty=nz(est[k]['ty'][i]), conf=round(float(est[k]['conf'][i]), 3)) for k in NAMES}))
    doc = dict(format='roei-boat-transform', version=2, clip=clip, video=video_name, fps=fps,
               model='image = s * R(theta) * boat + (tx, ty); s=1, theta=0 (translation only); tx, ty = fused estimate. estimators.<name> = own estimate + confidence.',
               reference=int(R['first']), units='pixels of the full-resolution frame; boat frame = image of frame `reference`',
               fusion='confidence-weighted mean of candidates within 12 px of the strongest one (conf > 0.15); none -> hold with heup-average motion, ok=false', frames=frames)
    path.write_text(json.dumps(doc, separators=(',', ':')))
