// Analyse in de browser: dezelfde code als het lab (alias @lab = ../lab/src). Deze module wordt alleen dynamisch geladen vanuit de client
// (nooit tijdens het statisch genereren), want ze trekt MediaPipe en de hele analysekern binnen.
// Alles blijft in de browser: model en WASM komen van deze site zelf (/analyse/mediapipe/), de video wordt via een object-URL gelezen.
import {
  DEFAULT_PARAMS,
  analyse,
  summariseSession,
  type Frame,
  type RawFrame,
  type SessionSummary,
  type Track,
} from '@lab/analysis'
import { AnalysisAborted, createLandmarker, extractRawFrames, type Delegate } from '@lab/pose'
import { ANALYSIS_FPS, initialRoiAt } from './frames'

export { AnalysisAborted }

export const MEDIAPIPE_DIR = '/analyse/mediapipe'
export const MODEL_URL = `${MEDIAPIPE_DIR}/pose_landmarker_heavy.task`

/** Grootte van het model (bytes), voor de voortgang als de server geen Content-Length geeft; ca. 31 MB. */
export const MODEL_APPROX_BYTES = 30_664_242

let modelBytes: Uint8Array | null = null

/** Haalt het model met voortgang (0..1) op en houdt het in het geheugen voor de volgende run op deze pagina. Pas aangeroepen ná de bevestiging van de bezoeker. */
async function fetchModel(signal: AbortSignal, onModelProgress: (frac: number) => void): Promise<Uint8Array> {
  if (modelBytes) return modelBytes
  const res = await fetch(MODEL_URL, { signal })
  if (!res.ok || !res.body) throw new Error(`Model laden mislukt (HTTP ${res.status})`)
  const total = Number(res.headers.get('content-length')) || MODEL_APPROX_BYTES
  const reader = res.body.getReader()
  const chunks: Uint8Array[] = []
  let got = 0
  for (;;) {
    const { done, value } = await reader.read()
    if (done) break
    chunks.push(value)
    got += value.length
    onModelProgress(Math.min(1, got / total))
  }
  const out = new Uint8Array(got)
  let off = 0
  for (const c of chunks) { out.set(c, off); off += c.length }
  modelBytes = out
  return out
}

export interface RunOptions {
  videoUrl: string
  /** Genormaliseerde tik op de roeier in het beginbeeld. */
  tap: { x: number; y: number }
  /** Optioneel: genormaliseerde tik op het voetenbord. */
  footTap?: { x: number; y: number } | null
  videoWidth: number
  videoHeight: number
  startSec: number
  endSec: number
  /** true = alleen de CPU (geen GPU proberen). */
  cpuOnly: boolean
  signal: AbortSignal
  onPhase: (phase: 'loadingModel' | 'running' | 'computing') => void
  onProgress: (done: number, total: number) => void
  /** Voortgang (0..1) van het downloaden van het model. */
  onModelProgress?: (frac: number) => void
}

export interface RunResult {
  summary: SessionSummary | null
  frames: Frame[]
  tracks: Track[]
  videoWidth: number
  videoHeight: number
  startSec: number
  endSec: number
  delegate: Delegate
  /** Analysetijd in seconden (alleen het volgen per beeld). */
  elapsedSec: number
  frameCount: number
  noPersonFrames: number
  footTap: { x: number; y: number } | null
}

async function runOnce(o: RunOptions, delegate: Delegate): Promise<{ raw: RawFrame[]; videoWidth: number; videoHeight: number; elapsedSec: number }> {
  o.onPhase('loadingModel')
  const modelBuffer = await fetchModel(o.signal, o.onModelProgress ?? (() => {}))
  const landmarker = await createLandmarker({
    model: 'heavy', delegate, numPoses: 1, runningMode: 'VIDEO', wasmDir: MEDIAPIPE_DIR, modelBuffer,
  })
  try {
    if (o.signal.aborted) throw new AnalysisAborted()
    o.onPhase('running')
    const t0 = performance.now()
    const res = await extractRawFrames(landmarker, {
      videoUrl: o.videoUrl,
      fps: ANALYSIS_FPS,
      signal: o.signal,
      range: { startSec: o.startSec, endSec: o.endSec },
      runningMode: 'VIDEO',
      hull: true,
      footTap: o.footTap ? { x: o.footTap.x * o.videoWidth, y: o.footTap.y * o.videoHeight } : null,
      roi: { initial: initialRoiAt(o.tap.x, o.tap.y, o.videoWidth, o.videoHeight), longSidePx: 512, follow: true },
      onProgress: o.onProgress,
    })
    return { raw: res.frames, videoWidth: res.videoWidth, videoHeight: res.videoHeight, elapsedSec: (performance.now() - t0) / 1000 }
  } finally {
    landmarker.close()
  }
}

/** Draait de analyse: pose per beeld, volgen, halen, beoordeling en kentallen. GPU eerst (tenzij `cpuOnly`), bij een fout opnieuw op de CPU. */
export async function runAnalysis(o: RunOptions): Promise<RunResult> {
  let delegate: Delegate = o.cpuOnly ? 'CPU' : 'GPU'
  let out
  try {
    out = await runOnce(o, delegate)
  } catch (e) {
    if (e instanceof AnalysisAborted || delegate === 'CPU') throw e
    delegate = 'CPU'
    out = await runOnce(o, delegate)
  }
  o.onPhase('computing')
  await new Promise((r) => setTimeout(r, 0))
  const size = { width: out.videoWidth, height: out.videoHeight }
  const res = analyse(out.raw, size, DEFAULT_PARAMS)
  const footTap = o.footTap ?? null
  const summary = summariseSession(res, size, DEFAULT_PARAMS, {
    fps: ANALYSIS_FPS,
    footTap: footTap ? { x: footTap.x * size.width, y: footTap.y * size.height } : null,
  })
  return {
    summary,
    frames: res.frames,
    tracks: res.tracks,
    videoWidth: size.width,
    videoHeight: size.height,
    startSec: o.startSec,
    endSec: o.endSec,
    delegate,
    elapsedSec: out.elapsedSec,
    frameCount: out.raw.length,
    noPersonFrames: out.raw.filter((f) => f.persons.length === 0).length,
    footTap,
  }
}
