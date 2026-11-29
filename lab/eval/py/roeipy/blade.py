"""Prototype blad-volgcamera (fase 1d): geometrische voorspelling van het blad uit de pose + visuele verfijning.

Meetkunde (zijaanzicht, camera ongeveer loodrecht op de boot): de riem is een hefboom om de dol (pin). De hand (pols van de
nabije zijde) zit aan het binnenste uiteinde, het blad aan het buitenste:  blad = pin + r * (pin - hand) + (0, ky * |dx|),
met r = buiten/binnen (ca. 2.2-2.4 voor een skiff). De dol ligt vast ten opzichte van de boot: we nemen de (sterk
gladgestreken) enkel als bootvast ankerpunt en een vaste verschuiving in romplengtes (ox langs de boot, oy verticaal).
"""
from __future__ import annotations

import json
from dataclasses import asdict, dataclass, field
from pathlib import Path

import numpy as np

LM = dict(nose=0, sho=(11, 12), elb=(13, 14), wri=(15, 16), hip=(23, 24), knee=(25, 26), ank=(27, 28), heel=(29, 30), foot=(31, 32))


@dataclass
class Cal:
    """Per clip te kalibreren parameters (in romplengtes T = |schouder-heup|, richting: + = naar het hekwaarts (voeten)."""
    ox: float = 1.0      # dol ligt zoveel T naar de boeg toe vanaf de enkel (min richting)
    oy: float = -0.3     # dol ligt zoveel T onder (+) / boven (-) de enkel
    r: float = 2.3       # buiten/binnen-verhouding
    ky: float = 0.0      # extra verticale verschuiving van het blad per T horizontaal tussen blad en dol (kijkhoek van boven)
    ky0: float = 0.0     # vaste extra verticale verschuiving van het blad (T)
    blade_len: float = 1.0  # bladlengte in T (voor de ROI)


def load_cal(path: Path) -> Cal:
    return Cal(**json.loads(path.read_text())) if path.exists() else Cal()


def save_cal(path: Path, c: Cal) -> None:
    path.write_text(json.dumps(asdict(c), indent=1))


def median_smooth(a: np.ndarray, win: int) -> np.ndarray:
    """Mediaanfilter over de tijdas per kolom; NaN's worden genegeerd."""
    n = len(a)
    out = np.full_like(a, np.nan)
    h = win // 2
    for i in range(n):
        seg = a[max(0, i - h): i + h + 1]
        with np.errstate(all='ignore'):
            out[i] = np.nanmedian(seg, axis=0) if np.isfinite(seg).any() else np.nan
    return out


def fill(a: np.ndarray) -> np.ndarray:
    a = a.copy()
    x = np.arange(len(a))
    for k in range(a.shape[1]):
        ok = np.isfinite(a[:, k])
        if ok.sum() >= 2:
            a[:, k] = np.interp(x, x[ok], a[ok, k])
    return a


class Landmarks:
    """Landmarks van persoon 0 uit een .roei.json (MediaPipe-33-slots) in beeldpixels."""

    def __init__(self, path: str, vis_min: float = 0.0, key: str = 'smoothed', person: int = 0):
        d = json.loads(Path(path).read_text())
        W, H = d['video']['width'], d['video']['height']
        self.w, self.h = W, H
        self.fps = d['analysis']['fps']
        tr = d['tracks'][person]
        self.side, self.direction = tr['side'], tr['direction']
        si = 0 if self.side == 'left' else 1
        self.t = np.array([f['timeSec'] for f in d['frames']])
        n = len(self.t)

        def series(slot):
            a = np.full((n, 3), np.nan)
            for i, f in enumerate(d['frames']):
                if len(f['persons']) > person:
                    l = f['persons'][person][key][slot]
                    if l[3] >= vis_min and not (l[0] == 0 and l[1] == 0):
                        a[i] = (l[0] * W, l[1] * H, l[3])
            return a

        self.pts = {k: series(v[si] if isinstance(v, tuple) else v) for k, v in LM.items()}
        self.present = np.array([len(f['persons']) > person for f in d['frames']])
        self.model = d['analysis']['model']['name']

    def xy(self, k: str) -> np.ndarray:
        return self.pts[k][:, :2]


