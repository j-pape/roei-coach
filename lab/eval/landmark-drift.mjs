// Meetlat voor het "schuiven" van de MediaPipe-landmarks ten opzichte van het lichaam (schouder, heup, pols) en van de huidige
// bootreferentie ten opzichte van de dol. Vergelijkt de gladgestreken landmarks die de analyse gebruikt met de ground truth
// (de meetlatset: frames met een dol-punt, 3 opeenvolgende halen per clip), in romplengtes (T).
//
// Gebruik: node eval/landmark-drift.mjs [--pose smoothed|raw] [--md out/landmark-drift.md] [--json out/landmark-drift.json] [--all]
//   --all  gebruikt alle ground-truthframes met schouder en heup (ook de oudere, minder nauwkeurige), niet alleen de meetlatset.
// Vereist `npm run build:analysis` (`npm run landmark-drift` doet dat zelf). Verandert niets aan de analyse; alleen lezen en meten.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { chooseSlot } from './score.mjs'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const POSE = flag('pose', 'smoothed')
const MD_OUT = resolve(import.meta.dirname, flag('md', 'out/landmark-drift.md'))
const JSON_OUT = resolve(import.meta.dirname, flag('json', 'out/landmark-drift.json'))
const ALL = args.includes('--all')

const CLIPS = DRIFT_CLIPS
const PHASES = ['catch', 'drive', 'finish', 'recovery']
const JOINTS = ['shoulder', 'hip', 'wrist']
const IDX = { left: { shoulder: 11, hip: 23, wrist: 15 }, right: { shoulder: 12, hip: 24, wrist: 16 } }

// ---- hulpfuncties ----
const num = (a) => a.filter((v) => v !== null && Number.isFinite(v))
const mean = (a) => { const v = num(a); return v.length ? v.reduce((s, x) => s + x, 0) / v.length : null }
const sd = (a) => { const v = num(a); if (v.length < 2) return null; const m = mean(v); return Math.sqrt(v.reduce((s, x) => s + (x - m) ** 2, 0) / (v.length - 1)) }
const median = (a) => { const v = num(a).sort((x, y) => x - y); if (!v.length) return null; const m = v.length >> 1; return v.length % 2 ? v[m] : (v[m - 1] + v[m]) / 2 }
const f2 = (v) => (v === null || v === undefined || !Number.isFinite(v) ? '–' : (v >= 0 ? '+' : '−') + Math.abs(v).toFixed(2))
const f2u = (v) => (v === null || v === undefined || !Number.isFinite(v) ? '–' : v.toFixed(2))
const pct = (v) => (v === null || !Number.isFinite(v) ? '–' : `${Math.round(v)}%`)
const load = (p) => JSON.parse(readFileSync(resolve(import.meta.dirname, p), 'utf8'))

function nearestIndex(frames, t, tol) {
  let lo = 0, hi = frames.length - 1
  while (lo < hi) { const m = (lo + hi) >> 1; if (frames[m].timeSec < t) lo = m + 1; else hi = m }
  if (lo > 0 && Math.abs(frames[lo - 1].timeSec - t) <= Math.abs(frames[lo].timeSec - t)) lo--
  return frames.length && Math.abs(frames[lo].timeSec - t) <= tol ? lo : -1
}

/** Bootkader (offset per frame, px) uit de romp-volgmetingen of uit de getikte puntvolger; null als er geen metingen zijn. */
function boatOffsets(doc, side, kind, pixels) {
  const W = doc.video.width, H = doc.video.height
  const params = core.withDefaults(doc.analysis.params ?? {})
  let frames = doc.frames
  if (kind === 'tap') {
    if (!pixels?.tapSamples) return null
    frames = doc.frames.map((f, i) => { const t = pixels.tapSamples[i]; return t ? { ...f, tap: { tx: t[0], ty: t[1], ok: !!t[2], inliers: t[3] } } : f })
  } else if (!doc.frames.some((f) => f.boat)) return null
  const bf = core.buildBoatFrame(frames, 0, side, W, H, params.boat, undefined, kind)
  const raw = frames.map((f) => { const m = kind === 'tap' ? f.tap : f.boat; return m && m.ok ? m.tx : null })
  return { source: bf.source, coverage: bf.coverage, offset: bf.offset, raw }
}

