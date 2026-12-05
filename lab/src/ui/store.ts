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
  GT_FORMAT_VERSION,
  GT_ALL_POINTS,
  GT_POINT_SETS,
  parseGroundTruth,
  serializeGroundTruth,
  DEFAULT_SEGMENT_PARAMS,
  legModel,
  averageCycle,
  buildBoatFrame,
  assessedProfiles,
  cyclesFromEvents,
  segmentSeries,
  type Cycle,
  type AnalysisParams,
  type GtConfidence,
  type GtDocument,
  type GtFrame,
  type GtPoint,
  type GtPointName,
  type GtPointSet,
  type Side,
  type CameraView,
  type Annotation,
  type Frame,
  type LabDocument,
  type RawFrame,
  type Roi,
  type StrokeResult,
  type Track,
} from '../analysis'
import { t } from '../i18n'
import { DEFAULT_SEAT, NO_REF, REFERENCE_SEAT, adjacentTime, gtExportName, parseSeat, pickReference, type RefMarks, type Seat } from './seat'
import { AUTOSAVE_VERSION, autosaveKey, isEmptyState, parseSaved, serializeSaved, storage, type SavedState } from './autosave'
import {
  AnalysisAborted,
  createLandmarker,
  extractRawFrames,
  type RunningMode,
  type TimingSummary,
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
export const modelName = ref<ModelName>('heavy')
export const delegate = ref<Delegate>('CPU')
/** Camerastandpunt; wordt alleen opgeslagen. Analyse is voorlopig alleen voor 'side'. */
export const cameraView = ref<CameraView>('side')
/** Startkader om de roeier (volledig-frame, genormaliseerd); null = hele beeld naar het model. */
export const roi = ref<Roi | null>(null)
export const roiFollow = ref(true)
export const roiLongSide = ref(512)
/** Tekenstand voor het kader in de videoweergave. */
export const roiDrawing = ref(false)
/** Getikt bootpunt (voetenbord of boeg), genormaliseerd in het volledige beeld; `footTapping` = de volgende klik op de video zet het punt. */
export const footTap = ref<{ x: number; y: number } | null>(null)
export const footTapping = ref(false)
/** Alleen dit bereik analyseren (seconden); null = begin/einde van de video. */
export const rangeStart = ref<number | null>(null)
export const rangeEnd = ref<number | null>(null)
export const runningMode = ref<RunningMode>('VIDEO')
export const minConfidence = ref(0.5)
/** Romp-volgen (bootkader) tijdens de analyse; uit = terugval op het heupgemiddelde. */
export const hullEnabled = ref(true)
export const timing = ref<TimingSummary | null>(null)
export const overlay = reactive({ both: false, raw: false, hideLow: false, thickness: 'fine' as 'fine' | 'normal' | 'thick', inset: 'bottom-left' as 'bottom-left' | 'bottom-right' | 'off', framing: 'wide' as 'rower' | 'wide', segments: true, legs: 'constrained' as 'constrained' | 'detected' })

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
export const analysing = computed(() => status.value === 'loadingModel' || status.value === 'running')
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
  seatStash.clear()
  saveKey = null // tot de metadata bekend is, niets onder de oude sleutel wegschrijven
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
  if (videoFile.value) restoreSaved(videoFile.value.name, duration)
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
    landmarker = await createLandmarker({
      model: modelName.value,
      delegate: delegate.value,
      numPoses: 1,
      runningMode: runningMode.value,
      minConfidence: minConfidence.value,
    })
    if (signal.aborted) throw new AnalysisAborted()
    status.value = 'running'
    const range =
      rangeStart.value !== null || rangeEnd.value !== null
        ? { startSec: rangeStart.value ?? 0, endSec: rangeEnd.value ?? durationSec.value }
        : null
    const res = await extractRawFrames(landmarker, {
      videoUrl: videoUrl.value,
      fps: analysisFps.value,
      signal,
      range,
      runningMode: runningMode.value,
      hull: hullEnabled.value,
      footTap: footTap.value ? { x: footTap.value.x * videoInfo.width, y: footTap.value.y * videoInfo.height } : null,
      roi: roi.value ? { initial: roi.value, longSidePx: roiLongSide.value, follow: roiFollow.value } : null,
      onProgress: (done, total) => {
        progress.done = done
        progress.total = total
        statusMessage.value = t.analysis.running(done, total)
      },
    })
    const raw = res.frames
    if (videoInfo.width === 0) {
      videoInfo.width = res.videoWidth
      videoInfo.height = res.videoHeight
      videoInfo.duration = res.videoDuration
    }
    timing.value = res.timing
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

export function setRangeStart(): void {
  rangeStart.value = Math.round(currentTime.value * 1e6) / 1e6
  if (rangeEnd.value !== null && rangeEnd.value <= rangeStart.value) rangeEnd.value = null
}
export function setRangeEnd(): void {
  rangeEnd.value = Math.round(currentTime.value * 1e6) / 1e6
  if (rangeStart.value !== null && rangeStart.value >= rangeEnd.value) rangeStart.value = null
}
export function clearRange(): void {
  rangeStart.value = null
  rangeEnd.value = null
}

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
        minConfidence: minConfidence.value,
        runtime: '@mediapipe/tasks-vision',
        runtimeVersion: modelVersion,
      },
      params: clone(params),
      runningMode: runningMode.value,
      hull: hullFrames.value >= 0 ? { enabled: hullEnabled.value, okFraction: hullFrames.value } : null,
      footTap: footTap.value ? { x: footTap.value.x, y: footTap.value.y } : null,
      rois: roi.value
        ? [{ personIndex: 0, initial: roi.value, longSidePx: roiLongSide.value, follow: roiFollow.value }]
        : null,
      range:
        rangeStart.value !== null || rangeEnd.value !== null
          ? { startSec: rangeStart.value ?? 0, endSec: rangeEnd.value ?? durationSec.value }
          : null,
      timing: timing.value,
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
    if (doc.analysis.params.boat) Object.assign(params.boat, doc.analysis.params.boat)
    hullEnabled.value = doc.analysis.hull ? doc.analysis.hull.enabled : true
    if (doc.analysis.model.name.endsWith('heavy')) modelName.value = 'heavy'
    else modelName.value = 'full'
    delegate.value = doc.analysis.model.delegate === 'GPU' ? 'GPU' : 'CPU'
    docVideo.value = doc.video
    runningMode.value = doc.analysis.runningMode ?? 'VIDEO'
    minConfidence.value = doc.analysis.model.minConfidence ?? 0.5
    const r0 = doc.analysis.rois?.find((q) => q.personIndex === 0) ?? null
    roi.value = r0?.initial ?? null
    roiFollow.value = r0?.follow ?? true
    roiLongSide.value = r0?.longSidePx ?? 512
    rangeStart.value = doc.analysis.range?.startSec ?? null
    rangeEnd.value = doc.analysis.range?.endSec ?? null
    timing.value = doc.analysis.timing ?? null
    cameraView.value = doc.video.cameraView
    // ruwe frames terugzetten zodat smoothing opnieuw toegepast kan worden
    rawFrames.value = doc.frames.map((f) => ({
      index: f.index,
      timeSec: f.timeSec,
      persons: f.persons.map((p) => p.raw),
      ...(f.rois ? { rois: f.rois } : {}),
      ...(f.boat ? { boat: f.boat } : {}),
      ...(f.tap ? { tap: f.tap } : {}),
    }))
    footTap.value = doc.analysis.footTap ?? null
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

