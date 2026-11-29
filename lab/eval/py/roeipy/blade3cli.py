"""Alleen de rekenstap van het oarmodel (zonder video): schrijft <out>/<clip>-oar.npz."""
from __future__ import annotations
import argparse, time
from pathlib import Path
import numpy as np
from . import blade, blade2

OUT = Path('/app/eval/out/py/blade')

def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True); ap.add_argument('--video', required=True); ap.add_argument('--landmarks', required=True)
    ap.add_argument('--t0', type=float, default=0.0); ap.add_argument('--t1', type=float, default=14.0)
    ap.add_argument('--pin-click', default=None); ap.add_argument('--v1-dir', default=str(OUT / 'v1')); ap.add_argument('--out', default=str(OUT))
    a = ap.parse_args()
    lm = blade.Landmarks(a.landmarks)
    z = np.load(Path(a.v1_dir) / f'{a.clip}-track.npz')
    v1 = dict(ok=z['ok'], score=z['score'], hand=z['hand'], tip=z['tip'], centre=z['centre'])
    click = tuple(float(x) for x in a.pin_click.split(',')) if a.pin_click else None
    t = time.time()
    R = blade2.run_v3(a.video, lm, v1, a.t0, a.t1, click)
    print('ms/frame', 1000 * (time.time() - t) / max(1, int(R['ok'].sum())), R['pin_info'], R['p'])
    np.savez(Path(a.out) / f'{a.clip}-oar.npz', **{k: v for k, v in R.items() if isinstance(v, np.ndarray)})

if __name__ == '__main__':
    main()
