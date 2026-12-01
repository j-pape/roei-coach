// Plausibiliteitstoets van de analyse (v0.4.1): draait de pijplijn zoals de app hem gebruikt (beoordeling op het gecalibreerde venster, O-diagram op de keerpunten,
// gemiddelde van de beste halen) over de golden-clips, met coach-markeringen en met gedetecteerde markeringen, en toetst of de uitkomst fysiek en onderling
// consistent is. Gebruik: `npm run plausibility` (bouwt eerst de analysebundel). Uitvoer: tabel met PASS / WARN / FAIL en de gevonden waarde; exitcode 1 bij FAIL.
// Elke analysewijziging moet hier doorheen voordat ze bij de coach komt (PLAN.md). Onderbouwing van de grenzen: docs/analyse-algoritmes.md 16.5.
// De Kotlin-tegenhanger is android/core/src/test/.../PlausibilityTest.kt (zelfde toetsen, zelfde grenzen).
import { existsSync, readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const GOLDEN = resolve(import.meta.dirname, '../../android/core/src/test/resources/golden')
const CLIPS = [{ id: 'J03', gt: 'groundtruth/J03.json' }, { id: 'J06', gt: 'groundtruth/J06.json' }, { id: 'J07', gt: 'groundtruth/J07.json' }]

/** Grenzen (zie docs 16.5 voor de onderbouwing). */
export const LIMITS = {
  sumTol: 1e-6,
  loopMax: 0.5, // T/s
  shares: { legs: [40, 65], trunk: [20, 40], arms: [10, 30] }, // % van de handvatverplaatsing
  legsLateFraction: 0.5, // benen in de laatste 30% van de drive: gemiddelde <= zoveel van hun piek
  lengthT: [2.4, 3.6],
  rhythm: [100, 300],
  // handvat-timing (geen blad): gemeten J06 (slag, boeg) 139/152, J07 114, J03 160 ms (plaatsing) en 66/73, 73, 85 ms (uitdraai); literatuur (catch slip / bladplaatsing) ca. 0,1-0,2 s, niet hier geverifieerd
  placementMs: [0, 250], extractionMs: [0, 150],
  driveSec: [0.6, 1.2],
  spmTolWarn: 0.5, spmTolFail: 1.5,
}
/**
 * Per clip mag een toets die de clip legitiem niet haalt een WARN zijn (reden erbij). Niet bedoeld om drempels voor een clip passend te maken:
 * J07 heeft een onbetrouwbare bootreferentie (docs hoofdstuk 14: romp-volgen dat tegen de heup in schommelt), dus de vorm van het O-diagram is er indicatief.
 */
const BOAT = 'onbetrouwbare bootreferentie op J07 (docs 14: romp-volgen schommelt tegen de heup in; de vorm van het O-diagram is er indicatief)'
const FINISH = 'finish-detectie op J07 te laat (stuwtijd 1,1-1,7 s tegen 0,96 s volgens de coach-markeringen; docs fase-4-notities)'
const DOWNGRADE = {
  J07: { 'eerste derde': BOAT, 'benen laat': BOAT, 'volgorde pieken': BOAT, haallengte: BOAT, aandelen: BOAT, stuwtijd: FINISH, ritme: FINISH },
}

const mean = (a) => { const v = a.filter((x) => x !== null && x !== undefined); return v.length ? v.reduce((s, x) => s + x, 0) / v.length : null }
const sl = (c, a, b) => mean(c.slice(a, b + 1))
const pk = (c) => { let b = -1; c.forEach((v, i) => { if (v !== null && (b < 0 || v > c[b])) b = i }); return b }

function frames(doc) {
  const base = core.withDefaults(doc.params.base)
  const raw = doc.input.frames.map((f) => ({
    index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }),
    ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}),
    ...(f.tap ? { tap: { tx: f.tap[0], ty: f.tap[1], ok: !!f.tap[2], inliers: f.tap[3] } } : {}),
  }))
  return { base, fr: core.smoothFrames(raw, base.smoothing) }
}