/** Mediatijd van het videoframe dat nu getoond wordt (via requestVideoFrameCallback), of de laatst bekende tijd. */
export const frameTime = ref(0)

/**
 * Seekdoel iets voorbij de nominale frametijd, zodat we binnen het doelframe landen en niet in het vorige
 * (een pts die net onder het doel ligt geeft anders het vorige beeld). Zelfde idee als in de extractor.
 */
export const UI_SEEK_EPSILON_SEC = 0.003
const SEEK_TIMEOUT_MS = 5000
const PRESENT_TIMEOUT_MS = 500

/** Houdt `frameTime` bij voor de zichtbare video. Aanroepen zodra het video-element bestaat. */
export function trackFrames(v: HTMLVideoElement): void {
  if (!('requestVideoFrameCallback' in v)) return
  const cb = (_now: number, meta: { mediaTime: number }) => {
    frameTime.value = meta.mediaTime
    v.requestVideoFrameCallback(cb)
  }
  v.requestVideoFrameCallback(cb)
}

// Eén seek tegelijk, de laatste wens wint: Firefox breekt een lopende seek af zodra er een nieuwe komt, en bij
// een lange GOP (1080p) duurt een seek lang. Snel achter elkaar seeken zou dan nooit een beeld opleveren.
let pumping = false
let wanted: number | null = null
let pendingSteps = 0

