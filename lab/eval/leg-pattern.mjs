// Controle van het verwachte beenpatroon (coach): bij de catch knie boven de voeten en onderbeen ongeveer verticaal; in de drive gaat de
// knie naar achteren (drive-richting) en omlaag; bij de finish zijn de benen ongeveer plat (kniehoek ~170-180 graden), knie laagst.
// Gebruik: node eval/leg-pattern.mjs <export.json> <groundtruth.json> [--no-catch]
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf] = process.argv.slice(2)
const useCatch = !process.argv.includes('--no-catch')
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const W = doc.video.width, H = doc.video.height
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: W, height: H }, params).tracks[0]
const cs = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), fs = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec)
const drives = core.drivesFromEvents(cs, fs)
const lm = core.legModel(doc.frames, 0, tr.side, W, H, params.signals.minVisibility, undefined, useCatch ? cs : [])
const ix = tr.side === 'left' ? { hp: 23, kn: 25, an: 27 } : { hp: 24, kn: 26, an: 28 }
const T = lm.torsoPx, sgn = -tr.direction
const at = (t) => { let b = 0; doc.frames.forEach((f, i) => { if (Math.abs(f.timeSec - t) < Math.abs(doc.frames[b].timeSec - t)) b = i }); return b }
const med = (a) => { const s = a.filter((x) => x !== null && Number.isFinite(x)).sort((x, y) => x - y); return s.length ? s[s.length >> 1] : null }
const f = (v, d = 2) => (v === null ? '–' : v.toFixed(d))
const px = (i, k) => { const p = doc.frames[i].persons[0]?.smoothed; return p && p[k][3] > params.signals.minVisibility ? { x: p[k][0] * W, y: p[k][1] * H } : null }
const variants = {
  IK: (i) => ({ hip: px(i, ix.hp), knee: lm.knee[i], foot: lm.foot[i] }),
  gemeten: (i) => ({ hip: px(i, ix.hp), knee: px(i, ix.kn), foot: px(i, ix.an) }),
}
console.log(`${file.split('/').pop()}: anker ${JSON.stringify(lm.anchorInfo, (k, v) => (typeof v === 'number' ? Math.round(v * 100) / 100 : v))}; dij ${f(lm.thighT)} T, onderbeen ${f(lm.shankT)} T`)
console.log('| variant | onderbeen t.o.v. verticaal bij catch (graden) | knie Δx catch→finish (T, + = drive-richting) | knie Δy (T, + = omlaag) | kniehoek bij finish (graden) | fase van laagste knie (% drive) | drives |')
console.log('|---|---|---|---|---|---|---|')
for (const [name, get] of Object.entries(variants)) {
  const sh = [], dx = [], dy = [], ang = [], low = []
  for (const d of drives) {
    const ic = at(d.catchSec), ifn = at(d.finishSec)
    const c = get(ic), e = get(ifn)
    if (c.knee && c.foot) sh.push((Math.atan2(c.foot.x - c.knee.x, c.foot.y - c.knee.y) * 180) / Math.PI * 1) // 0 = recht omlaag
    if (c.knee && e.knee) { dx.push((sgn * (e.knee.x - c.knee.x)) / T); dy.push((e.knee.y - c.knee.y) / T) }
    if (e.hip && e.knee && e.foot) ang.push(core.angleAt(e.hip, e.knee, e.foot))
    let best = null, bp = null
    for (let ph = 0; ph <= 100; ph += 5) { const g = get(at(d.catchSec + ((d.finishSec - d.catchSec) * ph) / 100)); if (g.knee && (best === null || g.knee.y > best)) { best = g.knee.y; bp = ph } }
    if (bp !== null) low.push(bp)
  }
  console.log(`| ${name} | ${f(med(sh.map(Math.abs)), 0)} | ${f(med(dx))} | ${f(med(dy))} | ${f(med(ang), 0)} | ${f(med(low), 0)} | ${sh.length}/${drives.length} |`)
}
