// Scoort de pose-runs van live-signal-run.mjs (en het rompsignaal uit bestaande exports) op SPM, catch/finish-tijden en de haal/recover-verhouding.
// Referenties: (1) coach-ground-truth (events van de coach, eval/groundtruth/*.json) en (2) de offline analyse met het heavy-model op 30 fps (heavy-30, heel de clip).
// Twee detectievarianten per config: "batch" (de hele clip in één keer, zoals de galerij) en "live" (venster van 12 s elke 300 ms, dezelfde acceptatieregels als
// LiveEngine.acceptStrokes: de situatie die de roeier live ziet, inclusief vertraging).
// Gebruik: node eval/live-signal-score.mjs [--configs lite-30,lite-15,full-30,full-15,heavy-30,heavy-15] [--clips J03,J06,J06-boeg,J07]
// Vereist `npm run build:analysis`. Uitvoer: eval/out/live/report.md en results.json.
import { readFileSync, writeFileSync, existsSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const EVAL = import.meta.dirname
const OUT = join(EVAL, 'out', 'live')
const CONFIGS = flag('configs', 'lite-30,lite-15,full-30,full-15,heavy-30,heavy-15').split(',')
const CLIPS = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))
const TOL = 0.4
const PARAMS = core.withDefaults({})
const LIVE_PARAMS = core.paramsForMode('live', PARAMS).analysis

const med = (a) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const n = s.length; return n % 2 ? s[n >> 1] : (s[n / 2 - 1] + s[n / 2]) / 2 }
const p90 = (a) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.floor(0.9 * (s.length - 1) + 0.5))] }
const mean = (a) => (a.length ? a.reduce((x, y) => x + y, 0) / a.length : null)
const abs = (a) => a.map(Math.abs)

// ---- referentie-halen uit de events van de coach ----
function gtStrokes(gt) {
  const c = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b)
  const f = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b)
  const gaps = gt.unannotatedRanges ?? []
  const out = []
  for (let i = 0; i + 1 < c.length; i++) {
    const dur = c[i + 1] - c[i]
    if (dur < 1 || dur > 6) continue
    if (gaps.some(([a, b]) => c[i] <= b && c[i + 1] >= a)) continue
    const fin = f.find((t) => t > c[i] && t < c[i + 1])
    if (fin === undefined) continue
    out.push({ catchTimeSec: c[i], finishTimeSec: fin, nextCatchTimeSec: c[i + 1] })
  }
  return out
}
const drv = (s) => s.finishTimeSec - s.catchTimeSec
const rec = (s) => s.nextCatchTimeSec - s.finishTimeSec
const ratio = (s) => drv(s) / rec(s)
const share = (s) => drv(s) / (s.nextCatchTimeSec - s.catchTimeSec)
const spmOf = (s) => 60 / (s.nextCatchTimeSec - s.catchTimeSec)

/** Vergelijkt gedetecteerde halen met referentiehalen (koppeling op catch binnen TOL). */
function compare(ref, det, range) {
  const used = new Set()
  const m = { cErr: [], fErr: [], spmErr: [], ratioErr: [], shareErr: [], roll3Err: [], ratio4Err: [], missed: 0, extra: 0, ref: ref.length }
  const pairs = []
  for (const r of ref) {
    let best = -1, bd = Infinity
    det.forEach((d, i) => { const e = Math.abs(d.catchTimeSec - r.catchTimeSec); if (!used.has(i) && e < bd) { best = i; bd = e } })
    if (best < 0 || bd > TOL) { m.missed++; continue }
    used.add(best)
    const d = det[best]
    m.cErr.push((d.catchTimeSec - r.catchTimeSec) * 1000)
    m.fErr.push((d.finishTimeSec - r.finishTimeSec) * 1000)
    m.spmErr.push(spmOf(d) - spmOf(r))
    m.ratioErr.push(ratio(d) - ratio(r))
    m.shareErr.push(share(d) - share(r))
    pairs.push({ r, d })
  }
  // wat de roeier ziet: SPM = voortschrijdend over 3 halen (harmonisch), ratio = som haal / som recover over 4 opeenvolgende halen; alleen over aaneengesloten gematchte halen
  const adj = (a, b) => Math.abs(a.nextCatchTimeSec - b.catchTimeSec) < 0.05
  for (let i = 0; i < pairs.length; i++) {
    const w3 = pairs.slice(Math.max(0, i - 2), i + 1)
    if (w3.length === 3 && w3.every((p, k) => k === 0 || (adj(w3[k - 1].r, p.r) && adj(w3[k - 1].d, p.d)))) {
      const mr = 60 / (w3.reduce((a, p) => a + 60 / spmOf(p.r), 0) / 3)
      const md = 60 / (w3.reduce((a, p) => a + 60 / spmOf(p.d), 0) / 3)
      m.roll3Err.push(md - mr)
    }
    const w4 = pairs.slice(Math.max(0, i - 3), i + 1)
    if (w4.length === 4 && w4.every((p, k) => k === 0 || (adj(w4[k - 1].r, p.r) && adj(w4[k - 1].d, p.d)))) {
      const q = (k) => w4.reduce((a, p) => a + (k === 'r' ? drv(p.r) : drv(p.d)), 0) / w4.reduce((a, p) => a + (k === 'r' ? rec(p.r) : rec(p.d)), 0)
      m.ratio4Err.push(q('d') - q('r'))
    }
  }
  m.extra = det.filter((d, i) => !used.has(i) && d.catchTimeSec >= range[0] - TOL && d.nextCatchTimeSec <= range[1] + TOL).length
  return m
}

