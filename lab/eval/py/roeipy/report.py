"""Bouwt lab/eval/out/py/report.md uit de per-clip statistiek (out/py/stats/*.json) en de MediaPipe-JSON's (out/json/)."""
from __future__ import annotations

import json
from collections import defaultdict
from pathlib import Path

import numpy as np

from . import clips as C

MODES = ['rtmpose-body7', 'rtmpose-halpe26', 'vitpose-b']
SHORT = {'rtmpose-body7': 'body7', 'rtmpose-halpe26': 'halpe26', 'vitpose-b': 'vitpose-b'}
GROUPS = ['shoulder', 'elbow', 'wrist', 'hip', 'knee', 'ankle', 'foot']
MP_DIR = C.APP / 'eval' / 'out' / 'json'
SIDE_IDX = {'left': (11, 13, 15, 23, 25, 27, 29, 31), 'right': (12, 14, 16, 24, 26, 28, 30, 32)}


def f0(x):
    return '–' if x is None else f'{x:.0f}'


def f2(x):
    return '–' if x is None else f'{x:.2f}'


def mp_metrics(cid: str, mode: str, n_cap: int | None = None) -> dict | None:
    p = MP_DIR / f'{cid}-{mode}.roei.json'
    if not p.exists():
        return None
    d = json.loads(p.read_text())
    fr = d['frames']
    if n_cap:
        fr = fr[:n_cap]
    n = len(fr)
    side = d['tracks'][0]['side'] if d['tracks'] else 'right'
    present = valid = 0
    vis = defaultdict(list)
    for f in fr:
        if not f['persons']:
            continue
        pose = f['persons'][0]['raw']
        present += 1
        ok = False
        for sd in ('left', 'right'):
            sh, el, wr, hi, kn, an, he, fo = SIDE_IDX[sd]
            if pose[sh][3] >= 0.3 and pose[hi][3] >= 0.3 and pose[kn][3] >= 0.3:
                ok = True
        valid += ok
        sh, el, wr, hi, kn, an, he, fo = SIDE_IDX[side]
        for g, i in zip(GROUPS, (sh, el, wr, hi, kn, an)):
            vis[g].append(pose[i][3])
        vis['foot'].append((pose[he][3] + pose[fo][3]) / 2)
    return dict(valid_pct=100 * valid / max(n, 1), present_pct=100 * present / max(n, 1),
                group_mean={g: (float(np.mean(v)) if v else None) for g, v in ((g, vis[g]) for g in GROUPS)})


def first_n_metrics(cid: str, mode: str, n: int) -> dict | None:
    from .pipeline import pose_metrics
    p = C.OUT / 'raw' / f'{cid}-{mode}.raw.json'
    if not p.exists():
        return None
    raw = json.loads(p.read_text())
    slot0 = []
    for f in raw['frames'][:n]:
        e = next((x for x in f['persons'] if x['slot'] == 0 and x.get('mp33')), None)
        slot0.append(e['mp33'] if e else None)
    return pose_metrics(slot0, n)


def load_stats() -> dict[str, dict]:
    out = {}
    for p in sorted((C.OUT / 'stats').glob('*.json')):
        s = json.loads(p.read_text())
        if s['group'] == 'manifest' and s['file'].startswith('coaches/'):
            continue  # J01-J09 staan inmiddels ook in manifest.json en zijn dezelfde video's als n01-n09 (zelfde uitkomst)
        out[s['id']] = s
    return out


def table(headers: list[str], rows: list[list]) -> str:
    l = ['| ' + ' | '.join(headers) + ' |', '|' + '|'.join(['---'] * len(headers)) + '|']
    l += ['| ' + ' | '.join(str(c) for c in r) + ' |' for r in rows]
    return '\n'.join(l) + '\n'


def order_key(cid: str):
    return (0 if cid[0].isdigit() and '-' not in cid else 1, cid)


