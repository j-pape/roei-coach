// Maakt per clip een montage van ~10 ongemarkeerde uitsneden met een raster in absolute beeldcoordinaten, om riemen en romp met de hand te meten.
// Gebruik: node eval/drone-handcrops.mjs <id>  (leest json/<id>.json; schrijft SCRATCH/hand/<id>.png en <id>-frames.json)
import { spawnSync } from 'node:child_process'
import { readFileSync, mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { manifest, ROOT, SCRATCH } from './drone-lib.mjs'
const id = process.argv[2]
const clip = manifest().find((c) => c.id === id)
const d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
const strokes = d.oars[0].strokes.filter((s) => s.tCatch > 2 && s.tFinish > s.tCatch)
const n = strokes.length, pick = [strokes[Math.min(1, n - 1)], strokes[Math.floor(n / 2)], strokes[n - 1]].filter((s, i, a) => a.indexOf(s) === i)
const times = []
for (const s of pick) times.push(s.tCatch, (s.tCatch + s.tFinish) / 2, s.tFinish)
const p1 = pick[Math.min(1, pick.length - 1)]; times.push((p1.tFinish + p1.tCatch + (p1.periodSec ?? 3)) / 2 + 0.2)
const tt = times.map((t) => +(d.start + t).toFixed(2))
const sigma = d.rig.sigma
mkdirSync(`${SCRATCH}/hand`, { recursive: true })
const cw = Math.round((Number(process.argv[3]) || 5.6) * sigma), ch = Math.round((Number(process.argv[4]) || 4.2) * sigma)
const zoom = Math.min(4, 440 / cw)
const g = cw > 130 ? 20 : 10
const files = [], meta = []
tt.forEach((t, k) => {
  const i = Math.round((t - d.start) * d.fps)
  const [cx, cy] = d.poses[i]
  const x0 = Math.max(0, Math.min(clip.width - cw, Math.round(cx - cw / 2))), y0 = Math.max(0, Math.min(clip.height - ch, Math.round(cy - ch / 2)))
  const dt = []
  for (let x = Math.ceil(x0 / g) * g; x < x0 + cw; x += g) dt.push(`drawtext=text='${x}':x=${((x - x0) * zoom - 8).toFixed(0)}:y=2:fontsize=11:fontcolor=yellow:box=1:boxcolor=black@0.5`)
  for (let y = Math.ceil(y0 / g) * g; y < y0 + ch; y += g) dt.push(`drawtext=text='${y}':x=2:y=${((y - y0) * zoom - 6).toFixed(0)}:fontsize=11:fontcolor=cyan:box=1:boxcolor=black@0.5`)
  dt.push(`drawtext=text='#${k} t=${t}':x=${Math.round(cw * zoom) - 110}:y=${Math.round(ch * zoom) - 16}:fontsize=13:fontcolor=white:box=1:boxcolor=black@0.6`)
  const vf = [`crop=${cw}:${ch}:${x0}:${y0}`, `scale=iw*${zoom}:ih*${zoom}:flags=bicubic`, `drawgrid=width=${g * zoom}:height=${g * zoom}:x=${(Math.ceil(x0 / g) * g - x0) * zoom}:y=${(Math.ceil(y0 / g) * g - y0) * zoom}:color=white@0.25:thickness=1`, ...dt].join(',')
  const out = `${SCRATCH}/hand/${id}-${k}.png`
  spawnSync('ffmpeg', ['-v', 'error', '-y', '-ss', String(t), '-i', join(ROOT, 'testdata', clip.file), '-frames:v', '1', '-vf', vf, out])
  files.push(out); meta.push({ k, t, i })
})
const cols = 2
spawnSync('ffmpeg', ['-v', 'error', '-y', ...files.flatMap((f) => ['-i', f]), '-filter_complex', files.map((_, k) => `[${k}]scale=${Math.round(cw * zoom)}:-1[s${k}]`).join(';') + ';' + files.map((_, k) => `[s${k}]`).join('') + `xstack=inputs=${files.length}:layout=${files.map((_, k) => `${(k % cols) * Math.round(cw * zoom)}_${Math.floor(k / cols) * Math.round(ch * zoom)}`).join('|')}`, `${SCRATCH}/hand/${id}.png`])
writeFileSync(`${SCRATCH}/hand/${id}-frames.json`, JSON.stringify(meta))
console.log(id, 'zoom', zoom.toFixed(2), 'crop', cw, ch, 'times', tt.join(','))
