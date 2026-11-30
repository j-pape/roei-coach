// Scoring tegen ground truth: PCK per gewricht en haalmetrieken, op elk `.roei.json` (ook uit andere pijplijnen).
//
// CLI:
//   node eval/score.mjs <map|bestand> [...] [--gt eval/groundtruth] [--method hand|cycle|both] [--pose raw|smoothed]
//                       [--md uitvoer.md] [--json uitvoer.json] [--offset-cycle 0]
// Een export hoort bij een ground-truthbestand via de videobestandsnaam in `video.fileName` (anders via het
// tweecijferige nummer aan het begin van de bestandsnaam, bijv. `31-roi.roei.json` -> `31.json`).
// De modus is het deel van de bestandsnaam na het nummer (`31-roi@0.25.roei.json` -> `roi@0.25`).
// Voor `--method cycle` of `both` worden de halen opnieuw afgeleid uit de landmarks in het bestand met de
// analysekern (`npm run build:analysis` eerst; `npm run score` doet dat zelf).
import { existsSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs'
import { basename, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

export const JOINTS = ['foot', 'ankle', 'knee', 'hip', 'shoulder', 'elbow', 'wrist']
const IDX = {
  left: { shoulder: 11, elbow: 13, wrist: 15, hip: 23, knee: 25, ankle: 27, heel: 29, footIndex: 31 },
  right: { shoulder: 12, elbow: 14, wrist: 16, hip: 24, knee: 26, ankle: 28, heel: 30, footIndex: 32 },
}
export const PCK_THRESHOLD = 0.2 // van de torso-lengte
export const LOOSE_THRESHOLD = 0.5 // ruimere maat: de torso is bij kleine roeiers maar ca. 20-45 px
export const MATCH_TOL_SEC = 0.4

const median = (a) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const m = s.length >> 1; return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2 }
const quant = (a, q) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const p = (s.length - 1) * q; const lo = Math.floor(p), hi = Math.ceil(p); return s[lo] + (s[hi] - s[lo]) * (p - lo) }

/** Index van het export-frame met de dichtstbijzijnde mediatijd, of -1 als dat verder dan `tol` s ligt. */
function nearestFrame(frames, t, tol) {
  let lo = 0, hi = frames.length - 1
  while (lo < hi) { const mid = (lo + hi) >> 1; if (frames[mid].timeSec < t) lo = mid + 1; else hi = mid }
  if (lo > 0 && Math.abs(frames[lo - 1].timeSec - t) <= Math.abs(frames[lo].timeSec - t)) lo--
  return frames.length && Math.abs(frames[lo].timeSec - t) <= tol ? lo : -1
}

function predicted(pose, side, joint, W, H) {
  const ix = IDX[side]
  const px = (i) => ({ x: pose[i][0] * W, y: pose[i][1] * H })
  if (joint === 'foot') { const a = px(ix.heel), b = px(ix.footIndex); return { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 } }
  return px(ix[joint])
}

/**
 * Kiest het persoon-slot dat bij de geannoteerde roeier hoort (belangrijk bij ploegen en meerdere tracks):
 * het slot waarvan de heup in de ground-truth-frames gemiddeld (mediaan) het dichtst bij de geannoteerde heup ligt.
 * Geeft ook hoe vaak dat slot binnen 1 torso-lengte van de geannoteerde heup ligt (identiteit behouden).
 */
export function chooseSlot(doc, gt) {
  const W = doc.video.width, H = doc.video.height
  const fps = doc.analysis.fps || 30
  const ix = IDX[gt.side]
  const slots = doc.frames.reduce((n, f) => Math.max(n, f.persons.length), 0)
  const perSlot = Array.from({ length: Math.max(slots, 1) }, () => [])
  let frames = 0
  for (const g of gt.jointFrames) {
    const h = g.joints.hip ?? g.joints.shoulder
    if (!h) continue
    frames++
    const idx = nearestFrame(doc.frames, g.timeSec, 1.5 / fps)
    const fr = idx >= 0 ? doc.frames[idx] : null
    const torso = g.joints.shoulder && g.joints.hip ? Math.hypot((g.joints.shoulder.x - g.joints.hip.x) * W, (g.joints.shoulder.y - g.joints.hip.y) * H) : 40
    const key = g.joints.hip ? ix.hip : ix.shoulder
    for (let k = 0; k < perSlot.length; k++) {
      const p = fr?.persons[k]?.raw
      if (!p || p[key][3] <= 0) { perSlot[k].push({ d: Infinity, torso }); continue }
      perSlot[k].push({ d: Math.hypot((p[key][0] - h.x) * W, (p[key][1] - h.y) * H), torso })
    }
  }
  const med = perSlot.map((a) => median(a.map((x) => (Number.isFinite(x.d) ? x.d / x.torso : 1e9))))
  let slot = 0
  med.forEach((m, k) => { if (m < med[slot]) slot = k })
  const kept = perSlot[slot].filter((x) => x.d / x.torso <= 1).length
  return { slot, identityRate: frames ? kept / frames : null, slots }
}

