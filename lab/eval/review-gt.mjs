// Reviewpakket voor de coach: per clip contactvellen (JPG) met de ground-truth-punten (gevuld) en de MediaPipe-punten (open cirkel,
// dezelfde kleur) op een uitsnede rond de roeier, met nummer, mediatijd en tag per frame.
// Gebruik: node eval/review-gt.mjs [--clips J03,J06,J06-boeg,J07] [--per 12] [--scale 2.5] [--out out/review-gt] [--all]
//   --diff <gt.json>  tekent ook de GT-posities uit dat (oudere) bestand als klein grijs kruisje en schrijft <clip>-<n>-diff.jpg
//   --sheet <n>  maakt alleen vel n van elke clip
//   --all  neemt alle ground-truthframes met schouder en heup mee (anders alleen de meetlatset: frames met een dol-punt).
// Vereist ffmpeg/ffprobe, de video's in ../testdata/ en de exports (zie drift-clips.mjs). Er gaan geen beelden naar git:
// uitvoer staat in lab/eval/out/ (gitignored).
import { execFileSync } from 'node:child_process'
import { createServer } from 'node:http'
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, renameSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const ONLY = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const PER = Number(flag('per', 12))
const SCALE = Number(flag('scale', 2.5))
const OUT = resolve(import.meta.dirname, flag('out', 'out/review-gt'))
const ALL = args.includes('--all')
const DIFF = flag('diff', null) ? JSON.parse(readFileSync(resolve(flag('diff', null)), 'utf8')) : null
const ONLY_SHEET = flag('sheet', null) ? Number(flag('sheet', null)) : null
const EVAL = import.meta.dirname
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))

const COL = { shoulder: '#ff3b8d', hip: '#00e5ff', wrist: '#ffd400', oarlock: '#7CFC00', footboard: '#ff8c00' }
const NAME = { shoulder: 'schouder', hip: 'heup', wrist: 'hand', oarlock: 'dol', footboard: 'voetenbord' }
const SHORT = { shoulder: 'S', hip: 'H', wrist: 'P', oarlock: 'D', footboard: 'V' }
const IDX = { left: { shoulder: 11, hip: 23, wrist: 15 }, right: { shoulder: 12, hip: 24, wrist: 16 } }

/** Haalt de frames (op mediatijd) uit de video via ffprobe-pts en ffmpeg `select`; geeft { n -> pad } terug. */
function extractFrames(videoPath, times, dir) {
  const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
    .toString().trim().split('\n').map(Number).filter((x) => Number.isFinite(x)).sort((a, b) => a - b)
  const nearest = (t) => { let best = 0; pts.forEach((x, i) => { if (Math.abs(x - t) < Math.abs(pts[best] - t)) best = i }); return best }
  const ns = [...new Set(times.map(nearest))].sort((a, b) => a - b)
  const sel = ns.map((n) => `eq(n\\,${n})`).join('+')
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-i', videoPath, '-vf', `select='${sel}'`, '-fps_mode', 'passthrough', join(dir, 'tmp%04d.png')])
  const files = readdirSync(dir).filter((f) => f.startsWith('tmp')).sort()
  if (files.length !== ns.length) throw new Error(`${videoPath}: ${files.length} frames gelezen, ${ns.length} verwacht`)
  files.forEach((f, i) => renameSync(join(dir, f), join(dir, `${ns[i]}.png`)))
  return { frameOf: (t) => nearest(t), path: (n) => join(dir, `${n}.png`) }
}

