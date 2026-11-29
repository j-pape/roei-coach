// Romp-volgen (translatie-alleen): bootverplaatsing per frame uit het beeld, zonder DOM. Neemt grijswaardenbuffers.
// Pyramidale Lucas-Kanade op Shi-Tomasi-punten in een lichte strook rond de heup, lichaam uitgemaskerd,
// poort bij de voorspelling, mediaan-consensus, `ok`-vlag per frame. Zie docs/analyse-algoritmes.md hoofdstuk 14.
import type { Pt } from './geometry'

/** Grijswaardenbeeld van een uitsnede; (ox, oy) = positie van pixel (0,0) in volledig-frame-pixels. */
export interface GrayImage {
  data: ArrayLike<number>
  width: number
  height: number
  ox: number
  oy: number
}

interface Level {
  w: number
  h: number
  data: Float32Array
  gx: Float32Array
  gy: Float32Array
}

export interface Pyramid {
  levels: Level[]
  ox: number
  oy: number
}

export function buildPyramid(img: GrayImage, nLevels = 4): Pyramid {
  const levels: Level[] = []
  let w = img.width, h = img.height
  let data = new Float32Array(w * h)
  for (let i = 0; i < w * h; i++) data[i] = img.data[i]!
  for (let l = 0; l < nLevels; l++) {
    levels.push(withGradients(w, h, data))
    if (w < 16 || h < 16 || l === nLevels - 1) break
    const nw = w >> 1, nh = h >> 1
    const nd = new Float32Array(nw * nh)
    for (let y = 0; y < nh; y++) for (let x = 0; x < nw; x++) nd[y * nw + x] = 0.25 * (data[2 * y * w + 2 * x]! + data[2 * y * w + 2 * x + 1]! + data[(2 * y + 1) * w + 2 * x]! + data[(2 * y + 1) * w + 2 * x + 1]!)
    w = nw; h = nh; data = nd
  }
  return { levels, ox: img.ox, oy: img.oy }
}

/** Scharr-gradiënten (genormaliseerd naar intensiteit per pixel). */
function withGradients(w: number, h: number, data: Float32Array): Level {
  const gx = new Float32Array(w * h), gy = new Float32Array(w * h)
  for (let y = 1; y < h - 1; y++) {
    for (let x = 1; x < w - 1; x++) {
      const i = y * w + x
      gx[i] = (3 * (data[i - w + 1]! - data[i - w - 1]!) + 10 * (data[i + 1]! - data[i - 1]!) + 3 * (data[i + w + 1]! - data[i + w - 1]!)) / 32
      gy[i] = (3 * (data[i + w - 1]! - data[i - w - 1]!) + 10 * (data[i + w]! - data[i - w]!) + 3 * (data[i + w + 1]! - data[i - w + 1]!)) / 32
    }
  }
  return { w, h, data, gx, gy }
}

function bilinear(a: Float32Array, w: number, h: number, x: number, y: number): number {
  if (x < 0 || y < 0 || x > w - 1 || y > h - 1) return NaN
  const x0 = Math.floor(x), y0 = Math.floor(y)
  const x1 = Math.min(w - 1, x0 + 1), y1 = Math.min(h - 1, y0 + 1)
  const fx = x - x0, fy = y - y0
  return (a[y0 * w + x0]! * (1 - fx) + a[y0 * w + x1]! * fx) * (1 - fy) + (a[y1 * w + x0]! * (1 - fx) + a[y1 * w + x1]! * fx) * fy
}

export interface LkOptions {
  /** Halve venstergrootte in pixels (venster = 2*half+1). */
  half: number
  maxIter: number
  eps: number
  /** Minimale kleinste eigenwaarde (per pixel) van de structuurmatrix. */
  minEig: number
}
export const DEFAULT_LK: LkOptions = { half: 7, maxIter: 20, eps: 0.01, minEig: 1e-3 }

/**
 * Pyramidale Lucas-Kanade (alleen translatie). Punten en uitvoer in volledig-frame-pixels; `prev` en `cur` mogen een verschillende
 * uitsnede (oorsprong) hebben. ok=false als het punt buiten het beeld komt of de structuurmatrix slecht conditioneerd is.
 */
