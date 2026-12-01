import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { DEFAULT_PARAMS, analyse, summariseSession, withDefaults, type RawFrame } from '../src/analysis'

// De sessie-samenvatting (website /analyse/ en Kotlin-app): op de golden-invoer van J06 (slag, handmatig voetpunt) komen dezelfde halen uit als in eval/plausibility.mjs.
const golden = join(import.meta.dirname, '../../android/core/src/test/resources/golden/J06.json')

describe.skipIf(!existsSync(golden))('summariseSession op J06', () => {
  const doc = JSON.parse(readFileSync(golden, 'utf8'))
  const raw: RawFrame[] = doc.input.frames.map((f: { i: number; t: number; persons: number[][]; boat?: number[]; tap?: number[] }) => ({
    index: f.i, timeSec: f.t,
    persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }),
    ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}),
    ...(f.tap ? { tap: { tx: f.tap[0], ty: f.tap[1], ok: !!f.tap[2], inliers: f.tap[3] } } : {}),
  }))
  const params = withDefaults(doc.params.base)
  const size = { width: doc.video.width, height: doc.video.height }
  const res = analyse(raw, size, params)
  const s = summariseSession(res, size, params, { fps: doc.video.fps, footTap: doc.input.footTap })!

  it('geeft halen, betrouwbaarheid en een gemiddelde', () => {
    expect(s.strokes.length).toBeGreaterThan(8)
    expect(s.reliableCount).toBeGreaterThanOrEqual(8)
    expect(s.averageIndices.length).toBeGreaterThanOrEqual(3)
    expect(s.kpiMean).not.toBeNull()
    expect(s.odiagram?.drive.handle).toHaveLength(101)
    expect(s.meanSpm).toBeGreaterThan(18)
    expect(s.meanSpm).toBeLessThan(30)
    const sh = s.kpiMean!
    expect((sh.shareLegs ?? 0) + (sh.shareTrunk ?? 0) + (sh.shareArms ?? 0)).toBeCloseTo(100, 3)
  })
  it('kentallen binnen de plausibele grenzen van eval/plausibility.mjs (geen vaste waarden: de beenketen kan nog veranderen)', () => {
    // grenzen: LIMITS in eval/plausibility.mjs (docs/analyse-algoritmes.md 16.5)
    const k = s.kpiMean!
    expect(k.shareLegs!).toBeGreaterThanOrEqual(35); expect(k.shareLegs!).toBeLessThanOrEqual(65)
    expect(k.shareTrunk!).toBeGreaterThanOrEqual(20); expect(k.shareTrunk!).toBeLessThanOrEqual(45)
    expect(k.shareArms!).toBeGreaterThanOrEqual(10); expect(k.shareArms!).toBeLessThanOrEqual(30)
    expect(k.length!).toBeGreaterThanOrEqual(2.4); expect(k.length!).toBeLessThanOrEqual(3.6)
    expect(k.driveSec!).toBeGreaterThanOrEqual(0.6); expect(k.driveSec!).toBeLessThanOrEqual(1.2)
    expect(k.placementMs!).toBeGreaterThanOrEqual(0); expect(k.placementMs!).toBeLessThanOrEqual(250)
    expect(k.extractionMs!).toBeGreaterThanOrEqual(0); expect(k.extractionMs!).toBeLessThanOrEqual(150)
  })
  it('de gekozen halen zijn betrouwbaar en komen in aanmerking', () => {
    for (const i of s.averageIndices) expect(s.strokes[i]!.eligible).toBe(true)
  })
  it('standaardparameters en golden-parameters geven dezelfde halen', () => {
    const r2 = analyse(raw, size, DEFAULT_PARAMS)
    expect(r2.strokes.strokes.length).toBe(res.strokes.strokes.length)
  })
})
