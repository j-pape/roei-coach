// Riemdetectie in bovenaanzicht: per dol een straal-zoektocht over de hoek (lijncontrast langs de schacht + helder blad aan het uiteinde),
// daarna temporele volging met Viterbi (gladheid, max. hoeksnelheid). Klassiek, geen model; per beeld enkele honderdduizenden samples.
import { oarDirectionImage, fromBoat } from './geometry'
import type { BoatPose, GrayFrame, OarSide, Vec2 } from './types'

export const ANGLE_MIN = -80
export const ANGLE_MAX = 75
export const N_BINS = ANGLE_MAX - ANGLE_MIN + 1

/** Rigmodel in pixels (bootkader, oorsprong = rompmidden). */
export interface RigModel {
  /** Pixels per meter in het beeld (schaal). */
  sigma: number
  /** Aantal plaatsen en 'scull' (twee riemen per plaats) of 'sweep'. */
  seats: number
  rig: 'scull' | 'sweep'
  /** v (naar de boeg) van de boegplaats, pixels. */
  v0: number
  /** Afstand tussen plaatsen, pixels. */
  pitch: number
  /** Dol-afstand tot de middenlijn, pixels, per kant (+1 stuurboord, -1 bakboord). */
  pu: { [side: string]: number }
  /** Bij sweep: de boegplaats heeft deze kant (anders wisselt het). */
  bowSide: OarSide
}

export interface OarSpec { seat: number; side: OarSide; pivot: Vec2 /* bootkader */ }

/** Dolposities in bootkader (pixels) bij schaalfactor `s` (1 = referentiebeeld; de schaal volgt de rompgrootte per beeld). */
export function rigOars(m: RigModel, s = 1): OarSpec[] {
  const out: OarSpec[] = []
  for (let k = 0; k < m.seats; k++) {
    const v = (m.v0 - k * m.pitch) * s
    if (m.rig === 'scull') {
      out.push({ seat: k, side: -1, pivot: { x: -m.pu['-1']! * s, y: v } })
      out.push({ seat: k, side: 1, pivot: { x: m.pu['1']! * s, y: v } })
    } else {
      const side: OarSide = (k % 2 === 0 ? m.bowSide : -m.bowSide) as OarSide
      out.push({ seat: k, side, pivot: { x: side * m.pu[String(side)]! * s, y: v } })
    }
  }
  return out
}

function bil(d: Uint8Array, w: number, h: number, x: number, y: number): number {
  if (x < 0 || y < 0 || x >= w - 1 || y >= h - 1) return NaN
  const xi = x | 0, yi = y | 0, fx = x - xi, fy = y - yi
  const i = yi * w + xi
  return (d[i]! * (1 - fx) + d[i + 1]! * fx) * (1 - fy) + (d[i + w]! * (1 - fx) + d[i + w + 1]! * fx) * fy
}

export interface LineScore { score: number; shaft: number; blade: number }

/**
 * Score van een lijn vanaf `p0` in richting `dir`: gemiddeld |lijncontrast| over de schacht [r0,r1) en over het blad [r1,r2].
 * Lijncontrast = pixel - gemiddelde van de twee pixels op +-off loodrecht. Het teken is consistent langs een echte riem; |gemiddelde| onderdrukt
 * watertextuur (die wisselt van teken). Schacht en blad mogen een verschillend teken hebben (donkere schacht, helder blad).
 */
export function lineScore(f: GrayFrame, p0: Vec2, dir: Vec2, r0: number, r1: number, r2: number, off: number): LineScore {
  const nx = -dir.y, ny = dir.x
  let sa = 0, na = 0, sb = 0, nb = 0
  for (let r = r0; r <= r2; r += 1) {
    const x = p0.x + dir.x * r, y = p0.y + dir.y * r
    const c = bil(f.data, f.w, f.h, x, y)
    const a = bil(f.data, f.w, f.h, x + nx * off, y + ny * off)
    const b = bil(f.data, f.w, f.h, x - nx * off, y - ny * off)
    if (Number.isNaN(c) || Number.isNaN(a) || Number.isNaN(b)) continue
    const v = c - 0.5 * (a + b)
    if (r < r1) { sa += v; na++ } else { sb += v; nb++ }
  }
  const shaft = na ? sa / na : 0, blade = nb ? sb / nb : 0
  return { score: Math.abs(shaft) + Math.abs(blade), shaft, blade }
}

