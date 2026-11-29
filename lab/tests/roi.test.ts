import { describe, expect, it } from 'vitest'
import {
  DEFAULT_ROI_PARAMS,
  LANDMARK_COUNT,
  LM,
  RoiTracker,
  clampRoi,
  cropSizePx,
  mapLandmarkFromRoi,
  mapLandmarkToRoi,
  mapPoseFromRoi,
  poseBounds,
  type Landmark,
  type Pose,
  type Roi,
} from '../src/analysis'

describe('ROI-afbeelding', () => {
  const roi: Roi = { x: 0.25, y: 0.5, w: 0.2, h: 0.1 }
  it('hoeken van het kader komen op de hoeken van de uitsnede', () => {
    expect(mapLandmarkFromRoi([0, 0, 0, 1], roi).slice(0, 2)).toEqual([0.25, 0.5])
    const br = mapLandmarkFromRoi([1, 1, 0, 1], roi)
    expect(br[0]).toBeCloseTo(0.45, 12)
    expect(br[1]).toBeCloseTo(0.6, 12)
  })
  it('midden, zichtbaarheid blijft en z schaalt met de kaderbreedte', () => {
    const m = mapLandmarkFromRoi([0.5, 0.5, 0.3, 0.77], roi)
    expect(m[0]).toBeCloseTo(0.35, 12)
    expect(m[1]).toBeCloseTo(0.55, 12)
    expect(m[2]).toBeCloseTo(0.06, 12)
    expect(m[3]).toBe(0.77)
  })
  it('rondreis kader -> volledig -> kader', () => {
    const lm: Landmark = [0.13, 0.87, -0.2, 0.5]
    const back = mapLandmarkToRoi(mapLandmarkFromRoi(lm, roi), roi)
    lm.forEach((v, i) => expect(back[i]).toBeCloseTo(v, 12))
  })
  it('het volledige frame als kader is de identiteit', () => {
    const lm: Landmark = [0.3, 0.6, 0.1, 0.9]
    expect(mapLandmarkFromRoi(lm, { x: 0, y: 0, w: 1, h: 1 })).toEqual(lm)
  })
  it('mapPoseFromRoi mapt alle punten', () => {
    const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 1] as Landmark)
    const out = mapPoseFromRoi(pose, roi)
    expect(out).toHaveLength(LANDMARK_COUNT)
    expect(out[10]![0]).toBeCloseTo(0.35, 12)
  })
})

describe('uitsnedegrootte', () => {
  it('lange zijde wordt longSidePx, verhouding blijft', () => {
    // kader = 200 x 100 pixels in een beeld van 1000 x 500
    const s = cropSizePx({ x: 0, y: 0, w: 0.2, h: 0.2 }, 1000, 500, 512)
    expect(s).toEqual({ width: 512, height: 256 })
  })
  it('hoog kader', () => {
    const s = cropSizePx({ x: 0, y: 0, w: 0.1, h: 0.4 }, 1000, 500, 400)
    expect(s.height).toBe(400)
    expect(s.width).toBe(200)
  })
})

describe('clampRoi', () => {
  it('houdt het kader binnen het beeld', () => {
    const r = clampRoi({ x: 0.9, y: -0.1, w: 0.3, h: 0.2 })
    expect(r.x + r.w).toBeLessThanOrEqual(1)
    expect(r.y).toBe(0)
  })
})

const W = 1280
const H = 720

/** Vaste roeier voor poseBounds-tests. */
function bodyPose(cx: number, cy: number, half: number): Pose {
  const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [cx, cy, 0, 0.1] as Landmark)
  const set = (i: number, dx: number, dy: number) => {
    pose[i] = [cx + dx * half, cy + dy * half, 0, 0.9]
  }
  set(LM.leftShoulder, -1, -1)
  set(LM.leftElbow, 1, -1)
  set(LM.leftWrist, 1, 1)
  set(LM.leftHip, -1, 1)
  set(LM.leftKnee, 0, 0)
  return pose
}

interface RowerOpts {
  /** midden van de torso in pixels */
  cx: number
  cy: number
  /** torso-lengte (schouder-heup) in pixels */
  torso: number
  /** fase van de haal (0..1): armen, benen en romp bewegen, de torso-lengte niet */
  phase: number
}

