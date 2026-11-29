"""Blad-volgcamera v2 (na feedback van de coach): de riem is een STARRE rechte lijn door hand en dol; de schacht is ZWART.

1. Dol (pin) = vast draaipunt ten opzichte van de boot: robuuste snijding van de riemlijnen (hand -> schachteinde uit ronde 1)
   in bootrelatieve coördinaten (t.o.v. de sterk gladgestreken voet). Optioneel: een klik op de dol in één frame.
2. Per frame: richting = hand -> dol (harde prior), gecorrigeerd met de zwarte schacht (alleen +-8 graden en +-6 px).
   Zwartheid uit HSV (donker en neutraal), niet uit lokaal contrast: dat sluit riet (groen/bruin) en de romp (licht) uit.
   Het blad begint waar de zwarte band eindigt (of de spetter/waterlijn bij een onderwater blad).
3. Tijdmodel: hoek en zichtbare lengte met One Euro + uitbijterafwijzing (hoeksprong > 12 graden, lengtesprong > 0,8 T).
4. Blad-inset: een VAST venster in bootcoördinaten (dol + constante verschuiving), dat alleen met de boot meebeweegt;
   het blad beweegt gladjes binnen het venster. Venstergrootte uit het bereik van de bladposities (3e-97e percentiel).
"""
from __future__ import annotations

import json
import subprocess
from pathlib import Path

import cv2
import numpy as np

from . import video
from .blade import Landmarks, OneEuro, fill, median_smooth, sample_lines
from .bladerender import INS_H, INS_W, MARGIN, OUT_H, OUT_W, GREEN, RED, WHITE, crop_fixed, load_events, sample_sets


def boat_anchor(lm: Landmarks, win: int = 31) -> np.ndarray:
    """Bootvast ankerpunt: voet/enkel, mediaan over ca. 1 s en daarna One Euro (rustig)."""
    A = fill(median_smooth(lm.xy('foot'), win))
    f = OneEuro(min_cutoff=0.5, beta=2 / 1920)
    return np.array([f(A[i], lm.t[i]) for i in range(len(A))])


def estimate_pin(lm: Landmarks, v1: dict, A: np.ndarray, click: tuple[float, float, float] | None = None, min_score: float = 20.0):
    """Bootrelatieve dolpositie p (pin = A + p): kleinste kwadraten (IRLS/Cauchy) op de loodrechte afstand tot de riemlijnen uit ronde 1."""
    if click is not None:
        x, y, t = click
        i = int(np.argmin(abs(lm.t - t)))
        return np.array([x, y]) - A[i], {'method': 'klik', 'frames': 0}
    ok = v1['ok'] & (v1['score'] >= min_score)
    idx = np.flatnonzero(ok)
    hand, tip = v1['hand'][idx], v1['tip'][idx]
    d = tip - hand
    L = np.hypot(d[:, 0], d[:, 1])
    good = L > 20
    idx, hand, d, L = idx[good], hand[good], d[good], L[good]
    u = d / L[:, None]
    n = np.stack([-u[:, 1], u[:, 0]], 1)
    p = np.array([0.0, 0.0])
    # beginschatting: mediane van de snijpunten met de lijn y = hand_y + 15 (grof); daarna IRLS
    w = np.ones(len(idx))
    for _ in range(30):
        # afstand van pin = A+p tot lijn(hand, u): n.(A+p-hand)
        r = (n * (A[idx] + p - hand)).sum(1)
        s = 1.4826 * np.median(np.abs(r - np.median(r))) + 1e-6
        w = 1 / (1 + (r / (2.5 * s)) ** 2)
        M = (w[:, None, None] * n[:, :, None] * n[:, None, :]).sum(0) + 1e-6 * np.eye(2)
        b = (w[:, None] * n * (n * (hand - A[idx])).sum(1)[:, None]).sum(0)
        p_new = np.linalg.solve(M, b)
        if np.hypot(*(p_new - p)) < 0.05:
            p = p_new
            break
        p = p_new
    r = (n * (A[idx] + p - hand)).sum(1)
    return p, {'method': 'snijding', 'frames': int(len(idx)), 'resid_median_px': float(np.median(np.abs(r))), 'resid_p80_px': float(np.percentile(np.abs(r), 80))}


