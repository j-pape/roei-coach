import { describe, expect, it } from 'vitest'
import { DEFAULT_LEG_PARAMS, DEFAULT_WRIST_GATE, LANDMARK_COUNT, LM, assessedProfiles, buildBoatFrame, clampReach, legModel, slewLimit, robustAnchor, solveKnee, wristPlausible, wristTrack, type Frame, type Pose } from '../src/analysis'

describe('solveKnee (2-link IK)', () => {
  const thigh = 100, shank = 90
  it('bereikbaar: segmentlengtes kloppen exact en de knie ligt omhoog', () => {
    const hip = { x: 0, y: 0 }, foot = { x: 150, y: 80 }
    const { knee, reachable } = solveKnee(hip, foot, thigh, shank)
    expect(reachable).toBe(true)
    expect(Math.hypot(knee.x - hip.x, knee.y - hip.y)).toBeCloseTo(thigh, 6)
    expect(Math.hypot(knee.x - foot.x, knee.y - foot.y)).toBeCloseTo(shank, 6)
    // beide oplossingen liggen aan weerszijden van de lijn heup-voet; gekozen is de hoogste (kleinste y)
    const mirror = { x: 2 * ((knee.x * 150 + knee.y * 80) / (150 ** 2 + 80 ** 2)) * 150 - knee.x, y: 2 * ((knee.x * 150 + knee.y * 80) / (150 ** 2 + 80 ** 2)) * 80 - knee.y }
    expect(knee.y).toBeLessThanOrEqual(mirror.y)
  })
  for (const dir of [1, -1]) {
    it(`spiegelsymmetrisch bij richting ${dir}: dezelfde kniehoogte`, () => {
      const hip = { x: 0, y: 0 }
      const a = solveKnee(hip, { x: 120, y: 60 }, thigh, shank).knee
      const b = solveKnee(hip, { x: -120, y: 60 }, thigh, shank).knee
      expect(b.y).toBeCloseTo(a.y, 9)
      expect(b.x).toBeCloseTo(-a.x, 9)
      void dir
    })
  }
  it('te ver weg: been gestrekt, knie op de lijn heup-voet op dijlengte', () => {
    const { knee, reachable } = solveKnee({ x: 0, y: 0 }, { x: 400, y: 0 }, thigh, shank)
    expect(reachable).toBe(false)
    expect(knee.x).toBeCloseTo(thigh, 6)
    expect(knee.y).toBeCloseTo(0, 6)
  })
  it('te dichtbij: afstand wordt begrensd op |dij - onderbeen|', () => {
    const { knee, reachable } = solveKnee({ x: 0, y: 0 }, { x: 3, y: 0 }, thigh, shank)
    expect(reachable).toBe(false)
    expect(Math.hypot(knee.x, knee.y)).toBeCloseTo(thigh, 6)
  })
})

describe('robustAnchor', () => {
  it('negeert uitschieters', () => {
    const s = Array.from({ length: 60 }, (_, i) => ({ x: 1 + 0.01 * Math.sin(i), y: 2 + 0.01 * Math.cos(i) }))
    s.push({ x: 40, y: -30 }, { x: -25, y: 50 }, { x: 10, y: 10 })
    const a = robustAnchor(s)!
    expect(a.x).toBeCloseTo(1, 1)
    expect(a.y).toBeCloseTo(2, 1)
  })
  it('lege invoer geeft null', () => expect(robustAnchor([])).toBeNull())
})