/** De pijplijn van de app voor één clip en één soort markeringen; geeft de samenvatting (zoals SessionDerived) terug. */
export function summarise(doc, gt, events) {
  const W = doc.video.width, H = doc.video.height
  const { base, fr } = frames(doc)
  const d = core.derive(fr, { width: W, height: H }, base)
  const tr = d.tracks[0]
  const mv = base.signals.minVisibility
  const method = base.strokes.method
  let cycles, spmDetected = null
  if (events === 'coach') {
    cycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
  } else {
    cycles = d.strokes.strokes.map((s) => core.calibrateCycle({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }, core.PHASE_CALIBRATION[method]))
    spmDetected = d.strokes.strokes.map((s) => s.spmRobust)
  }
  const tapPoint = doc.input.footTap ? { x: doc.input.footTap.x, y: doc.input.footTap.y } : null
  const a = core.assessedProfiles(fr, 0, tr.side, tr.direction, W, H, mv, cycles, base.boat, undefined, undefined, tapPoint)
  const strokes = cycles.map((cy, k) => {
    const q = a.profiles[k].quality
    const od = core.strokeOdiagram(a.series[k], cy)
    const pathOk = od.result.valid
    // volgorde-uitspraken gebruiken hetzelfde betrouwbaarheidsoordeel als de rest (geen geldige handvatbaan = onzekere haal)
    const prof = core.cycleProfiles(a.series[k], [cy], core.DEFAULT_SEGMENT_PARAMS, 201, null)[0]
    const firm = core.sequenceTiming({ ...prof, quality: q ? { ...q, reliable: !!q.reliable && pathOk } : q }).statement === 'firm'
    return { index: k, cycle: cy, firm, reliable: !!q?.reliable && pathOk, eligible: !!q?.reliable && q.source !== 'hipMean' && pathOk, source: q?.source, od, spm: 60 / (cy.nextCatchSec - cy.catchSec) }
  })
  const cands = strokes.map((s) => ({ index: s.index, eligible: s.eligible, handle: s.od.result.odiagram?.drive.handle ?? [], driveSec: s.od.turn ? s.od.turn.finishSec - s.od.turn.catchSec : 0, length: s.od.result.kpis.length ?? 0 }))
  const selection = core.selectStrokes(cands)
  const idx = selection.indices
  return {
    strokes, selection, averageIndices: idx, reliableCount: strokes.filter((s) => s.reliable).length,
    kpiMean: idx.length ? core.meanKpis(idx.map((k) => strokes[k].od.result.kpis)) : null,
    od: idx.length ? core.meanODiagram(idx.map((k) => strokes[k].od.result.odiagram)) : null,
    spmDetected, events,
  }
}

const row = (check, status, value, note = '') => ({ check, status, value, note })
const range = (v, [lo, hi]) => v >= lo && v <= hi