def blackness(bgr: np.ndarray) -> np.ndarray:
    """Zwart/donker en neutraal: relatief donker t.o.v. de omgeving, laag verzadigd en absoluut donker. Riet, water en romp scoren laag."""
    hsv = cv2.cvtColor(bgr, cv2.COLOR_BGR2HSV)
    V = hsv[..., 2].astype(np.float32)
    S = hsv[..., 1].astype(np.float32) / 255
    Vm = cv2.GaussianBlur(V, (0, 0), 6)
    rel = np.clip(Vm - V, 0, None)
    gate = np.clip((140 - V) / 60, 0, 1)
    return rel * (1 - S) ** 2 * gate


def shaft_along(K: np.ndarray, org: np.ndarray, pin: np.ndarray, theta0: float, T: float, d_ang=np.radians(8), offs=(-6, 0, 6)):
    """Zoekt rond de prior-richting (hand -> dol) de beste rechte lijn door (dol + loodrechte verschuiving); geeft (theta, score, end_s, pin_used)."""
    ths = theta0 + np.radians(np.arange(-8, 9, 1.0))
    starts, dirs, meta = [], [], []
    for th in ths:
        u = np.array([np.cos(th), np.sin(th)])
        nvec = np.array([-u[1], u[0]])
        for o in offs:
            starts.append(pin + nvec * o - org)
            dirs.append(u)
            meta.append((th, o))
    starts, dirs = np.array(starts), np.array(dirs)
    s = np.arange(0.4 * T, 1.6 * T, 2.0)
    sc = sample_lines(K, starts, dirs, s).mean(1)
    pen = np.array([abs(np.angle(np.exp(1j * (m[0] - theta0)))) for m in meta])
    pick = sc * (1 - 0.8 * (pen / np.radians(8)) ** 2 * 0.25)  # lichte voorkeur voor de prior-richting
    k = int(np.argmax(pick))
    th, o = meta[k]
    u, st = dirs[k], starts[k]
    s2 = np.arange(0.3 * T, 4.0 * T, 2.0)
    prof = sample_lines(K, st[None, :], u[None, :], s2)[0]
    prof = np.convolve(prof, np.ones(5) / 5, mode='same')
    ref = float(np.median(prof[(s2 >= 0.4 * T) & (s2 <= 1.2 * T)])) + 1e-6
    end, last = 0.4 * T, None
    for sv, g in zip(s2, prof > 0.4 * ref):
        if sv < 0.4 * T:
            continue
        if g:
            end, last = sv, sv
        elif last is not None and sv - last > 14:
            break
        elif last is None and sv - 0.4 * T > 14:
            break
    return th, float(sc[k]), float(end), st + org, float(ref)


def unwrap_near(a: float, ref: float) -> float:
    return ref + float(np.angle(np.exp(1j * (a - ref))))


