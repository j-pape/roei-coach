// Romp-volgen in de browser: knipt per frame een uitsnede uit de video, zet die om naar grijswaarden en geeft haar aan de
// pure HullTracker (src/analysis/hull.ts). De hint (heup, romplengte, lichaamsomlijning) komt uit de pose van hetzelfde frame.
// Optioneel een tweede tracker voor een getikt bootpunt (voetenbord of boeg, `tap` in volledig-frame-pixels).
import { DEFAULT_HULL, DEFAULT_TAP_TRACK, HullTracker, hintFromPose, type BoatSample, type GrayImage, type Pose } from '../analysis'

export { hintFromPose }

export interface HullStepResult {
  boat: BoatSample | null
  tap: BoatSample | null
}

export class HullStep {
  private readonly tracker = new HullTracker(DEFAULT_HULL)
  private readonly tapTracker: HullTracker | null
  private readonly canvas = document.createElement('canvas')
  private readonly ctx = this.canvas.getContext('2d', { willReadFrequently: true })!

  /** `tap`: getikt bootpunt in volledig-frame-pixels op het eerste frame, of null. */
  constructor(tap: { x: number; y: number } | null = null) {
    this.tapTracker = tap ? new HullTracker(DEFAULT_TAP_TRACK, tap) : null
  }

  private gray(video: HTMLVideoElement, r: { x0: number; y0: number; x1: number; y1: number }): GrayImage {
    const cw = r.x1 - r.x0, ch = r.y1 - r.y0
    this.canvas.width = cw
    this.canvas.height = ch
    this.ctx.drawImage(video, r.x0, r.y0, cw, ch, 0, 0, cw, ch)
    const rgba = this.ctx.getImageData(0, 0, cw, ch).data
    const gray = new Uint8Array(cw * ch)
    for (let i = 0, j = 0; i < gray.length; i++, j += 4) gray[i] = (rgba[j]! * 77 + rgba[j + 1]! * 150 + rgba[j + 2]! * 29) >> 8
    return { data: gray, width: cw, height: ch, ox: r.x0, oy: r.y0 }
  }

  private run(tracker: HullTracker, video: HTMLVideoElement, pose: Pose | undefined, timeSec: number): BoatSample | null {
    const w = video.videoWidth, h = video.videoHeight
    const hint = hintFromPose(pose, w, h, timeSec)
    const r = tracker.cropRegion(hint, w, h)
    if (!r || r.x1 - r.x0 < 16 || r.y1 - r.y0 < 16) return null
    const s = tracker.update(this.gray(video, r), hint)
    return { tx: s.tx, ty: s.ty, ok: s.ok, inliers: s.inliers }
  }

  /** Verwerkt het nu getoonde videoframe; `boat` is null als er (nog) geen heup bekend is. */
  step(video: HTMLVideoElement, pose: Pose | undefined, timeSec: number): HullStepResult {
    return {
      boat: this.run(this.tracker, video, pose, timeSec),
      tap: this.tapTracker ? this.run(this.tapTracker, video, pose, timeSec) : null,
    }
  }
}
