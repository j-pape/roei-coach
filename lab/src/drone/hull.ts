// Rompdetectie in bovenaanzicht: de romp is een lang, smal, helder object op donker water. Klassieke beeldverwerking (drempel,
// samenhangende componenten, hoofdassen), geen model: draait later 1-op-1 op Android (CPU, offline).
import type { BoatPose, GrayFrame } from './types'

export interface HullOptions {
  /** Halve venstergrootte als fractie van de beeldbreedte/-hoogte rond de vorige positie. */
  winFracX: number
  winFracY: number
  /** Drempel = gemiddelde + k * standaardafwijking van het venster. */
  k: number
  minArea: number
  minElong: number
  /** Straal (px) van het lokale gemiddelde voor de contrastkaart (top-hat). */
  blurR: number
  /** Ondergrens van de contrastdrempel (grijswaarden). */
  minContrast: number
}
export const DEFAULT_HULL_OPTS: HullOptions = { winFracX: 0.18, winFracY: 0.3, k: 2.5, minArea: 25, minElong: 3, blurR: 10, minContrast: 14 }

export interface HullDebug { x0: number; y0: number; w: number; h: number; mask: Uint8Array; chosen: Uint8Array }

/** Detecteer de romp. `prev` = vorige middelpunt (anders beeldmidden). Geeft null als niets lang en helder genoeg is. */
export function detectHull(f: GrayFrame, prev: { cx: number; cy: number } | null, o: HullOptions = DEFAULT_HULL_OPTS, dbg?: { out?: HullDebug }): BoatPose | null {
  const pcx = prev?.cx ?? f.w / 2, pcy = prev?.cy ?? f.h / 2
  const x0 = Math.max(0, Math.round(pcx - o.winFracX * f.w)), x1 = Math.min(f.w, Math.round(pcx + o.winFracX * f.w))
  const y0 = Math.max(0, Math.round(pcy - o.winFracY * f.h)), y1 = Math.min(f.h, Math.round(pcy + o.winFracY * f.h))
  const w = x1 - x0, h = y1 - y0
  if (w < 20 || h < 20) return null
  // lokaal contrast: pixel min lokaal gemiddelde (integraalbeeld); de romp is helder t.o.v. de omgeving, ook bij verschillende belichting
  const R = o.blurR
  const iw = w + 1
  const integ = new Float64Array(iw * (h + 1))
  for (let y = 0; y < h; y++) {
    let row = 0
    for (let x = 0; x < w; x++) { row += f.data[(y + y0) * f.w + x + x0]!; integ[(y + 1) * iw + x + 1] = integ[y * iw + x + 1]! + row }
  }
  const g = new Float32Array(w * h)
  let s = 0, s2 = 0
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const xa = Math.max(0, x - R), xb = Math.min(w, x + R + 1), ya = Math.max(0, y - R), yb = Math.min(h, y + R + 1)
    const m = (integ[yb * iw + xb]! - integ[ya * iw + xb]! - integ[yb * iw + xa]! + integ[ya * iw + xa]!) / ((xb - xa) * (yb - ya))
    const v = f.data[(y + y0) * f.w + x + x0]! - m
    g[y * w + x] = v; s += v; s2 += v * v
  }
  const n = w * h
  const mean = s / n, sd = Math.sqrt(Math.max(1, s2 / n - mean * mean))
  const thr = Math.max(o.minContrast, mean + o.k * sd)
  const mask = new Uint8Array(w * h)
  for (let i = 0; i < n; i++) mask[i] = g[i]! > thr ? 1 : 0
  // componenten
  const lab = new Int32Array(w * h).fill(-1)
  const stack: number[] = []
  let best: { pts: number[]; score: number } | null = null
  for (let i0 = 0; i0 < w * h; i0++) {
    if (!mask[i0] || lab[i0] !== -1) continue
    const pts: number[] = []
    stack.push(i0); lab[i0] = i0
    while (stack.length) {
      const i = stack.pop()!
      pts.push(i)
      const x = i % w, y = (i / w) | 0
      for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) {
        const xx = x + dx, yy = y + dy
        if (xx < 0 || yy < 0 || xx >= w || yy >= h) continue
        const j = yy * w + xx
        if (mask[j] && lab[j] === -1) { lab[j] = i0; stack.push(j) }
      }
    }
    if (pts.length < o.minArea) continue
    const st = pca(pts, w)
    if (st.elong < o.minElong) continue
    const dist = Math.hypot(st.mx + x0 - pcx, st.my + y0 - pcy)
    const score = Math.min(pts.length, 4000) * Math.min(st.elong, 10) / (1 + (dist / (0.25 * f.h)) ** 2)
    if (!best || score > best.score) best = { pts, score }
  }
  if (!best) return null
  let pts = best.pts
  let st = pca(pts, w)
  // verfijnen: (1) alleen pixels dicht bij de as (blad/riem/roeier eraf), (2) fragmenten van de romp langs dezelfde as erbij (corridor)
  for (let pass = 0; pass < 5; pass++) {
    const c = Math.cos(st.ang), sn = Math.sin(st.ang)
    if (pass === 0) {
      const perp = pts.map((i) => Math.abs(-sn * ((i % w) - st.mx) + c * (((i / w) | 0) - st.my)))
      const sorted = perp.slice().sort((a, b) => a - b)
      const lim = Math.max(2.5, 2.5 * sorted[sorted.length >> 1]! + 1)
      const keep = pts.filter((_, k) => perp[k]! <= lim)
      if (keep.length < o.minArea / 2) break
      pts = keep
    } else if (pass === 2 || pass === 4) {
      // brede stukken (roeier, rigger, dollen) eruit: alleen de smalle romp bepaalt de as
      const c2 = Math.cos(st.ang), s2 = Math.sin(st.ang)
      const cnt = new Map<number, number>()
      const kOf = (i: number) => Math.round(c2 * ((i % w) - st.mx) + s2 * (((i / w) | 0) - st.my))
      for (const i of pts) cnt.set(kOf(i), (cnt.get(kOf(i)) ?? 0) + 1)
      const vals = [...cnt.values()].sort((a, b) => a - b)
      const lim = 1.6 * vals[vals.length >> 1]! + 1
      const keep = pts.filter((i) => cnt.get(kOf(i))! <= lim)
      if (keep.length >= o.minArea / 2) pts = keep
    } else {
      const al = pts.map((i) => c * ((i % w) - st.mx) + sn * (((i / w) | 0) - st.my)).sort((a, b) => a - b)
      const len = al[al.length - 1]! - al[0]!
      const half = Math.max(len, 50) * 0.9, cw = Math.max(3.5, Math.min(8, 2 * Math.sqrt(st.l2) + 2))
      const grown: number[] = []
      for (let i = 0; i < w * h; i++) {
        if (!mask[i]) continue
        const dx = (i % w) - st.mx, dy = ((i / w) | 0) - st.my
        if (Math.abs(-sn * dx + c * dy) <= cw && Math.abs(c * dx + sn * dy) <= half) grown.push(i)
      }
      if (grown.length >= pts.length) pts = grown
    }
    st = pca(pts, w)
  }
  const c = Math.cos(st.ang), sn = Math.sin(st.ang)
  const along = pts.map((i) => c * ((i % w) - st.mx) + sn * (((i / w) | 0) - st.my)).sort((a, b) => a - b)
  const lo = along[Math.floor(along.length * 0.02)]!, hi = along[Math.floor(along.length * 0.98)]!
  const mid = (lo + hi) / 2
  const perpAll = pts.map((i) => -sn * ((i % w) - st.mx) + c * (((i / w) | 0) - st.my))
  const widthPx = 2 * Math.sqrt(perpAll.reduce((a, b) => a + b * b, 0) / perpAll.length)
  if (dbg) {
    const chosen = new Uint8Array(w * h)
    for (const i of pts) chosen[i] = 1
    dbg.out = { x0, y0, w, h, mask, chosen }
  }
  const lengthPx = hi - lo
  const cs = pts.map((i) => g[i]!).sort((a, b) => a - b)
  const ptsContrast = cs[cs.length >> 1]!
  return {
    cx: st.mx + x0 + c * mid, cy: st.my + y0 + sn * mid, axisRad: st.ang, lengthPx, widthPx,
    quality: Math.min(1, st.elong / 12) * Math.min(1, pts.length / 400),
    contrast: ptsContrast,
  }
}

function pca(pts: number[], w: number): { mx: number; my: number; ang: number; elong: number; l2: number } {
  let mx = 0, my = 0
  for (const i of pts) { mx += i % w; my += (i / w) | 0 }
  mx /= pts.length; my /= pts.length
  let sxx = 0, syy = 0, sxy = 0
  for (const i of pts) { const dx = (i % w) - mx, dy = ((i / w) | 0) - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
  sxx /= pts.length; syy /= pts.length; sxy /= pts.length
  const tr = sxx + syy, det = sxx * syy - sxy * sxy
  const disc = Math.sqrt(Math.max(0, tr * tr / 4 - det))
  const l1 = tr / 2 + disc, l2 = Math.max(1e-6, tr / 2 - disc)
  return { mx, my, ang: 0.5 * Math.atan2(2 * sxy, sxx - syy), elong: Math.sqrt(l1 / l2), l2 }
}
