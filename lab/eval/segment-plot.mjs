// SVG met de relatieve segmentposities (benen = heup t.o.v. boot, rug = schouder-heup, armen = pols-schouder) over de coach-drives,
// in romplengtes, positief = richting van de drive. Gebruik: node eval/segment-plot.mjs <export.json> <groundtruth.json> <uitvoer.svg>
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf, out] = process.argv.slice(2)
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const W = doc.video.width, H = doc.video.height
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: W, height: H }, params).tracks[0]
const sgn = -tr.direction
const ix = tr.side === 'left' ? { sh: 11, wr: 15, hp: 23 } : { sh: 12, wr: 16, hp: 24 }
const gate = core.wristPlausible(doc.frames, 0, tr.side, W, H, params.signals.minVisibility)
const ser = core.segmentSeries(doc.frames, 0, tr.side, tr.direction, W, H, params.signals.minVisibility)
const T = ser.torsoPx
const hips = doc.frames.map((f) => (f.persons[0] && f.persons[0].smoothed[ix.hp][3] > 0.5 ? { t: f.timeSec, x: f.persons[0].smoothed[ix.hp][0] * W } : null)).filter(Boolean)
const R = (t) => { const s = hips.filter((h) => Math.abs(h.t - t) <= 1.2); return s.reduce((a, b) => a + b.x, 0) / s.length }
const drives = core.drivesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec)).slice(1, 4)
const colors = { legs: '#2563eb', trunk: '#f59e0b', arms: '#dc2626' }
const w = 330, h = 220, pad = 36
let svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${w * drives.length + 20}" height="${h + 40}" font-family="sans-serif" font-size="11"><rect width="100%" height="100%" fill="white"/>`
drives.forEach((d, k) => {
  const ox = 10 + k * w
  const pts = { legs: [], trunk: [], arms: [] }
  let first = {}
  for (let ph = -30; ph <= 130; ph += 2.5) {
    const t = d.catchSec + ((d.finishSec - d.catchSec) * ph) / 100
    let bi = 0; doc.frames.forEach((f, i) => { if (Math.abs(f.timeSec - t) < Math.abs(doc.frames[bi].timeSec - t)) bi = i })
    const p = doc.frames[bi].persons[0]?.smoothed; if (!p) continue
    const g = (q) => p[q][0] * W
    const v = { legs: (sgn * (g(ix.hp) - R(doc.frames[bi].timeSec))) / T, trunk: (sgn * (g(ix.sh) - g(ix.hp))) / T, arms: gate[bi] ? (sgn * (g(ix.wr) - g(ix.sh))) / T : null }
    for (const s of ['legs', 'trunk', 'arms']) { if (v[s] === null) continue; if (first[s] === undefined) first[s] = v[s]; pts[s].push([ph, v[s] - first[s]]) }
  }
  const X = (ph) => ox + pad + ((ph + 30) / 160) * (w - pad - 10)
  const Y = (v) => 20 + (h - 40) * (1 - (v + 1.2) / 2.8)
  svg += `<text x="${ox + pad}" y="14">drive ${k + 1}: ${d.catchSec.toFixed(2)}-${d.finishSec.toFixed(2)} s</text>`
  svg += `<rect x="${X(0)}" y="20" width="${X(100) - X(0)}" height="${h - 40}" fill="#f3f4f6"/>`
  svg += `<line x1="${ox + pad}" x2="${ox + w - 10}" y1="${Y(0)}" y2="${Y(0)}" stroke="#999"/>`
  for (const s of ['legs', 'trunk', 'arms']) svg += `<polyline fill="none" stroke="${colors[s]}" stroke-width="2" points="${pts[s].map(([a, b]) => `${X(a).toFixed(1)},${Y(b).toFixed(1)}`).join(' ')}"/>`
  for (const ph of [0, 50, 100]) svg += `<text x="${X(ph) - 8}" y="${h - 6}">${ph}%</text>`
})
svg += `<text x="10" y="${h + 30}" fill="#2563eb">benen (heup t.o.v. boot)</text><text x="180" y="${h + 30}" fill="#f59e0b">rug (schouder-heup)</text><text x="320" y="${h + 30}" fill="#dc2626">armen (pols-schouder; poort: sprong / onder knie)</text><text x="640" y="${h + 30}" fill="#555">y: romplengtes, relatief aan het begin van het venster; + = drive-richting; grijs = drive (catch-finish, coach)</text></svg>`
writeFileSync(out, svg)
console.log('geschreven', out)
