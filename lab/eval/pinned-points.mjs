// Optie 2 van het verbeterplan: "vastgezette" lichaamspunten. Schouder en heup worden EEN keer bepaald en daarna frame voor frame
// gevolgd (Lucas-Kanade op een wolkje hoekpunten rond het punt, gelijkenis-transformatie), in plaats van per frame door
// MediaPipe geschat. MediaPipe is alleen nog een zwakke bewaker. Alleen meten in het lab; verandert niets aan de analyse.
//
// Varianten (naam = <init>[-<bewaker>][-rig][-ng]):
//   2a      init automatisch: mediaan van de MediaPipe-positie rond het midden van de eerste herstel-fase (recover), volgen vooruit
//   2b      init uit EEN GT-frame: recover 55% van haal 1 (de coach klikt eenmalig), volgen vooruit en achteruit
//   2b2     idem, maar uit recover 55% van haal 2
//   -heavy  bewaker en init uit het heavy-model (vast kader, variant d van input-variants.mjs)
//   -rig    stijve romp: romplengte vast (L0 uit de init), alleen de hoek komt uit de gevolgde schouder ten opzichte van de heup
//   -hmp    heup niet gevolgd maar MediaPipe + vaste offset uit de init (alleen de schouder is vastgezet); -hx: heup x gevolgd, y = MediaPipe + offset
//   -ng     geen bewaker (zuiver volgen): laat de opgetelde drift zien
// Bewaker (regel): per frame d = gevolgd - (MediaPipe + off0) in T (off0 = verschil gevolgd-MediaPipe bij de init, dus het vaste
//   verschil tussen definitie en model valt weg). Re-anker (gevolgd := MediaPipe + off0, wolkje opnieuw zaaien) als
//   |d| > 0,45 T voor schouder of heup, of de romplengte buiten 0,75-1,3 x L0 valt, tien frames achter elkaar; of als het wolkje
//   vijf frames achter elkaar te weinig punten heeft ("kwijt").
// Gebruik: node eval/pinned-points.mjs [--clips J03,J06,J06-boeg,J07] [--variants 2a,2b,...] [--long] [--no-score]
//   --long: volgt over de hele clip (export in plaats van het meetvenster) en meet de stabiliteit bij elke haal-catch/finish.
// Uitvoer: eval/out/pinned/<variant>/<clip>.json (zelfde exportvorm als out/variants), pinned/<variant>-extra.{md,json} en pinned/summary.md.
// Vereist `npm run build:analysis`, ffmpeg/ffprobe, de video's in ../testdata/ en out/variants/{a,d}.
import { execFileSync, spawn } from 'node:child_process'
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { chooseSlot } from './score.mjs'
import { DRIFT_CLIPS } from './drift-clips.mjs'

const EVAL = import.meta.dirname
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const args = process.argv.slice(2)
const flag = (n, d) => { const i = args.indexOf(`--${n}`); return i >= 0 ? args[i + 1] : d }
const LONG = args.includes('--long')
const ONLY = flag('clips', DRIFT_CLIPS.map((c) => c.id).join(',')).split(',')
const DEF_V = ['2a', '2a-rig', '2a-ng', '2a-heavy', '2a-heavy-rig', '2b', '2b-rig', '2b-ng', '2b-heavy', '2b2', '2b2-rig', '2b2-ng']
const VARIANTS = flag('variants', LONG ? '2a,2a-ng,2b-ng' : DEF_V.join(',')).split(',')
const OUT = join(EVAL, 'out', flag('tag', LONG ? 'pinned-long' : 'pinned'))
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))
const manifest = load('manifest.json').clips
const IDX = { left: { shoulder: 11, hip: 23, wrist: 15 }, right: { shoulder: 12, hip: 24, wrist: 16 } }
const nz = (a) => a.filter((v) => v !== null && Number.isFinite(v))
const mean = (a) => { a = nz(a); return a.length ? a.reduce((s, x) => s + x, 0) / a.length : null }
const med = (a) => { a = nz(a).sort((x, y) => x - y); if (!a.length) return null; const m = a.length >> 1; return a.length % 2 ? a[m] : (a[m - 1] + a[m]) / 2 }

