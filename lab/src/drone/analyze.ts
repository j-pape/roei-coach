// Pijplijn drone-modus: romp volgen -> rig kalibreren (schaal, dolposities) -> riemhoek per dol volgen -> slagen, arc, SPM, synchronisatie, koers.
// Twee passes over de frames (de frames worden niet bewaard): pass 1 = romp + steekproef voor kalibratie, pass 2 = riemscores.
import { detectHull } from './hull'
import { wrap180, orientAxis, headingDeg } from './geometry'
import { smoothSig, detectStrokes, median, spmFromStrokes, spmAutocorr, timingVsStroke, meanSd, headingStats, symmetryRmsDeg, fillGaps } from './cycles'
import { assessDrone } from './precheck'
import type { Precheck } from './precheck'
import type { Sig } from './cycles'
import { ANGLE_MIN, N_BINS, TRACK_OFFSETS, rigOars, scoreOarFrame, viterbi, zscore } from './oars'
import type { RigModel } from './oars'
import type { BoatPose, DroneConfig, GrayFrame, OarSide, OarStroke, OarTrack } from './types'

export interface AnalyzeInput {
  width: number
  height: number
  fps: number
  /** Levert de frames opnieuw per aanroep (pass 1 en pass 2). Eén frame per tijdstap, in volgorde, zonder gaten. */
  frames: () => AsyncIterable<GrayFrame>
  config: DroneConfig
  /** Beginpositie van de boot (tik van de coach) in pixels; standaard beeldmidden. */
  hint?: { cx: number; cy: number }
  /** Richting naar de boeg in beeld (rad); standaard omhoog (de drone vliegt achter/boven de boot). */
  bowHintRad?: number
  /** Romp elke n-de frame detecteren (de romp beweegt langzaam). */
  hullStride?: number
  onProgress?: (msg: string) => void
}

export interface OarResult extends OarTrack {
  strokes: OarStroke[]
  /** Aandeel van de frames met een betrouwbare hoek. */
  coverage: number
}

export interface DroneResult {
  fps: number
  times: number[]
  rig: RigModel
  /** Referentielengte van de romp (px): de schaal per frame is poses[i].lengthPx / refLengthPx. */
  refLengthPx: number
  poses: BoatPose[]
  /** Romp betrouwbaar gevonden in dit frame. */
  valid: boolean[]
  headingDeg: (number | null)[]
  oars: OarResult[]
  spm: number | null
  /** Onafhankelijke SPM uit de autocorrelatie (kruiscontrole). */
  spmAuto: number | null
  /** Voorcontrole (experimenteel): 'ok', 'onzeker' of 'ploeg'. */
  precheck: Precheck
  /** Mediane schaal in px/m. */
  pxPerM: number
  /** Per plaats: statistiek t.o.v. de slag (laatste plaats = slag). */
  seats: SeatSummary[]
  heading: ReturnType<typeof headingStats>
  /** Sculling: RMS-verschil tussen links en rechts (graden) per plaats. */
  symmetry: ({ rms: number; meanDiff: number; n: number } | null)[]
  warnings: string[]
}

export interface SeatSummary {
  seat: number
  catchDeg: { mean: number; sd: number } | null
  finishDeg: { mean: number; sd: number } | null
  arcDeg: { mean: number; sd: number } | null
  strokes: number
  /** Verschil met de slag (ms), positief = later. */
  catchLagMs: { mean: number; sd: number; n: number } | null
  finishLagMs: { mean: number; sd: number; n: number } | null
}

const Z_OK = 2.0
export const PU_RATIO_MIN = 0.78
export const PU_RATIO_MAX = 0.95

function smoothSeries(v: (number | null)[], k: number): (number | null)[] {
  // mediaan over 2k+1 punten (alleen niet-null)
  return v.map((_, i) => {
    const w: number[] = []
    for (let j = Math.max(0, i - k); j <= Math.min(v.length - 1, i + k); j++) if (v[j] !== null) w.push(v[j]!)
    return w.length ? median(w) : null
  })
}

