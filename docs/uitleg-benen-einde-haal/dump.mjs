import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const E = '/home/developer/projects/roei-coach/lab/eval'
const core = await import(pathToFileURL(join(E, '.build', 'analysis.mjs')).href)
const doc = JSON.parse(readFileSync('/home/developer/projects/roei-coach/android/core/src/test/resources/golden/J06.json'))
const gt = JSON.parse(readFileSync(join(E, 'groundtruth/J06.json')))
const base = core.withDefaults(doc.params.base)
const raw = doc.input.frames.map((f) => ({
  index: f.i, timeSec: f.t, persons: f.persons.map((p) => { const a = []; for (let i = 0; i < p.length; i += 3) a.push([p[i], p[i + 1], 0, p[i + 2]]); return a }),
  ...(f.boat ? { boat: { tx: f.boat[0], ty: f.boat[1], ok: !!f.boat[2], inliers: f.boat[3] } } : {}),
  ...(f.tap ? { tap: { tx: f.tap[0], ty: f.tap[1], ok: !!f.tap[2], inliers: f.tap[3] } } : {}),
}))
const fr = core.smoothFrames(raw, base.smoothing)
const W = doc.video.width, H = doc.video.height
const d = core.derive(fr, { width: W, height: H }, base)
const tr = d.tracks[0]
console.log('side', tr.side, 'dir', tr.direction, 'method', base.strokes.method)
const cycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
const tapPoint = doc.input.footTap ? { x: doc.input.footTap.x, y: doc.input.footTap.y } : null
const a = core.assessedProfiles(fr, 0, tr.side, tr.direction, W, H, base.signals.minVisibility, cycles, base.boat, undefined, undefined, tapPoint)
console.log(cycles.length, Object.keys(a), Object.keys(a.boat), a.boat.source, Object.keys(a.legs.strokes[0]))
const od0 = core.strokeOdiagram(a.series[2], cycles[2])
console.log(Object.keys(od0), od0.turn, cycles[2], Object.keys(od0.result), Object.keys(od0.result.odiagram.drive))
console.log(a.profiles.map((p,k)=>k+':'+p.quality.reliable+'/'+p.quality.source+'/'+od0.result.valid).join(' '))
console.log('legs src', a.legs.strokes.map(s=>s.source+(s.uncertain?'!':'')).join(','))
console.log(a.boat.offset[100], a.legs.foot[100], a.legs.knee[100], a.legs.thighT, a.legs.shankT, a.series[0].torsoPx)

// ---- selection
const strokes = cycles.map((cy, k) => { const q = a.profiles[k].quality; const od = core.strokeOdiagram(a.series[k], cy); const ok = od.result.valid
  return { k, cy, od, eligible: !!q?.reliable && q.source !== 'hipMean' && ok } })
const cands = strokes.map((s) => ({ index: s.k, eligible: s.eligible, handle: s.od.result.odiagram?.drive.handle ?? [], driveSec: s.od.turn ? s.od.turn.finishSec - s.od.turn.catchSec : 0, length: s.od.result.kpis.length ?? 0 }))
const sel = core.selectStrokes(cands).indices
console.log('selected', sel)
const idx = core.SIDE_INDICES[tr.side]
const T = a.series[0].torsoPx
const dir = tr.direction
const out = { sel, torsoPx: T, dir, W, H, strokes: [] , times: fr.map(f=>f.timeSec)}
const wt = core.wristTrack(fr, 0, tr.side, W, H, base.signals.minVisibility, { ...core.DEFAULT_WRIST_GATE })
const frameData = fr.map((f, i) => {
  const p = f.persons[0]?.smoothed
  if (!p) return null
  const g = (k) => ({ x: p[k][0] * W, y: p[k][1] * H, v: p[k][3] })
  return { t: f.timeSec, sh: g(idx.shoulder), hip: g(idx.hip), knee: g(idx.knee), ank: g(idx.ankle), wr: wt.pos[i] ?? null, foot: a.legs.foot[i], kneeIK: a.legs.knee[i], off: a.boat.offset[i], head: g(0), elb: g(idx.elbow) }
})
out.frames = frameData
out.series = { legs: a.series[0].legs, times: a.series[0].times }
out.strokes = strokes.map(s => ({ k: s.k, cy: s.cy, turn: s.od.turn, legsOD: s.od.result.odiagram?.drive.legs, trunkOD: s.od.result.odiagram?.drive.trunk, armsOD: s.od.result.odiagram?.drive.arms, handleOD: s.od.result.odiagram?.drive.handle, eligible: s.eligible }))
out.legsSeries = a.series.map(s=>s.legs)
writeFileSync('data.json', JSON.stringify(out))
