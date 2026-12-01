// Programmeerbare ingang voor de batch-evaluatie (lab/eval/run.mjs) en rooktests: dezelfde store
// en dezelfde analysecode als de UI, zonder te hoeven klikken. Geen gegevens verlaten de browser.
import { DEFAULT_ROI_PARAMS, DEFAULT_WIDE_FRAME, RoiTracker, summariseSession, torsoMeasure, wideWindow, type Frame, type Roi, type Side } from '../analysis'
import { drawOverlay } from './overlay'
import { drawSegmentChart } from './segmentChart'
import { segmentColors, segmentLabels } from './segmentLabels'
import {
  analysisFps,
  buildGtDocument,
  importGt,
  buildExport,
  cameraView,
  currentFrameIndex,
  delegate,
  footTap,
  frames,
  importDocument,
  hullEnabled,
  minConfidence,
  modelName,
  strokes,
  tracks,
  overlay,
  params,
  rangeEnd,
  rangeStart,
  roi,
  roiFollow,
  roiLongSide,
  runAnalysis,
  runningMode,
  legsAt,
  seek,
  segAverageN,
  segCyclesOverride,
  segMode,
  segProfiles,
  segScale,
  segmentAt,
  segmentAverage,
  status,
  statusMessage,
  trackInfo,
  videoEl,
  videoInfo,
} from './store'

const css = (n: string) => getComputedStyle(document.documentElement).getPropertyValue(n).trim() || '#888'

async function seekAndWait(video: HTMLVideoElement, t: number): Promise<void> {
  if (Math.abs(video.currentTime - t) > 1e-6) {
    const seeked = new Promise<void>((r) => video.addEventListener('seeked', () => r(), { once: true }))
    seek(t)
    await seeked
  }
  await new Promise<void>((r) => {
    const h = setTimeout(r, 300)
    video.requestVideoFrameCallback(() => {
      clearTimeout(h)
      r()
    })
  })
}

interface Composed {
  w: number
  h: number
  a: HTMLCanvasElement
  /** Skeletlaag tekenen voor een weergave met `displayScale` schermpixels per beeldpixel. */
  layer: (displayScale: number, withRoi: boolean) => HTMLCanvasElement
  win: Roi
  hasPose: boolean
}

/** Videoframe op tijd t plus apart skelet-/kaderlaag, en de uitsnede rond de roeier (volledig-frame, genormaliseerd). */
let wideOverride: typeof DEFAULT_WIDE_FRAME | null = null
const insetCache = new WeakMap<Frame[], Roi[]>()

/** Uitsnede per frame voor de inset: het gebruikte ROI als dat er is, anders dezelfde RoiTracker over de pose-reeks. */
function insetRois(list: Frame[], w: number, h: number, fps: number): Roi[] {
  const hit = insetCache.get(list)
  if (hit) return hit
  const out: Roi[] = []
  let tracker: RoiTracker | null = null
  let last: Roi = { x: 0, y: 0, w: 1, h: 1 }
  for (const f of list) {
    const pose = f.persons[0]?.smoothed ?? null
    const used = f.rois?.[0]
    if (used) {
      last = used
    } else {
      if (!tracker && pose) {
        const m = torsoMeasure(pose, DEFAULT_ROI_PARAMS.minVisibility, w, h)
        if (m) {
          const rw = (DEFAULT_ROI_PARAMS.roiWidthTorsos * m.torsoPx) / w
          const rh = (DEFAULT_ROI_PARAMS.roiHeightTorsos * m.torsoPx) / h
          tracker = new RoiTracker({ x: m.x - rw / 2, y: m.y - rh / 2, w: rw, h: rh }, DEFAULT_ROI_PARAMS, { width: w, height: h, fps })
        }
      }
      if (tracker) {
        tracker.update(pose)
        last = tracker.roi
      }
    }
    out.push(last)
  }
  insetCache.set(list, out)
  return out
}

async function compose(t: number, tight = false): Promise<Composed> {
  const video = videoEl.value
  if (!video) throw new Error('geen video')
  await seekAndWait(video, t)
  const w = videoInfo.width
  const h = videoInfo.height
  const a = document.createElement('canvas')
  a.width = w
  a.height = h
  a.getContext('2d')!.drawImage(video, 0, 0, w, h)
  const idx = currentFrameIndex.value
  const frame = idx >= 0 ? frames.value[idx] : undefined
  const pose = frame?.persons[0]?.smoothed ?? null
  const primary: Side = trackInfo.value?.side ?? 'left'
  const used: Roi | undefined = frame?.rois?.[0] ?? roi.value ?? undefined
  const layer = (displayScale: number, withRoi: boolean): HTMLCanvasElement => {
    const o = document.createElement('canvas')
    o.width = w
    o.height = h
    drawOverlay(o.getContext('2d')!, pose, {
      width: w,
      height: h,
      sides: overlay.both ? ['left', 'right'] : [primary],
      primarySide: primary,
      minVisibility: params.signals.minVisibility,
      hideLow: false,
      thickness: overlay.thickness,
      legs: overlay.legs === 'constrained' ? legsAt(idx) : null,
      displayScale,
      roi: withRoi ? (used ?? null) : null,
      colors: {
        line: css('--overlay-line'),
        secondary: css('--overlay-secondary'),
        point: css('--overlay-point'),
        low: css('--overlay-low'),
        hand: css('--overlay-hand'),
      },
    })
    return o
  }
  // inset: de uitsnede die het model zag (ROI-modus) of dezelfde volgcamera zonder ROI; constante zoom, roeier gecentreerd
  let win = insetRois(frames.value, w, h, analysisFps.value)[Math.max(0, idx)] ?? used ?? { x: 0, y: 0, w: 1, h: 1 }
  if (!tight && overlay.framing === 'wide') win = wideWindow(win, DEFAULT_ROI_PARAMS.roiWidthTorsos, trackInfo.value?.direction ?? 1, w, h, wideOverride ?? DEFAULT_WIDE_FRAME)
  return { w, h, a, layer, win, hasPose: pose !== null }
}

