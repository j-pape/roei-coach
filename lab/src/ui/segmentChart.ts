import type { CycleProfile, SegmentName } from '../analysis'

export interface SegmentChartColors {
  legs: string
  trunk: string
  arms: string
  text: string
  grid: string
  bg: string
  cursor: string
  /** Achtergrondtint van de drive en van de recover (subtiel verschillend). */
  driveTint: string
  recoveryTint: string
  line: string
  /** Neutraal grijs voor "niet toegewezen" (de beensnelheid na het strekmoment). */
  rest?: string
}

export interface SegmentChartLabels {
  title: string
  legs: string
  trunk: string
  arms: string
  xLabel: string
  yAbs: string
  yShare: string
  catch: string
  finish: string
  drive: string
  recovery: string
  peaksDrive: (legs: string, trunk: string, arms: string) => string
  peaksRecovery: (arms: string, trunk: string, legs: string) => string
  none: string
  /** Slag met onbetrouwbaar romp-volgen: grijs getekend met deze tekst. */
  unsure: string
  /** Terugval op het heupgemiddelde (geen romp-volgen beschikbaar). */
  fallback: string
  /** Optioneel (nieuw): label en uitleg van de grijze band, marker en onzeker-tekst voor het strekmoment van de benen. */
  rest?: string
  restHint?: string
  legsExtended?: string
  legsExtUnsure?: string
}

export interface SegmentChartInput {
  profile: CycleProfile | null
  average: { legs: (number | null)[]; trunk: (number | null)[]; arms: (number | null)[]; rest?: (number | null)[]; finishFrac: number } | null
  /** Tot welk deel van de cyclus (0..1) getekend wordt: de lopende cyclus wordt gaandeweg opgebouwd. */
  upTo: number
  mode: 'abs' | 'share'
  /** Vaste schaal voor de absolute weergave (romplengtes per seconde): positief maximum en negatief minimum (<= 0). */
  yMax: number
  yMin: number
}

const ORDER: SegmentName[] = ['legs', 'trunk', 'arms']
const GREYS = ['#8b929c', '#5f6670', '#c3c8d0']
type Curves = { legs: (number | null)[]; trunk: (number | null)[]; arms: (number | null)[]; rest?: (number | null)[] }

/**
 * Gestapelde waarden op punt i. Gesigneerd (positief = drive-richting): positieve bijdragen stapelen omhoog, negatieve omlaag.
 * Aandeel (%): per fase genormaliseerd op 100%: in de drive de positieve delen omhoog, in de recover de negatieve delen omlaag.
 */
function stacks(c: Curves, i: number, mode: 'abs' | 'share', isDrive: boolean): { pos: number[]; neg: number[] } {
  const v = ORDER.map((k) => Math.max(0, c[k][i] ?? 0))
  const n = ORDER.map((k) => Math.min(0, c[k][i] ?? 0))
  // "niet toegewezen" staat als vierde, grijze laag bovenop (absolute weergave); het telt niet mee in de aandelen
  const rv = Math.max(0, c.rest?.[i] ?? 0), rn = Math.min(0, c.rest?.[i] ?? 0)
  if (mode === 'share') {
    if (isDrive) {
      const tot = v.reduce((a, b) => a + b, 0)
      return { pos: [...v.map((x) => (tot > 1e-9 ? (100 * x) / tot : 0)), 0], neg: [0, 0, 0, 0] }
    }
    const tot = n.reduce((a, b) => a + b, 0)
    return { pos: [0, 0, 0, 0], neg: [...n.map((x) => (tot < -1e-9 ? (100 * x) / -tot : 0)), 0] }
  }
  return { pos: [...v, rv], neg: [...n, rn] }
}

