"""python -m roeipy.hullcli --clip J07 --video .. --landmarks .. --t1 25.5  -> out/py/hull/<clip>-boat.json"""
from __future__ import annotations
import argparse, time
from pathlib import Path
import numpy as np
from . import blade, hull

OUT = Path('/app/eval/out/py/hull')

def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True); ap.add_argument('--video', required=True); ap.add_argument('--landmarks', required=True)
    ap.add_argument('--t0', type=float, default=0.0); ap.add_argument('--t1', type=float, default=26.0); ap.add_argument('--out', default=str(OUT)); ap.add_argument('--person', type=int, default=0); ap.add_argument('--lower-body-only', action='store_true'); ap.add_argument('--struct', action='store_true'); ap.add_argument('--quality', type=float, default=0.004); ap.add_argument('--min-eig', type=float, default=1e-4); ap.add_argument('--margin', type=float, default=0.45); ap.add_argument('--tag', default=''); ap.add_argument('--mode', default='translation', choices=['translation','similarity'])
    a = ap.parse_args()
    lm = blade.Landmarks(a.landmarks, person=a.person)
    t = time.time()
    R = hull.track_hull(a.video, lm, a.t0, a.t1, mode=a.mode, lower_body_only=a.lower_body_only, struct=a.struct, quality=a.quality, min_eig=a.min_eig, margin=a.margin)
    nfr = int((R['t'] <= a.t1).sum())
    print('ms/frame', 1000 * (time.time() - t) / max(nfr, 1), 'ok%', 100 * R['ok'][R['t'] <= a.t1].mean(), 'median inliers', np.median(R['inliers'][R['inliers'] > 0]))
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    hull.save_transform_json(out / f'{a.clip}{a.tag}-boat.json', a.clip, R, lm.fps, a.t0, a.t1, Path(a.video).name)
    np.savez(out / f'{a.clip}{a.tag}-boat.npz', **{k: v for k, v in R.items() if isinstance(v, np.ndarray)})

if __name__ == '__main__':
    main()