@dataclass
class Prior:
    t: np.ndarray
    blade: np.ndarray   # (n,2) voorspeld bladcentrum
    pin: np.ndarray
    hand: np.ndarray
    torso: np.ndarray   # (n,) romplengte px
    valid: np.ndarray


def predict(lm: Landmarks, cal: Cal, anchor: str = 'ank', anchor_win: int = 31, hand_win: int = 3) -> Prior:
    S, Hp, Wr = fill(lm.xy('sho')), fill(lm.xy('hip')), lm.xy('wri')
    A = fill(median_smooth(lm.xy(anchor), anchor_win))
    Wr = fill(median_smooth(Wr, hand_win))
    T = median_smooth(np.linalg.norm(S - Hp, axis=1)[:, None], 15)[:, 0]
    d = lm.direction
    pin = A + np.stack([-d * cal.ox * T, cal.oy * T], 1)
    dx = (pin[:, 0] - Wr[:, 0])
    blade = pin + cal.r * (pin - Wr)
    blade[:, 1] += cal.ky * np.abs(blade[:, 0] - pin[:, 0]) + cal.ky0 * T
    return Prior(lm.t, blade, pin, Wr, T, lm.present)


# ---------------------------------------------------------------- visuele verfijning: de schacht als lijn vanaf de hand
import cv2  # noqa: E402


def darkness(gray: np.ndarray, sigma: float = 7.0) -> np.ndarray:
    """Donkere dunne structuren (de schacht) positief: lokaal gemiddelde minus pixelwaarde."""
    g = gray.astype(np.float32)
    return np.abs(cv2.GaussianBlur(g, (0, 0), sigma) - g)  # absoluut: de schacht kan donker of (in de zon) licht zijn


def sample_lines(D: np.ndarray, starts: np.ndarray, dirs: np.ndarray, s: np.ndarray) -> np.ndarray:
    """starts (K,2), dirs (K,2) eenheidsvectoren, s (M,) afstanden -> (K,M) waarden van D (bilineair)."""
    xs = (starts[:, 0:1] + dirs[:, 0:1] * s[None, :]).astype(np.float32)
    ys = (starts[:, 1:2] + dirs[:, 1:2] * s[None, :]).astype(np.float32)
    return cv2.remap(D, xs, ys, cv2.INTER_LINEAR, borderMode=cv2.BORDER_CONSTANT, borderValue=0)


@dataclass
class ShaftFit:
    ok: bool
    score: float
    angle: float            # rad, richting hand -> blad
    start: np.ndarray       # gebruikte beginpunt (hand + loodrechte verschuiving)
    tip: np.ndarray         # einde van de schacht (waar het blad begint)
    length: float


