import { describe, expect, it } from 'vitest'
import {
  detectStrokes, fromBoat, headingStats, oarAngleDeg, oarAngleFromPoints, oarDirectionImage, orientAxis, spmFromStrokes, symmetryRmsDeg, timingVsStroke, toBoat, wrap180,
  assessDrone, spmAutocorr, scoreOarFrame, N_BINS, ANGLE_MIN, anglePath, oarRows, type GrayFrame, type BoatPose, type OarSpec,
} from '../src/drone'

const DEG = Math.PI / 180

describe('drone geometrie', () => {
  it('toBoat/fromBoat zijn elkaars inverse, boeg omhoog: u = rechts, v = omhoog', () => {
    const pose = { cx: 100, cy: 200, axisRad: -Math.PI / 2 }
    const q = toBoat({ x: 110, y: 150 }, pose) // 10 rechts, 50 omhoog
    expect(q.x).toBeCloseTo(10); expect(q.y).toBeCloseTo(50)
    const p = fromBoat(q, { ...pose, axisRad: 0.7 })
    const back = toBoat(p, { ...pose, axisRad: 0.7 })
    expect(back.x).toBeCloseTo(10); expect(back.y).toBeCloseTo(50)
  })
  it('riemhoek: loodrecht = 0, naar achteren positief, naar de boeg negatief (beide kanten)', () => {
    const axis = -Math.PI / 2 // boeg omhoog
    // stuurboord (rechts), riem recht naar rechts
    expect(oarAngleDeg({ x: 1, y: 0 }, 1, axis)).toBeCloseTo(0)
    // stuurboord, riem naar rechts-achter (omlaag in beeld) = positief
    expect(oarAngleDeg({ x: 1, y: 1 }, 1, axis)).toBeCloseTo(45)
    expect(oarAngleDeg({ x: 1, y: -1 }, 1, axis)).toBeCloseTo(-45)
    // bakboord (links): spiegelbeeld
    expect(oarAngleDeg({ x: -1, y: 1 }, -1, axis)).toBeCloseTo(45)
    expect(oarAngleDeg({ x: -1, y: -1 }, -1, axis)).toBeCloseTo(-45)
  })
  it('hoek is onafhankelijk van de oriëntatie van de boot in beeld', () => {
    for (const axisDeg of [-90, -60, 0, 33, 120, 200]) {
      for (const side of [1, -1] as const) for (const a of [-70, -20, 0, 35, 60]) {
        const dir = oarDirectionImage(a, side, axisDeg * DEG)
        expect(Math.hypot(dir.x, dir.y)).toBeCloseTo(1)
        expect(wrap180(oarAngleDeg(dir, side, axisDeg * DEG) - a)).toBeCloseTo(0, 6)
      }
    }
  })
  it('oarAngleFromPoints gebruikt dol en bladpunt', () => {
    expect(oarAngleFromPoints({ x: 50, y: 50 }, { x: 80, y: 50 - 30 * Math.tan(30 * DEG) }, 1, -Math.PI / 2)).toBeCloseTo(-30)
  })
  it('orientAxis kiest de variant naar de boeghint', () => {
    expect(orientAxis(-Math.PI / 2 + Math.PI, -Math.PI / 2)).toBeCloseTo(-Math.PI / 2 + 2 * Math.PI)
    expect(Math.cos(orientAxis(0.1, Math.PI))).toBeLessThan(0)
  })
})

/** Synthetische hoekreeks: catch -60 (min), finish +35 (max), haal 0.9 s drive, rest recovery; spm = 24. */
function series(spm: number, fps: number, secs: number, shiftSec = 0, noise = 0) {
  const T = 60 / spm
  const times: number[] = [], ang: number[] = []
  let seed = 1
  const rnd = () => { seed = (seed * 16807) % 2147483647; return seed / 2147483647 - 0.5 }
  for (let i = 0; i < secs * fps; i++) {
    const t = i / fps, ph = (((t - shiftSec) % T) + T) % T / T
    const a = -60 + 95 * (0.5 - 0.5 * Math.cos(Math.PI * 2 * ph))
    times.push(t); ang.push(a + noise * rnd())
  }
  return { times, ang }
}