/** PCK@0.2*torso per gewricht over alle geannoteerde frames. Frames zonder persoon of zonder geanalyseerd frame tellen als mis. */
export function scorePck(doc, gt, { pose = 'raw', thr = PCK_THRESHOLD, slot = 0, includeUnsure = false } = {}) {
  const W = doc.video.width, H = doc.video.height
  const fps = doc.analysis.fps || 30
  const out = { all: {}, catch: {}, finish: {}, detectedOnly: {}, frames: 0, framesWithPerson: 0, framesNotAnalysed: 0, perFrame: [] }
  for (const j of JOINTS) { out.all[j] = { hit: 0, n: 0 }; out.catch[j] = { hit: 0, n: 0 }; out.finish[j] = { hit: 0, n: 0 }; out.detectedOnly[j] = { hit: 0, n: 0 } }
  const torsos = gt.jointFrames.map((f) => (f.joints.shoulder && f.joints.hip ? Math.hypot((f.joints.shoulder.x - f.joints.hip.x) * W, (f.joints.shoulder.y - f.joints.hip.y) * H) : null)).filter((v) => v)
  const medTorso = median(torsos) ?? 1
  for (const f of gt.jointFrames) {
    out.frames++
    const idx = nearestFrame(doc.frames, f.timeSec, 1.5 / fps)
    const fr = idx >= 0 ? doc.frames[idx] : null
    const person = fr?.persons[slot]
    if (!fr) out.framesNotAnalysed++
    if (person) out.framesWithPerson++
    const torso = f.joints.shoulder && f.joints.hip ? Math.hypot((f.joints.shoulder.x - f.joints.hip.x) * W, (f.joints.shoulder.y - f.joints.hip.y) * H) : medTorso
    const rec = { timeSec: f.timeSec, tag: f.tag, hits: {} }
    for (const j of JOINTS) {
      const g = f.joints[j]
      if (!g || (g.unsure && !includeUnsure)) continue
      let hit = false
      if (person) {
        const p = predicted(pose === 'smoothed' ? person.smoothed : person.raw, gt.side, j, W, H)
        hit = Math.hypot(p.x - g.x * W, p.y - g.y * H) <= thr * torso
      }
      rec.hits[j] = hit
      for (const [k, on] of [['all', true], ['catch', f.tag === 'catch'], ['finish', f.tag === 'finish'], ['detectedOnly', !!person]]) {
        if (!on) continue
        out[k][j].n++
        if (hit) out[k][j].hit++
      }
    }
    out.perFrame.push(rec)
  }
  return out
}

/** Koppelt elke referentie aan de dichtstbijzijnde nog vrije detectie binnen `tol`. */
function matchTimes(ref, det, tol) {
  const used = new Set()
  const pairs = []
  for (const r of ref) {
    let best = -1, bd = Infinity
    det.forEach((t, i) => { const d = Math.abs(t - r); if (!used.has(i) && d < bd) { best = i; bd = d } })
    if (best >= 0 && bd <= tol) { used.add(best); pairs.push({ ref: r, det: det[best], detIndex: best }) } else pairs.push({ ref: r, det: null })
  }
  return { pairs, used }
}

