import { SIDE_CHAIN, SIDE_INDICES, type Pose, type Roi, type Side } from '../analysis'

export type LineThickness = 'fine' | 'normal' | 'thick'
const THICKNESS_FACTOR: Record<LineThickness, number> = { fine: 1, normal: 1.7, thick: 2.6 }

/** Dikte in schermpixels, evenredig met de getoonde romplengte (schouder-heup), met grenzen. */
export function strokeSizes(torsoScreenPx: number, thickness: LineThickness = 'fine'): { line: number; dot: number } {
  const k = THICKNESS_FACTOR[thickness]
  const clamp = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v))
  return { line: clamp(0.02 * torsoScreenPx, 1, 2.2) * k, dot: clamp(0.035 * torsoScreenPx, 1.8, 3.4) * k }
}

export interface OverlayOptions {
  width: number
  height: number
  sides: Side[]
  primarySide: Side
  minVisibility: number
  hideLow: boolean
  /** Kader dat naar het model ging (volledig-frame, genormaliseerd); wordt gestippeld getekend. */
  roi?: Roi | null
  /** Schermpixels per canvaspixel waarop dit canvas wordt getoond (voor lijndikte in schermpixels). */
  /** Beperkt beenmodel (genormaliseerd, volledig frame): knie en één vast voetpunt voor de hoofdzijde; vervangt enkel/hiel/voorvoet/knie. */
  legs?: { knee: { x: number; y: number }; foot: { x: number; y: number }; uncertain?: boolean } | null
  displayScale?: number
  /** Gebruikersweergave (website): alleen pols, schouder, heup en voet; lijnen schouder-pols, schouder-heup en heup-voet. Geen knie of elleboog. Standaard uit (lab). */
  simple?: boolean
  thickness?: LineThickness
  colors: { line: string; point: string; low: string; hand: string; secondary: string }
}

