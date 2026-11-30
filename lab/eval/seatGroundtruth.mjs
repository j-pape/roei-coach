// Ground truth per plaats (seat) in een ploeg. Slag: <id>.json; andere plaatsen: <id>-<plaats>.json (bijv. J06-boeg.json).
// Gebruik: import { loadSeatGroundtruth } from './seatGroundtruth.mjs'; loadSeatGroundtruth(gtDir, 'J06', 'boeg')
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

export const SEATS = ['slag', '2', '3', '4', '5', '6', '7', '8', 'boeg']

/** Ontbrekend of leeg = slag; een onbekende plaats is een fout. */
export function normalizeSeat(seat) {
  if (seat === undefined || seat === null || seat === '') return 'slag'
  if (!SEATS.includes(String(seat))) throw new Error(`Onbekende plaats "${seat}"`)
  return String(seat)
}

/** Een ground-truthdocument telt als slag als `seat` ontbreekt of 'slag' is. */
export const isSlagDoc = (doc) => normalizeSeat(doc?.seat) === 'slag'

export const seatFileName = (id, seat = 'slag') => {
  const s = normalizeSeat(seat)
  return s === 'slag' ? `${id}.json` : `${id}-${s}.json`
}

/** Pad naar het bestand van deze plaats, of null als het niet bestaat. */
export function seatGroundtruthPath(gtDir, id, seat = 'slag') {
  const p = join(gtDir, seatFileName(id, seat))
  return existsSync(p) ? p : null
}

/** Leest het ground-truthdocument van een plaats; null als het bestand ontbreekt. */
export function loadSeatGroundtruth(gtDir, id, seat = 'slag') {
  const p = seatGroundtruthPath(gtDir, id, seat)
  return p ? JSON.parse(readFileSync(p, 'utf8')) : null
}
