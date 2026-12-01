// Tekent de skeletten per plaats (kleur per plaats) uit een ploeg-export op beelden van de video, met ffmpeg (drawbox-punten langs de botten): schermafdrukken voor het oog.
// Gebruik: node eval/crew-overlay.mjs <crew.json> <video.mp4> <uitmap> t1,t2,... [x,y,w,h in px voor de uitsnede]
import { readFileSync, mkdirSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
const [json, video, outDir, times, crop] = process.argv.slice(2)
const d = JSON.parse(readFileSync(json, 'utf8'))
mkdirSync(outDir, { recursive: true })
const W = d.video.width, H = d.video.height
const COL = ['0xE8590C', '0x1C7ED6', '0x2F9E44', '0x9C36B5']
const CHAIN = [32, 30, 28, 26, 24, 12, 14, 16]
const [cx, cy, cw, ch] = (crop ?? `0,0,${W},${H}`).split(',').map(Number)
for (const t of times.split(',').map(Number)) {
  const boxes = []
  d.seats.forEach((s, k) => {
    const f = s.frames.reduce((a, q) => (Math.abs(q.t - t) < Math.abs(a.t - t) ? q : a), s.frames[0])
    if (!f.p.length) return
    const pt = (i) => ({ x: f.p[3 * i] * W, y: f.p[3 * i + 1] * H })
    for (let q = 0; q + 1 < CHAIN.length; q++) {
      const a = pt(CHAIN[q]), b = pt(CHAIN[q + 1])
      const n = Math.max(2, Math.round(Math.hypot(b.x - a.x, b.y - a.y) / 2))
      for (let i = 0; i <= n; i++) boxes.push(`drawbox=x=${(a.x + ((b.x - a.x) * i) / n - 1).toFixed(0)}:y=${(a.y + ((b.y - a.y) * i) / n - 1).toFixed(0)}:w=3:h=3:color=${COL[k]}:t=fill`)
    }
    const h = pt(24)
    boxes.push(`drawtext=text='${k === 0 ? '1 slag' : k + 1}':x=${(h.x - 20).toFixed(0)}:y=${(h.y - 90).toFixed(0)}:fontsize=28:fontcolor=${COL[k]}:box=1:boxcolor=white@0.7`)
  })
  const vf = [...boxes, `crop=${cw}:${ch}:${cx}:${cy}`, 'scale=iw*2:ih*2:flags=neighbor'].join(',')
  const out = `${outDir}/crew-${t.toFixed(1)}s.png`
  try { execFileSync('ffmpeg', ['-y', '-loglevel', 'error', '-ss', String(t), '-i', video, '-frames:v', '1', '-vf', vf, out]); console.log(out) } catch (e) { console.log('mislukt', t, String(e.stderr ?? e).slice(0, 200)) }
}