/** Tekent de gestapelde areagrafiek over de hele slagcyclus (catch -> finish -> volgende catch) in een rechthoek. Eén functie voor UI en video. */
export function drawSegmentChart(
  ctx: CanvasRenderingContext2D,
  rect: { x: number; y: number; w: number; h: number },
  input: SegmentChartInput,
  colors: SegmentChartColors,
  labels: SegmentChartLabels,
  fontPx: number,
): void {
  const { x, y, w, h } = rect
  ctx.save()
  ctx.fillStyle = colors.bg
  ctx.fillRect(x, y, w, h)
  ctx.font = `${fontPx}px sans-serif`
  ctx.textBaseline = 'top'
  ctx.fillStyle = colors.text
  ctx.textAlign = 'left'
  ctx.fillText(labels.title, x + fontPx * 0.5, y + fontPx * 0.3)
  let lx = x + fontPx * 0.5
  const ly = y + fontPx * 1.6
  for (const k of ORDER) {
    ctx.fillStyle = colors[k]
    ctx.fillRect(lx, ly + fontPx * 0.15, fontPx * 0.8, fontPx * 0.8)
    ctx.fillStyle = colors.text
    ctx.fillText(labels[k], lx + fontPx * 1.0, ly)
    lx += fontPx * 1.0 + ctx.measureText(labels[k]).width + fontPx * 0.8
  }
  const p = input.profile
  const ok = !!p && p.valid
  const hasRest = ok && !!labels.rest && !!p!.rest && p!.rest.some((v) => v !== null && Math.abs(v) > 1e-9)
  if (hasRest) {
    ctx.fillStyle = colors.rest ?? '#9ca3af'
    ctx.fillRect(lx, ly + fontPx * 0.15, fontPx * 0.8, fontPx * 0.8)
    ctx.fillStyle = colors.text
    ctx.fillText(labels.rest!, lx + fontPx * 1.0, ly)
    if (labels.restHint) {
      ctx.font = `${fontPx * 0.8}px sans-serif`
      if (ctx.measureText(labels.restHint).width < w - fontPx) ctx.fillText(labels.restHint, x + fontPx * 0.5, ly + fontPx * 1.15)
      ctx.font = `${fontPx}px sans-serif`
    }
  }
  const px = x + fontPx * 3.2
  const pw = w - fontPx * 4
  const py = y + fontPx * 4.6
  const ph = h - fontPx * 9.9
  const unsure = ok && !!p!.quality && p!.quality.source === 'hull' && !p!.quality.reliable
  const fallback = ok && !!p!.quality && p!.quality.source === 'hipMean'
  const share = input.mode === 'share'
  const yTop = share ? 100 : Math.max(1e-6, input.yMax)
  const yBot = share ? -100 : Math.min(-1e-6, input.yMin)
  const Y = (v: number) => py + ph * (1 - (v - yBot) / (yTop - yBot))
  const X = (f: number) => px + pw * f
  const finishFrac = ok ? p!.finishFrac : input.average?.finishFrac ?? 0.38

  // achtergrondtint: drive en recover
  ctx.fillStyle = colors.driveTint
  ctx.fillRect(X(0), py, X(finishFrac) - X(0), ph)
  ctx.fillStyle = colors.recoveryTint
  ctx.fillRect(X(finishFrac), py, X(1) - X(finishFrac), ph)
  ctx.fillStyle = colors.text
  ctx.textAlign = 'center'
  ctx.fillText(labels.drive, (X(0) + X(finishFrac)) / 2, py + fontPx * 0.1)
  ctx.fillText(labels.recovery, (X(finishFrac) + X(1)) / 2, py + fontPx * 0.1)

  // raster en assen
  ctx.strokeStyle = colors.grid
  ctx.lineWidth = 1
  for (const t of [yBot, 0, yTop]) {
    ctx.beginPath(); ctx.moveTo(px, Y(t)); ctx.lineTo(px + pw, Y(t)); ctx.stroke()
    ctx.textAlign = 'right'
    ctx.fillStyle = colors.text
    ctx.fillText(share ? `${Math.round(t)}%` : t.toFixed(1), px - fontPx * 0.3, Y(t) - fontPx * 0.5)
  }
  ctx.textAlign = 'center'
  ctx.fillStyle = colors.text
  ctx.fillText(labels.xLabel, px + pw / 2, py + ph + fontPx * 1.4)
  ctx.textAlign = 'left'
  ctx.fillText(share ? labels.yShare : labels.yAbs, px, py - fontPx * 1.1)

  if (!ok) {
    ctx.textAlign = 'center'
    ctx.fillText(labels.none, px + pw / 2, py + ph / 2)
  } else {
    const n = p!.legs.length
    const last = Math.min(n - 1, Math.round(input.upTo * (n - 1)))
    const driveEnd = Math.round(finishFrac * (n - 1))
    const layers = (sign: 'pos' | 'neg') => {
      for (let s = 0; s < 4; s++) {
        if (s === 3 && !hasRest) break
        ctx.beginPath()
        for (let i = 0; i <= last; i++) {
          const st = stacks(p!, i, input.mode, i <= driveEnd)[sign]
          const top = st.slice(0, s + 1).reduce((a, b) => a + b, 0)
          i === 0 ? ctx.moveTo(X(i / (n - 1)), Y(top)) : ctx.lineTo(X(i / (n - 1)), Y(top))
        }
        for (let i = last; i >= 0; i--) {
          const st = stacks(p!, i, input.mode, i <= driveEnd)[sign]
          ctx.lineTo(X(i / (n - 1)), Y(st.slice(0, s).reduce((a, b) => a + b, 0)))
        }
        ctx.closePath()
        ctx.globalAlpha = 0.85
        ctx.fillStyle = s === 3 ? colors.rest ?? '#9ca3af' : unsure ? GREYS[s]! : colors[ORDER[s]!]
        if (s === 3) ctx.globalAlpha = 0.45
        else if (unsure) ctx.globalAlpha = 0.55
        ctx.fill()
      }
      ctx.globalAlpha = 1
    }
    layers('pos')
    layers('neg')
    // ghost: gemiddelde van de laatste halen als gestippelde stapelgrenzen (boven en onder nul)
    if (input.average) {
      ctx.lineWidth = Math.max(1, fontPx / 10)
      ctx.setLineDash([fontPx * 0.4, fontPx * 0.3])
      ctx.strokeStyle = colors.text
      const avgDriveEnd = Math.round(input.average.finishFrac * (n - 1))
      for (const sign of ['pos', 'neg'] as const) {
        for (let s = 0; s < 3; s++) {
          ctx.beginPath()
          for (let i = 0; i < n; i++) {
            const st = stacks(input.average, i, input.mode, i <= avgDriveEnd)[sign]
            const top = st.slice(0, s + 1).reduce((a, b) => a + b, 0)
            i === 0 ? ctx.moveTo(X(i / (n - 1)), Y(top)) : ctx.lineTo(X(i / (n - 1)), Y(top))
          }
          ctx.stroke()
        }
      }
      ctx.setLineDash([])
    }
  }

  // catch (0% en 100%) en finish: duidelijke doorgetrokken lijnen met label
  ctx.strokeStyle = colors.line
  ctx.lineWidth = Math.max(2, fontPx / 6)
  for (const f of [0, finishFrac, 1]) {
    ctx.beginPath(); ctx.moveTo(X(f), py); ctx.lineTo(X(f), py + ph); ctx.stroke()
  }
  ctx.fillStyle = colors.line
  ctx.textAlign = 'left'
  ctx.fillText(labels.catch, X(0) + fontPx * 0.2, py + ph - fontPx * 1.1)
  ctx.textAlign = 'right'
  ctx.fillText(labels.catch, X(1) - fontPx * 0.2, py + ph - fontPx * 1.1)
  ctx.textAlign = 'center'
  ctx.fillText(labels.finish, X(finishFrac), py + ph - fontPx * 1.1)

  // benen gestrekt: stippellijn op het strekmoment (tijd -> positie in de cyclus); onzeker (terugval) = ≈-tekst
  if (ok && labels.legsExtended) {
    if (p!.legsExtSec !== null && p!.legsExtSec !== undefined) {
      const f = (p!.legsExtSec - p!.catchSec) / (p!.nextCatchSec - p!.catchSec)
      ctx.strokeStyle = colors.text
      ctx.lineWidth = Math.max(1.5, fontPx / 8)
      ctx.setLineDash([fontPx * 0.35, fontPx * 0.25])
      ctx.beginPath(); ctx.moveTo(X(f), py + fontPx * 1.2); ctx.lineTo(X(f), py + ph); ctx.stroke()
      ctx.setLineDash([])
      ctx.fillStyle = colors.text
      ctx.textAlign = 'center'
      ctx.fillText(labels.legsExtended, X(f), py + fontPx * 1.2)
    } else if (labels.legsExtUnsure) {
      ctx.fillStyle = colors.text
      ctx.textAlign = 'left'
      ctx.globalAlpha = 0.7
      ctx.fillText(labels.legsExtUnsure, px + fontPx * 0.3, py + fontPx * 1.2)
      ctx.globalAlpha = 1
    }
  }
  // cursor
  if (input.upTo < 1) {
    ctx.strokeStyle = colors.cursor
    ctx.lineWidth = Math.max(1.5, fontPx / 8)
    ctx.beginPath(); ctx.moveTo(X(input.upTo), py); ctx.lineTo(X(input.upTo), py + ph); ctx.stroke()
  }
  if (unsure || fallback) {
    ctx.fillStyle = unsure ? '#fbbf24' : colors.text
    ctx.textAlign = 'right'
    ctx.fillText(unsure ? labels.unsure : labels.fallback, x + w - fontPx * 0.5, y + fontPx * 0.3)
  }
  // piektijden: drive (benen/rug/armen) en recover (armen/rug/benen)
  if (ok) {
    const f = (v: number | null) => (v === null ? '–' : `${Math.round(v)}%`)
    const d = p!.peakDrivePct, r = p!.peakRecoveryPct
    ctx.fillStyle = colors.text
    ctx.textAlign = 'left'
    if (unsure) ctx.globalAlpha = 0.6
    ctx.fillText(labels.peaksDrive(f(d.legs), f(d.trunk), f(d.arms)), x + fontPx * 0.5, y + h - fontPx * 2.4)
    ctx.fillText(labels.peaksRecovery(f(r.arms), f(r.trunk), f(r.legs)), x + fontPx * 0.5, y + h - fontPx * 1.2)
    ctx.globalAlpha = 1
  }
  ctx.restore()
}
