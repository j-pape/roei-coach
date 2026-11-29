import { LM } from './landmarks'
import type { Landmark, Pose } from './types'

/** Rechthoek in genormaliseerde beeldcoördinaten van het volledige frame (0..1, y omlaag). */
export interface Roi {
  x: number
  y: number
  w: number
  h: number
}

export interface RoiTrackerParams {
  /** Minimale zichtbaarheid van schouder/heup om mee te tellen. */
  minVisibility: number
  /** Minimale breedte en hoogte van het kader als fractie van het frame. */
  minSize: number
  /** Kaderbreedte en -hoogte in torso-lengtes (afstand schouder-heup, in pixels). */
  roiWidthTorsos: number
  roiHeightTorsos: number
  /** Venster (s) voor de mediaan van de torso-lengte: minstens een haal. */
  scaleWindowSec: number
  /** Tijdconstante (s) waarmee de kadergrootte de mediaan volgt: alleen echte afstandsveranderingen. */
  sizeTimeConstantSec: number
  /** Alfa-bèta-filter op het midden van de torso (per frame): positiecorrectie en snelheidscorrectie. */
  alpha: number
  beta: number
  /** Metingen verder dan dit aantal torso-lengtes van de voorspelling worden genegeerd (uitschieter)... */
  gateTorsos: number
  /** ...maar na zoveel opeenvolgende genegeerde metingen vertrouwen we de nieuwe positie weer. */
  relockAfter: number
  /** Na zoveel opeenvolgende frames zonder bruikbare meting keert het kader terug naar het startkader. */
  resetAfterMisses: number
  /** Zonder meting groeit het kader per frame met deze fractie (zoeken), tot `maxGrow` keer de normale grootte. */
  growthPerMiss: number
  maxGrow: number
}

export const DEFAULT_ROI_PARAMS: RoiTrackerParams = {
  minVisibility: 0.4,
  minSize: 0.04,
  roiWidthTorsos: 6,
  roiHeightTorsos: 4,
  scaleWindowSec: 2.5,
  sizeTimeConstantSec: 2,
  alpha: 0.3,
  beta: 0.04,
  gateTorsos: 2.5,
  relockAfter: 5,
  resetAfterMisses: 90,
  growthPerMiss: 0.04,
  maxGrow: 2.5,
}

/** Beeldafmetingen en analyse-framerate: nodig om torso-lengtes in pixels en tijdconstanten in frames te rekenen. */
export interface RoiTrackerContext {
  width: number
  height: number
  fps: number
}

/** Lichaamspunten voor de omlijning: neus, schouders t/m polsen, heupen t/m voeten (geen gezicht/vingers). */
const BODY_POINTS = [
  LM.nose,
  LM.leftShoulder, LM.rightShoulder, LM.leftElbow, LM.rightElbow, LM.leftWrist, LM.rightWrist,
  LM.leftHip, LM.rightHip, LM.leftKnee, LM.rightKnee, LM.leftAnkle, LM.rightAnkle,
  LM.leftHeel, LM.rightHeel, LM.leftFootIndex, LM.rightFootIndex,
]

export const clampRoi = (r: Roi, minSize = 0.01): Roi => {
  const w = Math.min(1, Math.max(minSize, r.w))
  const h = Math.min(1, Math.max(minSize, r.h))
  const x = Math.min(1 - w, Math.max(0, r.x))
  const y = Math.min(1 - h, Math.max(0, r.y))
  return { x, y, w, h }
}

/** Zet een landmark in kadercoördinaten (0..1 binnen de uitsnede) om naar volledig-frame-coördinaten. */
export function mapLandmarkFromRoi(lm: Landmark, roi: Roi): Landmark {
  // z heeft bij MediaPipe dezelfde schaal als x (breedte van het invoerbeeld): schaal mee met de kaderbreedte.
  return [roi.x + lm[0] * roi.w, roi.y + lm[1] * roi.h, lm[2] * roi.w, lm[3]]
}

export const mapPoseFromRoi = (pose: Pose, roi: Roi): Pose => pose.map((l) => mapLandmarkFromRoi(l, roi))

/** Omgekeerde afbeelding (volledig frame naar kader), vooral voor tests. */
export function mapLandmarkToRoi(lm: Landmark, roi: Roi): Landmark {
  return [(lm[0] - roi.x) / roi.w, (lm[1] - roi.y) / roi.h, lm[2] / roi.w, lm[3]]
}

