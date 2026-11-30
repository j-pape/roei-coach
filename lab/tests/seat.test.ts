import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { AUTOSAVE_VERSION, autosaveKey, isEmptyState, parseSaved, serializeSaved, type SavedState } from '../src/ui/autosave'
import { DEFAULT_SEAT, SEATS, adjacentTime, gtExportName, parseSeat, pickReference, seatSuffix } from '../src/ui/seat'
import { GT_FORMAT_VERSION, parseGroundTruth, serializeGroundTruth, type GtDocument } from '../src/analysis'
import { isSlagDoc, loadSeatGroundtruth, normalizeSeat, seatFileName } from '../eval/seatGroundtruth.mjs'
import { mergeSeatEvents } from '../eval/merge-seat-events.mjs'

const base: SavedState = {
  version: AUTOSAVE_VERSION,
  annotations: [{ type: 'catch', timeSec: 1 }],
  gtFrames: [],
  gtSide: 'right',
  gtMeta: { source: 'coach', annotator: 'Jos', note: '', eventsConfidence: '', confidence: 'medium' },
  gtDraft: [],
}

describe('plaats: opslagsleutel', () => {
  it('slag houdt de oude sleutel (eerder bewaard werk blijft bruikbaar)', () => {
    expect(autosaveKey('a.mp4', 10)).toBe('roei-lab:v1:a.mp4:10.00')
    expect(autosaveKey('a.mp4', 10, 'slag')).toBe(autosaveKey('a.mp4', 10))
  })
  it('elke plaats heeft een eigen sleutel', () => {
    const keys = SEATS.map((s) => autosaveKey('a.mp4', 10, s))
    expect(new Set(keys).size).toBe(SEATS.length)
    expect(autosaveKey('a.mp4', 10, 'boeg')).not.toBe(autosaveKey('a.mp4', 10))
  })
  it('oude opslag zonder plaats/kader blijft geldig', () => {
    const back = parseSaved(serializeSaved(base))!
    expect(back.seat).toBeUndefined()
    expect(back.roi).toBeUndefined()
  })
  it('kader en bootpunt tellen mee als werk', () => {
    expect(isEmptyState({ ...base, annotations: [] })).toBe(true)
    expect(isEmptyState({ ...base, annotations: [], roi: { x: 0.1, y: 0.1, w: 0.2, h: 0.2 } })).toBe(false)
    const withRoi = { ...base, seat: 'boeg' as const, roi: { x: 0.1, y: 0.2, w: 0.3, h: 0.4 }, footTap: { x: 0.5, y: 0.5 }, roiFollow: true }
    expect(parseSaved(serializeSaved(withRoi))).toEqual(withRoi)
  })
})

describe('plaats: waarden en exportnaam', () => {
  it('ontbrekend = slag, onbekend = fout', () => {
    expect(parseSeat(undefined)).toBe('slag')
    expect(parseSeat('')).toBe('slag')
    expect(parseSeat('boeg')).toBe('boeg')
    expect(parseSeat('3')).toBe('3')
    expect(() => parseSeat('stuur')).toThrow()
    expect(DEFAULT_SEAT).toBe('slag')
    expect([...SEATS]).toEqual(['slag', '2', '3', '4', '5', '6', '7', '8', 'boeg'])
  })
  it('exportnaam: slag ongewijzigd, andere plaatsen met achtervoegsel', () => {
    expect(gtExportName('VID_20220525_182749.mp4', 'slag')).toBe('VID_20220525_182749.groundtruth.json')
    expect(gtExportName('VID_20220525_182749.mp4', 'boeg')).toBe('VID_20220525_182749.boeg.groundtruth.json')
    expect(gtExportName('x.mov', '3')).toBe('x.3.groundtruth.json')
    expect(seatSuffix('slag')).toBe('')
  })
})

describe('plaats: bestandsformaat', () => {
  const doc: GtDocument = {
    formatVersion: GT_FORMAT_VERSION,
    clip: { fileName: 'a.mp4', width: 10, height: 10, durationSec: 1 },
    source: 'coach', annotator: 'Jos', date: '2026-01-01', side: 'right',
    events: [{ type: 'catch', timeSec: 1 }], jointFrames: [],
  }
  it('seat is optioneel en blijft behouden', () => {
    expect(parseGroundTruth(serializeGroundTruth(doc)).seat).toBeUndefined()
    expect(parseGroundTruth(serializeGroundTruth({ ...doc, seat: 'boeg' })).seat).toBe('boeg')
    expect(parseSeat(parseGroundTruth(serializeGroundTruth(doc)).seat)).toBe('slag')
  })
})