function waitEvent(v: HTMLVideoElement, ev: string, ms: number): Promise<void> {
  return new Promise((resolve) => {
    const t = setTimeout(resolve, ms)
    v.addEventListener(ev, () => { clearTimeout(t); resolve() }, { once: true })
  })
}

/** Seek en wacht tot het nieuwe frame getoond wordt; geeft de mediatijd van dat frame. */
async function seekPresent(v: HTMLVideoElement, target: number): Promise<void> {
  let presented: Promise<number | null> | null = null
  if ('requestVideoFrameCallback' in v) {
    presented = new Promise((resolve) => {
      const t = setTimeout(() => resolve(null), SEEK_TIMEOUT_MS + PRESENT_TIMEOUT_MS)
      v.requestVideoFrameCallback((_n, meta) => { clearTimeout(t); resolve(meta.mediaTime) })
    })
  }
  const seeked = waitEvent(v, 'seeked', SEEK_TIMEOUT_MS)
  v.currentTime = target
  await seeked
  const mt = presented ? await Promise.race([presented, new Promise<null>((r) => setTimeout(() => r(null), PRESENT_TIMEOUT_MS))]) : null
  frameTime.value = mt ?? target
}

async function pump(): Promise<void> {
  if (pumping) return
  pumping = true
  try {
    for (;;) {
      const v = videoEl.value
      if (!v) break
      if (pendingSteps !== 0) {
        const k = pendingSteps
        pendingSteps = 0
        // Geen "even afspelen" voor één frame vooruit: dat is in Firefox niet frame-nauwkeurig (pauze komt te laat).
        wanted = Math.max(0, (wanted ?? frameTime.value) + k / analysisFps.value)
      }
      if (wanted !== null) {
        const t = wanted
        wanted = null
        await seekPresent(v, t + UI_SEEK_EPSILON_SEC)
        currentTime.value = frameTime.value
        continue
      }
      break
    }
  } finally {
    pumping = false
  }
}

export function seek(timeSec: number): void {
  const max = durationSec.value > 0 ? durationSec.value : Infinity
  const tt = Math.min(Math.max(0, timeSec), max)
  currentTime.value = tt
  if (!videoEl.value) return
  wanted = tt
  pendingSteps = 0
  void pump()
}

export function stepFrames(n: number): void {
  const v = videoEl.value
  if (!v) return
  v.pause()
  pendingSteps += n
  void pump()
}

export function togglePlay(): void {
  const v = videoEl.value
  if (!v) return
  if (v.paused) void v.play()
  else v.pause()
}