/** Haalmetrieken tegen de geannoteerde catches/finishes. `strokes` = { catches, finishes, strokes } in het exportformaat. */
export function scoreStrokes(strokes, gt, tol = MATCH_TOL_SEC) {
  const gc = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b)
  const gf = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b)
  const range = gt.eventRange ?? { startSec: (gc[0] ?? 0) - 0.5, endSec: (gc[gc.length - 1] ?? 0) + 0.5 }
  const inRange = (t) => t >= range.startSec - tol && t <= range.endSec + tol
  const gaps = gt.unannotatedRanges ?? []
  const inGap = (t) => gaps.some(([a, b]) => t >= a && t <= b)
  const dc = strokes.catches.map((e) => e.timeSec).filter((t) => inRange(t) && !inGap(t))
  const df = strokes.finishes.map((e) => e.timeSec).filter((t) => inRange(t) && !inGap(t))
  const mc = matchTimes(gc, dc, tol)
  const mf = matchTimes(gf, df, tol)
  const catchDiffsMs = mc.pairs.filter((p) => p.det !== null).map((p) => (p.det - p.ref) * 1000)
  const finishDiffsMs = mf.pairs.filter((p) => p.det !== null).map((p) => (p.det - p.ref) * 1000)
  // SPM per haal: opeenvolgende referentie-catches waarvan de eerste gekoppeld is aan een gedetecteerde haal
  const spmErrors = []
  let spmPairs = 0
  for (let i = 0; i + 1 < gc.length; i++) {
    const dt = gc[i + 1] - gc[i]
    if (dt < 0.8 || dt > 6) continue
    if (gaps.some(([a, b]) => gc[i] <= b && gc[i + 1] >= a)) continue // haal valt (deels) in een niet-geannoteerd bereik
    spmPairs++
    const m = mc.pairs[i]
    if (!m || m.det === null) continue
    const s = strokes.strokes.find((x) => Math.abs(x.catchTimeSec - m.det) < 1e-6)
    if (s) spmErrors.push(s.spm - 60 / dt)
  }
  return {
    gtCatches: gc.length, gtFinishes: gf.length,
    detectedCatches: dc.length, matchedCatches: catchDiffsMs.length,
    recall: gc.length ? catchDiffsMs.length / gc.length : null,
    extra: dc.length - mc.used.size,
    extraFraction: gc.length ? (dc.length - mc.used.size) / gc.length : null,
    matchedFinishes: finishDiffsMs.length, finishRecall: gf.length ? finishDiffsMs.length / gf.length : null,
    spmPairs, spmErrors,
    catchDiffsMs, finishDiffsMs,
  }
}

const summarizeDiffs = (d) => ({ n: d.length, medianAbs: median(d.map(Math.abs)), p90Abs: quant(d.map(Math.abs), 0.9), medianSigned: median(d) })

/** Voegt per-clip scores samen tot één samenvatting. */
export function pool(items) {
  const pck = { all: {}, catch: {}, finish: {}, detectedOnly: {} }
  for (const k of Object.keys(pck)) for (const j of JOINTS) pck[k][j] = { hit: 0, n: 0 }
  let gtC = 0, matched = 0, extra = 0, gtF = 0, matchedF = 0
  const spmErr = [], cd = [], fd = []
  for (const it of items) {
    for (const k of Object.keys(pck)) for (const j of JOINTS) { pck[k][j].hit += it.pck[k][j].hit; pck[k][j].n += it.pck[k][j].n }
    const s = it.strokes
    gtC += s.gtCatches; matched += s.matchedCatches; extra += s.extra; gtF += s.gtFinishes; matchedF += s.matchedFinishes
    spmErr.push(...s.spmErrors); cd.push(...s.catchDiffsMs); fd.push(...s.finishDiffsMs)
  }
  return {
    pck,
    strokes: {
      gtCatches: gtC, matchedCatches: matched, recall: gtC ? matched / gtC : null, extra, extraFraction: gtC ? extra / gtC : null,
      finishRecall: gtF ? matchedF / gtF : null,
      spmMedianAbsError: median(spmErr.map(Math.abs)), spmMedianSigned: median(spmErr), spmN: spmErr.length,
      catch: summarizeDiffs(cd), finish: summarizeDiffs(fd),
    },
  }
}

const pct = (c) => (c && c.n ? (100 * c.hit) / c.n : null)
const fmt = (v, d = 0) => (v === null || v === undefined || Number.isNaN(v) ? '–' : v.toFixed(d))
const pckAll = (p, k) => { let h = 0, n = 0; for (const j of JOINTS) { h += p[k][j].hit; n += p[k][j].n } return n ? (100 * h) / n : null }

/** Laadt de analysekern-bundel (eval/.build/analysis.mjs) voor het opnieuw afleiden van halen. */
async function loadCore() {
  const p = join(import.meta.dirname, '.build', 'analysis.mjs')
  if (!existsSync(p)) throw new Error('eval/.build/analysis.mjs ontbreekt: draai eerst `npm run build:analysis`')
  return import(pathToFileURL(p).href)
}

