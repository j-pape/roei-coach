"""Decodeer een video op het analyseraster van de TS-harnas: frame i hoort bij t = i/fps (+ 3 ms), en we nemen het
laatste bronframe met pts <= t (zoals floorPts in eval/run.mjs). Volledige resolutie, BGR."""
from __future__ import annotations

import json
import subprocess
from dataclasses import dataclass
from typing import Iterator

import av
import numpy as np

SEEK_EPSILON = 0.003  # = SEEK_EPSILON_SEC in src/pose/videoAnalysis.ts


@dataclass
class VideoInfo:
    width: int
    height: int
    duration: float
    nominal_fps: float
    frame_count_source: int


def probe(path: str) -> VideoInfo:
    r = subprocess.run(
        ['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries',
         'stream=width,height,r_frame_rate,avg_frame_rate,nb_frames,duration:format=duration:stream_side_data=rotation',
         '-of', 'json', path], capture_output=True, text=True, check=True)
    j = json.loads(r.stdout)
    s = j['streams'][0]
    if any(abs(float(sd.get('rotation', 0))) > 1 for sd in s.get('side_data_list', [])):
        raise RuntimeError(f'{path}: rotatie-metadata wordt niet ondersteund')
    num, den = s['r_frame_rate'].split('/')
    dur = float(s.get('duration') or j['format']['duration'])
    return VideoInfo(int(s['width']), int(s['height']), dur, float(num) / float(den), int(s.get('nb_frames') or 0))


def frame_count_for(duration: float, fps: float) -> int:
    """Gelijk aan frameCountFor in src/pose/videoAnalysis.ts."""
    return max(0, int(np.floor(duration * fps + 1e-6)))


def grid_frames(path: str, fps: float, duration: float) -> Iterator[tuple[int, float, np.ndarray]]:
    """Levert (rasterindex, mediatijd van het gebruikte bronframe, BGR-beeld) voor elke rasterindex."""
    total = frame_count_for(duration, fps)
    container = av.open(path)
    stream = container.streams.video[0]
    stream.thread_type = 'AUTO'
    tb = float(stream.time_base)
    nxt = 0
    prev: list | None = None  # [mediatijd, av.VideoFrame, bgr of None]
    try:
        for fr in container.decode(stream):
            if fr.pts is None:
                continue
            t = float(fr.pts) * tb
            # alle rasterpunten t_i < pts van dit frame horen bij het vorige frame
            while prev is not None and nxt < total and nxt / fps + SEEK_EPSILON < t - 1e-4:
                if prev[2] is None:
                    prev[2] = prev[1].to_ndarray(format='bgr24')
                yield nxt, prev[0], prev[2]
                nxt += 1
            if nxt >= total:
                break
            prev = [t, fr, None]
        while prev is not None and nxt < total:
            if prev[2] is None:
                prev[2] = prev[1].to_ndarray(format='bgr24')
            yield nxt, prev[0], prev[2]
            nxt += 1
    finally:
        container.close()
