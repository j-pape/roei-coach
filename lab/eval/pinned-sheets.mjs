// Controlevellen voor de coach bij pinned-points.mjs: per clip en variant contactvellen (JPG, lokaal in out/pinned/sheets/, gitignored)
// met de GT (gevulde stip, S = schouder, H = heup), MediaPipe (open cirkel) en het vastgezette punt (ruit met witte rand).
// Gebruik: node eval/pinned-sheets.mjs [--variants 2a,2b] [--clips J03,...] [--per 10] [--scale 2.5] [--root out/pinned]
import { execFileSync } from 'node:child_process'
import { createServer } from 'node:http'
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { chooseSlot } from './score.mjs'
import { DRIFT_CLIPS } from './drift-clips.mjs'
const EVAL = import.meta.dirname
const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const VARIANTS = flag('variants', '2a,2b').split(',')
const ONLY = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const PER = Number(flag('per', 10)), SCALE = Number(flag('scale', 2.5))
const ROOT = resolve(EVAL, flag('root', 'out/pinned'))
const OUT = join(ROOT, 'sheets')
const load = (p) => JSON.parse(readFileSync(p, 'utf8'))
const manifest = load(join(EVAL, 'manifest.json')).clips
const COL = { shoulder: '#ff3b8d', hip: '#00e5ff' }
const IDX = { left: { shoulder: 11, hip: 23 }, right: { shoulder: 12, hip: 24 } }

function extractFrames(videoPath, times, dir) {
  const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
    .toString().trim().split('\n').map(Number).filter((x) => Number.isFinite(x)).sort((a, b) => a - b)
  const nearest = (t) => { let best = 0; pts.forEach((x, i) => { if (Math.abs(x - t) < Math.abs(pts[best] - t)) best = i }); return best }
  const ns = [...new Set(times.map(nearest))].sort((a, b) => a - b)
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', videoPath, '-vf', `select='${ns.map((n) => `eq(n\\,${n})`).join('+')}'`, '-fps_mode', 'passthrough', join(dir, 'tmp%04d.png')])
  const files = readdirSync(dir).filter((f) => f.startsWith('tmp')).sort()
  files.forEach((f, i) => renameSync(join(dir, f), join(dir, `${ns[i]}.png`)))
  return { frameOf: nearest, path: (n) => join(dir, `${n}.png`) }
}

async function renderSheets(sheets) {
  const { chromium } = await import('@playwright/test')
  const srv = createServer((req, res) => { let body = null; try { body = readFileSync(decodeURIComponent(req.url.slice(1))) } catch { /* leeg */ } res.writeHead(200, { 'content-type': body ? 'image/png' : 'text/html' }); res.end(body ?? '<html></html>') })
  await new Promise((r) => srv.listen(0, '127.0.0.1', r))
  const port = srv.address().port
  const browser = await chromium.launch(), page = await browser.newPage()
  await page.goto(`http://127.0.0.1:${port}/x`)
  for (const sh of sheets) {
    const b64 = await page.evaluate(async ({ sh, port }) => {
      const load = (src) => new Promise((ok, no) => { const img = new Image(); img.onload = () => ok(img); img.onerror = no; img.src = `http://127.0.0.1:${port}/${src}` })
      const tw = Math.round(sh.crop.w * sh.scale), th = Math.round(sh.crop.h * sh.scale), cols = sh.cols, gap = 4, head = 30
      const rows = Math.ceil(sh.tiles.length / cols)
      const cv = document.createElement('canvas'); cv.width = cols * tw + (cols - 1) * gap; cv.height = head + rows * th + (rows - 1) * gap
      const g = cv.getContext('2d'); g.fillStyle = '#111'; g.fillRect(0, 0, cv.width, cv.height); g.imageSmoothingQuality = 'high'
      g.font = 'bold 15px sans-serif'; g.fillStyle = '#fff'; g.fillText(sh.title, 8, 20)
      for (let k = 0; k < sh.tiles.length; k++) {
        const tl = sh.tiles[k], img = await load(tl.src), c = tl.crop
        const ox = (k % cols) * (tw + gap), oy = head + Math.floor(k / cols) * (th + gap)
        g.save(); g.beginPath(); g.rect(ox, oy, tw, th); g.clip()
        g.drawImage(img, c.x, c.y, c.w, c.h, ox, oy, tw, th)
        const X = (x) => ox + (x - c.x) * sh.scale, Y = (y) => oy + (y - c.y) * sh.scale
        for (const m of tl.markers) {
          const x = X(m.x), y = Y(m.y)
          if (m.kind === 'ring') { g.lineWidth = 4; g.strokeStyle = '#000'; g.beginPath(); g.arc(x, y, 8, 0, 7); g.stroke(); g.lineWidth = 2; g.strokeStyle = m.color; g.stroke() }
          if (m.kind === 'pin') { g.beginPath(); g.moveTo(x, y - 8); g.lineTo(x + 8, y); g.lineTo(x, y + 8); g.lineTo(x - 8, y); g.closePath(); g.lineWidth = 3; g.strokeStyle = '#fff'; g.stroke(); g.lineWidth = 1.5; g.strokeStyle = m.color; g.stroke() }
        }
        for (const m of tl.markers.filter((q) => q.kind === 'fill')) { g.beginPath(); g.arc(X(m.x), Y(m.y), 4.5, 0, 7); g.fillStyle = m.color; g.fill(); g.lineWidth = 1.5; g.strokeStyle = '#000'; g.stroke() }
        g.font = 'bold 14px sans-serif'; const w = g.measureText(tl.caption).width + 12
        g.fillStyle = 'rgba(0,0,0,0.7)'; g.fillRect(ox, oy, w, 21); g.fillStyle = '#fff'; g.fillText(tl.caption, ox + 6, oy + 15)
        g.restore()
      }
      return cv.toDataURL('image/jpeg', 0.9).split(',')[1]
    }, { sh, port })
    writeFileSync(sh.out, Buffer.from(b64, 'base64'))
  }
  await browser.close(); srv.close()
}