const W = 1280
const H = 720
function rowerFrames(direction: 1 | -1, seconds = 20): Frame[] {
  const out: Frame[] = []
  const thigh = 70, shank = 65
  const foot0 = 600
  for (let i = 0; i < seconds * 30; i++) {
    const t = i / 30
    const boat = direction * -40 * t // pan
    const footX = foot0 + boat
    const footY = 500
    // heup beweegt weg van de voeten in de drive (in richting -direction)
    const phase = 0.5 - 0.5 * Math.cos((2 * Math.PI * t) / 2.4)
    const hipX = footX - direction * (50 + 90 * phase)
    const hipY = 420
    const d = Math.hypot(footX - hipX, footY - hipY)
    const dd = Math.min(d, thigh + shank - 1)
    const a = (thigh * thigh - shank * shank + dd * dd) / (2 * dd)
    const h = Math.sqrt(Math.max(0, thigh * thigh - a * a))
    const ux = (footX - hipX) / d, uy = (footY - hipY) / d
    const kneeX = hipX + ux * a + uy * h * 1, kneeY = hipY + uy * a - ux * h * 1
    const kn = { x: kneeX, y: Math.min(kneeY, hipY + uy * a + ux * h) }
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0])
    const put = (k: number, x: number, y: number, v = 0.95) => { pose[k] = [x / W, y / H, 0, v] }
    for (const L of [true, false]) {
      put(L ? LM.leftHip : LM.rightHip, hipX, hipY)
      put(L ? LM.leftShoulder : LM.rightShoulder, hipX, hipY - 100)
      put(L ? LM.leftKnee : LM.rightKnee, kn.x, kn.y, 0.9)
      put(L ? LM.leftAnkle : LM.rightAnkle, footX, footY, 0.9)
    }
    out.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }] })
  }
  return out
}

describe('legModel', () => {
  for (const direction of [1, -1] as const) {
    it(`vast voetpunt in de boot ondanks pan en ruis (richting ${direction})`, () => {
      const frames = rowerFrames(direction)
      // ruis en uitschieters op de enkel
      frames.forEach((f, i) => {
        const p = f.persons[0]!.smoothed
        const k = direction === 1 ? LM.leftAnkle : LM.leftAnkle
        const noise = (i * 7919) % 17 - 8
        p[k] = [p[k]![0] + (noise + (i % 53 === 0 ? 200 : 0)) / W, p[k]![1] + (noise / 2) / H, 0, 0.9]
      })
      const lm = legModel(frames, 0, 'left', W, H, 0.5)
      expect(lm.thighT).not.toBeNull()
      // het voetpunt beweegt mee met de boot (pan) en is binnen een paar pixels constant t.o.v. de boot
      // aan de randen van de clip is het venster voor de bootreferentie korter dan een haal: daar wijkt het anker af (zie docs); middenstuk toetsen
      const rel = lm.foot.map((f, i) => (f && i / 30 > 2 && i / 30 < 18 ? f.x - (600 + direction * -40 * (i / 30)) : null)).filter((x): x is number => x !== null)
      const range = Math.max(...rel) - Math.min(...rel)
      expect(range).toBeLessThan(25)
      // constante segmentlengtes
      const T = lm.torsoPx
      lm.knee.forEach((k, i) => {
        if (!k) return
        const hip = { x: frames[i]!.persons[0]!.smoothed[LM.leftHip]![0] * W, y: frames[i]!.persons[0]!.smoothed[LM.leftHip]![1] * H }
        const th = Math.hypot(k.x - hip.x, k.y - hip.y) / T
        expect(Math.abs(th - lm.thighT!)).toBeLessThan(0.25)
      })
    })
  }
  it('voet en onderbeen blijven aanwezig en op dezelfde plek in de boot als de voetdetecties wegvallen', () => {
    const frames = rowerFrames(1)
    const full = legModel(frames, 0, 'left', W, H, 0.5)
    // enkel niet gedetecteerd / lage zekerheid in een aaneengesloten stuk van 150 frames
    const gap = rowerFrames(1)
    gap.slice(200, 350).forEach((f) => {
      const p = f.persons[0]!.smoothed
      p[LM.leftAnkle] = [0.5, 0.5, 0, 0.05]
      p[LM.rightAnkle] = [0.5, 0.5, 0, 0.05]
    })
    const lm = legModel(gap, 0, 'left', W, H, 0.5)
    for (let i = 200; i < 350; i++) {
      expect(lm.foot[i]).not.toBeNull()
      expect(lm.knee[i]).not.toBeNull()
      // t.o.v. de boot (pan: -40 px/s) ongewijzigd t.o.v. het model zonder gat
      const rel = lm.foot[i]!.x - full.foot[i]!.x
      const relY = lm.foot[i]!.y - full.foot[i]!.y
      expect(Math.abs(rel)).toBeLessThan(5)
      expect(Math.abs(relY)).toBeLessThan(5)
    }
  })

  it('een verloren roeier (geen persoon) verbergt het been mee: geen zwevende voet', () => {
    const frames = rowerFrames(1)
    for (let i = 250; i < 300; i++) frames[i] = { ...frames[i]!, persons: [] }
    const lm = legModel(frames, 0, 'left', W, H, 0.5)
    for (let i = 250; i < 300; i++) {
      expect(lm.foot[i]).toBeNull()
      expect(lm.knee[i]).toBeNull()
    }
    expect(lm.foot[249]).not.toBeNull()
    expect(lm.foot[300]).not.toBeNull()
  })

  it('zonder genoeg punten: geen model', () => {
    const lm = legModel(rowerFrames(1, 0.2), 0, 'left', W, H, 0.5)
    expect(lm.foot.every((f) => f === null)).toBe(true)
  })
})