/** Positie in `frames` van het frame dat bij de huidige tijd hoort (dichtstbijzijnde mediatijd), of -1. */
export function frameIndexAt(list: Frame[], timeSec: number, fps: number): number {
  const n = list.length
  if (n === 0) return -1
  let lo = 0
  let hi = n - 1
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (list[mid]!.timeSec < timeSec) lo = mid + 1
    else hi = mid
  }
  if (lo > 0 && Math.abs(list[lo - 1]!.timeSec - timeSec) <= Math.abs(list[lo]!.timeSec - timeSec)) lo--
  // buiten het geanalyseerde bereik (bijv. een deel van de video is overgeslagen): geen frame
  return Math.abs(list[lo]!.timeSec - timeSec) <= 1.5 / fps ? lo : -1
}

export const currentFrameIndex = computed(() => frameIndexAt(frames.value, currentTime.value, analysisFps.value))

// ---- ground truth: gewrichten aanklikken en catch/finish als referentie ----
export const gtFrames = ref<GtFrame[]>([])
export const gtSide = ref<Side>('left')
export const gtMeta = reactive({
  source: 'coach' as GtDocument['source'],
  annotator: '',
  note: '',
  eventsConfidence: '',
  confidence: 'medium' as GtConfidence,
})
/** Op de huidige pauzeframe gewrichten aanklikken (aan/uit). */
export const gtActive = ref(false)
/** Geplaatste punten in vaste volgorde (GT_JOINTS); null = overgeslagen (niet zichtbaar). */
export const gtDraft = ref<(GtPoint | null)[]>([])
export const gtUnsure = ref(false)
export const gtTag = ref<GtFrame['tag']>('other')
export const gtZoom = ref(1)
/** Welke reeks punten nu achter elkaar wordt aangeklikt: gewrichten (standaard), kernpunten + bootpunten, of alleen bootpunten. */
export const gtPointSet = ref<GtPointSet>('joints')
/** De puntnamen van de gekozen reeks, in klikvolgorde. */
export const gtPoints = computed<readonly GtPointName[]>(() => GT_POINT_SETS[gtPointSet.value])
export const gtNextJoint = computed(() => gtPoints.value[gtDraft.value.length] ?? null)

/** Een andere reeks kiezen begint het concept opnieuw (de plaatsen in het concept horen bij de reeks). */
export function setGtPointSet(set: GtPointSet): void {
  if (set === gtPointSet.value) return
  gtPointSet.value = set
  gtDraft.value = []
  gtUnsure.value = false
}

export function gtPlace(x: number, y: number): void {
  if (gtDraft.value.length >= gtPoints.value.length) return
  gtDraft.value = [...gtDraft.value, { x: Math.round(x * 1e6) / 1e6, y: Math.round(y * 1e6) / 1e6, unsure: gtUnsure.value }]
  gtUnsure.value = false
}
export function gtSkip(): void {
  if (gtDraft.value.length >= gtPoints.value.length) return
  gtDraft.value = [...gtDraft.value, null]
  gtUnsure.value = false
}
export function gtUndo(): void {
  gtDraft.value = gtDraft.value.slice(0, -1)
}
const gtFrameAt = (t: number): number => gtFrames.value.findIndex((f) => Math.abs(f.timeSec - t) < 0.5 / analysisFps.value)

/**
 * Slaat het getekende frame op (vervangt een bestaand frame op dezelfde tijd). Alleen de punten van de gekozen reeks worden
 * vervangen: eerder opgeslagen punten buiten die reeks (bijv. de gewrichten als je alleen bootpunten klikt) blijven staan.
 */
