"""Romp-volgen (fase 1e.3): een echt bootreferentiekader uit het beeld.

Per frame een gelijkvormigheidstransformatie  beeld = s * R(theta) * boot + (tx, ty)  waarbij het bootkader het beeld van frame 0 is.
Aanpak: KLT (Lucas-Kanade) op kenmerken in een strook rond romp/rigger/dol (de roeier zelf, via een masker uit de pose, buiten beschouwing);
elk punt draagt zijn eigen bootcoördinaat; de transformatie van elk frame volgt uit een robuuste (RANSAC) gelijkvormigheidsfit van
bootcoördinaten naar de nieuwe beeldposities. Verlopen punten worden vervangen door nieuwe, die hun bootcoördinaat uit de dan geldende
transformatie krijgen (zo is er geen opgetelde frame-op-frame-drift, alleen de drift van de ketting van vervangingen).
"""
from __future__ import annotations

import json
from pathlib import Path

import cv2
import numpy as np

from . import video
from .blade import Landmarks, fill, median_smooth

LK = dict(winSize=(31, 31), maxLevel=3, criteria=(cv2.TERM_CRITERIA_EPS | cv2.TERM_CRITERIA_COUNT, 30, 0.01))


def sim_from_params(s: float, th: float, t: np.ndarray) -> np.ndarray:
    c, sn = np.cos(th), np.sin(th)
    return np.array([[s * c, -s * sn, t[0]], [s * sn, s * c, t[1]]])


def params_from_affine(M: np.ndarray):
    s = float(np.hypot(M[0, 0], M[1, 0]))
    th = float(np.arctan2(M[1, 0], M[0, 0]))
    return s, th, M[:, 2].copy()


def to_boat(pts: np.ndarray, s: float, th: float, t: np.ndarray) -> np.ndarray:
    c, sn = np.cos(th), np.sin(th)
    d = pts - t
    return np.stack([c * d[..., 0] + sn * d[..., 1], -sn * d[..., 0] + c * d[..., 1]], -1) / s


def from_boat(b: np.ndarray, s: float, th: float, t: np.ndarray) -> np.ndarray:
    c, sn = np.cos(th), np.sin(th)
    return np.stack([s * (c * b[..., 0] - sn * b[..., 1]), s * (sn * b[..., 0] + c * b[..., 1])], -1) + t


def hull_mask(shape, hip: np.ndarray, T: float, body: np.ndarray, up=-0.3, down=0.75, half=6.0, margin=0.45, gray=None, bgr=None, struct=False) -> np.ndarray:
    """Strook rond de heup: [hip_y - up*T, hip_y + down*T] x [hip_x -+ half*T], min het kader om de lichaamspunten van de roeier (+marge)."""
    m = np.zeros(shape[:2], np.uint8)
    x0, x1 = int(max(0, hip[0] - half * T)), int(min(shape[1], hip[0] + half * T))
    y0, y1 = int(max(0, hip[1] - up * T)), int(min(shape[0], hip[1] + down * T))
    m[y0:y1, x0:x1] = 255
    if gray is not None and y1 > y0 and x1 > x0:
        # alleen de romp zelf: licht (wit) en vlak daaromheen; water en riet eronder/erboven vallen zo af (ze bewegen met de wereld, niet met de boot)
        g = gray[y0:y1, x0:x1]
        thr = np.percentile(g, 62)
        bright = (g > thr).astype(np.uint8) * 255
        bright = cv2.dilate(bright, np.ones((5, 5), np.uint8))
        m[y0:y1, x0:x1] = bright
    if struct and bgr is not None:
        # structuur rond de roeier: dolhalsband, rigger-buizen, glijrails = donker en neutraal (niet groen/bruin riet, niet blauw water)
        sy0, sy1 = int(max(0, hip[1] - 0.5 * T)), int(min(shape[0], hip[1] + 0.3 * T))
        sx0, sx1 = int(max(0, hip[0] - 2.8 * T)), int(min(shape[1], hip[0] + 2.8 * T))
        if sy1 > sy0 and sx1 > sx0:
            hsv = cv2.cvtColor(bgr[sy0:sy1, sx0:sx1], cv2.COLOR_BGR2HSV)
            dark = ((hsv[..., 1] < 70) & (hsv[..., 2] < 110)).astype(np.uint8) * 255
            m[sy0:sy1, sx0:sx1] = np.maximum(m[sy0:sy1, sx0:sx1], cv2.dilate(dark, np.ones((3, 3), np.uint8)))
    if np.isfinite(body).all():
        bx0, by0 = body[:2] - margin * T
        bx1, by1 = body[2:] + margin * T
        m[int(max(0, by0)):int(max(0, by1)), int(max(0, bx0)):int(max(0, bx1))] = 0
    return m