describe('referentie van de slag', () => {
  const ev = (t: number, type: 'catch' | 'finish' = 'catch') => ({ type, timeSec: t })
  it('eigen opslag gaat voor het bestand; leeg valt terug op het bestand', () => {
    expect(pickReference([ev(2), ev(1, 'finish')], [ev(9)])).toEqual({ catches: [2], finishes: [1], source: 'autosave' })
    expect(pickReference([], [ev(9)]).source).toBe('bestand')
    expect(pickReference(null, null).source).toBe('none')
  })
  it('volgende en vorige markering', () => {
    const ts = [1, 2, 3]
    expect(adjacentTime(ts, 1, 1, 0.01)).toBe(2)
    expect(adjacentTime(ts, 0, 1, 0.01)).toBe(1)
    expect(adjacentTime(ts, 3, 1, 0.01)).toBeNull()
    expect(adjacentTime(ts, 2, -1, 0.01)).toBe(1)
    expect(adjacentTime(ts, 1, -1, 0.01)).toBeNull()
  })
})

describe('eval: ground truth per plaats', () => {
  it('bestandsnamen', () => {
    expect(seatFileName('J06')).toBe('J06.json')
    expect(seatFileName('J06', 'slag')).toBe('J06.json')
    expect(seatFileName('J06', 'boeg')).toBe('J06-boeg.json')
    expect(normalizeSeat(undefined)).toBe('slag')
    expect(() => normalizeSeat('stuur')).toThrow()
    expect(isSlagDoc({})).toBe(true)
    expect(isSlagDoc({ seat: 'boeg' })).toBe(false)
  })
  it('laadt slag en boeg uit de echte map, en null bij ontbrekend', () => {
    const dir = new URL('../eval/groundtruth', import.meta.url).pathname
    expect(loadSeatGroundtruth(dir, 'J06')?.seat ?? 'slag').toBe('slag')
    expect(loadSeatGroundtruth(dir, 'J06', 'boeg')?.seat).toBe('boeg')
    expect(loadSeatGroundtruth(dir, 'J06', '3')).toBeNull()
    expect(loadSeatGroundtruth(dir, 'J06', 'boeg').jointFrames.length).toBeGreaterThan(0)
  })
  it('laadt uit een tijdelijke map', () => {
    const d = mkdtempSync(join(tmpdir(), 'seatgt-'))
    try {
      writeFileSync(join(d, 'X.json'), JSON.stringify({ seat: 'slag', events: [] }))
      writeFileSync(join(d, 'X-boeg.json'), JSON.stringify({ seat: 'boeg', events: [{ type: 'catch', timeSec: 1 }] }))
      expect(loadSeatGroundtruth(d, 'X', 'boeg').events).toHaveLength(1)
      expect(loadSeatGroundtruth(d, 'X').events).toHaveLength(0)
    } finally { rmSync(d, { recursive: true }) }
  })
  it('samenvoegen behoudt de gewrichten en vervangt de events', () => {
    const target = { seat: 'boeg', source: 'developer', events: [{ type: 'catch', timeSec: 9 }], jointFrames: [{ timeSec: 1 }] }
    const coach = { seat: 'boeg', source: 'coach', annotator: 'Jos', events: [{ type: 'finish', timeSec: 3 }, { type: 'catch', timeSec: 2 }] }
    const m = mergeSeatEvents(coach, target)
    expect(m.events.map((e: { timeSec: number }) => e.timeSec)).toEqual([2, 3])
    expect(m.jointFrames).toEqual(target.jointFrames)
    expect(m.source).toBe('developer')
    expect(m.eventsSource).toBe('coach')
    expect(m.eventRange).toEqual({ startSec: 2, endSec: 3 })
    expect(() => mergeSeatEvents({ ...coach, seat: undefined }, target)).toThrow()
  })
})
