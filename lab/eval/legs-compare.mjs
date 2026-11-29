// Voor/na-vergelijking van het beperkte beenmodel op de exports van de coach-clips.
// Gebruik: node eval/legs-compare.mjs <map|bestand> [...]  (vereist `npm run build:analysis`)
import { readFileSync, readdirSync, statSync } from 'node:fs'
import { basename, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { pool, scoreInputs } from './score.mjs'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const inputs = process.argv.slice(2).map((p) => resolve(p))
const files = []
for (const i of inputs) statSync(i).isDirectory() ? readdirSync(i).filter((f) => f.endsWith('.roei.json')).forEach((f) => files.push(join(i, f))) : files.push(i)
const med = (a) => { const s = a.filter((x) => x !== null && Number.isFinite(x)).sort((x, y) => x - y); return s.length ? s[s.length >> 1] : null }
const f2 = (v, d = 2) => (v === null || v === undefined ? '–' : v.toFixed(d))
const wanted = /^(J03|J06|J07|n03|n06|n07)-/

const L = ['# Beperkt beenmodel: voor/na', '']
L.push('Knie-jitter = mediaan van |tweede verschil| van de kniehoek (graden per frame²) op frames met alle punten, dus zonder echte beweging mee te tellen; "benen-ruwheid" = mediaan |tweede verschil| van de benensnelheidscurve binnen de coach-drives (rompl./s per frame²); referentie "foot" = gemeten voetpunt, "anchor" = vast voetpunt (heup gemiddeld over een haal + constante afstand).', '')
L.push('| bestand | kniehoek-jitter gemeten | kniehoek-jitter beperkt | benen-ruwheid foot | benen-ruwheid anchor | beperkte knie: IK-bereikbaar % |', '|---|---|---|---|---|---|')
for (const file of files) {
  const name = basename(file)
  if (!wanted.test(name)) continue
  const doc = JSON.parse(readFileSync(file, 'utf8'))
  const W = doc.video.width, H = doc.video.height
  const params = core.withDefaults(doc.analysis.params)
  const d = core.derive(doc.frames, { width: W, height: H }, params)
  const tr = d.tracks[0]
  if (!tr) continue
  const mv = params.signals.minVisibility
  const lm = core.legModel(doc.frames, tr.personIndex, tr.side, W, H, mv)
  const ix = tr.side === 'left' ? { sh: 11, hp: 23, kn: 25, an: 27 } : { sh: 12, hp: 24, kn: 26, an: 28 }
  const angDet = [], angIk = []
  doc.frames.forEach((fr, i) => {
    const p = fr.persons[0]?.smoothed
    if (!p || p[ix.hp][3] < mv || p[ix.kn][3] < mv || p[ix.an][3] < mv) { angDet.push(null); angIk.push(null); return }
    const hp = { x: p[ix.hp][0] * W, y: p[ix.hp][1] * H }, kn = { x: p[ix.kn][0] * W, y: p[ix.kn][1] * H }, an = { x: p[ix.an][0] * W, y: p[ix.an][1] * H }
    angDet.push(core.angleAt(hp, kn, an))
    angIk.push(lm.knee[i] && lm.foot[i] ? core.angleAt(hp, lm.knee[i], lm.foot[i]) : null)
  })
  const d2 = (a) => a.map((_, i) => (a[i - 1] != null && a[i] != null && a[i + 1] != null ? Math.abs(a[i + 1] - 2 * a[i] + a[i - 1]) : null))
  // benen-ruwheid binnen drives (ground truth als die er is)
  let gt = null
  try { gt = JSON.parse(readFileSync(join(import.meta.dirname, 'groundtruth', `${name.replace(/^n/, 'J').slice(0, 3)}.json`), 'utf8')) } catch { /* geen */ }
  const drives = gt ? core.drivesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec)) : d.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec }))
  const rough = (reference) => {
    const s = core.segmentSeries(doc.frames, tr.personIndex, tr.side, tr.direction, W, H, mv, { ...core.DEFAULT_SEGMENT_PARAMS, reference })
    const inDrive = s.legs.map((v, i) => (drives.some((dr) => s.times[i] >= dr.catchSec && s.times[i] <= dr.finishSec) ? v : null))
    return med(d2(inDrive))
  }
  const reach = lm.knee.filter(Boolean).length / Math.max(1, doc.frames.filter((f) => f.persons.length).length)
  L.push(`| ${name.replace('.roei.json', '')} | ${f2(med(d2(angDet)))} | ${f2(med(d2(angIk)))} | ${f2(rough('foot'), 3)} | ${f2(rough('hipMean'), 3)} | ${f2(100 * reach, 0)} |`)
}

