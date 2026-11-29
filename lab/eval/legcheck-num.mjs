// Afstand van het beperkte beenmodel (knie, voet) en de gemeten knie/enkel tot onze handmatig aangeklikte punten (ook onzekere),
// in romplengtes. Gebruik: node eval/legcheck-num.mjs <export.json> <groundtruth.json> [--noboat]
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf] = process.argv.slice(2)
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const W = doc.video.width, H = doc.video.height
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: W, height: H }, params).tracks[0]
const noBoat = process.argv.includes('--noboat')
const boat = noBoat ? null : core.buildBoatFrame(doc.frames, 0, tr.side, W, H, params.boat)
const cyc = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec)
console.log(`bootkader: ${boat ? boat.source : 'geen (heupgemiddelde)'}`)
const lm = core.legModel(doc.frames, 0, tr.side, W, H, params.signals.minVisibility, undefined, cyc, boat)
const ix = tr.side === 'left' ? { kn: 25, an: 27 } : { kn: 26, an: 28 }
const rows = { knIK: [], anIK: [], knDet: [], anDet: [] }
for (const g of gt.jointFrames) {
  if (!g.joints.hip || !g.joints.shoulder) continue
  const T = Math.hypot((g.joints.shoulder.x - g.joints.hip.x) * W, (g.joints.shoulder.y - g.joints.hip.y) * H)
  let bi = 0; doc.frames.forEach((f, i) => { if (Math.abs(f.timeSec - g.timeSec) < Math.abs(doc.frames[bi].timeSec - g.timeSec)) bi = i })
  const p = doc.frames[bi].persons[0]?.smoothed
  const d = (a, b) => Math.hypot(a.x - b.x * W, a.y - b.y * H) / T
  const ank = g.joints.ankle ?? g.joints.foot
  if (g.joints.knee && lm.knee[bi]) rows.knIK.push(d(lm.knee[bi], g.joints.knee))
  if (ank && lm.foot[bi]) rows.anIK.push(d(lm.foot[bi], ank))
  if (p && g.joints.knee) rows.knDet.push(d({ x: p[ix.kn][0] * W, y: p[ix.kn][1] * H }, g.joints.knee))
  if (p && ank) rows.anDet.push(d({ x: p[ix.an][0] * W, y: p[ix.an][1] * H }, ank))
}
const f = (a) => (a.length ? `n=${a.length} mediaan ${[...a].sort((x, y) => x - y)[a.length >> 1].toFixed(2)} T, <=0,2 T: ${Math.round((100 * a.filter((x) => x <= 0.2).length) / a.length)}%, <=0,5 T: ${Math.round((100 * a.filter((x) => x <= 0.5).length) / a.length)}%` : 'n=0')
console.log(`knie IK: ${f(rows.knIK)}\nvoet IK: ${f(rows.anIK)}\nknie gemeten: ${f(rows.knDet)}\nenkel gemeten: ${f(rows.anDet)}`)