// ---- detectie ----
const rawOf = (r) => r.frames.map((f) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons }))
const sizeOf = (r) => ({ width: r.video.width, height: r.video.height })
function batch(r, params = PARAMS) {
  const a = core.analyse(rawOf(r), sizeOf(r), params)
  return a.strokes.strokes
}

/** Live-simulatie: elke 300 ms een venster van 12 s, acceptatieregels zoals LiveEngine.acceptStrokes (overschrijven bij nieuwere uitkomst). Geeft ook de eerste-zicht-tijd. */
function live(r) {
  const raw = rawOf(r), size = sizeOf(r)
  const T = raw[raw.length - 1].timeSec
  const session = []
  const seen = new Map() // sleutel = catchtijd (afgerond) -> eerste tijd waarop de haal zichtbaar werd
  let lastDisplayed = []
  const display = [] // [tijd, rollingSpm]
  for (let t = 3; t <= T + 0.3; t += 0.3) {
    const start = Math.max(0, t - 12)
    const win = raw.filter((f) => f.timeSec >= start && f.timeSec <= t)
    if (win.length < 20) continue
    let strokes
    try { strokes = core.analyse(win, size, LIVE_PARAMS).strokes.strokes } catch { continue }
    for (const s of strokes) {
      if (s.catchTimeSec < start + 1.5 && start > 0.5) continue
      if (s.nextCatchTimeSec > t - 0.3) continue
      const k = session.findIndex((x) => Math.abs(x.catchTimeSec - s.catchTimeSec) < 0.6)
      if (k >= 0) session[k] = s
      else { session.push(s); seen.set(s, t) }
    }
    session.sort((a, b) => a.catchTimeSec - b.catchTimeSec)
    const last = session[session.length - 1]
    if (last) display.push([t, last.rollingSpmRobust ?? last.rollingSpm])
  }
  const lat = session.map((s) => { const t = [...seen.entries()].find(([k]) => Math.abs(k.catchTimeSec - s.catchTimeSec) < 0.6); return t ? t[1] - s.nextCatchTimeSec : null }).filter((x) => x !== null)
  return { strokes: session, latencySec: lat, display }
}

const fmt = (x, d = 0) => (x === null || x === undefined || Number.isNaN(x) ? '-' : x.toFixed(d))
function row(label, m) {
  return `| ${label} | ${m.cErr.length}/${m.ref} | ${m.missed} | ${m.extra} | ${fmt(med(abs(m.cErr)))} / ${fmt(p90(abs(m.cErr)))} (${fmt(med(m.cErr))}) | ${fmt(med(abs(m.fErr)))} / ${fmt(p90(abs(m.fErr)))} (${fmt(med(m.fErr))}) | ${fmt(mean(abs(m.spmErr)), 2)} | ${fmt(mean(abs(m.ratioErr)), 3)} (${fmt(mean(m.ratioErr), 3)}) | ${fmt(mean(abs(m.shareErr)) * 100, 1)} (${fmt(mean(m.shareErr) * 100, 1)}) | ${fmt(mean(abs(m.roll3Err)), 2)} (n=${m.roll3Err.length}) | ${fmt(mean(abs(m.ratio4Err)), 3)} (${fmt(mean(m.ratio4Err), 3)}) |`
}
const HEAD = '| config | gematcht/ref | gemist | extra | catch med/p90 ms (offset) | finish med/p90 ms (offset) | SPM-fout (gem. abs) | ratio-fout (gem. abs, bias) | aandeel haal-fout %-punt (bias) | SPM-fout voortschr. 3 halen | ratio-fout over 4 halen (bias) |\n|---|---|---|---|---|---|---|---|---|---|---|'

