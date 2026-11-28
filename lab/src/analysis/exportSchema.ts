import { LANDMARK_COUNT } from './landmarks'
import type {
  Annotation,
  AnalysisParams,
  Frame,
  Landmark,
  Pose,
  Signals,
  StrokeResult,
  Track,
} from './types'

export const SCHEMA_VERSION = 1

export type CameraView = 'side' | 'top'
export const DEFAULT_CAMERA_VIEW: CameraView = 'side'

export interface LabDocument {
  schemaVersion: number
  app: { name: string; version: string }
  video: {
    fileName: string
    durationSec: number
    width: number
    height: number
    /** Camerastandpunt. Alleen 'side' wordt voorlopig geanalyseerd; 'top' is voor later (drone). */
    cameraView: CameraView
  }
  analysis: {
    fps: number
    frameCount: number
    model: {
      name: string
      delegate: string
      numPoses: number
      runtime: string
      runtimeVersion: string
    }
    params: AnalysisParams
  }
  frames: Frame[]
  tracks: Track[]
  strokes: StrokeResult
  annotations: Annotation[]
}

export type ImportErrorCode = 'invalidJson' | 'notObject' | 'schemaVersion' | 'structure'

export class ImportError extends Error {
  constructor(
    public code: ImportErrorCode,
    detail = '',
  ) {
    super(detail ? `${code}: ${detail}` : code)
  }
}

const r = (x: number, dp: number): number => {
  const f = 10 ** dp
  return Math.round(x * f) / f
}
const rn = (x: number | null, dp: number): number | null => (x === null ? null : r(x, dp))

const roundPose = (p: Pose): Pose =>
  p.map((l) => [r(l[0], 6), r(l[1], 6), r(l[2], 6), r(l[3], 4)] as Landmark)

const roundSignals = (s: Signals): Signals => ({
  kneeAngleDeg: s.kneeAngleDeg.map((v) => rn(v, 3)),
  hipAngleDeg: s.hipAngleDeg.map((v) => rn(v, 3)),
  trunkInclinationDeg: s.trunkInclinationDeg.map((v) => rn(v, 3)),
  elbowAngleDeg: s.elbowAngleDeg.map((v) => rn(v, 3)),
  handPosition: s.handPosition.map((v) => rn(v, 5)),
})

/** Bouwt het exportdocument; getallen worden afgerond zodat het bestand compact en reproduceerbaar is. */
export function buildDocument(d: LabDocument): LabDocument {
  return {
    ...d,
    schemaVersion: SCHEMA_VERSION,
    video: { ...d.video, cameraView: d.video.cameraView ?? DEFAULT_CAMERA_VIEW },
    frames: d.frames.map((f) => ({
      index: f.index,
      timeSec: r(f.timeSec, 6),
      persons: f.persons.map((p) => ({ raw: roundPose(p.raw), smoothed: roundPose(p.smoothed) })),
    })),
    tracks: d.tracks.map((t) => ({
      ...t,
      sideScores: { left: r(t.sideScores.left, 4), right: r(t.sideScores.right, 4) },
      directionConfidence: r(t.directionConfidence, 4),
      signals: roundSignals(t.signals),
    })),
    strokes: {
      catches: d.strokes.catches.map((e) => ({ timeSec: r(e.timeSec, 6), value: r(e.value, 5) })),
      finishes: d.strokes.finishes.map((e) => ({ timeSec: r(e.timeSec, 6), value: r(e.value, 5) })),
      strokes: d.strokes.strokes.map((s) => ({
        index: s.index,
        catchTimeSec: r(s.catchTimeSec, 6),
        finishTimeSec: r(s.finishTimeSec, 6),
        nextCatchTimeSec: r(s.nextCatchTimeSec, 6),
        durationSec: r(s.durationSec, 6),
        driveDurationSec: r(s.driveDurationSec, 6),
        recoveryDurationSec: r(s.recoveryDurationSec, 6),
        spm: r(s.spm, 4),
        rollingSpm: r(s.rollingSpm, 4),
      })),
    },
    annotations: d.annotations.map((a) => ({ type: a.type, timeSec: r(a.timeSec, 6) })),
  }
}