/** Roeier waarvan romp, armen en benen periodiek bewegen maar de torso-lengte constant is. */
function rower(o: RowerOpts): Pose {
  const pose: Pose = Array.from({ length: LANDMARK_COUNT }, () => [0.5, 0.5, 0, 0.1] as Landmark)
  const lean = (Math.sin(2 * Math.PI * o.phase) * 30 * Math.PI) / 180
  const hip = { x: o.cx - (Math.sin(lean) * o.torso) / 2, y: o.cy + (Math.cos(lean) * o.torso) / 2 }
  const sh = { x: hip.x + Math.sin(lean) * o.torso, y: hip.y - Math.cos(lean) * o.torso }
  const ext = Math.cos(2 * Math.PI * o.phase) // -1..1: handen en benen strekken en vouwen
  const put = (i: number, x: number, y: number) => {
    pose[i] = [x / W, y / H, 0, 0.95]
  }
  for (const [shI, hpI, elI, wrI, knI, anI] of [
    [LM.leftShoulder, LM.leftHip, LM.leftElbow, LM.leftWrist, LM.leftKnee, LM.leftAnkle],
    [LM.rightShoulder, LM.rightHip, LM.rightElbow, LM.rightWrist, LM.rightKnee, LM.rightAnkle],
  ] as const) {
    put(shI, sh.x, sh.y)
    put(hpI, hip.x, hip.y)
    put(elI, sh.x + o.torso * (0.5 + 0.4 * ext), sh.y + o.torso * 0.3)
    put(wrI, sh.x + o.torso * (1.3 + 1.0 * ext), sh.y + o.torso * 0.5)
    put(knI, hip.x + o.torso * (0.9 + 0.5 * ext), hip.y - o.torso * 0.2 * ext)
    put(anI, hip.x + o.torso * (1.6 + 0.9 * ext), hip.y + o.torso * 0.5)
  }
  return pose
}

const FPS = 30
const SPEED = 1 // pixels per frame: de boot vaart door het beeld (pan)

function run(
  frames: number,
  opts: (i: number) => Partial<RowerOpts> & { drop?: boolean; outlier?: 'wrist' | 'shoulder' },
  start: Roi = { x: 0.3, y: 0.4, w: 0.2, h: 0.2 },
) {
  const t = new RoiTracker(start, DEFAULT_ROI_PARAMS, { width: W, height: H, fps: FPS })
  const rois: Roi[] = []
  for (let i = 0; i < frames; i++) {
    const o = opts(i)
    const pose = rower({ cx: 400 + i * SPEED, cy: 360, torso: 80, phase: i / (FPS * 2.4), ...o })
    if (o.outlier === 'wrist') pose[LM.leftWrist] = [pose[LM.leftKnee]![0], pose[LM.leftKnee]![1], 0, 0.99]
    if (o.outlier === 'shoulder') {
      pose[LM.leftShoulder] = [0.9, 0.1, 0, 0.99]
      pose[LM.rightShoulder] = [0.9, 0.1, 0, 0.99]
    }
    t.update(o.drop ? null : pose)
    rois.push(t.roi)
  }
  return rois
}

const p2p = (xs: number[]) => (Math.max(...xs) - Math.min(...xs)) / (xs.reduce((a, b) => a + b, 0) / xs.length)

describe('poseBounds', () => {
  it('omlijning van zichtbare punten', () => {
    const b = poseBounds(bodyPose(0.5, 0.5, 0.05), 0.3)!
    expect(b.x).toBeCloseTo(0.45, 12)
    expect(b.w).toBeCloseTo(0.1, 12)
  })
  it('te weinig zichtbare punten geeft null', () => {
    expect(poseBounds(bodyPose(0.5, 0.5, 0.05), 0.95)).toBeNull()
  })
})

