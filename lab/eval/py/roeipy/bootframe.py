"""Fase 1e.3: gewrichten in het bootkader, validatie met fysica en segmentdecompositie.
python -m roeipy.bootframe --clip J07 --landmarks <roei.json> [--person k] --gt <groundtruth.json> [--gap a,b] [--foot-click x,y,t]"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np
from scipy.ndimage import gaussian_filter1d, uniform_filter1d

from . import blade, hull

OUT = Path('/app/eval/out/py/hull')


def robust_std(x):
    x = np.asarray(x)
    x = x[np.isfinite(x)]
    return float(1.4826 * np.median(np.abs(x - np.median(x)))) if len(x) else None


def knee_angle(h, k, a):
    v1, v2 = h - k, a - k
    c = (v1 * v2).sum(-1) / (np.linalg.norm(v1, axis=-1) * np.linalg.norm(v2, axis=-1) + 1e-9)
    return np.degrees(np.arccos(np.clip(c, -1, 1)))


def strokes_from_gt(gt, gaps, t_lo, t_hi):
    ev = sorted((e['timeSec'], e['type']) for e in gt['events'])
    c = [t for t, ty in ev if ty == 'catch']
    f = [t for t, ty in ev if ty == 'finish']
    out = []
    for i, ct in enumerate(c[:-1]):
        fi = [x for x in f if ct < x < c[i + 1]]
        if not fi:
            continue
        a, b, n = ct, fi[0], c[i + 1]
        if a < t_lo or n > t_hi or any(g0 <= n and g1 >= a for g0, g1 in gaps):
            continue
        out.append((a, b, n))
    return out


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True)
    ap.add_argument('--landmarks', required=True)
    ap.add_argument('--person', type=int, default=0)
    ap.add_argument('--gt', required=True)
    ap.add_argument('--gap', default=None)
    ap.add_argument('--foot-click', default=None, help='x,y,t: pixel van de voetsteun in beeld op tijd t (fallback voor het anker)')
    ap.add_argument('--boat', default=None, help='pad naar <clip>-boat.npz (standaard out/py/hull)')
    ap.add_argument('--tag', default='')
    ap.add_argument('--smooth-s', type=float, default=0.0, help='gladstrijken (sigma, s) van de bootverplaatsing')
    ap.add_argument('--out', default=str(OUT))
    a = ap.parse_args()
    lm = blade.Landmarks(a.landmarks, person=a.person)
    B = np.load(a.boat or Path(a.out) / f'{a.clip}-boat.npz')
    gt = json.loads(Path(a.gt).read_text())
    gaps = [tuple(float(x) for x in a.gap.split(','))] if a.gap else []
    n = min(len(lm.t), len(B['t']))
    t = lm.t[:n]
    s, th, tx, ty = B['s'][:n], B['theta'][:n], B['tx'][:n], B['ty'][:n]
    ok = B['ok'][:n].copy()
    # offline: korte gaten (geen betrouwbare romp-meting) lineair interpoleren tussen de omringende metingen; de meting zelf blijft gemarkeerd
    idx = np.arange(n)
    for arr in (tx, ty):
        if ok.sum() > 2:
            arr[:] = np.interp(idx, idx[ok], arr[ok])
    if a.smooth_s > 0:
        tx[:] = gaussian_filter1d(tx, a.smooth_s * lm.fps)
        ty[:] = gaussian_filter1d(ty, a.smooth_s * lm.fps)
    names = ['sho', 'hip', 'knee', 'ank', 'foot', 'heel', 'wri', 'elb']
    img = {k: blade.fill(lm.xy(k))[:n] for k in names}
    vis = {k: lm.pts[k][:n, 2] for k in names}
    boat = {k: np.stack([hull.to_boat(img[k][i], s[i], th[i], np.array([tx[i], ty[i]])) for i in range(n)]) for k in names}
    Tb = float(np.median(np.linalg.norm(boat['sho'] - boat['hip'], axis=1)))  # romplengte in bootpixels
    d = lm.direction
    sigma = -d  # aandrijfrichting langs de boot (heup beweegt van de voeten af)
    fps = lm.fps
    # ---------- 'voor': heupgemiddelde-kader (2,4 s boxcar op de heup), zoals in de eerste segmentgrafiek
    win = int(round(2.4 * fps))
    ref = np.stack([uniform_filter1d(img['hip'][:, 0], win, mode='nearest'), uniform_filter1d(img['hip'][:, 1], win, mode='nearest')], 1)
    ank_img, ank_boat, conf = img['ank'], boat['ank'], (vis['ank'] >= 0.3) & ok
    before = (ank_img - ref)[conf] / Tb
    after = ank_boat[conf] / Tb
    spread = dict(n=int(conf.sum()), before_hipavg=dict(x=robust_std(before[:, 0]), y=robust_std(before[:, 1])),
                  after_hull=dict(x=robust_std(after[:, 0]), y=robust_std(after[:, 1])))
    # ---------- voetanker in bootcoördinaten
    if a.foot_click:
        x, y, tc = (float(v) for v in a.foot_click.split(','))
        i = int(np.argmin(abs(t - tc)))
        anchor = hull.to_boat(np.array([x, y]), s[i], th[i], np.array([tx[i], ty[i]]))
        anchor_src = 'klik'
    else:
        anchor = np.median(ank_boat[conf], axis=0)
        anchor_src = 'mediaan van zekere enkelmetingen (bootkader)'
    # lokaal anker: de bootketen kan over lange tijd afdrijven, dus de vaste voet is de mediaan van zekere enkelmetingen binnen +-4 s
    anchor_t = np.zeros((n, 2))
    cidx = np.flatnonzero(conf)
    for i in range(n):
        w = cidx[(abs(t[cidx] - t[i]) <= 4.0)]
        anchor_t[i] = np.median(ank_boat[w], axis=0) if len(w) >= 5 else anchor
    # ---------- slagen
    st = strokes_from_gt(gt, gaps, float(t[0]), float(t[-1]))
    X = {k: sigma * boat[k][:, 0] / Tb for k in names}   # langs de boot, + = aandrijfrichting, in T
    Xs = {k: gaussian_filter1d(X[k], 0.06 * fps) for k in names}
    ax = gaussian_filter1d(sigma * anchor_t[:, 0] / Tb, 0.5 * fps)
    legs = Xs['hip'] - ax
    trunk = Xs['sho'] - Xs['hip']
    arms = Xs['wri'] - Xs['sho']
    vel = {k: np.gradient(v, t) for k, v in (('legs', legs), ('trunk', trunk), ('arms', arms))}
    hip_travel, mono, drive_share, pk_d, pk_r = [], [], [], [], []
    ok_frac_all = []
    good = []
    knee_c, knee_f, kx_c, ank_f = [], [], [], []
    sp_b, sp_a = [], []
    knee_meas_c, knee_meas_f = [], []
    A_b = anchor
    for (c0, f0, c1) in st:
        i0, i1, i2 = (int(np.argmin(abs(t - v))) for v in (c0, f0, c1))
        if i1 - i0 < 5 or i2 - i1 < 5:
            continue
        okf = float(ok[i0:i2 + 1].mean())
        ok_frac_all.append(okf)
        near = lambda i: ok[max(0, i - 3):i + 4].any()
        if okf < 0.8 or not near(i0) or not near(i1):
            continue   # alleen slagen met een betrouwbare romp-meting (>= 80% van de frames, en rond catch en finish)
        good.append((c0, f0, c1))
        sl = slice(i0, i2 + 1)
        cm = conf[sl]
        if cm.sum() >= 8:
            b_ = (ank_img[sl] - ref[sl])[cm] / Tb
            a_ = ank_boat[sl][cm] / Tb
            sp_b.append([robust_std(b_[:, 0]), robust_std(b_[:, 1])])
            sp_a.append([robust_std(a_[:, 0]), robust_std(a_[:, 1])])
        hip_travel.append(float(Xs['hip'][i1] - Xs['hip'][i0]))
        vd = vel['legs'][i0:i1 + 1]
        mono.append(float((vd > 0).mean()))
        drive_share.append((f0 - c0) / (c1 - c0))
        pk_d.append([100 * (int(np.argmax(vel[k][i0:i1 + 1])) / max(i1 - i0, 1)) for k in ('legs', 'trunk', 'arms')])
        pk_r.append([100 * (int(np.argmin(vel[k][i1:i2 + 1])) / max(i2 - i1, 1)) for k in ('arms', 'trunk', 'legs')])
        for lst, i in ((knee_c, i0), (knee_f, i1)):
            lst.append(float(knee_angle(boat['hip'][i], boat['knee'][i], anchor_t[i])))
        kx_c.append(float(sigma * (boat['knee'][i0][0] - anchor_t[i0][0]) / Tb))
    # werkelijk kniehoek met de gemeten enkel (alleen waar zeker)
    res = dict(clip=a.clip, tag=a.tag, source=a.landmarks, person=a.person, direction=d, side=lm.side, torso_boat_px=Tb,                hull_ok_pct=float(100 * ok.mean()), strokes_total=len(st), strokes_good=len(good), stroke_ok_fraction_median=float(np.median(ok_frac_all)), median_inliers=float(np.median(B['inliers'][:n][B['inliers'][:n] > 0])),
               ankle_spread_T=spread, ankle_spread_per_stroke_T=dict(strokes=len(sp_b), before_hipavg=np.round(np.nanmedian(np.array(sp_b), axis=0), 3).tolist() if sp_b else None, after_hull=np.round(np.nanmedian(np.array(sp_a), axis=0), 3).tolist() if sp_a else None, note='[x,y], mediane over slagen van de robuuste standaarddeviatie binnen een slag'), anchor_boat_px=anchor.tolist(), anchor_source=anchor_src,
               hip_travel_T_per_drive=dict(median=float(np.median(hip_travel)), min=float(np.min(hip_travel)), max=float(np.max(hip_travel)), values=[round(v, 2) for v in hip_travel]),
               hip_drive_monotonic_fraction_median=float(np.median(mono)),
               knee_angle_deg=dict(catch_median=float(np.median(knee_c)), catch_iqr=float(np.subtract(*np.percentile(knee_c, [75, 25]))),
                                   finish_median=float(np.median(knee_f)), finish_iqr=float(np.subtract(*np.percentile(knee_f, [75, 25])))),
               knee_x_minus_anchor_at_catch_T=dict(median=float(np.median(kx_c)), iqr=float(np.subtract(*np.percentile(kx_c, [75, 25])))),
               segments=dict(drive_share_pct=100 * float(np.median(drive_share)),
                             peak_in_drive_pct_legs_trunk_arms=[round(float(np.median(np.array(pk_d)[:, k])), 0) for k in range(3)],
                             peak_in_recovery_pct_arms_trunk_legs=[round(float(np.median(np.array(pk_r)[:, k])), 0) for k in range(3)]))
    (Path(a.out) / f'{a.clip}{a.tag}-bootframe.json').write_text(json.dumps(res, indent=1))
    np.savez(Path(a.out) / f'{a.clip}{a.tag}-boatcoords.npz', t=t, **{f'{k}_boat': boat[k] for k in names}, anchor=anchor, anchor_t=anchor_t, Tb=Tb, tx=tx, ty=ty, ok=ok, legs=legs, trunk=trunk, arms=arms)
    print(json.dumps(res, indent=1))


if __name__ == '__main__':
    main()
