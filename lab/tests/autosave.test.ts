import { describe, expect, it } from 'vitest'
import { AUTOSAVE_VERSION, autosaveKey, isEmptyState, parseSaved, serializeSaved, type SavedState } from '../src/ui/autosave'

const state: SavedState = {
  version: AUTOSAVE_VERSION,
  annotations: [{ type: 'catch', timeSec: 1.2 }, { type: 'finish', timeSec: 2.1 }],
  gtFrames: [{ timeSec: 1.2, tag: 'catch', joints: { knee: { x: 0.5, y: 0.4, unsure: true } } }],
  gtSide: 'right',
  gtMeta: { source: 'coach', annotator: 'Jos', note: '', eventsConfidence: '', confidence: 'medium' },
  gtDraft: [{ x: 0.1, y: 0.2, unsure: false }, null],
}

describe('autosave', () => {
  it('rondreis', () => {
    expect(parseSaved(serializeSaved(state))).toEqual(state)
  })
  it('weigert ongeldige of onbekende data', () => {
    expect(parseSaved(null)).toBeNull()
    expect(parseSaved('{kapot')).toBeNull()
    expect(parseSaved(JSON.stringify({ ...state, version: 99 }))).toBeNull()
    expect(parseSaved(JSON.stringify({ ...state, annotations: [{ type: 'x', timeSec: 1 }] }))).toBeNull()
    expect(parseSaved(JSON.stringify({ ...state, gtSide: 'boven' }))).toBeNull()
  })
  it('sleutel hangt aan bestandsnaam en duur', () => {
    expect(autosaveKey('a.mp4', 10.004)).toBe(autosaveKey('a.mp4', 10.0))
    expect(autosaveKey('a.mp4', 10)).not.toBe(autosaveKey('b.mp4', 10))
    expect(autosaveKey('a.mp4', 10)).not.toBe(autosaveKey('a.mp4', 11))
  })
  it('lege toestand wordt herkend', () => {
    expect(isEmptyState({ ...state, annotations: [], gtFrames: [], gtDraft: [] })).toBe(true)
    expect(isEmptyState(state)).toBe(false)
  })
})