/** Beeld op tijd t met skelet en kader, uitgesneden rond de roeier en opgeschaald; geeft een PNG data-URL. */
async function snapshot(t: number, maxSide = 960, tight = false): Promise<string> {
  const { w, h, a, layer, win, hasPose } = await compose(t, tight)
  const sw = win.w * w
  const sh = win.h * h
  const s = maxSide / Math.max(sw, sh)
  const o = layer(s, true)
  const out = document.createElement('canvas')
  out.width = Math.round(sw * s)
  out.height = Math.round(sh * s)
  const octx = out.getContext('2d')!
  octx.imageSmoothingQuality = 'high'
  octx.drawImage(a, win.x * w, win.y * h, sw, sh, 0, 0, out.width, out.height)
  octx.drawImage(o, win.x * w, win.y * h, sw, sh, 0, 0, out.width, out.height)
  octx.fillStyle = 'rgba(0,0,0,0.6)'
  octx.fillRect(0, 0, 150, 22)
  octx.fillStyle = '#fff'
  octx.font = '14px sans-serif'
  octx.fillText(`t=${t.toFixed(2)} s${hasPose ? '' : '  (geen persoon)'}`, 6, 16)
  return out.toDataURL('image/png')
}

const FLASH_SEC = 0.15

/** Volledig frame met skelet, kader, inzet met uitsnede en HUD (tijd, SPM, catch/finish-flits) als JPEG data-URL. */
async function renderOverlayFrame(
  t: number,
  opts: { zoom?: boolean; ref?: { catches: number[]; finishes: number[] } } = {},
): Promise<string> {
  const { w, h, a, layer, win, hasPose } = await compose(t)
  const out = document.createElement('canvas')
  out.width = w
  out.height = h
  const c = out.getContext('2d')!
  c.drawImage(a, 0, 0)
  // uitvoer wordt later naar 1280 breed geschaald: dikte op dat formaat afstemmen
  c.drawImage(layer(Math.min(1, 1280 / w), true), 0, 0)
  const u = Math.max(w, h) / 1000
  if (opts.zoom && overlay.inset !== 'off') {
    const iw = Math.round(w * (overlay.framing === 'wide' ? 0.4 : 0.42))
    const sw = win.w * w
    const sh = win.h * h
    const ih = Math.round((iw * sh) / sw)
    // vaste plek (instelling): roeier-inset linksonder, rechtsonder is gereserveerd voor de blad-inset, HUD linksboven
    const x0 = overlay.inset === 'bottom-right' ? w - iw - 8 * u : 8 * u
    const y0 = h - ih - 8 * u
    c.imageSmoothingQuality = 'high'
    c.drawImage(a, win.x * w, win.y * h, sw, sh, x0, y0, iw, ih)
    c.drawImage(layer((iw / sw) * Math.min(1, 1280 / w), false), win.x * w, win.y * h, sw, sh, x0, y0, iw, ih)
    c.strokeStyle = '#fff'
    c.lineWidth = 2 * u
    c.strokeRect(x0, y0, iw, ih)
  }
  // HUD
  const st = strokes.value
  let spm: number | null = null
  for (const s of st.strokes) if (s.nextCatchTimeSec <= t + 1e-6) spm = s.rollingSpm
  const flash = (list: { timeSec: number }[]) => list.some((e) => t >= e.timeSec && t - e.timeSec <= FLASH_SEC)
  const catchNow = flash(st.catches)
  const finishNow = flash(st.finishes)
  const fs = Math.round(26 * u)
  c.font = `bold ${fs}px sans-serif`
  c.textBaseline = 'top'
  const lines = [`t ${t.toFixed(2)} s`, `SPM ${spm === null ? '–' : spm.toFixed(1)}`]
  const bw = Math.round(fs * 7.2)
  c.fillStyle = 'rgba(0,0,0,0.6)'
  c.fillRect(8 * u, 8 * u, bw, fs * (lines.length + 0.6))
  c.fillStyle = '#fff'
  lines.forEach((l, i) => c.fillText(l, 14 * u, 12 * u + i * fs * 1.15))
  if (!hasPose) {
    c.fillStyle = '#fca5a5'
    c.fillText('geen persoon', 14 * u, 12 * u + lines.length * fs * 1.15)
  }
  // rechtsonder (vaste plek): bijdrage van benen, rug en armen over de lopende drive
  if (overlay.segments) {
    const cw = Math.round(w * 0.3)
    const ch = Math.round(cw * 0.6)
    const at = segmentAt(t)
    drawSegmentChart(
      c,
      { x: w - cw - 8 * u, y: h - ch - 8 * u, w: cw, h: ch },
      {
        profile: at ? segProfiles.value[at.index]! : null,
        average: at ? segmentAverage(at.index) : null,
        upTo: at ? at.upTo : 1,
        mode: segMode.value,
        yMax: segScale.value.yMax,
        yMin: segScale.value.yMin,
      },
      segmentColors(true),
      segmentLabels,
      Math.max(11, cw / 38),
    )
  }
  if (opts.ref) {
    const near = (list: number[]) => list.some((x) => t >= x && t - x <= FLASH_SEC)
    const rc = near(opts.ref.catches)
    const rf = near(opts.ref.finishes)
    c.font = `bold ${fs}px sans-serif`
    c.textBaseline = 'top'
    c.fillStyle = 'rgba(0,0,0,0.6)'
    c.fillRect(8 * u, 12 * u + (lines.length + 1.3) * fs * 1.15, bw, fs * 1.4)
    c.fillStyle = rc || rf ? '#ffffff' : '#9ca3af'
    c.fillText(rc ? 'COACH catch' : rf ? 'COACH finish' : 'coach: –', 14 * u, 14 * u + (lines.length + 1.3) * fs * 1.15)
  }
  if (catchNow || finishNow) {
    c.fillStyle = catchNow ? css('--c-catch') : css('--c-finish')
    const label = catchNow ? 'CATCH' : 'FINISH'
    const lw = Math.round(fs * 5)
    c.fillRect(bw + 20 * u, 8 * u, lw, fs * 1.5)
    c.fillStyle = '#000'
    c.fillText(label, bw + 28 * u, 8 * u + fs * 0.25)
  }
  return out.toDataURL('image/jpeg', 0.9)
}

