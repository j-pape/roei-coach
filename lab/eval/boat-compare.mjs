// Validatie van het romp-volgen (fase 1e.4): vergelijking met de Python-bootkaders van de andere ontwikkelaar en voor/na-tabel
// van de piekvolgorde per slag. Gebruik: node eval/boat-compare.mjs <export.json> <groundtruth.json> [<py-boat.json>]
// Vereist `npm run build:analysis`.
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [file, gtf, pyf] = process.argv.slice(2)
const doc = JSON.parse(readFileSync(file, 'utf8')), gt = JSON.parse(readFileSync(gtf, 'utf8'))
const W = doc.video.width, H = doc.video.height
const params = core.withDefaults(doc.analysis.params)
const tr = core.derive(doc.frames, { width: W, height: H }, params).tracks[0]
const q = (a, f) => { const s = a.filter((x) => x !== null && Number.isFinite(x)).sort((x, y) => x - y); return s.length ? s[Math.floor((s.length - 1) * f)] : null }
const med = (a) => q(a, 0.5)
const r0 = (v) => (v === null ? '–' : Math.round(v))
const r2 = (v) => (v === null ? '–' : v.toFixed(2))

const cycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
const times = doc.frames.map((f) => f.timeSec)
const boat = core.buildBoatFrame(doc.frames, 0, tr.side, W, H, params.boat)
console.log(`${file.split('/').pop()}: bron ${boat.source}, dekking ${(boat.coverage * 100).toFixed(1)}% van ${doc.frames.length} frames, ${cycles.length} slagen (coach)`)

// ---- vergelijking met de Python-kaders (tx, ty) ----
if (pyf) {
  const py = JSON.parse(readFileSync(pyf, 'utf8'))
  const byT = py.frames
  const dx = [], dy = [], both = []
  let j = 0
  for (let i = 0; i < doc.frames.length; i++) {
    const t = doc.frames[i].timeSec
    while (j + 1 < byT.length && Math.abs(byT[j + 1].timeSec - t) <= Math.abs(byT[j].timeSec - t)) j++
    const a = doc.frames[i].boat, b = byT[j]
    if (!a || !a.ok || !b.ok || Math.abs(b.timeSec - t) > 0.02) continue
    // beide kaders zijn t.o.v. hun eigen eerste frame: lijn uit op de mediaan van het verschil (constante verschuiving telt niet)
    dx.push(a.tx - b.tx); dy.push(a.ty - b.ty)
    both.push(i)
  }
  const mx = med(dx), my = med(dy)
  const ex = dx.map((v) => Math.abs(v - mx)), ey = dy.map((v) => Math.abs(v - my))
  console.log(`  t.o.v. Python (${both.length} frames waar beide ok): |dx| mediaan ${r2(med(ex))} px, p95 ${r2(q(ex, 0.95))} px; |dy| mediaan ${r2(med(ey))} px, p95 ${r2(q(ey, 0.95))} px (offset ${r2(mx)}, ${r2(my)})`)
  const myOk = doc.frames.filter((f) => f.boat?.ok).length / doc.frames.length
  const pyOk = byT.filter((f) => f.ok).length / byT.length
  console.log(`  ok-aandeel: TS ${(myOk * 100).toFixed(1)}%, Python ${(pyOk * 100).toFixed(1)}%`)
}

// ---- voor (heupgemiddelde) en na (romp-kader) ----
function table(label, bf) {
  const ser = core.segmentSeries(doc.frames, 0, tr.side, tr.direction, W, H, params.signals.minVisibility, undefined, bf)
  const qual = bf ? (c) => core.strokeQuality(bf, times, c.catchSec, c.finishSec, c.nextCatchSec, params.boat) : null
  const P = core.cycleProfiles(ser, cycles, undefined, undefined, qual).filter((p) => p.valid)
  const good = bf ? P.filter((p) => p.quality?.reliable) : P
  const sel = (arr) => ({
    d: [med(arr.map((p) => p.peakDrivePct.legs)), med(arr.map((p) => p.peakDrivePct.trunk)), med(arr.map((p) => p.peakDrivePct.arms))],
    r: [med(arr.map((p) => p.peakRecoveryPct.arms)), med(arr.map((p) => p.peakRecoveryPct.trunk)), med(arr.map((p) => p.peakRecoveryPct.legs))],
  })
  const all = sel(P), g = sel(good)
  const ord = (arr) => { const m = {}; for (const p of arr) { const v = core.sequenceChecks(p).drive; m[v] = (m[v] ?? 0) + 1 } return JSON.stringify(m) }
  const rec = (arr) => { const m = {}; for (const p of arr) { const v = core.sequenceChecks(p).recovery; m[v] = (m[v] ?? 0) + 1 } return JSON.stringify(m) }
  console.log(`  [${label}] slagen ${P.length}${bf ? `, betrouwbaar ${good.length}` : ''}`)
  console.log(`     alle slagen:  drive benen/rug/armen ${all.d.map(r0).join('/')}  recover armen/rug/benen ${all.r.map(r0).join('/')}  | drive ${ord(P)} recover ${rec(P)}`)
  if (bf) console.log(`     betrouwbaar:  drive benen/rug/armen ${g.d.map(r0).join('/')}  recover armen/rug/benen ${g.r.map(r0).join('/')}  | drive ${ord(good)} recover ${rec(good)}`)
  return P
}
table('voor: heupgemiddelde', null)
const P = table('na: romp-kader', boat)