export interface OarFrameScores { bins: Float32Array; bladeAtBest: number }

/** Scores van alle hoeken voor één dol in één beeld. */
/** Zijdelingse verschuivingen (eenheden van 0,05 sigma) waarmee de lijn vrij mag liggen. Getest met [-3..3]: gaf op de handmeting geen netto winst en meer links/rechts-verschil, dus staat op [0] (dol vast). */
export const TRACK_OFFSETS = [0]

export function scoreOarFrame(f: GrayFrame, pose: BoatPose, spec: OarSpec, sigma: number, bins: Float32Array, bladeOut?: Float32Array, offsets: number[] = [0]): void {
  const piv = fromBoat(spec.pivot, pose)
  const off = sigma < 14 ? 2 : 3
  const r0 = 0.7 * sigma, r1 = 1.55 * sigma, r2 = 2.05 * sigma
  for (let b = 0; b < N_BINS; b++) {
    const deg = ANGLE_MIN + b
    const dir = oarDirectionImage(deg, spec.side, pose.axisRad)
    let best: LineScore | null = null
    for (const k of offsets) {
      const sh = k * 0.05 * sigma
      const p0 = { x: piv.x - dir.y * sh, y: piv.y + dir.x * sh }
      const s = lineScore(f, p0, dir, r0, r1, r2, off)
      if (!best || s.score > best.score) best = s
    }
    bins[b] = best!.score
    if (bladeOut) bladeOut[b] = best!.blade
  }
}

/** Viterbi over hoekbins: unary = z-score (hoger = beter); transitie max. `maxStep` bins per frame, kwadratische straf. */
export function viterbi(unary: Float32Array[], maxStepBins: number[], lambda: number): { path: number[]; z: number[] } {
  const T = unary.length
  if (!T) return { path: [], z: [] }
  const NB = N_BINS
  const back: Int16Array[] = []
  let prev = new Float32Array(NB)
  for (let b = 0; b < NB; b++) prev[b] = unary[0]![b]!
  for (let t = 1; t < T; t++) {
    const cur = new Float32Array(NB)
    const bk = new Int16Array(NB)
    const ms = Math.max(1, Math.round(maxStepBins[t]!))
    for (let b = 0; b < NB; b++) {
      let best = -Infinity, bi = b
      const lo = Math.max(0, b - ms), hi = Math.min(NB - 1, b + ms)
      for (let q = lo; q <= hi; q++) {
        const d = (b - q) / ms
        const v = prev[q]! - lambda * d * d
        if (v > best) { best = v; bi = q }
      }
      cur[b] = best + unary[t]![b]!
      bk[b] = bi
    }
    back.push(bk)
    prev = cur
  }
  let b = 0
  for (let q = 1; q < NB; q++) if (prev[q]! > prev[b]!) b = q
  const path = new Array<number>(T)
  path[T - 1] = b
  for (let t = T - 1; t >= 1; t--) { b = back[t - 1]![b]!; path[t - 1] = b }
  return { path, z: path.map((bb, t) => unary[t]![bb]!) }
}

/** Score-bins -> z-score per beeld (mediaan/MAD over de hoeken), zodat beelden met veel/weinig contrast vergelijkbaar zijn. */
export function zscore(bins: Float32Array): Float32Array {
  const a = Array.from(bins).sort((x, y) => x - y)
  const med = a[a.length >> 1]!
  const dev = a.map((v) => Math.abs(v - med)).sort((x, y) => x - y)
  const mad = Math.max(0.5, dev[dev.length >> 1]! * 1.4826)
  const out = new Float32Array(bins.length)
  for (let i = 0; i < bins.length; i++) out[i] = (bins[i]! - med) / mad
  return out
}