/** Pixelafmetingen van de uitsnede waarvan de lange zijde `longSidePx` is (beeldverhouding van het kader behouden). */
export function cropSizePx(
  roi: Roi,
  videoWidth: number,
  videoHeight: number,
  longSidePx: number,
): { width: number; height: number } {
  const pw = roi.w * videoWidth
  const ph = roi.h * videoHeight
  const s = longSidePx / Math.max(pw, ph)
  return { width: Math.max(1, Math.round(pw * s)), height: Math.max(1, Math.round(ph * s)) }
}

/** Omlijning (volledig frame, genormaliseerd) van de zichtbare lichaamspunten, of null. */
export function poseBounds(pose: Pose, minVisibility: number): Roi | null {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity
  let n = 0
  for (const i of BODY_POINTS) {
    const l = pose[i]
    if (!l || l[3] < minVisibility) continue
    x0 = Math.min(x0, l[0]); x1 = Math.max(x1, l[0])
    y0 = Math.min(y0, l[1]); y1 = Math.max(y1, l[1])
    n++
  }
  return n < 4 ? null : { x: x0, y: y0, w: x1 - x0, h: y1 - y0 }
}

/** Midden en lengte van de torso (schouders naar heupen) uit een pose, of null. */
export function torsoMeasure(
  pose: Pose,
  minVisibility: number,
  width: number,
  height: number,
): { x: number; y: number; torsoPx: number } | null {
  const mean = (ids: number[]): { x: number; y: number } | null => {
    const pts = ids.map((i) => pose[i]).filter((l): l is Landmark => !!l && l[3] >= minVisibility)
    if (pts.length === 0) return null
    return { x: pts.reduce((a, l) => a + l[0], 0) / pts.length, y: pts.reduce((a, l) => a + l[1], 0) / pts.length }
  }
  const sh = mean([LM.leftShoulder, LM.rightShoulder])
  const hp = mean([LM.leftHip, LM.rightHip])
  if (!sh || !hp) return null
  const torsoPx = Math.hypot((sh.x - hp.x) * width, (sh.y - hp.y) * height)
  if (torsoPx < 1e-6) return null
  return { x: (sh.x + hp.x) / 2, y: (sh.y + hp.y) / 2, torsoPx }
}

const median = (xs: number[]): number => {
  const s = [...xs].sort((a, b) => a - b)
  const m = s.length >> 1
  return s.length % 2 ? s[m]! : (s[m - 1]! + s[m]!) / 2
}

/**
 * Volgcamera voor de roeier. Positie en grootte van het kader zijn ontkoppeld:
 * - grootte = vast aantal torso-lengtes (schouder-heup, stroke-invariant; polsen, voeten en knieën doen niet mee),
 *   mediaan over `scaleWindowSec` en traag bijgesteld met tijdconstante `sizeTimeConstantSec`;
 * - positie = midden van de torso (schouders en heupen), gladgestreken met een alfa-bèta-filter
 *   (constante snelheid). Gemiste detecties worden overbrugd door extrapolatie, uitschieters genegeerd.
 * Zonder meting groeit het kader langzaam (zoeken); na `resetAfterMisses` terug naar het startkader.
 * Tot er voldoende torso-metingen zijn (5) geldt de grootte van het startkader; daarna wordt de grootte
 * eenmalig overgenomen en volgt ze de mediaan.
 */
export class RoiTracker {
  private current: Roi
  private pos: { x: number; y: number } | null = null
  private vx = 0
  private vy = 0
  private scalePx: number | null = null
  private samples: number[] = []
  private misses = 0
  private rejects = 0
  private searchScale = 1
  private readonly w0: number
  private readonly h0: number

  constructor(
    private readonly initial: Roi,
    private readonly params: RoiTrackerParams = DEFAULT_ROI_PARAMS,
    private readonly ctx: RoiTrackerContext = { width: 1, height: 1, fps: 30 },
  ) {
    this.current = clampRoi(initial, params.minSize)
    this.w0 = this.current.w
    this.h0 = this.current.h
  }

  get roi(): Roi {
    return this.current
  }