/** Halen van een export met de gevraagde methode: 'export' = zoals opgeslagen, 'hand' | 'cycle' = opnieuw afgeleid. */
export async function strokesFor(doc, methodIn, overrides = {}, slot = 0) {
  if (methodIn === 'export' && slot === 0) return doc.strokes
  const core = await loadCore()
  const params = core.withDefaults(doc.analysis.params)
  const method = methodIn.startsWith('cycle') ? 'cycle' : methodIn
  const ik = methodIn.startsWith('cycle-ik') ? { legModel: 'constrained' } : {}
  const withOffset = methodIn.endsWith('+offset')
  const ov = methodIn.startsWith('cycle') ? { ...ik, ...(withOffset ? overrides : { ...overrides, catchOffsetSec: overrides.catchOffsetSec ?? 0 }) } : {}
  params.strokes = { ...params.strokes, method, cycle: { ...params.strokes.cycle, ...ov } }
  // bij een ander slot dan 0: dat slot als eerste (enige) persoon, want de kern leidt halen af uit track 0
  const frames = slot === 0 ? doc.frames : doc.frames.map((f) => ({ ...f, persons: f.persons[slot] ? [f.persons[slot]] : [] }))
  if (methodIn === 'export') return doc.strokes
  return core.derive(frames, { width: doc.video.width, height: doc.video.height }, params).strokes
}

function findGt(gtDir, doc, file) {
  const all = readdirSync(gtDir).filter((f) => f.endsWith('.json'))
  // alleen de slag: bestanden van andere plaatsen (`seat` ≠ slag) zijn geen ground truth van de roeier met de keypoints
  const loaded = all.map((f) => ({ f, gt: JSON.parse(readFileSync(join(gtDir, f), 'utf8')) })).filter((x) => !x.gt.seat || x.gt.seat === 'slag')
  const byName = loaded.find((x) => x.gt.clip?.fileName === doc.video?.fileName)
  if (byName) return byName.gt
  const id = basename(file).slice(0, 2)
  return loaded.find((x) => x.f === `${id}.json`)?.gt ?? null
}

const modeOf = (file) => basename(file).replace(/\.roei\.json$/, '').replace(/^[A-Za-z]?\d{2}-?/, '') || 'export'

/** Scoort alle exports in `inputs` (mappen of bestanden). Geeft rijen per (bestand, methode). */
export async function scoreInputs(inputs, { gtDir, methods = ['export'], pose = 'raw', cycleOverrides = {}, thr = PCK_THRESHOLD, calibrate = false }) {
  const files = []
  for (const inp of inputs) {
    if (statSync(inp).isDirectory()) for (const f of readdirSync(inp).sort()) { if (f.endsWith('.roei.json')) files.push(join(inp, f)) }
    else files.push(inp)
  }
  const rows = []
  for (const file of files) {
    const doc = JSON.parse(readFileSync(file, 'utf8'))
    const gt = findGt(gtDir, doc, file)
    if (!gt) continue
    const ch = chooseSlot(doc, gt)
    const pck = scorePck(doc, gt, { pose, thr, slot: ch.slot })
    const pckLoose = scorePck(doc, gt, { pose, thr: LOOSE_THRESHOLD, slot: ch.slot })
    const pckAny = scorePck(doc, gt, { pose, thr: LOOSE_THRESHOLD, slot: ch.slot, includeUnsure: true })
    for (const m of methods.filter((x) => !x.endsWith('+offset'))) {
      const st = await strokesFor(doc, m, cycleOverrides, ch.slot)
      rows.push({ file: basename(file), mode: modeOf(file), clip: gt.clip?.id ?? basename(file).slice(0, 2), method: m, slot: ch.slot, slots: ch.slots, identityRate: ch.identityRate, pck, pckLoose, pckAny, strokes: scoreStrokes(st, gt), doc, gt })
    }
  }
  if (calibrate) {
    // systematische catch-offset per cyclusvariant: min de mediaan van (gedetecteerd - referentie) over alle gekoppelde catches
    rows.calibratedOffsets = {}
    for (const base of [...new Set(rows.map((r) => r.method).filter((m) => m.startsWith('cycle')))]) {
      const diffs = rows.filter((r) => r.method === base).flatMap((r) => r.strokes.catchDiffsMs)
      const offsetSec = diffs.length ? -median(diffs) / 1000 : 0
      rows.calibratedOffsets[base] = offsetSec
      if (base === 'cycle') rows.calibratedOffsetSec = offsetSec
      for (const r of rows.filter((x) => x.method === base)) {
        const st = await strokesFor(r.doc, `${base}+offset`, { ...cycleOverrides, catchOffsetSec: offsetSec }, r.slot)
        rows.push({ ...r, method: `${base}+offset`, strokes: scoreStrokes(st, r.gt) })
      }
    }
  }
  for (const r of rows) { delete r.doc; delete r.gt }
  return rows
}