function analyseClip(c, cache) {
  const doc = load(c.exp), gt = load(c.gt)
  const W = doc.video.width, H = doc.video.height
  const fps = doc.analysis.fps || 30
  const side = gt.side
  const idx = IDX[side]
  const slot = chooseSlot(doc, gt).slot
  const dir = doc.tracks?.[0]?.direction ?? 1
  // meetlatset: frames met dol (of alle frames met schouder + heup)
  const sel = gt.jointFrames.filter((f) => (ALL ? f.joints.shoulder && f.joints.hip : f.joints.oarlock && f.joints.shoulder && f.joints.hip))
  // haal-indeling: een nieuwe haal begint bij elke catch-frame
  let stroke = -1
  const rows = []
  for (const f of sel) {
    if (f.tag === 'catch') stroke++
    if (stroke < 0) continue
    const i = nearestIndex(doc.frames, f.timeSec, 1.5 / fps)
    const person = i >= 0 ? doc.frames[i].persons[slot] : null
    if (!person) continue
    const lm = (person[POSE] ?? person.smoothed)
    const px = (k) => ({ x: lm[k][0] * W, y: lm[k][1] * H })
    const g = (n) => (f.joints[n] ? { x: f.joints[n].x * W, y: f.joints[n].y * H, unsure: f.joints[n].unsure } : null)
    rows.push({ t: f.timeSec, tag: f.tag, stroke, frame: i, gt: { shoulder: g('shoulder'), hip: g('hip'), wrist: g('wrist'), oarlock: g('oarlock') }, mp: { shoulder: px(idx.shoulder), hip: px(idx.hip), wrist: px(idx.wrist) } })
  }
  const Tgt = rows.map((r) => Math.hypot(r.gt.shoulder.x - r.gt.hip.x, r.gt.shoulder.y - r.gt.hip.y))
  const T0 = median(Tgt)
  // fout per punt in T, gesplitst langs de romp-as (heup -> schouder, GT) en loodrecht daarop (positief = naar de kant waarheen de roeier kijkt)
  for (const r of rows) {
    const ux = r.gt.shoulder.x - r.gt.hip.x, uy = r.gt.shoulder.y - r.gt.hip.y
    const L = Math.hypot(ux, uy)
    const u = { x: ux / L, y: uy / L }
    let n = { x: -u.y, y: u.x }
    if (n.x * dir < 0) n = { x: -n.x, y: -n.y }
    r.err = {}
    for (const j of JOINTS) {
      if (!r.gt[j]) continue
      const e = { x: r.mp[j].x - r.gt[j].x, y: r.mp[j].y - r.gt[j].y }
      r.err[j] = { along: (e.x * u.x + e.y * u.y) / T0, perp: (e.x * n.x + e.y * n.y) / T0, dx: (e.x * dir) / T0, dy: e.y / T0, unsure: !!r.gt[j].unsure }
    }
    r.Tgt = L
    r.Tmp = Math.hypot(r.mp.shoulder.x - r.mp.hip.x, r.mp.shoulder.y - r.mp.hip.y)
    r.pos = rows.filter((q) => q.stroke === r.stroke && q.t <= r.t).length - 1
  }
  // per fase en punt: bias en spreiding
  const phase = {}
  for (const j of JOINTS) {
    phase[j] = {}
    for (const ph of PHASES) {
      const e = rows.filter((r) => r.tag === ph && r.err[j])
      phase[j][ph] = { n: e.length, along: mean(e.map((r) => r.err[j].along)), alongSd: sd(e.map((r) => r.err[j].along)), perp: mean(e.map((r) => r.err[j].perp)), perpSd: sd(e.map((r) => r.err[j].perp)), dx: mean(e.map((r) => r.err[j].dx)), dxSd: sd(e.map((r) => r.err[j].dx)) }
    }
  }
  // verschil in bias tussen finish en catch, per haal gepaard
  const nStrokes = Math.max(...rows.map((r) => r.stroke)) + 1
  const shift = {}
  for (const j of JOINTS) {
    shift[j] = { along: [], perp: [], dx: [] }
    for (let s = 0; s < nStrokes; s++) {
      const c0 = rows.find((r) => r.stroke === s && r.tag === 'catch' && r.err[j]), f0 = rows.find((r) => r.stroke === s && r.tag === 'finish' && r.err[j])
      if (!c0 || !f0) continue
      for (const k of ['along', 'perp', 'dx']) shift[j][k].push(f0.err[j][k] - c0.err[j][k])
    }
  }
  // verloop binnen de haal (positie 0..9 = catch, 3x drive, finish, 5x recover)
  const course = {}
  for (const j of JOINTS) {
    course[j] = []
    const maxPos = Math.max(...rows.map((r) => r.pos))
    for (let p = 0; p <= maxPos; p++) {
      const e = rows.filter((r) => r.pos === p && r.err[j])
      course[j].push({ pos: p, tag: e[0]?.tag ?? '', n: e.length, along: mean(e.map((r) => r.err[j].along)), perp: mean(e.map((r) => r.err[j].perp)), dx: mean(e.map((r) => r.err[j].dx)) })
    }
  }
  // effect op "rug": horizontale verplaatsing van schouder t.o.v. heup tussen catch en finish, positief = naar achteren leunen (richting van de drive)
  const rug = (p) => (p.shoulder.x - p.hip.x) * -dir
  const effect = []
  for (let s = 0; s < nStrokes; s++) {
    const c0 = rows.find((r) => r.stroke === s && r.tag === 'catch'), f0 = rows.find((r) => r.stroke === s && r.tag === 'finish')
    if (!c0 || !f0) continue
    const dGt = (rug(f0.gt) - rug(c0.gt)) / T0, dMp = (rug(f0.mp) - rug(c0.mp)) / T0
    effect.push({ stroke: s + 1, tCatch: c0.t, tFinish: f0.t, gt: dGt, mp: dMp, diff: dMp - dGt, pctOfGt: (100 * (dMp - dGt)) / dGt })
  }
  // romplengte
  const Tmp = rows.map((r) => r.Tmp)
  const trunk = {
    gt: { mean: mean(Tgt), sd: sd(Tgt), cv: (100 * sd(Tgt)) / mean(Tgt), min: Math.min(...Tgt), max: Math.max(...Tgt) },
    mp: { mean: mean(Tmp), sd: sd(Tmp), cv: (100 * sd(Tmp)) / mean(Tmp), min: Math.min(...Tmp), max: Math.max(...Tmp) },
    ratio: mean(rows.map((r) => r.Tmp / r.Tgt)),
    byPhase: Object.fromEntries(PHASES.map((ph) => [ph, { gt: mean(rows.filter((r) => r.tag === ph).map((r) => r.Tgt)) / T0, mp: mean(rows.filter((r) => r.tag === ph).map((r) => r.Tmp)) / T0, n: rows.filter((r) => r.tag === ph).length }])),
    // per haal de romplengte als aandeel van de mediane GT-romplengte (spreiding binnen een haal)
  }
  // bootreferentie t.o.v. de dol: dol.x(t) - boot.tx(t) moet constant zijn
  const boatDoc = c.boatFrom ? cache[c.boatFrom] : null
  const boatSrc = boatDoc?.doc ?? doc
  const boatPixels = c.boatFrom ? boatDoc?.pixels : (c.pixels && existsSync(resolve(import.meta.dirname, c.pixels)) ? load(c.pixels) : null)
  const boat = {}
  for (const kind of ['hull', 'tap']) {
    const b = boatOffsets(boatSrc, boatDoc?.side ?? side, kind, boatPixels)
    if (!b) { boat[kind] = null; continue }
    const have = rows.filter((r) => r.gt.oarlock && b.offset[r.frame])
    if (have.length < 3) { boat[kind] = null; continue }
    const ox = have.map((r) => r.gt.oarlock.x), tx = have.map((r) => b.offset[r.frame].x)
    const res0 = ox.map((v, i) => v - tx[i])
    const m = median(res0)
    const res = res0.map((v) => (v - m) / T0)
    const moveGt = sd(ox) / T0, moveBoat = sd(tx) / T0
    const resRows = have.map((r, i) => ({ r, res: res[i] }))
    const byPhase = Object.fromEntries(PHASES.map((ph) => [ph, mean(resRows.filter((q) => q.r.tag === ph).map((q) => q.res))]))
    const cf = []
    for (let s = 0; s < nStrokes; s++) {
      const a = resRows.find((q) => q.r.stroke === s && q.r.tag === 'catch'), z = resRows.find((q) => q.r.stroke === s && q.r.tag === 'finish')
      if (a && z) cf.push(z.res - a.res)
    }
    boat[kind] = {
      source: b.source, coverage: b.coverage, n: have.length, sdResidual: sd(res), maxAbs: Math.max(...res.map(Math.abs)), moveGtSd: moveGt, moveBoatSd: moveBoat,
      byPhase, catchToFinish: cf, rawCoverageUsed: have.filter((r) => b.raw[r.frame] !== null).length,
    }
  }
  return { id: c.id, label: c.label, side, dir, slot, T0px: T0, nFrames: rows.length, nStrokes, nUnsure: rows.reduce((s, r) => s + JOINTS.filter((j) => r.err[j]?.unsure).length, 0), phase, shift, course, effect, trunk, boat, _doc: doc, _pixels: boatPixels }
}

