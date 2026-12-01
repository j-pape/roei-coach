// Identiteit en PCK van een ploeg-export van de app (`--es debug_crew`, export/<naam>-crew.json): detectie per plaats, sprongen, volgorde (wisselingen) en
// PCK@0,2 T voor schouder en heup tegen de ontwikkelaar-annotaties per plaats; naast de enkelvoudige export (`--single <export.json>`) als referentie voor de slag.
// Gebruik: node eval/crew-identity.mjs <crew.json> [--single <single.json>] [--clip J06]   Plaatsen: 0 = slag, 1 = boeg (of '2' ...).
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { loadSeatGroundtruth } from './seatGroundtruth.mjs'
const args = process.argv.slice(2)
const d = JSON.parse(readFileSync(args[0], 'utf8'))
const arg = (k) => (args.includes(k) ? args[args.indexOf(k) + 1] : null)
const clip = arg('--clip') ?? 'J06'
const seatNames = ['slag', 'boeg']
const W = d.video.width, H = d.video.height
const hip = (f) => (f.p.length ? { x: f.p[24 * 3] * W, y: f.p[24 * 3 + 1] * H } : null)
const sh = (f) => (f.p.length ? { x: f.p[12 * 3] * W, y: f.p[12 * 3 + 1] * H } : null)
const near = (frames, t) => frames.reduce((a, f) => (Math.abs(f.t - t) < Math.abs(a.t - t) ? f : a), frames[0])
function pck(frames, gt) {
  let hit = 0, n = 0
  for (const jf of gt.jointFrames) {
    const f = near(frames, jf.timeSec)
    const T = jf.joints.shoulder && jf.joints.hip ? Math.hypot((jf.joints.shoulder.x - jf.joints.hip.x) * W, (jf.joints.shoulder.y - jf.joints.hip.y) * H) : 50
    for (const [j, p] of [['shoulder', sh(f)], ['hip', hip(f)]]) {
      const g = jf.joints[j]; if (!g || g.unsure) continue
      n++; if (p && Math.hypot(p.x - g.x * W, p.y - g.y * H) <= 0.2 * T) hit++
    }
  }
  return { hit, n }
}
const gtFor = (k) => loadSeatGroundtruth(join(import.meta.dirname, 'groundtruth'), clip, seatNames[k] ?? String(k + 1))
d.seats.forEach((s, k) => {
  const fr = s.frames
  const det = fr.filter((f) => f.p.length).length
  // sprongen: verplaatsing van de heup tussen opeenvolgende gedetecteerde beelden > 1,5 romplengte (T uit de schouder-heup-afstand)
  let jumps = 0, maxJ = 0, last = null
  for (const f of fr) {
    const h = hip(f), s2 = sh(f)
    if (!h) { continue }
    const T = Math.hypot(h.x - s2.x, h.y - s2.y)
    if (last && f.t - last.t < 0.5) { const j = Math.hypot(h.x - last.h.x, h.y - last.h.y) / T; maxJ = Math.max(maxJ, j); if (j > 1.5) jumps++ }
    last = { h, t: f.t }
  }
  const gt = gtFor(k)
  const p = gt ? pck(fr, gt) : null
  console.log(`plaats ${k} (${seatNames[k] ?? k}): detectie ${(100 * det / fr.length).toFixed(1)}% (${det}/${fr.length}), sprongen >1,5 T: ${jumps} (max ${maxJ.toFixed(2)} T), PCK schouder+heup ${p ? `${p.hit}/${p.n} = ${(100 * p.hit / p.n).toFixed(0)}%` : 'geen annotaties'}`)
})
// volgorde: de slag (plaats 0) staat in beeld aan de kant van de voeten (richting) t.o.v. plaats 1; wisseling = omgekeerde volgorde of < 1 T afstand in een beeld waar beide gedetecteerd zijn
let swaps = 0, both = 0, close = 0
for (let i = 0; i < d.seats[0].frames.length; i++) {
  const a = d.seats[0].frames[i], b = d.seats[1]?.frames[i]
  if (!b || !a.p.length || !b.p.length) continue
  both++
  const T = Math.hypot(hip(a).x - sh(a).x, hip(a).y - sh(a).y)
  if (d.direction * (hip(a).x - hip(b).x) < 0) swaps++
  else if (Math.abs(hip(a).x - hip(b).x) < T) close++
}
console.log(`volgorde: ${both} beelden met beide plaatsen, omgekeerd (wisseling): ${swaps}, < 1 T uit elkaar: ${close}`)
if (arg('--single')) {
  const s = JSON.parse(readFileSync(arg('--single'), 'utf8'))
  const fr = s.frames.map((f) => ({ t: f.t, p: f.p }))
  const gt = gtFor(0)
  const p = pck(fr, gt)
  console.log(`enkelvoudig (slag): detectie ${(100 * fr.filter((f) => f.p.length).length / fr.length).toFixed(1)}%, PCK schouder+heup ${p.hit}/${p.n} = ${(100 * p.hit / p.n).toFixed(0)}%`)
}
