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
