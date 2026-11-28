import { computed, reactive, ref, shallowRef, watch } from 'vue'
import {
  DEFAULT_PARAMS,
  EMPTY_STROKES,
  ImportError,
  SCHEMA_VERSION,
  analyse,
  compareWithReference,
  derive,
  parseDocument,
  serializeDocument,
  type AnalysisParams,
  type CameraView,
  type Annotation,
  type Frame,
  type LabDocument,
  type RawFrame,
  type StrokeResult,
  type Track,
} from '../analysis'
import { t } from '../i18n'
import {
  AnalysisAborted,
  createLandmarker,
  extractRawFrames,
  modelDisplayName,
  type Delegate,
  type ModelName,
} from '../pose'

export type Status = 'idle' | 'loadingModel' | 'running' | 'done' | 'cancelled' | 'error'

const clone = <T>(x: T): T => JSON.parse(JSON.stringify(x)) as T

// ---- video ----
export const videoFile = shallowRef<File | null>(null)
export const videoUrl = ref<string | null>(null)
export const videoInfo = reactive({ width: 0, height: 0, duration: 0 })
/** Metadata uit een geïmporteerd JSON-bestand (als er nog geen video is geladen). */
export const docVideo = ref<LabDocument['video'] | null>(null)
export const currentTime = ref(0)

// ---- instellingen ----
export const params = reactive<AnalysisParams>(clone(DEFAULT_PARAMS))
export const analysisFps = ref(30)
export const modelName = ref<ModelName>('full')
export const delegate = ref<Delegate>('CPU')
/** Camerastandpunt; wordt alleen opgeslagen. Analyse is voorlopig alleen voor 'side'. */
export const cameraView = ref<CameraView>('side')
export const overlay = reactive({ both: false, raw: false, hideLow: false })

// ---- resultaat ----
export const rawFrames = shallowRef<RawFrame[]>([])
export const frames = shallowRef<Frame[]>([])
export const tracks = shallowRef<Track[]>([])
export const strokes = shallowRef<StrokeResult>(EMPTY_STROKES)
export const annotations = ref<Annotation[]>([])
const undoStack = ref<Annotation[][]>([])

export const status = ref<Status>('idle')
export const progress = reactive({ done: 0, total: 0 })
export const statusMessage = ref('')
export const notices = ref<string[]>([])
export const hasAnalysis = computed(() => frames.value.length > 0)

export const durationSec = computed(() =>
  videoInfo.duration > 0 ? videoInfo.duration : (docVideo.value?.durationSec ?? 0),
)
export const frameStep = computed(() => 1 / analysisFps.value)
export const comparison = computed(() => compareWithReference(strokes.value, annotations.value))

// ---- video laden ----
export function loadVideoFile(file: File): void {
  if (videoUrl.value) URL.revokeObjectURL(videoUrl.value)
  videoFile.value = file
  videoUrl.value = URL.createObjectURL(file)
  currentTime.value = 0
  notices.value = []
  videoInfo.width = 0
  videoInfo.height = 0
  videoInfo.duration = 0
}

/** Aangeroepen door de player zodra de metadata bekend is. */
export function onVideoMetadata(width: number, height: number, duration: number): void {
  videoInfo.width = width
  videoInfo.height = height
  videoInfo.duration = duration
  const d = docVideo.value
  if (d && videoFile.value) {
    const warn: string[] = []
    if (d.fileName !== videoFile.value.name) warn.push(t.io.warnVideoName(videoFile.value.name, d.fileName))
    if (Math.abs(d.durationSec - duration) > 0.5) warn.push(t.io.warnDuration)
    notices.value = warn
  }
}

// ---- analyse ----
let abort: AbortController | null = null
export const modelVersion = __TASKS_VISION_VERSION__

function sizeForAnalysis(): { width: number; height: number } {
  return videoInfo.width > 0
    ? { width: videoInfo.width, height: videoInfo.height }
    : { width: docVideo.value?.width ?? 1, height: docVideo.value?.height ?? 1 }
}

function applyResult(r: { frames: Frame[]; tracks: Track[]; strokes: StrokeResult }): void {
  frames.value = r.frames
  tracks.value = r.tracks
  strokes.value = r.strokes
}

