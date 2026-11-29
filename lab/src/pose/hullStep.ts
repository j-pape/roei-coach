// Romp-volgen in de browser: knipt per frame een uitsnede uit de video, zet die om naar grijswaarden en geeft haar aan de
// pure HullTracker (src/analysis/hull.ts). De hint (heup, romplengte, lichaamsomlijning) komt uit de pose van hetzelfde frame.
import { HullTracker, LM, type BoatSample, type GrayImage, type HullHint, type Pose } from '../analysis'

const VIS = 0.3

/** Hint uit de pose (volledig-frame-pixels); gebruikt het gemiddelde van de zichtbare heupen/schouders. */
export function hintFromPose(pose: Pose | undefined, w: number, h: number, timeSec: number): HullHint {
  if (!pose) return { timeSec, hip: null, torsoPx: null, body: null }
  const mean = (ids: number[]): { x: number; y: number } | null => {
    const v = ids.map((i) => pose[i]).filter((l) => l && l[3] >= VIS)
    return v.length ? { x: (v.reduce((a, l) => a + l![0], 0) / v.length) * w, y: (v.reduce((a, l) => a + l![1], 0) / v.length) * h } : null
  }
  const hip = mean([LM.leftHip, LM.rightHip])
  const sh = mean([LM.leftShoulder, LM.rightShoulder])
  const vis = pose.filter((l) => l[3] >= VIS)
  const body = vis.length
    ? { x0: Math.min(...vis.map((l) => l[0])) * w, y0: Math.min(...vis.map((l) => l[1])) * h, x1: Math.max(...vis.map((l) => l[0])) * w, y1: Math.max(...vis.map((l) => l[1])) * h }
    : null
  return { timeSec, hip, torsoPx: hip && sh ? Math.hypot(hip.x - sh.x, hip.y - sh.y) : null, body }
}

export class HullStep {
  private readonly tracker = new HullTracker()
  private readonly canvas = document.createElement('canvas')
  private readonly ctx = this.canvas.getContext('2d', { willReadFrequently: true })!

  /** Verwerkt het nu getoonde videoframe; null als er (nog) geen heup bekend is. */
  step(video: HTMLVideoElement, pose: Pose | undefined, timeSec: number): BoatSample | null {
    const w = video.videoWidth, h = video.videoHeight
    const hint = hintFromPose(pose, w, h, timeSec)
    const r = this.tracker.cropRegion(hint, w, h)
    if (!r || r.x1 - r.x0 < 16 || r.y1 - r.y0 < 16) return null
    const cw = r.x1 - r.x0, ch = r.y1 - r.y0
    this.canvas.width = cw
    this.canvas.height = ch
    this.ctx.drawImage(video, r.x0, r.y0, cw, ch, 0, 0, cw, ch)
    const rgba = this.ctx.getImageData(0, 0, cw, ch).data
    const gray = new Uint8Array(cw * ch)
    for (let i = 0, j = 0; i < gray.length; i++, j += 4) gray[i] = (rgba[j]! * 77 + rgba[j + 1]! * 150 + rgba[j + 2]! * 29) >> 8
    const img: GrayImage = { data: gray, width: cw, height: ch, ox: r.x0, oy: r.y0 }
    const s = this.tracker.update(img, hint)
    return { tx: s.tx, ty: s.ty, ok: s.ok, inliers: s.inliers }
  }
}
