"""Blad-in/uit-water-signaal en events uit <out>/<clip>-oar.npz, plus scoring tegen de coach-marks.
python -m roeipy.bladeevents --clip J07 --gt <groundtruth.json> [--gap 9.7,17.2] [--shift-ms 0]"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import numpy as np

from . import blade

OUT = Path('/app/eval/out/py/blade')


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument('--clip', required=True)
    ap.add_argument('--gt', required=True)
    ap.add_argument('--gap', default=None, help='a,b: niet-geannoteerd bereik (s)')
    ap.add_argument('--landmarks', required=True)
    ap.add_argument('--out', default=str(OUT))
    a = ap.parse_args()
    z = np.load(Path(a.out) / f'{a.clip}-oar.npz')
    lm = blade.Landmarks(a.landmarks)
    gt = json.loads(Path(a.gt).read_text())
    gaps = [tuple(float(x) for x in a.gap.split(','))] if a.gap else []
    d, s, norm = blade.depth_signal(z['marker'], z['pin'], z['torso'], z['t'], z['ok'])
    ev = blade.detect_events(z['t'], s)
    ev_a_c, ev_a_f = blade.angle_events(z['t'], z['th'], lm.direction)
    ev_h = blade.refine_with_depth(ev_a_c + ev_a_f, z['t'], s)
    sc_h = blade.score_events(ev_h, gt, gaps=gaps)
    sc = blade.score_events(ev, gt, gaps=gaps)
    sc_a = blade.score_events(ev_a_c + ev_a_f, gt, gaps=gaps)
    res = dict(clip=a.clip, signal=dict(norm=norm, fps=30.0), events=ev_h, events_depth_only=ev, events_hybrid=ev_h, events_angle=ev_a_c + ev_a_f, score_depth=sc, score_angle=sc_a, score_hybrid=sc_h)
    (Path(a.out) / f'{a.clip}-bladesignal.json').write_text(json.dumps(res, indent=1))
    np.savez(Path(a.out) / f'{a.clip}-signal.npz', t=z['t'], depth=d, s=s)
    print(json.dumps(dict(clip=a.clip, norm=norm, n_events=len(ev), depth=sc, angle=sc_a, hybrid=sc_h), indent=1))


if __name__ == '__main__':
    main()