def fit_shaft(D: np.ndarray, hand: np.ndarray, blade0: np.ndarray, ang_range: float = np.radians(25), ang_step: float = np.radians(1.0),
              offsets=(-10, -5, 0, 5, 10), min_score: float = 12.0, len_tol=(0.7, 1.9), frac=(0.30, 0.90),
              th_center: float | None = None, min_down: float = np.radians(16), max_len: float = 1e9, prev_th: float | None = None, bonus: float = 0.35,
              prior_pt: np.ndarray | None = None, radius: float = 1e9) -> ShaftFit:
    """Zoekt de schacht als rechte lijn vanaf de hand: hoek rond th_center (standaard de hoek van de geometrische voorspelling),
    alleen naar beneden gericht (het nabije blad ligt onder de hand; een bijna horizontale lijn is meestal de verre riem)."""
    v0 = blade0 - hand
    L0 = float(np.hypot(*v0))
    th0 = float(np.arctan2(v0[1], v0[0])) if th_center is None else th_center
    ths = th0 + np.arange(-ang_range, ang_range + 1e-9, ang_step)
    ths = np.array([t for t in ths if np.sin(t) >= np.sin(min_down)])
    if len(ths) == 0:
        return ShaftFit(False, 0, th0, hand, blade0, L0)
    dirs, starts, meta = [], [], []
    for th in ths:
        u = np.array([np.cos(th), np.sin(th)])
        n = np.array([-u[1], u[0]])
        for o in offsets:
            dirs.append(u); starts.append(hand + n * o); meta.append((th, o))
    dirs, starts = np.array(dirs), np.array(starts)
    s = np.arange(frac[0] * L0, frac[1] * L0, 2.0)
    if len(s) < 4:
        return ShaftFit(False, 0, th0, hand, blade0, L0)
    V = sample_lines(D, starts, dirs, s)
    sc = V.mean(axis=1)
    if prev_th is not None:  # lichte voorkeur voor de vorige hoek (continuïteit), zodat een lijn in het beeld niet de hele tijd wisselt
        dth = np.array([abs(np.angle(np.exp(1j * (m[0] - prev_th)))) for m in meta])
        pick = sc * (1 + bonus * np.exp(-(dth / np.radians(12)) ** 2))
    else:
        pick = sc
    if prior_pt is not None:  # alleen lijnen waarvan het uiteinde (op de verwachte lengte) dicht bij de geometrische voorspelling ligt
        ends = starts + dirs * L0
        near = np.hypot(*(ends - prior_pt).T) <= radius
        if not near.any():
            return ShaftFit(False, 0, th0, hand, blade0, L0)
        pick = np.where(near, pick, -1.0)
    k = int(np.argmax(pick))
    th, o = meta[k]
    u, st = dirs[k], starts[k]
    # eind van de schacht: laatste afstand waar het gladgestreken profiel boven 40% van het mediane profiel van de lijn blijft
    s2 = np.arange(0.3 * L0, min(len_tol[1] * L0, max_len), 2.0)
    prof = sample_lines(D, st[None, :], u[None, :], s2)[0]
    prof = np.convolve(prof, np.ones(7) / 7, mode='same')
    ref = float(np.median(prof[(s2 > frac[0] * L0) & (s2 < frac[1] * L0)]))
    good = (prof > 0.4 * ref) & (s2 >= len_tol[0] * L0)
    # het einde: vanaf len_tol[0]*L0 naar buiten doorlopen zolang er binnen 'gap' px weer genoeg contrast is
    end = len_tol[0] * L0
    gap, last_good = 80.0, None
    for sv, g in zip(s2, prof > 0.4 * ref):
        if sv < len_tol[0] * L0:
            continue
        if g:
            end = sv
            last_good = sv
        elif last_good is not None and sv - last_good > gap:
            break
        elif last_good is None and sv - len_tol[0] * L0 > gap:
            break
    tip = st + u * end
    return ShaftFit(bool(sc[k] >= min_score), float(sc[k]), float(th), st, tip, float(end))


# ---------------------------------------------------------------- reeks over de tijd
class OneEuro:
    """One Euro-filter voor een 2D-punt in pixels (zelfde ontwerp als lab/src/analysis/oneEuro.ts; beta omgerekend naar px/s)."""

    def __init__(self, min_cutoff: float = 1.5, beta: float = 20 / 1920, d_cutoff: float = 1.0):
        self.mc, self.beta, self.dc = min_cutoff, beta, d_cutoff
        self.x = None
        self.dx = np.zeros(2)
        self.t = 0.0

    @staticmethod
    def _a(cut: float, dt: float) -> float:
        tau = 1 / (2 * np.pi * cut)
        return 1 / (1 + tau / dt)

    def __call__(self, x: np.ndarray, t: float) -> np.ndarray:
        x = np.asarray(x, float)
        if self.x is None:
            self.x, self.t = x.copy(), t
            return x
        dt = max(t - self.t, 1e-3)
        dx = (x - self.x) / dt
        ad = self._a(self.dc, dt)
        self.dx = ad * dx + (1 - ad) * self.dx
        cut = self.mc + self.beta * float(np.hypot(*self.dx))
        a = self._a(cut, dt)
        self.x = a * x + (1 - a) * self.x
        self.t = t
        return self.x.copy()


@dataclass
class Track:
    t: np.ndarray
    hand: np.ndarray
    prior: np.ndarray     # geometrische voorspelling (n,2)
    tip: np.ndarray       # visuele schachteinde (n,2), NaN als geen fit
    ok: np.ndarray        # bool
    score: np.ndarray
    angle: np.ndarray
    src: list = field(default_factory=list)  # 'vision' | 'held' | 'prior'
    centre: np.ndarray | None = None          # uiteindelijk (gladgestreken) inset-midden
    torso: np.ndarray | None = None


