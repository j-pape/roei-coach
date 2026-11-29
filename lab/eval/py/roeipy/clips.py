"""Welke clips draaien: zijaanzicht-clips uit manifest.json, de coach-clips en de groottereeks."""
from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path

APP = Path(os.environ.get('ROEI_APP', '/app'))
TESTDATA = Path(os.environ.get('TESTDATA_DIR', '/testdata'))
OUT = APP / 'eval' / 'out' / 'py'


@dataclass
class Clip:
    id: str
    path: str
    file_name: str
    group: str  # 'manifest' | 'coach' | 'sweep'
    boat: str = 'unknown'
    distance: str = 'unknown'  # close | mid | far | unknown
    roi: dict | None = None  # genormaliseerd {x,y,w,h}, startkader van de roeier
    notes: str = ''
    extra: dict = field(default_factory=dict)


COACH_DIRS = [('Allard', 'a'), ('Jeroen', 'j')]


def manifest_clips() -> list[Clip]:
    m = json.loads((APP / 'eval' / 'manifest.json').read_text())
    out = []
    for c in m['clips']:
        if c['view'] != 'side':  # drone en onbruikbare clips vallen buiten de zijaanzicht-analyse
            continue
        out.append(Clip(c['id'], str(TESTDATA / c['file']), c['file'], 'manifest', c['boat'], c['distance'], c.get('roi'), c.get('notes', '')))
    return out


def coach_clips() -> list[Clip]:
    out = []
    for d, prefix in COACH_DIRS:
        files = sorted((TESTDATA / 'coaches' / d).glob('*.mp4'))
        for i, f in enumerate(files, 1):
            out.append(Clip(f'{prefix}{i}', str(f), f.name, 'coach', 'crew', 'close', None, f'coaches/{d}'))
    return out


# Originele 1080p-clips (H.264, ~20-25 Mbit/s, niet door WhatsApp hercodeerd) in testdata/coaches/Jos/, alfabetisch = n01..n09.
# Classificatie door de coordinator (middenbeeld); manifest.json blijft ongemoeid.
NATIVE_META = [('8+', 'far', 'zijaanzicht 8+, midden-ver'), ('8+', 'far', 'zijaanzicht 8+, afgemeerd schip dekt deel af'),
               ('4x', 'close', 'quad, vrij dichtbij'), ('4x', 'mid', 'quad'), ('2x', 'mid', 'dubbeltwee'),
               ('2x', 'mid', 'dubbeltwee, helder'), ('1x', 'mid', 'skiff, tegenlicht en spetters'),
               ('8+', 'mid', 'zijaanzicht 8+'), ('2x', 'mid', 'dubbeltwee, reflecties')]


def native_clips() -> list[Clip]:
    files = sorted((TESTDATA / 'coaches' / 'Jos').glob('*.mp4'))
    out = []
    for i, f in enumerate(files, 1):
        boat, dist, note = NATIVE_META[i - 1] if i <= len(NATIVE_META) else ('unknown', 'mid', '')
        out.append(Clip(f'n{i:02d}', str(f), f.name, 'native', boat, dist, None, note))
    return out


def sweep_clips() -> list[Clip]:
    idx = OUT / 'sweep' / 'index.json'
    if not idx.exists():
        return []
    out = []
    for e in json.loads(idx.read_text()):
        out.append(Clip(e['id'], str(OUT / 'sweep' / e['file']), e['file'], e.get('group', 'sweep'), e.get('boat', 'unknown'), e.get('distance', 'sweep'), e.get('roi'),
                        e.get('notes', ''), extra=e))
    return out


def all_clips(include_sweep: bool = True) -> list[Clip]:
    return manifest_clips() + coach_clips() + native_clips() + (sweep_clips() if include_sweep else [])
