// Kandidaat-definities voor catch en finish (zie catch-finish-eval.mjs). Elke kandidaat: fn(S, ankerTijd, parameter, kind) -> tijd (s) of NaN.
// S = signalen van een clip (t, hx, hy, hipx, kneeA, elbA, shx, wrx; gladgestreken landmarks van de app, hx/hy/... in romplengtes). Zoekvensters zijn relatief aan het anker
// (de app-extremum op de handpositie: catch = max, finish = min). Er wordt geen ground truth gebruikt.

const cache = new WeakMap()
/** Gladgestreken signaal (Gauss, sigma in s) als {t, v}-lijst, en de afgeleide (centrale differentie over buursamples, niet over gaten > 0,25 s). */
function series(S, key, sigma) {
  let m = cache.get(S)
  if (!m) cache.set(S, (m = new Map()))
  const k = `${key}@${sigma}`
  if (m.has(k)) return m.get(k)
  const raw = []
  for (let i = 0; i < S.t.length; i++) if (S[key][i] !== null && S[key][i] !== undefined) raw.push({ t: S.t[i], v: S[key][i] })
  const sm = raw.length > 4 ? S.gauss(raw, sigma) : []
  const d = sm.map((s, i) => {
    const a = sm[Math.max(0, i - 1)], b = sm[Math.min(sm.length - 1, i + 1)]
    return { t: s.t, v: b.t - a.t > 0 && b.t - a.t < 0.25 ? (b.v - a.v) / (b.t - a.t) : NaN }
  })
  const out = { sm, d }
  m.set(k, out)
  return out
}

/** Extremum (max/min) van een lijst binnen [t0, t1], parabool-verfijnd. */
export function extremum(arr, t0, t1, kind) {
  let best = -1
  for (let i = 0; i < arr.length; i++) {
    const s = arr[i]
    if (s.t < t0 || s.t > t1 || !Number.isFinite(s.v)) continue
    if (best < 0 || (kind === 'max' ? s.v > arr[best].v : s.v < arr[best].v)) best = i
  }
  if (best < 0) return { t: NaN, v: NaN }
  const c = arr[best]
  if (best === 0 || best === arr.length - 1) return { t: c.t, v: c.v }
  const a = arr[best - 1], b = arr[best + 1]
  if (![a.v, b.v].every(Number.isFinite) || c.t - a.t > 0.25 || b.t - c.t > 0.25) return { t: c.t, v: c.v }
  const denom = (a.t - c.t) * (a.t - b.t) * (c.t - b.t)
  if (denom === 0) return { t: c.t, v: c.v }
  const A = (b.t * (c.v - a.v) + c.t * (a.v - b.v) + a.t * (b.v - c.v)) / denom
  const B = (b.t * b.t * (a.v - c.v) + c.t * c.t * (b.v - a.v) + a.t * a.t * (c.v - b.v)) / denom
  if (A === 0) return { t: c.t, v: c.v }
  const ts = -B / (2 * A)
  return ts > a.t && ts < b.t ? { t: ts, v: c.v } : { t: c.t, v: c.v }
}

/** Laatste tijd vóór `tPeak` (terug vanaf de piek, binnen `maxBack`) waarop de lijst onder `level` komt (stijgende flank: begin van de beweging); lineair geïnterpoleerd. */
function onsetBefore(arr, tPeak, level, maxBack, above) {
  let i = arr.findIndex((s) => s.t >= tPeak)
  if (i < 0) return NaN
  for (; i > 0 && arr[i].t > tPeak - maxBack; i--) {
    const x = arr[i - 1], y = arr[i]
    if (!Number.isFinite(x.v) || !Number.isFinite(y.v)) continue
    const hit = above ? x.v < level && y.v >= level : x.v > level && y.v <= level
    if (hit) return x.t + ((level - x.v) / (y.v - x.v)) * (y.t - x.t)
  }
  return NaN
}
/** Eerste tijd na `tPeak` waarop de lijst onder (of boven) `level` komt (afnemende flank); lineair geïnterpoleerd. */
function offsetAfter(arr, tPeak, level, maxFwd, below) {
  let i = arr.findIndex((s) => s.t >= tPeak)
  if (i < 0) return NaN
  for (; i < arr.length - 1 && arr[i].t < tPeak + maxFwd; i++) {
    const x = arr[i], y = arr[i + 1]
    if (!Number.isFinite(x.v) || !Number.isFinite(y.v)) continue
    const hit = below ? x.v > level && y.v <= level : x.v < level && y.v >= level
    if (hit) return x.t + ((level - x.v) / (y.v - x.v)) * (y.t - x.t)
  }
  return NaN
}

function nearest(list, t) { let b = NaN; for (const x of list) if (!(Math.abs(x - t) >= Math.abs(b - t))) b = x; return Math.abs(b - t) < 0.7 ? b : NaN }
const W_BACK = 0.6, W_FWD = 0.2, W_FWD_C = 0.45

