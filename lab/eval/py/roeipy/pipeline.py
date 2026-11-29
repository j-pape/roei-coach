"""Eén clip door de keten: detectie (RTMDet-m) -> tracker -> weerspiegelingsfilter -> pose per modus -> uitvoer."""
from __future__ import annotations

import json
import subprocess
import time
from pathlib import Path

import cv2
import numpy as np

from . import models, overlay, pose, video
from .clips import OUT, APP, Clip
from .detect import Detector
from .filters import reflection_flags, upside_down
from .track import ByteTracker

PAD = 1.25  # rtmlib bbox_xyxy2cs padding: de uitsnede die naar het model gaat is het kader x 1.25
VALID_THR = 0.3
GROUPS = {'shoulder': (11, 12), 'elbow': (13, 14), 'wrist': (15, 16), 'hip': (23, 24), 'knee': (25, 26),
          'ankle': (27, 28), 'foot': (29, 30, 31, 32)}  # MP-slots (links, rechts); foot = hiel + voorvoet


def choose_tiles(clip: Clip, w: int, h: int, mode: str) -> tuple[tuple[int, int], bool]:
    if mode != 'auto':
        c, r = mode.split('x')
        return (int(c), int(r)), False
    if clip.distance in ('close', 'unknown', 'sweep'):
        return (1, 1), True
    cols = 2 if w > 640 else 1
    rows = 1  # 2x1 voldoet: 2x2 (4 detectorruns per ronde) is op deze CPU te duur
    return (cols, rows), False  # alleen tegels: elke tegel wordt groter getoond aan het netwerk dan het hele beeld


def pick_rower(tracks: dict[int, dict], clip: Clip, w: int, h: int, fps: float, n: int, cand: list[int]) -> tuple[int | None, str]:
    """ROI-hint uit manifest.json (startkader) als die er is, anders de grootste stabiele track."""
    if not cand:
        return None, 'none'
    if clip.roi:
        r = clip.roi
        rx1, ry1, rx2, ry2 = r['x'] * w, r['y'] * h, (r['x'] + r['w']) * w, (r['y'] + r['h']) * h
        mx, my = 0.25 * (rx2 - rx1), 0.25 * (ry2 - ry1)
        best, best_s = None, 0
        for tid in cand:
            s = 0
            for i, b in tracks[tid]['boxes'].items():
                if i > 1.5 * fps:
                    continue
                cx, cy = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
                if rx1 - mx <= cx <= rx2 + mx and ry1 - my <= cy <= ry2 + my:
                    s += 1
            if s > best_s or (s == best_s and s > 0 and best is not None and len(tracks[tid]['boxes']) > len(tracks[best]['boxes'])):
                best, best_s = tid, s
        if best is not None:
            return best, 'roi'
    best = max(cand, key=lambda t: sum((b[2] - b[0]) * (b[3] - b[1]) for b in tracks[t]['boxes'].values()))
    return best, 'largest'


def mean_or_none(v):
    return float(np.mean(v)) if len(v) else None


def pose_metrics(slot0_frames: list, n: int) -> dict:
    """slot0_frames: lijst mp33 (of None) per frame voor persoon 0."""
    present = [p for p in slot0_frames if p is not None]
    out = {'frames': n, 'present_pct': 100 * len(present) / max(n, 1)}
    if not present:
        return {**out, 'valid_pct': 0.0, 'side': None, 'group_mean': {g: None for g in GROUPS}}
    arr = np.array([[[lm[3] for lm in p]] for p in present])[:, 0]  # (F,33) zichtbaarheden
    sums = {}
    for side, idx in (('left', 0), ('right', 1)):
        sums[side] = float(np.mean([arr[:, GROUPS[g][idx]].mean() for g in ('shoulder', 'elbow', 'wrist', 'hip', 'knee', 'ankle')]))
    side = max(sums, key=sums.get)
    si = 0 if side == 'left' else 1
    valid = 0
    for p in slot0_frames:
        if p is None:
            continue
        for k in (0, 1):
            if all(p[GROUPS[g][k]][3] >= VALID_THR for g in ('shoulder', 'hip', 'knee')):
                valid += 1
                break
    gm = {}
    for g, ids in GROUPS.items():
        if g == 'foot':
            sel = ids[si::2]  # hiel, voorvoet van de gekozen zijde
            col = arr[:, list(sel)]
            gm[g] = float(col.mean()) if col.max() > 0 else None  # modi zonder voetpunten: geen waarde
        else:
            gm[g] = float(arr[:, ids[si]].mean())
    return {**out, 'valid_pct': 100 * valid / max(n, 1), 'side': side, 'group_mean': gm}