// ---- uitvoer ----
const results = []
const cache = {}
for (const c of CLIPS) {
  const r = analyseClip(c, cache)
  cache[c.id] = { doc: r._doc, pixels: r._pixels, side: r.side }
  delete r._doc; delete r._pixels
  results.push(r)
}

const NAMES = { shoulder: 'schouder', hip: 'heup', wrist: 'pols' }
const PH_NL = { catch: 'catch', drive: 'drive', finish: 'finish', recovery: 'recover' }
const L = []
L.push('# Meetlat: schuiven van de MediaPipe-landmarks (baseline)')
L.push('')
L.push(`Gegenereerd door \`lab/eval/landmark-drift.mjs\` (${POSE === 'smoothed' ? 'gladgestreken landmarks, zoals de analyse ze gebruikt' : 'ruwe landmarks'}). Ground truth: ${ALL ? 'alle frames met schouder en heup' : 'de meetlatset (30 frames per clip over 3 opeenvolgende halen, annotatie door de ontwikkelaar, nog te controleren door de coach)'}.`)
L.push('')
L.push('Alle fouten zijn **MediaPipe min ground truth**, in romplengtes (T = mediane heup-schouderafstand van de ground truth van die clip). Gesplitst langs de **romp-as** (heup naar schouder volgens de ground truth; positief = MediaPipe ligt verder omhoog langs de romp) en **loodrecht** daarop (positief = MediaPipe ligt verder naar de kant waarheen de roeier kijkt, dus bij de catch-kant). "dx" is de plain horizontale fout, positief = naar de kijkrichting. Spreiding is de standaarddeviatie over de frames in die fase; n is het aantal frames.')
L.push('')
L.push('| clip | frames | halen | T (px) | onzekere punten |')
L.push('|---|---|---|---|---|')
for (const r of results) L.push(`| ${r.label} | ${r.nFrames} | ${r.nStrokes} | ${r.T0px.toFixed(0)} | ${r.nUnsure} |`)
L.push('')