export function trackPoints(prev: Pyramid, cur: Pyramid, pts: Pt[], o: LkOptions = DEFAULT_LK, initial?: Pt[]): { pts: Pt[]; ok: boolean[] } {
  const out: Pt[] = []
  const oks: boolean[] = []
  const nWin = (2 * o.half + 1) ** 2
  const tmpI = new Float32Array(nWin), tmpX = new Float32Array(nWin), tmpY = new Float32Array(nWin)
  const nl = Math.min(prev.levels.length, cur.levels.length)
  for (let k = 0; k < pts.length; k++) {
    const p = pts[k]!
    const start = initial?.[k] ?? p
    // verplaatsing in volledig-frame-pixels (startschatting: initial - p)
    let dx = start.x - p.x, dy = start.y - p.y
    let ok = true
    for (let l = nl - 1; l >= 0 && ok; l--) {
      const s = 2 ** l
      const pl = prev.levels[l]!, cl = cur.levels[l]!
      // niveau-coördinaten (pixelmiddens): u = (x - ox + 0.5)/s - 0.5
      const ux = (p.x - prev.ox + 0.5) / s - 0.5, uy = (p.y - prev.oy + 0.5) / s - 0.5
      let vx = dx / s, vy = dy / s
      // structuurmatrix op het vorige beeld
      const half = o.half
      let gxx = 0, gxy = 0, gyy = 0
      const n = nWin
      let idx = 0
      let bad = false
      for (let j = -half; j <= half; j++) {
        for (let i = -half; i <= half; i++) {
          const xx = ux + i, yy = uy + j
          const I = bilinear(pl.data, pl.w, pl.h, xx, yy)
          const Ix = bilinear(pl.gx, pl.w, pl.h, xx, yy)
          const Iy = bilinear(pl.gy, pl.w, pl.h, xx, yy)
          if (Number.isNaN(I) || Number.isNaN(Ix) || Number.isNaN(Iy)) { bad = true; break }
          tmpI[idx] = I; tmpX[idx] = Ix; tmpY[idx] = Iy
          gxx += Ix * Ix; gxy += Ix * Iy; gyy += Iy * Iy
          idx++
        }
        if (bad) break
      }
      if (bad) { if (l === 0) ok = false; else { dx = vx * s; dy = vy * s }; continue }
      const det = gxx * gyy - gxy * gxy
      const minEig = (gxx + gyy - Math.sqrt((gxx - gyy) ** 2 + 4 * gxy * gxy)) / 2 / n
      if (!(det > 1e-9) || minEig < o.minEig) { if (l === 0) ok = false; dx = vx * s; dy = vy * s; continue }
      for (let it = 0; it < o.maxIter; it++) {
        let bx = 0, by = 0
        idx = 0
        // huidige beeld op positie (uitgangspunt in cur-coördinaten)
        const cux = (p.x - cur.ox + 0.5) / s - 0.5 + vx, cuy = (p.y - cur.oy + 0.5) / s - 0.5 + vy
        let fail = false
        for (let j = -half; j <= half; j++) {
          for (let i = -half; i <= half; i++) {
            const J = bilinear(cl.data, cl.w, cl.h, cux + i, cuy + j)
            if (Number.isNaN(J)) { fail = true; break }
            const err = tmpI[idx]! - J
            bx += err * tmpX[idx]!
            by += err * tmpY[idx]!
            idx++
          }
          if (fail) break
        }
        if (fail) { if (l === 0) ok = false; break }
        const ex = (gyy * bx - gxy * by) / det
        const ey = (gxx * by - gxy * bx) / det
        vx += ex; vy += ey
        if (Math.hypot(ex, ey) < o.eps) break
      }
      dx = vx * s; dy = vy * s
    }
    out.push({ x: p.x + dx, y: p.y + dy })
    oks.push(ok)
  }
  return { pts: out, ok: oks }
}

