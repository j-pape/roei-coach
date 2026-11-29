export interface Pt {
  x: number
  y: number
}

const RAD2DEG = 180 / Math.PI

/** Hoek in graden (0..180) in punt b tussen de lijnen b→a en b→c. null bij nul-lengte. */
export function angleAt(a: Pt, b: Pt, c: Pt): number | null {
  const v1x = a.x - b.x
  const v1y = a.y - b.y
  const v2x = c.x - b.x
  const v2y = c.y - b.y
  const n1 = Math.hypot(v1x, v1y)
  const n2 = Math.hypot(v2x, v2y)
  if (n1 === 0 || n2 === 0) return null
  const cos = Math.max(-1, Math.min(1, (v1x * v2x + v1y * v2y) / (n1 * n2)))
  return Math.acos(cos) * RAD2DEG
}

/**
 * Romphelling in graden ten opzichte van verticaal: hoek van de vector heup→schouder
 * met "recht omhoog" (beeld-y wijst naar beneden). Positief = schouder ligt in
 * `direction` (naar de voeten) ten opzichte van de heup, dus voorover.
 */
export function inclinationFromVertical(hip: Pt, shoulder: Pt, direction: 1 | -1): number | null {
  const dx = shoulder.x - hip.x
  const dy = hip.y - shoulder.y // omhoog positief
  if (dx === 0 && dy === 0) return null
  return Math.atan2(direction * dx, dy) * RAD2DEG
}

export const dist = (a: Pt, b: Pt): number => Math.hypot(a.x - b.x, a.y - b.y)

/**
 * Schuivend gemiddelde (boxcar, tijdvenster `windowSec` gecentreerd) op ongelijk verdeelde samples.
 * Met `edgeShift` (opgenomen video: de hele clip is bekend) schuift het venster aan de randen naar binnen in plaats van korter te worden:
 * zo middelt het altijd over een volledige haal en is de bootreferentie (heupgemiddelde) in de eerste en laatste ~1,2 s niet
 * vertekend door een onvolledige periode van de beenbeweging. Een live (causaal) gebruik zet dit uit.
 */
export function slidingMean(times: number[], values: number[], windowSec: number, edgeShift: boolean): number[] {
  const n = times.length
  const out: number[] = new Array(n)
  if (n === 0) return out
  const half = windowSec / 2
  const t0 = times[0]!
  const t1 = times[n - 1]!
  let a = 0
  let b = 0
  const pre = new Array<number>(n + 1)
  pre[0] = 0
  for (let i = 0; i < n; i++) pre[i + 1] = pre[i]! + values[i]!
  for (let k = 0; k < n; k++) {
    let lo = times[k]! - half
    let hi = times[k]! + half
    if (edgeShift) {
      if (lo < t0) { lo = t0; hi = t0 + windowSec }
      if (hi > t1) { hi = t1; lo = Math.max(t0, t1 - windowSec) }
    }
    while (a < n - 1 && times[a]! < lo) a++
    if (b < k) b = k
    while (b + 1 < n && times[b + 1]! <= hi) b++
    // het venster bevat altijd minstens sample k (a <= k <= b); a kan door de verschuiving boven k uitkomen: terugzetten
    const aa = Math.min(a, k)
    out[k] = (pre[b + 1]! - pre[aa]!) / (b - aa + 1)
  }
  return out
}
