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

  it('bewaart ROI, tijdsbereik en timing (v2) en leest v1-bestanden zonder die velden', () => {
    const doc = makeDoc()
    doc.frames[3]!.rois = [
      { personIndex: 0, x: 0.1, y: 0.2, w: 0.3, h: 0.4 },
      { personIndex: 1, x: 0.5, y: 0.2, w: 0.3, h: 0.4 },
    ]
    doc.analysis.rois = [{ personIndex: 0, initial: { x: 0.1, y: 0.2, w: 0.3, h: 0.4 }, longSidePx: 512, follow: true }]
    doc.analysis.range = { startSec: 1, endSec: 5 }
    const text = serializeDocument(doc)
    const back = parseDocument(text)
    expect(back.frames[3]!.rois).toEqual(doc.frames[3]!.rois)
    expect(back.analysis.range).toEqual({ startSec: 1, endSec: 5 })
    expect(serializeDocument(back)).toBe(text)
    // oudere ontwikkelvorm met één `roi` wordt omgezet naar `rois`
    const legacy = JSON.parse(text)
    legacy.frames[3].roi = { x: 0.1, y: 0.2, w: 0.3, h: 0.4 }
    delete legacy.frames[3].rois
    legacy.analysis.roi = legacy.analysis.rois[0]
    delete legacy.analysis.rois
    const conv = parseDocument(JSON.stringify(legacy))
    expect(conv.frames[3]!.rois).toEqual([{ personIndex: 0, x: 0.1, y: 0.2, w: 0.3, h: 0.4 }])
    expect(conv.analysis.rois![0]!.longSidePx).toBe(512)
    const v1 = JSON.parse(serializeDocument(makeDoc()))
    v1.schemaVersion = 1
    expect(parseDocument(JSON.stringify(v1)).schemaVersion).toBe(1)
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

  it('bewaart frames[].boat en analysis.hull additief; oudere bestanden zonder die velden blijven geldig', () => {
    const doc = makeDoc()
    const without = parseDocument(serializeDocument(doc))
    expect(without.frames[0]!.boat).toBeUndefined()
    expect(without.analysis.hull ?? null).toBeNull()
    doc.frames[0] = { ...doc.frames[0]!, boat: { tx: 1.234, ty: -0.5, ok: true, inliers: 42 } }
    doc.frames[1] = { ...doc.frames[1]!, boat: { tx: 2, ty: 0, ok: false, inliers: 0 } }
    doc.analysis.hull = { enabled: true, okFraction: 0.5 }
    const back = parseDocument(serializeDocument(doc))
    expect(back.frames[0]!.boat).toEqual({ tx: 1.23, ty: -0.5, ok: true, inliers: 42 })
    expect(back.frames[1]!.boat?.ok).toBe(false)
    expect(back.analysis.hull).toEqual({ enabled: true, okFraction: 0.5 })
    const bad = JSON.parse(serializeDocument(doc))
    bad.frames[0].boat.ok = 'ja'
    expect(() => parseDocument(JSON.stringify(bad))).toThrow()
  })
})
