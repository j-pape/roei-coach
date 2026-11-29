import type { PoseLandmarker } from '@mediapipe/tasks-vision'
import {
  DEFAULT_ROI_PARAMS,
  RoiTracker,
  cropSizePx,
  mapPoseFromRoi,
  type Landmark,
  type Pose,
  type RawFrame,
  type Roi,
  type RoiTrackerParams,
} from '../analysis'
import type { RunningMode } from './landmarker'
import { HullStep } from './hullStep'

export interface RoiOptions {
  /** Startkader (volledig-frame, genormaliseerd) voor het eerste geanalyseerde frame. */
  initial: Roi
  /** Lange zijde van de uitsnede na opschalen, in pixels. */
  longSidePx: number
  /** Volg de roeier automatisch (anders blijft het kader vast). */
  follow: boolean
  tracker?: Partial<RoiTrackerParams>
}

export interface ExtractOptions {
  videoUrl: string
  fps: number
  signal: AbortSignal
  onProgress: (done: number, total: number) => void
  /** Alleen dit tijdsbereik analyseren (seconden); weggelaten = hele video. */
  range?: { startSec: number; endSec: number } | null
  roi?: RoiOptions | null
  runningMode?: RunningMode
  /** Romp-volgen (bootkader) meenemen; standaard aan. */
  hull?: boolean
  /** Getikt bootpunt (voetenbord of boeg) in volledig-frame-pixels op het eerste frame; er wordt dan ook dat punt gevolgd. */
  footTap?: { x: number; y: number } | null
}

/** Samenvatting van het verschil tussen gevraagd (raster) en werkelijk getoond videoframe. */
export interface TimingSummary {
  frames: number
  /** Frames waarvoor de browser een mediatijd opleverde. */
  withMediaTime: number
  /** Opeenvolgende rasterframes die op hetzelfde videoframe uitkwamen. */
  duplicates: number
  maxAbsDriftSec: number
  meanAbsDriftSec: number
}

export interface ExtractResult {
  frames: RawFrame[]
  timing: TimingSummary
  videoWidth: number
  videoHeight: number
  videoDuration: number
}

export class AnalysisAborted extends Error {
  constructor() {
    super('aborted')
  }
}

/**
 * Seek-doel iets na de nominale tijd. Een bronframe met pts exact op het raster (bijv. k/30) wordt bij een
 * afrondingsfout van het seekdoel anders soms als vorig frame getoond (dubbele frames). Heeft geen effect
 * op de opgeslagen tijd: die is de werkelijke mediatijd.
 */
export const SEEK_EPSILON_SEC = 0.003
const SEEK_TIMEOUT_MS = 10_000
const FRAME_CALLBACK_TIMEOUT_MS = 250

function once(target: EventTarget, event: string, timeoutMs: number): Promise<void> {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      target.removeEventListener(event, onEvent)
      reject(new Error(`Timeout bij ${event}`))
    }, timeoutMs)
    const onEvent = () => {
      clearTimeout(timer)
      resolve()
    }
    target.addEventListener(event, onEvent, { once: true })
  })
}

/**
 * Zet de video op tijdstip t en wacht tot dat frame beschikbaar is. Geeft de werkelijke mediatijd
 * van het getoonde frame terug (via requestVideoFrameCallback), of null als de browser die niet geeft.
 */
async function seekTo(video: HTMLVideoElement, t: number): Promise<number | null> {
  const needSeek = Math.abs(video.currentTime - t) > 1e-6
  let frame: Promise<number | null> | null = null
  if (needSeek && 'requestVideoFrameCallback' in video) {
    // Vooraf registreren: het frame kan getoond worden zodra 'seeked' vuurt.
    frame = new Promise((resolve) => {
      const timer = setTimeout(() => resolve(null), SEEK_TIMEOUT_MS)
      video.requestVideoFrameCallback((_now, meta) => {
        clearTimeout(timer)
        resolve(meta.mediaTime)
      })
    })
  }
  if (needSeek) {
    const seeked = once(video, 'seeked', SEEK_TIMEOUT_MS)
    video.currentTime = t
    await seeked
  }
  if (video.readyState < 2) await once(video, 'loadeddata', SEEK_TIMEOUT_MS)
  if (!frame) return null
  return Promise.race([frame, new Promise<null>((r) => setTimeout(() => r(null), FRAME_CALLBACK_TIMEOUT_MS))])
}

export async function openVideo(url: string): Promise<HTMLVideoElement> {
  const video = document.createElement('video')
  video.muted = true
  video.playsInline = true
  video.preload = 'auto'
  video.src = url
  await once(video, 'loadeddata', SEEK_TIMEOUT_MS)
  return video
}

export const frameCountFor = (durationSec: number, fps: number): number =>
  Math.max(0, Math.floor(durationSec * fps + 1e-6))

