import { SIDE_CHAIN, SIDE_INDICES, type Pose, type Side } from '../analysis'

export interface OverlayOptions {
  width: number
  height: number
  sides: Side[]
  primarySide: Side
  minVisibility: number
  hideLow: boolean
  colors: { line: string; point: string; low: string; hand: string; secondary: string }
}

/** Tekent de stick-figure (voet, enkel, knie, heup, schouder, elleboog, pols) op een canvas in beeldpixels. */
export function drawOverlay(ctx: CanvasRenderingContext2D, pose: Pose | null, o: OverlayOptions): void {
  ctx.clearRect(0, 0, o.width, o.height)
  if (!pose) return
  const scale = Math.max(o.width, o.height) / 1000
  const lw = Math.max(2, 3 * scale)
  const r = Math.max(3, 5 * scale)
  ctx.lineCap = 'round'
  for (const side of o.sides) {
    const idx = SIDE_INDICES[side]
    const main = side === o.primarySide
    const lineColor = main ? o.colors.line : o.colors.secondary
    const vis = (k: keyof typeof idx) => pose[idx[k]]![3] >= o.minVisibility
    const xy = (k: keyof typeof idx): [number, number] => [pose[idx[k]]![0] * o.width, pose[idx[k]]![1] * o.height]
    ctx.lineWidth = lw
    for (const [a, b] of SIDE_CHAIN) {
      const ok = vis(a) && vis(b)
      if (!ok && o.hideLow) continue
      ctx.strokeStyle = ok ? lineColor : o.colors.low
      ctx.globalAlpha = ok ? 1 : 0.5
      ctx.beginPath()
      ctx.moveTo(...xy(a))
      ctx.lineTo(...xy(b))
      ctx.stroke()
    }
    ctx.globalAlpha = 1
    for (const k of Object.keys(idx) as (keyof typeof idx)[]) {
      const ok = vis(k)
      if (!ok && o.hideLow) continue
      const [x, y] = xy(k)
      ctx.fillStyle = !ok ? o.colors.low : k === 'wrist' ? o.colors.hand : o.colors.point
      ctx.globalAlpha = ok ? 1 : 0.6
      ctx.beginPath()
      ctx.arc(x, y, k === 'wrist' ? r * 1.4 : r, 0, Math.PI * 2)
      ctx.fill()
    }
    ctx.globalAlpha = 1
  }
}
