// Bootreferentie-evaluatie in Node: hull-pixelstap (ffmpeg-luma, eval/pixel-track.mjs) + optioneel het getikte bootpunt, per clip en variant:
// halen betrouwbaar/onzeker, bron per haal, drive-volgorde, beenmodel-bron per haal. Gebruik: node eval/bootref-eval.mjs J06 J07 J03 [--pixels out/tap/<clip>-pixels.json]
import { readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
const core = await import(pathToFileURL(join(import.meta.dirname, '.build', 'analysis.mjs')).href)
const clips = process.argv.slice(2).filter((a) => !a.startsWith('--'))
const manifest = JSON.parse(readFileSync(join(import.meta.dirname, 'manifest.json'), 'utf8')).clips
const hasGt = (id) => { try { readFileSync(join(import.meta.dirname, 'groundtruth', `${id}.json`)); return true } catch { return false } }

for (const id of clips) {
  const clip = manifest.find((c) => c.id === id)
  const path = join(import.meta.dirname, id.startsWith('J') ? `out/hull1e4c/json/${id}-roi.roei.json` : `out/json/${id}-roi.roei.json`)
  const doc = JSON.parse(readFileSync(path, 'utf8'))
  const px = JSON.parse(readFileSync(join(import.meta.dirname, `out/tap/${id}-${process.env.PIX || "pixels"}.json`), 'utf8'))
  const W = doc.video.width, H = doc.video.height
  const base = core.withDefaults(doc.analysis.params ?? {})
  const mk = (variant) => doc.frames.map((f, i) => {
    const b = variant === 'golden' ? (f.boat ? [f.boat.tx, f.boat.ty, f.boat.ok ? 1 : 0, f.boat.inliers] : null) : variant === 'none' ? null : px.boat[i]
    const t = variant === 'hull+tap' || variant === 'tap' ? px.tapSamples?.[i] : null
    return {
      index: f.index, timeSec: f.timeSec, persons: f.persons.map((p) => p.raw.map((l) => [l[0], l[1], 0, l[3]])),
      ...(b ? { boat: { tx: b[0], ty: b[1], ok: !!b[2], inliers: b[3] } } : {}),
      ...(t ? { tap: { tx: t[0], ty: t[1], ok: !!t[2], inliers: t[3] } } : {}),
    }
  })
  const tapPx = px.tap ? { x: px.tap[0] * W, y: px.tap[1] * H } : null
  const frames0 = core.smoothFrames(mk('golden'), base.smoothing)
  const dHand = core.derive(frames0, { width: W, height: H }, { ...base, strokes: { ...base.strokes, method: 'hand' } })
  const tr = dHand.tracks[0]
  let cycles
  if (hasGt(id) && process.env.CYC !== 'hand') {
    const gt = JSON.parse(readFileSync(join(import.meta.dirname, 'groundtruth', `${id}.json`), 'utf8'))
    cycles = core.cyclesFromEvents(gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec), gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec))
  } else {
    cycles = dHand.strokes.strokes.map((s) => ({ catchSec: s.catchTimeSec, finishSec: s.finishTimeSec, nextCatchSec: s.nextCatchTimeSec }))
  }
  console.log(`\n== ${id}  (${cycles.length} halen, ${hasGt(id) && process.env.CYC !== 'hand' ? 'coach-cycli' : 'gedetecteerde cycli (hand)'})`)
  for (const variant of ['none', 'golden', 'hull', 'tap', 'hull+tap']) {
    if ((variant === 'tap' || variant === 'hull+tap') && !px.tapSamples) continue
    const frames = core.smoothFrames(mk(variant), base.smoothing)
    const a = core.assessedProfiles(frames, 0, tr.side, tr.direction, W, H, base.signals.minVisibility, cycles, base.boat, undefined, undefined, variant.includes('tap') ? tapPx : null)
    const q = a.profiles.map((p) => p.quality)
    const cnt = (f) => q.filter(f).length
    const src = { hull: cnt((x) => x.reliable && x.source === 'hull'), tap: cnt((x) => x.reliable && x.source === 'tap'), hipMean: cnt((x) => x.reliable && x.source === 'hipMean') }
    const seq = a.profiles.map((p) => core.sequenceChecks(p).drive)
    const drv = hasGt(id) ? `drive-volgorde ok ${seq.filter((s) => s === 'ok').length}/${seq.filter((s) => s).length}` : ''
    const ls = a.legs.strokes
    const lsrc = ['hull', 'tap', 'hipMean'].map((k) => `${k} ${ls.filter((s) => s.source === k && !s.uncertain).length}`).join(' ')
    const refFrames = { hull: 0, tap: 0, hipMean: 0 }
    a.legs.ref.forEach((r) => { if (r) refFrames[r]++ })
    const nref = Object.values(refFrames).reduce((x, y) => x + y, 0)
    console.log(`${variant.padEnd(9)} bootkader ${a.boat.source}${a.tapBoat ? '/' + a.tapBoat.source : ''}  betrouwbaar ${cnt((x) => x.reliable)}/${q.length} (romp ${src.hull}, voetenbord ${src.tap}, heupgem ${src.hipMean}) onzeker ${cnt((x) => !x.reliable)}  ${drv} | been-slagen: ${lsrc} onzeker ${ls.filter((s) => s.uncertain).length} | been-frames: romp ${(100 * refFrames.hull / nref).toFixed(0)}% voetenbord ${(100 * refFrames.tap / nref).toFixed(0)}% heupgem ${(100 * refFrames.hipMean / nref).toFixed(0)}%`)
  }
}
