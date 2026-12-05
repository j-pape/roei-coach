#!/usr/bin/env python3
"""Haalt uit de golden-bestanden (J06, rapport van de eigen rekenkern) de reeksen die de animaties nodig hebben.
Alles is echte uitvoer van de app-kern op J06 (coach-scenario): handpositie, snelheden van benen/rug/armen, haalmarkeringen, O-diagram en het skelet."""
import json, sys
src = '/home/developer/projects/roei-coach/android/core/src/test/resources/golden/'
d = json.load(open(src + 'J06.json')); c = json.load(open(src + 'J06-crew.json'))
e = d['expected']; sc = e['scenarios']['coach']
r = lambda v, n=4: None if v is None else round(v, n)
def lm(flat): return [[r(flat[i * 3], 4), r(flat[i * 3 + 1], 4), r(flat[i * 3 + 2], 2)] for i in range(33)] if flat else None
frames = d['input']['frames']
out = {
  'fps': 30, 'n': len(frames), 'width': d['video']['width'], 'height': d['video']['height'],
  'side': e['tracks'][0]['side'], 'direction': e['tracks'][0]['direction'],
  'slag': [lm(f['persons'][0]) if f['persons'] else None for f in frames],
  'boeg': [lm(f['p']) if f['p'] else None for f in c['bow']['frames']],
  'boat': [f['boat'][:2] if f['boat'] else None for f in frames],
  'hand': [r(v) for v in e['tracks'][0]['signals']['handPosition']],
  'knee': [r(v, 1) for v in e['tracks'][0]['signals']['kneeAngleDeg']],
  'elbow': [r(v, 1) for v in e['tracks'][0]['signals']['elbowAngleDeg']],
  'detCatch': [r(x['t'], 3) for x in e['strokes']['hand']['catches']],
  'detFinish': [r(x['t'], 3) for x in e['strokes']['hand']['finishes']],
  'coachCycles': [[r(x['catchSec'], 3), r(x['finishSec'], 3), r(x['nextCatchSec'], 3)] for x in sc['cycles']],
  'legs': [r(v) for v in sc['series']['legs']], 'trunk': [r(v) for v in sc['series']['trunk']],
  'arms': [r(v) for v in sc['series']['arms']], 'handle': [r(v) for v in sc['series']['handle']],
  'od': {ph: {k: [r(v, 3) for v in sc['kpiSummary']['odiagram'][ph][k]] for k in ('handle', 'legs', 'trunk', 'arms', 'rest')} for ph in ('drive', 'recovery')},
}
json.dump(out, open(sys.argv[1], 'w'), separators=(',', ':'))
print('ok', len(out['hand']), out['side'], out['direction'], len(out['coachCycles']), 'cycles')