def build() -> None:
    st = load_stats()
    meta = {c.id: c for c in C.all_clips(True)}
    L: list[str] = []
    ids = sorted(st, key=order_key)
    groups = {g: [i for i in ids if st[i]['group'] == g] for g in ('manifest', 'coach', 'native', 'sweep', 'wa')}
    modes = [m for m in MODES if any(m in st[i]['modes'] for i in ids)]
    L.append('# Modelvergelijking: persoonsdetector + top-down pose (fase 1c-B)\n')
    L.append('Gegenereerd door `lab/eval/py` (`python -m roeipy.run`). Alle cijfers komen uit `lab/eval/out/py/stats/*.json` en de JSON-exports in '
             '`lab/eval/out/py/json/`; de MediaPipe-kolommen komen uit `lab/eval/out/json/` (zelfde definitie, zie hieronder).\n')
    any_s = st[ids[0]]
    L.append('## Opzet\n')
    L.append('- Analyseraster 30 fps (frame i = t i/30 + 3 ms, laatste bronframe met pts <= t), volledige resolutie.\n'
             '- Detector: RTMDet-m 640 (rtmlib, ONNX Runtime, CPU, `coco-obj365-person`), elk 6e frame = 5 Hz (daartussen voorspelt de tracker; de pose draait op elk frame); '
             'bij `far`/`mid` clips alleen tegels (2x1, 20% overlap; 2x2 was te duur op deze CPU), bij `close`/onbekend het hele beeld. ByteTrack-achtige tracker (IoU, constante snelheid).\n'
             '- Pose: RTMPose-m body7 (17 COCO-punten), RTMPose-m halpe26 (26 punten, hiel en tenen), ViTPose-B COCO (bovengrens, alleen eerste '
             f'{int(3)} s, alleen de 3 sterkste kaders per frame, en alleen een deel van de clips: zie kolom `frames`). Uitsnede van het volledige-resolutiebeeld, kader x 1.25.\n'
             '- Weerspiegelingen: kaders onder een ander kader met vergelijkbare grootte en horizontale overlap worden niet gebruikt; poses met het hoofd onder de heupen worden verworpen.\n'
             '- Analysebereik: de eerste 5 s per clip (17 en 21: 8 s) (CPU-budget; de analyse in de browser-harnas gebruikt de hele clip, dus aantallen halen zijn niet vergelijkbaar).\n'
             '- **Geldige pose** = in een frame bestaat een zijde waarvan schouder, heup en knie allemaal score >= 0.3 hebben, voor persoon 0 (de roeier), '
             'als % van alle rasterframes. RTMPose/ViTPose-scores (SimCC/heatmap-maximum) en MediaPipe-`visibility` zijn **niet op dezelfde schaal**; '
             'de 0.3-drempel is dus geen eerlijke vergelijking van betrouwbaarheid, alleen van aanwezigheid. De PCK-meting (later) is de echte vergelijking.\n'
             '- Gemiddelde score per gewrichtsgroep: gekozen zijde (hoogste gemiddelde), over frames waarin persoon 0 aanwezig is. `foot` = hiel + voorvoet (alleen halpe26 en MediaPipe).\n'
             '- Looptijd: ms per frame op CPU (8 cores gedeeld met andere processen, 3 workers x 2-3 threads); `det` = detector + tracker (gedeeld door alle modi), `pose` per modus.\n')
    # ---------- samenvatting tegenover MediaPipe ----------
    L.append('## Samenvatting tegenover MediaPipe (zijaanzicht-clips uit manifest.json)\n')
    rows = []
    agg = defaultdict(lambda: defaultdict(list))
    for i in groups['manifest']:
        s = st[i]
        dist = s['distance']
        entries = {'mp-full': mp_metrics(i, 'full', s['frames']), 'mp-roi': mp_metrics(i, 'roi', s['frames'])}
        for m in modes:
            if m in s['modes']:
                entries[SHORT[m]] = s['modes'][m]
        for k, v in entries.items():
            if v:
                agg[dist][k].append(v['valid_pct'])
                agg['alle'][k].append(v['valid_pct'])
    keys = ['mp-full', 'mp-roi'] + [SHORT[m] for m in modes]
    for dist in ('close', 'mid', 'far', 'alle'):
        if dist in agg:
            rows.append([dist, len(agg[dist]['mp-full'])] + [f0(float(np.mean(agg[dist][k]))) if agg[dist][k] else '–' for k in keys])
    L.append('Gemiddeld % geldige poses (persoon 0) over de clips per afstandsklasse. Let op: ViTPose-B draait op een deel van de clips en de eerste 3 s; het gemiddelde is dan over minder clips.\n')
    L.append(table(['afstand', '#clips'] + keys, rows))
    # ---------- ViTPose eerlijk vergeleken ----------
    vit_ids = [i for i in ids if 'vitpose-b' in st[i]['modes'] and not i.startswith('31-h')]
    if vit_ids:
        L.append('### ViTPose-B tegenover de rest, op precies dezelfde frames\n')
        L.append('Alle modi over dezelfde eerste N frames (N = de ViTPose-lengte; ViTPose draait op de 3 sterkste kaders per frame). Geldig % en gemiddelde score van persoon 0 (gekozen zijde).\n')
        rows = []
        for i in vit_ids:
            n = st[i]['modes']['vitpose-b']['frames_analysed']
            ents = [('MediaPipe full', mp_metrics(i, 'full', n)), ('MediaPipe roi', mp_metrics(i, 'roi', n))] if i in {c.id for c in C.manifest_clips()} else []
            ents += [(SHORT[m], first_n_metrics(i, m, n)) for m in modes]
            first = True
            for name, v in ents:
                if not v:
                    continue
                rows.append([i if first else '', n if first else '', name, f0(v['valid_pct'])] + [f2(v['group_mean'][g]) for g in ('wrist', 'elbow', 'knee', 'ankle', 'foot')])
                first = False
        L.append(table(['clip', 'N', 'modus', 'geldig %', 'pols', 'elleboog', 'knie', 'enkel', 'voet'], rows))
    # ---------- per groep gemiddeld ----------
    L.append('### RTMPose-modi per clipgroep (gemiddelde over clips)\n')
    rows = []
    for g, title in (('manifest', 'WhatsApp (manifest)'), ('coach', 'coach (a1-a3, j1-j2)'), ('native', 'native 1080p (n01-n09)'), ('wa', 'WhatsApp-sim van n06/n07'), ('sweep', 'groottereeks')):
        for m in modes:
            if m == 'vitpose-b':
                continue
            vs = [st[i]['modes'][m] for i in groups[g] if m in st[i]['modes']]
            if vs:
                rows.append([title, SHORT[m], len(vs), f0(np.mean([v['valid_pct'] for v in vs]))] +
                            [f2(np.mean([v['group_mean'][k] for v in vs if v['group_mean'][k] is not None])) if any(v['group_mean'][k] is not None for v in vs) else '–' for k in ('wrist', 'knee', 'ankle', 'foot')] +
                            [f0(np.mean([v['total_ms'] for v in vs]))])
    L.append(table(['groep', 'modus', '#clips', 'geldig %', 'pols', 'knie', 'enkel', 'voet', 'ms/frame'], rows))
    L.append('Let op: het plafond van ~96% komt doordat een track pas na twee detectierondes (ca. 12 frames bij detectie elke 6e frame) bevestigd is; de eerste frames van elke clip hebben dus nooit een pose.\n')
    # ---------- per groep ----------
    def per_group(title: str, gid: list[str], with_mp: bool):
        if not gid:
            return
        L.append(f'## {title}\n')
        hdr = ['clip', 'boot', 'afst.', 'roeier px', 'modus', 'frames', 'aanwezig %', 'geldig %'] + GROUPS + ['tracks stabiel/totaal', 'det ms', 'pose ms', 'totaal ms']
        rows = []
        for i in gid:
            s = st[i]
            rh = s['rower_box_h_median']
            first = True
            if with_mp:
                for mm in ('full', 'roi'):
                    r = mp_metrics(i, mm, s['frames'])
                    if r:
                        rows.append([i if first else '', s['boat'] if first else '', s['distance'] if first else '', f0(rh) if first else '', f'MediaPipe {mm}', s['frames'],
                                     f0(r['present_pct']), f0(r['valid_pct'])] + [f2(r['group_mean'][g]) for g in GROUPS] + ['', '', '', ''])
                        first = False
            for m in modes:
                if m not in s['modes']:
                    continue
                v = s['modes'][m]
                rows.append([i if first else '', s['boat'] if first else '', s['distance'] if first else '', f0(rh) if first else '', SHORT[m], v['frames_analysed'],
                             f0(v['present_pct']), f0(v['valid_pct'])] + [f2(v['group_mean'][g]) for g in GROUPS] +
                            [f"{s['tracks_stable']}/{s['tracks_total']}", f0(s['runtime']['det_ms'] + s['runtime']['track_ms']), f0(v['pose_ms']), f0(v['total_ms'])])
                first = False
        L.append(table(hdr, rows))
    per_group('Zijaanzicht-clips uit manifest.json (WhatsApp-kwaliteit)', groups['manifest'], True)
    per_group('Coach-clips (Allard a1-a3, Jeroen j1-j2)', groups['coach'], False)
    per_group('Native 1080p (testdata/coaches/Jos, n01-n09; eerste 5 s)', groups['native'], False)
    # ---------- ploegen ----------
    L.append('## Ploegen: krijgt elke roeier een stabiele track?\n')
    L.append('Stabiel = track met minstens min(1,5 s; 25% van de clip) aan kaders, niet als weerspiegeling verworpen. Zitplaatsen zijn op horizontale positie gesorteerd '
             '(mediaan kader-midden, links naar rechts in het beeld); de koppeling aan een echte zitplaats is dus een aanname. Alleen tracks met >= 50% kader-dekking staan in de tabel (de overige stabiele tracks zijn meestal dubbelen, stuurman, riemen of andere boten). Per zitplaats: % van de frames met een geldige pose '
             '(schouder+heup+knie >= 0.3) per modus. Een track die midden in de clip van id wisselt, verschijnt als twee tracks met samen een gat; ID-wissels zijn zonder referentie niet direct te tellen, '
             '`fragmenten` (tracks >= 10 frames) tegenover `stabiel` is de maat.\n')
    rows = []
    for i in ids:
        s = st[i]
        exp = s.get('expected_rowers')
        if not exp or exp < 2:
            continue
        seats = sorted([t for t in s['stable_tracks'] if t['coverage_pct'] >= 50], key=lambda t: t['cx_median'])
        for k, t in enumerate(seats, 1):
            cells = [f"{i} ({s['boat']}, verwacht {exp}; tracks >=50% dekking {len(seats)}, stabiel {s['tracks_stable']}, fragmenten {s['tracks_ge10']})" if k == 1 else '', f"zit {k}", f"#{t['tid']}", f0(t['box_h_median']), f0(t['coverage_pct'])]
            for m in modes:
                v = s['modes'].get(m)
                cells.append(f0(v['per_track_valid_pct'].get(str(t['tid']))) if v else '–')
            rows.append(cells)
    L.append(table(['clip', 'plek', 'track', 'px', 'kader-dekking %'] + [f'geldig % {SHORT[m]}' for m in modes], rows))
    # ---------- groottereeks ----------
    sw = groups['sweep']
    if sw:
        L.append('## Groottereeks (verkleind en hercodeerd op WhatsApp-achtige bitrate)\n')
        L.append('De bron is zelf al gecomprimeerd; een verkleining daarvan is milder dan een echt verre opname, dus dit is eerder een optimistische dan een pessimistische schatting van de grens. '
                 '`px` = mediane kaderhoogte van de roeier (persoon 0) zoals de detector die meet. ViTPose-B: alleen de 31-reeks, eerste 3 s.\n')
        for base in ('31', 'j2'):
            rows = []
            for i in [x for x in sw if st[x].get('id', '').startswith(base + '-')]:
                s = st[i]
                lab = i.split('-')[1]
                for m in modes:
                    v = s['modes'].get(m)
                    if not v:
                        continue
                    rows.append([lab, f"{s['width']}x{s['height']}", f0(s['rower_box_h_median']), SHORT[m], v['frames_analysed'], f0(v['present_pct']), f0(v['valid_pct']),
                                 f2(v['group_mean']['knee']), f2(v['group_mean']['wrist']), f2(v['group_mean']['ankle']), f"{s['tracks_stable']}", f0(v['total_ms'])])
            if rows:
                L.append(f'### Basis: {base} ({meta[base].boat if base in meta else ""})\n')
                rows.sort(key=lambda r: (-int(r[2]) if r[2] != '–' else 0, r[3]))
                L.append(table(['variant', 'resolutie', 'px', 'modus', 'frames', 'aanwezig %', 'geldig %', 'knie', 'pols', 'enkel', 'tracks', 'ms/frame'], rows))
    wa = groups['wa']
    if wa:
        L.append('## WhatsApp-simulatie: origineel 1080p tegenover 848x478 hercodeerd\n')
        rows = []
        for i in wa:
            base = i.split('-')[0]
            for cid, lab in ((base, 'origineel 1080p'), (i, 'WhatsApp-sim')):
                if cid not in st:
                    continue
                s = st[cid]
                for m in modes:
                    v = s['modes'].get(m)
                    if not v:
                        continue
                    rows.append([base, lab, f"{s['width']}x{s['height']}", f0(s['rower_box_h_median']), SHORT[m], v['frames_analysed'], f0(v['present_pct']), f0(v['valid_pct'])] +
                                [f2(v['group_mean'][g]) for g in ('wrist', 'knee', 'ankle', 'foot')])
        L.append(table(['clip', 'variant', 'resolutie', 'px', 'modus', 'frames', 'aanwezig %', 'geldig %', 'pols', 'knie', 'enkel', 'voet'], rows))
    # ---------- looptijd ----------
    L.append('## Looptijd\n')
    tot = defaultdict(float)
    for i in ids:
        for m, v in st[i]['modes'].items():
            tot[m] += v['pose_ms'] * v['frames_analysed'] / 1000
    det_tot = sum((st[i]['runtime']['det_ms'] + st[i]['runtime']['track_ms']) * st[i]['frames'] / 1000 for i in ids)
    wall = sum(st[i]['runtime']['wall_s'] for i in ids)
    L.append(f"Detector + tracker totaal {det_tot / 60:.1f} min CPU-wandtijd (over alle clips, gedeeld door alle modi); pose: " +
             ', '.join(f'{SHORT[m]} {tot[m] / 60:.1f} min' for m in tot) + f'; som van de wandtijd per clip {wall / 60:.0f} min (workers draaiden parallel, op een gedeelde machine).\n')
    L.append('## Overlays\n')
    L.append('`lab/eval/out/py/png/<clip>-<modus>-f<frame>.png`: 6 frames per clip per modus, links het hele frame met alle tracks (kleur + `#id`, `~` = voorspeld kader zonder detectie, '
             'grijs = verworpen als weerspiegeling `refl` of omgekeerd `flip`), rechts een uitsnede van de roeier (persoon 0) vergroot; rood = linkerzijde, blauw = rechterzijde, grijs punt = score < 0.3.\n')
    L.append('## PCK toevoegen (zodra de ground truth er is)\n')
    L.append('1. Elk `lab/eval/out/py/raw/<clip>-<modus>.raw.json` bevat per frame en per persoon-slot de **oorspronkelijke** sleutelpunten in beeldpixels (`kpts`: `[x, y, score]`, '
             'volgorde = `nativeNames`: COCO-17 of Halpe-26) en het track-id (`tid`); `slotToTrackId` in `json/<clip>-<modus>.meta.json` zegt welke track persoon 0 is.\n'
             '2. Een annotatiebestand geeft per (clip, frame-tijd, gewricht) een pixelpositie. Per annotatiepunt: zoek het raster-frame met de dichtstbijzijnde `timeSec`, '
             'neem persoon 0 (of, bij crews, de track met het dichtstbijzijnde kader-midden), en bereken de afstand tot het voorspelde punt van hetzelfde gewricht.\n'
             '3. PCK@α = aandeel punten met afstand <= α x referentielengte (bijv. romp = schouder-heup of kaderhoogte van de annotatie; α = 0.1/0.2). Dezelfde functie werkt voor MediaPipe via '
             '`raw` in de `.roei.json` (33 slots, x/y x breedte/hoogte), zodat alle modellen op dezelfde punten worden gemeten.\n'
             '4. Implementatie: een nieuwe module `lab/eval/py/roeipy/pck.py` die `stats/` en `raw/` leest en een extra tabel aan `report.build()` toevoegt; geen wijziging van de pijplijn nodig.\n')
    (C.OUT / 'report.md').write_text('\n'.join(L))
    print('report.md geschreven')