describe('polspoort', () => {
  const make = (wristAt: (i: number) => [number, number]): Frame[] =>
    Array.from({ length: 30 }, (_, i) => {
      const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0.95])
      pose[LM.leftShoulder] = [0.5, 0.3, 0, 0.95]
      pose[LM.leftHip] = [0.5, 0.3 + 100 / H, 0, 0.95]
      pose[LM.leftKnee] = [0.6, 0.55, 0, 0.95]
      const [x, y] = wristAt(i)
      pose[LM.leftWrist] = [x, y, 0, 0.95]
      return { index: i, timeSec: i / 30, persons: [{ raw: pose, smoothed: pose }] }
    })
  it('handen dicht bij de knie (op kniehoogte) blijven geldig', () => {
    const ok = wristPlausible(make(() => [0.6, 0.54]), 0, 'left', W, H, 0.5)
    expect(ok.every(Boolean)).toBe(true)
  })
  it('een sprong wordt verworpen, de buren niet', () => {
    const ok = wristPlausible(make((i) => (i === 10 ? [0.9, 0.3] : [0.6, 0.5])), 0, 'left', W, H, 0.5)
    expect(ok[10]).toBe(false)
    expect(ok[9] && ok[11] && ok[5]).toBe(true)
  })
  it('een pols onder de kniehoogte wordt verworpen', () => {
    const ok = wristPlausible(make(() => [0.6, 0.7]), 0, 'left', W, H, 0.5)
    expect(ok.every((x) => !x)).toBe(true)
  })
})

describe('pols via de onderarm (identiteitstoets en terugval)', () => {
  const gate = { ...DEFAULT_WRIST_GATE, forearmCheck: true }
  /** Hoog kniepunt; elleboog en pols laag bij de handgreep: pols (0.6, 0.62) ligt onder de knie (0.55) maar op onderarmlengte van de elleboog. */
  const make = (wristAt: (i: number) => [number, number, number]): Frame[] =>
    Array.from({ length: 40 }, (_, i) => {
      const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0.95])
      pose[LM.leftShoulder] = [0.5, 0.3, 0, 0.95]
      pose[LM.leftHip] = [0.5, 0.3 + 100 / H, 0, 0.95]
      pose[LM.leftKnee] = [0.6, 0.55, 0, 0.95]
      pose[LM.leftElbow] = [0.55, 0.62, 0, 0.95]
      const [x, y, v] = wristAt(i)
      pose[LM.leftWrist] = [x, y, 0, v]
      return { index: i, timeSec: i / 30, persons: [{ raw: pose, smoothed: pose }] }
    })
  it('pols onder de knie maar op onderarmlengte van de elleboog blijft geldig (knieregel vervangen)', () => {
    const f = make(() => [0.6, 0.62, 0.95])
    expect(wristPlausible(f, 0, 'left', W, H, 0.5).every((x) => !x)).toBe(true) // oude regel verwerpt
    expect(wristPlausible(f, 0, 'left', W, H, 0.5, gate).every(Boolean)).toBe(true)
  })
  it('pols op een onmogelijke afstand van de elleboog (andere roeier, riemhandvat) wordt verworpen', () => {
    const f = make((i) => (i >= 10 && i < 20 ? [0.95, 0.62, 0.95] : [0.6, 0.62, 0.95]))
    const ok = wristPlausible(f, 0, 'left', W, H, 0.5, gate)
    expect(ok.slice(10, 20).every((x) => !x)).toBe(true)
    expect(ok[5] && ok[25]).toBe(true)
  })
  it('wristTrack: afgeleide pols uit elleboog + onderarm in een kort gat, gemarkeerd; niets bij een lang gat', () => {
    const f = make((i) => (i >= 10 && i < 14 ? [0.6, 0.62, 0.1] : [0.6, 0.62, 0.95]))
    const wt = wristTrack(f, 0, 'left', W, H, 0.5, gate)
    expect(wt.source[5]).toBe('gemeten')
    expect(wt.source[11]).toBe('onderarm')
    expect(wt.pos[11]!.x).toBeCloseTo(0.6 * W, 0)
    expect(wt.pos[11]!.y).toBeCloseTo(0.62 * H, 0)
    const long = make((i) => (i >= 5 ? [0.6, 0.62, 0.1] : [0.6, 0.62, 0.95]))
    expect(wristTrack(long, 0, 'left', W, H, 0.5, gate).pos[35]).toBeNull()
  })
})