describe('RoiTracker als volgcamera', () => {
  it('kadergrootte is stabiel (< 3% piek-tot-piek) terwijl armen en benen strekken en vouwen', () => {
    const rois = run(30 * 20, () => ({}))
    const steady = rois.slice(30 * 5)
    expect(p2p(steady.map((r) => r.w))).toBeLessThan(0.03)
    expect(p2p(steady.map((r) => r.h))).toBeLessThan(0.03)
    // grootte volgt de torso: 6 en 4 torso-lengtes van 80 px
    expect(steady[0]!.w * W).toBeCloseTo(6 * 80, -1)
    expect(steady[0]!.h * H).toBeCloseTo(4 * 80, -1)
  })

  it('midden volgt de pan zonder achterstand en zonder grote wiebel', () => {
    const rois = run(30 * 20, () => ({}))
    const errs: number[] = []
    for (let i = 30 * 6; i < rois.length; i++) {
      const r = rois[i]!
      errs.push(Math.abs((r.x + r.w / 2) * W - (400 + i * SPEED)))
    }
    expect(Math.max(...errs)).toBeLessThan(80 * 0.5) // minder dan een halve torso-lengte
    // gladheid: frame-tot-frame verschil van het midden blijft dicht bij de pansnelheid
    const steps = rois.slice(30 * 6).map((r, i, a) => (i ? (r.x + r.w / 2 - (a[i - 1]!.x + a[i - 1]!.w / 2)) * W : SPEED))
    expect(Math.max(...steps.slice(1).map((d) => Math.abs(d - SPEED)))).toBeLessThan(6)
  })

  it('een uitschieter (pols op de knie) beweegt de kadergrootte niet', () => {
    const base = run(30 * 12, () => ({}))
    const out = run(30 * 12, (i) => (i === 200 || i === 201 ? { outlier: 'wrist' as const } : {}))
    for (let i = 0; i < base.length; i++) expect(out[i]!.w).toBeCloseTo(base[i]!.w, 9)
  })

  it('een uitschieter in schouder-positie (enkel frame) beweegt kadergrootte en -midden nauwelijks', () => {
    const base = run(30 * 12, () => ({}))
    const out = run(30 * 12, (i) => (i === 200 ? { outlier: 'shoulder' as const } : {}))
    const sizes = out.slice(30 * 5).map((r) => r.w)
    expect(p2p(sizes)).toBeLessThan(0.03)
    for (let i = 190; i < 230; i++) {
      expect(Math.abs((out[i]!.x - base[i]!.x) * W)).toBeLessThan(80 * 0.5)
    }
  })

  it('volgt een stapverandering in afstand binnen enkele seconden, zonder overshoot', () => {
    // torso 80 px, na 10 s 120 px (boot komt dichterbij of er wordt ingezoomd)
    const rois = run(30 * 25, (i) => ({ torso: i < 30 * 10 ? 80 : 120 }))
    const w0 = rois[30 * 9]!.w
    const target = w0 * 1.5
    expect(rois[30 * 10 + 15]!.w).toBeLessThan(w0 * 1.1) // reageert niet meteen
    expect(rois[30 * 17]!.w).toBeGreaterThan(w0 + 0.8 * (target - w0)) // binnen ~7 s grotendeels bijgesteld
    for (const r of rois) expect(r.w).toBeLessThanOrEqual(target * 1.02) // geen overshoot
    // en daarna weer stabiel
    expect(p2p(rois.slice(30 * 20).map((r) => r.w))).toBeLessThan(0.03)
  })

  it('overbrugt gemiste detecties door extrapolatie en groeit begrensd', () => {
    const rois = run(30 * 12, (i) => (i >= 200 && i < 215 ? { drop: true } : {}))
    // midden loopt tijdens het gat met de boot mee (binnen ~1 torso)
    const r = rois[214]!
    expect(Math.abs((r.x + r.w / 2) * W - (400 + 214 * SPEED))).toBeLessThan(80)
    expect(r.w).toBeGreaterThan(rois[199]!.w)
    // na het gat weer rustig
    expect(rois[30 * 10]!.w).toBeCloseTo(rois[199]!.w, 2)
    const long = run(30 * 6, (i) => (i >= 90 ? { drop: true } : {}))
    expect(long[long.length - 1]!.w).toBeLessThanOrEqual(rois[199]!.w * DEFAULT_ROI_PARAMS.maxGrow + 1e-9)
  })

  it('reset naar het startkader na te veel gemiste frames', () => {
    const initial = { x: 0.1, y: 0.4, w: 0.2, h: 0.2 }
    const rois = run(30 * 10, (i) => (i >= 60 ? { drop: true } : {}), initial)
    // de 90e opeenvolgende gemiste frame (index 60 + 89) zet het kader terug; daarna begint het zoeken opnieuw
    expect(rois[60 + DEFAULT_ROI_PARAMS.resetAfterMisses - 1]).toEqual(clampRoi(initial, DEFAULT_ROI_PARAMS.minSize))
  })

  it('start met de grootte van het startkader tot er genoeg metingen zijn', () => {
    const start = { x: 0.3, y: 0.4, w: 0.2, h: 0.2 }
    const rois = run(3, () => ({}), start)
    expect(rois[0]!.w).toBeCloseTo(start.w, 9)
  })
})

import { frameIndexAt } from '../src/ui/store'
import { frameRange } from '../src/pose/videoAnalysis'

describe('frameIndexAt en frameRange', () => {
  const mk = (times: number[]) => times.map((t, i) => ({ index: i, timeSec: t, persons: [] }))
  it('vindt het dichtstbijzijnde frame op mediatijd en geeft -1 buiten het bereik', () => {
    const f = mk([1.0, 1.034, 1.066, 1.1])
    expect(frameIndexAt(f, 1.04, 30)).toBe(1)
    expect(frameIndexAt(f, 0.5, 30)).toBe(-1)
    expect(frameIndexAt(f, 1.12, 30)).toBe(3)
    expect(frameIndexAt([], 1, 30)).toBe(-1)
  })
  it('frameRange rekent tijdsbereik om naar rasterindices', () => {
    expect(frameRange(10, 30, null)).toEqual({ first: 0, end: 300 })
    expect(frameRange(10, 30, { startSec: 2, endSec: 4 })).toEqual({ first: 60, end: 120 })
    expect(frameRange(10, 30, { startSec: 9, endSec: 99 })).toEqual({ first: 270, end: 300 })
  })
})