/** Poses per frame: detectie op stride, oriënteren naar de boeg, mediaan + gemiddelde, interpolatie naar elk frame; plus geldigheid per frame. */
export function smoothPoses(raw: (BoatPose | null)[], stride: number, fps: number, bowHint: number): { poses: BoatPose[]; valid: boolean[] } {
  const n = raw.length
  const idx: number[] = []
  for (let i = 0; i < n; i += stride) idx.push(i)
  const cx = idx.map((i) => raw[i]?.cx ?? null), cy = idx.map((i) => raw[i]?.cy ?? null)
  const ax = idx.map((i) => (raw[i] ? Math.cos(orientAxis(raw[i]!.axisRad, bowHint)) : null))
  const ay = idx.map((i) => (raw[i] ? Math.sin(orientAxis(raw[i]!.axisRad, bowHint)) : null))
  const ln = idx.map((i) => raw[i]?.lengthPx ?? null), wd = idx.map((i) => raw[i]?.widthPx ?? null), q = idx.map((i) => raw[i]?.quality ?? null)
  const ct = idx.map((i) => raw[i]?.contrast ?? null)
  const t = idx.map((i) => i / fps)
  const sm = (v: (number | null)[]) => fillGaps(t, smoothSig(t, smoothSeries(v, 2), 0.4), 3)
  const [scx, scy, sax, say, sln, swd, sq, sct] = [cx, cy, ax, ay, ln, wd, q, ct].map(sm) as number[][]
  // geldigheid per detectie: contrast, lengte en positie consistent met de gladde baan en met de rest van de opname
  const cMed = median(ct.filter((x): x is number => x !== null)) ?? 0
  const lMed = median(ln.filter((x): x is number => x !== null)) ?? 1
  const ok0 = idx.map((_, j) => {
    const p = raw[idx[j]!]
    if (!p || scx![j] === undefined) return false
    if (p.contrast < 0.55 * cMed || p.quality < 0.05) return false
    if (p.lengthPx < 0.4 * lMed || p.lengthPx > 2.5 * lMed) return false
    if (Math.hypot(p.cx - scx![j]!, p.cy - scy![j]!) > 0.4 * p.lengthPx) return false
    if (Math.abs(p.lengthPx / sln![j]! - 1) > 0.4) return false
    return true
  })
  const ok = ok0.map((_, j) => { let c = 0, m = 0; for (let k = Math.max(0, j - 2); k <= Math.min(ok0.length - 1, j + 2); k++) { m++; if (ok0[k]) c++ } return c * 2 > m })
  const out: BoatPose[] = [], valid: boolean[] = []
  const lerp = (a: (number | null)[], u: number) => {
    const j = Math.min(a.length - 1, Math.floor(u)), j2 = Math.min(a.length - 1, j + 1), f = u - j
    const x = a[j] ?? a[j2] ?? 0, y = a[j2] ?? a[j] ?? 0
    return x + (y - x) * f
  }
  for (let i = 0; i < n; i++) {
    const u = i / stride
    const vx = lerp(sax!, u), vy = lerp(say!, u)
    out.push({ cx: lerp(scx!, u), cy: lerp(scy!, u), axisRad: Math.atan2(vy, vx), lengthPx: lerp(sln!, u), widthPx: lerp(swd!, u), quality: lerp(sq!, u), contrast: lerp(sct!, u) })
    valid.push(ok[Math.min(ok.length - 1, Math.round(u))]!)
  }
  return { poses: out, valid }
}

/** Mediaan over de tijd per hoekbin: vaste structuren in het bootkader (rigger, romp, wal) geven altijd dezelfde score en vallen weg. */
export function medianPerBin(frames: Float32Array[]): Float32Array {
  const out = new Float32Array(N_BINS)
  const col = new Float32Array(frames.length)
  for (let b = 0; b < N_BINS; b++) {
    for (let t = 0; t < frames.length; t++) col[t] = frames[t]![b]!
    col.sort()
    out[b] = col[col.length >> 1]!
  }
  return out
}