export function scoringMarkdown(rows, { pose, thr = PCK_THRESHOLD }) {
  const L = []
  const groups = [
    ['WhatsApp-bestanden (848x480 / 1280x720)', (r) => !r.clip.startsWith('J')],
    ['Native 1080p (Jos)', (r) => r.clip.startsWith('J')],
  ]
  const usedMethods = [...new Set(rows.map((r) => r.method))]
  const baseMethod = usedMethods.includes('hand') ? 'hand' : usedMethods[0]
  L.push(`PCK = % geannoteerde punten binnen ${thr}·torso (strikt) of ${LOOSE_THRESHOLD}·torso (ruim) van het referentiepunt; ${pose}-landmarks; geen persoon in het frame = mis; onzekere referentiepunten uitgesloten. Referentie: developer ground truth (door de ontwikkelaar aangeklikt, nog te controleren door de coach); de annotatiefout zelf is naar schatting 0,05-0,1 torso. De torso is 20-45 px bij de kleine roeiers, dus ${thr}·torso is 4-9 px.`)
  if (rows.calibratedOffsetSec !== undefined) L.push(`\nGekalibreerde catch-offset voor de cyclusmethode (min de mediaan van gedetecteerd-min-referentie over alle clips en modi hieronder, dus in-sample): ${(rows.calibratedOffsetSec * 1000).toFixed(0)} ms. Rijen \`cycle+offset\` gebruiken die waarde als \`catchOffsetSec\`.`)
  for (const [name, f] of groups) {
    const g = rows.filter(f)
    if (g.length === 0) continue
    const modes = [...new Set(g.map((r) => r.mode))].sort()
    L.push('')
    L.push(`## ${name}`)
    for (const [label, key, thrLabel] of [['strikt', 'pck', thr], ['ruim', 'pckLoose', LOOSE_THRESHOLD]]) {
      L.push('')
      L.push(`### PCK@${thrLabel}·torso (${label}) per gewricht: alle frames / catch-frames, % raak (n = aantal punten voor alle frames)`)
      L.push('')
      L.push(`| modus | ${JOINTS.join(' | ')} | alle punten |`)
      L.push(`|---|${JOINTS.map(() => '---').join('|')}|---|`)
      for (const mode of modes) {
        const items = g.filter((r) => r.mode === mode && r.method === baseMethod).map((r) => ({ pck: r[key], strokes: r.strokes }))
        const p = pool(items).pck
        L.push(`| ${mode} | ${JOINTS.map((j) => `${fmt(pct(p.all[j]))} / ${fmt(pct(p.catch[j]))} (${p.all[j].n})`).join(' | ')} | ${fmt(pckAll(p, 'all'))} / ${fmt(pckAll(p, 'catch'))} |`)
      }
    }
    L.push('')
    L.push('### Haalmetrieken per modus en methode')
    L.push('')
    L.push('Recall = gematchte catches / referentie-catches (tolerantie 0,4 s); extra = niet-gematchte detecties binnen het geannoteerde bereik, per referentie-catch; SPM-fout = mediaan |SPM gedetecteerd - SPM referentie| per haal; tijdfouten catch/finish in ms: mediaan |fout| / p90 |fout| / offset (mediaan met teken: gedetecteerd - referentie).')
    L.push('')
    L.push('| modus | methode | ref. catches | recall % | extra % | SPM-fout (med.) | catch med / p90 / offset ms | finish med / p90 / offset ms |')
    L.push('|---|---|---|---|---|---|---|---|')
    for (const mode of modes) for (const m of usedMethods) {
      const items = g.filter((r) => r.mode === mode && r.method === m)
      if (!items.length) continue
      const s = pool(items.map((r) => ({ pck: r.pck, strokes: r.strokes }))).strokes
      L.push(`| ${mode} | ${m} | ${s.gtCatches} | ${fmt(s.recall === null ? null : 100 * s.recall)} | ${fmt(s.extraFraction === null ? null : 100 * s.extraFraction)} | ${fmt(s.spmMedianAbsError, 2)} | ${fmt(s.catch.medianAbs)} / ${fmt(s.catch.p90Abs)} / ${fmt(s.catch.medianSigned)} | ${fmt(s.finish.medianAbs)} / ${fmt(s.finish.p90Abs)} / ${fmt(s.finish.medianSigned)} |`)
    }
    L.push('')
    L.push('### Per clip')
    L.push('')
    L.push('| clip | modus | methode | PCK alle % | PCK catch % | wrist alle / catch % | knie / enkel / voet % (alle) | recall % | extra | SPM-fout | catch med ms | finish med ms |')
    L.push('|---|---|---|---|---|---|---|---|---|---|---|---|')
    for (const r of [...g].sort((a, b) => a.clip.localeCompare(b.clip) || a.mode.localeCompare(b.mode) || a.method.localeCompare(b.method))) {
      const s = r.strokes
      L.push(`| ${r.clip} | ${r.mode} | ${r.method} | ${fmt(pckAll(r.pck, 'all'))} | ${fmt(pckAll(r.pck, 'catch'))} | ${fmt(pct(r.pck.all.wrist))} / ${fmt(pct(r.pck.catch.wrist))} | ${fmt(pct(r.pck.all.knee))} / ${fmt(pct(r.pck.all.ankle))} / ${fmt(pct(r.pck.all.foot))} | ${fmt(s.recall === null ? null : 100 * s.recall)} | ${s.extra} | ${fmt(median(s.spmErrors.map(Math.abs)), 2)} | ${fmt(median(s.catchDiffsMs.map(Math.abs)))} | ${fmt(median(s.finishDiffsMs.map(Math.abs)))} |`)
    }
  }
  return L.join('\n')
}