export async function runAnalysis(): Promise<void> {
  if (!videoUrl.value) {
    statusMessage.value = t.analysis.needVideo
    return
  }
  abort = new AbortController()
  const signal = abort.signal
  status.value = 'loadingModel'
  statusMessage.value = t.analysis.loadingModel
  progress.done = 0
  progress.total = 0
  let landmarker: Awaited<ReturnType<typeof createLandmarker>> | null = null
  try {
    landmarker = await createLandmarker({ model: modelName.value, delegate: delegate.value, numPoses: 1 })
    if (signal.aborted) throw new AnalysisAborted()
    status.value = 'running'
    const raw = await extractRawFrames(landmarker, {
      videoUrl: videoUrl.value,
      fps: analysisFps.value,
      signal,
      onProgress: (done, total) => {
        progress.done = done
        progress.total = total
        statusMessage.value = t.analysis.running(done, total)
      },
    })
    rawFrames.value = raw
    docVideo.value = null
    applyResult(analyse(raw, sizeForAnalysis(), params))
    const noPerson = raw.filter((f) => f.persons.length === 0).length
    status.value = 'done'
    statusMessage.value = t.analysis.done(raw.length, noPerson)
  } catch (e) {
    if (e instanceof AnalysisAborted) {
      status.value = 'cancelled'
      statusMessage.value = t.analysis.cancelled
    } else {
      status.value = 'error'
      statusMessage.value = t.analysis.error(e instanceof Error ? e.message : String(e))
    }
  } finally {
    landmarker?.close()
    abort = null
  }
}

export function cancelAnalysis(): void {
  abort?.abort()
}

// ---- herberekenen bij gewijzigde parameters (geen modelrun nodig) ----
let suspendRecompute = false

function recomputeFromRaw(): void {
  if (suspendRecompute || rawFrames.value.length === 0) return
  applyResult(analyse(rawFrames.value, sizeForAnalysis(), params))
}
watch(() => params.smoothing, recomputeFromRaw, { deep: true, flush: 'sync' })

function recomputeDerived(): void {
  if (suspendRecompute || frames.value.length === 0) return
  const r = derive(frames.value, sizeForAnalysis(), params)
  tracks.value = r.tracks
  strokes.value = r.strokes
}
watch(() => [params.signals, params.strokes], recomputeDerived, { deep: true, flush: 'sync' })

export function resetParams(): void {
  Object.assign(params.smoothing, DEFAULT_PARAMS.smoothing)
  Object.assign(params.signals, DEFAULT_PARAMS.signals)
  Object.assign(params.strokes, DEFAULT_PARAMS.strokes)
}

/** Overlay 'beide zijden' + zijde voor de analyse. */
export const trackInfo = computed(() => tracks.value[0] ?? null)

// ---- annotaties ----
function pushUndo(): void {
  undoStack.value.push(clone(annotations.value))
  if (undoStack.value.length > 200) undoStack.value.shift()
}

export function addAnnotation(type: Annotation['type'], timeSec: number): void {
  const tol = frameStep.value / 2
  if (annotations.value.some((a) => a.type === type && Math.abs(a.timeSec - timeSec) < tol)) return
  pushUndo()
  annotations.value = [...annotations.value, { type, timeSec: Math.round(timeSec * 1e6) / 1e6 }].sort(
    (a, b) => a.timeSec - b.timeSec,
  )
}

export function removeAnnotationsAt(timeSec: number): void {
  const tol = frameStep.value * 0.75
  const keep = annotations.value.filter((a) => Math.abs(a.timeSec - timeSec) >= tol)
  if (keep.length === annotations.value.length) return
  pushUndo()
  annotations.value = keep
}

export function removeAnnotation(a: Annotation): void {
  pushUndo()
  annotations.value = annotations.value.filter((x) => x !== a)
}

export function clearAnnotations(): void {
  if (annotations.value.length === 0) return
  pushUndo()
  annotations.value = []
}

export function undoAnnotation(): void {
  const prev = undoStack.value.pop()
  if (prev) annotations.value = prev
}
export const canUndo = computed(() => undoStack.value.length > 0)

