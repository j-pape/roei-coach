// Samenvatting van een drone-resultaat (JSON uit eval/drone-run.mjs) voor de lab-UI: catch/finish/arc per riem, SPM, koers.
export interface DroneJsonOar { seat: number; side: 1 | -1; angleDeg: (number | null)[]; strokes: { tCatch: number; tFinish: number; catchDeg: number; finishDeg: number; arcDeg: number }[] }
export interface DroneJson {
  id?: string; fps: number; spm: number | null; oars: DroneJsonOar[]; heading?: { sdDeg: number; p2pDeg: number } | null
  precheck?: { level: 'ok' | 'onzeker' | 'ploeg'; reasons: string[] }
}

export interface OarRow { seat: number; sideLabel: string; strokes: number; catchDeg: number | null; finishDeg: number | null; arcDeg: number | null }

const mean = (a: number[]) => (a.length ? a.reduce((x, y) => x + y, 0) / a.length : null)

export function oarRows(d: DroneJson): OarRow[] {
  return d.oars.map((o) => ({
    seat: o.seat + 1, sideLabel: o.side === 1 ? 'stuurboord' : 'bakboord', strokes: o.strokes.length,
    catchDeg: mean(o.strokes.map((s) => s.catchDeg)), finishDeg: mean(o.strokes.map((s) => s.finishDeg)), arcDeg: mean(o.strokes.map((s) => s.arcDeg)),
  }))
}

/** Pad voor een SVG-polyline van een hoekreeks (null = onderbroken); x in 0..w, y in 0..h bij hoeken -90..+90. */
export function anglePath(angle: (number | null)[], w: number, h: number, maxPoints = 1200): string {
  const step = Math.max(1, Math.floor(angle.length / maxPoints))
  let d = '', pen = false
  for (let i = 0; i < angle.length; i += step) {
    const a = angle[i]
    if (a === null || a === undefined) { pen = false; continue }
    d += `${pen ? 'L' : 'M'}${((i / (angle.length - 1)) * w).toFixed(1)},${(h - ((a + 90) / 180) * h).toFixed(1)}`
    pen = true
  }
  return d
}