L.push('## 1. Bias en spreiding per fase')
L.push('')
for (const j of JOINTS) {
  L.push(`### ${NAMES[j][0].toUpperCase() + NAMES[j].slice(1)}`)
  L.push('')
  L.push('| clip | fase | n | langs de romp: bias | spreiding | loodrecht: bias | spreiding | dx (horizontaal): bias | spreiding |')
  L.push('|---|---|---|---|---|---|---|---|---|')
  for (const r of results) for (const ph of PHASES) {
    const p = r.phase[j][ph]
    L.push(`| ${r.id} | ${PH_NL[ph]} | ${p.n} | ${f2(p.along)} | ${f2u(p.alongSd)} | ${f2(p.perp)} | ${f2u(p.perpSd)} | ${f2(p.dx)} | ${f2u(p.dxSd)} |`)
  }
  L.push('')
}

L.push('## 2. Verschilt de bias tussen catch en finish? (het "schuiven")')
L.push('')
L.push('Per haal: bias bij de finish min bias bij de catch (gepaard binnen dezelfde haal), in T. Een waarde ver van 0 betekent dat het MediaPipe-punt binnen de haal ten opzichte van het lichaam verschuift. Gemiddelde over de halen en de losse waarden per haal.')
L.push('')
L.push('| clip | punt | langs de romp: finish − catch | per haal | loodrecht: finish − catch | per haal | dx (horizontaal): finish − catch | per haal |')
L.push('|---|---|---|---|---|---|---|---|')
for (const r of results) for (const j of JOINTS) {
  const s = r.shift[j]
  L.push(`| ${r.id} | ${NAMES[j]} | ${f2(mean(s.along))} | ${s.along.map(f2).join(' / ')} | ${f2(mean(s.perp))} | ${s.perp.map(f2).join(' / ')} | ${f2(mean(s.dx))} | ${s.dx.map(f2).join(' / ')} |`)
}
L.push('')
L.push('### Verloop binnen de haal (gemiddelde over de halen, dx = horizontale fout in T)')
L.push('')
L.push('Positie 0 = catch, 1-3 = drive (25, 50, 75% van de drive), 4 = finish, 5-9 = recover (15, 35, 55, 75, 90% van de recover).')
L.push('')
for (const j of ['shoulder', 'hip']) {
  L.push(`**${NAMES[j]}**`)
  L.push('')
  L.push('| clip | maat | 0 catch | 1 | 2 | 3 | 4 finish | 5 | 6 | 7 | 8 | 9 |')
  L.push('|---|---|---|---|---|---|---|---|---|---|---|---|')
  for (const r of results) {
    for (const [k, nm] of [['dx', 'dx'], ['along', 'langs'], ['perp', 'loodrecht']]) L.push(`| ${r.id} | ${nm} | ${r.course[j].map((c) => f2(c[k])).join(' | ')} |`)
  }
  L.push('')
}