/** Tekent contactvellen in headless Chromium (Playwright is al een devDependency van het lab). */
async function renderSheets(sheets, tmpDir) {
  const { chromium } = await import('@playwright/test')
  const srv = createServer((req, res) => {
    let body = null
    try { body = readFileSync(decodeURIComponent(req.url.slice(1))) } catch { /* de pagina zelf: leeg document */ }
    res.writeHead(200, { 'content-type': body ? 'image/png' : 'text/html' })
    res.end(body ?? '<html></html>')
  })
  await new Promise((r) => srv.listen(0, '127.0.0.1', r))
  const port = srv.address().port
  const browser = await chromium.launch()
  const page = await browser.newPage()
  await page.goto(`http://127.0.0.1:${port}/x`)
  for (const sh of sheets) {
    const b64 = await page.evaluate(async ({ sh, port }) => {
      const load = (src) => new Promise((ok, no) => { const img = new Image(); img.onload = () => ok(img); img.onerror = no; img.src = `http://127.0.0.1:${port}/${src}` })
      const tw = Math.round(sh.crop.w * sh.scale), th = Math.round(sh.crop.h * sh.scale), cols = sh.cols, gap = 4, head = 30
      const rows = Math.ceil(sh.tiles.length / cols)
      const cv = document.createElement('canvas'); cv.width = cols * tw + (cols - 1) * gap; cv.height = head + rows * th + (rows - 1) * gap
      const g = cv.getContext('2d'); g.fillStyle = '#111'; g.fillRect(0, 0, cv.width, cv.height); g.imageSmoothingQuality = 'high'
      // kopregel: titel en legenda
      g.font = 'bold 16px sans-serif'; g.fillStyle = '#fff'; g.fillText(sh.title, 8, 20)
      let lx = g.measureText(sh.title).width + 30
      g.font = '13px sans-serif'
      for (const l of sh.legend) {
        if (l.kind === 'text') { g.font = 'bold 13px sans-serif'; g.fillStyle = '#fff'; g.fillText(l.label, lx, 20); lx += g.measureText(l.label).width + 12; g.font = '13px sans-serif'; continue }
        g.lineWidth = 2; g.strokeStyle = l.color; g.fillStyle = l.color
        g.beginPath(); g.arc(lx + 6, 15, 5, 0, 7); if (l.kind === 'fill') g.fill(); else g.stroke()
        g.fillStyle = '#ddd'; g.fillText(l.label, lx + 16, 20); lx += g.measureText(l.label).width + 34
      }
      for (let k = 0; k < sh.tiles.length; k++) {
        const tl = sh.tiles[k], img = await load(tl.src), c = tl.crop
        const ox = (k % cols) * (tw + gap), oy = head + Math.floor(k / cols) * (th + gap)
        g.save(); g.beginPath(); g.rect(ox, oy, tw, th); g.clip()
        g.drawImage(img, c.x, c.y, c.w, c.h, ox, oy, tw, th)
        const X = (x) => ox + (x - c.x) * sh.scale, Y = (y) => oy + (y - c.y) * sh.scale
        // eerst de MediaPipe-punten (open), daarna de ground truth (gevuld) erboven
        for (const m of tl.markers.filter((q) => q.kind === 'ring')) {
          g.lineWidth = 4; g.strokeStyle = '#000'; g.beginPath(); g.arc(X(m.x), Y(m.y), 8, 0, 7); g.stroke()
          g.lineWidth = 2; g.strokeStyle = m.color; g.beginPath(); g.arc(X(m.x), Y(m.y), 8, 0, 7); g.stroke()
        }
        for (const m of tl.markers.filter((q) => q.kind === 'old')) {
          g.strokeStyle = '#000'; g.lineWidth = 3; g.beginPath(); g.moveTo(X(m.x) - 4, Y(m.y)); g.lineTo(X(m.x) + 4, Y(m.y)); g.moveTo(X(m.x), Y(m.y) - 4); g.lineTo(X(m.x), Y(m.y) + 4); g.stroke()
          g.strokeStyle = '#bbb'; g.lineWidth = 1.2; g.beginPath(); g.moveTo(X(m.x) - 4, Y(m.y)); g.lineTo(X(m.x) + 4, Y(m.y)); g.moveTo(X(m.x), Y(m.y) - 4); g.lineTo(X(m.x), Y(m.y) + 4); g.stroke()
        }
        for (const m of tl.markers.filter((q) => q.kind === 'fill')) {
          g.beginPath(); g.arc(X(m.x), Y(m.y), 4.5, 0, 7); g.fillStyle = m.color; g.fill(); g.lineWidth = 1.5; g.strokeStyle = m.unsure ? '#ff2a2a' : '#000'; g.stroke()
          g.font = 'bold 12px sans-serif'; g.fillStyle = '#000'; g.fillText(m.label, X(m.x) + 8, Y(m.y) - 5); g.fillStyle = m.color; g.fillText(m.label, X(m.x) + 7, Y(m.y) - 6)
        }
        g.font = 'bold 15px sans-serif'; const w = g.measureText(tl.caption).width + 12
        g.fillStyle = 'rgba(0,0,0,0.7)'; g.fillRect(ox, oy, w, 22); g.fillStyle = '#fff'; g.fillText(tl.caption, ox + 6, oy + 16)
        g.restore()
      }
      return cv.toDataURL('image/jpeg', 0.9).split(',')[1]
    }, { sh, port })
    writeFileSync(sh.out, Buffer.from(b64, 'base64'))
  }
  await browser.close()
  srv.close()
}

