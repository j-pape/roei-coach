// Plaats (seat) van de geannoteerde roeier in een ploeg. Zonder `seat` in een bestand of opslag = slag.
// Zuiver (geen Vue, geen DOM), zodat de sleutel- en bestandsnaamregels getest kunnen worden.

/** Volgorde zoals getoond in de keuzelijst: slag, 2 .. 8, boeg. */
export const SEATS = ['slag', '2', '3', '4', '5', '6', '7', '8', 'boeg'] as const
export type Seat = (typeof SEATS)[number]
export const DEFAULT_SEAT: Seat = 'slag'
/** Referentieplaats: "de slag is de waarheid"; zijn markeringen worden bij andere plaatsen als referentie getoond. */
export const REFERENCE_SEAT: Seat = 'slag'

export const isSeat = (x: unknown): x is Seat => typeof x === 'string' && (SEATS as readonly string[]).includes(x)

/** Ontbrekend of leeg = slag (oudere bestanden); een onbekende waarde is een fout, zodat niets stil als slag wordt opgeslagen. */
export function parseSeat(x: unknown): Seat {
  if (x === undefined || x === null || x === '') return DEFAULT_SEAT
  if (isSeat(x)) return x
  throw new Error(`Onbekende plaats "${String(x)}"`)
}

/** Voor bestandsnamen en opslagsleutels: leeg voor slag, anders `.<plaats>`. */
export const seatSuffix = (seat: Seat): string => (seat === DEFAULT_SEAT ? '' : `.${seat}`)

/** `VID_x.mp4` + boeg -> `VID_x.boeg.groundtruth.json`; slag blijft `VID_x.groundtruth.json`. */
export const gtExportName = (videoFileName: string, seat: Seat): string =>
  `${videoFileName.replace(/\.[^.]+$/, '')}${seatSuffix(seat)}.groundtruth.json`

/** Eerstvolgende (dir=1) of voorgaande (dir=-1) tijd uit `times` strikt voorbij `t` (met marge `eps`), of null. */
export function adjacentTime(times: readonly number[], t: number, dir: 1 | -1, eps: number): number | null {
  const sorted = [...times].sort((a, b) => a - b)
  if (dir === 1) return sorted.find((x) => x > t + eps) ?? null
  for (let i = sorted.length - 1; i >= 0; i--) if (sorted[i]! < t - eps) return sorted[i]!
  return null
}

export interface RefMarks {
  catches: number[]
  finishes: number[]
  source: 'autosave' | 'bestand' | 'none'
}
export const NO_REF: RefMarks = { catches: [], finishes: [], source: 'none' }

interface EventLike { type: 'catch' | 'finish'; timeSec: number }
const split = (ev: readonly EventLike[], source: RefMarks['source']): RefMarks => ({
  catches: ev.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b),
  finishes: ev.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b),
  source,
})

/** Referentiemarkeringen van de slag: eerst het eigen opgeslagen werk (als er markeringen zijn), anders het ground-truthbestand. */
export function pickReference(savedSlag: readonly EventLike[] | null, bundledSlag: readonly EventLike[] | null): RefMarks {
  if (savedSlag && savedSlag.length > 0) return split(savedSlag, 'autosave')
  if (bundledSlag && bundledSlag.length > 0) return split(bundledSlag, 'bestand')
  return NO_REF
}