/** Eerste en laatste (exclusief) rasterindex voor een tijdsbereik. */
export function frameRange(
  durationSec: number,
  fps: number,
  range?: { startSec: number; endSec: number } | null,
): { first: number; end: number } {
  const total = frameCountFor(durationSec, fps)
  if (!range) return { first: 0, end: total }
  const first = Math.max(0, Math.ceil(range.startSec * fps - 1e-6))
  const end = Math.min(total, Math.floor(range.endSec * fps + 1e-6))
  return { first, end: Math.max(first, end) }
}

/**
 * Loopt de video frame voor frame door op vaste analyse-framerate (seeken, niet afspelen) en geeft de
 * ruwe landmarks per frame terug. Rasterframe i hoort bij nominale tijd i / fps; `timeSec` van het
 * resultaat is de werkelijke mediatijd van het getoonde frame (bij variabele framerate kan die afwijken).
 * Met `roi` wordt per frame een uitsnede opgeschaald en aan het model gegeven; de landmarks worden terug
 * afgebeeld op het volledige frame, zodat alles daarna ongewijzigd blijft.
 */
export async function extractRawFrames(landmarker: PoseLandmarker, opts: ExtractOptions): Promise<ExtractResult> {
  const video = await openVideo(opts.videoUrl)
  try {
    const { first, end } = frameRange(video.duration, opts.fps, opts.range)
    const total = end - first
    const frames: RawFrame[] = []
    const vw = video.videoWidth
    const vh = video.videoHeight
    const mode = opts.runningMode ?? 'VIDEO'
    const tracker = opts.roi
      ? new RoiTracker(opts.roi.initial, { ...DEFAULT_ROI_PARAMS, ...opts.roi.tracker }, { width: vw, height: vh, fps: opts.fps })
      : null
    const canvas = opts.roi ? document.createElement('canvas') : null
    const ctx = canvas?.getContext('2d', { willReadFrequently: false }) ?? null
    const hull = opts.hull === false ? null : new HullStep(opts.footTap ?? null)
    let driftSum = 0
    let driftMax = 0
    let withMedia = 0
    let duplicates = 0
    let prevMedia: number | null = null

    for (let k = 0; k < total; k++) {
      if (opts.signal.aborted) throw new AnalysisAborted()
      const i = first + k
      const t = i / opts.fps
      const media = await seekTo(video, t + SEEK_EPSILON_SEC)
      if (media !== null) {
        withMedia++
        const d = Math.abs(media - t)
        driftSum += d
        driftMax = Math.max(driftMax, d)
        if (prevMedia !== null && Math.abs(media - prevMedia) < 1e-6) duplicates++
        prevMedia = media
      }
      // Tijdstempels in ms, strikt oplopend (vereist door MediaPipe in VIDEO-modus), op het nominale raster.
      const ts = Math.round(t * 1000)
      let roi: Roi | undefined
      let persons: Pose[]
      if (tracker && canvas && ctx && opts.roi) {
        roi = tracker.roi
        const { width, height } = cropSizePx(roi, vw, vh, opts.roi.longSidePx)
        if (canvas.width !== width) canvas.width = width
        if (canvas.height !== height) canvas.height = height
        ctx.imageSmoothingEnabled = true
        ctx.imageSmoothingQuality = 'high'
        ctx.drawImage(video, roi.x * vw, roi.y * vh, roi.w * vw, roi.h * vh, 0, 0, width, height)
        const result = mode === 'IMAGE' ? landmarker.detect(canvas) : landmarker.detectForVideo(canvas, ts)
        persons = result.landmarks.map((p) =>
          mapPoseFromRoi(p.map((lm) => [lm.x, lm.y, lm.z, lm.visibility ?? 0] as Landmark), roi!),
        )
        if (opts.roi.follow) tracker.update(persons[0] ?? null)
      } else {
        const result = mode === 'IMAGE' ? landmarker.detect(video) : landmarker.detectForVideo(video, ts)
        persons = result.landmarks.map((p) => p.map((lm) => [lm.x, lm.y, lm.z, lm.visibility ?? 0] as Landmark))
      }
      const step = hull?.step(video, persons[0], media ?? t) ?? null
      frames.push({
        index: i, timeSec: media ?? t, persons, ...(roi ? { rois: [{ personIndex: 0, ...roi }] } : {}),
        ...(step?.boat ? { boat: step.boat } : {}), ...(step?.tap ? { tap: step.tap } : {}),
      })
      opts.onProgress(k + 1, total)
    }
    return {
      frames,
      timing: {
        frames: frames.length,
        withMediaTime: withMedia,
        duplicates,
        maxAbsDriftSec: driftMax,
        meanAbsDriftSec: withMedia > 0 ? driftSum / withMedia : 0,
      },
      videoWidth: vw,
      videoHeight: vh,
      videoDuration: video.duration,
    }
  } finally {
    video.removeAttribute('src')
    video.load()
  }
}