def run_sequence(video_path: str, lm: Landmarks, cal: Cal, t0: float, t1: float, anchor: str = 'foot', log=print, gate_T: float | None = None,
                 ang_range_track: float = np.radians(14), ang_range_search: float = np.radians(32), lost_after: int = 8) -> Track:
    from . import video
    pr = predict(lm, cal, anchor=anchor)
    n = len(lm.t)
    tip = np.full((n, 2), np.nan)
    ok = np.zeros(n, bool)
    score = np.zeros(n)
    angle = np.full(n, np.nan)
    state_th, state_len, lost = None, None, 0
    info = video.probe(video_path)
    for i, mt, img in video.grid_frames(video_path, lm.fps, min(t1, info.duration)):
        if mt < t0 - 1 / lm.fps or i >= n:
            continue
        hand, T = pr.hand[i], pr.torso[i]
        if not np.isfinite(hand).all() or not np.isfinite(T):
            lost += 1
            continue
        D = darkness(cv2.cvtColor(img, cv2.COLOR_BGR2GRAY))
        b0 = pr.blade[i]
        # lengte van hand tot blad ligt (skiff, zijaanzicht) ruwweg tussen 2.5 en 5.5 romplengtes; begrens de voorspelling daarop
        v = b0 - hand
        Lp = float(np.hypot(*v))
        if not np.isfinite(Lp) or Lp < 1e-6:
            continue
        b0 = hand + v / Lp * float(np.clip(Lp, 3.0 * T, 4.5 * T))
        # altijd een brede zoektocht (alle richtingen naar beneden, vanaf 16 graden); de vorige hoek geeft een lichte voorkeur
        Lref = state_len if (state_len is not None and lost < lost_after) else float(np.hypot(*(b0 - hand)))
        b0 = hand + np.array([np.cos(0.6), np.sin(0.6)]) * Lref if state_th is None else hand + np.array([np.cos(state_th), np.sin(state_th)]) * Lref
        fit = fit_shaft(D, hand, b0, ang_range=np.radians(90), th_center=np.radians(90), len_tol=(0.8, 1.3) if state_len else (0.7, 1.9),
                        max_len=5.5 * T, prev_th=state_th if lost < lost_after else None,
                        prior_pt=pr.blade[i] if gate_T else None, radius=(gate_T or 0) * T)
        if fit.ok:
            tip[i], ok[i], score[i], angle[i] = fit.tip, True, fit.score, fit.angle
            state_th, state_len, lost = fit.angle, fit.length, 0
        else:
            lost += 1
            if lost >= lost_after:
                state_th = state_len = None
        if i % 60 == 0:
            log(f'  blade frame {i} t={mt:.2f} ok={fit.ok} score={fit.score:.1f}')
    return Track(lm.t, pr.hand, pr.blade, tip, ok, score, angle, torso=pr.torso)


def calibrate(lm: Landmarks, tr: Track, cal0: Cal, anchor: str = 'foot', min_score: float = 20.0) -> Cal:
    """Past de dol-offset (ox, oy), r, ky en ky0 aan op de visuele bladposities (alleen goede fits): zo wordt de voorspelling per clip
    gekalibreerd uit de eigen beelden. (Een klik van de gebruiker op het blad in enkele frames zou hetzelfde doen.)"""
    from scipy.optimize import least_squares
    sel = tr.ok & (tr.score >= min_score)
    idx = np.flatnonzero(sel)
    if len(idx) < 20:
        return cal0

    def resid(p):
        c = Cal(ox=p[0], oy=p[1], r=p[2], ky=p[3], ky0=p[4])
        pr = predict(lm, c, anchor=anchor)
        d = pr.blade[idx] - tr.tip[idx]
        return (d / pr.torso[idx, None]).ravel()

    p0 = [cal0.ox, cal0.oy, cal0.r, cal0.ky, cal0.ky0]
    lo, hi = [-1.5, -1.5, 2.0, -0.4, -0.6], [1.5, 1.5, 2.6, 0.4, 0.6]  # ruim maar fysiek: r = 2.0-2.6
    res = least_squares(resid, p0, bounds=(lo, hi), loss='soft_l1', f_scale=0.5)
    return Cal(ox=float(res.x[0]), oy=float(res.x[1]), r=float(res.x[2]), ky=float(res.x[3]), ky0=float(res.x[4]))