/** Shi-Tomasi-hoeken (kleinste eigenwaarde van de structuurtensor over een blok) in de uitsnede; mask: 0 = niet toegestaan. */
export function detectCorners(img: GrayImage, mask: Uint8Array | null, maxCorners: number, quality = 0.004, minDistance = 6, block = 7): Pt[] {
  const { width: w, height: h } = img
  if (maxCorners <= 0 || w < block + 4 || h < block + 4) return []
  const d = new Float32Array(w * h)
  for (let i = 0; i < w * h; i++) d[i] = img.data[i]!
  const lv = withGradients(w, h, d)
  // integraalbeelden van Ix^2, IxIy, Iy^2
  const W1 = w + 1
  const sxx = new Float64Array(W1 * (h + 1)), sxy = new Float64Array(W1 * (h + 1)), syy = new Float64Array(W1 * (h + 1))
  for (let y = 0; y < h; y++) {
    let rxx = 0, rxy = 0, ryy = 0
    for (let x = 0; x < w; x++) {
      const gx = lv.gx[y * w + x]!, gy = lv.gy[y * w + x]!
      rxx += gx * gx; rxy += gx * gy; ryy += gy * gy
      const i = (y + 1) * W1 + x + 1
      sxx[i] = sxx[i - W1]! + rxx; sxy[i] = sxy[i - W1]! + rxy; syy[i] = syy[i - W1]! + ryy
    }
  }
  const r = block >> 1
  const eig = new Float32Array(w * h)
  let maxEig = 0
  for (let y = r + 1; y < h - r - 1; y++) {
    for (let x = r + 1; x < w - r - 1; x++) {
      if (mask && !mask[y * w + x]) continue
      const a = (s: Float64Array) => s[(y + r + 1) * W1 + x + r + 1]! - s[(y - r) * W1 + x + r + 1]! - s[(y + r + 1) * W1 + x - r]! + s[(y - r) * W1 + x - r]!
      const A = a(sxx), B = a(sxy), C = a(syy)
      const e = (A + C - Math.sqrt((A - C) ** 2 + 4 * B * B)) / 2
      eig[y * w + x] = e
      if (e > maxEig) maxEig = e
    }
  }
  if (maxEig <= 0) return []
  const thr = quality * maxEig
  const cand: { i: number; e: number }[] = []
  for (let i = 0; i < w * h; i++) if (eig[i]! > thr) cand.push({ i, e: eig[i]! })
  cand.sort((p, q) => q.e - p.e)
  // minimale afstand via een raster
  const cell = Math.max(1, minDistance)
  const gw = Math.ceil(w / cell), gh = Math.ceil(h / cell)
  const grid: Pt[][] = Array.from({ length: gw * gh }, () => [])
  const out: Pt[] = []
  for (const c of cand) {
    const x = c.i % w, y = (c.i / w) | 0
    const gx = (x / cell) | 0, gy = (y / cell) | 0
    let ok = true
    for (let jy = Math.max(0, gy - 1); jy <= Math.min(gh - 1, gy + 1) && ok; jy++) {
      for (let jx = Math.max(0, gx - 1); jx <= Math.min(gw - 1, gx + 1); jx++) {
        for (const q of grid[jy * gw + jx]!) if (Math.hypot(q.x - x, q.y - y) < minDistance) { ok = false; break }
        if (!ok) break
      }
    }
    if (!ok) continue
    const pt = { x, y }
    grid[gy * gw + gx]!.push(pt)
    out.push({ x: img.ox + x, y: img.oy + y })
    if (out.length >= maxCorners) break
  }
  return out
}

// ---- tracker ----

export interface HullHint {
  timeSec: number
  /** Heup in volledig-frame-pixels, of null als er geen persoon is (dan geldt de laatste bekende positie). */
  hip: Pt | null
  /** Romplengte (schouder-heup) in pixels, of null (dan de laatste bekende). */
  torsoPx: number | null
  /** Omlijning van de lichaamspunten van de roeier (x0, y0, x1, y1), of null. */
  body: { x0: number; y0: number; x1: number; y1: number } | null
}