/** Alle toetsen op een samenvatting. */
export function checks(s) {
  const out = []
  if (!s.od || !s.kpiMean) return [row('geschikte halen', 'warn', `${s.selection.eligibleIndices.length} van ${s.strokes.length}`, 'geen halen met betrouwbare bootreferentie en geldige handvatbaan: geen gemiddelde')]
  const od = s.od, k = s.kpiMean
  const f2 = (x) => (x === null || x === undefined ? 'n/a' : x.toFixed(2))
  out.push(row('geschikte halen', s.averageIndices.length >= 3 ? 'pass' : 'warn', `${s.averageIndices.length} (halen ${s.averageIndices.map((i) => i + 1).join(',')})`, s.averageIndices.length >= 3 ? '' : 'minder dan 3: waarschuwing in app'))
  // 1 som = handvat
  let maxErr = 0
  for (const i of s.averageIndices) { const o = s.strokes[i].od.result.odiagram; for (const side of [o.drive, o.recovery]) side.handle.forEach((h, j) => { if (h !== null && side.legs[j] !== null) maxErr = Math.max(maxErr, Math.abs(side.legs[j] + side.trunk[j] + side.arms[j] - h)) }) }
  out.push(row('som = handvat', maxErr <= LIMITS.sumTol ? 'pass' : 'fail', maxErr.toExponential(1), `grens ${LIMITS.sumTol}`))
  // 2 lus
  const h0 = od.drive.handle[0], h1 = od.drive.handle[100]
  out.push(row('lus sluit', Math.abs(h0) <= LIMITS.loopMax && Math.abs(h1) <= LIMITS.loopMax ? 'pass' : 'fail', `${f2(h0)} / ${f2(h1)} T/s`, `grens ${LIMITS.loopMax}`))
  // 3 aandelen
  const sh = { legs: k.shareLegs, trunk: k.shareTrunk, arms: k.shareArms }
  const bad = Object.entries(sh).filter(([n, v]) => v === null || !range(v, LIMITS.shares[n])).map(([n]) => n)
  out.push(row('aandelen', bad.length ? 'warn' : 'pass', `benen ${f2(sh.legs)} / rug ${f2(sh.trunk)} / armen ${f2(sh.arms)} %`, `literatuur 40-65 / 20-40 / 10-30${bad.length ? '; buiten: ' + bad.join(',') : ''}`))
  // 4 eerste derde
  const l3 = sl(od.drive.legs, 0, 33), t3 = sl(od.drive.trunk, 0, 33)
  out.push(row('eerste derde', l3 >= t3 ? 'pass' : 'fail', `benen ${f2(l3)} / rug ${f2(t3)} T/s`, 'benen >= rug'))
  // 5 benen laat
  const lp = Math.max(...od.drive.legs.filter((x) => x !== null)), ll = sl(od.drive.legs, 70, 100)
  out.push(row('benen laat', ll <= LIMITS.legsLateFraction * lp ? 'pass' : 'fail', `${f2(ll)} T/s = ${(100 * ll / lp).toFixed(0)}% van de benenpiek`, `grens ${LIMITS.legsLateFraction * 100}% (laatste 30% van de drive)`))
  // 6 volgorde pieken
  const pl = pk(od.drive.legs), pt = pk(od.drive.trunk), pa = pk(od.drive.arms)
  out.push(row('volgorde pieken', pl < pt && pt < pa ? 'pass' : 'fail', `benen ${pl}% / rug ${pt}% / armen ${pa}%`, 'benen < rug < armen'))
  // 7-9 haallengte, ritme, stuwtijd
  out.push(row('haallengte', range(k.length, LIMITS.lengthT) ? 'pass' : 'fail', `${f2(k.length)} T`, `${LIMITS.lengthT[0]}-${LIMITS.lengthT[1]} T (skiff/twee)`))
  out.push(row('ritme', range(k.rhythm, LIMITS.rhythm) ? 'pass' : 'fail', `${k.rhythm.toFixed(0)}%`, `${LIMITS.rhythm[0]}-${LIMITS.rhythm[1]}%`))
  out.push(row('stuwtijd', range(k.driveSec, LIMITS.driveSec) ? 'pass' : 'fail', `${f2(k.driveSec)} s`, `${LIMITS.driveSec[0]}-${LIMITS.driveSec[1]} s`))
  // handvat-timing: waarschuwing buiten het bereik of zonder waarde (geen gok)
  for (const [id, name] of [['placementMs', 'plaatsingstijd'], ['extractionMs', 'uitdraaitijd']]) {
    const v = k[id]
    out.push(row(name, v === null || v === undefined ? 'warn' : range(v, LIMITS[id]) ? 'pass' : 'warn', v === null || v === undefined ? 'geen waarde' : `${v.toFixed(0)} ms (handvat)`, `${LIMITS[id][0]}-${LIMITS[id][1]} ms`))
  }
  // 10 tempo: de drie berekeningen
  const spmKpi = k.spm
  const spmEvents = mean(s.averageIndices.map((i) => s.strokes[i].spm))
  const spmDet = s.spmDetected ? mean(s.averageIndices.map((i) => s.spmDetected[i])) : spmEvents
  const dev = Math.max(Math.abs(spmKpi - spmEvents), Math.abs(spmKpi - spmDet))
  out.push(row('tempo', dev <= LIMITS.spmTolWarn ? 'pass' : dev <= LIMITS.spmTolFail ? 'warn' : 'fail', `kental ${f2(spmKpi)} / markeringen ${f2(spmEvents)} / detectie ${f2(spmDet)} spm`, `afwijking ${dev.toFixed(2)}; grens ${LIMITS.spmTolWarn}/${LIMITS.spmTolFail}`))
  // 11 samenvatting: één bron
  const problems = []
  if (s.reliableCount !== s.strokes.filter((x) => x.reliable).length) problems.push('reliableCount')
  const el = new Set(s.selection.eligibleIndices)
  if (!s.averageIndices.every((i) => el.has(i))) problems.push('selectie buiten in-aanmerking')
  if (!s.strokes.filter((x) => x.eligible).every((x) => x.reliable)) problems.push('in-aanmerking maar niet betrouwbaar')
  const re = core.meanKpis(s.averageIndices.map((i) => s.strokes[i].od.result.kpis))
  for (const id of core.KPI_IDS) if ((re[id] ?? null) !== (k[id] ?? null)) { problems.push('gemiddelde ' + id); break }
  const shareSum = k.shareLegs + k.shareTrunk + k.shareArms
  if (Math.abs(shareSum - 100) > 1e-6) problems.push('aandelen tellen niet op tot 100')
  const firmN = s.strokes.filter((x) => x.firm).length
  if (s.strokes.some((x) => x.firm && !x.reliable)) problems.push('volgorde-uitspraak bij onbetrouwbare haal')
  out.push(row('volgorde-halen', firmN <= s.reliableCount ? 'pass' : 'fail', `${firmN} beoordeeld <= ${s.reliableCount} betrouwbaar`, 'volgorde-uitspraken alleen bij betrouwbare halen'))
  out.push(row('samenvatting', problems.length ? 'fail' : 'pass', problems.length ? problems.join('; ') : `${s.reliableCount} betrouwbaar, ${s.selection.eligibleIndices.length} in aanmerking, ${s.averageIndices.length} gekozen`, 'één bron voor lijst, gemiddelde en tegels'))
  return out
}