def run_v2(video_path: str, lm: Landmarks, v1: dict, t0: float, t1: float, click=None, log=print) -> dict:
    A = boat_anchor(lm)
    p, pin_info = estimate_pin(lm, v1, A, click)
    Hp, Sp, Wr = fill(lm.xy('hip')), fill(lm.xy('sho')), fill(median_smooth(lm.xy('wri'), 3))
    T = median_smooth(np.linalg.norm(Sp - Hp, axis=1)[:, None], 15)[:, 0]
    pin = A + p
    n = len(lm.t)
    meas_th = np.full(n, np.nan)
    meas_e = np.full(n, np.nan)
    meas_sc = np.zeros(n)
    prior_th = np.full(n, np.nan)
    info = video.probe(video_path)
    for i, mt, img in video.grid_frames(video_path, lm.fps, min(t1, info.duration)):
        if mt < t0 - 1 / lm.fps or i >= n:
            continue
        hand = Wr[i]
        v = pin[i] - hand
        if not np.isfinite(v).all() or np.hypot(*v) < 5:
            continue
        th0 = float(np.arctan2(v[1], v[0]))
        prior_th[i] = th0
        Ti = T[i]
        x0, y0 = int(max(0, pin[i][0] - 5 * Ti)), int(max(0, pin[i][1] - 2.2 * Ti))
        x1, y1 = int(min(img.shape[1], pin[i][0] + 5 * Ti)), int(min(img.shape[0], pin[i][1] + 3.2 * Ti))
        roi = img[y0:y1, x0:x1]
        if roi.size == 0:
            continue
        K = blackness(roi)
        th, sc, e, _, ref = shaft_along(K, np.array([x0, y0], float), pin[i], th0, Ti)
        meas_th[i], meas_e[i], meas_sc[i] = th, e, sc
        if i % 60 == 0:
            log(f'  v2 frame {i} t={mt:.2f} score={sc:.1f} e={e / Ti:.2f}T')
    # ---- tijdmodel ----
    th_f = np.full(n, np.nan)
    e_f = np.full(n, np.nan)
    fa = OneEuro(min_cutoff=2.0, beta=0.0)
    fe = OneEuro(min_cutoff=1.2, beta=0.0)
    last_th = None
    last_e = None
    rej_a = rej_e = 0
    thr = float(np.nanpercentile(meas_sc[meas_sc > 0], 25)) if (meas_sc > 0).any() else 0
    for i in range(n):
        if not np.isfinite(prior_th[i]):
            continue
        th = meas_th[i] if (meas_sc[i] >= thr and np.isfinite(meas_th[i])) else prior_th[i]
        if last_th is not None:
            th = unwrap_near(th, last_th)
            if abs(th - last_th) > np.radians(12):  # hoeksprong: terug naar de prior (harde prior) of vasthouden
                alt = unwrap_near(prior_th[i], last_th)
                th = alt if abs(alt - last_th) <= np.radians(12) else last_th
                rej_a += 1
        last_th = float(fa(np.array([th, 0.0]), lm.t[i])[0])
        th_f[i] = last_th
        e = meas_e[i]
        if np.isfinite(e) and meas_sc[i] >= thr:
            if last_e is not None and abs(e - last_e) > 0.8 * T[i]:
                e = last_e
                rej_e += 1
            last_e = float(fe(np.array([e, 0.0]), lm.t[i])[0])
        elif last_e is None:
            last_e = float(1.8 * T[i])
        e_f[i] = last_e
    ok = np.isfinite(th_f) & np.isfinite(e_f)
    u = np.stack([np.cos(th_f), np.sin(th_f)], 1)
    marker = pin + u * e_f[:, None]
    # ---- venster in bootcoördinaten ----
    sel = ok & (lm.t >= t0) & (lm.t <= t1)
    rel = (marker - pin)[sel] / T[sel, None]  # bladpositie t.o.v. de dol in romplengtes
    # venster rond de dol-verschuiving: percentielbereik van marker EN dol (de dol zelf moet er ook in)
    allx = np.concatenate([rel[:, 0], [0.0]])
    ally = np.concatenate([rel[:, 1], [0.0]])
    lo = np.array([np.percentile(allx, 3), np.percentile(ally, 3)])
    hi = np.array([np.percentile(allx, 97), np.percentile(ally, 97)])
    ctr_rel = (lo + hi) / 2
    margin = 1.2
    w_T = max(hi[0] - lo[0] + 2 * margin, (hi[1] - lo[1] + 2 * margin) * INS_W / INS_H, 6.0)
    pin_s = np.array([OneEuro(min_cutoff=0.5, beta=2 / 1920)(pin[i], lm.t[i]) for i in range(n)])  # (placeholder, vervangen hieronder)
    f_pin = OneEuro(min_cutoff=0.5, beta=2 / 1920)
    pin_s = np.array([f_pin(pin[i], lm.t[i]) for i in range(n)])
    Tm = float(np.nanmedian(T))
    win_c = pin_s + ctr_rel * Tm
    return dict(t=lm.t, pin=pin, pin_s=pin_s, hand=Wr, torso=T, A=A, p=p, pin_info=pin_info, meas_th=meas_th, meas_e=meas_e, meas_sc=meas_sc,
                th=th_f, e=e_f, marker=marker, win_c=win_c, win_w=w_T * Tm, win_h=w_T * Tm * INS_H / INS_W, ok=ok, rej_a=rej_a, rej_e=rej_e,
                score_thr=thr, rel_range=dict(lo=lo.tolist(), hi=hi.tolist()))


def jitter(c: np.ndarray, sel: np.ndarray) -> dict:
    d = np.hypot(*np.diff(c[sel], axis=0).T)
    return dict(median_px_per_frame=float(np.median(d)), p95_px_per_frame=float(np.percentile(d, 95)), max_px_per_frame=float(d.max()))