export interface HullParams {
  maxPoints: number
  /** Rijen van de strook: [heup_y - up*T, heup_y + down*T]; kolommen: heup_x +- half*T. */
  up: number
  down: number
  half: number
  /** Marge (romplengtes) rond de lichaamsomlijning die uit het masker gaat. */
  bodyMargin: number
  /** Percentiel (0..1) van de helderheid in de strook: alleen lichtere pixels (de romp) tellen. */
  brightPercentile: number
  /** Poort (pixels) rond de voorspelling; minimaal, anders 1,5 * romplengte. */
  gatePx: number
  /** Uitbijterdrempel (px) rond de mediaan, aantal rondes, minimaal aantal inliers. */
  inlierPx: number
  rounds: number
  minInliers: number
  /** Minimaal vertrouwen (aandeel inliers/15 * exp(-mad/2)) voor ok. */
  minConf: number
  /** Voor-/achterwaartse controle (px). */
  fbPx: number
  /** Venster (s) van het causale heupgemiddelde als grove voorspelling. */
  priorWindowSec: number
  /** Marge (px) rond de strook in de uitsnede, voor de LK-zoekruimte. */
  padPx: number
  /**
   * Na een mislukte meting wordt de doorgeschoven schatting pas vervangen door de absolute voorspelling (heupgemiddelde) als het gat
   * langer duurt dan dit (s). 0 = direct (romp-volgen: na een lang gat is de oude schatting verouderd). Bij een getikt punt (kleine
   * schijf, vaak even bedekt door een riem) is het heupgemiddelde een slechtere schatting dan de doorgeschoven verplaatsing.
   */
  absFallbackAfterSec: number
  /** Aantal niveaus van de beeldpiramide (4 = standaard; minder is sneller, bereik per frame ~ half * 2^(niveaus-1) px). */
  pyramidLevels: number
  /** Achterwaartse controle (fbPx) aan; uit = alleen de voorwaartse meting, de consensus (mediaan + inliers) weert dan de uitbijters. */
  backCheck: boolean
  /** Startschatting van de verplaatsing per punt = de laatste verplaatsing van de boot (constante snelheid): minder iteraties, kleiner zoekbereik. */
  predictMotion: boolean
  /** Alleen bij het volgen van een getikt bootpunt: straal (romplengtes) van de schijf rond het punt waarin hoeken worden gezocht. */
  tapRadiusT: number
  lk: LkOptions
}

export const DEFAULT_HULL: HullParams = {
  maxPoints: 150,
  up: 0.3,
  down: 0.75,
  half: 6,
  bodyMargin: 0.45,
  brightPercentile: 0.62,
  gatePx: 80,
  inlierPx: 2.5,
  rounds: 3,
  minInliers: 4,
  minConf: 0.15,
  fbPx: 1.5,
  priorWindowSec: 2.4,
  padPx: 80,
  absFallbackAfterSec: 0,
  pyramidLevels: 4,
  backCheck: true,
  predictMotion: false,
  tapRadiusT: 0.8,
  lk: DEFAULT_LK,
}

/**
 * Parameters voor het volgen van een getikt bootpunt (voetenbord of boeg): een kleine schijf rond het punt in plaats van de romp-strook,
 * minder punten en een kleinere marge. Poort, consensus en vertrouwen zijn die van de romp (DEFAULT_HULL).
 */
export const DEFAULT_TAP_TRACK: HullParams = { ...DEFAULT_HULL, maxPoints: 60, padPx: 48, absFallbackAfterSec: 1.5 }

/** Voorinstelling voor de telefoon (Android): 60 punten, 2 piramideniveaus en een startschatting uit de laatste verplaatsing; ~5x sneller, zelfde uitkomst op de testclips. */
export const APP_HULL: HullParams = { ...DEFAULT_HULL, maxPoints: 60, pyramidLevels: 2, predictMotion: true }
export const APP_TAP_TRACK: HullParams = { ...DEFAULT_TAP_TRACK, pyramidLevels: 2, predictMotion: true }

export interface HullSample {
  /** Verplaatsing van de boot t.o.v. het eerste frame, in volledig-frame-pixels (ruw, ongladgestreken). */
  tx: number
  ty: number
  /** true = gemeten; false = geen betrouwbare meting (waarde = doorgeschoven schatting). */
  ok: boolean
  inliers: number
}

export interface CropRegion {
  x0: number
  y0: number
  x1: number
  y1: number
}

export class HullTracker {
  private prev: Pyramid | null = null
  private ptsImg: Pt[] = []
  private ptsBoat: Pt[] = []
  private t: Pt = { x: 0, y: 0 }
  private lastGoodT: Pt = { x: 0, y: 0 }
  private refAtLastGood: Pt | null = null
  private lastGoodTime = 0
  private refFirst: Pt | null = null
  private hips: { t: number; p: Pt }[] = []
  private lastHip: Pt | null = null
  private lastTorso = 50
  private lastBody: HullHint['body'] = null
  private frames = 0
  /** Verplaatsing van de boot in het laatste frame (px), voor `predictMotion`. */
  private lastStep: Pt = { x: 0, y: 0 }