L.push('## 3. Effect op de analyse: rug-verplaatsing per haal')
L.push('')
L.push('Rug = horizontale afstand schouder t.o.v. heup (x_schouder − x_heup), positief naar achteren leunen. Verplaatsing = waarde bij de finish min waarde bij de catch van dezelfde haal, in T. "verschil" = MediaPipe − ground truth, en als % van de ground-truth-verplaatsing. De rug-bijdrage in de analyse is de snelheid van deze verplaatsing, dus een fout in de verplaatsing is een fout in de rug-bijdrage.')
L.push('')
L.push('| clip | haal | catch (s) | finish (s) | rug GT (T) | rug MediaPipe (T) | verschil (T) | verschil (% van GT) |')
L.push('|---|---|---|---|---|---|---|---|')
for (const r of results) {
  for (const e of r.effect) L.push(`| ${r.id} | ${e.stroke} | ${e.tCatch.toFixed(2)} | ${e.tFinish.toFixed(2)} | ${f2u(e.gt)} | ${f2u(e.mp)} | ${f2(e.diff)} | ${pct(e.pctOfGt)} |`)
  L.push(`| **${r.id}** | gem. | | | **${f2u(mean(r.effect.map((e) => e.gt)))}** | **${f2u(mean(r.effect.map((e) => e.mp)))}** | **${f2(mean(r.effect.map((e) => e.diff)))}** | **${pct(100 * mean(r.effect.map((e) => e.diff)) / mean(r.effect.map((e) => e.gt)))}** |`)
}
L.push('')

