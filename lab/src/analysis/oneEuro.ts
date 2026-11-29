import { LANDMARK_COUNT } from './landmarks'
import type { Frame, OneEuroParams, Pose, RawFrame } from './types'

const alpha = (cutoffHz: number, dt: number): number => {
  const tau = 1 / (2 * Math.PI * cutoffHz)
  return 1 / (1 + tau / dt)
}

/** One Euro filter (Casiez et al., 2012) voor één scalair signaal met onregelmatige tijdstappen. */
export class OneEuroFilter {
  private xPrev: number | null = null
  private dxPrev = 0
  private tPrev = 0

  constructor(private params: OneEuroParams) {}

  reset(): void {
    this.xPrev = null
    this.dxPrev = 0
  }

  /** Filtert waarde x op tijdstip t (seconden). Tijd moet oplopen. */
  filter(x: number, t: number): number {
    if (this.xPrev === null) {
      this.xPrev = x
      this.dxPrev = 0
      this.tPrev = t
      return x
    }
    const dt = t - this.tPrev
    if (!(dt > 0)) return this.xPrev
    const dx = (x - this.xPrev) / dt
    const aD = alpha(this.params.dCutoffHz, dt)
    const dxHat = aD * dx + (1 - aD) * this.dxPrev
    const cutoff = this.params.minCutoffHz + this.params.beta * Math.abs(dxHat)
    const a = alpha(cutoff, dt)
    const xHat = a * x + (1 - a) * this.xPrev
    this.xPrev = xHat
    this.dxPrev = dxHat
    this.tPrev = t
    return xHat
  }
}

/** Na zo'n lange onderbreking (s) zonder persoon begint het filter opnieuw. */
export const RESET_GAP_SEC = 0.5

/**
 * Past de One Euro filter toe op x, y en z van alle landmarks van persoon-slot k.
 * Zichtbaarheid wordt niet gefilterd. Per persoon-slot een eigen filterbank.
 * Frames moeten op tijd gesorteerd zijn.
 */
export function smoothFrames(raw: RawFrame[], params: OneEuroParams): Frame[] {
  return params.twoPass ? smoothFramesZeroPhase(raw, params) : smoothFramesForward(raw, params)
}

/**
 * Zero-phase: vooruit filteren en, op de omgekeerde reeks (tijd negatief, de filter eist oplopende tijd), achteruit; het gemiddelde van beide
 * heeft geen vertraging en geen aanloop aan het begin. Voor opgenomen video; live blijft causaal (`twoPass` uit).
 */
export function smoothFramesZeroPhase(raw: RawFrame[], params: OneEuroParams): Frame[] {
  const fwd = smoothFramesForward(raw, params)
  const rev = [...raw].reverse().map((f) => ({ ...f, timeSec: -f.timeSec }))
  const bwd = smoothFramesForward(rev, params).reverse()
  return fwd.map((f, i) => ({
    ...f,
    persons: f.persons.map((p, k) => {
      const b = bwd[i]!.persons[k]!.smoothed
      return { raw: p.raw, smoothed: p.smoothed.map((lm, l) => [(lm[0] + b[l]![0]) / 2, (lm[1] + b[l]![1]) / 2, (lm[2] + b[l]![2]) / 2, lm[3]] as typeof lm) }
    }),
  }))
}

function smoothFramesForward(raw: RawFrame[], params: OneEuroParams): Frame[] {
  const banks: OneEuroFilter[][][] = [] // [slot][landmark][coord]
  const lastSeen: number[] = []
  const out: Frame[] = []
  for (const f of raw) {
    const persons = f.persons.map((rawPose, k) => {
      if (!banks[k]) {
        banks[k] = Array.from({ length: LANDMARK_COUNT }, () => [
          new OneEuroFilter(params),
          new OneEuroFilter(params),
          new OneEuroFilter(params),
        ])
      }
      if (lastSeen[k] !== undefined && f.timeSec - lastSeen[k]! > RESET_GAP_SEC) {
        for (const lm of banks[k]!) for (const flt of lm) flt.reset()
      }
      lastSeen[k] = f.timeSec
      const smoothed: Pose = rawPose.map((lm, i) => {
        const bank = banks[k]![i]!
        return [
          bank[0]!.filter(lm[0], f.timeSec),
          bank[1]!.filter(lm[1], f.timeSec),
          bank[2]!.filter(lm[2], f.timeSec),
          lm[3],
        ]
      })
      return { raw: rawPose, smoothed }
    })
    out.push({ index: f.index, timeSec: f.timeSec, persons, ...(f.rois ? { rois: f.rois } : {}), ...(f.boat ? { boat: f.boat } : {}), ...(f.tap ? { tap: f.tap } : {}) })
  }
  return out
}