export function gtSaveFrame(): void {
  const names = gtPoints.value
  const placed: GtFrame['joints'] = {}
  gtDraft.value.forEach((p, i) => {
    if (p) placed[names[i]!] = p
  })
  if (Object.keys(placed).length === 0) return
  const t = Math.round(currentTime.value * 1e4) / 1e4
  const k = gtFrameAt(t)
  const joints: GtFrame['joints'] = {}
  if (k >= 0) for (const n of GT_ALL_POINTS) if (!names.includes(n) && gtFrames.value[k]!.joints[n]) joints[n] = gtFrames.value[k]!.joints[n]
  Object.assign(joints, placed)
  const frame: GtFrame = { timeSec: t, tag: gtTag.value, joints }
  const list = [...gtFrames.value]
  if (k >= 0) list[k] = frame
  else list.push(frame)
  gtFrames.value = list.sort((a, b) => a.timeSec - b.timeSec)
  gtDraft.value = []
}
export function gtLoadFrame(): void {
  const k = gtFrameAt(currentTime.value)
  if (k < 0) return
  const f = gtFrames.value[k]!
  gtDraft.value = gtPoints.value.map((j) => f.joints[j] ?? null)
  gtTag.value = f.tag
}
export function gtDeleteFrame(timeSec?: number): void {
  const k = gtFrameAt(timeSec ?? currentTime.value)
  if (k >= 0) gtFrames.value = gtFrames.value.filter((_, i) => i !== k)
}

export function buildGtDocument(): { name: string; text: string } {
  const fileName = videoFile.value?.name ?? docVideo.value?.fileName ?? 'video'
  const size = sizeForAnalysis()
  const doc: GtDocument = {
    formatVersion: GT_FORMAT_VERSION,
    clip: { fileName, width: size.width, height: size.height, durationSec: durationSec.value },
    source: gtMeta.source,
    annotator: gtMeta.annotator || (gtMeta.source === 'coach' ? 'coach' : 'developer'),
    date: new Date().toISOString().slice(0, 10),
    ...(gtMeta.note ? { note: gtMeta.note } : {}),
    side: gtSide.value,
    seat: gtSeat.value,
    events: annotations.value.map((a) => ({ type: a.type, timeSec: a.timeSec, confidence: gtMeta.confidence })),
    ...(gtMeta.eventsConfidence ? { eventsConfidence: gtMeta.eventsConfidence } : {}),
    jointFrames: gtFrames.value,
  }
  return { name: gtExportName(fileName, gtSeat.value), text: serializeGroundTruth(doc) }
}

/** Laadt een ground-truthbestand: gewrichtsframes, zijde, metadata en de events als referentie-markeringen. */
export function importGt(text: string): void {
  const d = parseGroundTruth(text)
  const seat = parseSeat(d.seat) // oudere bestanden zonder `seat` = slag; een onbekende plaats geeft een fout vóór er iets verandert
  if (seat !== gtSeat.value && analysing.value) throw new Error(t.gt.seatBusy)
  setSeat(seat) // schakelt opslag en beeld naar de plaats van het bestand
  gtFrames.value = d.jointFrames
  gtSide.value = d.side
  gtMeta.source = d.source
  gtMeta.annotator = d.annotator
  gtMeta.note = d.note ?? ''
  gtMeta.eventsConfidence = d.eventsConfidence ?? ''
  undoStack.value = []
  annotations.value = d.events.map((e) => ({ type: e.type, timeSec: e.timeSec }))
  gtDraft.value = []
}


// ---- plaats (seat) en automatisch bewaren ----
/** Melding na het herstellen van opgeslagen markeringen. */
export const restoredNotice = ref('')
let saveKey: string | null = null

/** Plaats van de roeier die nu gemarkeerd en geanalyseerd wordt. Per video en plaats een eigen opslag. */
export const gtSeat = ref<Seat>(DEFAULT_SEAT)
/** Referentiemarkeringen van de slag, getoond (grijs) als een andere plaats wordt gemarkeerd. */
export const refMarks = ref<RefMarks>(NO_REF)

// De ground-truthbestanden van het lab (alleen events worden gebruikt) als terugval voor de slag-referentie.
const bundledGt = import.meta.glob('../../eval/groundtruth/*.json', { eager: true, import: 'default' }) as Record<
  string,
  { clip?: { fileName?: string }; seat?: string; events?: { type: 'catch' | 'finish'; timeSec: number }[] }
>

function currentVideoName(): string | null {
  return videoFile.value?.name ?? docVideo.value?.fileName ?? null
}

