// Meetkunde voor het bovenaanzicht: beeld <-> bootkader en riemhoek (Kleshnev: 0 = loodrecht, positief = naar achteren).
import type { BoatPose, OarSide, Vec2 } from './types'

const DEG = 180 / Math.PI

/** Normaliseer een hoek naar (-180, 180]. */
export function wrap180(d: number): number {
  let x = d % 360
  if (x > 180) x -= 360
  if (x <= -180) x += 360
  return x
}

/** Beeldpunt -> bootkader (u = stuurboord, v = boeg), pixels t.o.v. het rompmidden. */
export function toBoat(p: Vec2, pose: Pick<BoatPose, 'cx' | 'cy' | 'axisRad'>): Vec2 {
  const dx = p.x - pose.cx, dy = p.y - pose.cy
  const c = Math.cos(pose.axisRad), s = Math.sin(pose.axisRad)
  // boegrichting b = (c, s); stuurboord = b gedraaid +90 graden in beeld (y omlaag) = (-s, c)
  return { x: -s * dx + c * dy, y: c * dx + s * dy }
}

/** Bootkader (u, v) -> beeldpunt. */
export function fromBoat(q: Vec2, pose: Pick<BoatPose, 'cx' | 'cy' | 'axisRad'>): Vec2 {
  const c = Math.cos(pose.axisRad), s = Math.sin(pose.axisRad)
  return { x: pose.cx - s * q.x + c * q.y, y: pose.cy + c * q.x + s * q.y }
}

/** Eenheidsvector in beeld van de riem bij hoek `deg` (Kleshnev) voor de gegeven kant, gegeven de boegrichting. */
export function oarDirectionImage(deg: number, side: OarSide, axisRad: number): Vec2 {
  const a = deg / DEG
  // bootkader: uitwaarts = side * cos(a) in u, naar achteren = -sin(a) in v
  const du = side * Math.cos(a), dv = -Math.sin(a)
  const c = Math.cos(axisRad), s = Math.sin(axisRad)
  return { x: -s * du + c * dv, y: c * du + s * dv }
}

/** Riemhoek (graden, Kleshnev) uit een richtingsvector in beeld (van dol naar bladpunt). */
export function oarAngleDeg(dirImage: Vec2, side: OarSide, axisRad: number): number {
  const c = Math.cos(axisRad), s = Math.sin(axisRad)
  const du = -s * dirImage.x + c * dirImage.y
  const dv = c * dirImage.x + s * dirImage.y
  return Math.atan2(-dv, side * du) * DEG
}

/** Riemhoek uit dol en bladpunt in beeld. */
export function oarAngleFromPoints(pivot: Vec2, tip: Vec2, side: OarSide, axisRad: number): number {
  return oarAngleDeg({ x: tip.x - pivot.x, y: tip.y - pivot.y }, side, axisRad)
}

/** Oriënteer een ongetekende as (mod pi) naar de boeg: kies de variant die het dichtst bij `bowHint` ligt. */
export function orientAxis(axisMod: number, bowHintRad: number): number {
  const d = Math.abs(wrap180((axisMod - bowHintRad) * DEG))
  return d <= 90 ? axisMod : axisMod + Math.PI
}

/** Koers/heading in graden (0 = beeld omhoog, positief = met de klok mee) uit een boegrichting in beeld. */
export function headingDeg(axisRad: number): number {
  return wrap180(axisRad * DEG + 90)
}