const results = {}
const lines = []
const pooled = {} // sleutel -> [m's] voor de samenvatting
let curClip = ''
const add = (key, m) => { (pooled[key] ??= []).push(m); if (curClip !== 'J03') (pooled[key + '|zonderJ03'] ??= []).push(m) }
function pool(ms) {
  const o = { cErr: [], fErr: [], spmErr: [], ratioErr: [], shareErr: [], roll3Err: [], ratio4Err: [], missed: 0, extra: 0, ref: 0 }
  for (const m of ms) { for (const k of ['cErr', 'fErr', 'spmErr', 'ratioErr', 'shareErr', 'roll3Err', 'ratio4Err']) o[k].push(...m[k]); o.missed += m.missed; o.extra += m.extra; o.ref += m.ref }
  return o
}

for (const c of DRIFT_CLIPS.filter((x) => CLIPS.includes(x.id))) {
  curClip = c.id
  const gt = load(c.gt)
  const refGt = gtStrokes(gt)
  const range = [gt.eventRange?.startSec ?? 0, gt.eventRange?.endSec ?? 1e9]
  lines.push(`\n## ${c.label}\n\nCoach-halen: ${refGt.length} (gem. verhouding haal:recover = 1 : ${fmt(1 / mean(refGt.map(ratio)), 2)}, SPM ${fmt(mean(refGt.map(spmOf)), 1)}).\n`)
  const rd = (cfg) => { const p = join(OUT, cfg, `${c.id}.json`); return existsSync(p) ? JSON.parse(readFileSync(p, 'utf8')) : null }
  const heavy30 = rd('heavy-30')
  const refHeavy = heavy30 ? batch(heavy30).filter((s) => s.catchTimeSec >= range[0] && s.nextCatchTimeSec <= range[1]) : null
  lines.push('Tegen de coach-events (ground truth):\n', HEAD)
  const costs = []
  const liveRows = []
  for (const cfg of CONFIGS) {
    const r = rd(cfg)
    if (!r) continue
    const det = batch(r)
    const mb = compare(refGt, det, range)
    lines.push(row(`${cfg} batch`, mb)); add(`gt|${cfg}|batch`, mb)
    const lv = live(r)
    const ml = compare(refGt, lv.strokes, range)
    liveRows.push(row(`${cfg} live`, ml)); add(`gt|${cfg}|live`, ml)
    costs.push(`${cfg}: ${fmt(r.msPerFrame, 1)} ms/beeld (mediaan ${fmt(r.msMedian, 1)}, p90 ${fmt(r.msP90, 1)})`)
    ;(results[c.id] ??= {})[cfg] = { latencySec: { median: med(lv.latencySec), p90: p90(lv.latencySec) } }
    if (refHeavy) {
      const mh = compare(refHeavy, det, range), mhl = compare(refHeavy, lv.strokes, range)
      add(`heavy|${cfg}|batch`, mh); add(`heavy|${cfg}|live`, mhl)
    }
  }
  lines.push(...liveRows)
  lines.push(`\nKosten (WASM, CPU, desktop; alleen relatief bruikbaar): ${costs.join('; ')}`)
  if (refHeavy) {
    lines.push(`\nTegen heavy-30 offline (${refHeavy.length} halen), batch en live:\n`, HEAD)
    for (const cfg of CONFIGS) {
      const r = rd(cfg); if (!r || cfg === 'heavy-30') continue
      lines.push(row(`${cfg} batch`, compare(refHeavy, batch(r), range)))
      lines.push(row(`${cfg} live`, compare(refHeavy, live(r).strokes, range)))
    }
    lines.push(row('heavy-30 tegen coach', compare(refGt, refHeavy, range)))
  }
}

lines.push('\n## Samengevoegd over alle clips\n')
for (const suffix of ['', '|zonderJ03']) for (const refName of ['gt', 'heavy']) {
  lines.push(`\nReferentie: ${refName === 'gt' ? 'coach-events' : 'heavy-30 offline'}${suffix ? ' (zonder J03: 4x met 20% roeier-kwijt)' : ' (alle vier de clips)'}\n`, HEAD)
  for (const key of Object.keys(pooled).filter((k) => k.startsWith(refName + '|') && k.endsWith(suffix) && (suffix || !k.endsWith('zonderJ03')))) lines.push(row(key.replace('|zonderJ03', '').split('|').slice(1).join(' '), pool(pooled[key])))
}
lines.push('\n## Vertraging live (seconden tussen de volgende catch en het moment dat de haal in de sessie staat; mediaan per clip en config)\n')
for (const [clip, cfgs] of Object.entries(results)) lines.push(`- ${clip}: ` + Object.entries(cfgs).map(([k, v]) => `${k} ${fmt(v.latencySec.median, 2)} s (p90 ${fmt(v.latencySec.p90, 2)})`).join(', '))

writeFileSync(join(OUT, 'report.md'), lines.join('\n') + '\n')
writeFileSync(join(OUT, 'results.json'), JSON.stringify(results, null, 1))
console.log(lines.join('\n'))