/** Leest de slag-markeringen (opslag of bestand) opnieuw in; leeg als de slag zelf wordt gemarkeerd. */
export function refreshReference(): void {
  const name = currentVideoName()
  if (gtSeat.value === REFERENCE_SEAT || !name || durationSec.value <= 0) {
    refMarks.value = NO_REF
    return
  }
  const saved = parseSaved(storage.get(autosaveKey(name, durationSec.value, REFERENCE_SEAT)))
  const doc = Object.values(bundledGt).find((g) => g.clip?.fileName === name && (g.seat ?? REFERENCE_SEAT) === REFERENCE_SEAT)
  refMarks.value = pickReference(
    saved ? saved.annotations : null,
    doc?.events ? doc.events : null,
  )
}

/** Alle referentietijden (catch en finish) gesorteerd. */
export const refTimes = computed(() => [...refMarks.value.catches, ...refMarks.value.finishes].sort((a, b) => a - b))

/** Naar de volgende (1) of vorige (-1) slag-markering; vanaf daar kun je per frame stappen. */
export function seekRefEvent(dir: 1 | -1): void {
  const t = adjacentTime(refTimes.value, currentTime.value, dir, frameStep.value / 2)
  if (t !== null) seek(t)
}

const currentSaved = (): SavedState => ({
  version: AUTOSAVE_VERSION,
  annotations: annotations.value,
  gtFrames: gtFrames.value,
  gtSide: gtSide.value,
  gtMeta: { source: gtMeta.source, annotator: gtMeta.annotator, note: gtMeta.note, eventsConfidence: gtMeta.eventsConfidence, confidence: gtMeta.confidence },
  gtDraft: gtDraft.value,
  gtPointSet: gtPointSet.value,
  seat: gtSeat.value,
  roi: roi.value,
  footTap: footTap.value,
  roiFollow: roiFollow.value,
})

/** Aanroepen zodra naam en duur van de video bekend zijn: herstelt eerder opgeslagen werk voor deze video (en plaats). */
export function restoreSaved(fileName: string, durationSec: number): void {
  saveKey = autosaveKey(fileName, durationSec, gtSeat.value)
  restoredNotice.value = ''
  refreshReference()
  const saved = parseSaved(storage.get(saveKey))
  if (!saved || isEmptyState(saved)) {
    // andere video zonder bewaard werk: markeringen van de vorige video niet meenemen (tenzij uit een geïmporteerd bestand)
    if (!docVideo.value) {
      annotations.value = []
      gtFrames.value = []
      gtDraft.value = []
      undoStack.value = []
    }
    return
  }
  applySaved(saved, !docVideo.value)
  const c = saved.annotations.filter((a) => a.type === 'catch').length
  const f = saved.annotations.filter((a) => a.type === 'finish').length
  restoredNotice.value = t.annotations.restored(c, f, saved.gtFrames.length)
}

function applySaved(saved: SavedState, withRoi: boolean): void {
  annotations.value = saved.annotations
  gtFrames.value = saved.gtFrames
  gtSide.value = saved.gtSide
  Object.assign(gtMeta, saved.gtMeta)
  gtPointSet.value = saved.gtPointSet && saved.gtPointSet in GT_POINT_SETS ? saved.gtPointSet : 'joints'
  gtDraft.value = saved.gtDraft
  undoStack.value = []
  if (withRoi && saved.roi !== undefined) {
    roi.value = saved.roi
    footTap.value = saved.footTap ?? null
    roiFollow.value = saved.roiFollow ?? true
  }
}

/** Analyse-uitkomst per plaats, alleen voor deze sessie: wisselen van plaats en terug hoeft het model niet opnieuw te draaien. */
interface SeatStash {
  rawFrames: RawFrame[]
  frames: Frame[]
  tracks: Track[]
  strokes: StrokeResult
  status: Status
  statusMessage: string
  timing: TimingSummary | null
}
const seatStash = new Map<Seat, SeatStash>()