// ---- heupbeweging in de boot per drive en beenhoek bij de finish ----
const lm = core.legModel(doc.frames, 0, tr.side, W, H, params.signals.minVisibility, undefined, cycles.map((c) => c.catchSec), boat)
const idx = tr.side === 'left' ? { hip: 23, knee: 25 } : { hip: 24, knee: 26 }
const near = (t) => { let b = 0; for (let i = 0; i < times.length; i++) if (Math.abs(times[i] - t) < Math.abs(times[b] - t)) b = i; return b }
const T = lm.torsoPx
const slide = [], finAng = [], catchAng = []
const ang = (a, b, c) => { const v1 = [a.x - b.x, a.y - b.y], v2 = [c.x - b.x, c.y - b.y]; return (Math.acos((v1[0] * v2[0] + v1[1] * v2[1]) / (Math.hypot(...v1) * Math.hypot(...v2))) * 180) / Math.PI }
for (const c of cycles) {
  const a = near(c.catchSec), b = near(c.finishSec)
  const ha = doc.frames[a].persons[0]?.smoothed[idx.hip], hb = doc.frames[b].persons[0]?.smoothed[idx.hip]
  if (ha && hb) slide.push(Math.abs((hb[0] - ha[0]) * W - (boat.offset[b].x - boat.offset[a].x)) / T)
  for (const [i, arr] of [[b, finAng], [a, catchAng]]) {
    const hp = doc.frames[i].persons[0]?.smoothed[idx.hip]
    if (hp && lm.knee[i] && lm.foot[i]) arr.push(ang({ x: hp[0] * W, y: hp[1] * H }, lm.knee[i], lm.foot[i]))
  }
}
console.log(`  heupverplaatsing in de boot per drive: mediaan ${r2(med(slide))} T (min ${r2(q(slide, 0))}, max ${r2(q(slide, 1))}); kniehoek (IK-model, boot-kader) catch ${r0(med(catchAng))} graden, finish ${r0(med(finAng))} graden`)
console.log(`  anker: ${lm.anchorInfo.used} (${lm.anchorInfo.boatSource}); verschil enkels/catchregel ${lm.anchorInfo.disagreementT === null ? '–' : lm.anchorInfo.disagreementT.toFixed(2)} T`)
const qs = P.map((p) => p.quality)
console.log(`  stroke-kwaliteit: ok-aandeel mediaan ${r2(med(qs.map((x) => x?.okFraction ?? null)))}; onzeker ${qs.filter((x) => x && !x.reliable).length}/${qs.length}`)

// ---- plausibiliteit per slag (fase 1e.6): gekozen bron en gefaalde controles ----
{
  const A = core.assessedProfiles(doc.frames, 0, tr.side, tr.direction, W, H, params.signals.minVisibility, cycles, params.boat)
  const f = (v, d = 2) => (v === null || v === undefined ? '–' : v.toFixed(d))
  for (const p of A.profiles) {
    const qq = p.quality, m = qq.metrics ?? {}
    console.log(`  slag ${p.strokeIndex + 1}: bron ${qq.source}${qq.reliable ? '' : ' ONZEKER'} slide ${f(m.slideT)} T, knie finish ${f(m.finishKneeDeg, 0)} catch ${f(m.catchKneeDeg, 0)}, mono ${f(m.monotonic)}, enkelspreiding ${f(m.ankleSpreadT)} T; gefaald (hull): ${(qq.hullChecks ?? []).join(',') || '-'}${qq.checks?.length ? ' | gebruikt: ' + qq.checks.join(',') : ''}`)
  }
  const V = A.profiles.filter((p) => p.valid)
  const rel = V.filter((p) => p.quality.reliable)
  const med2 = (arr) => med(arr)
  const ord = (arr) => { const m = {}; for (const p of arr) { const v = core.sequenceChecks(p).drive; m[v] = (m[v] ?? 0) + 1 } return JSON.stringify(m) }
  console.log(`  GEKOZEN: ${V.length} slagen, betrouwbaar ${rel.length} (hull ${V.filter((p) => p.quality.source === 'hull' && p.quality.reliable).length}, heupgem. ${V.filter((p) => p.quality.source === 'hipMean' && p.quality.reliable).length}, onzeker ${V.length - rel.length})`)
  console.log(`  betrouwbare slagen: drive benen/rug/armen ${[med2(rel.map((p) => p.peakDrivePct.legs)), med2(rel.map((p) => p.peakDrivePct.trunk)), med2(rel.map((p) => p.peakDrivePct.arms))].map(r0).join('/')} ${ord(rel)}`)
  const cov = (a) => a.filter((v) => v !== null).length / a.length
  console.log(`  armdekking per slag: ${A.profiles.map((p) => cov(p.arms).toFixed(2)).join(' ')}`)
}