  /**
   * `tap`: een punt op de boot (volledig-frame-pixels in het eerste verwerkte frame). Dan volgt de tracker dat punt (een schijf van
   * `tapRadiusT` romplengtes eromheen, lichaam niet uitgemaskerd) in plaats van de romp-strook; de heup blijft nodig voor de poort.
   */
  constructor(private readonly p: HullParams = DEFAULT_HULL, private readonly tap: Pt | null = null) {}

  /** Uitsnede (volledig-frame) die de aanroeper moet aanleveren voor dit frame, op basis van de laatst bekende heup. */
  cropRegion(hint: Pick<HullHint, 'hip' | 'torsoPx'>, frameW: number, frameH: number): CropRegion | null {
    const hip = hint.hip ?? this.lastHip
    if (!hip) return null
    const T = hint.torsoPx ?? this.lastTorso
    const p = this.p
    if (this.tap) {
      const c = { x: this.tap.x + this.t.x, y: this.tap.y + this.t.y }
      const r = p.tapRadiusT * T + p.padPx
      return { x0: Math.max(0, Math.floor(c.x - r)), y0: Math.max(0, Math.floor(c.y - r)), x1: Math.min(frameW, Math.ceil(c.x + r)), y1: Math.min(frameH, Math.ceil(c.y + r)) }
    }
    return {
      x0: Math.max(0, Math.floor(hip.x - p.half * T - p.padPx)),
      y0: Math.max(0, Math.floor(hip.y - p.up * T - p.padPx)),
      x1: Math.min(frameW, Math.ceil(hip.x + p.half * T + p.padPx)),
      y1: Math.min(frameH, Math.ceil(hip.y + p.down * T + p.padPx)),
    }
  }

  private prior(time: number): Pt {
    // causaal gemiddelde van de heup over priorWindowSec
    const w = this.p.priorWindowSec
    const sel = this.hips.filter((h) => h.t >= time - w)
    if (sel.length === 0) return this.lastHip ?? { x: 0, y: 0 }
    return { x: sel.reduce((a, h) => a + h.p.x, 0) / sel.length, y: sel.reduce((a, h) => a + h.p.y, 0) / sel.length }
  }