describe('harde grenzen voor de heup-voet-afstand (clampReach)', () => {
  const hip = { x: 0, y: 0 }
  it('te ver: begrensd op het maximum, langs de lijn heup-voet', () => {
    const r = clampReach(hip, { x: 300, y: 400 }, 20, 100, { x: 0, y: 1 })
    expect(r.clamped).toBe(true)
    expect(Math.hypot(r.foot.x, r.foot.y)).toBeCloseTo(100, 9)
    expect(r.foot.x / r.foot.y).toBeCloseTo(300 / 400, 9)
  })
  it('te dichtbij de heup: weggeduwd tot het minimum, richting behouden', () => {
    const r = clampReach(hip, { x: 3, y: 4 }, 40, 100, { x: 0, y: 1 })
    expect(r.clamped).toBe(true)
    expect(Math.hypot(r.foot.x, r.foot.y)).toBeCloseTo(40, 9)
    expect(r.foot.x / r.foot.y).toBeCloseTo(3 / 4, 9)
  })
  it('voet op de heup: laatste bekende richting', () => {
    const r = clampReach(hip, { x: 0, y: 0 }, 40, 100, { x: 1, y: 0 })
    expect(r.foot).toEqual({ x: 40, y: 0 })
  })
  it('binnen de grenzen ongewijzigd', () => {
    const r = clampReach(hip, { x: 30, y: 40 }, 20, 100, { x: 0, y: 1 })
    expect(r.clamped).toBe(false)
    expect(r.foot).toEqual({ x: 30, y: 40 })
  })
})

describe('slewLimit (ankerbewegingslimiet)', () => {
  it('een sprong wordt beperkt tot de maximale snelheid; kleine bewegingen blijven', () => {
    const times = [0, 1, 2, 3, 4]
    const out = slewLimit(times, [{ x: 0, y: 0 }, { x: 0.1, y: 0 }, { x: 5, y: 0 }, { x: 5, y: 0 }, null], { x: 0, y: 0 }, 0.3)
    expect(out[1]!.x).toBeCloseTo(0.1, 9)
    expect(out[2]!.x).toBeCloseTo(0.4, 9)
    expect(out[3]!.x).toBeCloseTo(0.7, 9)
    expect(out[4]).toBeNull()
  })
})