describe('slagen uit de hoekreeks', () => {
  it('vindt catch/finish, arc en spm op een schone reeks', () => {
    const { times, ang } = series(24, 60, 30)
    const st = detectStrokes(times, ang)
    expect(st.length).toBeGreaterThanOrEqual(10)
    for (const s of st) { expect(s.catchDeg).toBeCloseTo(-60, 0); expect(s.finishDeg).toBeCloseTo(35, 0); expect(s.arcDeg).toBeCloseTo(95, 0) }
    expect(spmFromStrokes(st)!).toBeCloseTo(24, 1)
  })
  it('is robuust voor ruis, gaten en 30 fps', () => {
    const { times, ang } = series(30, 30, 40, 0, 8)
    const gappy: (number | null)[] = ang.map((a, i) => (i % 97 < 6 ? null : a))
    const st = detectStrokes(times, gappy)
    expect(spmFromStrokes(st)!).toBeCloseTo(30, 0)
    expect(Math.abs(st.length - 20)).toBeLessThanOrEqual(1)
  })
  it('negeert een kleine hapering (adaptieve drempel)', () => {
    const { times, ang } = series(20, 60, 30)
    const a2 = ang.slice()
    // bult van 30 graden in een recovery
    for (let i = 0; i < a2.length; i++) { const t = times[i]!; if (t > 10.9 && t < 11.3) a2[i] = a2[i]! + 30 * Math.sin(((t - 10.9) / 0.4) * Math.PI) }
    expect(detectStrokes(times, a2).length).toBe(detectStrokes(times, ang).length)
  })
  it('timing t.o.v. de slag: +80 ms later wordt teruggevonden, teken klopt', () => {
    const a = series(24, 60, 30), b = series(24, 60, 30, 0.08)
    const ref = detectStrokes(a.times, a.ang), seat = detectStrokes(b.times, b.ang)
    const tv = timingVsStroke(ref, seat)
    const c = tv.map((x) => x.catchMs).filter((x): x is number => x !== null)
    const f = tv.map((x) => x.finishMs).filter((x): x is number => x !== null)
    expect(c.length).toBeGreaterThan(8)
    for (const x of [...c, ...f]) expect(Math.abs(x - 80)).toBeLessThan(30)
    expect(Math.abs(c.reduce((p, q) => p + q, 0) / c.length - 80)).toBeLessThan(10)
    const early = timingVsStroke(ref, detectStrokes(...(() => { const e = series(24, 60, 30, -0.05); return [e.times, e.ang] as const })()))
    const ec = early.map((x) => x.catchMs).filter((x): x is number => x !== null)
    expect(Math.abs(ec.reduce((p, q) => p + q, 0) / ec.length + 50)).toBeLessThan(10)
  })
  it('symmetrie en koersstatistiek', () => {
    const a = [10, 20, 30, 40, 50, 60], b = a.map((x) => x + 3)
    const s = symmetryRmsDeg(a, b)!
    expect(s.rms).toBeCloseTo(3); expect(s.meanDiff).toBeCloseTo(-3)
    const t = Array.from({ length: 100 }, (_, i) => i / 10)
    const h = headingStats(t, t.map((x) => 2 * x))! // 2 graden/s
    expect(h.maxRateDegS).toBeCloseTo(2, 0)
    expect(h.p2pDeg).toBeCloseTo(19.8, 1)
  })
})

/** Synthetisch beeld: donker water met ruis, helderheid 90, een lichte lijn (riem) van dol naar buiten. Meet de ondergrens van de lijnzoeker. */
function renderOar(w: number, h: number, pivot: { x: number; y: number }, dirDeg: number, len: number, noise: number, seed: number): GrayFrame {
  const data = new Uint8Array(w * h)
  let s = seed
  const rnd = () => { s = (s * 16807) % 2147483647; return s / 2147483647 - 0.5 }
  for (let i = 0; i < w * h; i++) data[i] = 90 + noise * rnd()
  const dx = Math.cos(dirDeg * DEG), dy = Math.sin(dirDeg * DEG)
  for (let r = 0; r < len; r += 0.25) for (const o of [-0.5, 0, 0.5]) {
    const x = Math.round(pivot.x + dx * r - dy * o), y = Math.round(pivot.y + dy * r + dx * o)
    if (x >= 0 && y >= 0 && x < w && y < h) data[y * w + x] = Math.min(255, data[y * w + x]! + 70)
  }
  return { w, h, data }
}

