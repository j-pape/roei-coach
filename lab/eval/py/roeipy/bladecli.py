"""CLI: python -m roeipy.bladecli --clip J07 --video <mp4> --landmarks <roei.json> [--events <groundtruth.json>] --t1 14"""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path

import numpy as np

from . import blade, bladerender

OUT = Path('/app/eval/out/py/blade')
CAL = Path(__file__).resolve().parent.parent / 'blade-cal'


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True)
    ap.add_argument('--video', required=True)
    ap.add_argument('--landmarks', required=True)
    ap.add_argument('--events', default=None)
    ap.add_argument('--t0', type=float, default=0.0)
    ap.add_argument('--t1', type=float, default=14.0)
    ap.add_argument('--anchor', default='foot')
    ap.add_argument('--gate', type=float, default=3.0, help='poort rond de voorspelling in romplengtes (0 = uit)')
    ap.add_argument('--out', default=str(OUT))
    ap.add_argument('--beta', type=float, default=0.0, help='hybride: aandeel van de voorspelde lengte (0 = zuiver visueel)')
    ap.add_argument('--npz-dir', default=None)
    ap.add_argument('--no-render', action='store_true')
    ap.add_argument('--render-only', action='store_true', help='alleen de video en platen opnieuw uit <clip>-track.npz')
    a = ap.parse_args()
    out = Path(a.out)
    out.mkdir(parents=True, exist_ok=True)
    CAL.mkdir(exist_ok=True)
    lm = blade.Landmarks(a.landmarks)
    cal0 = blade.load_cal(CAL / f'{a.clip}.json')
    if a.render_only:
        z = np.load(Path(a.npz_dir or out) / f'{a.clip}-track.npz')
        cal = blade.load_cal(CAL / f'{a.clip}.json')
        pr = blade.predict(lm, cal, anchor=a.anchor)
        tr = blade.Track(z['t'], z['hand'], pr.blade, z['tip'], z['ok'], z['score'], np.full(len(z['t']), np.nan), torso=pr.torso)
        blade.finalize_centres(tr, beta=a.beta)
        events = bladerender.load_events(a.events, a.t1)
        bladerender.render(a.video, lm, tr, events, out / f'{a.clip}-blade.mp4', a.t0, a.t1, out / 'sheets', a.clip)
        return
    t_start = time.time()
    tr = blade.run_sequence(a.video, lm, cal0, a.t0, a.t1, anchor=a.anchor)
    cal = blade.calibrate(lm, tr, cal0, anchor=a.anchor)
    blade.save_cal(CAL / f'{a.clip}.json', cal)
    tr_free = tr  # eerste ronde zonder poort (voor de statistiek)
    if a.gate > 0:  # tweede ronde: alleen schachten waarvan het uiteinde binnen gate x romplengte van de gekalibreerde voorspelling ligt
        tr = blade.run_sequence(a.video, lm, cal, a.t0, a.t1, anchor=a.anchor, gate_T=a.gate)
    t_vis = (time.time() - t_start) / (2 if a.gate > 0 else 1)
    pr = blade.predict(lm, cal, anchor=a.anchor)
    tr.prior = pr.blade
    blade.finalize_centres(tr)
    events = bladerender.load_events(a.events, a.t1)
    meta = {} if a.no_render else bladerender.render(a.video, lm, tr, events, out / f'{a.clip}-blade.mp4', a.t0, a.t1, out / 'sheets', a.clip)
    sel = (lm.t >= a.t0) & (lm.t <= a.t1)
    nfr = int(sel.sum())
    stats = dict(clip=a.clip, frames=nfr, t0=a.t0, t1=a.t1, landmarks=lm.model, side=lm.side, direction=lm.direction,
                 vision_ok_pct=float(100 * tr.ok[sel].mean()), mean_score_ok=float(tr.score[tr.ok].mean()) if tr.ok.any() else None,
                 src_pct={s: float(100 * np.mean([x == s for x in np.array(tr.src, object)[sel]])) for s in ('vision', 'held', 'prior')},
                 vision_ms_per_frame=1000 * t_vis / max(nfr, 1), cal=cal.__dict__, cal_initial=cal0.__dict__, torso_px=float(np.nanmedian(tr.torso)),
                 free_vision_ok_pct=float(100 * tr_free.ok[sel].mean()), prior_vs_vision_px_median=float(np.nanmedian(np.linalg.norm(tr.prior[tr.ok] - tr.tip[tr.ok], axis=1))) if tr.ok.any() else None,
                 samples=meta)
    (out / f'{a.clip}-blade.json').write_text(json.dumps(stats, indent=1, default=float))
    np.savez(out / f'{a.clip}-track.npz', t=tr.t, tip=tr.tip, ok=tr.ok, score=tr.score, prior=tr.prior, centre=tr.centre, hand=tr.hand)
    print(json.dumps({k: v for k, v in stats.items() if k != 'samples'}, indent=1, default=float))


if __name__ == '__main__':
    main()