def finalize_centres(tr: Track, hold_frames: int = 9, fps: float = 30.0, beta: float = 0.0) -> Track:
    """Maakt het inset-midden per frame: visie waar die er is, kort vasthouden bij een gat, daarna terug naar de (gekalibreerde)
    voorspelling; vervolgens One Euro-gladstrijken. Voor de overgang visie->voorspelling wordt de laatste afwijking uitgefaded."""
    n = len(tr.t)
    centre = np.full((n, 2), np.nan)
    src = ['prior'] * n
    last, last_i, off = None, -999, np.zeros(2)
    for i in range(n):
        if tr.ok[i]:
            centre[i] = tr.tip[i]
            if beta > 0 and np.isfinite(tr.prior[i]).all():
                # hybride: de richting komt van de schacht (zeer betrouwbaar), de lengte deels van de geometrische voorspelling
                v = tr.tip[i] - tr.hand[i]
                Lv = float(np.hypot(*v))
                Lp = float(np.hypot(*(tr.prior[i] - tr.hand[i])))
                if Lv > 1e-6:
                    centre[i] = tr.hand[i] + v / Lv * ((1 - beta) * Lv + beta * Lp)
            src[i] = 'vision'
            last, last_i = tr.tip[i], i
            off = tr.tip[i] - tr.prior[i]
        elif last is not None and i - last_i <= hold_frames:
            fade = 1 - (i - last_i) / (hold_frames + 1)
            centre[i] = tr.prior[i] + off * fade if np.isfinite(tr.prior[i]).all() else last
            src[i] = 'held'
        elif np.isfinite(tr.prior[i]).all():
            centre[i] = tr.prior[i]
    # gaten (NaN) opvullen
    centre = fill(centre)
    f = OneEuro()
    out = np.array([f(centre[i], tr.t[i]) for i in range(n)])
    tr.centre, tr.src = out, src
    return tr


# ---------------------------------------------------------------- blad-in/uit-water-signaal en events (fase 1d, signaal)
def depth_signal(marker: np.ndarray, pin: np.ndarray, torso: np.ndarray, t: np.ndarray, ok: np.ndarray, smooth_frames: int = 5):
    """Blad-diepte-proxy: verticale positie van het zichtbare schachteinde t.o.v. de dol in romplengtes (groot = laag = in het water).
    Daarna per clip genormaliseerd naar 0..1 met het 10e en 90e percentiel (s ~ 'blad in het water'; geen absolute waterlijn nodig)."""
    d = (marker[:, 1] - pin[:, 1]) / torso
    d = np.where(ok, d, np.nan)
    d = median_smooth(fill(d[:, None]), smooth_frames)[:, 0]
    lo, hi = np.nanpercentile(d[ok], 10), np.nanpercentile(d[ok], 90)
    s = np.clip((d - lo) / max(hi - lo, 1e-6), 0, 1)
    return d, s, dict(lo=float(lo), hi=float(hi))


def detect_events(t: np.ndarray, s: np.ndarray, hi_thr: float = 0.65, lo_thr: float = 0.35, mid: float = 0.5, min_sep: float = 0.6):
    """Hysterese: catch = s stijgt door `mid` nadat s onder `lo_thr` was, finish = s daalt door `mid` nadat s boven `hi_thr` was.
    Tijd = lineair geïnterpoleerd kruispunt. Vertrouwen = hoe ver s binnen +-0.2 s van het kruispunt verandert (0..1)."""
    events = []
    state = None  # 'low' of 'high'
    for i in range(1, len(t)):
        if s[i] <= lo_thr:
            state = 'low'
        elif s[i] >= hi_thr:
            state = 'high'
        if state == 'low' and s[i - 1] < mid <= s[i]:
            ts = t[i - 1] + (mid - s[i - 1]) / max(s[i] - s[i - 1], 1e-9) * (t[i] - t[i - 1])
            events.append(['catch', float(ts)])
            state = 'mid-up'
        elif state == 'high' and s[i - 1] > mid >= s[i]:
            ts = t[i - 1] + (s[i - 1] - mid) / max(s[i - 1] - s[i], 1e-9) * (t[i] - t[i - 1])
            events.append(['finish', float(ts)])
            state = 'mid-down'
    out = []
    for typ, te in events:
        if out and te - out[-1]['timeSec'] < min_sep and out[-1]['type'] == typ:
            continue
        a, b = np.interp(te - 0.2, t, s), np.interp(te + 0.2, t, s)
        conf = float(np.clip(abs(b - a), 0, 1))
        out.append(dict(type=typ, timeSec=round(te, 4), confidence=round(conf, 3)))
    return out