/** Doelfunctie voor de kalibratie: gemiddelde (over beelden en riemen) van het maximum over hoeken van score minus tijdsmediaan. */
function objective(samples: { f: GrayFrame; pose: BoatPose; s: number }[], m: RigModel): number {
  let tot = 0, n = 0
  const nOars = rigOars(m).length
  for (let k = 0; k < nOars; k++) {
    const all: Float32Array[] = samples.map((s) => { const b = new Float32Array(N_BINS); scoreOarFrame(s.f, s.pose, rigOars(m, s.s)[k]!, m.sigma * s.s, b); return b })
    const med = medianPerBin(all)
    for (const b of all) {
      let mx = 0
      for (let i = 0; i < N_BINS; i += 2) mx = Math.max(mx, b[i]! - med[i]!)
      tot += mx; n++
    }
  }
  return n ? tot / n : 0
}

export function calibrateRig(samples: { f: GrayFrame; pose: BoatPose; s: number }[], cfg: DroneConfig, hullLenPx: number): { rig: RigModel; objective: number } {
  const mk = (sigma: number, v0: number, pitch: number, bow: OarSide): RigModel => ({ sigma, seats: cfg.seats, rig: cfg.rig, v0, pitch, pu: { '1': 0.85 * sigma, '-1': 0.85 * sigma }, bowSide: bow })
  const sigma0 = hullLenPx / cfg.hullLengthM
  let best: { m: RigModel; o: number } | null = null
  const few = samples.filter((_, i) => i % 3 === 0)
  for (const fs of [0.8, 1.0, 1.25, 1.55, 1.9, 2.4, 3.0]) {
    const sigma = sigma0 * fs
    const pitches = cfg.seats > 1 ? [0.85 * sigma, 1.0 * sigma, 1.15 * sigma] : [sigma]
    const v0s: number[] = []
    if (cfg.seats === 1) for (let k = -4; k <= 4; k++) v0s.push(k * 0.2 * sigma)
    else for (let k = -6; k <= 6; k++) v0s.push(k * 0.8 * sigma)
    for (const pitch of pitches) for (const v0 of v0s) for (const bow of (cfg.rig === 'sweep' ? [1, -1] : [1]) as OarSide[]) {
      const m = mk(sigma, v0, pitch, bow)
      const o = objective(few, m)
      if (!best || o > best.o) best = { m, o }
    }
  }
  let m = best!.m
  let cur = objective(samples, m)
  // de dol ligt bij een skiff ca. 0,85 m uit de middenlijn: laat de verhouding dolafstand/schaal binnen 0,78 tot 0,95 (zonder grens is het optimum plat en wisselt de schaal 10% bij kleine verschillen in de invoer)
  const ratioOk = (c: RigModel) => [c.pu['1']!, c.pu['-1']!].every((p) => p / c.sigma >= PU_RATIO_MIN && p / c.sigma <= PU_RATIO_MAX)
  const tryM = (c: RigModel) => { if (!ratioOk(c)) return false; const o = objective(samples, c); if (o > cur) { cur = o; m = c; return true } return false }
  for (let round = 0; round < 4; round++) {
    const s = 0.5 ** round
    const sg = m.sigma
    for (const d of [-1, 1]) tryM({ ...m, sigma: sg * (1 + 0.1 * s * d), pu: { '1': m.pu['1']! * (1 + 0.1 * s * d), '-1': m.pu['-1']! * (1 + 0.1 * s * d) }, v0: m.v0 * (1 + 0.1 * s * d), pitch: m.pitch * (1 + 0.1 * s * d) })
    for (const d of [-1, 1]) tryM({ ...m, v0: m.v0 + d * 0.25 * m.sigma * s })
    if (cfg.seats > 1) for (const d of [-1, 1]) tryM({ ...m, pitch: m.pitch * (1 + 0.08 * s * d), v0: m.v0 })
    for (const sd of ['1', '-1']) for (const d of [-1, 1]) tryM({ ...m, pu: { ...m.pu, [sd]: m.pu[sd]! + d * 0.12 * m.sigma * s } })
  }
  return { rig: m, objective: cur }
}