/** Tekent de stick-figure (voet, enkel, knie, heup, schouder, elleboog, pols) op een canvas in beeldpixels. */
export function drawOverlay(ctx: CanvasRenderingContext2D, pose: Pose | null, o: OverlayOptions): void {
  ctx.clearRect(0, 0, o.width, o.height)
  const ds = o.displayScale ?? 1
  const scale = Math.max(o.width, o.height) / 1000
  if (o.roi) {
    ctx.save()
    ctx.strokeStyle = o.colors.hand
    ctx.lineWidth = 1.5 / ds
    ctx.setLineDash([8 / ds, 6 / ds])
    ctx.strokeRect(o.roi.x * o.width, o.roi.y * o.height, o.roi.w * o.width, o.roi.h * o.height)
    ctx.restore()
  }
  if (!pose) return
  void scale
  // romplengte op het scherm: eerste zichtbare zijde met schouder en heup
  let torso = 0
  for (const side of o.sides) {
    const ix = SIDE_INDICES[side]
    const sh = pose[ix.shoulder]!, hp = pose[ix.hip]!
    if (sh[3] >= o.minVisibility && hp[3] >= o.minVisibility) {
      torso = Math.hypot((sh[0] - hp[0]) * o.width, (sh[1] - hp[1]) * o.height) * ds
      break
    }
  }
  if (torso === 0) torso = 0.12 * o.height * ds
  const sizes = strokeSizes(torso, o.thickness)
  const lw = sizes.line / ds
  const r = sizes.dot / ds
  ctx.lineCap = 'round'
  for (const side of o.sides) {
    const idx = SIDE_INDICES[side]
    const main = side === o.primarySide
    const lineColor = main ? o.colors.line : o.colors.secondary
    const vis = (k: keyof typeof idx) => pose[idx[k]]![3] >= o.minVisibility
    const xy = (k: keyof typeof idx): [number, number] => [pose[idx[k]]![0] * o.width, pose[idx[k]]![1] * o.height]
    ctx.lineWidth = lw
    const legOv = main ? (o.legs ?? null) : null
    if (o.simple) {
      // knie en elleboog blijven in de analyse, maar worden niet getoond
      const foot: [number, number] | null = legOv ? [legOv.foot.x * o.width, legOv.foot.y * o.height] : vis('ankle') || !o.hideLow ? xy('ankle') : null
      const footOk = legOv ? !legOv.uncertain : vis('ankle')
      const hip = xy('hip')
      const segs: [[number, number], [number, number], boolean][] = [
        [xy('shoulder'), xy('wrist'), vis('shoulder') && vis('wrist')],
        [xy('shoulder'), hip, vis('shoulder') && vis('hip')],
      ]
      if (foot) segs.push([hip, foot, vis('hip') && (legOv ? true : vis('ankle'))])
      for (const [a, b, ok] of segs) {
        if (!ok && o.hideLow) continue
        ctx.strokeStyle = ok ? lineColor : o.colors.low
        ctx.globalAlpha = ok ? 1 : 0.5
        ctx.beginPath(); ctx.moveTo(...a); ctx.lineTo(...b); ctx.stroke()
      }
      const pts: [[number, number], boolean, boolean][] = [
        [xy('wrist'), vis('wrist'), true], [xy('shoulder'), vis('shoulder'), false], [hip, vis('hip'), false],
      ]
      if (foot) pts.push([foot, footOk, false])
      for (const [[x, y], ok, isHand] of pts) {
        if (!ok && o.hideLow) continue
        ctx.fillStyle = !ok ? o.colors.low : isHand ? o.colors.hand : o.colors.point
        ctx.globalAlpha = ok ? 1 : 0.6
        ctx.beginPath(); ctx.arc(x, y, isHand ? r * 1.3 : r, 0, Math.PI * 2); ctx.fill()
        ctx.globalAlpha = ok ? 0.85 : 0.5
        ctx.lineWidth = Math.max(0.6, 0.7 / ds)
        ctx.strokeStyle = 'rgba(0,0,0,0.85)'
        ctx.stroke()
        ctx.lineWidth = lw
      }
      ctx.globalAlpha = 1
      continue
    }
    const LEG_KEYS = new Set(['footIndex', 'heel', 'ankle', 'knee'])
    for (const [a, b] of SIDE_CHAIN) {
      if (legOv && (LEG_KEYS.has(a) || LEG_KEYS.has(b))) continue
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
    if (legOv && vis('hip')) {
      const hp = xy('hip')
      const kn: [number, number] = [legOv.knee.x * o.width, legOv.knee.y * o.height]
      const ft: [number, number] = [legOv.foot.x * o.width, legOv.foot.y * o.height]
      ctx.strokeStyle = lineColor
      ctx.lineWidth = lw
      ctx.beginPath(); ctx.moveTo(...hp); ctx.lineTo(...kn); ctx.lineTo(...ft); ctx.stroke()
      for (const q of [kn, ft]) {
        // voetpunt onzeker (geen enkel bootkader gaf een mogelijk been): in de 'laag'-kleur, zoals onzekere gemeten punten
        ctx.fillStyle = legOv.uncertain && q === ft ? o.colors.low : o.colors.point
        ctx.beginPath(); ctx.arc(q[0], q[1], r, 0, Math.PI * 2); ctx.fill()
        ctx.lineWidth = Math.max(0.6, 0.7 / ds)
        ctx.strokeStyle = 'rgba(0,0,0,0.85)'
        ctx.stroke()
      }
    }
    for (const k of Object.keys(idx) as (keyof typeof idx)[]) {
      if (legOv && LEG_KEYS.has(k)) continue
      const ok = vis(k)
      if (!ok && o.hideLow) continue
      const [x, y] = xy(k)
      ctx.fillStyle = !ok ? o.colors.low : k === 'wrist' ? o.colors.hand : o.colors.point
      ctx.globalAlpha = ok ? 1 : 0.6
      ctx.beginPath()
      ctx.arc(x, y, k === 'wrist' ? r * 1.3 : r, 0, Math.PI * 2)
      ctx.fill()
      ctx.globalAlpha = ok ? 0.85 : 0.5
      ctx.lineWidth = Math.max(0.6, 0.7 / ds)
      ctx.strokeStyle = 'rgba(0,0,0,0.85)'
      ctx.stroke()
    }
    ctx.globalAlpha = 1
  }
}