// ---- parameters van de volger ----
const P = {
  levels: 3, half: 4, minEig: 3e-4, maxIter: 20,
  seedRadius: 0.2,      // zaaistraal, in T
  seedMax: 36, seedMin: 8, minPts: 8,
  fbTol: 0.8,           // vooruit-achteruit-controle (px)
  inlierPx: 1.6,        // afwijking van de mediane verplaatsing (px)
  guardThr: 0.45, guardFrames: 10, lostFrames: 5, trunkLo: 0.75, trunkHi: 1.3,
  boxHalf: 2.6,         // halve zijde van de uitsnede, in T
}
if (flag('p', null)) Object.assign(P, JSON.parse(flag('p', '{}'))) // proefwaarden voor afstemmen
const LK = { half: P.half, maxIter: P.maxIter, eps: 0.01, minEig: P.minEig }

// ---- puntvolger: wolkje punten, gelijkenis-transformatie van het ankerpunt ----
class PointTracker {
  constructor() { this.a = null; this.pts = []; this.v = { x: 0, y: 0 }; this.lost = 0; this.reseeds = 0 }
  seed(img, a, T) {
    this.a = { ...a }; this.reseeds++
    const r = Math.max(8, P.seedRadius * T), w = img.width, h = img.height
    const mask = new Uint8Array(w * h)
    for (let y = Math.max(0, Math.floor(a.y - img.oy - r)); y < Math.min(h, Math.ceil(a.y - img.oy + r)); y++) for (let x = Math.max(0, Math.floor(a.x - img.ox - r)); x < Math.min(w, Math.ceil(a.x - img.ox + r)); x++) if (Math.hypot(x + img.ox - a.x, y + img.oy - a.y) <= r) mask[y * w + x] = 1
    let pts = core.detectCorners(img, mask, P.seedMax, 0.002, 3, 5)
    if (pts.length < P.seedMin) { // weinig structuur: vul aan met een raster
      for (let dy = -r; dy <= r; dy += 4) for (let dx = -r; dx <= r; dx += 4) if (Math.hypot(dx, dy) <= r) pts.push({ x: a.x + dx, y: a.y + dy })
      pts = pts.slice(0, P.seedMax)
    }
    this.pts = pts; this.lost = 0
  }
  /** Volgt naar het volgende frame (prev en cur zijn piramides); geeft { ok } terug. */
  step(prev, cur) {
    const init = this.pts.map((p) => ({ x: p.x + this.v.x, y: p.y + this.v.y }))
    const f = core.trackPoints(prev, cur, this.pts, LK, init)
    const b = core.trackPoints(cur, prev, f.pts, LK)
    const keep = []
    for (let i = 0; i < this.pts.length; i++) if (f.ok[i] && b.ok[i] && Math.hypot(b.pts[i].x - this.pts[i].x, b.pts[i].y - this.pts[i].y) < P.fbTol) keep.push(i)
    if (keep.length < 3) { this.lost++; this.a = { x: this.a.x + this.v.x * 0.5, y: this.a.y + this.v.y * 0.5 }; this.pts = []; return false }
    const dx = keep.map((i) => f.pts[i].x - this.pts[i].x), dy = keep.map((i) => f.pts[i].y - this.pts[i].y)
    const mx = med(dx), my = med(dy)
    const inl = keep.filter((i, j) => Math.hypot(dx[j] - mx, dy[j] - my) < P.inlierPx)
    if (inl.length < 3) { this.lost++; this.a = { x: this.a.x + this.v.x * 0.5, y: this.a.y + this.v.y * 0.5 }; this.pts = []; return false }
    // gelijkenis-transformatie (Procrustes) van de inliers; het ankerpunt wordt meegedraaid
    const p0 = inl.map((i) => this.pts[i]), p1 = inl.map((i) => f.pts[i])
    const c0 = { x: mean(p0.map((p) => p.x)), y: mean(p0.map((p) => p.y)) }, c1 = { x: mean(p1.map((p) => p.x)), y: mean(p1.map((p) => p.y)) }
    let sxx = 0, sxy = 0, n2 = 0
    for (let k = 0; k < p0.length; k++) { const ax = p0[k].x - c0.x, ay = p0[k].y - c0.y, bx = p1[k].x - c1.x, by = p1[k].y - c1.y; sxx += ax * bx + ay * by; sxy += ax * by - ay * bx; n2 += ax * ax + ay * ay }
    let th = Math.atan2(sxy, sxx), s = n2 > 1e-6 ? Math.hypot(sxx, sxy) / n2 : 1
    if (inl.length < 5 || Math.abs(th) > 0.15 || s < 0.9 || s > 1.1) { th = 0; s = 1 }
    const ca = Math.cos(th) * s, sa = Math.sin(th) * s
    const rx = this.a.x - c0.x, ry = this.a.y - c0.y
    const na = { x: c1.x + ca * rx - sa * ry, y: c1.y + sa * rx + ca * ry }
    this.v = { x: na.x - this.a.x, y: na.y - this.a.y }
    this.a = na; this.pts = inl.map((i) => f.pts[i]); this.lost = 0
    return true
  }
}