export async function analyzeDrone(inp: AnalyzeInput): Promise<DroneResult> {
  const { fps, config } = inp
  const stride = inp.hullStride ?? Math.max(1, Math.round(fps / 15))
  const bowHint = inp.bowHintRad ?? -Math.PI / 2
  const warnings: string[] = []
  // pass 1
  const raw: (BoatPose | null)[] = []
  const sampleIdx = new Set<number>()
  const sampleFrames = new Map<number, GrayFrame>()
  let prev: { cx: number; cy: number } | null = inp.hint ?? null
  let n = 0
  for await (const f of inp.frames()) {
    if (n % stride === 0) {
      const p = detectHull(f, prev)
      raw[n] = p
      if (p && p.quality > 0.05) prev = { cx: p.cx, cy: p.cy }
    } else raw[n] = null
    if (n % Math.max(1, Math.round(fps * 0.35)) === 0 && sampleFrames.size < 90 && n % stride === 0) sampleFrames.set(n, f)
    n++
  }
  for (const k of sampleFrames.keys()) sampleIdx.add(k)
  if (n < 10) throw new Error('te weinig frames')
  const detected = raw.filter(Boolean).length
  if (detected < (n / stride) * 0.5) warnings.push('romp op minder dan de helft van de beelden gevonden')
  const { poses, valid } = smoothPoses(raw, stride, fps, bowHint)
  const lens = raw.filter((p): p is BoatPose => !!p).map((p) => p.lengthPx)
  const hullLen = median(lens) ?? 100
  const scaleOf = (i: number) => Math.max(0.3, Math.min(3, poses[i]!.lengthPx / hullLen))
  const validShare = valid.filter(Boolean).length / valid.length
  if (validShare < 0.6) warnings.push(`romp slechts op ${(validShare * 100).toFixed(0)}% van de beelden betrouwbaar`)
  inp.onProgress?.(`romp ${detected} detecties, lengte ${hullLen.toFixed(0)} px, geldig ${(validShare * 100).toFixed(0)}%`)
  const samples = [...sampleIdx].filter((i) => valid[i]).sort((a, b) => a - b).map((i) => ({ f: sampleFrames.get(i)!, pose: poses[i]!, s: scaleOf(i) }))
  if (samples.length < 8) throw new Error('romp te weinig gevonden voor kalibratie')
  const { rig, objective: obj } = calibrateRig(samples, config, hullLen)
  inp.onProgress?.(`rig: sigma ${rig.sigma.toFixed(1)} px/m, v0 ${rig.v0.toFixed(1)}, pu ${rig.pu['1']!.toFixed(1)}/${rig.pu['-1']!.toFixed(1)}, doel ${obj.toFixed(1)}`)
  sampleFrames.clear()
  // pass 2
  const nOars = rigOars(rig).length
  const unary: Float32Array[][] = Array.from({ length: nOars }, () => [])
  const blades: Float32Array[][] = Array.from({ length: nOars }, () => [])
  const pivots: { u: number; v: number }[][] = Array.from({ length: nOars }, () => [])
  const bins = new Float32Array(N_BINS), bl = new Float32Array(N_BINS)
  let m = 0
  for await (const f of inp.frames()) {
    const pose = poses[m]!, sc = scaleOf(m)
    const specs = rigOars(rig, sc)
    specs.forEach((sp, k) => {
      if (valid[m]) scoreOarFrame(f, pose, sp, rig.sigma * sc, bins, bl, TRACK_OFFSETS)
      else { bins.fill(0); bl.fill(0) }
      unary[k]!.push(Float32Array.from(bins))
      blades[k]!.push(Float32Array.from(bl))
      pivots[k]!.push({ u: sp.pivot.x, v: sp.pivot.y })
    })
    m++
  }
  const specs0 = rigOars(rig)
  // vaste structuren eraf (zie medianPerBin), dan z-score per beeld
  for (let k = 0; k < nOars; k++) {
    const med = medianPerBin(unary[k]!.filter((_, i) => valid[i]))
    unary[k] = unary[k]!.map((b, i) => { const r = new Float32Array(N_BINS); if (valid[i]) for (let j = 0; j < N_BINS; j++) r[j] = b[j]! - med[j]!; return zscore(r) })
  }
  const times = Array.from({ length: m }, (_, i) => i / fps)
  const maxStep = times.map(() => (280 / fps)) // 280 graden/s
  const oars: OarResult[] = specs0.map((sp, k) => {
    const { path, z } = viterbi(unary[k]!, maxStep, 2.0)
    const angle: (number | null)[] = path.map((b, i) => (valid[i] && z[i]! >= Z_OK ? ANGLE_MIN + b : null))
    const blade = path.map((b, i) => blades[k]![i]![b]!)
    const strokes = detectStrokes(times, angle)
    return { seat: sp.seat, side: sp.side, pivotU: sp.pivot.x, pivotV: sp.pivot.y, angleDeg: angle, score: z, blade, strokes, coverage: angle.filter((a) => a !== null).length / angle.length }
  })
  // synchronisatie: per plaats de gemiddelde slagen van beide riemen; slag = laatste plaats (achterste)
  const seatStrokes: OarStroke[][] = []
  const symmetry: DroneResult['symmetry'] = []
  for (let s = 0; s < config.seats; s++) {
    const mine = oars.filter((o) => o.seat === s)
    if (config.rig === 'scull' && mine.length === 2) {
      const [a, b] = mine
      const comb: Sig = a!.angleDeg.map((v, i) => (v !== null && b!.angleDeg[i] !== null ? (v + b!.angleDeg[i]!) / 2 : v ?? b!.angleDeg[i] ?? null))
      seatStrokes.push(detectStrokes(times, comb))
      symmetry.push(symmetryRmsDeg(a!.angleDeg, b!.angleDeg))
    } else { seatStrokes.push(mine[0]!.strokes); symmetry.push(null) }
  }
  const strokeSeat = config.seats - 1
  const ref = seatStrokes[strokeSeat]!
  const seats: SeatSummary[] = seatStrokes.map((st, s) => {
    const tv = timingVsStroke(ref, st)
    const c = tv.map((x) => x.catchMs).filter((x): x is number => x !== null), fi = tv.map((x) => x.finishMs).filter((x): x is number => x !== null)
    const cm = meanSd(c), fm = meanSd(fi)
    return {
      seat: s, strokes: st.length,
      catchDeg: meanSd(st.map((x) => x.catchDeg)), finishDeg: meanSd(st.map((x) => x.finishDeg)), arcDeg: meanSd(st.map((x) => x.arcDeg)),
      catchLagMs: cm ? { ...cm, n: c.length } : null, finishLagMs: fm ? { ...fm, n: fi.length } : null,
    }
  })
  const seatSeries: Sig[] = []
  for (let s2 = 0; s2 < config.seats; s2++) {
    const mine = oars.filter((o) => o.seat === s2)
    seatSeries.push(config.rig === 'scull' && mine.length === 2 ? mine[0]!.angleDeg.map((v, i) => (v !== null && mine[1]!.angleDeg[i] !== null ? (v + mine[1]!.angleDeg[i]!) / 2 : v ?? mine[1]!.angleDeg[i] ?? null)) : mine[0]!.angleDeg)
  }
  const spm = spmFromStrokes(ref)
  const spmAuto = spmAutocorr(times, seatSeries[strokeSeat]!, fps)
  const coverage = oars.reduce((a, o) => a + o.coverage, 0) / oars.length
  const scs = times.map((_, i) => scaleOf(i)).sort((a, b) => a - b)
  const pxPerM = rig.sigma * scs[scs.length >> 1]!
  const precheck = assessDrone({ pxPerM, validShare, coverage, seats: config.seats, symmetry: symmetry[0] ?? null, spm, spmAuto, strokes: ref.length })
  const hd = poses.map((p, i) => (valid[i] ? headingDeg(p.axisRad) : null))
  const hdU: (number | null)[] = []
  let lastH: number | null = null
  hd.forEach((h, i) => { if (h === null) hdU.push(null); else { const u: number = lastH === null ? h : lastH + wrap180(h - (lastH % 360)); lastH = u; hdU.push(u) } void i })
  return { fps, times, rig, refLengthPx: hullLen, poses, valid, headingDeg: hdU, oars, spm, spmAuto, precheck, pxPerM, seats, heading: headingStats(times, hdU), symmetry, warnings }
}