  /** Geef de landmarks (volledig-frame-coördinaten) van het zojuist verwerkte frame, of null als er geen persoon was. */
  update(pose: Pose | null): void {
    const p = this.params
    const m = pose ? torsoMeasure(pose, p.minVisibility, this.ctx.width, this.ctx.height) : null
    if (!m) return this.miss()
    if (this.pos) {
      const px = this.pos.x + this.vx
      const py = this.pos.y + this.vy
      const innovPx = Math.hypot((m.x - px) * this.ctx.width, (m.y - py) * this.ctx.height)
      const ref = this.scalePx ?? m.torsoPx
      if (innovPx > p.gateTorsos * ref && this.rejects < p.relockAfter) {
        this.rejects++
        return this.miss(false)
      }
    }
    this.rejects = 0
    this.misses = 0
    // grootte: mediaan over het venster, eenmalig overnemen en daarna traag volgen
    this.samples.push(m.torsoPx)
    const n = Math.max(5, Math.round(p.scaleWindowSec * this.ctx.fps))
    if (this.samples.length > n) this.samples.shift()
    if (this.samples.length >= 5) {
      const med = median(this.samples)
      if (this.scalePx === null) this.scalePx = med
      else this.scalePx += (1 - Math.exp(-1 / (this.ctx.fps * p.sizeTimeConstantSec))) * (med - this.scalePx)
    }
    // positie: alfa-bèta-filter
    if (!this.pos) {
      this.pos = { x: m.x, y: m.y }
    } else {
      const px = this.pos.x + this.vx
      const py = this.pos.y + this.vy
      const rx = m.x - px
      const ry = m.y - py
      this.pos = { x: px + p.alpha * rx, y: py + p.alpha * ry }
      this.vx += p.beta * rx
      this.vy += p.beta * ry
    }
    this.searchScale += (1 - this.searchScale) * 0.2
    this.layout()
  }

  /** Geen bruikbare meting: extrapoleer. `search` = ook het kader laten groeien (niet bij een genegeerde uitschieter). */
  private miss(search = true): void {
    const p = this.params
    this.misses++
    if (this.misses >= p.resetAfterMisses) {
      this.pos = null
      this.vx = 0
      this.vy = 0
      this.scalePx = null
      this.samples = []
      this.searchScale = 1
      this.misses = 0
      this.rejects = 0
      this.current = clampRoi(this.initial, p.minSize)
      return
    }
    if (this.pos) {
      this.pos = { x: this.pos.x + this.vx, y: this.pos.y + this.vy }
    }
    if (search) this.searchScale = Math.min(this.searchScale * (1 + p.growthPerMiss), p.maxGrow)
    this.layout()
  }

  private layout(): void {
    const p = this.params
    const { width, height } = this.ctx
    let w = this.w0
    let h = this.h0
    if (this.scalePx !== null) {
      w = (p.roiWidthTorsos * this.scalePx) / width
      h = (p.roiHeightTorsos * this.scalePx) / height
    }
    w *= this.searchScale
    h *= this.searchScale
    const cx = this.pos ? this.pos.x : this.initial.x + this.initial.w / 2
    const cy = this.pos ? this.pos.y : this.initial.y + this.initial.h / 2
    this.current = clampRoi({ x: cx - w / 2, y: cy - h / 2, w, h }, p.minSize)
  }
}

/** Instelbare breedte, hoogte en verschuiving (in torso-lengtes T) van de brede weergave-uitsnede "roeier + blad". */
export interface WideFrameParams {
  widthT: number
  heightT: number
  /** Verschuiving van het midden t.o.v. het midden van de torso: langs de bootas in de richting van de voeten (+) of ernaartoe, en omlaag (+). */
  shiftAlongT: number
  shiftDownT: number
}

export const DEFAULT_WIDE_FRAME: WideFrameParams = { widthT: 16, heightT: 9, shiftAlongT: 0.5, shiftDownT: 2.0 }

/**
 * Brede weergave-uitsnede (alleen voor tonen, niet voor de pose-analyse): volgt het midden en de schaal van het
 * volgkader, maar dekt de hele riem tot aan het water. `direction` = +1/-1 uit de richtingsdetectie (voeten naar rechts/links).
 * Het venster wordt in het beeld geschoven (niet verkleind) zodat de zoom constant blijft.
 */
export function wideWindow(
  trackRoi: Roi,
  trackWidthTorsos: number,
  direction: 1 | -1,
  videoWidth: number,
  videoHeight: number,
  p: WideFrameParams = DEFAULT_WIDE_FRAME,
): Roi {
  const torsoPx = (trackRoi.w * videoWidth) / trackWidthTorsos
  const cx = (trackRoi.x + trackRoi.w / 2) * videoWidth + direction * p.shiftAlongT * torsoPx
  const cy = (trackRoi.y + trackRoi.h / 2) * videoHeight + p.shiftDownT * torsoPx
  const w = Math.min(videoWidth, p.widthT * torsoPx)
  const h = Math.min(videoHeight, p.heightT * torsoPx)
  const x = Math.min(videoWidth - w, Math.max(0, cx - w / 2))
  const y = Math.min(videoHeight - h, Math.max(0, cy - h / 2))
  return { x: x / videoWidth, y: y / videoHeight, w: w / videoWidth, h: h / videoHeight }
}