describe('lijnzoeker op synthetische riemen (ondergrens)', () => {
  const pose: BoatPose = { cx: 200, cy: 200, axisRad: -Math.PI / 2, lengthPx: 160, widthPx: 6, quality: 1, contrast: 60 }
  const sigma = 20
  const spec: OarSpec = { seat: 0, side: 1, pivot: { x: 18, y: 0 } }
  it('hoekfout <= 2 graden voor hoeken -70..60 met ruis', () => {
    let worst = 0
    for (const a of [-70, -45, -20, 0, 20, 40, 60]) {
      // beeldrichting van de riem voor Kleshnev-hoek a (stuurboord, boeg omhoog)
      const dir = oarDirectionImage(a, 1, pose.axisRad)
      const piv = fromBoat(spec.pivot, pose)
      const f = renderOar(400, 400, piv, Math.atan2(dir.y, dir.x) / DEG, 2.2 * sigma, 25, 7 + a)
      const bins = new Float32Array(N_BINS)
      scoreOarFrame(f, pose, spec, sigma, bins)
      let b = 0
      for (let i = 1; i < N_BINS; i++) if (bins[i]! > bins[b]!) b = i
      worst = Math.max(worst, Math.abs(ANGLE_MIN + b - a))
    }
    expect(worst).toBeLessThanOrEqual(2)
  })
})

describe('drone UI-hulpfuncties', () => {
  it('anglePath onderbreekt bij null en oarRows middelt per riem', () => {
    expect(anglePath([0, null, 10], 100, 100)).toMatch(/^M0\.0,50\.0M100\.0,/)
    const rows = oarRows({ fps: 30, spm: 20, oars: [{ seat: 0, side: -1, angleDeg: [], strokes: [{ tCatch: 0, tFinish: 1, catchDeg: -60, finishDeg: 30, arcDeg: 90 }, { tCatch: 3, tFinish: 4, catchDeg: -50, finishDeg: 40, arcDeg: 90 }] }] })
    expect(rows[0]).toMatchObject({ seat: 1, sideLabel: 'bakboord', strokes: 2, catchDeg: -55, finishDeg: 35 })
  })
})

describe('voorcontrole en autocorrelatie', () => {
  const ok = { pxPerM: 25, validShare: 1, coverage: 0.97, seats: 1, symmetry: { rms: 8, meanDiff: -3 }, spm: 18, spmAuto: 18.2, strokes: 12 }
  it('ok bij een goede skiff, onzeker per drempel, ploeg altijd afgewezen', () => {
    expect(assessDrone(ok).level).toBe('ok')
    expect(assessDrone({ ...ok, pxPerM: 12 }).level).toBe('onzeker')
    expect(assessDrone({ ...ok, symmetry: { rms: 14, meanDiff: -11 } }).reasons.length).toBe(2)
    expect(assessDrone({ ...ok, spmAuto: 40 }).level).toBe('onzeker')
    expect(assessDrone({ ...ok, symmetry: null }).level).toBe('onzeker')
    expect(assessDrone({ ...ok, seats: 4 }).level).toBe('ploeg')
  })
  it('spmAutocorr vindt de slagfrequentie van een synthetische reeks', () => {
    const times: number[] = [], a: number[] = []
    for (let i = 0; i < 60 * 30; i++) { const t = i / 60; times.push(t); a.push(-60 + 95 * (0.5 - 0.5 * Math.cos(2 * Math.PI * t * 22 / 60))) }
    expect(spmAutocorr(times, a, 60)!).toBeCloseTo(22, 0)
    expect(spmAutocorr(times.slice(0, 100), a.slice(0, 100), 60)).toBeNull()
  })
})