const manifest = load('manifest.json').clips
mkdirSync(OUT, { recursive: true })
const tmpRoot = mkdtempSync(join(tmpdir(), 'review-gt-'))
const sheets = []
const summary = []
try {
  for (const c of DRIFT_CLIPS.filter((x) => ONLY.includes(x.id))) {
    const doc = load(c.exp), gt = load(c.gt)
    const m = manifest.find((x) => x.id === c.manifestId)
    const videoPath = resolve(EVAL, '..', '..', 'testdata', m.file)
    const W = doc.video.width, H = doc.video.height
    const frames = gt.jointFrames.filter((f) => (ALL ? f.joints.shoulder && f.joints.hip : f.joints.oarlock && f.joints.shoulder))
    if (frames.length === 0) continue
    const dir = join(tmpRoot, c.id); mkdirSync(dir)
    const ex = extractFrames(videoPath, frames.map((f) => f.timeSec), dir)
    // persoon-slot zoals in landmark-drift (het slot dat bij de geannoteerde roeier hoort)
    const { chooseSlot } = await import('./score.mjs')
    const slot = chooseSlot(doc, gt).slot
    const facing = doc.tracks?.[0]?.direction ?? 1
    const ix = IDX[gt.side]
    const tiles = frames.map((f, i) => {
      const fr = doc.frames.reduce((b, q) => (Math.abs(q.timeSec - f.timeSec) < Math.abs(b.timeSec - f.timeSec) ? q : b))
      const sm = fr.persons[slot]?.smoothed
      const markers = []
      for (const k of ['shoulder', 'hip', 'wrist']) if (sm) markers.push({ x: sm[ix[k]][0] * W, y: sm[ix[k]][1] * H, color: COL[k], kind: 'ring' })
      for (const k of ['shoulder', 'hip', 'wrist', 'oarlock', 'footboard']) if (f.joints[k]) markers.push({ x: f.joints[k].x * W, y: f.joints[k].y * H, color: COL[k], kind: 'fill', unsure: f.joints[k].unsure, label: SHORT[k] + (f.joints[k].unsure ? '?' : '') })
      if (DIFF) {
        const o = DIFF.jointFrames.find((q) => Math.abs(q.timeSec - f.timeSec) < 0.02)
        for (const k of ['shoulder', 'hip', 'wrist', 'oarlock']) if (o?.joints[k] && f.joints[k] && Math.hypot((o.joints[k].x - f.joints[k].x) * W, (o.joints[k].y - f.joints[k].y) * H) > 0.5) markers.push({ x: o.joints[k].x * W, y: o.joints[k].y * H, kind: 'old' })
      }
      const hip = f.joints.hip ?? f.joints.shoulder
      const cx = hip.x * W + facing * 30, cy = hip.y * H - 25
      const crop = { x: Math.round(cx - 130), y: Math.round(cy - 95), w: 260, h: 190 }
      const n = ex.frameOf(f.timeSec)
      return { src: ex.path(n), crop, markers, caption: `#${i + 1}  ${f.timeSec.toFixed(3)} s  ${f.tag}  (frame ${n})` }
    })
    for (let s = 0; s * PER < tiles.length; s++) {
      const part = tiles.slice(s * PER, (s + 1) * PER)
      if (ONLY_SHEET && s + 1 !== ONLY_SHEET) continue
      const out = join(OUT, `${c.id}-${s + 1}${DIFF ? '-diff' : ''}.jpg`)
      sheets.push({
        out, scale: SCALE, cols: 3, crop: { w: 260, h: 190 }, tiles: part,
        title: `${c.label}, vel ${s + 1} van ${Math.ceil(tiles.length / PER)}, frames #${s * PER + 1} t/m #${s * PER + part.length}`,
        legend: [
          { kind: 'text', label: '● stip = referentie (aangeklikt):' },
          ...['shoulder', 'hip', 'wrist', 'oarlock'].map((k) => ({ color: COL[k], kind: 'fill', label: NAME[k] })),
          { kind: 'text', label: '○ cirkel = model (MediaPipe):' },
          ...['shoulder', 'hip', 'wrist'].map((k) => ({ color: COL[k], kind: 'ring', label: NAME[k] })),
          ...(DIFF ? [{ color: '#bbb', kind: 'ring', label: 'grijs kruisje = vorige GT-positie' }] : []),
        ],
      })
    }
    summary.push(`${c.id}: ${tiles.length} frames, ${Math.ceil(tiles.length / PER)} vellen`)
  }
  await renderSheets(sheets, tmpRoot)
} finally {
  rmSync(tmpRoot, { recursive: true, force: true })
}
console.log(summary.join('\n'))
console.log(`Contactvellen in ${OUT}`)