// ---- export / import ----
export function buildExport(): { name: string; text: string } | null {
  if (frames.value.length === 0) return null
  const fileName = videoFile.value?.name ?? docVideo.value?.fileName ?? 'video'
  const size = sizeForAnalysis()
  const doc: LabDocument = {
    schemaVersion: SCHEMA_VERSION,
    app: { name: 'roei-coach-lab', version: __APP_VERSION__ },
    video: {
      fileName,
      durationSec: durationSec.value,
      width: size.width,
      height: size.height,
      cameraView: cameraView.value,
    },
    analysis: {
      fps: analysisFps.value,
      frameCount: frames.value.length,
      model: {
        name: modelDisplayName(modelName.value),
        delegate: delegate.value,
        numPoses: 1,
        runtime: '@mediapipe/tasks-vision',
        runtimeVersion: modelVersion,
      },
      params: clone(params),
    },
    frames: frames.value,
    tracks: tracks.value,
    strokes: strokes.value,
    annotations: annotations.value,
  }
  return { name: `${fileName.replace(/\.[^.]+$/, '')}.roei.json`, text: serializeDocument(doc) }
}

export function importErrorMessage(e: unknown): string {
  if (e instanceof ImportError) {
    const detail = e.message.includes(': ') ? e.message.split(': ').slice(1).join(': ') : ''
    switch (e.code) {
      case 'invalidJson':
        return t.io.errInvalidJson
      case 'notObject':
        return t.io.errNotObject
      case 'schemaVersion':
        return t.io.errSchemaVersion(detail)
      case 'structure':
        return t.io.errStructure(detail)
    }
  }
  return e instanceof Error ? e.message : String(e)
}

/** Herstelt de toestand uit een exportbestand, zonder het model te draaien. */
export function importDocument(text: string, fileName: string): void {
  const doc = parseDocument(text)
  suspendRecompute = true
  try {
    analysisFps.value = doc.analysis.fps
    Object.assign(params.smoothing, doc.analysis.params.smoothing)
    Object.assign(params.signals, doc.analysis.params.signals)
    Object.assign(params.strokes, doc.analysis.params.strokes)
    if (doc.analysis.model.name.endsWith('heavy')) modelName.value = 'heavy'
    else modelName.value = 'full'
    delegate.value = doc.analysis.model.delegate === 'GPU' ? 'GPU' : 'CPU'
    docVideo.value = doc.video
    cameraView.value = doc.video.cameraView
    // ruwe frames terugzetten zodat smoothing opnieuw toegepast kan worden
    rawFrames.value = doc.frames.map((f) => ({
      index: f.index,
      timeSec: f.timeSec,
      persons: f.persons.map((p) => p.raw),
    }))
    frames.value = doc.frames
    tracks.value = doc.tracks
    strokes.value = doc.strokes
    annotations.value = doc.annotations
    undoStack.value = []
    status.value = 'done'
    statusMessage.value = t.io.imported(fileName)
    notices.value = videoUrl.value ? [] : [t.io.importedWithoutVideo]
    if (videoFile.value) {
      const warn: string[] = []
      if (doc.video.fileName !== videoFile.value.name)
        warn.push(t.io.warnVideoName(videoFile.value.name, doc.video.fileName))
      if (Math.abs(doc.video.durationSec - videoInfo.duration) > 0.5) warn.push(t.io.warnDuration)
      notices.value = warn
    }
  } finally {
    suspendRecompute = false
  }
}

/** Exposed voor de smoke test: de huidige toestand in één oogopslag. */
export const debugState = computed(() => ({
  status: status.value,
  frames: frames.value.length,
  noPerson: frames.value.filter((f) => f.persons.length === 0).length,
  strokes: strokes.value.strokes.length,
}))


// ---- afspelen en zoeken ----
export const videoEl = shallowRef<HTMLVideoElement | null>(null)
export const playing = ref(false)

export function seek(timeSec: number): void {
  const max = durationSec.value > 0 ? durationSec.value : Infinity
  const tt = Math.min(Math.max(0, timeSec), max)
  currentTime.value = tt
  if (videoEl.value) videoEl.value.currentTime = tt
}

export function stepFrames(n: number): void {
  videoEl.value?.pause()
  // Op het raster van de analyse-frames blijven, zodat markeringen en keypoints samenvallen.
  const idx = Math.round(currentTime.value * analysisFps.value) + n
  seek(idx / analysisFps.value)
}

export function togglePlay(): void {
  const v = videoEl.value
  if (!v) return
  if (v.paused) void v.play()
  else v.pause()
}

export const currentFrameIndex = computed(() => {
  const n = frames.value.length
  if (n === 0) return -1
  return Math.min(n - 1, Math.max(0, Math.round(currentTime.value * analysisFps.value)))
})