describe('legModel: onmogelijk been door een fout bootkader', () => {
  const FPS = 30
  /** Roeier met een vaste voet in de boot (pan -30 px/s). `wrongSwing`: het hull-kader schommelt tegen de heup in (zoals J07). */
  function frames(seconds: number, wrongSwing: boolean): Frame[] {
    const out: Frame[] = []
    for (let i = 0; i < seconds * FPS; i++) {
      const t = i / FPS
      const pan = -30 * t
      const phase = 0.5 - 0.5 * Math.cos((2 * Math.PI * t) / 2.4)
      const hipX = 600 - (50 + 90 * phase) + pan
      const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0])
      const put = (k: number, x: number, y: number, v = 0.95) => { pose[k] = [x / W, y / H, 0, v] }
      put(LM.leftHip, hipX, 420)
      put(LM.leftShoulder, hipX, 320)
      put(LM.leftKnee, hipX + 60 + 40 * phase, 400 + 40 * phase, 0.9)
      put(LM.leftAnkle, 600 + pan, 500, 0.9)
      const tx = wrongSwing ? pan + 2 * 90 * phase : pan
      out.push({ index: i, timeSec: t, persons: [{ raw: pose, smoothed: pose }], boat: { tx, ty: 0, ok: true, inliers: 50 } })
    }
    return out
  }
  const catches = Array.from({ length: 8 }, (_, k) => 2 + k * 2.4)
  const hipOf = (f: Frame) => ({ x: f.persons[0]!.smoothed[LM.leftHip]![0] * W, y: f.persons[0]!.smoothed[LM.leftHip]![1] * H })

  it('goed kader: hull blijft de bron, geen terugval, voetpunt vast in de boot', () => {
    const f = frames(20, false)
    const lm = legModel(f, 0, 'left', W, H, 0.5, undefined, catches, buildBoatFrame(f, 0, 'left', W, H))
    expect(lm.strokes.every((s) => s.source === 'hull' && !s.uncertain)).toBe(true)
    expect(lm.ref.filter((r) => r === 'hipMean').length).toBe(0)
    expect(lm.clampedFraction).toBeLessThan(0.05)
  })

  it('fout kader (schommelt tegen de heup in): terugval op het heupgemiddelde, voet nooit bij de heup of buiten bereik', () => {
    const f = frames(20, true)
    const b = buildBoatFrame(f, 0, 'left', W, H)
    const lm = legModel(f, 0, 'left', W, H, 0.5, undefined, catches, b)
    const leg = (lm.thighT! + lm.shankT!) * lm.torsoPx
    expect(lm.strokes.filter((s) => s.source === 'hipMean').length).toBeGreaterThanOrEqual(5)
    let minD = Infinity, maxD = 0
    lm.foot.forEach((ft, i) => { if (!ft) return; const d = Math.hypot(ft.x - hipOf(f[i]!).x, ft.y - hipOf(f[i]!).y); minD = Math.min(minD, d); maxD = Math.max(maxD, d) })
    expect(minD).toBeGreaterThanOrEqual(DEFAULT_LEG_PARAMS.minReachFrac * leg - 1e-6)
    expect(maxD).toBeLessThanOrEqual(DEFAULT_LEG_PARAMS.maxReachFactor * leg + 1e-6)
    // middenstuk: het voetpunt ligt in de boot vrijwel stil (t.o.v. de pan), niet mee met het foute kader
    const rel = lm.foot.map((ft, i) => (ft && i / FPS > 4 && i / FPS < 18 ? ft.x + 30 * (i / FPS) : null)).filter((x): x is number => x !== null)
    expect(Math.max(...rel) - Math.min(...rel)).toBeLessThan(0.5 * lm.torsoPx)
    // zonder terugval blijven de harde grenzen gelden, maar zijn de slagen niet meer op de terugval gezet
    const noFb = legModel(f, 0, 'left', W, H, 0.5, undefined, catches, b, false)
    expect(noFb.strokes.every((s) => s.source === 'hull')).toBe(true)
    noFb.foot.forEach((ft, i) => { if (ft) expect(Math.hypot(ft.x - hipOf(f[i]!).x, ft.y - hipOf(f[i]!).y)).toBeGreaterThanOrEqual(DEFAULT_LEG_PARAMS.minReachFrac * leg - 1e-6) })
  })

  it('assessedProfiles meldt per slag dat het voetanker op de terugval draait (eerlijke UI)', () => {
    const f = frames(20, true)
    const cycles = catches.slice(0, -1).map((c, k) => ({ catchSec: c, finishSec: c + 1, nextCatchSec: catches[k + 1]! }))
    const r = assessedProfiles(f, 0, 'left', 1, W, H, 0.5, cycles)
    expect(r.legs.strokes.length).toBeGreaterThan(0)
    const fb = r.profiles.filter((p) => p.quality?.legs?.source === 'hipMean')
    expect(fb.length).toBeGreaterThanOrEqual(4)
    const good = assessedProfiles(frames(20, false), 0, 'left', 1, W, H, 0.5, cycles)
    expect(good.profiles.every((p) => p.quality?.legs?.source !== 'hipMean')).toBe(true)
  })
})