export const CANDIDATES = [
  { id: 'C0', kind: 'catch', label: 'app: handpositie maximum (huidige definitie)', fn: (S, a) => a },
  { id: 'C1', kind: 'catch', label: 'hand stijgt het snelst (verticale handsnelheid maximaal)', fn: (S, a) => extremum(series(S, 'hy', 0.08).d, a - W_BACK, a + W_FWD_C, 'max').t },
  { id: 'C1b', kind: 'catch', label: 'als C1, sterker gladgestreken (sigma 0,12 s)', fn: (S, a) => extremum(series(S, 'hy', 0.12).d, a - W_BACK, a + W_FWD_C, 'max').t },
  { id: 'C1c', kind: 'catch', label: 'als C1, lichter gladgestreken (sigma 0,05 s)', fn: (S, a) => extremum(series(S, 'hy', 0.05).d, a - W_BACK, a + W_FWD_C, 'max').t },
  { id: 'C1d', kind: 'catch', label: 'als C1, hoogte t.o.v. de heup i.p.v. de schouder', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - W_BACK, a + W_FWD_C, 'max').t },
  { id: 'C1e', kind: 'catch', label: 'als C1, absolute polshoogte (geen romp-referentie)', fn: (S, a) => extremum(series(S, 'hya', 0.08).d, a - W_BACK, a + W_FWD_C, 'max').t },
  { id: 'C1f', kind: 'catch', label: 'C1d, smaller zoekvenster (-0,5 / +0,3 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.5, a + 0.3, 'max').t },
  { id: 'C1g', kind: 'catch', label: 'C1d, ruimer zoekvenster (-0,8 / +0,6 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.8, a + 0.6, 'max').t },
  { id: 'C1h', kind: 'catch', label: 'C1d, symmetrisch venster (-0,45 / +0,45 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.45, a + 0.45, 'max').t },
  { id: 'C9', kind: 'catch', label: 'vaste verschuiving van de app-catch (LOCO, s)', grid: [-0.35, -0.3, -0.25, -0.2, -0.15, -0.1, -0.05, 0, 0.05], fn: (S, a, p) => a + p },
  { id: 'CI', kind: 'catch', label: 'implementatie in de analyse (strokes.eventDefinition = blade; hoort gelijk te zijn aan C1d)', fn: (S, a) => nearest(S.implCatches, a) },
  { id: 'C2', kind: 'catch', label: 'handsnelheid naar voren zakt onder fractie van de piek (na de piek)', grid: [0.5, 0.25, 0.1], fn: (S, a, f) => {
    const v = series(S, 'hx', 0.06).d
    const pk = extremum(v, a - 1.0, a, 'max')
    return Number.isFinite(pk.t) ? offsetAfter(v, pk.t, f * pk.v, 1.0, true) : NaN } },
  { id: 'C3', kind: 'catch', label: 'kniehoek minimum (benen het meest samengevouwen)', fn: (S, a) => extremum(series(S, 'kneeA', 0.06).sm, a - W_BACK, a + 0.3, 'min').t },
  { id: 'C4', kind: 'catch', label: 'zitting (heup t.o.v. enkel) het verst naar voren', fn: (S, a) => extremum(series(S, 'hipx', 0.06).sm, a - W_BACK, a + 0.3, 'max').t },
  { id: 'C5', kind: 'catch', label: 'zitting begint naar achteren: snelheid boven fractie van de piek', grid: [0.5, 0.25], fn: (S, a, f) => {
    const v = series(S, 'hipx', 0.08).d
    const pk = extremum(v, a - 0.2, a + 0.9, 'min') // piek achterwaartse snelheid na de catch
    if (!Number.isFinite(pk.t)) return NaN
    return onsetBefore(v, pk.t, f * pk.v, 0.9, false) } },
  { id: 'C6', kind: 'catch', label: 'hand hoogste punt (verticaal maximum)', fn: (S, a) => extremum(series(S, 'hy', 0.08).sm, a - W_BACK, a + W_FWD, 'max').t },
  { id: 'C7', kind: 'catch', label: 'begin handstijging: stijgsnelheid boven fractie van de piek', grid: [0.5, 0.25], fn: (S, a, f) => {
    const v = series(S, 'hy', 0.08).d
    const pk = extremum(v, a - W_BACK, a + W_FWD_C, 'max')
    return Number.isFinite(pk.t) ? onsetBefore(v, pk.t, f * pk.v, 0.5, true) : NaN } },
  { id: 'C8', kind: 'catch', label: 'gemiddelde van C1 (handstijging) en C4 (zitting)', fn: (S, a) => {
    const x = extremum(series(S, 'hy', 0.08).d, a - W_BACK, a + W_FWD_C, 'max').t
    const y = extremum(series(S, 'hipx', 0.06).sm, a - W_BACK, a + 0.3, 'max').t
    return (x + y) / 2 } },

  { id: 'F0', kind: 'finish', label: 'app: handpositie minimum (huidige definitie)', fn: (S, a) => a },
  { id: 'F1', kind: 'finish', label: 'hand zakt het snelst (verticale handsnelheid minimaal)', fn: (S, a) => extremum(series(S, 'hy', 0.08).d, a - W_BACK, a + W_FWD, 'min').t },
  { id: 'F1b', kind: 'finish', label: 'als F1, sterker gladgestreken (sigma 0,12 s)', fn: (S, a) => extremum(series(S, 'hy', 0.12).d, a - W_BACK, a + W_FWD, 'min').t },
  { id: 'F1c', kind: 'finish', label: 'als F1, lichter gladgestreken (sigma 0,05 s)', fn: (S, a) => extremum(series(S, 'hy', 0.05).d, a - W_BACK, a + W_FWD, 'min').t },
  { id: 'F1d', kind: 'finish', label: 'als F1, hoogte t.o.v. de heup i.p.v. de schouder', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - W_BACK, a + W_FWD, 'min').t },
  { id: 'F1e', kind: 'finish', label: 'als F1, absolute polshoogte (geen romp-referentie)', fn: (S, a) => extremum(series(S, 'hya', 0.08).d, a - W_BACK, a + W_FWD, 'min').t },
  { id: 'F1f', kind: 'finish', label: 'F1d, smaller zoekvenster (-0,5 / +0,1 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.5, a + 0.1, 'min').t },
  { id: 'F1g', kind: 'finish', label: 'F1d, ruimer zoekvenster (-0,8 / +0,4 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.8, a + 0.4, 'min').t },
  { id: 'F1h', kind: 'finish', label: 'F1d, symmetrisch venster (-0,45 / +0,45 s)', fn: (S, a) => extremum(series(S, 'hyh', 0.08).d, a - 0.45, a + 0.45, 'min').t },
  { id: 'F9', kind: 'finish', label: 'vaste verschuiving van de app-finish (LOCO, s)', grid: [-0.35, -0.3, -0.25, -0.2, -0.15, -0.1, -0.05, 0, 0.05], fn: (S, a, p) => a + p },
  { id: 'FI', kind: 'finish', label: 'implementatie in de analyse (strokes.eventDefinition = blade; hoort gelijk te zijn aan F1d)', fn: (S, a) => nearest(S.implFinishes, a) },
  { id: 'F2', kind: 'finish', label: 'handsnelheid naar achteren zakt onder fractie van de piek (na de piek)', grid: [0.5, 0.25, 0.1], fn: (S, a, f) => {
    const v = series(S, 'hx', 0.06).d
    const pk = extremum(v, a - 0.9, a, 'min')
    return Number.isFinite(pk.t) ? offsetAfter(v, pk.t, f * pk.v, 0.9, false) : NaN } },
  { id: 'F3', kind: 'finish', label: 'ellebooghoek minimum', fn: (S, a) => extremum(series(S, 'elbA', 0.06).sm, a - W_BACK, a + 0.3, 'min').t },
  { id: 'F4', kind: 'finish', label: 'kniehoek maximum (benen gestrekt)', fn: (S, a) => extremum(series(S, 'kneeA', 0.06).sm, a - W_BACK, a + 0.3, 'max').t },
  { id: 'F5', kind: 'finish', label: 'begin handdaling: daalsnelheid boven fractie van de piek', grid: [0.5, 0.25], fn: (S, a, f) => {
    const v = series(S, 'hy', 0.08).d
    const pk = extremum(v, a - W_BACK, a + W_FWD, 'min')
    return Number.isFinite(pk.t) ? onsetBefore(v, pk.t, f * pk.v, 0.5, false) : NaN } },
  { id: 'F6', kind: 'finish', label: 'hand laagste/hoogste: verticaal minimum', fn: (S, a) => extremum(series(S, 'hy', 0.08).sm, a - W_BACK, a + 0.3, 'min').t },
  { id: 'F7', kind: 'finish', label: 'zitting (heup t.o.v. enkel) minimum', fn: (S, a) => extremum(series(S, 'hipx', 0.06).sm, a - W_BACK, a + 0.3, 'min').t },
]

/** Combinaties voor de verhoudingstabel. */
export const PAIRS = [['C0', 'F0'], ['C1', 'F1'], ['C1b', 'F1b'], ['C1d', 'F1d'], ['CI', 'FI'], ['CI', 'F9'], ['C9', 'F9'], ['C1f', 'F1f'], ['C1g', 'F1g'], ['C1h', 'F1h'], ['C1e', 'F1e'], ['C1', 'F0'], ['C0', 'F1'], ['C4', 'F1'], ['C8', 'F1'], ['C2', 'F2'], ['C7', 'F5'], ['C3', 'F1']]
