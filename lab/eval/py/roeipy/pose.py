"""Top-down pose-modellen (rtmlib) en de koppeling van COCO-17 / Halpe-26 aan de 33 MediaPipe-slots."""
from __future__ import annotations

import numpy as np
from rtmlib import RTMPose, ViTPose

from . import models

# MediaPipe-slots (zie lab/src/analysis/landmarks.ts)
MP = dict(nose=0, l_eye=2, r_eye=5, l_ear=7, r_ear=8, l_sho=11, r_sho=12, l_elb=13, r_elb=14, l_wri=15, r_wri=16,
          l_hip=23, r_hip=24, l_knee=25, r_knee=26, l_ank=27, r_ank=28, l_heel=29, r_heel=30, l_foot=31, r_foot=32)

# COCO-17: nose, l/r eye, l/r ear, l/r shoulder, l/r elbow, l/r wrist, l/r hip, l/r knee, l/r ankle
COCO_TO_MP = {0: MP['nose'], 1: MP['l_eye'], 2: MP['r_eye'], 3: MP['l_ear'], 4: MP['r_ear'],
              5: MP['l_sho'], 6: MP['r_sho'], 7: MP['l_elb'], 8: MP['r_elb'], 9: MP['l_wri'], 10: MP['r_wri'],
              11: MP['l_hip'], 12: MP['r_hip'], 13: MP['l_knee'], 14: MP['r_knee'], 15: MP['l_ank'], 16: MP['r_ank']}
# Halpe-26: 0..16 = COCO, 17 head, 18 neck, 19 hip, 20/21 big toe L/R, 22/23 small toe L/R, 24/25 heel L/R.
# De grote teen gaat naar `foot_index` (MediaPipe: voorvoet); kleine teen heeft geen slot.
HALPE_TO_MP = {**COCO_TO_MP, 20: MP['l_foot'], 21: MP['r_foot'], 24: MP['l_heel'], 25: MP['r_heel']}

NAMES_COCO = ['nose', 'l_eye', 'r_eye', 'l_ear', 'r_ear', 'l_shoulder', 'r_shoulder', 'l_elbow', 'r_elbow', 'l_wrist',
              'r_wrist', 'l_hip', 'r_hip', 'l_knee', 'r_knee', 'l_ankle', 'r_ankle']
NAMES_HALPE = NAMES_COCO + ['head', 'neck', 'hip', 'l_big_toe', 'r_big_toe', 'l_small_toe', 'r_small_toe', 'l_heel', 'r_heel']


class PoseMode:
    """name = modusnaam in bestandsnamen; key = modelsleutel in models.py; mapping = native index -> MP-slot."""

    def __init__(self, name: str, key: str, mapping: dict[int, int], names: list[str], cls=RTMPose, **kw):
        self.name, self.key, self.mapping, self.names = name, key, mapping, names
        spec = models.MODELS[key]
        self.net = cls(str(models.fetch(key)), model_input_size=spec.input_wh, backend='onnxruntime', device='cpu', **kw)
        self.k = len(names)

    def infer(self, img: np.ndarray, boxes: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        if len(boxes) == 0:
            return np.zeros((0, self.k, 2), np.float32), np.zeros((0, self.k), np.float32)
        kp, sc = self.net(img, bboxes=[b.tolist() for b in boxes])
        return kp.astype(np.float32), np.clip(sc.astype(np.float32), 0.0, 1.0)

    def to_mp33(self, kpts: np.ndarray, scores: np.ndarray, width: int, height: int) -> list[list[float]]:
        """Genormaliseerde [x,y,z,v]; ontbrekende slots [0,0,0,0] (het schema kent geen null per landmark)."""
        out = [[0.0, 0.0, 0.0, 0.0] for _ in range(33)]
        for src, dst in self.mapping.items():
            out[dst] = [float(kpts[src, 0]) / width, float(kpts[src, 1]) / height, 0.0, float(scores[src])]
        return out


MODE_DEFS = {
    'rtmpose-body7': dict(key='rtmpose-m-body7-256x192', mapping=COCO_TO_MP, names=NAMES_COCO, cls=RTMPose),
    'rtmpose-halpe26': dict(key='rtmpose-m-halpe26-256x192', mapping=HALPE_TO_MP, names=NAMES_HALPE, cls=RTMPose),
    'vitpose-b': dict(key='vitpose-b-coco-256x192', mapping=COCO_TO_MP, names=NAMES_COCO, cls=ViTPose),
}


def build(name: str) -> PoseMode:
    d = MODE_DEFS[name]
    return PoseMode(name, d['key'], d['mapping'], d['names'], d['cls'])
