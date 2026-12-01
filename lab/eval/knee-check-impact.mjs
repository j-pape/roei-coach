// Effect van het schrappen van de knie-controles (legsNotExtended, catchTooOpen) op de betrouwbaarheid per haal: J03, J06, J07, met coach-markeringen en gedetecteerd+gecalibreerd.
import { readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const GOLD = resolve(import.meta.dirname, '../../android/core/src/test/resources/golden')
for (const id of ['J03', 'J06', 'J07']) {
  const g = JSON.parse(readFileSync(join(GOLD, `${id}.json`), 'utf8'))
  const base = core.withDefaults(g.params.base)
  const W = g.video.width, H = g.video.height
  const raw = g.input.frames.map((f) => ({ index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }), ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}), ...(f.tap ? { tap: { tx: f.tap[0], ty: f.tap[1], ok: !!f.tap[2], inliers: f.tap[3] } } : {}) }))
  const fr = core.smoothFrames(raw, base.smoothing)
  const d = core.derive(fr, { width: W, height: H }, base)
  const tr = d.tracks[0]
  const gt = JSON.parse(readFileSync(join(import.meta.dirname, 'groundtruth', `${id}.json`), 'utf8'))
  const ev = (t) => gt.events.filter((e) => e.type === t).map((e) => e.timeSec)
  const sets = { coach: core.cyclesFromEvents(ev('catch'), ev('finish')), detected: d.strokes.strokes.map((s) => core.calibrateCycle({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }, core.PHASE_CALIBRATION[base.strokes.method])) }
  const tapPoint = g.input.footTap ? { x: g.input.footTap.x, y: g.input.footTap.y } : null
  for (const [nm, cys] of Object.entries(sets)) {
    const run = (boat) => {
      const a = core.assessedProfiles(fr, 0, tr.side, tr.direction, W, H, 0.5, cys, boat, undefined, undefined, tapPoint)
      return a.profiles.map((p, k) => {
        const q = p.quality
        const od = core.strokeOdiagram(a.series[k], cys[k])
        const rel = !!q?.reliable && od.result.valid
        return { rel, elig: rel && q.source !== 'hipMean', src: q?.source, checks: [...(q?.checks ?? []), ...(q?.hullChecks ?? []).map((c) => 'hull:' + c)].join(',') || '-' }
      })
    }
    const knee = { ...base.boat, finishKneeMinDeg: 150, catchKneeMaxDeg: 75 } // 0.4.1
    const a = run({ ...knee, footPointSpread: false }), b = run({ ...base.boat, finishKneeMinDeg: 0, catchKneeMaxDeg: 180, footPointSpread: true }) // voor: 0.4.1 (knie-controles aan, enkelspreiding); na: knie uit + voetenbordpunt-spreiding
    const cnt = (l, f) => l.filter(f).length
    console.log(`${id} ${nm}: halen ${a.length} | betrouwbaar (en geldige handvatbaan) voor ${cnt(a, (x) => x.rel)} na ${cnt(b, (x) => x.rel)} | in aanmerking voor het gemiddelde voor ${cnt(a, (x) => x.elig)} na ${cnt(b, (x) => x.elig)}`)
    console.log('   haal: voor [bron; afkeurredenen] -> na')
    a.forEach((x, i) => console.log(`   ${String(i + 1).padStart(2)}: ${x.rel ? 'ok ' : 'NOK'} [${x.src}; ${x.checks}] -> ${b[i].rel ? 'ok ' : 'NOK'} [${b[i].src}; ${b[i].checks}]${x.rel !== b[i].rel || x.src !== b[i].src ? '   <-- veranderd' : ''}`))
  }
}