def track_hull(video_path: str, lm: Landmarks, t0: float, t1: float, max_pts: int = 240, log=print, mode: str = 'translation', gate: float = 80.0, dbg_frames=(),
               lower_body_only: bool = False, struct: bool = False, quality: float = 0.004, min_eig: float = 1e-4, margin: float = 0.45) -> dict:
    dbg = {}
    n = len(lm.t)
    Hp, Sp = fill(lm.xy('hip')), fill(lm.xy('sho'))
    T = median_smooth(np.linalg.norm(Sp - Hp, axis=1)[:, None], 15)[:, 0]
    keys = ['sho', 'hip', 'knee', 'ank', 'foot', 'heel', 'wri', 'elb']
    bkeys = ['hip', 'knee', 'ank', 'foot', 'heel'] if lower_body_only else keys
    allp = np.stack([fill(lm.xy(k)) for k in keys], 1)  # (n,K,2)
    bp = np.stack([fill(lm.xy(k)) for k in bkeys], 1)
    body = np.concatenate([bp.min(1), bp.max(1)], 1)  # x0,y0,x1,y1
    from scipy.ndimage import uniform_filter1d
    win = int(round(2.4 * lm.fps))
    ref = np.stack([uniform_filter1d(Hp[:, 0], win, mode='nearest'), uniform_filter1d(Hp[:, 1], win, mode='nearest')], 1)  # grove prior: boot ~ heupgemiddelde
    ref0 = None
    last_good_t, last_good_ref = np.zeros(2), None
    s_arr = np.ones(n); th_arr = np.zeros(n); tx = np.zeros(n); ty = np.zeros(n)
    inl = np.zeros(n, int); nf = np.zeros(n, int); okf = np.zeros(n, bool)
    pts_img = np.zeros((0, 2), np.float32)
    pts_b = np.zeros((0, 2), np.float32)
    prev = None
    cur = (1.0, 0.0, np.zeros(2))
    info = video.probe(video_path)
    first = None
    for i, mt, img in video.grid_frames(video_path, lm.fps, min(t1, info.duration)):
        if i >= n or mt < t0 - 1 / lm.fps:
            continue
        gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
        if first is None:
            first = i
            ref0 = ref[i].copy()
            last_good_ref = ref[i].copy()
        good = False
        if prev is not None and len(pts_img) >= 6:
            nxt, st, _ = cv2.calcOpticalFlowPyrLK(prev, gray, pts_img.reshape(-1, 1, 2), None, **LK, minEigThreshold=min_eig)
            back, st2, _ = cv2.calcOpticalFlowPyrLK(gray, prev, nxt, None, **LK, minEigThreshold=min_eig)
            nxt = nxt.reshape(-1, 2); back = back.reshape(-1, 2)
            fb = np.hypot(*(back - pts_img).T)
            keep = (st.ravel() == 1) & (st2.ravel() == 1) & (fb < 1.5) & (nxt[:, 0] > 0) & (nxt[:, 1] > 0) & (nxt[:, 0] < img.shape[1]) & (nxt[:, 1] < img.shape[0])
            pts_img, pts_b = nxt[keep], pts_b[keep]
            if len(pts_img) >= 8:
                if mode == 'translation':  # schaal en rotatie vast (1, 0): robuuste mediaan van (beeld - boot), twee rondes
                    d = pts_img - pts_b
                    t_ref = ref[i] - ref0   # voorspelling uit het heupgemiddelde: alleen kandidaten binnen 'gate' px (weert achtergrond/water)
                    cand = np.hypot(*(d - t_ref).T) < gate
                    if cand.sum() < 4:
                        cand = np.zeros(len(d), bool)
                    tm = np.median(d[cand], axis=0) if cand.any() else t_ref
                    for _ in range(3):
                        inl_mask = (np.hypot(*(d - tm).T) < 2.5) & cand
                        if inl_mask.sum() < 4:
                            break
                        tm = np.median(d[inl_mask], axis=0)
                    if inl_mask.sum() >= 4:
                        pts_img, pts_b = pts_img[inl_mask], pts_b[inl_mask]
                        cur = (1.0, 0.0, tm)
                        good = True
                        inl[i] = len(pts_img)
                        last_good_t, last_good_ref = tm.copy(), ref[i].copy()
                else:
                    M, inliers = cv2.estimateAffinePartial2D(pts_b, pts_img, method=cv2.RANSAC, ransacReprojThreshold=2.0, maxIters=500, confidence=0.99)
                    if M is not None and inliers is not None and int(inliers.sum()) >= 6:
                        inl_mask = inliers.ravel() == 1
                        pts_img, pts_b = pts_img[inl_mask], pts_b[inl_mask]
                        cur = params_from_affine(M)
                        good = True
                        inl[i] = len(pts_img)
        elif prev is None:
            good = True
        if prev is not None and not good:
            pts_img = np.zeros((0, 2), np.float32); pts_b = np.zeros((0, 2), np.float32)
            # geen betrouwbare meting (bijv. riet voor de romp): extrapoleer met de beweging van het heupgemiddelde, punten opnieuw zaaien
            cur = (1.0, 0.0, last_good_t + (ref[i] - last_good_ref))
        s, th, t = cur
        s_arr[i], th_arr[i], tx[i], ty[i], okf[i] = s, th, t[0], t[1], good
        # aanvullen
        if len(pts_img) < 0.7 * max_pts:
            m = hull_mask(gray.shape, Hp[i], T[i], body[i], margin=margin, gray=gray, bgr=img, struct=struct)
            for p in pts_img:  # bestaande punten niet dubbel
                cv2.circle(m, (int(p[0]), int(p[1])), 8, 0, -1)
            new = cv2.goodFeaturesToTrack(gray, maxCorners=max_pts - len(pts_img), qualityLevel=quality, minDistance=6, blockSize=7, mask=m)
            if new is not None:
                new = new.reshape(-1, 2).astype(np.float32)
                pts_b = np.concatenate([pts_b, to_boat(new, s, th, t).astype(np.float32)])
                pts_img = np.concatenate([pts_img, new])
        nf[i] = len(pts_img)
        if i in dbg_frames:
            v = img.copy()
            for p in pts_img:
                cv2.circle(v, (int(p[0]), int(p[1])), 4, (0, 255, 0), 1)
            m_ = hull_mask(gray.shape, Hp[i], T[i], body[i], margin=margin, gray=gray, bgr=img, struct=struct)
            cnts, _ = cv2.findContours(m_, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
            cv2.drawContours(v, cnts, -1, (0, 200, 255), 1)
            dbg[i] = (v, cur)
        prev = gray
        if i % 120 == 0:
            log(f'  hull frame {i}: pts {len(pts_img)} inl {inl[i]} s={s:.4f} th={np.degrees(th):.2f}')
    return dict(t=lm.t, s=s_arr, theta=th_arr, tx=tx, ty=ty, inliers=inl, npts=nf, ok=okf, first=first, torso_img=T, _dbg=dbg)


def save_transform_json(path: Path, clip: str, R: dict, fps: float, t0: float, t1: float, video_name: str) -> None:
    sel = np.flatnonzero((R['t'] >= t0 - 1e-6) & (R['t'] <= t1) & (R['ok'] | (np.arange(len(R['t'])) >= (R['first'] or 0))))
    frames = [dict(index=int(i), timeSec=round(float(R['t'][i]), 6), s=round(float(R['s'][i]), 6), theta=round(float(R['theta'][i]), 6),
                   tx=round(float(R['tx'][i]), 3), ty=round(float(R['ty'][i]), 3), inliers=int(R['inliers'][i]), ok=bool(R['ok'][i])) for i in sel]
    doc = dict(format='roei-boat-transform', version=1, clip=clip, video=video_name, fps=fps,
               model='image = s * R(theta) * boat + (tx, ty); R(theta) = [[cos,-sin],[sin,cos]], theta in rad (y down); boat frame = image of frame `reference`',
               reference=int(R['first'] or 0), units='pixels of the full-resolution frame (boat coordinates: pixels at the reference frame scale)',
               frames=frames)
    path.write_text(json.dumps(doc, separators=(',', ':')))
