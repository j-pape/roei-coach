import { describe, expect, it } from 'vitest'
import { GT_JOINTS, GtError, parseGroundTruth, serializeGroundTruth, type GtDocument } from '../src/analysis'

const doc: GtDocument = {
  formatVersion: 1,
  clip: { id: '31', fileName: 'a.mp4', width: 848, height: 480, durationSec: 10.8 },
  source: 'developer',
  annotator: 'test',
  date: '2026-11-28',
  side: 'right',
  events: [{ type: 'finish', timeSec: 2.5, confidence: 'low' }, { type: 'catch', timeSec: 1.2345678, confidence: 'high' }],
  jointFrames: [{ timeSec: 1.2, tag: 'catch', joints: { knee: { x: 0.5123456789, y: 0.4, unsure: false }, wrist: { x: 0.6, y: 0.5, unsure: true } } }],
}

describe('ground-truthformaat', () => {
  it('rondreis, gesorteerd en afgerond', () => {
    const back = parseGroundTruth(serializeGroundTruth(doc))
    expect(back.events[0]!.type).toBe('catch')
    expect(back.events[0]!.timeSec).toBeCloseTo(1.234568, 6)
    expect(back.jointFrames[0]!.joints.knee!.x).toBeCloseTo(0.512346, 6)
    expect(back.jointFrames[0]!.joints.wrist!.unsure).toBe(true)
    expect(serializeGroundTruth(back)).toBe(serializeGroundTruth(doc))
  })
  it('gewrichtsvolgorde is vast', () => {
    expect([...GT_JOINTS]).toEqual(['foot', 'ankle', 'knee', 'hip', 'shoulder', 'elbow', 'wrist'])
  })
  it('weigert ongeldige bestanden', () => {
    expect(() => parseGroundTruth('{')).toThrow(GtError)
    expect(() => parseGroundTruth(JSON.stringify({ formatVersion: 9 }))).toThrow(GtError)
    const bad = JSON.parse(serializeGroundTruth(doc))
    bad.jointFrames[0].joints.neus = { x: 1, y: 1, unsure: false }
    expect(() => parseGroundTruth(JSON.stringify(bad))).toThrow(GtError)
  })
})