mkdirSync(OUT, { recursive: true })
const tmpRoot = mkdtempSync(join(tmpdir(), 'pinned-sheets-'))
const sheets = []
try {
  for (const c of DRIFT_CLIPS.filter((x) => ONLY.includes(x.id))) {
    const gt = load(join(EVAL, c.gt)), m = manifest.find((x) => x.id === c.manifestId)
    const docA = load(join(EVAL, 'out/variants/a', `${c.id}.json`))
    const W = docA.video.width, H = docA.video.height, dir = docA.tracks?.[0]?.direction ?? 1, slot = chooseSlot(docA, gt).slot, ix = IDX[gt.side]
    const rows = gt.jointFrames.filter((f) => f.joints.oarlock && f.joints.shoulder && f.joints.hip)
    const dd = join(tmpRoot, c.id); mkdirSync(dd)
    const ex = extractFrames(resolve(EVAL, '..', '..', 'testdata', m.file), rows.map((f) => f.timeSec), dd)
    for (const v of VARIANTS) {
      const doc = load(join(ROOT, v, `${c.id}.json`))
      const near = (d, t) => d.frames.reduce((b, q) => (Math.abs(q.timeSec - t) < Math.abs(b.timeSec - t) ? q : b))
      const tiles = rows.map((f, i) => {
        const mp = near(docA, f.timeSec).persons[slot]?.smoothed, pn = near(doc, f.timeSec).persons[slot]?.smoothed
        const mk = []
        for (const j of ['shoulder', 'hip']) {
          if (mp) mk.push({ kind: 'ring', color: COL[j], x: mp[ix[j]][0] * W, y: mp[ix[j]][1] * H })
          if (pn) mk.push({ kind: 'pin', color: COL[j], x: pn[ix[j]][0] * W, y: pn[ix[j]][1] * H })
          mk.push({ kind: 'fill', color: COL[j], x: f.joints[j].x * W, y: f.joints[j].y * H })
        }
        const cx = f.joints.hip.x * W + dir * 30, cy = f.joints.hip.y * H - 25
        return { src: ex.path(ex.frameOf(f.timeSec)), crop: { x: Math.round(cx - 130), y: Math.round(cy - 95), w: 260, h: 190 }, markers: mk, caption: `#${i + 1} ${f.timeSec.toFixed(2)} s ${f.tag}` }
      })
      for (let s = 0; s * PER < tiles.length; s++) sheets.push({ out: join(OUT, `${c.id}-${v}-${s + 1}.jpg`), scale: SCALE, cols: 3, crop: { w: 260, h: 190 }, tiles: tiles.slice(s * PER, (s + 1) * PER), title: `${c.label}, variant ${v}, vel ${s + 1}: stip = GT, cirkel = MediaPipe, ruit = vastgezet punt` })
    }
  }
  await renderSheets(sheets)
} finally { rmSync(tmpRoot, { recursive: true, force: true }) }
console.log(`${sheets.length} vellen in ${OUT}`)
