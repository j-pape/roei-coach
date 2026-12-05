import { describe, expect, it } from 'vitest'
import { GT_ALL_POINTS, GT_BOAT_POINTS, GT_JOINTS, GT_POINT_SETS, GtError, parseGroundTruth, serializeGroundTruth, type GtDocument } from '../src/analysis'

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
  it('bootpunten (dol, voetenbord) zijn optioneel en doen de rondreis mee', () => {
    expect([...GT_BOAT_POINTS]).toEqual(['oarlock', 'footboard'])
    expect([...GT_ALL_POINTS]).toEqual([...GT_JOINTS, ...GT_BOAT_POINTS])
    const withBoat: GtDocument = {
      ...doc,
      jointFrames: [{ timeSec: 1.2, tag: 'catch', joints: { wrist: { x: 0.6, y: 0.5, unsure: true }, footboard: { x: 0.4, y: 0.6, unsure: false }, oarlock: { x: 0.5123456789, y: 0.55, unsure: false } } }],
    }
    const back = parseGroundTruth(serializeGroundTruth(withBoat))
    expect(back.jointFrames[0]!.joints.oarlock!.x).toBeCloseTo(0.512346, 6)
    expect(back.jointFrames[0]!.joints.footboard!.unsure).toBe(false)
    // vaste volgorde in het bestand: gewrichten eerst, dan dol, dan voetenbord
    expect(Object.keys(JSON.parse(serializeGroundTruth(withBoat)).jointFrames[0].joints)).toEqual(['wrist', 'oarlock', 'footboard'])
    expect(serializeGroundTruth(back)).toBe(serializeGroundTruth(withBoat))
  })
  it('een bestand zonder bootpunten blijft byte-voor-byte hetzelfde na lezen en schrijven', () => {
    const text = serializeGroundTruth(doc)
    expect(text).not.toContain('oarlock')
    expect(serializeGroundTruth(parseGroundTruth(text))).toBe(text)
  })
  it('klikreeksen van de lab-UI: gewrichten ongewijzigd, kern- en bootreeks bevatten de bootpunten', () => {
    expect([...GT_POINT_SETS.joints]).toEqual([...GT_JOINTS])
    expect([...GT_POINT_SETS.core]).toEqual(['shoulder', 'hip', 'wrist', 'oarlock', 'footboard'])
    expect([...GT_POINT_SETS.boat]).toEqual(['oarlock', 'footboard'])
  })
})
