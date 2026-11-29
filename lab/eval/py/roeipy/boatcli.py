"""python -m roeipy.boatcli --clip J07 --video .. --landmarks .. [--person k] --t1 25.5 [--use hull,rigger,pin]  -> out/py/hull/<clip><tag>-boat.json/.npz
Het pin-schatter gebruikt de riemlijnen van ronde 1 (out/py/blade/v1/<clip>-track.npz), indien aanwezig."""
from __future__ import annotations
import argparse, time
from pathlib import Path
import numpy as np
from . import blade, boat

OUT = Path('/app/eval/out/py/hull')

def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True); ap.add_argument('--video', required=True); ap.add_argument('--landmarks', required=True)
    ap.add_argument('--person', type=int, default=0); ap.add_argument('--t0', type=float, default=0.0); ap.add_argument('--t1', type=float, default=26.0)
    ap.add_argument('--use', default='hull,rigger,pin,marker'); ap.add_argument('--tag', default=''); ap.add_argument('--out', default=str(OUT))
    ap.add_argument('--v1', default=None)
    a = ap.parse_args()
    lm = blade.Landmarks(a.landmarks, person=a.person)
    v1p = Path(a.v1 or f'/app/eval/out/py/blade/v1/{a.clip}-track.npz')
    v1 = None
    if v1p.exists():
        z = np.load(v1p); v1 = dict(ok=z['ok'], score=z['score'], hand=z['hand'], tip=z['tip'])
    t = time.time()
    R = boat.track_boat(a.video, lm, v1, a.t0, a.t1, use=tuple(a.use.split(',')))
    nfr = int((R['t'] <= a.t1).sum())
    fz = R['fused']
    srcs = {}
    for s in fz['source'][R['first']:nfr]:
        srcs[s] = srcs.get(s, 0) + 1
    print('ms/frame', round(1000 * (time.time() - t) / max(nfr, 1), 1), 'ok%', round(100 * fz['ok'][R['first']:nfr].mean(), 1), 'sources', {k: round(100 * v / (nfr - R['first']), 1) for k, v in sorted(srcs.items(), key=lambda x: -x[1])})
    out = Path(a.out); out.mkdir(parents=True, exist_ok=True)
    boat.save_json(out / f'{a.clip}{a.tag}-boat.json', a.clip, R, lm.fps, a.t0, a.t1, Path(a.video).name)
    n = len(R['t'])
    flat = dict(t=R['t'], s=np.ones(n), theta=np.zeros(n), tx=fz['tx'], ty=fz['ty'], inliers=np.maximum(R['est']['hull']['n'], R['est']['rigger']['n']), ok=fz['ok'], first=np.array(R['first']), torso_img=R['torso_img'])
    for k in boat.NAMES:
        for f in ('tx', 'ty', 'conf'):
            flat[f'{k}_{f}'] = R['est'][k][f]
    np.savez(out / f'{a.clip}{a.tag}-boat.npz', **flat)

if __name__ == '__main__':
    main()