export const serializeDocument = (d: LabDocument): string => JSON.stringify(buildDocument(d))

const isNum = (x: unknown): x is number => typeof x === 'number' && Number.isFinite(x)
const isNumOrNull = (x: unknown): boolean => x === null || isNum(x)

function checkPose(p: unknown, where: string): void {
  if (!Array.isArray(p) || p.length !== LANDMARK_COUNT) {
    throw new ImportError('structure', `${where}: verwacht ${LANDMARK_COUNT} landmarks`)
  }
  for (const l of p) {
    if (!Array.isArray(l) || l.length !== 4 || !l.every(isNum)) {
      throw new ImportError('structure', `${where}: landmark moet [x,y,z,visibility] zijn`)
    }
  }
}

/** Parseert en valideert een exportbestand. Gooit `ImportError` bij problemen. */
export function parseDocument(text: string): LabDocument {
  let data: unknown
  try {
    data = JSON.parse(text)
  } catch {
    throw new ImportError('invalidJson')
  }
  if (typeof data !== 'object' || data === null || Array.isArray(data)) {
    throw new ImportError('notObject')
  }
  const d = data as Record<string, unknown>
  if (d.schemaVersion !== SCHEMA_VERSION) {
    throw new ImportError('schemaVersion', String(d.schemaVersion))
  }
  const need = (cond: boolean, msg: string) => {
    if (!cond) throw new ImportError('structure', msg)
  }
  const video = d.video as LabDocument['video'] | undefined
  const analysis = d.analysis as LabDocument['analysis'] | undefined
  need(!!video && isNum(video.durationSec) && isNum(video.width) && isNum(video.height), 'video')
  need(!!analysis && isNum(analysis.fps) && !!analysis.params && !!analysis.model, 'analysis')
  if (video && video.cameraView === undefined) video.cameraView = DEFAULT_CAMERA_VIEW
  need(!!video && (video.cameraView === 'side' || video.cameraView === 'top'), 'video.cameraView')
  need(Array.isArray(d.frames), 'frames')
  need(Array.isArray(d.tracks), 'tracks')
  need(Array.isArray(d.annotations), 'annotations')
  const strokes = d.strokes as StrokeResult | undefined
  need(
    !!strokes &&
      Array.isArray(strokes.catches) &&
      Array.isArray(strokes.finishes) &&
      Array.isArray(strokes.strokes),
    'strokes',
  )
  const frames = d.frames as Frame[]
  frames.forEach((f, i) => {
    need(isNum(f.timeSec) && Array.isArray(f.persons), `frames[${i}]`)
    f.persons.forEach((p, k) => {
      checkPose(p.raw, `frames[${i}].persons[${k}].raw`)
      checkPose(p.smoothed, `frames[${i}].persons[${k}].smoothed`)
    })
  })
  for (const [k, t] of (d.tracks as Track[]).entries()) {
    for (const key of [
      'kneeAngleDeg',
      'hipAngleDeg',
      'trunkInclinationDeg',
      'elbowAngleDeg',
      'handPosition',
    ] as const) {
      const arr = t.signals?.[key]
      need(
        Array.isArray(arr) && arr.length === frames.length && arr.every(isNumOrNull),
        `tracks[${k}].signals.${key}`,
      )
    }
    need(t.side === 'left' || t.side === 'right', `tracks[${k}].side`)
    need(t.direction === 1 || t.direction === -1, `tracks[${k}].direction`)
  }
  for (const a of d.annotations as Annotation[]) {
    need((a.type === 'catch' || a.type === 'finish') && isNum(a.timeSec), 'annotations')
  }
  return d as unknown as LabDocument
}
