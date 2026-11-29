// Zet de ruwe Python-uitvoer (<clip>-<modus>.raw.json) om naar een schema-v2 bestand (<clip>-<modus>.roei.json) met
// dezelfde rekenkern als het lab (lab/src/analysis: smoothing, zijde/richting, signalen, haaldetectie) en controleert
// dat het resultaat door de TS-importer (parseDocument) komt. Gebruik: node --experimental-transform-types finalize.mjs raw.json uit.roei.json
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import './ts-loader.mjs'

const here = import.meta.dirname
const labRoot = process.env.ROEI_LAB_ROOT ?? resolve(here, '..', '..') // .../lab (of /app in Docker)
const { analyse } = await import(resolve(labRoot, 'src/analysis/pipeline.ts'))
const { serializeDocument, parseDocument, SCHEMA_VERSION } = await import(resolve(labRoot, 'src/analysis/exportSchema.ts'))
const { DEFAULT_PARAMS } = await import(resolve(labRoot, 'src/analysis/types.ts'))

const [rawPath, outPath] = process.argv.slice(2)
const raw = JSON.parse(readFileSync(rawPath, 'utf8'))
const W = raw.width, H = raw.height
const ZERO = Array.from({ length: 33 }, () => [0, 0, 0, 0])

// Persoon-slot k = k-de track in raw.order. Een slot dat in een frame ontbreekt maar later weer opduikt, krijgt een
// "spookpose": de laatst bekende positie met visibility 0 (zo blijft het One Euro-filter rustig). Slots achteraan
// zonder persoon worden weggelaten; een frame zonder enige persoon heeft persons: [].
const last = raw.order.map(() => null)
const rawFrames = raw.frames.map((f) => {
  const bySlot = new Map(f.persons.filter((p) => p.mp33).map((p) => [p.slot, p]))
  const maxSlot = Math.max(-1, ...bySlot.keys())
  const persons = []
  const rois = []
  for (let k = 0; k <= maxSlot; k++) {
    const p = bySlot.get(k)
    if (p) {
      persons.push(p.mp33)
      last[k] = p.mp33
      // het kader dat naar het pose-model ging (detectiekader x pad), genormaliseerd op het volledige beeld
      const [x1, y1, x2, y2] = p.box
      const cx = (x1 + x2) / 2, cy = (y1 + y2) / 2, w = (x2 - x1) * raw.pad, h = (y2 - y1) * raw.pad
      rois.push({ personIndex: k, x: (cx - w / 2) / W, y: (cy - h / 2) / H, w: w / W, h: h / H })
    } else {
      persons.push(last[k] ? last[k].map((l) => [l[0], l[1], l[2], 0]) : ZERO)
    }
  }
  return { index: f.index, timeSec: f.timeSec, persons, ...(rois.length ? { rois } : {}) }
})

const params = structuredClone(DEFAULT_PARAMS)
params.signals.minVisibility = 0.3 // RTMPose/ViTPose-scores liggen lager dan MediaPipe-visibility; zie docs/modelkeuze.md
const size = { width: W, height: H }
const out = analyse(rawFrames, size, params)
const slots = out.tracks.length
const doc = {
  schemaVersion: SCHEMA_VERSION,
  app: { name: 'roei-coach-eval-py', version: '0.1.0' },
  video: { fileName: raw.file, durationSec: raw.durationSec, width: W, height: H, cameraView: 'side' },
  analysis: {
    fps: raw.fps,
    frameCount: out.frames.length,
    model: {
      name: raw.model.name,
      delegate: 'CPU',
      numPoses: slots,
      minConfidence: 0.1,
      runtime: 'rtmlib+onnxruntime',
      runtimeVersion: raw.model.runtimeVersion ?? 'rtmlib 0.0.16 / onnxruntime 1.32.0',
    },
    params,
    timing: raw.timing,
  },
  frames: out.frames,
  tracks: out.tracks,
  strokes: out.strokes,
  annotations: [],
}
const text = serializeDocument(doc)
// Controle: de TS-importer moet het bestand terugleggen en opnieuw identiek kunnen serialiseren.
const back = parseDocument(text)
if (serializeDocument(back) !== text) throw new Error('import/export is niet idempotent')
mkdirSync(dirname(outPath), { recursive: true })
writeFileSync(outPath, text)
const t0 = out.tracks[0]
const spm = out.strokes.strokes.map((s) => s.spm).sort((a, b) => a - b)
console.log(JSON.stringify({
  imported: true,
  frames: back.frames.length,
  slots,
  side: t0?.side ?? null,
  direction: t0?.direction ?? null,
  strokes: out.strokes.strokes.length,
  medianSpm: spm.length ? spm[spm.length >> 1] : null,
  bytes: text.length,
}))
