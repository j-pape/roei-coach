// Drone-modus (fase 5b, bovenaanzicht): types. Pure TypeScript, geen DOM.
// Conventies (zie docs/fase-5b-drone.md):
//  - Beeldcoördinaten: x naar rechts, y naar beneden, pixels.
//  - Bootkader: v = langs de boot naar de BOEG (positief), u = naar stuurboord (rechts, kijkend naar de boeg).
//  - Riemhoek: Kleshnev-conventie, 0 graden = loodrecht op de boot, POSITIEF = blad naar het ACHTER (richting stuurplaats),
//    NEGATIEF = blad naar de boeg. Catch = meest negatieve hoek (naar voren), finish = meest positieve hoek (naar achteren).

export interface Vec2 { x: number; y: number }

/** Stuurboord = rechts kijkend naar de boeg (+1), bakboord = links (-1). */
export type OarSide = 1 | -1

export interface GrayFrame { w: number; h: number; data: Uint8Array }

/** Positie en richting van de boot in één frame. */
export interface BoatPose {
  cx: number
  cy: number
  /** Richting naar de boeg in beeld, radialen (atan2(dy, dx), y omlaag). */
  axisRad: number
  /** Lengte van de romp in beeldpixels (gemeten langs de as). */
  lengthPx: number
  widthPx: number
  /** 0..1, hoe zeker de rompdetectie is. */
  quality: number
  /** Mediane helderheid van de rompdelen boven het lokale gemiddelde (grijswaarden); laag = waarschijnlijk geen romp. */
  contrast: number
}

export interface OarSample {
  /** Hoek in graden (Kleshnev), null als niet gemeten. */
  angleDeg: number | null
  /** Ruwe lijnscore (contrast), voor betrouwbaarheid. */
  score: number
  /** Bladcontrast aan de buitenkant van de riem (blad boven water = hoog). */
  blade: number
}

export interface OarTrack {
  seat: number
  side: OarSide
  /** Pivot (dol) in bootkader, in pixels t.o.v. rompmidden. */
  pivotU: number
  pivotV: number
  angleDeg: (number | null)[]
  score: number[]
  blade: number[]
}

export interface OarStroke {
  tCatch: number
  tFinish: number
  /** Meest negatieve hoek (naar voren). */
  catchDeg: number
  finishDeg: number
  /** finish - catch (graden). */
  arcDeg: number
  /** Tijd tot de volgende catch (s), null bij de laatste haal. */
  periodSec: number | null
}

export interface DroneConfig {
  /** Aantal roeiers (zitplaatsen met riemen). */
  seats: number
  /** 'scull' = twee riemen per plaats, 'sweep' = één riem per plaats (wisselend stuur-/bakboord). */
  rig: 'scull' | 'sweep'
  /** Romplengte in meters (voor schaal): 1x 8.2, 2x 10.0, 4x 12.8, 8+ 17.2. */
  hullLengthM: number
}

export const BOAT_PRESETS: Record<string, DroneConfig> = {
  '1x': { seats: 1, rig: 'scull', hullLengthM: 8.2 },
  '2x': { seats: 2, rig: 'scull', hullLengthM: 10.0 },
  '4x': { seats: 4, rig: 'scull', hullLengthM: 12.8 },
  '4-': { seats: 4, rig: 'sweep', hullLengthM: 12.7 },
  '8+': { seats: 8, rig: 'sweep', hullLengthM: 17.2 },
}