// ---- hulpfuncties voor frames ----
function srcFrames(videoPath, times) {
  const pts = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', videoPath], { maxBuffer: 1 << 28 })
    .toString().trim().split('\n').map(Number).filter(Number.isFinite).sort((a, b) => a - b)
  return times.map((t) => { let lo = 0, hi = pts.length - 1; while (lo < hi) { const m = (lo + hi) >> 1; if (pts[m] < t) lo = m + 1; else hi = m } return lo > 0 && Math.abs(pts[lo - 1] - t) < Math.abs(pts[lo] - t) ? lo - 1 : lo })
}
/** Leest het grijsvlak van de video en bewaart per gewenst frame een uitsnede (box = [x0,y0,w,h]). */
async function grabCrops(videoPath, W, H, srcIdx, boxes) {
  const want = new Map(); srcIdx.forEach((s, k) => { if (!want.has(s)) want.set(s, []); want.get(s).push(k) })
  const last = Math.max(...srcIdx), crops = new Array(srcIdx.length)
  const ff = spawn('ffmpeg', ['-v', 'error', '-i', videoPath, '-vf', 'extractplanes=y', '-f', 'rawvideo', '-pix_fmt', 'gray', '-'], { stdio: ['ignore', 'pipe', 'ignore'] })
  let buf = Buffer.alloc(0), src = 0
  const size = W * H
  await new Promise((res, rej) => {
    ff.stdout.on('data', (chunk) => {
      buf = Buffer.concat([buf, chunk])
      while (buf.length >= size) {
        const ks = want.get(src)
        if (ks) for (const k of ks) {
          const [x0, y0, w, h] = boxes[k], d = new Uint8Array(w * h)
          for (let y = 0; y < h; y++) d.set(buf.subarray((y0 + y) * W + x0, (y0 + y) * W + x0 + w), y * w)
          crops[k] = { data: d, width: w, height: h, ox: x0, oy: y0 }
        }
        buf = buf.subarray(size); src++
        if (src > last) { ff.kill(); res(); return }
      }
    })
    ff.on('close', res); ff.on('error', rej)
  })
  return crops
}