def render_v2(video_path: str, lm: Landmarks, R: dict, events, out_mp4: Path, t0: float, t1: float, sheet_dir: Path, clip: str,
              marker: bool = True, rower_w_T: float = 8.5) -> dict:
    fps = lm.fps
    S, H = fill(lm.xy('sho')), fill(lm.xy('hip'))
    torso_c = (S + H) / 2
    Tm = float(np.nanmedian(R['torso']))
    rw, rh = rower_w_T * Tm, rower_w_T * Tm * INS_H / INS_W
    bw, bh = R['win_w'], R['win_h']
    f_rower = OneEuro(min_cutoff=0.8, beta=5 / 1920)
    uni, marks = sample_sets(t0, t1, events, fps)
    want = set(uni) | {m[3] for m in marks}
    cells = {}
    tmp = out_mp4.with_suffix('.tmp.mp4')
    vw = cv2.VideoWriter(str(tmp), cv2.VideoWriter_fourcc(*'mp4v'), fps, (OUT_W, OUT_H))
    info = video.probe(video_path)
    sc = INS_W / bw
    for i, mt, img in video.grid_frames(video_path, fps, min(t1, info.duration)):
        if mt < t0 - 1 / fps or i >= len(lm.t) or not R['ok'][i]:
            continue
        t = lm.t[i]
        cr = f_rower(torso_c[i], t)
        c = R['win_c'][i]
        rower = crop_fixed(img, cr[0], cr[1], rw, rh, INS_W, INS_H)
        blade = crop_fixed(img, c[0], c[1], bw, bh, INS_W, INS_H)
        if marker:  # dunne lijn langs de gedetecteerde schacht en een klein kruisje op het blad (omschakelbaar)
            P = (R['pin'][i] - c) * sc + np.array([INS_W / 2, INS_H / 2])
            B = (R['marker'][i] - c) * sc + np.array([INS_W / 2, INS_H / 2])
            cv2.line(blade, tuple(P.astype(int)), tuple(B.astype(int)), (20, 20, 20), 3, cv2.LINE_AA)
            cv2.line(blade, tuple(P.astype(int)), tuple(B.astype(int)), (80, 220, 80), 1, cv2.LINE_AA)
            bx, by = int(B[0]), int(B[1])
            cv2.line(blade, (bx - 6, by), (bx + 6, by), (80, 220, 80), 1, cv2.LINE_AA)
            cv2.line(blade, (bx, by - 6), (bx, by + 6), (80, 220, 80), 1, cv2.LINE_AA)
        if i in want:
            cells[i] = blade.copy()
        full = cv2.resize(img, (OUT_W, OUT_H), interpolation=cv2.INTER_AREA)
        s = OUT_W / img.shape[1]

        def thin_box(im, p1, p2, colr):
            cv2.rectangle(im, p1, p2, (20, 20, 20), 3)
            cv2.rectangle(im, p1, p2, colr, 1)
        thin_box(full, (int((cr[0] - rw / 2) * s), int((cr[1] - rh / 2) * s)), (int((cr[0] + rw / 2) * s), int((cr[1] + rh / 2) * s)), (255, 200, 60))
        thin_box(full, (int((c[0] - bw / 2) * s), int((c[1] - bh / 2) * s)), (int((c[0] + bw / 2) * s), int((c[1] + bh / 2) * s)), GREEN)
        flash = None
        for typ, te in events:
            if abs(t - te) <= 0.12:
                flash = (typ, te)
        for panel, nm in ((rower, 'roeier'), (blade, 'blad')):
            cv2.putText(panel, nm, (8, 20), cv2.FONT_HERSHEY_SIMPLEX, 0.6, WHITE, 2, cv2.LINE_AA)
        if flash:
            fc = GREEN if flash[0] == 'catch' else RED
            for panel in (rower, blade):
                cv2.rectangle(panel, (0, 0), (INS_W - 1, INS_H - 1), fc, 3)
            txt = 'INPIK / CATCH' if flash[0] == 'catch' else 'UITPIK / FINISH'
            cv2.putText(full, txt, (16, 78), cv2.FONT_HERSHEY_DUPLEX, 1.1, (20, 20, 20), 4, cv2.LINE_AA)
            cv2.putText(full, txt, (16, 78), cv2.FONT_HERSHEY_DUPLEX, 1.1, fc, 2, cv2.LINE_AA)
            cv2.putText(full, f'coach: {flash[1]:.2f}s', (16, 104), cv2.FONT_HERSHEY_SIMPLEX, 0.6, fc, 2, cv2.LINE_AA)
        cv2.putText(full, f'{clip}  t={t:5.2f}s', (16, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.7, (20, 20, 20), 4, cv2.LINE_AA)
        cv2.putText(full, f'{clip}  t={t:5.2f}s', (16, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.7, WHITE, 1, cv2.LINE_AA)
        if events:
            x_of = lambda tt: int(16 + (tt - t0) / (t1 - t0) * 360)
            cv2.line(full, (16, 50), (376, 50), (220, 220, 220), 1)
            for typ, te in events:
                if t0 <= te <= t1:
                    cv2.line(full, (x_of(te), 44), (x_of(te), 56), GREEN if typ == 'catch' else RED, 1)
            cv2.circle(full, (x_of(t), 50), 3, WHITE, -1)
        y0 = OUT_H - INS_H - MARGIN
        full[y0:y0 + INS_H, MARGIN:MARGIN + INS_W] = rower
        full[y0:y0 + INS_H, OUT_W - MARGIN - INS_W:OUT_W - MARGIN] = blade
        for x in (MARGIN, OUT_W - MARGIN - INS_W):
            cv2.rectangle(full, (x, y0), (x + INS_W - 1, y0 + INS_H - 1), (230, 230, 230), 1)
        vw.write(full)
    vw.release()
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', str(tmp), '-c:v', 'libx264', '-crf', '24', '-preset', 'fast', '-pix_fmt', 'yuv420p', str(out_mp4)], check=True)
    tmp.unlink()
    sheet_dir.mkdir(parents=True, exist_ok=True)

    def sheet(items, name):
        if not items:
            return
        cw, ch, cols = 320, 135, 5
        rows = (len(items) + cols - 1) // cols
        im = np.full((rows * ch, cols * cw, 3), 30, np.uint8)
        for k, (label, i) in enumerate(items):
            if i not in cells:
                continue
            cell = cv2.resize(cells[i], (cw, ch), interpolation=cv2.INTER_AREA)
            cv2.putText(cell, f'{k + 1}: {label}', (4, 14), cv2.FONT_HERSHEY_SIMPLEX, 0.45, (0, 255, 255), 1, cv2.LINE_AA)
            cv2.rectangle(cell, (0, 0), (cw - 1, ch - 1), (90, 90, 90), 1)
            r, c = divmod(k, cols)
            im[r * ch:(r + 1) * ch, c * cw:(c + 1) * cw] = cell
        cv2.imwrite(str(sheet_dir / name), im)
    sheet([(f't={lm.t[i]:.2f}', i) for i in uni], f'{clip}-v2-sheet-uniform.png')
    sheet([(f'{typ[:1].upper()}{dt:+.1f} {t:.1f}', i) for typ, t, dt, i in marks], f'{clip}-v2-sheet-marks.png')
    return dict(uniform=[(float(lm.t[i]), i) for i in uni], marks=[(typ, t, dt, i) for typ, t, dt, i in marks])


# ---------------------------------------------------------------- v3: hoek door dynamisch programmeren (glad per constructie)
ANGLES = np.radians(np.arange(10, 171, 1.5))   # alleen naar beneden gericht (y naar beneden); 0 = naar rechts, 90 = recht omlaag


def frame_profiles(K: np.ndarray, org: np.ndarray, pin: np.ndarray, T: float, offs=(-6, 0, 6)):
    """Voor elke hoek de beste (over loodrechte verschuivingen) zwartheidsscore op 0.4-1.6 T en het volledige profiel 0.3-4 T."""
    U = np.stack([np.cos(ANGLES), np.sin(ANGLES)], 1)
    Nn = np.stack([-U[:, 1], U[:, 0]], 1)
    s_sc = np.linspace(0.4 * T, 1.6 * T, 24)
    s_pr = np.linspace(0.3 * T, 4.0 * T, 96)
    best = np.full(len(ANGLES), -1.0)
    prof = np.zeros((len(ANGLES), len(s_pr)), np.float32)
    for o in offs:
        st = pin[None, :] + Nn * o - org
        sc = sample_lines(K, st, U, s_sc).mean(1)
        better = sc > best
        if better.any():
            pr = sample_lines(K, st[better], U[better], s_pr)
            prof[better] = pr
            best[better] = sc[better]
    return best, prof, s_pr


def viterbi_angle(sc: np.ndarray, prior: np.ndarray, lam: float = 1.2, mu: float = 0.15, step_deg: float = 6.0) -> np.ndarray:
    """sc (n,K) scores, prior (n,) rad (NaN = geen). Minimaliseert  -sc/schaal + lam (dθ/6°)^2 + mu ((θ - prior)/20°)^2."""
    n, K = sc.shape
    scale = max(float(np.percentile(sc, 95)), 1e-6)
    cost = -sc / scale
    for i in range(n):
        if np.isfinite(prior[i]):
            cost[i] += mu * (np.degrees(ANGLES - prior[i]) / 20.0) ** 2
    th = np.degrees(ANGLES)
    trans = lam * ((th[:, None] - th[None, :]) / step_deg) ** 2   # [k_new, k_old]
    D = np.zeros((n, K))
    B = np.zeros((n, K), int)
    D[0] = cost[0]
    for i in range(1, n):
        tot = D[i - 1][None, :] + trans
        B[i] = tot.argmin(1)
        D[i] = tot.min(1) + cost[i]
    k = int(D[-1].argmin())
    path = np.zeros(n, int)
    for i in range(n - 1, -1, -1):
        path[i] = k
        k = B[i, k]
    return ANGLES[path]


def end_along(prof: np.ndarray, s: np.ndarray, T: float, gap: float = 14.0):
    ref = float(np.median(prof[(s >= 0.4 * T) & (s <= 1.2 * T)])) + 1e-6
    p = np.convolve(prof, np.ones(5) / 5, mode='same')
    end, last = 0.4 * T, None
    for sv, g in zip(s, p > 0.4 * ref):
        if sv < 0.4 * T:
            continue
        if g:
            end, last = sv, sv
        elif last is not None and sv - last > gap:
            break
        elif last is None and sv - 0.4 * T > gap:
            break
    return float(end), ref


def run_v3(video_path: str, lm: Landmarks, v1: dict, t0: float, t1: float, click=None, log=print) -> dict:
    A = boat_anchor(lm)
    p, pin_info = estimate_pin(lm, v1, A, click)
    Hp, Sp, Wr = fill(lm.xy('hip')), fill(lm.xy('sho')), fill(median_smooth(lm.xy('wri'), 3))
    T = median_smooth(np.linalg.norm(Sp - Hp, axis=1)[:, None], 15)[:, 0]
    pin = A + p
    n = len(lm.t)
    first = int(np.argmax(lm.t >= t0))
    last = int(np.argmax(lm.t > t1)) if (lm.t > t1).any() else n
    idx = np.arange(first, last)
    SC = np.zeros((len(idx), len(ANGLES)))
    PR = [None] * len(idx)
    prior = np.full(len(idx), np.nan)
    Sgrid = None
    info = video.probe(video_path)
    for i, mt, img in video.grid_frames(video_path, lm.fps, min(t1, info.duration)):
        if i < first or i >= last:
            continue
        j = i - first
        v = pin[i] - Wr[i]
        if np.isfinite(v).all() and np.hypot(*v) > 5:
            prior[j] = float(np.arctan2(v[1], v[0]))
        Ti = T[i]
        x0, y0 = int(max(0, pin[i][0] - 5 * Ti)), int(max(0, pin[i][1] - 2.2 * Ti))
        x1, y1 = int(min(img.shape[1], pin[i][0] + 5 * Ti)), int(min(img.shape[0], pin[i][1] + 3.6 * Ti))
        K = blackness(img[y0:y1, x0:x1])
        SC[j], PR[j], Sgrid = frame_profiles(K, np.array([x0, y0], float), pin[i], Ti)
        if i % 90 == 0:
            log(f'  v3 frame {i} t={mt:.2f}')
    th_dp = viterbi_angle(SC, prior)
    e = np.full(len(idx), np.nan)
    for j in range(len(idx)):
        if PR[j] is None:
            continue
        k = int(np.argmin(abs(ANGLES - th_dp[j])))
        e[j], _ = end_along(PR[j][k], np.linspace(0.3, 4.0, 96) * T[first + j], T[first + j])
    e = median_smooth(fill(e[:, None]), 5)[:, 0]
    th = np.full(n, np.nan); ee = np.full(n, np.nan)
    th[idx], ee[idx] = th_dp, e
    u = np.stack([np.cos(th), np.sin(th)], 1)
    marker = pin + u * ee[:, None]
    ok = np.isfinite(th)
    return dict(t=lm.t, pin=pin, hand=Wr, torso=T, A=A, p=p, pin_info=pin_info, th=th, e=ee, marker=marker, ok=ok, sc_best=np.pad(SC.max(1), (first, n - last)))