/** Scoort `<outDir>/json` en vervangt de sectie "Scoring" in `<outDir>/report.md`. */
export async function appendScoringToReport(outDir, gtDir, opts = {}) {
  const rows = await scoreInputs([join(outDir, 'json')], { gtDir, methods: ['hand', 'cycle'], calibrate: true, ...opts })
  const md = scoringMarkdown(rows, { pose: opts.pose ?? 'raw' })
  const rp = join(outDir, 'report.md')
  const marker = '\n# Scoring tegen ground truth\n'
  let rep = readFileSync(rp, 'utf8')
  const cut = rep.indexOf(marker)
  if (cut >= 0) rep = rep.slice(0, cut)
  writeFileSync(rp, `${rep}${marker}\n${md}\n`)
  return rows
}

// ---- CLI ----
if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const args = process.argv.slice(2)
  const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
  const flags = new Set(['gt', 'method', 'pose', 'md', 'json', 'offset-cycle'])
  const inputs = args.filter((a, i) => !a.startsWith('--') && !(i > 0 && args[i - 1].startsWith('--') && flags.has(args[i - 1].slice(2))))
  if (inputs.length === 0) { console.error('Gebruik: node eval/score.mjs <map|bestand> [...] [--gt map] [--method hand|cycle|both|export] [--pose raw|smoothed] [--md f.md] [--json f.json]'); process.exit(2) }
  const gtDir = resolve(flag('gt', join(import.meta.dirname, 'groundtruth')))
  const m = flag('method', 'both')
  const methods = m === 'both' ? ['hand', 'cycle'] : [m]
  const pose = flag('pose', 'raw')
  const off = flag('offset-cycle', null)
  const calibrate = args.includes('--calibrate')
  const rows = await scoreInputs(inputs.map((i) => resolve(i)), { gtDir, methods, pose, calibrate, cycleOverrides: off !== null ? { catchOffsetSec: Number(off) } : {} })
  if (rows.length === 0) { console.error('Geen exports met bijbehorende ground truth gevonden.'); process.exit(1) }
  const md = scoringMarkdown(rows, { pose })
  if (flag('md')) writeFileSync(flag('md'), md + '\n')
  if (flag('json')) writeFileSync(flag('json'), JSON.stringify(rows.map(({ pck, pckLoose, ...r }) => ({ ...r, pck: { all: pck.all, catch: pck.catch }, pckLoose: { all: pckLoose.all, catch: pckLoose.catch } }))))
  console.log(md)
}