/** Wisselt naar een andere plaats: bewaart de huidige, laadt die van de nieuwe (markeringen, kader, analyse). */
export function setSeat(seat: Seat): void {
  if (seat === gtSeat.value || analysing.value) return
  const old = gtSeat.value
  if (saveKey) storage.set(saveKey, serializeSaved(currentSaved()))
  seatStash.set(old, {
    rawFrames: rawFrames.value,
    frames: frames.value,
    tracks: tracks.value,
    strokes: strokes.value,
    status: status.value,
    statusMessage: statusMessage.value,
    timing: timing.value,
  })
  gtSeat.value = seat
  const name = currentVideoName()
  saveKey = name && durationSec.value > 0 ? autosaveKey(name, durationSec.value, seat) : null
  const saved = saveKey ? parseSaved(storage.get(saveKey)) : null
  restoredNotice.value = ''
  undoStack.value = []
  // eerst leegmaken: een plaats zonder opslag begint schoon (eigen markeringen, kader en analyse)
  annotations.value = []
  gtFrames.value = []
  gtDraft.value = []
  roi.value = null
  footTap.value = null
  if (saved) applySaved(saved, true)
  suspendRecompute = true
  try {
    const st = seatStash.get(seat)
    rawFrames.value = st?.rawFrames ?? []
    frames.value = st?.frames ?? []
    tracks.value = st?.tracks ?? []
    strokes.value = st?.strokes ?? EMPTY_STROKES
    status.value = st?.status ?? 'idle'
    statusMessage.value = st?.statusMessage ?? ''
    timing.value = st?.timing ?? null
  } finally {
    suspendRecompute = false
  }
  refreshReference()
}

/** Wist het bewaarde werk voor de huidige video en plaats, en de markeringen op het scherm. */
export function clearSaved(): void {
  if (saveKey) storage.remove(saveKey)
  annotations.value = []
  gtFrames.value = []
  gtDraft.value = []
  undoStack.value = []
  restoredNotice.value = ''
}

watch(
  [annotations, gtFrames, gtSide, gtDraft, gtPointSet, () => ({ ...gtMeta }), roi, footTap, roiFollow],
  () => {
    if (saveKey) storage.set(saveKey, serializeSaved(currentSaved()))
  },
  { deep: true },
)


// ---- bijdrage van benen, rug en armen (hele slagcyclus) ----
export const segMode = ref<'abs' | 'share'>('abs')
export const segAverageN = ref(DEFAULT_SEGMENT_PARAMS.averageStrokes)
/** Cycli overschrijven (bijv. in de videorenderer): coach-events uit een ground-truthbestand. */
export const segCyclesOverride = ref<Cycle[] | null>(null)

export const segCycles = computed<{ cycles: Cycle[]; source: 'coach' | 'detected' | 'none' }>(() => {
  if (segCyclesOverride.value) return { cycles: segCyclesOverride.value, source: 'coach' }
  const ann = cyclesFromEvents(
    annotations.value.filter((a) => a.type === 'catch').map((a) => a.timeSec),
    annotations.value.filter((a) => a.type === 'finish').map((a) => a.timeSec),
  )
  if (ann.length > 0) return { cycles: ann, source: 'coach' }
  const det = strokes.value.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  return det.length > 0 ? { cycles: det, source: 'detected' } : { cycles: [], source: 'none' }
})
/** Alleen de drives (catch -> finish): voor het ankerbeen en oudere verwijzingen. */
export const segDrives = computed(() => ({
  drives: segCycles.value.cycles.map((c) => ({ catchSec: c.catchSec, finishSec: c.finishSec })),
  source: segCycles.value.source,
}))

/** Bootkader (hull-romp-volgen met terugval op het heupgemiddelde); null zonder frames. */
/** Aandeel frames met een geslaagde romp-meting (0..1), of -1 zonder romp-volgen. */
export const hullFrames = computed(() => {
  const fs = frames.value
  if (fs.length === 0 || !fs.some((f) => f.boat)) return -1
  return fs.filter((f) => f.boat?.ok).length / fs.length
})

