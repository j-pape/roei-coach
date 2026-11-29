// Piektijden en volgordecontroles (drive en recover) per slag op de coach-cycli. Gebruik: node eval/cycle-sequence.mjs <export.json> <groundtruth.json>
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf] = process.argv.slice(2)
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: doc.video.width, height: doc.video.height }, params).tracks[0]
const ser = core.segmentSeries(doc.frames, 0, tr.side, tr.direction, doc.video.width, doc.video.height, params.signals.minVisibility)
const cycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
const P = core.cycleProfiles(ser, cycles).filter((p) => p.valid)
const med = (a) => { const s = a.filter((x) => x !== null).sort((x, y) => x - y); return s.length ? Math.round(s[s.length >> 1]) : '–' }
const count = (k) => { const m = {}; for (const p of P) { const v = core.sequenceChecks(p)[k]; m[v] = (m[v] ?? 0) + 1 } return JSON.stringify(m) }
console.log(`${file.split('/').pop()}: ${P.length} slagen; drive-aandeel ${(P.reduce((a, p) => a + p.finishFrac, 0) / P.length * 100).toFixed(0)}%`)
console.log(`  piek drive (% drive) benen ${med(P.map((p) => p.peakDrivePct.legs))} rug ${med(P.map((p) => p.peakDrivePct.trunk))} armen ${med(P.map((p) => p.peakDrivePct.arms))}`)
console.log(`  piek recover (% recover) armen ${med(P.map((p) => p.peakRecoveryPct.arms))} rug ${med(P.map((p) => p.peakRecoveryPct.trunk))} benen ${med(P.map((p) => p.peakRecoveryPct.legs))}`)
console.log(`  controle drive ${count('drive')}  recover ${count('recovery')}`)
