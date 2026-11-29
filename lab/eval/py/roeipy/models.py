"""Modelregister: URL's, downloaden naar de cache en SHA-256 vastleggen. Geen gewichten in git."""
from __future__ import annotations

import hashlib
import json
import os
import urllib.request
import zipfile
from dataclasses import dataclass
from pathlib import Path

CACHE = Path(os.environ.get('ROEI_MODEL_CACHE', '/cache'))
OPENMMLAB = 'https://download.openmmlab.com/mmpose/v1/projects/rtmposev1/onnx_sdk'
HF = 'https://huggingface.co/JunkyByte/easy_ViTPose/resolve/main/onnx'


@dataclass(frozen=True)
class ModelSpec:
    key: str
    url: str
    # (breedte, hoogte) van de netwerkinvoer
    input_wh: tuple[int, int]
    kind: str  # 'det' | 'rtmpose' | 'vitpose'
    license_note: str


MODELS: dict[str, ModelSpec] = {
    'rtmdet-m-640-person': ModelSpec(
        'rtmdet-m-640-person',
        f'{OPENMMLAB}/rtmdet_m_8xb32-100e_coco-obj365-person-235e8209.zip',
        (640, 640), 'det',
        'RTMDet-m, getraind op COCO + Objects365 (alleen klasse persoon); mmdeploy-ONNX uit mmpose'),
    'rtmpose-m-body7-256x192': ModelSpec(
        'rtmpose-m-body7-256x192',
        f'{OPENMMLAB}/rtmpose-m_simcc-body7_pt-body7_420e-256x192-e48f03d0_20230504.zip',
        (192, 256), 'rtmpose',
        'RTMPose-m, 17 COCO-punten, voorgetraind en gefinetuned op Body7 (7 datasets)'),
    'rtmpose-m-halpe26-256x192': ModelSpec(
        'rtmpose-m-halpe26-256x192',
        f'{OPENMMLAB}/rtmpose-m_simcc-body7_pt-body7-halpe26_700e-256x192-4d3e73dd_20230605.zip',
        (192, 256), 'rtmpose',
        'RTMPose-m, 26 Halpe-punten (incl. hiel en tenen), Body7 + Halpe'),
    'vitpose-b-coco-256x192': ModelSpec(
        'vitpose-b-coco-256x192',
        f'{HF}/coco/vitpose-b-coco.onnx',
        (192, 256), 'vitpose',
        'ViTPose-B, 17 COCO-punten, ONNX-export door easy_ViTPose (JunkyByte)'),
}


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def fetch(key: str) -> Path:
    """Geeft het pad naar het .onnx-bestand; downloadt en pakt uit bij de eerste keer."""
    spec = MODELS[key]
    d = CACHE / key
    d.mkdir(parents=True, exist_ok=True)
    meta = d / 'meta.json'
    if meta.exists():
        info = json.loads(meta.read_text())
        p = d / info['onnx']
        if p.exists():
            return p
    fname = spec.url.rsplit('/', 1)[1]
    blob = d / fname
    if not blob.exists():
        print(f'download {spec.url}', flush=True)
        tmp = blob.with_suffix(blob.suffix + '.part')
        urllib.request.urlretrieve(spec.url, tmp)
        tmp.rename(blob)
    info = {'url': spec.url, 'download': fname, 'download_sha256': sha256(blob), 'download_bytes': blob.stat().st_size}
    if fname.endswith('.zip'):
        with zipfile.ZipFile(blob) as z:
            names = [n for n in z.namelist() if n.endswith('.onnx')]
            if len(names) != 1:
                raise RuntimeError(f'verwacht precies 1 .onnx in {fname}, gevonden {names}')
            z.extract(names[0], d)
            onnx_rel = names[0]
    else:
        onnx_rel = fname
    p = d / onnx_rel
    info.update({'onnx': onnx_rel, 'onnx_sha256': sha256(p), 'onnx_bytes': p.stat().st_size})
    meta.write_text(json.dumps(info, indent=1))
    return p


def describe(key: str) -> dict:
    fetch(key)
    spec = MODELS[key]
    info = json.loads((CACHE / key / 'meta.json').read_text())
    return {'key': key, 'input_wh': list(spec.input_wh), 'note': spec.license_note, **info}
