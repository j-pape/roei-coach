import type { PoseLandmarker } from '@mediapipe/tasks-vision'
import type { Landmark, Pose, RawFrame } from '../analysis'

export interface ExtractOptions {
  videoUrl: string
  fps: number
  signal: AbortSignal
  onProgress: (done: number, total: number) => void
}

export class AnalysisAborted extends Error {
  constructor() {
    super('aborted')
  }
}

const SEEK_TIMEOUT_MS = 10_000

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

/** Zet de video op tijdstip t en wacht tot dat frame beschikbaar is. */
async function seekTo(video: HTMLVideoElement, t: number): Promise<void> {
  if (Math.abs(video.currentTime - t) > 1e-6) {
    const seeked = once(video, 'seeked', SEEK_TIMEOUT_MS)
    video.currentTime = t
    await seeked
  }
  if (video.readyState < 2) await once(video, 'loadeddata', SEEK_TIMEOUT_MS)
  // Na 'seeked' is het frame gedecodeerd; wacht (kort) op de compositor als de browser dat ondersteunt.
  if ('requestVideoFrameCallback' in video) {
    await Promise.race([
      new Promise<void>((r) => video.requestVideoFrameCallback(() => r())),
      new Promise<void>((r) => setTimeout(r, 40)),
    ])
  }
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

/**
 * Loopt de hele video frame voor frame door op vaste analyse-framerate (seeken, niet afspelen)
 * en geeft de ruwe landmarks per frame terug. Frame i hoort bij t = i / fps.
 * Deterministisch: dezelfde video en instellingen geven dezelfde tijdstippen.
 */
export async function extractRawFrames(
  landmarker: PoseLandmarker,
  opts: ExtractOptions,
): Promise<RawFrame[]> {
  const video = await openVideo(opts.videoUrl)
  try {
    const total = frameCountFor(video.duration, opts.fps)
    const frames: RawFrame[] = []
    for (let i = 0; i < total; i++) {
      if (opts.signal.aborted) throw new AnalysisAborted()
      const t = i / opts.fps
      await seekTo(video, t)
      // Tijdstempels in ms, strikt oplopend (vereist door MediaPipe in VIDEO-modus).
      const result = landmarker.detectForVideo(video, Math.round(t * 1000))
      const persons: Pose[] = result.landmarks.map((person) =>
        person.map((lm) => [lm.x, lm.y, lm.z, lm.visibility ?? 0] as Landmark),
      )
      frames.push({ index: i, timeSec: t, persons })
      opts.onProgress(i + 1, total)
    }
    return frames
  } finally {
    video.removeAttribute('src')
    video.load()
  }
}
