// Lichte hulpfuncties voor de analysepagina (geen MediaPipe): mogen ook bij het statisch genereren geladen worden.
import type { Frame, Roi } from '@lab/analysis'

/** Analyse-framerate: gelijk aan het lab en de app. */
export const ANALYSIS_FPS = 30
/** Boven deze duur waarschuwt de pagina en stelt ze een stuk van 30 of 60 s voor. */
export const LONG_VIDEO_SEC = 120

/** Startkader rond een tik (genormaliseerd): zelfde regel als RoiSelection.initialRoiAt in de app (15% van de langste zijde, 4:3). */
export function initialRoiAt(tapX: number, tapY: number, videoW: number, videoH: number): Roi {
  const wPx = 0.15 * Math.max(videoW, videoH)
  const hPx = wPx * 0.75
  const w = wPx / videoW
  const h = hPx / videoH
  const x = Math.min(1 - w, Math.max(0, tapX - w / 2))
  const y = Math.min(1 - h, Math.max(0, tapY - h / 2))
  return { x, y, w, h }
}

/** Positie in `frames` van het frame dat bij tijd t hoort (dichtstbijzijnde mediatijd), of -1 buiten het geanalyseerde bereik. */
export function frameIndexAt(list: Frame[], timeSec: number, fps = ANALYSIS_FPS): number {
  const n = list.length
  if (n === 0) return -1
  let lo = 0
  let hi = n - 1
  while (lo < hi) {
    const mid = (lo + hi) >> 1
    if (list[mid]!.timeSec < timeSec) lo = mid + 1
    else hi = mid
  }
  if (lo > 0 && Math.abs(list[lo - 1]!.timeSec - timeSec) <= Math.abs(list[lo]!.timeSec - timeSec)) lo--
  return Math.abs(list[lo]!.timeSec - timeSec) <= 1.5 / fps ? lo : -1
}

/** Getal met decimale komma; '–' als er geen waarde is. */
export const fmt = (v: number | null | undefined, dp = 2): string =>
  v === null || v === undefined || !Number.isFinite(v) ? '–' : v.toFixed(dp).replace('.', ',')

/** m:ss.cc */
export function fmtTime(s: number): string {
  if (!Number.isFinite(s) || s < 0) return '0:00.00'
  const m = Math.floor(s / 60)
  return `${m}:${(s - m * 60).toFixed(2).padStart(5, '0')}`
}

/** "2 min 5 s" of "40 s" (afgerond op hele seconden). */
export function fmtDuration(s: number): string {
  const t = Math.max(0, Math.round(s))
  const m = Math.floor(t / 60)
  return m > 0 ? `${m} min ${t % 60} s` : `${t} s`
}
