// Automatisch bewaren van referentie-markeringen en gewrichtsannotaties in localStorage, per video
// (bestandsnaam + duur). Zo gaat werk niet verloren bij een herlaadbeurt van de pagina.
import type { Annotation, GtFrame, GtPoint, GtPointSet, Roi, Side } from '../analysis'
import { DEFAULT_SEAT, seatSuffix, type Seat } from './seat'

export const AUTOSAVE_VERSION = 1

export interface SavedState {
  version: number
  annotations: Annotation[]
  gtFrames: GtFrame[]
  gtSide: Side
  gtMeta: { source: 'developer' | 'coach'; annotator: string; note: string; eventsConfidence: string; confidence: 'high' | 'medium' | 'low' }
  gtDraft: (GtPoint | null)[]
  /** Reeks punten waar `gtDraft` bij hoort (oudere opslag: gewrichten). */
  gtPointSet?: GtPointSet
  /** Plaats (informatief; de sleutel bepaalt de plaats). Ontbreekt in oudere opslag = slag. */
  seat?: Seat
  /** Per plaats: kader om de roeier en getikt bootpunt (oudere opslag heeft ze niet). */
  roi?: Roi | null
  footTap?: { x: number; y: number } | null
  roiFollow?: boolean
}

/** Sleutel per video én plaats. De slag houdt de oude sleutel, zodat eerder bewaard werk gewoon terugkomt. */
export const autosaveKey = (fileName: string, durationSec: number, seat: Seat = DEFAULT_SEAT): string =>
  `roei-lab:v${AUTOSAVE_VERSION}:${fileName}:${durationSec.toFixed(2)}${seatSuffix(seat) ? `:seat-${seat}` : ''}`

export const serializeSaved = (s: SavedState): string => JSON.stringify(s)

/** Geeft de opgeslagen toestand terug, of null bij ontbrekende/ongeldige/onbekende data. */
export function parseSaved(text: string | null): SavedState | null {
  if (!text) return null
  try {
    const d = JSON.parse(text) as SavedState
    if (!d || d.version !== AUTOSAVE_VERSION || !Array.isArray(d.annotations) || !Array.isArray(d.gtFrames) || !Array.isArray(d.gtDraft)) return null
    if (d.gtSide !== 'left' && d.gtSide !== 'right') return null
    if (!d.annotations.every((a) => (a.type === 'catch' || a.type === 'finish') && Number.isFinite(a.timeSec))) return null
    if (!d.gtFrames.every((f) => Number.isFinite(f.timeSec) && typeof f.joints === 'object')) return null
    if (!d.gtMeta || typeof d.gtMeta !== 'object') return null
    return d
  } catch {
    return null
  }
}

export const isEmptyState = (s: SavedState): boolean => s.annotations.length === 0 && s.gtFrames.length === 0 && s.gtDraft.length === 0 && !s.roi && !s.footTap

/** localStorage kan ontbreken of weigeren (privévenster): alles stil laten falen. */
export const storage = {
  get(key: string): string | null {
    try { return localStorage.getItem(key) } catch { return null }
  },
  set(key: string, value: string): void {
    try { localStorage.setItem(key, value) } catch { /* geen opslag beschikbaar */ }
  },
  remove(key: string): void {
    try { localStorage.removeItem(key) } catch { /* geen opslag beschikbaar */ }
  },
}
