"""CLI v2: python -m roeipy.blade2cli --clip J07 --video .. --landmarks .. --events .. --t1 14 [--pin-click X,Y,T] [--no-marker]
Leest ronde-1-resultaten (<out>/v1/<clip>-track.npz) voor de dolschatting."""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path

import numpy as np

from . import blade, blade2, bladerender

OUT = Path('/app/eval/out/py/blade')


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True)
    ap.add_argument('--video', required=True)
    ap.add_argument('--landmarks', required=True)
    ap.add_argument('--events', default=None)
    ap.add_argument('--t0', type=float, default=0.0)
    ap.add_argument('--t1', type=float, default=14.0)
    ap.add_argument('--pin-click', default=None, help='X,Y,T: klik op de dol (pixels) in het frame op tijd T')
    ap.add_argument('--no-marker', action='store_true')
    ap.add_argument('--no-render', action='store_true')
    ap.add_argument('--v1-dir', default=str(OUT / 'v1'))
    ap.add_argument('--out', default=str(OUT))
    a = ap.parse_args()
    out = Path(a.out)
    lm = blade.Landmarks(a.landmarks)
    z = np.load(Path(a.v1_dir) / f'{a.clip}-track.npz')
    v1 = dict(ok=z['ok'], score=z['score'], hand=z['hand'], tip=z['tip'], centre=z['centre'])
    click = tuple(float(x) for x in a.pin_click.split(',')) if a.pin_click else None
    t_start = time.time()
    R = blade2.run_v2(a.video, lm, v1, a.t0, a.t1, click)
    t_run = time.time() - t_start
    sel = (lm.t >= a.t0) & (lm.t <= a.t1) & R['ok']
    nfr = int(sel.sum())
    jit = dict(v1_window_centre=blade2.jitter(v1['centre'], sel & np.isfinite(v1['centre'][:, 0])),
               v2_window_centre=blade2.jitter(R['win_c'], sel),
               v1_blade_marker=blade2.jitter(v1['tip'], sel & v1['ok']) if (sel & v1['ok']).sum() > 2 else None,
               v1_blade_marker_smoothed=blade2.jitter(v1['centre'], sel),
               v2_blade_marker=blade2.jitter(R['marker'], sel))
    events = bladerender.load_events(a.events, a.t1)
    meta = {} if a.no_render else blade2.render_v2(a.video, lm, R, events, out / f'{a.clip}-blade.mp4', a.t0, a.t1, out / 'sheets', a.clip, marker=not a.no_marker)
    stats = dict(clip=a.clip, frames=nfr, pin_rel_px=R['p'].tolist(), pin=R['pin_info'], torso_px=float(np.nanmedian(R['torso'])),
                 window_T_wide=float(R['win_w'] / np.nanmedian(R['torso'])), window_px=[R['win_w'], R['win_h']], rel_range=R['rel_range'],
                 shaft_score_thr=R['score_thr'], rejected_angle_jumps=R['rej_a'], rejected_length_jumps=R['rej_e'],
                 jitter=jit, v2_ms_per_frame=1000 * t_run / max(nfr, 1), samples=meta)
    (out / f'{a.clip}-blade-v2.json').write_text(json.dumps(stats, indent=1, default=float))
    np.savez(out / f'{a.clip}-track-v2.npz', t=lm.t, marker=R['marker'], pin=R['pin'], win_c=R['win_c'], th=R['th'], e=R['e'], ok=R['ok'], torso=R['torso'], hand=R['hand'], meas_sc=R['meas_sc'], meas_e=R['meas_e'], meas_th=R['meas_th'])
    print(json.dumps({k: v for k, v in stats.items() if k != 'samples'}, indent=1, default=float))


if __name__ == '__main__':
    main()
