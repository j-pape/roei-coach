// Aanvulling op landmark-drift.mjs (alleen meten): constante offset versus drift binnen de haal, rug-verplaatsing per haal,
// romplengte (idee A: vaste romplengte), hand-offset (model-pols naar vuist op het handvat) en schatting van idee A.
// Gebruik: node eval/landmark-drift-extra.mjs [--md out/landmark-drift-extra.md]
import { readFileSync, writeFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { chooseSlot } from './score.mjs'
import { DRIFT_CLIPS } from './drift-clips.mjs'
const args = process.argv.slice(2)
const VARIANT = args.includes('--variant') ? args[args.indexOf('--variant') + 1] : null // landmarks uit out/variants/<v>/<clip>.json (zie input-variants.mjs)
const ROOT = args.includes('--root') ? args[args.indexOf('--root') + 1] : 'out/variants' // map met <variant>/<clip>.json (bijv. out/pinned)
const MD = resolve(import.meta.dirname, args.includes('--md') ? args[args.indexOf('--md') + 1] : VARIANT ? `${ROOT}/${VARIANT}-extra.md` : 'out/landmark-drift-extra.md')
const load = (p) => JSON.parse(readFileSync(resolve(import.meta.dirname, p), 'utf8'))
const nz = (a) => a.filter((v) => v !== null && Number.isFinite(v))
const mean = (a) => { a = nz(a); return a.length ? a.reduce((s, x) => s + x, 0) / a.length : null }
const sd = (a) => { a = nz(a); if (a.length < 2) return null; const m = mean(a); return Math.sqrt(a.reduce((s, x) => s + (x - m) ** 2, 0) / (a.length - 1)) }
const med = (a) => { a = nz(a).sort((x, y) => x - y); if (!a.length) return null; const m = a.length >> 1; return a.length % 2 ? a[m] : (a[m - 1] + a[m]) / 2 }
const f2 = (v) => (v === null || !Number.isFinite(v) ? '–' : (v >= 0 ? '+' : '−') + Math.abs(v).toFixed(2))
const f2u = (v) => (v === null || !Number.isFinite(v) ? '–' : v.toFixed(2))
const pct = (v) => (v === null || !Number.isFinite(v) ? '–' : `${v >= 0 ? '+' : '−'}${Math.abs(Math.round(v))}%`)
const PH = ['catch', 'drive', 'finish', 'recovery'], PHN = { catch: 'catch', drive: 'drive', finish: 'finish', recovery: 'recover' }
const IDX = { left: { shoulder: 11, hip: 23, wrist: 15 }, right: { shoulder: 12, hip: 24, wrist: 16 } }
const J = ['shoulder', 'hip', 'wrist']
const NAME = { shoulder: 'schouder', hip: 'heup', wrist: 'hand' }
function nearest(frames, t, tol) { let lo = 0, hi = frames.length - 1; while (lo < hi) { const m = (lo + hi) >> 1; if (frames[m].timeSec < t) lo = m + 1; else hi = m } if (lo > 0 && Math.abs(frames[lo - 1].timeSec - t) <= Math.abs(frames[lo].timeSec - t)) lo--; return Math.abs(frames[lo].timeSec - t) <= tol ? lo : -1 }
const res = []
for (const c of DRIFT_CLIPS) {
  const doc = load(VARIANT ? `${ROOT}/${VARIANT}/${c.id}.json` : c.exp), gt = load(c.gt), W = doc.video.width, H = doc.video.height, fps = doc.analysis.fps || 30
  const ix = IDX[gt.side], dir = doc.tracks?.[0]?.direction ?? 1, slot = chooseSlot(doc, gt).slot
  const rows = []; let stroke = -1
  for (const f of gt.jointFrames.filter((q) => q.joints.oarlock && q.joints.shoulder && q.joints.hip)) {
    if (f.tag === 'catch') stroke++
    const i = nearest(doc.frames, f.timeSec, 1.5 / fps), p = i >= 0 ? doc.frames[i].persons[slot] : null
    if (!p || stroke < 0) continue
    const lm = p.smoothed
    const g = {}, m = {}
    for (const j of J) { g[j] = f.joints[j] ? { x: f.joints[j].x * W, y: f.joints[j].y * H } : null; m[j] = { x: lm[ix[j]][0] * W, y: lm[ix[j]][1] * H } }
    rows.push({ tag: f.tag, stroke, g, m })
  }
  const Tgt = rows.map((r) => Math.hypot(r.g.shoulder.x - r.g.hip.x, r.g.shoulder.y - r.g.hip.y)), T0 = med(Tgt)
  const Tmp = rows.map((r) => Math.hypot(r.m.shoulder.x - r.m.hip.x, r.m.shoulder.y - r.m.hip.y)), Tmed = med(Tmp)
  for (const r of rows) {
    const L = Math.hypot(r.g.shoulder.x - r.g.hip.x, r.g.shoulder.y - r.g.hip.y)
    const u = { x: (r.g.shoulder.x - r.g.hip.x) / L, y: (r.g.shoulder.y - r.g.hip.y) / L }
    let n = { x: -u.y, y: u.x }; if (n.x * dir < 0) n = { x: -n.x, y: -n.y }
    r.err = {}
    for (const j of J) { const e = { x: r.m[j].x - r.g[j].x, y: r.m[j].y - r.g[j].y }; r.err[j] = { along: (e.x * u.x + e.y * u.y) / T0, perp: (e.x * n.x + e.y * n.y) / T0, dx: (e.x * dir) / T0, dy: e.y / T0 } }
    // hand: model -> GT (vuist), in de romp-as, horizontaal/verticaal
    const h = { x: r.g.wrist.x - r.m.wrist.x, y: r.g.wrist.y - r.m.wrist.y }
    r.hand = { along: (h.x * u.x + h.y * u.y) / T0, perp: (h.x * n.x + h.y * n.y) / T0, fwd: (h.x * dir) / T0, down: h.y / T0 }
    r.Tg = L; r.Tm = Math.hypot(r.m.shoulder.x - r.m.hip.x, r.m.shoulder.y - r.m.hip.y)
    // romphoek ten opzichte van de verticaal, positief = schouder achter de heup (t.o.v. kijkrichting)
    const ang = (s, h) => Math.atan2(-(s.x - h.x) * dir, -(s.y - h.y))
    r.angG = ang(r.g.shoulder, r.g.hip); r.angM = ang(r.m.shoulder, r.m.hip)
  }
  const ph = {}
  for (const j of J) { ph[j] = {}; for (const p of PH) { const e = rows.filter((r) => r.tag === p); ph[j][p] = { n: e.length, along: mean(e.map((r) => r.err[j].along)), perp: mean(e.map((r) => r.err[j].perp)), dx: mean(e.map((r) => r.err[j].dx)), dy: mean(e.map((r) => r.err[j].dy)), within: Math.sqrt(mean(['along', 'perp'].map((k) => { const v = sd(e.map((r) => r.err[j][k])); return v === null ? null : v * v })) ) } } }
  const sum = {}
  for (const j of J) { const all = rows.map((r) => r.err[j]); sum[j] = {}; for (const k of ['along', 'perp', 'dx', 'dy']) { const pm = PH.map((p) => ph[j][p][k]); sum[j][k] = { mean: mean(all.map((e) => e[k])), sd: sd(all.map((e) => e[k])), spread: Math.max(...pm) - Math.min(...pm), pm } } }
  // rug-verplaatsing per haal (catch -> finish), GT, MediaPipe, idee A
  const nS = Math.max(...rows.map((r) => r.stroke)) + 1, backs = []
  const bx = (p) => (p.shoulder.x - p.hip.x) * -dir
  for (let s = 0; s < nS; s++) {
    const a = rows.find((r) => r.stroke === s && r.tag === 'catch'), z = rows.find((r) => r.stroke === s && r.tag === 'finish'); if (!a || !z) continue
    const gt_ = (bx(z.g) - bx(a.g)) / T0, mp_ = (bx(z.m) - bx(a.m)) / T0
    const A_mp = (Tmed * (Math.sin(z.angM) - Math.sin(a.angM))) / T0 * -1 * -1 // vaste MP-mediaan-romplengte x sin(hoek)
    const A_gt = (T0 * (Math.sin(z.angM) - Math.sin(a.angM))) / T0
    // positief = naar achteren leunen: rug = (sx-hx)*-dir = -sin(hoek)*... bepaal teken via vergelijking met bx
    backs.push({ s: s + 1, gt: gt_, mp: mp_, aMp: (Tmed * (Math.sin(z.angM) - Math.sin(a.angM))) / T0, aGt: (T0 * (Math.sin(z.angG) - Math.sin(a.angG))) / T0 })
  }
  // romplengte
  const cv = (a) => 100 * sd(a) / mean(a)
  const byPh = (k) => Object.fromEntries(PH.map((p) => [p, mean(rows.filter((r) => r.tag === p).map((r) => r[k])) / T0]))
  // hand
  const hs = {}
  for (const k of ['along', 'perp', 'fwd', 'down']) hs[k] = { mean: mean(rows.map((r) => r.hand[k])), sd: sd(rows.map((r) => r.hand[k])), pm: PH.map((p) => mean(rows.filter((r) => r.tag === p).map((r) => r.hand[k]))) }
  res.push({ id: c.id, label: c.label, T0, n: rows.length, ph, sum, backs, trunk: { cvG: cv(Tgt), cvM: cv(Tmp), mG: mean(Tgt), mM: mean(Tmp), ratio: mean(rows.map((r) => r.Tm / r.Tg)), byG: byPh('Tg'), byM: byPh('Tm') }, hs })
}
const L = []
L.push('# Aanvulling meetlat: constante offset versus drift, rug, romplengte, hand en idee A (goedgekeurde GT)', '')
L.push('Alle waarden in romplengtes T (mediane GT-romplengte van de clip), MediaPipe (gladgestreken) min GT. "langs" = langs de GT-romp-as (heup naar schouder, positief = MediaPipe hoger op de romp), "loodrecht" = positief naar de kijkrichting. "constante offset" = gemiddelde over alle 30 frames; "drift" = verschil tussen hoogste en laagste fasegemiddelde (catch, drive, finish, recover) en de spreiding binnen een fase.', '')
L.push('## 1. Per punt en fase', '')
for (const j of J) {
  L.push(`### ${NAME[j]}`, '', '| clip | maat | catch | drive | finish | recover | constante offset (gem.) | drift (max−min fase) | spreiding binnen fase |', '|---|---|---|---|---|---|---|---|---|')
  for (const r of res) for (const [k, nm] of [['along', 'langs'], ['perp', 'loodrecht']]) L.push(`| ${r.id} | ${nm} | ${r.sum[j][k].pm.map(f2).join(' | ')} | ${f2(r.sum[j][k].mean)} | ${f2u(r.sum[j][k].spread)} | ${f2u(Math.sqrt(mean(PH.map((p) => (r.ph[j][p].within ?? 0) ** 2))))} |`)
  L.push('')
}
L.push('Samenvatting drift (gemiddelde over de 4 clips) per punt, in T:', '', '| punt | drift langs | drift loodrecht | constante offset langs | constante offset loodrecht |', '|---|---|---|---|---|')
for (const j of J) L.push(`| ${NAME[j]} | ${f2u(mean(res.map((r) => r.sum[j].along.spread)))} | ${f2u(mean(res.map((r) => r.sum[j].perp.spread)))} | ${f2(mean(res.map((r) => r.sum[j].along.mean)))} | ${f2(mean(res.map((r) => r.sum[j].perp.mean)))} |`)
L.push('', '## 2. Rug-verplaatsing per haal (catch naar finish, positief = naar achteren leunen, in T)', '', '| clip | haal | GT | MediaPipe | fout (T) | fout (% GT) | idee A (MP-hoek x vaste MP-romplengte) | fout A (T) | fout A (% GT) |', '|---|---|---|---|---|---|---|---|---|')
const allE = [], allEA = []
for (const r of res) { for (const b of r.backs) { allE.push(100 * (b.mp - b.gt) / b.gt); allEA.push(100 * (b.aMp - b.gt) / b.gt); L.push(`| ${r.id} | ${b.s} | ${f2u(b.gt)} | ${f2u(b.mp)} | ${f2(b.mp - b.gt)} | ${pct(100 * (b.mp - b.gt) / b.gt)} | ${f2u(b.aMp)} | ${f2(b.aMp - b.gt)} | ${pct(100 * (b.aMp - b.gt) / b.gt)} |`) } L.push(`| **${r.id}** | gem. | ${f2u(mean(r.backs.map((b) => b.gt)))} | ${f2u(mean(r.backs.map((b) => b.mp)))} | ${f2(mean(r.backs.map((b) => b.mp - b.gt)))} | ${pct(100 * mean(r.backs.map((b) => b.mp - b.gt)) / mean(r.backs.map((b) => b.gt)))} | ${f2u(mean(r.backs.map((b) => b.aMp)))} | ${f2(mean(r.backs.map((b) => b.aMp - b.gt)))} | ${pct(100 * mean(r.backs.map((b) => b.aMp - b.gt)) / mean(r.backs.map((b) => b.gt)))} |`) }
L.push('', `Alle 12 halen: MediaPipe-fout ${pct(Math.min(...allE))} tot ${pct(Math.max(...allE))} (gem. absoluut ${Math.round(mean(allE.map(Math.abs)))}%); idee A ${pct(Math.min(...allEA))} tot ${pct(Math.max(...allEA))} (gem. absoluut ${Math.round(mean(allEA.map(Math.abs)))}%). Baseline (oude GT): −20% tot +36%.`, '')
const eG = res.flatMap((r) => r.backs.map((b) => 100 * (b.aGt - b.gt) / b.gt)); L.push(`Controle: met de GT-hoek en de vaste GT-mediaan-romplengte (isoleert alleen het effect van een vaste lengte) is de fout ${pct(Math.min(...eG))} tot ${pct(Math.max(...eG))} (gem. absoluut ${Math.round(mean(eG.map(Math.abs)))}%).`, '')
L.push('## 3. Romplengte (heup naar schouder)', '', '| clip | GT gem. (px) | GT CV | MediaPipe gem. (px) | MP CV | MP/GT | GT catch/drive/finish/recover (aandeel van mediaan) | MP idem |', '|---|---|---|---|---|---|---|---|')
for (const r of res) L.push(`| ${r.id} | ${r.trunk.mG.toFixed(1)} | ${Math.round(r.trunk.cvG)}% | ${r.trunk.mM.toFixed(1)} | ${Math.round(r.trunk.cvM)}% | ${f2u(r.trunk.ratio)} | ${PH.map((p) => f2u(r.trunk.byG[p])).join(' / ')} | ${PH.map((p) => f2u(r.trunk.byM[p])).join(' / ')} |`)
L.push('', '## 4. Hand: model-pols naar vuist op het handvat (GT − MediaPipe, in T)', '', 'Vector in de romp-as (langs, loodrecht) en in boot/beeld (voren = kijkrichting, omlaag). "gem." = gemiddelde, "sd" = spreiding over de 30 frames; per fase het gemiddelde.', '', '| clip | maat | gem. | sd | catch | drive | finish | recover |', '|---|---|---|---|---|---|---|---|')
for (const r of res) for (const [k, nm] of [['fwd', 'voren (beeld)'], ['down', 'omlaag (beeld)'], ['along', 'langs romp'], ['perp', 'loodrecht romp']]) L.push(`| ${r.id} | ${nm} | ${f2(r.hs[k].mean)} | ${f2u(r.hs[k].sd)} | ${r.hs[k].pm.map(f2).join(' | ')} |`)
L.push('')
writeFileSync(MD, L.join('\n') + '\n')
writeFileSync(MD.replace(/\.md$/, '.json'), JSON.stringify(res, null, 1))
console.log('klaar', MD)
