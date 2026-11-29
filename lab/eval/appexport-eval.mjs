// Beoordeelt een debug-export van de Android-app (ruwe landmarks, romp- en bootpunt-metingen per frame) met de lab-kern en de coach-cycli
// (waar aanwezig): halen betrouwbaar/onzeker per bron, drive-volgorde. Gebruik: node eval/appexport-eval.mjs <clipId> <export.json> [--foot x,y]
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const [id, file] = process.argv.slice(2)
const d = JSON.parse(readFileSync(file, 'utf8'))
const W = d.video.width, H = d.video.height
const base = core.withDefaults({})
const raw = d.frames.map((f) => ({
  index: f.i, timeSec: f.t, persons: f.p && f.p.length ? [Array.from({ length: 33 }, (_, k) => [f.p[3 * k], f.p[3 * k + 1], 0, f.p[3 * k + 2]])] : [],
  ...(f.b ? { boat: { tx: f.b[0], ty: f.b[1], ok: !!f.b[2], inliers: f.b[3] } } : {}), ...(f.tp ? { tap: { tx: f.tp[0], ty: f.tp[1], ok: !!f.tp[2], inliers: f.tp[3] } } : {}),
}))
const frames = core.smoothFrames(raw, base.smoothing)
const dh = core.derive(frames, { width: W, height: H }, { ...base, strokes: { ...base.strokes, method: 'hand' } })
const tr = dh.tracks[0]
let tapPoint = null
const m = JSON.parse(readFileSync(join(import.meta.dirname, 'manifest.json'), 'utf8')).clips.find((c) => c.id === id)
if (raw.some((f) => f.tap) && m?.footTap) tapPoint = { x: m.footTap.x * W, y: m.footTap.y * H }
const sets = { 'app-cycli (hand)': dh.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec })) }
try {
  const gt = JSON.parse(readFileSync(join(import.meta.dirname, 'groundtruth', `${id}.json`), 'utf8'))
  sets['coach-cycli'] = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
} catch {}
for (const [name, cycles] of Object.entries(sets)) {
  const a = core.assessedProfiles(frames, 0, tr.side, tr.direction, W, H, 0.5, cycles, base.boat, undefined, undefined, tapPoint)
  const q = a.profiles.map((p) => p.quality)
  const seq = a.profiles.map((p) => core.sequenceChecks(p).drive)
  const c = (f) => q.filter(f).length
  console.log(`${id} ${name}: halen ${q.length}, betrouwbaar ${c((x) => x.reliable)} (romp ${c((x) => x.reliable && x.source === 'hull')}, voetenbord ${c((x) => x.reliable && x.source === 'tap')}, heupgem ${c((x) => x.reliable && x.source === 'hipMean')}), onzeker ${c((x) => !x.reliable)}, drive-volgorde ok ${seq.filter((s) => s === 'ok').length}/${seq.filter(Boolean).length}`)
}