def angle_events(t: np.ndarray, th: np.ndarray, direction: int, min_sep: float = 1.2):
    """Referentie: extremen van de riemhoek (peaks/valleys van de gladde hoek). Welke extreem = catch hangt af van de kijkrichting;
    we nemen als catch het extreem waar de riem het meest naar de boeg staat (dx hand->tip het meest negatief in de richting)."""
    from scipy.signal import find_peaks
    a = np.degrees(th) * (1 if direction == 1 else -1)
    pk, _ = find_peaks(a, distance=int(min_sep * 30), prominence=15)
    vl, _ = find_peaks(-a, distance=int(min_sep * 30), prominence=15)
    return ([dict(type='catch', timeSec=float(t[i]), confidence=1.0) for i in pk], [dict(type='finish', timeSec=float(t[i]), confidence=1.0) for i in vl])


def score_events(events: list[dict], gt: dict, tol: float = 0.4, gaps=()) -> dict:
    """Zelfde definities als lab/eval/score.mjs (scoreStrokes): koppeling dichtstbijzijnde vrije detectie binnen tol; extra = niet gekoppelde detecties binnen het geannoteerde bereik."""
    gc = sorted(e['timeSec'] for e in gt['events'] if e['type'] == 'catch')
    gf = sorted(e['timeSec'] for e in gt['events'] if e['type'] == 'finish')
    rng = (gc[0] - 0.5, gc[-1] + 0.5)
    inr = lambda x: rng[0] - tol <= x <= rng[1] + tol and not any(a <= x <= b for a, b in gaps)
    res = {}
    for typ, ref in (('catch', gc), ('finish', gf)):
        det = sorted(e['timeSec'] for e in events if e['type'] == typ and inr(e['timeSec']))
        used, diffs = set(), []
        for r in ref:
            best, bd = -1, 1e9
            for j, d in enumerate(det):
                if j not in used and abs(d - r) < bd:
                    best, bd = j, abs(d - r)
            if best >= 0 and bd <= tol:
                used.add(best)
                diffs.append((det[best] - r) * 1000)
        a = np.abs(diffs) if diffs else np.array([])
        res[typ] = dict(ref=len(ref), matched=len(diffs), recall=len(diffs) / max(len(ref), 1), extra=len(det) - len(used),
                        extra_fraction=(len(det) - len(used)) / max(len(ref), 1), median_abs_ms=float(np.median(a)) if len(a) else None,
                        p90_abs_ms=float(np.percentile(a, 90)) if len(a) else None, offset_ms=float(np.median(diffs)) if diffs else None,
                        offset_iqr_ms=float(np.percentile(diffs, 75) - np.percentile(diffs, 25)) if len(diffs) > 2 else None)
    return res


def refine_with_depth(ev_angle: list[dict], t: np.ndarray, s: np.ndarray, win_catch=(-0.3, 0.5), win_finish=(-0.6, 0.2)):
    """Typ en grove tijd uit de riemhoek-extremen; de precieze tijd uit het blad-diepte-signaal: catch = steilste stijging van s (blad zakt het water in)
    binnen het venster rond een hoek-piek, finish = steilste daling van s (blad komt uit het water) rond een hoek-dal. Vertrouwen = hoogte van de sprong."""
    ds = np.gradient(s, t)
    out = []
    for e in ev_angle:
        a, b = (win_catch if e['type'] == 'catch' else win_finish)
        m = (t >= e['timeSec'] + a) & (t <= e['timeSec'] + b)
        if m.sum() < 3:
            out.append(e)
            continue
        k = np.flatnonzero(m)[int(np.argmax(ds[m]) if e['type'] == 'catch' else np.argmin(ds[m]))]
        jump = abs(np.interp(t[k] + 0.2, t, s) - np.interp(t[k] - 0.2, t, s))
        out.append(dict(type=e['type'], timeSec=round(float(t[k]), 4), confidence=round(float(np.clip(jump, 0, 1)), 3)))
    return out
