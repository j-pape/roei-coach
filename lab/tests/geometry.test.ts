import { describe, expect, it } from 'vitest'
import { angleAt, inclinationFromVertical } from '../src/analysis/geometry'
import { frameSignals } from '../src/analysis/signals'
import { LM } from '../src/analysis/landmarks'
import type { Pose } from '../src/analysis/types'

describe('angleAt', () => {
  it('rechte hoek', () => {
    expect(angleAt({ x: 1, y: 0 }, { x: 0, y: 0 }, { x: 0, y: 1 })).toBeCloseTo(90, 10)
  })
  it('gestrekt = 180 graden', () => {
    expect(angleAt({ x: -1, y: 0 }, { x: 0, y: 0 }, { x: 2, y: 0 })).toBeCloseTo(180, 10)
  })
  it('60 graden', () => {
    expect(angleAt({ x: 1, y: 0 }, { x: 0, y: 0 }, { x: 0.5, y: Math.sqrt(3) / 2 })).toBeCloseTo(60, 10)
  })
  it('is onafhankelijk van de volgorde van de armen', () => {
    const a = { x: 3, y: 1 }
    const b = { x: 0, y: 0 }
    const c = { x: -1, y: 4 }
    expect(angleAt(a, b, c)).toBeCloseTo(angleAt(c, b, a)!, 10)
  })
  it('null bij nul-lengte', () => {
    expect(angleAt({ x: 0, y: 0 }, { x: 0, y: 0 }, { x: 1, y: 1 })).toBeNull()
  })
})

describe('inclinationFromVertical', () => {
  const hip = { x: 0, y: 0 }
  it('rechtop = 0', () => {
    expect(inclinationFromVertical(hip, { x: 0, y: -1 }, 1)).toBeCloseTo(0, 10)
  })
  it('45 graden voorover in richting +x', () => {
    expect(inclinationFromVertical(hip, { x: 1, y: -1 }, 1)).toBeCloseTo(45, 10)
  })
  it('zelfde houding met richting -x geeft hetzelfde teken (gespiegeld)', () => {
    expect(inclinationFromVertical(hip, { x: -1, y: -1 }, -1)).toBeCloseTo(45, 10)
  })
  it('achterover is negatief', () => {
    expect(inclinationFromVertical(hip, { x: -1, y: -1 }, 1)).toBeCloseTo(-45, 10)
  })
  it('horizontaal naar voren = 90', () => {
    expect(inclinationFromVertical(hip, { x: 2, y: 0 }, 1)).toBeCloseTo(90, 10)
  })
})

describe('frameSignals', () => {
  // 1000x1000 beeld, zodat genormaliseerd = pixels / 1000
  const base = (): Pose => Array.from({ length: 33 }, () => [0, 0, 0, 0.9] as [number, number, number, number])
  const put = (p: Pose, i: number, x: number, y: number) => {
    p[i] = [x / 1000, y / 1000, 0, 0.9]
  }
  it('bekende geometrie, richting +1', () => {
    const p = base()
    put(p, LM.leftHip, 500, 500)
    put(p, LM.leftShoulder, 500, 300) // torso 200 px, rechtop
    put(p, LM.leftKnee, 700, 500) // dij horizontaal naar rechts
    put(p, LM.leftAnkle, 700, 700) // onderbeen recht omlaag -> kniehoek 90
    put(p, LM.leftElbow, 500, 400)
    put(p, LM.leftWrist, 700, 400) // elleboog: schouder boven, pols rechts = 90
    const s = frameSignals(p, 'left', 1, 1000, 1000, 0.5)
    expect(s.kneeAngleDeg).toBeCloseTo(90, 6)
    expect(s.hipAngleDeg).toBeCloseTo(90, 6)
    expect(s.trunkInclinationDeg).toBeCloseTo(0, 6)
    expect(s.elbowAngleDeg).toBeCloseTo(90, 6)
    expect(s.handPosition).toBeCloseTo(1.0, 6) // 200 px / 200 px torso
  })
  it('gespiegeld beeld met richting -1 geeft dezelfde waarden', () => {
    const p = base()
    put(p, LM.leftHip, 500, 500)
    put(p, LM.leftShoulder, 500, 300)
    put(p, LM.leftKnee, 300, 500)
    put(p, LM.leftAnkle, 300, 700)
    put(p, LM.leftElbow, 500, 400)
    put(p, LM.leftWrist, 300, 400)
    const s = frameSignals(p, 'left', -1, 1000, 1000, 0.5)
    expect(s.kneeAngleDeg).toBeCloseTo(90, 6)
    expect(s.handPosition).toBeCloseTo(1.0, 6)
  })
  it('punten onder de zichtbaarheidsdrempel geven null', () => {
    const p = base()
    put(p, LM.leftHip, 500, 500)
    put(p, LM.leftShoulder, 500, 300)
    put(p, LM.leftWrist, 700, 400)
    p[LM.leftWrist] = [0.7, 0.4, 0, 0.2]
    const s = frameSignals(p, 'left', 1, 1000, 1000, 0.5)
    expect(s.handPosition).toBeNull()
    expect(s.trunkInclinationDeg).toBeCloseTo(0, 6)
  })
  it('houdt rekening met de beeldverhouding', () => {
    // 2000x1000: een genormaliseerde stap in x is 2x zoveel pixels als in y
    const p = base()
    p[LM.leftHip] = [0.5, 0.5, 0, 0.9]
    p[LM.leftShoulder] = [0.5, 0.3, 0, 0.9] // 200 px omhoog
    p[LM.leftWrist] = [0.6, 0.4, 0, 0.9] // 200 px naar rechts
    const s = frameSignals(p, 'left', 1, 2000, 1000, 0.5)
    expect(s.handPosition).toBeCloseTo(1.0, 6)
  })
})
