"""Weerspiegelingen en omgekeerde poses weren."""
from __future__ import annotations

import numpy as np


def reflection_flags(boxes: np.ndarray, scores: np.ndarray) -> np.ndarray:
    """boxes (N,4) xyxy, scores (N,). True = waarschijnlijk een spiegelbeeld in het water.

    Regel: een kader B is een weerspiegeling van A als B horizontaal grotendeels onder A ligt (overlap > 60% van de
    smalste breedte), B's middelpunt duidelijk (> 0.8 hoogte) onder A's middelpunt ligt, de afmetingen vergelijkbaar
    zijn (hoogteverhouding 0.5..2) en B niet sterker is dan A (score <= A + 0.15). Er is dus altijd een bovenste kader
    nodig; een alleenstaand kader wordt nooit verworpen."""
    n = len(boxes)
    flags = np.zeros(n, bool)
    for b in range(n):
        for a in range(n):
            if a == b:
                continue
            A, B = boxes[a], boxes[b]
            wa, wb, ha, hb = A[2] - A[0], B[2] - B[0], A[3] - A[1], B[3] - B[1]
            ox = min(A[2], B[2]) - max(A[0], B[0])
            if ox < 0.6 * min(wa, wb):
                continue
            cya, cyb = (A[1] + A[3]) / 2, (B[1] + B[3]) / 2
            if cyb - cya < 0.8 * max(ha, hb):
                continue
            if not (0.5 <= hb / ha <= 2.0):
                continue
            if scores[b] > scores[a] + 0.15:
                continue
            flags[b] = True
            break
    return flags


def upside_down(kpts: np.ndarray, scores: np.ndarray, kind: str) -> bool:
    """COCO-indices: hoofd = neus/ogen/oren (0..4), schouders 5,6, heupen 11,12. Op zijn kop als het hoofd duidelijk
    onder de heupen zit (> 25% van de romplengte) met voldoende zekerheid."""
    thr = 0.3
    head = [i for i in range(5) if scores[i] >= thr]
    hips = [i for i in (11, 12) if scores[i] >= thr]
    sh = [i for i in (5, 6) if scores[i] >= thr]
    if not head or not hips or not sh:
        return False
    hy = float(np.mean(kpts[head, 1])); py = float(np.mean(kpts[hips, 1])); sy = float(np.mean(kpts[sh, 1]))
    torso = abs(sy - py) + 1e-6
    return hy > py + 0.25 * torso and sy > py + 0.1 * torso