  update(img: GrayImage, hint: HullHint): HullSample {
    const p = this.p
    if (hint.hip) {
      this.lastHip = hint.hip
      this.hips.push({ t: hint.timeSec, p: hint.hip })
      while (this.hips.length > 0 && this.hips[0]!.t < hint.timeSec - p.priorWindowSec - 1) this.hips.shift()
    }
    if (hint.torsoPx) this.lastTorso = hint.torsoPx
    if (hint.body) this.lastBody = hint.body
    const T = this.lastTorso
    const tBefore = { ...this.t }
    const pyr = buildPyramid(img, p.pyramidLevels)
    const ref = this.prior(hint.timeSec)
    let good = false
    let inliers = 0
    if (this.frames === 0) {
      this.refFirst = { ...ref }
      this.refAtLastGood = { ...ref }
      good = true
    } else if (this.prev && this.ptsImg.length >= 6) {
      const v = p.predictMotion ? this.lastStep : null
      const fwd = trackPoints(this.prev, pyr, this.ptsImg, p.lk, v ? this.ptsImg.map((q) => ({ x: q.x + v.x, y: q.y + v.y })) : undefined)
      const back = !p.backCheck ? fwd : trackPoints(pyr, this.prev, fwd.pts, p.lk, v ? fwd.pts.map((q) => ({ x: q.x - v.x, y: q.y - v.y })) : undefined)
      const keepP: Pt[] = [], keepB: Pt[] = []
      for (let k = 0; k < this.ptsImg.length; k++) {
        if (!fwd.ok[k] || !back.ok[k]) continue
        if (p.backCheck && Math.hypot(back.pts[k]!.x - this.ptsImg[k]!.x, back.pts[k]!.y - this.ptsImg[k]!.y) >= p.fbPx) continue
        keepP.push(fwd.pts[k]!); keepB.push(this.ptsBoat[k]!)
      }
      this.ptsImg = keepP; this.ptsBoat = keepB
      if (this.ptsImg.length >= 8) {
        // absolute poort: verplaatsing t.o.v. het eerste frame ligt binnen de poort rond de beweging van het heupgemiddelde (geen drift)
        const r0 = this.refFirst ?? ref
        const pred = { x: ref.x - r0.x, y: ref.y - r0.y }
        const gate = Math.max(p.gatePx, 1.5 * T)
        const d = this.ptsImg.map((q, k) => ({ x: q.x - this.ptsBoat[k]!.x, y: q.y - this.ptsBoat[k]!.y }))
        const cand = d.map((q) => Math.hypot(q.x - pred.x, q.y - pred.y) < gate)
        let tm: Pt | null = null
        let mask = cand
        if (cand.filter(Boolean).length >= p.minInliers) {
          const med = (a: number[]) => { const s = [...a].sort((x, y) => x - y); const m = s.length >> 1; return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2 }
          const sel = d.filter((_, k) => cand[k])
          tm = { x: med(sel.map((q) => q.x)), y: med(sel.map((q) => q.y)) }
          for (let r = 0; r < p.rounds; r++) {
            const inl = d.map((q, k) => cand[k]! && Math.hypot(q.x - tm!.x, q.y - tm!.y) < p.inlierPx)
            if (inl.filter(Boolean).length < p.minInliers) break
            const s2 = d.filter((_, k) => inl[k])
            tm = { x: med(s2.map((q) => q.x)), y: med(s2.map((q) => q.y)) }
            mask = inl
          }
          const finalInl = d.map((q, k) => cand[k]! && Math.hypot(q.x - tm!.x, q.y - tm!.y) < p.inlierPx)
          if (finalInl.filter(Boolean).length >= p.minInliers) {
            mask = finalInl
            this.ptsImg = this.ptsImg.filter((_, k) => mask[k])
            this.ptsBoat = this.ptsBoat.filter((_, k) => mask[k])
            const mad = (() => { const v = d.filter((_, k) => mask[k]).map((q) => Math.hypot(q.x - tm!.x, q.y - tm!.y)).sort((x, y) => x - y); return v.length ? v[v.length >> 1]! : 0 })()
            const conf = Math.min(1, finalInl.filter(Boolean).length / 15) * Math.exp(-mad / 2)
            if (conf > p.minConf) {
            this.t = tm
            good = true
            inliers = this.ptsImg.length
            this.lastGoodT = { ...tm }
            this.lastGoodTime = hint.timeSec
            this.refAtLastGood = { ...ref }
            }
          }
        }
      }
    }
    if (this.frames > 0 && !good) {
      // geen betrouwbare meting: extrapoleer met de beweging van het heupgemiddelde en zaai opnieuw
      this.ptsImg = []; this.ptsBoat = []
      const hold = { x: this.lastGoodT.x + (ref.x - (this.refAtLastGood?.x ?? ref.x)), y: this.lastGoodT.y + (ref.y - (this.refAtLastGood?.y ?? ref.y)) }
      // na een lang gat (bijv. roeier uit beeld) is de doorgeschoven schatting verouderd: val dan terug op de absolute voorspelling,
      // zodat opnieuw gezaaide punten binnen de poort van de absolute controle blijven en het volgen kan herstellen
      const r0 = this.refFirst ?? ref
      const abs = { x: ref.x - r0.x, y: ref.y - r0.y }
      const longGap = hint.timeSec - this.lastGoodTime >= p.absFallbackAfterSec
      this.t = hint.hip && longGap && Math.hypot(hold.x - abs.x, hold.y - abs.y) > 0.5 * Math.max(p.gatePx, 1.5 * T) ? abs : hold
    }
    // aanvullen
    if (this.ptsImg.length < 0.7 * p.maxPoints && this.lastHip) {
      const mask = this.tap ? this.tapMask(img, T) : this.hullMask(img, this.lastHip, T)
      for (const q of this.ptsImg) this.clearDisc(mask, img, q.x - img.ox, q.y - img.oy, 8)
      const fresh = detectCorners(img, mask, p.maxPoints - this.ptsImg.length, 0.004, 6)
      for (const q of fresh) {
        this.ptsImg.push(q)
        this.ptsBoat.push({ x: q.x - this.t.x, y: q.y - this.t.y })
      }
    }
    this.lastStep = { x: this.t.x - tBefore.x, y: this.t.y - tBefore.y }
    this.prev = pyr
    this.frames++
    return { tx: this.t.x, ty: this.t.y, ok: good, inliers }
  }

