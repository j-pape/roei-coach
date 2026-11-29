// Diagnose van het voetanker (fase 1e.7): heup-voet-afstand, ankerbeweging in bootcoördinaten en bootframe-bron per clip.
// Gebruik: node eval/legs-anchor.mjs <export.json> <groundtruth.json> [--csv pad] [--old]   (vereist `npm run build:analysis`)
// --old: gedrag van voor fase 1e.7 (geen grenzen voor de heup-voet-afstand, geen ankerlimiet, geen terugval).
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf] = process.argv.slice(2)
const csv = process.argv.includes('--csv') ? process.argv[process.argv.indexOf('--csv') + 1] : null
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const W = doc.video.width, H = doc.video.height
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: W, height: H }, params).tracks[0]
const q = (a, f) => { const s = a.filter((x) => x !== null && Number.isFinite(x)).sort((x, y) => x - y); return s.length ? s[Math.floor((s.length - 1) * f)] : null }
const f2 = (v) => (v === null || v === undefined ? '–' : v.toFixed(2))
const cyc = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec)
const fin = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec)
const cycles = core.cyclesFromEvents(cyc, fin)
const boat = core.buildBoatFrame(doc.frames, 0, tr.side, W, H, params.boat)
const OLD = { ...core.DEFAULT_LEG_PARAMS, minReachFrac: 0, maxReachFactor: 1e9, anchorRateTPerSec: 1e9, strokeMaxViolation: 1e9 }
const legP = process.argv.includes('--old') ? OLD : undefined
const lm = core.legModel(doc.frames, 0, tr.side, W, H, params.signals.minVisibility, legP, cyc, boat)
const T = lm.torsoPx
const idx = tr.side === 'left' ? { hip: 23, knee: 25, ankle: 27 } : { hip: 24, knee: 26, ankle: 28 }
const times = doc.frames.map((f) => f.timeSec)
const rows = []
doc.frames.forEach((f, i) => {
  const p = f.persons[0]?.smoothed
  if (!p || !lm.foot[i]) return
  const hip = { x: p[idx.hip][0] * W, y: p[idx.hip][1] * H }
  const foot = lm.foot[i]
  const off = boat.offset[i]
  const rel = lm.footRel?.[i] ?? { x: (foot.x - off.x) / T, y: (foot.y - off.y) / T }
  rows.push({ i, t: f.timeSec, hf: Math.hypot(foot.x - hip.x, foot.y - hip.y) / T, ax: rel.x, ay: rel.y, lref: lm.ref?.[i] ?? 'hull', src: boat.estimate[i].source,  conf: boat.estimate[i].confidence, meas: boat.measured[i], ankVis: p[idx.ankle][3], ank: { x: p[idx.ankle][0] * W, y: p[idx.ankle][1] * H }, hip })
})
const L = (lm.thighT ?? 0) + (lm.shankT ?? 0)
const Lq = (q) => q
console.log(`${file.split('/').slice(-3).join('/')}: bron ${boat.source}, dekking ${(boat.coverage * 100).toFixed(0)}%, T=${T.toFixed(0)} px, dij ${f2(lm.thighT)} T, scheen ${f2(lm.shankT)} T (som ${f2(L)}), anker ${lm.anchorInfo.used}, verschil enkels/catch ${f2(lm.anchorInfo.disagreementT)} T`)
const hf = rows.map((r) => r.hf)
console.log(`  heup-voet-afstand (T): min ${f2(q(hf, 0))} p5 ${f2(q(hf, 0.05))} med ${f2(q(hf, 0.5))} p95 ${f2(q(hf, 0.95))} max ${f2(q(hf, 1))}; frames < 0,5*L: ${rows.filter((r) => r.hf < 0.5 * L).length}/${rows.length}; > L: ${rows.filter((r) => r.hf > L).length}`)
// ankerbeweging in bootcoördinaten: afstand tot de mediaan over de hele clip, en stap per seconde
const mx = q(rows.map((r) => r.ax), 0.5), my = q(rows.map((r) => r.ay), 0.5)
const dev = rows.map((r) => Math.hypot(r.ax - mx, r.ay - my))
console.log(`  anker t.o.v. clipmediaan (T): p50 ${f2(q(dev, 0.5))} p95 ${f2(q(dev, 0.95))} max ${f2(q(dev, 1))}`)
// verschuiving per haal: max-min binnen elke slag (catch -> volgende catch)
const per = cycles.filter((c) => c.nextCatchSec - c.catchSec <= 4).map((c) => { const r = rows.filter((x) => x.t >= c.catchSec && x.t < c.nextCatchSec); if (r.length < 5) return null; const xs = r.map((x) => x.ax), ys = r.map((x) => x.ay); return Math.hypot(Math.max(...xs) - Math.min(...xs), Math.max(...ys) - Math.min(...ys)) })
console.log(`  anker-verschuiving per haal (T): ${per.map(f2).join(' ')}  max ${f2(q(per, 1))} p95 ${f2(q(per, 0.95))}`)
const kneeAng = (r) => { const k = lm.knee[r.i]; const a = { x: r.hip.x - k.x, y: r.hip.y - k.y }, b = { x: lm.foot[r.i].x - k.x, y: lm.foot[r.i].y - k.y }; return (Math.acos(Math.max(-1, Math.min(1, (a.x * b.x + a.y * b.y) / (Math.hypot(a.x, a.y) * Math.hypot(b.x, b.y) || 1)))) * 180) / Math.PI }
const at = (t) => rows.reduce((b, r) => (Math.abs(r.t - t) < Math.abs(b.t - t) ? r : b), rows[0])
const catchK = cycles.map((c) => kneeAng(at(c.catchSec))), finK = cycles.map((c) => kneeAng(at(c.finishSec)))
const catchHF = cycles.map((c) => at(c.catchSec).hf), finHF = cycles.map((c) => at(c.finishSec).hf)
console.log(`  kniehoek catch med ${f2(q(catchK, 0.5))} [${f2(q(catchK, 0))}-${f2(q(catchK, 1))}]; finish med ${f2(q(finK, 0.5))} [${f2(q(finK, 0))}-${f2(q(finK, 1))}]`)
console.log(`  heup-voet catch (T) ${catchHF.map(f2).join(' ')}; finish ${finHF.map(f2).join(' ')}`)
const srcs = {}; rows.forEach((r) => { srcs[r.src] = (srcs[r.src] ?? 0) + 1 }); console.log(`  bootbron per frame: ${JSON.stringify(srcs)}; gem. conf ${f2(rows.reduce((a, r) => a + r.conf, 0) / rows.length)}`)
const lr = {}; rows.forEach((r) => { lr[r.lref] = (lr[r.lref] ?? 0) + 1 }); console.log(`  voetreferentie per frame: ${JSON.stringify(lr)}; vastgeklemd ${(100 * (lm.clampedFraction ?? 0)).toFixed(0)}%; hf/L: ${f2(Math.min(...hf) / L)}..${f2(Math.max(...hf) / L)}`)
if (lm.strokes?.length) console.log('  slagen: ' + lm.strokes.map((s) => `${s.source === 'hull' ? 'H' : 'M'}${s.uncertain ? '?' : ''}`).join(' '))
const ap = core.assessedProfiles(doc.frames, 0, tr.side, tr.direction, W, H, params.signals.minVisibility, cycles, params.boat, undefined, legP).profiles.filter((p) => p.valid)
const ord = {}; ap.forEach((p) => { const v = core.sequenceChecks(p).drive; ord[v] = (ord[v] ?? 0) + 1 })
console.log(`  slagen ${ap.length}, betrouwbaar ${ap.filter((p) => p.quality?.reliable).length}, voeten op terugval ${ap.filter((p) => p.quality?.legs?.source === 'hipMean').length}, voeten onzeker ${ap.filter((p) => p.quality?.legs?.uncertain).length}; drive-volgorde ${JSON.stringify(ord)}`)
if (csv) writeFileSync(csv, 't,hf,ax,ay,src,conf,meas,ankVis\n' + rows.map((r) => [r.t.toFixed(3), r.hf.toFixed(3), r.ax.toFixed(3), r.ay.toFixed(3), r.src, r.conf.toFixed(2), r.meas ? 1 : 0, r.ankVis.toFixed(2)].join(',')).join('\n'))