// cyclusmethode: gemeten knie tegenover beperkt model
const gtDir = join(import.meta.dirname, 'groundtruth')
const rows = await scoreInputs(files.filter((f) => wanted.test(basename(f))), { gtDir, methods: ['cycle', 'cycle-ik'], calibrate: true })
L.push('', '## Cyclusmethode: gemeten knie ("cycle") tegenover beperkt beenmodel ("cycle-ik"), met per variant gekalibreerde catch-offset', '')
L.push(`Offsets: ${Object.entries(rows.calibratedOffsets ?? {}).map(([k, v]) => `${k} ${(v * 1000).toFixed(0)} ms`).join(', ')}`, '')
L.push('| clip | variant | recall % | extra % | SPM-fout | catch med / p90 ms (offset) | finish med / p90 ms (offset) |', '|---|---|---|---|---|---|---|')
for (const clip of ['J07', 'J06', 'J03']) for (const m of ['cycle', 'cycle+offset', 'cycle-ik', 'cycle-ik+offset']) {
  const items = rows.filter((r) => r.clip === clip && r.method === m)
  if (!items.length) continue
  const s = pool(items).strokes
  L.push(`| ${clip} | ${m} | ${f2(s.recall === null ? null : 100 * s.recall, 0)} | ${f2(s.extraFraction === null ? null : 100 * s.extraFraction, 0)} | ${f2(s.spmMedianAbsError, 2)} | ${f2(s.catch.medianAbs, 0)} / ${f2(s.catch.p90Abs, 0)} (${f2(s.catch.medianSigned, 0)}) | ${f2(s.finish.medianAbs, 0)} / ${f2(s.finish.p90Abs, 0)} (${f2(s.finish.medianSigned, 0)}) |`)
}

// piektijden per haal (benen / rug / armen) op de coach-drives
L.push('', '## Piektijden van de segmentcurves op coach-drives (mediaan over de halen, % van de drive; [min-max])', '')
L.push('| bestand | benen | rug | armen | halen met armen |', '|---|---|---|---|---|')
for (const file of files) {
  const name = basename(file)
  if (!/^(J06|J07)-(roi|full)\.roei\.json$/.test(name) && !/^n0[67]-/.test(name)) continue
  const doc = JSON.parse(readFileSync(file, 'utf8'))
  const W = doc.video.width, H = doc.video.height
  const params = core.withDefaults(doc.analysis.params)
  const d = core.derive(doc.frames, { width: W, height: H }, params)
  const tr = d.tracks[0]; if (!tr) continue
  const gt = JSON.parse(readFileSync(join(gtDir, `${name.replace(/^n/, 'J').slice(0, 3)}.json`), 'utf8'))
  const drives = core.drivesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
  const s = core.segmentSeries(doc.frames, tr.personIndex, tr.side, tr.direction, W, H, params.signals.minVisibility)
  const P = core.driveProfiles(s, drives).filter((p) => p.valid)
  const rng = (k) => { const v = P.map((p) => p.peakPct[k]).filter((x) => x !== null); return v.length ? `${Math.round(med(v))} [${Math.round(Math.min(...v))}-${Math.round(Math.max(...v))}]` : '–' }
  L.push(`| ${name.replace('.roei.json', '')} | ${rng('legs')} | ${rng('trunk')} | ${rng('arms')} | ${P.filter((p) => p.peakPct.arms !== null).length}/${P.length} |`)
}
console.log(L.join('\n'))
