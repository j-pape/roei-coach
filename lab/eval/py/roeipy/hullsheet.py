"""Contactblad: gevolgde romppunten (groen), het bootanker (rood kruis: vaste voetpositie in bootcoördinaten teruggerekend naar het beeld) en de bootas.
python -m roeipy.hullsheet --clip J07 --video .. --landmarks .. [--person k] --times 1.2,2.1,3.6,4.5 --t1 6"""
from __future__ import annotations
import argparse
from pathlib import Path
import cv2, numpy as np
from . import blade, hull

OUT = Path('/app/eval/out/py/hull')

def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True); ap.add_argument('--video', required=True); ap.add_argument('--landmarks', required=True)
    ap.add_argument('--person', type=int, default=0); ap.add_argument('--times', required=True); ap.add_argument('--t1', type=float, default=10.0)
    ap.add_argument('--out', default=str(OUT)); ap.add_argument('--tag', default='')
    a = ap.parse_args()
    lm = blade.Landmarks(a.landmarks, person=a.person)
    ts = [float(x) for x in a.times.split(',')]
    frames = [int(round(t * lm.fps)) for t in ts]
    R = hull.track_hull(a.video, lm, 0, a.t1, dbg_frames=frames, log=lambda *x: None)
    bc = np.load(Path(a.out) / f'{a.clip}{a.tag}-boatcoords.npz')
    Hp = blade.fill(lm.xy('hip'))
    tiles = []
    for i, t in zip(frames, ts):
        if i not in R['_dbg']:
            continue
        v, cur = R['_dbg'][i]
        tx, ty = bc['tx'][i], bc['ty'][i]
        anchor_img = hull.from_boat(bc['anchor_t'][i], 1.0, 0.0, np.array([tx, ty]))
        ax, ay = int(anchor_img[0]), int(anchor_img[1])
        cv2.line(v, (ax - 600, ay), (ax + 600, ay), (0, 200, 255), 1)
        cv2.drawMarker(v, (ax, ay), (0, 0, 255), cv2.MARKER_CROSS, 18, 2)
        for k in ('ank', 'foot'):
            p = blade.fill(lm.xy(k))[i]
            cv2.circle(v, (int(p[0]), int(p[1])), 5, (255, 120, 0), 1)
        x0, y0 = int(Hp[i][0] - 330), int(Hp[i][1] - 120)
        c = v[max(0, y0):y0 + 260, max(0, x0):x0 + 660].copy()
        flag = 'ok' if R['ok'][i] else 'GAT'
        cv2.putText(c, f'{a.clip} t={t:.2f} tx={tx:.0f} [{flag}]', (6, 16), cv2.FONT_HERSHEY_SIMPLEX, 0.5, (0, 255, 255), 1)
        tiles.append(c)
    cols = 2
    rows = [np.hstack(tiles[k:k + cols]) for k in range(0, len(tiles) - len(tiles) % cols, cols)]
    cv2.imwrite(str(Path(a.out) / f'{a.clip}{a.tag}-hullsheet.png'), np.vstack(rows))

if __name__ == '__main__':
    main()