// ---- een clip ----
async function runClip(c, defs) {
  const gt = load(c.gt)
  const side = gt.side, ix = IDX[side]
  const docA = load(LONG ? c.exp : `out/variants/a/${c.id}.json`)
  const docD = !LONG && existsSync(join(EVAL, `out/variants/d/${c.id}.json`)) ? load(`out/variants/d/${c.id}.json`) : null
  const W = docA.video.width, H = docA.video.height, fps = docA.analysis.fps || 30
  const dir = docA.tracks?.[0]?.direction ?? 1
  const slot = chooseSlot(docA, gt).slot
  const m = manifest.find((x) => x.id === c.manifestId)
  const videoPath = resolve(EVAL, '..', '..', 'testdata', m.file)
  // meetvenster zoals input-variants.mjs
  const tg = gt.jointFrames.filter((f) => f.joints.oarlock).map((f) => f.timeSec)
  const lo = Math.min(...tg) - 1.5
  let frames = docA.frames.map((f, k) => ({ k, f }))
  if (LONG) frames = frames.filter((q) => q.f.timeSec >= lo)
  const N = frames.length
  const lmOf = (doc, i) => doc.frames[frames[i].k]?.persons[slot]?.smoothed ?? null
  const guardOf = (doc) => frames.map((_, i) => { const l = doc ? lmOf(doc, i) : null; return l ? { S: { x: l[ix.shoulder][0] * W, y: l[ix.shoulder][1] * H }, H: { x: l[ix.hip][0] * W, y: l[ix.hip][1] * H }, Wr: { x: l[ix.wrist][0] * W, y: l[ix.wrist][1] * H } } : null })
  const gA = guardOf(docA), gD = docD ? (() => { const dd = new Map(docD.frames.map((f) => [f.index, f])); return frames.map((q, i) => { const f = dd.get(docA.frames[q.k].index); const l = f?.persons[slot]?.smoothed; return l ? { S: { x: l[ix.shoulder][0] * W, y: l[ix.shoulder][1] * H }, H: { x: l[ix.hip][0] * W, y: l[ix.hip][1] * H } } : null }) })() : null
  const Tmp = med(gA.filter(Boolean).map((g) => Math.hypot(g.S.x - g.H.x, g.S.y - g.H.y)))
  // uitsneden: midden = bewaker (laatste geldige als er geen is)
  const boxes = [], half = Math.round(P.boxHalf * Tmp)
  let cur = gA.find(Boolean)
  for (let i = 0; i < N; i++) {
    if (gA[i]) cur = gA[i]
    const cx = (cur.S.x + cur.H.x) / 2, cy = (cur.S.y + cur.H.y) / 2
    const w = Math.min(2 * half, W), h = Math.min(2 * half, H)
    boxes.push([Math.max(0, Math.min(W - w, Math.round(cx - w / 2))), Math.max(0, Math.min(H - h, Math.round(cy - h / 2))), w, h])
  }
  const times = frames.map((q) => q.f.timeSec)
  const srcIdx = srcFrames(videoPath, times)
  const tDec = performance.now()
  const crops = await grabCrops(videoPath, W, H, srcIdx, boxes)
  console.log(`${c.id}: ${N} frames, T=${Tmp.toFixed(0)} px, uitsnede ${boxes[0][2]}x${boxes[0][3]}, decode ${((performance.now() - tDec) / 1000).toFixed(1)} s`)

  // fase uit de bewaker: handpositie t.o.v. heup in kijkrichting -> herstel = hand gaat naar voren
  const fwd = gA.map((g) => (g ? (g.Wr.x - g.H.x) * dir : null))
  const sm = fwd.map((_, i) => mean(fwd.slice(Math.max(0, i - 2), i + 3)))
  const sorted = nz(sm).sort((a, b) => a - b), q10 = sorted[Math.floor(0.1 * sorted.length)], q90 = sorted[Math.floor(0.9 * sorted.length)]
  const rec = sm.map((v, i) => i > 2 && i < N - 2 && v !== null && sm[i - 2] !== null && sm[i + 2] !== null && sm[i + 2] - sm[i - 2] > 0.02 * Tmp * 4 / 4 && v > q10 + 0.25 * (q90 - q10) && v < q10 + 0.75 * (q90 - q10))
  let k0 = null
  for (let i = 0; i < N && k0 === null; i++) { if (rec[i]) { let j = i; while (j < N && rec[j]) j++; if (j - i >= 8) k0 = Math.floor((i + j) / 2); i = j } }
  if (k0 === null) throw new Error(`${c.id}: geen herstelfase gevonden voor de automatische init`)
  // GT-initframes (recover 55% = 3e herstelframe van de haal)
  const gtRows = gt.jointFrames.filter((f) => f.joints.oarlock && f.joints.shoulder && f.joints.hip)
  const gtIdxOf = (stroke) => { let s = -1, r = 0; for (const f of gtRows) { if (f.tag === 'catch') { s++; r = 0 } if (s === stroke && f.tag === 'recovery' && ++r === 3) return f } return null }
  const nearestK = (t) => { let b = 0; times.forEach((x, i) => { if (Math.abs(x - t) < Math.abs(times[b] - t)) b = i }); return b }

  const out = {}
  for (const name of defs) {
    const hipMode = name.includes('-hmp') ? 'mp' : name.includes('-hx') ? 'x' : 'track'
    const heavy = name.includes('heavy'), rig = name.includes('-rig'), ng = name.includes('-ng')
    const base = name.split('-')[0]
    const G = heavy && gD ? gD : gA
    let kInit, a0
    if (base === '2a') {
      kInit = k0
      const w = G.slice(k0 - 2, k0 + 3).filter(Boolean)
      a0 = { S: { x: med(w.map((g) => g.S.x)), y: med(w.map((g) => g.S.y)) }, H: { x: med(w.map((g) => g.H.x)), y: med(w.map((g) => g.H.y)) } }
    } else {
      const f = gtIdxOf(base === '2b2' ? 1 : 0); kInit = nearestK(f.timeSec)
      a0 = { S: { x: f.joints.shoulder.x * W, y: f.joints.shoulder.y * H }, H: { x: f.joints.hip.x * W, y: f.joints.hip.y * H } }
    }
    const g0 = G[kInit] ?? gA[kInit]
    const off = base === '2a' ? { S: { x: 0, y: 0 }, H: { x: 0, y: 0 } } : { S: { x: a0.S.x - g0.S.x, y: a0.S.y - g0.S.y }, H: { x: a0.H.x - g0.H.x, y: a0.H.y - g0.H.y } }
    const L0 = base === '2a' ? Math.hypot(a0.S.x - a0.H.x, a0.S.y - a0.H.y) : Math.hypot(a0.S.x - a0.H.x, a0.S.y - a0.H.y)
    out[name] = { name, hipMode, rig, ng, kInit, a0, off, L0, G, S: new Array(N).fill(null), H: new Array(N).fill(null), events: [], ms: [], reanchors: 0 }
  }
  // volg per variant in beide richtingen vanaf kInit (piramide per frame wordt per variant opnieuw gebouwd; de kosten staan apart)
  let msPyr = 0, nPyr = 0
  for (const v of Object.values(out)) {
    for (const step of [1, -1]) {
      if (step === -1 && v.name.startsWith('2a')) continue // 2a: alleen vooruit (init in het eerste herstel)
      const tS = new PointTracker(), tH = new PointTracker()
      tS.seed(crops[v.kInit], v.a0.S, Tmp); tH.seed(crops[v.kInit], v.a0.H, Tmp)
      v.S[v.kInit] = { ...v.a0.S }; v.H[v.kInit] = { ...v.a0.H }
      let prevPyr = core.buildPyramid(crops[v.kInit], P.levels), bad = 0
      for (let i = v.kInit + step; i >= 0 && i < N; i += step) {
        const t0 = performance.now()
        const curPyr = core.buildPyramid(crops[i], P.levels)
        const t1 = performance.now(); msPyr += t1 - t0; nPyr++
        const okS = tS.step(prevPyr, curPyr), okH = tH.step(prevPyr, curPyr)
        v.ms.push(performance.now() - t1)
        const g = v.G[i] ?? gA[i]
        if (!v.ng && g) {
          const dS = Math.hypot(tS.a.x - (g.S.x + v.off.S.x), tS.a.y - (g.S.y + v.off.S.y)) / Tmp
          const dH = Math.hypot(tH.a.x - (g.H.x + v.off.H.x), tH.a.y - (g.H.y + v.off.H.y)) / Tmp
          const L = Math.hypot(tS.a.x - tH.a.x, tS.a.y - tH.a.y) / v.L0
          const tr = v.hipMode === 'track'
          bad = dS > P.guardThr || (tr && (dH > P.guardThr || L < P.trunkLo || L > P.trunkHi)) ? bad + 1 : 0
        }
        const lost = Math.max(tS.lost, tH.lost) >= P.lostFrames
        if ((!v.ng && bad >= P.guardFrames) || (!v.ng && g && lost)) {
          v.events.push({ k: i, why: lost ? 'kwijt' : 'bewaker' }); v.reanchors++
          tS.seed(crops[i], { x: g.S.x + v.off.S.x, y: g.S.y + v.off.S.y }, Tmp); tH.seed(crops[i], { x: g.H.x + v.off.H.x, y: g.H.y + v.off.H.y }, Tmp); bad = 0
        } else {
          // te weinig punten over: zaai opnieuw rond het huidige anker (blijft hetzelfde punt)
          if (tS.pts.length < P.minPts && tS.lost === 0) tS.seed(crops[i], tS.a, Tmp)
          if (tH.pts.length < P.minPts && tH.lost === 0) tH.seed(crops[i], tH.a, Tmp)
          if (tS.lost > 0 && tS.lost < P.lostFrames && false) tS.seed(crops[i], tS.a, Tmp)
        }
        if ((v.ng || !g) && (tS.pts.length < P.minPts || tH.pts.length < P.minPts)) { if (tS.pts.length < P.minPts) tS.seed(crops[i], tS.a, Tmp); if (tH.pts.length < P.minPts) tH.seed(crops[i], tH.a, Tmp) }
        v.S[i] = { ...tS.a }; v.H[i] = { ...tH.a }
        prevPyr = curPyr
      }
    }
  }
  // uitvoer in exportvorm
  const res = {}
  for (const v of Object.values(out)) {
    const doc = JSON.parse(JSON.stringify(docA))
    const keep = new Set(frames.map((q) => q.k))
    doc.frames = doc.frames.filter((_, k) => keep.has(k))
    const rows = []
    doc.frames.forEach((f, i) => {
      const p = f.persons[slot]; if (!p) return
      let S = v.S[i], Hh = v.H[i]
      if (!S || !Hh) return
      const gg = v.G[i] ?? gA[i]
      if (gg && v.hipMode === 'mp') Hh = { x: gg.H.x + v.off.H.x, y: gg.H.y + v.off.H.y }
      if (gg && v.hipMode === 'x') Hh = { x: Hh.x, y: gg.H.y + v.off.H.y }
      if (v.rig) { const L = Math.hypot(S.x - Hh.x, S.y - Hh.y) || 1; S = { x: Hh.x + ((S.x - Hh.x) / L) * v.L0, y: Hh.y + ((S.y - Hh.y) / L) * v.L0 } }
      p.smoothed[ix.shoulder] = [S.x / W, S.y / H, 0, 1]; p.smoothed[ix.hip] = [Hh.x / W, Hh.y / H, 0, 1]
      rows.push({ i, S, H: Hh })
    })
    const msTrack = mean(v.ms) / 2 // twee punten per stap; ms per punt
    doc.analysis = { ...doc.analysis, variant: v.name, pinned: { init: v.name.split('-')[0], kInit: v.kInit, timeInit: times[v.kInit], L0px: v.L0, T: Tmp, reanchors: v.reanchors, events: v.events.map((e) => ({ ...e, timeSec: times[e.k] })), params: P, msPerFrame: { pyramid: msPyr / Math.max(1, nPyr), track: mean(v.ms) } }, msPerFrame: msPyr / Math.max(1, nPyr) + mean(v.ms) }
    mkdirSync(join(OUT, v.name), { recursive: true })
    writeFileSync(join(OUT, v.name, `${c.id}.json`), JSON.stringify(doc))
    res[v.name] = { v, rows, msTrack }
    console.log(`  ${v.name.padEnd(14)} init ${times[v.kInit].toFixed(2)} s, re-ankers ${v.reanchors}${v.events.length ? ' (' + v.events.map((e) => `${times[e.k].toFixed(1)}s ${e.why}`).join(', ') + ')' : ''}, ${(msPyr / Math.max(1, nPyr)).toFixed(1)}+${mean(v.ms).toFixed(1)} ms/frame`)
  }
  // dump voor de vellen en de stabiliteitsanalyse
  if (LONG) {
    const stab = {}
    const strokes = docA.strokes ?? load(c.exp).strokes
    for (const [name, r] of Object.entries(res)) {
      const rowsOf = (events, label) => events.map((e) => {
        const i = nearestK(e.timeSec); if (Math.abs(times[i] - e.timeSec) > 0.1) return null
        const g = gA[i], p = r.rows.find((q) => q.i === i); if (!g || !p) return null
        const u = { x: g.S.x - g.H.x, y: g.S.y - g.H.y }, L = Math.hypot(u.x, u.y); u.x /= L; u.y /= L
        let n = { x: -u.y, y: u.x }; if (n.x * dir < 0) n = { x: -n.x, y: -n.y }
        const d = { x: p.S.x - g.S.x, y: p.S.y - g.S.y }, dh = { x: p.H.x - g.H.x, y: p.H.y - g.H.y }
        return { t: e.timeSec, label, sAlong: (d.x * u.x + d.y * u.y) / Tmp, sPerp: (d.x * n.x + d.y * n.y) / Tmp, hAlong: (dh.x * u.x + dh.y * u.y) / Tmp, hPerp: (dh.x * n.x + dh.y * n.y) / Tmp, trunk: Math.hypot(p.S.x - p.H.x, p.S.y - p.H.y) / Tmp }
      }).filter(Boolean)
      stab[name] = { catches: rowsOf(strokes.catches.filter((e) => e.timeSec >= times[0]), 'catch'), finishes: rowsOf(strokes.finishes.filter((e) => e.timeSec >= times[0]), 'finish'), rows: r.rows.map((q) => ({ t: times[q.i], S: q.S, H: q.H })) }
    }
    mkdirSync(OUT, { recursive: true })
    writeFileSync(join(OUT, `stability-${c.id}.json`), JSON.stringify({ clip: c.id, T: Tmp, guard: gA.map((g, i) => (g ? { t: times[i], S: g.S, H: g.H } : null)), stab }))
  }
  return Object.fromEntries(Object.entries(res).map(([k, r]) => [k, { ms: mean(r.v.ms), msPyr: msPyr / Math.max(1, nPyr), reanchors: r.v.reanchors }]))
}

const stats = {}
for (const c of DRIFT_CLIPS.filter((x) => ONLY.includes(x.id))) stats[c.id] = await runClip(c, VARIANTS)
writeFileSync(join(OUT, 'runtime.json'), JSON.stringify(stats, null, 1))
if (!LONG && !args.includes('--no-score')) {
  for (const v of VARIANTS) execFileSync('node', [join(EVAL, 'landmark-drift-extra.mjs'), '--root', `out/${flag('tag', 'pinned')}`, '--variant', v], { stdio: 'ignore' })
  execFileSync('node', [join(EVAL, 'pinned-summary.mjs'), '--variants', VARIANTS.join(',')], { stdio: 'inherit' })
}