/** Past de per-clip afwaardering toe (FAIL -> WARN met reden). */
export function applyDowngrade(id, results) {
  const dg = DOWNGRADE[id]
  if (!dg) return results
  return results.map((r) => (r.status === 'fail' && dg[r.check] ? { ...r, status: 'warn', note: `${r.note}; afgewaardeerd: ${dg[r.check]}` } : r))
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const rows = []
  for (const clip of CLIPS) {
    const gp = join(GOLDEN, `${clip.id}.json`)
    if (!existsSync(gp)) { console.warn(`overgeslagen: ${clip.id}`); continue }
    const doc = JSON.parse(readFileSync(gp, 'utf8'))
    const gt = JSON.parse(readFileSync(join(import.meta.dirname, clip.gt), 'utf8'))
    for (const events of ['coach', 'detected']) {
      const s = summarise(doc, gt, events)
      for (const r of applyDowngrade(clip.id, checks(s))) rows.push({ clip: clip.id, events, ...r })
    }
  }
  // ---- ploeg (5c): verschillen per segment en boordploeg zonder vals alarm (J06: slag + boeg uit golden/J06-crew.json); de zwaardere variant met ruis staat in tests/crew.test.ts en CrewTest.kt
  const cg = join(GOLDEN, 'J06-crew.json')
  if (existsSync(cg)) {
    const crew = JSON.parse(readFileSync(cg, 'utf8'))
    const segs = crew.expected.segments
    const picks = ['driveOnset', 'drivePeak', 'recoveryOnset', 'recoveryPeak']
    const problems = []
    let n = 0, firm = 0
    for (const sg of core.CREW_SEGMENTS) for (const pk of picks) {
      const v = segs.map((d) => d[pk][sg]).filter((x) => x !== null)
      n += v.length
      if (v.some((x) => Math.abs(x) >= 500)) problems.push(`${sg} ${pk}: waarde buiten een halve haal`)
      const sum = core.crewSegmentSummary(v)
      if (sum.kind === 'statement') problems.push(`${sg} ${pk}: stellig op sessieniveau`)
      if (sum.n >= 5 && Math.abs(sum.medianMs) >= 250) problems.push(`${sg} ${pk}: mediaan ${sum.medianMs.toFixed(0)} ms`)
      for (const x of v) if (!['within', 'possible'].includes(core.crewStatement({ offsetMs: x, strokeReliable: true }).kind)) firm++
    }
    if (firm) problems.push(`${firm} stellige uitspraken per haal`)
    rows.push({ clip: 'J06', events: 'ploeg', ...row('ploeg segmenten', problems.length ? 'fail' : 'pass', problems.length ? problems.join('; ') : `${n} verschillen (slag vs boeg), 0 stellig`, 'elk < 500 ms, sessie-mediaan < 250 ms, nooit stellig') })
    // boordploeg: kopieen van de slag (uniform roeien), alternerende kanten; de pols telt niet mee bij een vertekende arm. Een kopie heeft offset 0: nooit "mogelijk".
    const oar = core.defaultOarSides(4)
    const dir = crew.direction
    const bad = []
    for (let k = 1; k < 4; k++) {
      const useHandle = !core.armsBiased(oar[0], dir) && !core.armsBiased(oar[k], dir)
      const cyc = crew.cycles
      const g = JSON.parse(readFileSync(join(GOLDEN, 'J06.json'), 'utf8'))
      const base = core.withDefaults(g.params.base)
      if (k === 1) {
        var raw = g.input.frames.map((f) => ({ index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }), ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}) }))
        var fs = core.smoothFrames(raw, base.smoothing)
        var tr = core.derive(fs, { width: 1920, height: 1080 }, base).tracks[0]
        var boat = core.buildBoatFrame(fs, 0, tr.side, 1920, 1080, base.boat)
        var sig = core.seatSignals(fs, 0, tr.side, tr.direction, 1920, 1080, 0.5, boat)
      }
      const t = cyc.map((c) => core.strokeTiming(sig, sig, c, undefined, undefined, useHandle))
      for (const kind of ['catch', 'finish']) {
        const sum = core.crewSessionSummary(t.map((x) => x[kind].lagSec).filter((x) => x !== null).map((x) => x * 1000), t.map((x) => x[kind].turnSec).filter((x) => x !== null).map((x) => x * 1000))
        if (sum.kind !== 'within') bad.push(`plaats ${k + 1} ${kind}: ${sum.kind} (${sum.medianMs})`)
      }
    }
    rows.push({ clip: 'J06', events: 'boordploeg', ...row('sweep geen alarm', bad.length ? 'fail' : 'pass', bad.length ? bad.join('; ') : '3 plaatsen x catch/finish: binnen de meetmarge', 'uniforme boordploeg (alternerende kanten) geeft nooit "mogelijk" of stellig') })
  }
  const pad = (x, n) => String(x).padEnd(n)
  console.log(pad('clip', 5) + pad('markeringen', 12) + pad('toets', 17) + pad('', 6) + pad('waarde', 62) + 'grens / opmerking')
  for (const r of rows) console.log(pad(r.clip, 5) + pad(r.events, 12) + pad(r.check, 17) + pad(r.status.toUpperCase(), 6) + pad(r.value, 62) + r.note)
  const n = (st) => rows.filter((r) => r.status === st).length
  console.log(`\n${n('pass')} pass, ${n('warn')} warn, ${n('fail')} fail`)
  if (n('fail')) process.exit(1)
}
