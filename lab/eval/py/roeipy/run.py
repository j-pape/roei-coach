"""Orkestratie: draait alle clips en modi (meerdere workers), maakt de groottereeks en bouwt het rapport.

Gebruik (in Docker): docker compose --profile eval-py run --rm eval-py
  opties: --only 17,31,n06  --groups manifest,coach,native,sweep,wa  --modes rtmpose-body7,rtmpose-halpe26,vitpose-b
          --jobs 4  --max-seconds 5  --det-stride 6  --tiles auto|1x1|2x1|2x2  --vit-seconds 3  --vit-clips 31,35,...
          --force (bestaande resultaten overschrijven)  --report-only  --no-png
"""
from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
import time
import traceback

os.umask(0)  # bestanden voor iedereen schrijfbaar (host-gebruiker != root in Docker)

DEFAULT_VIT_CLIPS = '31,35,n06,n07'


def parse() -> argparse.Namespace:
    ap = argparse.ArgumentParser()
    ap.add_argument('--only', default=None)
    ap.add_argument('--groups', default='manifest,coach,native,sweep,wa')
    ap.add_argument('--modes', default='rtmpose-body7,rtmpose-halpe26,vitpose-b')
    ap.add_argument('--jobs', type=int, default=4)
    ap.add_argument('--threads', type=int, default=0, help='ONNX-threads per worker (0 = cores / jobs)')
    ap.add_argument('--fps', type=float, default=30.0)
    ap.add_argument('--max-seconds', type=float, default=5.0)
    ap.add_argument('--det-stride', type=int, default=6)
    ap.add_argument('--tiles', default='auto')
    ap.add_argument('--vit-seconds', type=float, default=3.0)
    ap.add_argument('--vit-clips', default=DEFAULT_VIT_CLIPS)
    ap.add_argument('--force', action='store_true')
    ap.add_argument('--report-only', action='store_true')
    ap.add_argument('--no-png', action='store_true')
    ap.add_argument('--worker', action='store_true')
    return ap.parse_args()


def vit_allowed(cid: str, a) -> bool:
    ids = set(a.vit_clips.split(',')) if a.vit_clips else set()
    base = cid.split('-')[0]
    # groottereeks van clip 31 en de WhatsApp-simulaties lopen ook met ViTPose-B mee
    return cid in ids or (base in ids and base == '31') or cid.endswith('-wa')


def worker(a) -> None:
    from . import ortcfg  # noqa: F401  (moet voor rtmlib-modellen)
    from . import clips as C, models, pipeline, pose
    todo = set(a.only.split(',')) if a.only else None
    cl = [c for c in C.all_clips(True) if (todo is None or c.id in todo)]
    modes = a.modes.split(',')
    pms = {m: pose.build(m) for m in modes}
    det_model = str(models.fetch('rtmdet-m-640-person'))
    for c in cl:
        ms = [m for m in modes if m != 'vitpose-b' or vit_allowed(c.id, a)]
        limit = {'vitpose-b': int(a.vit_seconds * a.fps)}
        t0 = time.time()
        try:
            pipeline.process_clip(c, ms, pms, det_model, fps=a.fps, det_stride=a.det_stride, tiles=a.tiles,
                                  max_seconds=a.max_seconds, write_png=not a.no_png,
                                  mode_frame_limit=limit)
            print(f'[{time.strftime("%H:%M:%S")}] klaar {c.id} ({",".join(ms)}) in {time.time() - t0:.0f}s', flush=True)
        except Exception:
            traceback.print_exc()
            with open(C.OUT / 'errors.log', 'a') as f:
                f.write(f'{c.id}\n{traceback.format_exc()}\n')


def main() -> None:
    a = parse()
    if a.worker:
        return worker(a)
    from . import clips as C, report, sweep
    C.OUT.mkdir(parents=True, exist_ok=True)
    if a.report_only:
        report.build()
        return
    groups = set(a.groups.split(','))
    if groups & {'sweep', 'wa'} and (a.force or not (C.OUT / 'sweep' / 'index.json').exists()):
        print('groottereeks en WhatsApp-simulaties maken ...', flush=True)
        sweep.make()
    todo = set(a.only.split(',')) if a.only else None
    cl = [c for c in C.all_clips(True) if c.group in groups and (todo is None or c.id in todo)]
    if not a.force:
        cl = [c for c in cl if not (C.OUT / 'stats' / f'{c.id}.json').exists()]
    if not cl:
        print('niets te doen (gebruik --force)')
        report.build()
        return
    jobs = max(1, min(a.jobs, len(cl)))
    threads = a.threads or max(1, (os.cpu_count() or 4) // jobs)
    # zware clips eerst, verdeeld over de workers (langste-eerst / kleinste bucket)
    from . import video
    weight = {}
    for c in cl:
        try:
            i = video.probe(c.path)
            weight[c.id] = min(i.duration, 8 if c.group == 'sweep' else a.max_seconds)
        except Exception:
            weight[c.id] = 20
    buckets: list[list[str]] = [[] for _ in range(jobs)]
    load = [0.0] * jobs
    for c in sorted(cl, key=lambda c: -weight[c.id]):
        k = load.index(min(load))
        buckets[k].append(c.id); load[k] += weight[c.id]
    print(f'{len(cl)} clips, {jobs} workers x {threads} threads, modi {a.modes}', flush=True)
    env = {**os.environ, 'ROEI_ORT_THREADS': str(threads), 'OMP_NUM_THREADS': str(threads)}
    passthru = ['--modes', a.modes, '--fps', str(a.fps), '--max-seconds', str(a.max_seconds), '--det-stride', str(a.det_stride),
                '--tiles', a.tiles, '--vit-seconds', str(a.vit_seconds), '--vit-clips', a.vit_clips] + (['--no-png'] if a.no_png else [])
    # modelgewichten eerst eenmalig ophalen (voorkomt gelijktijdig downloaden)
    from . import models
    for k in models.MODELS:
        if k != 'vitpose-b-coco-256x192' or 'vitpose-b' in a.modes:
            models.fetch(k)
    procs = [subprocess.Popen([sys.executable, '-m', 'roeipy.run', '--worker', '--only', ','.join(b), *passthru], env=env) for b in buckets if b]
    rc = [p.wait() for p in procs]
    print('workers klaar', rc, flush=True)
    report.build()


if __name__ == '__main__':
    main()
