import { describe, expect, it } from 'vitest'
import { DEFAULT_PARAMS, analyse, type GtDocument } from '../src/analysis'
import { pool, scorePck, scoreStrokes } from '../eval/score.mjs'
import { makeCycleFrames } from './helpers/cycle'
import { catchTimes } from './helpers/synthetic'

const W = 1280
const H = 720

function setup(spm = 24) {
  const raw = makeCycleFrames({ spm, direction: 1, durationSec: 20, noise: 0.0005 })
  const out = analyse(raw, { width: W, height: H }, { ...DEFAULT_PARAMS, strokes: { ...DEFAULT_PARAMS.strokes, method: 'cycle' } })
  const doc = {
    video: { fileName: 'x.mp4', width: W, height: H, durationSec: 20 },
    analysis: { fps: 30, params: DEFAULT_PARAMS },
    frames: out.frames,
    strokes: out.strokes,
  }
  const catches = catchTimes(spm, 20, 0.4)
  const frames = [3, 5, 8, 12].map((k, i) => {
    const fr = out.frames[k * 30]!
    const p = fr.persons[0]!.raw
    const j = (idx: number, dx = 0) => ({ x: p[idx]![0] + dx, y: p[idx]![1], unsure: false })
    return {
      timeSec: fr.timeSec,
      tag: (i === 0 ? 'catch' : 'other') as 'catch' | 'other',
      joints: {
        foot: { x: p[31]![0], y: p[31]![1], unsure: false },
        ankle: j(27), knee: j(25), hip: j(23), shoulder: j(11), elbow: j(13), wrist: j(15),
      },
    }
  })
  const gt: GtDocument = {
    formatVersion: 1,
    clip: { fileName: 'x.mp4', width: W, height: H, durationSec: 20 },
    source: 'developer', annotator: 'test', date: '2026-01-01', side: 'left',
    events: catches.slice(1, 7).map((t) => ({ type: 'catch' as const, timeSec: t })),
    jointFrames: frames,
  }
  return { doc, gt }
}

describe('scoring', () => {
  it('PCK 100% als de referentie op de voorspelling ligt, 0% als ze ver ernaast ligt', () => {
    const { doc, gt } = setup()
    const a = scorePck(doc, gt)
    for (const j of ['ankle', 'knee', 'hip', 'shoulder', 'elbow', 'wrist']) expect(a.all[j].hit).toBe(a.all[j].n)
    const shifted = structuredClone(gt)
    for (const f of shifted.jointFrames) for (const p of Object.values(f.joints)) p!.x += 0.2
    const b = scorePck(doc, shifted)
    expect(b.all.knee.hit).toBe(0)
  })

  it('onzekere punten tellen niet mee; frames zonder persoon tellen als mis', () => {
    const { doc, gt } = setup()
    gt.jointFrames[1]!.joints.wrist!.unsure = true
    const a = scorePck(doc, gt)
    expect(a.all.wrist.n).toBe(gt.jointFrames.length - 1)
    const empty = structuredClone(doc)
    empty.frames[gt.jointFrames[0]!.timeSec * 30]!.persons = []
    const b = scorePck(empty, gt)
    expect(b.all.hip.hit).toBe(b.all.hip.n - 1)
    expect(b.catch.hip.hit).toBe(0)
  })

  it('haalmetrieken: recall, extra, SPM-fout en tijdfouten', () => {
    const { doc, gt } = setup()
    const s = scoreStrokes(doc.strokes, gt)
    expect(s.recall).toBe(1)
    expect(s.extra).toBeLessThanOrEqual(1)
    expect(Math.abs(Math.max(...s.spmErrors.map(Math.abs)))).toBeLessThan(1)
    for (const d of s.catchDiffsMs) expect(Math.abs(d)).toBeLessThan(100)
    // een gemiste detectie verlaagt de recall
    const broken = structuredClone(doc.strokes)
    broken.catches.splice(4, 1)
    expect(scoreStrokes(broken, gt).recall).toBeLessThan(1)
    // pool telt op
    const p = pool([{ pck: scorePck(doc, gt), strokes: s }, { pck: scorePck(doc, gt), strokes: s }])
    expect(p.strokes.gtCatches).toBe(2 * s.gtCatches)
  })
})