  private clearDisc(mask: Uint8Array, img: GrayImage, cx: number, cy: number, r: number): void {
    for (let y = Math.max(0, Math.floor(cy - r)); y <= Math.min(img.height - 1, Math.ceil(cy + r)); y++) {
      for (let x = Math.max(0, Math.floor(cx - r)); x <= Math.min(img.width - 1, Math.ceil(cx + r)); x++) {
        if ((x - cx) ** 2 + (y - cy) ** 2 <= r * r) mask[y * img.width + x] = 0
      }
    }
  }

  /** Masker (uitsnede-coördinaten) bij een getikt punt: een schijf rond de voorspelde plek van het punt. */
  private tapMask(img: GrayImage, T: number): Uint8Array {
    const m = new Uint8Array(img.width * img.height)
    const cx = this.tap!.x + this.t.x - img.ox, cy = this.tap!.y + this.t.y - img.oy
    const r = this.p.tapRadiusT * T
    for (let y = Math.max(0, Math.floor(cy - r)); y <= Math.min(img.height - 1, Math.ceil(cy + r)); y++) {
      for (let x = Math.max(0, Math.floor(cx - r)); x <= Math.min(img.width - 1, Math.ceil(cx + r)); x++) {
        if ((x - cx) ** 2 + (y - cy) ** 2 <= r * r) m[y * img.width + x] = 1
      }
    }
    return m
  }

  /** Masker (uitsnede-coördinaten): lichte pixels (de romp) in de strook rond de heup, minus het lichaam van de roeier. */
  hullMask(img: GrayImage, hip: Pt, T: number): Uint8Array {
    const p = this.p
    const { width: w, height: h } = img
    const m = new Uint8Array(w * h)
    const x0 = Math.max(0, Math.floor(hip.x - p.half * T - img.ox)), x1 = Math.min(w, Math.ceil(hip.x + p.half * T - img.ox))
    const y0 = Math.max(0, Math.floor(hip.y - p.up * T - img.oy)), y1 = Math.min(h, Math.ceil(hip.y + p.down * T - img.oy))
    if (x1 <= x0 || y1 <= y0) return m
    const hist = new Uint32Array(256)
    let n = 0
    for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) { hist[Math.max(0, Math.min(255, Math.round(img.data[y * w + x]!)))]!++; n++ }
    let acc = 0, thr = 0
    for (let v = 0; v < 256; v++) { acc += hist[v]!; if (acc >= p.brightPercentile * n) { thr = v; break } }
    const bright = new Uint8Array(w * h)
    for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) if (img.data[y * w + x]! > thr) bright[y * w + x] = 1
    // 5x5-dilatie (separabel), begrensd tot de strook
    const tmp = new Uint8Array(w * h)
    for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) { let v = 0; for (let k = -2; k <= 2 && !v; k++) { const xx = x + k; if (xx >= x0 && xx < x1 && bright[y * w + xx]) v = 1 } tmp[y * w + x] = v }
    for (let y = y0; y < y1; y++) for (let x = x0; x < x1; x++) { let v = 0; for (let k = -2; k <= 2 && !v; k++) { const yy = y + k; if (yy >= y0 && yy < y1 && tmp[yy * w + x]) v = 1 } m[y * w + x] = v }
    const b = this.lastBody
    if (b) {
      const bx0 = Math.max(0, Math.floor(b.x0 - p.bodyMargin * T - img.ox)), bx1 = Math.min(w, Math.ceil(b.x1 + p.bodyMargin * T - img.ox))
      const by0 = Math.max(0, Math.floor(b.y0 - p.bodyMargin * T - img.oy)), by1 = Math.min(h, Math.ceil(b.y1 + p.bodyMargin * T - img.oy))
      for (let y = by0; y < by1; y++) for (let x = bx0; x < bx1; x++) m[y * w + x] = 0
    }
    return m
  }
}
