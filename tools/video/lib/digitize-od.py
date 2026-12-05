#!/usr/bin/env python3
"""Leest de O-diagramcurven af uit een schermafdruk van de app (de echte weergave van het gemiddelde van 5 halen) en zet ze in de animatiedata.
De golden-curven zijn van de coach-scenario's (andere keerpunten) en sluiten niet zoals de app het toont; de schermafdruk is dus de betere bron voor de uitleg."""
import sys, json
import numpy as np
from PIL import Image
img = np.array(Image.open(sys.argv[1]).convert('RGB')).astype(int)
data = json.load(open(sys.argv[2]))
X0, X1 = 163, 985; Y8, Y6 = 1337, 2097
def val(y): return 8 - (y - Y8) * 14 / (Y6 - Y8)
Y0 = int(round(Y8 + 8 * (Y6 - Y8) / 14))
cols = {'handle': (17, 17, 17), 'legs': (42, 125, 230), 'trunk': (242, 153, 74), 'arms': (235, 87, 87), 'rest': (170, 175, 184)}
tol = {'handle': 45, 'legs': 60, 'trunk': 50, 'arms': 50, 'rest': 22}
sub = img[Y8:Y6 + 1]
res = {'drive': {}, 'recovery': {}}
for k, c in cols.items():
    d = np.abs(sub - np.array(c)).sum(2) < tol[k]
    up, dn = [], []
    for g in range(101):
        x = int(round(X0 + (X1 - X0) * g / 100))
        xs = slice(max(X0, x - 1), min(X1, x + 1) + 1)
        ys = np.where(d[:, xs].any(1))[0] + Y8
        u = ys[ys < Y0 - 3]; l = ys[ys > Y0 + 3]
        a1 = val(np.median(u)) if len(u) else None; a2 = val(np.median(l)) if len(l) else None
        if k == 'rest': a1 = a1 if a1 is not None and 0 < a1 < 3 else None; a2 = a2 if a2 is not None and -3 < a2 < 0 else None
        up.append(a1); dn.append(a2)
    def fill(a):
        a = np.array([np.nan if v is None else v for v in a], float); i = np.arange(len(a)); m = ~np.isnan(a)
        if m.sum() < 5: return [0.0] * len(a)
        return [round(float(v), 3) for v in np.interp(i, i[m], a[m])]
    res['drive'][k] = fill(up); res['recovery'][k] = fill(dn)
# naden: ver rondom 0% en 100% sluit de lus op nul
for ph in res:
    for k in res[ph]:
        a = res[ph][k]; a[0] = a[0] * 0.5; a[100] = a[100] * 0.5
data['od'] = res; data['odSource'] = 'schermafdruk app (gemiddelde van 5 halen, J06)'
json.dump(data, open(sys.argv[2], 'w'), separators=(',', ':'))
print({k: (round(max(v), 2), round(min(res['recovery'][k]), 2)) for k, v in res['drive'].items()})