export const debugApi = {
  setup(o: {
    fps?: number
    model?: 'full' | 'heavy'
    delegate?: 'CPU' | 'GPU'
    runningMode?: 'VIDEO' | 'IMAGE'
    roi?: Roi | null
    follow?: boolean
    longSidePx?: number
    range?: { startSec: number; endSec: number } | null
    cameraView?: 'side' | 'top'
    minConfidence?: number
    hull?: boolean
    /** Getikt voetenbord, genormaliseerd in het volledige beeld (voor vergelijking met de website). */
    footTap?: { x: number; y: number } | null
  }): void {
    if (o.minConfidence !== undefined) minConfidence.value = o.minConfidence
    if (o.hull !== undefined) hullEnabled.value = o.hull
    if (o.footTap !== undefined) footTap.value = o.footTap
    if (o.fps !== undefined) analysisFps.value = o.fps
    if (o.model) modelName.value = o.model
    if (o.delegate) delegate.value = o.delegate
    if (o.runningMode) runningMode.value = o.runningMode
    if (o.roi !== undefined) roi.value = o.roi
    if (o.follow !== undefined) roiFollow.value = o.follow
    if (o.longSidePx !== undefined) roiLongSide.value = o.longSidePx
    if (o.range !== undefined) {
      rangeStart.value = o.range?.startSec ?? null
      rangeEnd.value = o.range?.endSec ?? null
    }
    if (o.cameraView) cameraView.value = o.cameraView
  },
  run: runAnalysis,
  state: () => ({
    status: status.value,
    message: statusMessage.value,
    frames: frames.value.length,
    video: { width: videoInfo.width, height: videoInfo.height, duration: videoInfo.duration },
  }),
  exportJson: () => buildExport(),
  /** Sessie-samenvatting (zelfde functie als de website, zie analysis/session.ts) van de laatste analyse; voor pariteitscontroles. */
  sessionSummary: () => {
    const size = { width: videoInfo.width, height: videoInfo.height }
    const ft = footTap.value ? { x: footTap.value.x * size.width, y: footTap.value.y * size.height } : null
    const s = summariseSession({ frames: frames.value, tracks: tracks.value, strokes: strokes.value }, size, params, { fps: analysisFps.value, footTap: ft })
    return s && { ...s, legs: undefined }
  },
  snapshot,
  renderOverlayFrame,
  setLegs: (m: 'constrained' | 'detected') => { overlay.legs = m },
  setCycles: (d: { catchSec: number; finishSec: number; nextCatchSec: number }[] | null) => { segCyclesOverride.value = d; void segAverageN },
  setWide: (p: typeof DEFAULT_WIDE_FRAME | null) => { wideOverride = p },
  exportGt: () => buildGtDocument(),
  importGt: (text: string) => importGt(text),
  importJson: (text: string, name: string) => importDocument(text, name),
}

declare global {
  interface Window {
    __roeiLab?: typeof debugApi
  }
}

export function installDebugApi(): void {
  window.__roeiLab = debugApi
}