export const boatFrame = computed(() => {
  const tr = tracks.value[0]
  if (!tr || frames.value.length === 0) return null
  const size = sizeForAnalysis()
  return buildBoatFrame(frames.value, tr.personIndex, tr.side, size.width, size.height, params.boat)
})

export const segSeries = computed(() => {
  const tr = tracks.value[0]
  if (!tr || frames.value.length === 0) return null
  const size = sizeForAnalysis()
  return segmentSeries(frames.value, tr.personIndex, tr.side, tr.direction, size.width, size.height, params.signals.minVisibility, undefined, boatFrame.value)
})

export const segProfiles = computed(() => {
  const tr = tracks.value[0]
  if (!tr || frames.value.length === 0 || !segSeries.value) return []
  const size = sizeForAnalysis()
  return assessedProfiles(frames.value, tr.personIndex, tr.side, tr.direction, size.width, size.height, params.signals.minVisibility, segCycles.value.cycles, params.boat).profiles
})

/** Vaste schaal voor de absolute grafiek: 95e percentiel van de gestapelde positieve en 5e van de gestapelde negatieve snelheid. */
export const segScale = computed(() => {
  const pos: number[] = [], neg: number[] = []
  for (const p of segProfiles.value) {
    if (!p.valid) continue
    for (let i = 0; i < p.legs.length; i++) {
      pos.push(Math.max(0, p.legs[i] ?? 0) + Math.max(0, p.trunk[i] ?? 0) + Math.max(0, p.arms[i] ?? 0) + Math.max(0, p.rest[i] ?? 0))
      neg.push(Math.min(0, p.legs[i] ?? 0) + Math.min(0, p.trunk[i] ?? 0) + Math.min(0, p.arms[i] ?? 0) + Math.min(0, p.rest[i] ?? 0))
    }
  }
  const q = (a: number[], f: number) => (a.length ? [...a].sort((x, y) => x - y)[Math.floor((a.length - 1) * f)]! : 0)
  return { yMax: Math.max(0.5, q(pos, 0.95)), yMin: Math.min(-0.5, q(neg, 0.05)) }
})
export const segYMax = computed(() => segScale.value.yMax)

/** Slag die bij tijd t hoort (laatste cyclus waarvan de catch al geweest is) met de voortgang binnen de cyclus (0..1). */
export function segmentAt(t: number): { index: number; upTo: number } | null {
  const ps = segProfiles.value
  let k = -1
  for (let i = 0; i < ps.length; i++) if (ps[i]!.catchSec <= t) k = i
  if (k < 0) return null
  const p = ps[k]!
  return { index: k, upTo: Math.min(1, Math.max(0, (t - p.catchSec) / (p.nextCatchSec - p.catchSec))) }
}

export function segmentAverage(index: number) {
  return averageCycle(segProfiles.value, index - 1, segAverageN.value)
}

// ---- beperkt beenmodel voor de weergave ----
export const legSeries = computed(() => {
  const tr = tracks.value[0]
  if (!tr || frames.value.length === 0) return null
  const size = sizeForAnalysis()
  return legModel(frames.value, tr.personIndex, tr.side, size.width, size.height, params.signals.minVisibility, undefined, segDrives.value.drives.map((d) => d.catchSec), boatFrame.value)
})

/** Knie en voet (genormaliseerd) voor frame `i` uit het beperkte beenmodel, of null. */
export function legsAt(i: number): { knee: { x: number; y: number }; foot: { x: number; y: number }; uncertain: boolean } | null {
  const lm = legSeries.value
  const size = sizeForAnalysis()
  if (!lm || i < 0 || !lm.knee[i] || !lm.foot[i]) return null
  return {
    knee: { x: lm.knee[i]!.x / size.width, y: lm.knee[i]!.y / size.height },
    foot: { x: lm.foot[i]!.x / size.width, y: lm.foot[i]!.y / size.height },
    uncertain: lm.footConfidence[i]! < 0.3,
  }
}
