// Ground-truth ("referentie") formaat voor catch/finish en gewrichtspunten. Zie docs/groundtruth-formaat.md.
import type { Side } from './types'

export const GT_FORMAT_VERSION = 1

/** De 7 geannoteerde gewrichten, in vaste klikvolgorde. */
export const GT_JOINTS = ['foot', 'ankle', 'knee', 'hip', 'shoulder', 'elbow', 'wrist'] as const
export type GtJoint = (typeof GT_JOINTS)[number]

/**
 * Optionele bootpunten (sinds de meetlat voor het schuiven van de landmarks), net als de gewrichten in `joints[]` opgeslagen:
 * `oarlock` = de dol (draaipunt van de riem, camerazijde), `footboard` = een vast punt op het voetenbord. Oudere bestanden hebben ze niet.
 * Ze tellen niet mee in de PCK (score.mjs kent alleen de 7 gewrichten).
 */
export const GT_BOAT_POINTS = ['oarlock', 'footboard'] as const
export type GtBoatPoint = (typeof GT_BOAT_POINTS)[number]

/** Alle puntnamen die in `joints` mogen staan, in vaste volgorde (eerst de gewrichten, dan de bootpunten). */
export const GT_ALL_POINTS = [...GT_JOINTS, ...GT_BOAT_POINTS] as const
export type GtPointName = GtJoint | GtBoatPoint

/**
 * Welke punten de lab-UI achter elkaar laat aanklikken: alle 7 gewrichten (standaard, zoals altijd), de kernreeks voor de
 * schuifmeting (schouder, heup, pols en de bootpunten) of alleen de bootpunten.
 */
export const GT_POINT_SETS = {
  joints: GT_JOINTS as readonly GtPointName[],
  core: ['shoulder', 'hip', 'wrist', 'oarlock', 'footboard'] as readonly GtPointName[],
  boat: GT_BOAT_POINTS as readonly GtPointName[],
} as const
export type GtPointSet = keyof typeof GT_POINT_SETS

export type GtConfidence = 'high' | 'medium' | 'low'

export interface GtPoint {
  /** Volledig-frame, genormaliseerd 0..1 (x naar rechts, y omlaag). */
  x: number
  y: number
  /** true = niet zeker waar het punt zit (afgedekt of onscherp): telt niet mee in PCK. */
  unsure: boolean
}

export interface GtFrame {
  /** Mediatijd van het videoframe (s). */
  timeSec: number
  /** Doel van dit frame: bij de catch, bij de finish of ertussen. */
  tag: 'catch' | 'finish' | 'drive' | 'recovery' | 'other'
  /** Ontbrekend = niet geannoteerd (niet te zien). */
  joints: Partial<Record<GtPointName, GtPoint>>
}

export interface GtEvent {
  type: 'catch' | 'finish'
  timeSec: number
  confidence?: GtConfidence
}

export interface GtDocument {
  formatVersion: number
  clip: { id?: string; fileName: string; width: number; height: number; durationSec: number }
  /** 'developer' = door de ontwikkelaar (AI) aangeklikt; later te controleren door de coach. */
  source: 'developer' | 'coach'
  annotator: string
  date: string
  note?: string
  /** Naar de camera gerichte zijde van de roeier waarop de gewrichten zijn aangeklikt. */
  side: Side
  /** Gebied waarin de events volledig zijn geannoteerd; buiten dit bereik tellen detecties niet als "extra". */
  eventRange?: { startSec: number; endSec: number }
  events: GtEvent[]
  eventsConfidence?: string
  /** Tijdsbereiken [start, einde] (s) waarin NIET is geannoteerd: detecties daar tellen niet als "extra". */
  unannotatedRanges?: [number, number][]
  /** Roeier op wie de gewrichten en events slaan, bij ploegen (bijv. 'slag'). */
  seat?: string
  /** Wie de events markeerde als dat anders is dan `source` (de joints): bijv. 'coach' bij developer-joints. Ontbreekt = `source`. */
  eventsSource?: 'developer' | 'coach'
  eventsAnnotator?: string
  eventsNote?: string
  jointFrames: GtFrame[]
}

export class GtError extends Error {}

const isNum = (x: unknown): x is number => typeof x === 'number' && Number.isFinite(x)

export function parseGroundTruth(text: string): GtDocument {
  let d: unknown
  try {
    d = JSON.parse(text)
  } catch {
    throw new GtError('Geen geldige JSON')
  }
  const o = d as GtDocument
  if (!o || typeof o !== 'object' || o.formatVersion !== GT_FORMAT_VERSION) throw new GtError('Onbekende formatVersion')
  if (o.side !== 'left' && o.side !== 'right') throw new GtError('side ontbreekt')
  if (!Array.isArray(o.events) || !Array.isArray(o.jointFrames)) throw new GtError('events/jointFrames ontbreken')
  for (const e of o.events) {
    if ((e.type !== 'catch' && e.type !== 'finish') || !isNum(e.timeSec)) throw new GtError('ongeldig event')
  }
  for (const f of o.jointFrames) {
    if (!isNum(f.timeSec) || typeof f.joints !== 'object') throw new GtError('ongeldig frame')
    for (const [k, p] of Object.entries(f.joints)) {
      if (!(GT_ALL_POINTS as readonly string[]).includes(k)) throw new GtError(`onbekend gewricht ${k}`)
      if (!p || !isNum(p.x) || !isNum(p.y) || typeof p.unsure !== 'boolean') throw new GtError(`ongeldig punt ${k}`)
    }
  }
  return o
}

const r6 = (x: number) => Math.round(x * 1e6) / 1e6

export function serializeGroundTruth(d: GtDocument): string {
  const out: GtDocument = {
    ...d,
    formatVersion: GT_FORMAT_VERSION,
    events: [...d.events].sort((a, b) => a.timeSec - b.timeSec).map((e) => ({ ...e, timeSec: r6(e.timeSec) })),
    jointFrames: [...d.jointFrames]
      .sort((a, b) => a.timeSec - b.timeSec)
      .map((f) => ({
        timeSec: r6(f.timeSec),
        tag: f.tag,
        joints: Object.fromEntries(
          GT_ALL_POINTS.filter((j) => f.joints[j]).map((j) => [j, { x: r6(f.joints[j]!.x), y: r6(f.joints[j]!.y), unsure: f.joints[j]!.unsure }]),
        ),
      })),
  }
  return JSON.stringify(out, null, 1)
}