def r1(a, nd=1):
    return np.round(np.asarray(a, dtype=float), nd).tolist()


def process_clip(clip: Clip, mode_names: list[str], pms: dict[str, pose.PoseMode], det_model: str, fps: float = 30.0,
                 det_stride: int = 3, tiles: str = 'auto', max_seconds: float | None = None, n_png: int = 6,
                 write_png: bool = True, mode_frame_limit: dict[str, int] | None = None) -> dict:
    t_start = time.time()
    info = video.probe(clip.path)
    dur = min(info.duration, max_seconds) if max_seconds else info.duration
    n = video.frame_count_for(dur, fps)
    tl, also_full = choose_tiles(clip, info.width, info.height, tiles)
    det = Detector(det_model, score_thr=0.1, tiles=tl, also_full=also_full)
    tracker = ByteTracker(high_thr=0.3, low_thr=0.1)
    limits = {m: min(n, (mode_frame_limit or {}).get(m, n)) for m in mode_names}
    snap_by_mode = {m: sorted({int((k + 0.5) * limits[m] / n_png) for k in range(n_png)}) for m in mode_names}
    snap_idx = {i for v in snap_by_mode.values() for i in v}
    snaps: dict[int, np.ndarray] = {}

    frame_tracks: list[list[dict]] = []
    pose_res: dict[str, list[dict]] = {m: [] for m in mode_names}
    media_times: list[float] = []
    t_det = t_trk = 0.0
    t_pose = {m: 0.0 for m in mode_names}
    n_boxes = 0
    n_det_rounds = 0
    for i, mt, img in video.grid_frames(clip.path, fps, dur):
        media_times.append(mt)
        t0 = time.time()
        if i % det_stride == 0:
            dets = det(img)
            n_det_rounds += 1
            t1 = time.time()
            tracker.step(dets, i)
        else:
            t1 = time.time()
            tracker.coast()
        t_trk += time.time() - t1
        t_det += t1 - t0
        h_img, w_img = img.shape[:2]
        recs = []
        for t in tracker.active(min_hits=2):
            b = t.box.copy()
            b[[0, 2]] = b[[0, 2]].clip(0, w_img - 1); b[[1, 3]] = b[[1, 3]].clip(0, h_img - 1)
            if b[2] - b[0] < 4 or b[3] - b[1] < 6:
                continue
            recs.append(dict(tid=t.tid, box=b.tolist(), score=float(t.score), detected=bool(t.detected)))
        if recs:
            flags = reflection_flags(np.array([r['box'] for r in recs]), np.array([r['score'] for r in recs]))
            for r, f in zip(recs, flags):
                r['reflection'] = bool(f)
        run = [r for r in recs if not r.get('reflection')]
        run.sort(key=lambda r: -(r['score'] + 0.0001 * (r['box'][2] - r['box'][0])))
        run = run[:10]
        frame_tracks.append(recs)
        n_boxes += len(run)
        if run:
            rgb = cv2.cvtColor(img, cv2.COLOR_BGR2RGB)  # mmpose-modellen verwachten RGB
            boxes = np.array([r['box'] for r in run], np.float32)
        for m in mode_names:
            res = {}
            if run and i < limits[m]:
                t0 = time.time()
                sel = run[:3] if m == 'vitpose-b' else run
                kp, sc = pms[m].infer(rgb, boxes[:len(sel)])
                t_pose[m] += time.time() - t0
                for r, k, s in zip(sel, kp, sc):
                    res[r['tid']] = (k, s)
            pose_res[m].append(res)
        if i in snap_idx:
            snaps[i] = img.copy()
        if i % 30 == 0:
            print(f'  {clip.id} frame {i}/{n} ' + ' '.join(f'{m}:{t_pose[m]:.0f}s' for m in mode_names) + f' det:{t_det:.0f}s', flush=True)
    n = len(frame_tracks)
    if n == 0:
        raise RuntimeError(f'{clip.id}: geen frames gedecodeerd')

    # ---- track-niveau: statistiek, weerspiegelingen, stabiele tracks ----
    tr: dict[int, dict] = {}
    for i, recs in enumerate(frame_tracks):
        for r in recs:
            d = tr.setdefault(r['tid'], dict(boxes={}, refl=0, scores=[]))
            d['boxes'][i] = r['box']; d['refl'] += int(r.get('reflection', False)); d['scores'].append(r['score'])
    min_len = max(10, min(int(1.5 * fps), int(0.25 * n)))
    refl_tracks = [t for t, d in tr.items() if d['refl'] >= 0.5 * len(d['boxes'])]
    cand = [t for t, d in tr.items() if len(d['boxes']) >= min_len and t not in refl_tracks]
    if not cand and tr:  # niets stabiels: val terug op de langste niet-gespiegelde track
        nr = [t for t in tr if t not in refl_tracks] or list(tr)
        cand = [max(nr, key=lambda t: len(tr[t]['boxes']))]
    rower, how = pick_rower(tr, clip, info.width, info.height, fps, n, cand)
    order = ([rower] if rower is not None else []) + sorted([t for t in cand if t != rower], key=lambda t: -len(tr[t]['boxes']))[:11]
    rower_h = mean_or_none([b[3] - b[1] for b in tr[rower]['boxes'].values()]) if rower is not None else None
    rower_h_med = float(np.median([b[3] - b[1] for b in tr[rower]['boxes'].values()])) if rower is not None else None

    jdir = OUT / 'json'; rdir = OUT / 'raw'; sdir = OUT / 'stats'; pdir = OUT / 'png'
    for d in (jdir, rdir, sdir, pdir):
        d.mkdir(parents=True, exist_ok=True)
    W, H = info.width, info.height
    stats = dict(id=clip.id, file=clip.file_name, group=clip.group, boat=clip.boat, distance=clip.distance,
                 width=W, height=H, duration=dur, frames=n, fps=fps, det_stride=det_stride, det_tiles=list(tl), det_also_full=also_full,
                 rower_pick=how, rower_tid=rower, rower_box_h_mean=rower_h, rower_box_h_median=rower_h_med,
                 tracks_total=len(tr), tracks_ge10=sum(1 for d in tr.values() if len(d['boxes']) >= 10),
                 tracks_stable=len(cand), reflection_tracks=len(refl_tracks), min_stable_frames=min_len,
                 expected_rowers={'1x': 1, '2x': 2, '2-': 2, '4x': 4, '4+': 4, '8+': 8}.get(clip.boat),
                 stable_tracks=[dict(tid=t, frames=len(tr[t]['boxes']), coverage_pct=100 * len(tr[t]['boxes']) / n,
                                     first=min(tr[t]['boxes']), last=max(tr[t]['boxes']),
                                     box_h_median=float(np.median([b[3] - b[1] for b in tr[t]['boxes'].values()])),
                                     cx_median=float(np.median([(b[0] + b[2]) / 2 for b in tr[t]['boxes'].values()])))
                                for t in order],
                 reflection_boxes=sum(d['refl'] for d in tr.values()),
                 runtime=dict(det_ms=1000 * t_det / n, track_ms=1000 * t_trk / n, det_rounds=n_det_rounds,
                              boxes_per_frame=n_boxes / n, wall_s=None),
                 modes={})
    timing = dict(frames=n, withMediaTime=n,
                  duplicates=int(sum(1 for a, b in zip(media_times, media_times[1:]) if abs(a - b) < 1e-6)),
                  maxAbsDriftSec=float(max(abs(mt - i / fps) for i, mt in enumerate(media_times))),
                  meanAbsDriftSec=float(np.mean([abs(mt - i / fps) for i, mt in enumerate(media_times)])))

    for m in mode_names:
        pm = pms[m]
        edges = overlay.HALPE_EDGES if pm.k == 26 else overlay.COCO_EDGES
        nm = limits[m]
        frames_out = []
        slot0: list = []
        flips = 0
        per_slot_present = {t: 0 for t in order}
        overlay_persons: dict[int, list[dict]] = {}
        for i in range(nm):
            persons = []
            for r in frame_tracks[i]:
                pr = dict(tid=r['tid'], box=r['box'], detected=r['detected'])
                if r.get('reflection'):
                    pr['rejected'] = 'refl'
                elif r['tid'] in pose_res[m][i]:
                    k, s = pose_res[m][i][r['tid']]
                    pr.update(kpts=k, scores=s)
                    if upside_down(k, s, 'coco'):
                        pr['rejected'] = 'flip'
                        flips += 1
                persons.append(pr)
            if i in snap_by_mode[m]:
                overlay_persons[i] = persons
            slots = []
            for slot, tid in enumerate(order):
                pr = next((p for p in persons if p['tid'] == tid), None)
                if pr is None or 'kpts' not in pr:
                    if slot == 0:
                        slot0.append(None)
                    continue
                entry = dict(slot=slot, tid=tid, box=r1(pr['box']), detected=pr['detected'])
                if pr.get('rejected'):
                    entry['rejected'] = pr['rejected']
                    if slot == 0:
                        slot0.append(None)
                else:
                    mp = pm.to_mp33(pr['kpts'], pr['scores'], W, H)
                    entry.update(kpts=[[round(float(x), 1), round(float(y), 1), round(float(s), 3)] for (x, y), s in zip(pr['kpts'], pr['scores'])],
                                 mp33=mp)
                    per_slot_present[tid] += 1
                    if slot == 0:
                        slot0.append(mp)
                slots.append(entry)
            frames_out.append(dict(index=i, timeSec=media_times[i], persons=slots))
        met = pose_metrics(slot0, nm)
        met.update(upside_down_rejected=flips,
                   pose_ms=1000 * t_pose[m] / nm,
                   total_ms=1000 * (t_det + t_trk) / n + 1000 * t_pose[m] / nm,
                   frames_analysed=nm,
                   per_track_valid_pct={str(t): 100 * c / nm for t, c in per_slot_present.items()})
        rawp = rdir / f'{clip.id}-{m}.raw.json'
        raw = dict(clip=clip.id, mode=m, file=clip.file_name, width=W, height=H, durationSec=info.duration, fps=fps,
                   timing=timing, order=order, rowerTid=rower, nativeNames=pm.names, pad=PAD,
                   model=dict(name=f'rtmdet-m-640-person+{pm.key}', det=models.describe('rtmdet-m-640-person'),
                              pose=models.describe(pm.key)),
                   detStride=det_stride, frames=frames_out)
        rawp.write_text(json.dumps(raw, separators=(',', ':')))
        out_json = jdir / f'{clip.id}-{m}.roei.json'
        fin = subprocess.run(['node', '--experimental-transform-types', '--no-warnings', str(Path(__file__).resolve().parent.parent / 'finalize.mjs'), str(rawp), str(out_json)],
                             capture_output=True, text=True)
        if fin.returncode != 0:
            raise RuntimeError(f'finalize.mjs mislukt voor {clip.id}-{m}:\n{fin.stderr}\n{fin.stdout}')
        met['ts'] = json.loads(fin.stdout.strip().splitlines()[-1])
        stats['modes'][m] = met
        (jdir / f'{clip.id}-{m}.meta.json').write_text(json.dumps(dict(
            slotToTrackId=order, rowerTid=rower, rowerPick=how, rejectedReflectionTracks=refl_tracks, detStride=det_stride,
            detTiles=list(tl), detAlsoFull=also_full, note='persons[k] in de .roei.json = track-id order[k]; track 0 = roeier'), indent=1))
        if write_png:
            for i, persons in sorted(overlay_persons.items()):
                title = f'{clip.id} {m}  frame {i}  t={media_times[i]:.2f}s  (grijs = verworpen)'
                png = overlay.render(snaps[i], persons, rower, edges, title)
                cv2.imwrite(str(pdir / f'{clip.id}-{m}-f{i:04d}.png'), png)
    stats['runtime']['wall_s'] = time.time() - t_start
    (sdir / f'{clip.id}.json').write_text(json.dumps(stats, indent=1))
    return stats
