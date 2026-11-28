import { describe, expect, it } from 'vitest'
import {
  ImportError,
  SCHEMA_VERSION,
  parseDocument,
  serializeDocument,
  type LabDocument,
} from '../src/analysis/exportSchema'
import { analyse } from '../src/analysis/pipeline'
import { DEFAULT_PARAMS } from '../src/analysis/types'
import { makeRowerFrames } from './helpers/synthetic'

function makeDoc(): LabDocument {
  const raw = makeRowerFrames({ spm: 28, direction: -1, durationSec: 8 })
  // een frame zonder persoon
  raw[10] = { ...raw[10]!, persons: [] }
  const out = analyse(raw, { width: 1280, height: 720 }, DEFAULT_PARAMS)
  return {
    schemaVersion: SCHEMA_VERSION,
    app: { name: 'roei-coach-lab', version: '0.1.0' },
    video: { fileName: 'test.mp4', durationSec: 8, width: 1280, height: 720, cameraView: 'top' },
    analysis: {
      fps: 30,
      frameCount: out.frames.length,
      model: {
        name: 'pose_landmarker_full',
        delegate: 'CPU',
        numPoses: 1,
        runtime: '@mediapipe/tasks-vision',
        runtimeVersion: '1.2.3',
      },
      params: DEFAULT_PARAMS,
    },
    frames: out.frames,
    tracks: out.tracks,
    strokes: out.strokes,
    annotations: [
      { type: 'catch', timeSec: 0.3 },
      { type: 'finish', timeSec: 0.7 },
    ],
  }
}

describe('export en import', () => {
  it('rondreis: serialize -> parse -> serialize geeft identieke tekst', () => {
    const text = serializeDocument(makeDoc())
    const back = parseDocument(text)
    expect(serializeDocument(back)).toBe(text)
  })

  it('bewaart metadata, annotaties, nulls en lege frames', () => {
    const doc = makeDoc()
    const back = parseDocument(serializeDocument(doc))
    expect(back.video.fileName).toBe('test.mp4')
    expect(back.annotations).toEqual(doc.annotations)
    expect(back.frames[10]!.persons).toEqual([])
    expect(back.frames).toHaveLength(doc.frames.length)
    expect(back.strokes.strokes.length).toBe(doc.strokes.strokes.length)
    expect(back.video.cameraView).toBe('top')
    expect(back.tracks[0]!.direction).toBe(-1)
    expect(back.tracks[0]!.signals.handPosition).toHaveLength(doc.frames.length)
    expect(back.tracks[0]!.signals.handPosition[10]).toBeNull()
  })

  it('vult cameraView aan met "side" als het veld ontbreekt', () => {
    const doc = JSON.parse(serializeDocument(makeDoc()))
    delete doc.video.cameraView
    expect(parseDocument(JSON.stringify(doc)).video.cameraView).toBe('side')
    doc.video.cameraView = 'onder'
    expect(() => parseDocument(JSON.stringify(doc))).toThrow()
  })

  it('rondt af op de gedocumenteerde precisie', () => {
    const back = parseDocument(serializeDocument(makeDoc()))
    const lm = back.frames[0]!.persons[0]!.raw[0]!
    for (const v of lm.slice(0, 3)) expect(Math.abs(v * 1e6 - Math.round(v * 1e6))).toBeLessThan(1e-6)
  })

  it('weigert ongeldige bestanden met een foutcode', () => {
    const code = (s: string) => {
      try {
        parseDocument(s)
      } catch (e) {
        return (e as ImportError).code
      }
      return null
    }
    expect(code('{kapot')).toBe('invalidJson')
    expect(code('[]')).toBe('notObject')
    expect(code(JSON.stringify({ schemaVersion: 99 }))).toBe('schemaVersion')
    expect(code(JSON.stringify({ schemaVersion: SCHEMA_VERSION }))).toBe('structure')
    const doc = JSON.parse(serializeDocument(makeDoc()))
    doc.frames[0].persons[0].raw.pop()
    expect(code(JSON.stringify(doc))).toBe('structure')
  })
})