L.push('## 4. Romplengte (heup naar schouder) per frame')
L.push('')
L.push('Toets of een vaste romplengte realistisch is. CV = standaarddeviatie / gemiddelde. Fasegemiddelden als aandeel van de mediane GT-romplengte.')
L.push('')
L.push('| clip | bron | gemiddeld (px) | spreiding (px) | CV | min–max (px) | catch | drive | finish | recover |')
L.push('|---|---|---|---|---|---|---|---|---|---|')
for (const r of results) {
  for (const [k, nm] of [['gt', 'ground truth'], ['mp', 'MediaPipe']]) {
    const t = r.trunk[k]
    L.push(`| ${r.id} | ${nm} | ${t.mean.toFixed(1)} | ${t.sd.toFixed(1)} | ${pct(t.cv)} | ${t.min.toFixed(0)}–${t.max.toFixed(0)} | ${PHASES.map((ph) => f2u(r.trunk.byPhase[ph][k])).join(' | ')} |`)
  }
  L.push(`| ${r.id} | MediaPipe / GT | ${f2u(r.trunk.ratio)} | | | | | | | |`)
}
L.push('')

L.push('## 5. Bootreferentie t.o.v. de dol')
L.push('')
L.push('De dol zit vast aan de boot, dus (dol_x in de ground truth − horizontale bootverplaatsing van de automatische referentie) hoort constant te zijn. De tabel geeft de spreiding van dat verschil in T. "beweging dol" is de standaarddeviatie van de GT-dol-x over de frames (in T): wat de referentie moet volgen (de camera beweegt mee, dus dat is meestal groot). Bootkader = zoals de analyse het gebruikt (`buildBoatFrame`, gladgestreken, σ = 0,2 s); "romp" = romp-KLT (hull), "tik" = de puntvolger op het voetenbord (footTap, uit `eval/out/tap/*-pixels.json`). J06-boeg heeft geen eigen bootmeting: de boot van J06 (slag) is gebruikt, dus de dol van de boeg wordt vergeleken met de bootbeweging bij de heup van de slag.')
L.push('')
L.push('| clip | referentie | bron | gemeten frames | n | beweging dol (T) | spreiding verschil (T) | grootste afwijking (T) | verschil catch→finish per haal (T) |')
L.push('|---|---|---|---|---|---|---|---|---|')
for (const r of results) for (const k of ['hull', 'tap']) {
  const b = r.boat[k]
  if (!b) { L.push(`| ${r.id} | ${k === 'hull' ? 'romp' : 'tik'} | geen meting | | | | | | |`); continue }
  L.push(`| ${r.id} | ${k === 'hull' ? 'romp' : 'tik'} | ${b.source} | ${pct(100 * b.coverage)} | ${b.n} | ${f2u(b.moveGtSd)} | ${f2u(b.sdResidual)} | ${f2u(b.maxAbs)} | ${b.catchToFinish.map(f2).join(' / ')} |`)
}
L.push('')
L.push('Gemiddeld verschil per fase (T, t.o.v. de mediaan; een patroon per fase betekent dat de referentie meebeweegt met het lichaam):')
L.push('')
L.push('| clip | referentie | catch | drive | finish | recover |')
L.push('|---|---|---|---|---|---|')
for (const r of results) for (const k of ['hull', 'tap']) {
  const b = r.boat[k]
  if (!b) continue
  L.push(`| ${r.id} | ${k === 'hull' ? 'romp' : 'tik'} | ${PHASES.map((ph) => f2(b.byPhase[ph])).join(' | ')} |`)
}
L.push('')
L.push('## Duiding')
L.push('')
L.push('@@DUIDING@@')
L.push('')

let md = L.join('\n')
const dm = existsSync(MD_OUT) ? readFileSync(MD_OUT, 'utf8').match(/## Duiding\n\n([\s\S]*)$/) : null
// De duiding (handgeschreven) blijft staan bij opnieuw genereren, tenzij het bestand ontbreekt.
md = md.replace('@@DUIDING@@', dm && !dm[1].startsWith('@@') ? dm[1].trim() : '(nog te schrijven)')
mkdirSync(dirname(MD_OUT), { recursive: true })
writeFileSync(MD_OUT, md.endsWith('\n') ? md : md + '\n')
writeFileSync(JSON_OUT, JSON.stringify(results, null, 1))
console.log(`Geschreven: ${MD_OUT}\n            ${JSON_OUT}`)
