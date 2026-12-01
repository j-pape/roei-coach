// Maakt de afbeeldingen voor docs/uitleg-benen-einde-haal.md uit data.json (zie dump.mjs). Alleen uitleg, geen analysecode.
import { readFileSync, writeFileSync } from 'node:fs'
import { execFileSync } from 'node:child_process'
import { createRequire } from 'node:module'
const require = createRequire('/home/developer/projects/roei-coach/lab/package.json')
const { chromium } = require('playwright')
const OUT = '/home/developer/projects/roei-coach/docs/uitleg-benen-einde-haal'
const VIDEO = '/home/developer/projects/roei-coach/testdata/coaches/Jos/VID_20220525_182749.mp4'
const SCR = process.argv[2] ?? '.'
const d = JSON.parse(readFileSync(`${SCR}/data.json`))
const T = d.torsoPx, dir = d.dir, fr = d.frames, t = d.times, n = t.length
const KREP = 9 // slag 10 (index 9): het meest gemiddelde profiel van de 5 gekozen halen
const med = (a) => { const s = [...a].sort((x, y) => x - y); return s[s.length >> 1] }
// --- reeksen in romplengtes (T), zoals de meting: anker = lokale mediaan van de enkel in bootcoordinaten, Gauss 0,5 s
const ankB = fr.map((f) => (f.ank.v >= 0.3 ? f.ank.x - f.off.x : null))
const g = med(ankB.filter((v) => v != null))
const rawA = t.map((tt) => { const w = []; for (let j = 0; j < n; j++) if (ankB[j] != null && Math.abs(t[j] - tt) <= 4) w.push(ankB[j]); return w.length >= 5 ? med(w) : g })
const anc = t.map((tt, i) => { let s = 0, w = 0; for (let j = Math.max(0, i - 60); j < Math.min(n, i + 60); j++) { const k = Math.exp(-0.5 * ((t[j] - tt) / 0.5) ** 2); s += k * rawA[j]; w += k } return s / w })
const distU = fr.map((f, i) => (anc[i] - (f.hip.x - f.off.x)) * dir / T)
const eu = fr.map((f) => Math.hypot(f.ank.x - f.hip.x, f.ank.y - f.hip.y) / T)
const ang3 = (a, b, c) => { const v1 = [a.x - b.x, a.y - b.y], v2 = [c.x - b.x, c.y - b.y]; return Math.acos(Math.max(-1, Math.min(1, (v1[0] * v2[0] + v1[1] * v2[1]) / Math.hypot(...v1) / Math.hypot(...v2)))) * 180 / Math.PI }
const knee = fr.map((f) => ang3(f.hip, f.knee, f.ank))
const trunk = fr.map((f) => Math.atan2((f.sh.x - f.hip.x) * dir, f.hip.y - f.sh.y) * 180 / Math.PI)
const handle = fr.map((f, i) => (f.wr ? (anc[i] - (f.wr.x - f.off.x)) * dir / T : null))
const speed = d.legsSeries
const SER = { handle, dist: distU, eu, knee, trunk }
const interp = (v, tt) => { let i = t.findIndex((x) => x >= tt); if (i <= 0) i = 1; const a = v[i - 1], b = v[i]; if (a == null || b == null || isNaN(a) || isNaN(b)) return null; const w = (tt - t[i - 1]) / (t[i] - t[i - 1]); return a * (1 - w) + b * w }
const S = d.strokes.filter((s) => d.sel.includes(s.k))
const rep = d.strokes[KREP]
const c0 = rep.cy.catchSec, f0 = rep.cy.finishSec, n0 = rep.cy.nextCatchSec
// gemiddelde en spreiding over de 5 halen, op fase van catch tot volgende catch, afgebeeld op de tijdas van de representatieve haal
const grid = []; for (let tt = c0; tt <= n0; tt += 1 / 30) grid.push(tt)
function band(getter) {
  return grid.map((tt) => {
    const ph = (tt - c0) / (n0 - c0)
    const vals = S.map((s) => getter(s.cy.catchSec + ph * (s.cy.nextCatchSec - s.cy.catchSec), s.k)).filter((v) => v != null && !isNaN(v))
    const m = vals.reduce((a, b) => a + b, 0) / vals.length
    const sd = Math.sqrt(vals.reduce((a, b) => a + (b - m) ** 2, 0) / vals.length)
    return [tt - c0, m, sd]
  })
}
const B = { handle: band((tt) => interp(handle, tt)), dist: band((tt) => interp(distU, tt)), speed: band((tt, k) => interp(speed[k], tt)), trunk: band((tt) => interp(trunk, tt)), knee: band((tt) => interp(knee, tt)) }
const line = (v, get = (x) => x) => grid.map((tt) => [tt - c0, get(v, tt)])
const L = { handle: grid.map((tt) => [tt - c0, interp(handle, tt)]), dist: grid.map((tt) => [tt - c0, interp(distU, tt)]), eu: grid.map((tt) => [tt - c0, interp(eu, tt)]), speed: grid.map((tt) => [tt - c0, interp(speed[KREP], tt)]), trunk: grid.map((tt) => [tt - c0, interp(trunk, tt)]), knee: grid.map((tt) => [tt - c0, interp(knee, tt)]) }
// --- kengetallen voor de tekst
const driveLen = f0 - c0
const mean = (a) => a.reduce((x, y) => x + y, 0) / a.length
const last20 = (k, cy) => { const a = cy.catchSec + 0.8 * (cy.finishSec - cy.catchSec); const v = []; for (let tt = a; tt <= cy.finishSec; tt += 1 / 60) { const x = interp(speed[k], tt); if (x != null) v.push(x) } return mean(v) }
const stats = {
  repLast20: last20(rep.k, rep.cy), allLast20: S.map((s) => last20(s.k, s.cy)),
  odMean: [[60, 100], [70, 100], [80, 100], [90, 100]].map(([a, b]) => [a, b, mean(S.map((s) => mean(s.legsOD.slice(a, b + 1))))]),
  repOd: [[60, 100], [80, 100]].map(([a, b]) => [a, b, mean(rep.legsOD.slice(a, b + 1))]),
  coachFinishPctOfTurn: S.map((s) => 100 * (s.cy.finishSec - s.turn.catchSec) / (s.turn.finishSec - s.turn.catchSec)),
  rep: { c0, f0, n0, turn: rep.turn },
  perStroke: S.map((s) => { const c = s.cy.catchSec, f = s.cy.finishSec; const p = (ph) => c + ph * (f - c); const at = (v, ph) => interp(v, p(ph)); return { slag: s.k + 1, dist: [0.7, 0.85, 1].map((ph) => at(distU, ph)), eu: [0.7, 0.85, 1].map((ph) => at(eu, ph)), knee: [0.7, 0.85, 1].map((ph) => at(knee, ph)), speed: [0.7, 0.85, 1].map((ph) => interp(speed[s.k], p(ph))), ankInBoat: [0.7, 1].map((ph) => -(interp(fr.map((f) => (f.ank.x - f.off.x) / T), p(ph))) * dir), hipInBoat: [0.7, 1].map((ph) => -(interp(fr.map((f) => (f.hip.x - f.off.x) / T), p(ph))) * dir) } }),
}
writeFileSync(`${SCR}/stats.json`, JSON.stringify(stats, null, 1))
console.log(JSON.stringify(stats.repOd), stats.repLast20, stats.allLast20.map((x) => x.toFixed(2)).join(' '), stats.odMean.map((x) => x.join(':')).join(' '))

// --- grafiek (SVG -> PNG)
const W = 1200, X0 = 78, X1 = W - 24
const tmax = n0 - c0
const px = (x) => X0 + (x / tmax) * (X1 - X0)
const C = { ink: '#1f2933', mute: '#6b7785', grid: '#e3e8ee', main: '#1b5fa8', band: '#1b5fa8', alt: '#b4540a', amber: '#f5b942', green: '#2a7f4f' }
function panel(y0, h, title, key, o) {
  const [lo, hi] = o.range
  const py = (v) => y0 + h - ((v - lo) / (hi - lo)) * h
  let s = `<text x="${X0}" y="${y0 - 8}" font-size="15" font-weight="700" fill="${C.ink}">${title}</text>`
  for (const gv of o.ticks) s += `<line x1="${X0}" x2="${X1}" y1="${py(gv)}" y2="${py(gv)}" stroke="${C.grid}"/><text x="${X0 - 8}" y="${py(gv) + 4}" font-size="12" text-anchor="end" fill="${C.mute}">${String(gv).replace('.', ',')}</text>`
  // band
  const bd = B[key]
  if (bd) {
    const top = bd.map(([x, m, sd]) => `${px(x)},${py(m + sd)}`), bot = bd.map(([x, m, sd]) => `${px(x)},${py(m - sd)}`).reverse()
    s += `<polygon points="${top.concat(bot).join(' ')}" fill="${C.band}" opacity="0.13"/>`
  }
  const path = (arr, col, w = 2.6, dash = '') => { let dd = '', pen = false; for (const [x, v] of arr) { if (v == null || isNaN(v)) { pen = false; continue } dd += `${pen ? 'L' : 'M'}${px(x).toFixed(1)},${py(v).toFixed(1)}`; pen = true } return `<path d="${dd}" fill="none" stroke="${col}" stroke-width="${w}" ${dash ? `stroke-dasharray="${dash}"` : ''} stroke-linejoin="round"/>` }
  for (const ln of o.lines) s += path(L[ln.k], ln.c, ln.w, ln.dash)
  for (const h of o.hlines ?? []) s += `<line x1="${X0}" x2="${X1}" y1="${py(h.v)}" y2="${py(h.v)}" stroke="${h.c}" stroke-dasharray="6 5" stroke-width="1.5"/><text x="${X1 - 4}" y="${py(h.v) - 5}" font-size="12" text-anchor="end" fill="${h.c}">${h.t}</text>`
  return { s, py }
}
const yTop = [90, 300, 510, 720], PH = 150
const shade = (y, h) => `<rect x="${px(0.8 * driveLen)}" y="${y}" width="${px(driveLen) - px(0.8 * driveLen)}" height="${h}" fill="${C.amber}" opacity="0.30"/>`
const vline = (x, y, h, col, dash = '') => `<line x1="${px(x)}" x2="${px(x)}" y1="${y}" y2="${y + h}" stroke="${col}" stroke-width="2" ${dash ? `stroke-dasharray="${dash}"` : ''}/>`
let svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="910" viewBox="0 0 ${W} 910" font-family="DejaVu Sans, Ubuntu, sans-serif"><rect width="${W}" height="910" fill="#fff"/>`
svg += `<text x="${X0}" y="24" font-size="19" font-weight="700" fill="${C.ink}">Een haal van J06 (haal 10 van de 5 gekozen): wat de benen doen aan het eind van de drive</text>`
svg += `<text x="${X0}" y="44" font-size="13" fill="${C.mute}">Vlak: gemiddelde en spreiding (1 sd) van de 5 gekozen halen. Oranje balk: laatste 20% van de drive. Tijd in seconden vanaf de catch.</text>`
const panels = [
  ['A  Handvat: afstand tot het voetenbord (T)', 'handle', { range: [-0.6, 4.2], ticks: [0, 1, 2, 3, 4], lines: [{ k: 'handle', c: C.main, w: 2.8 }] }],
  ['B  Benen: afstand heup tot voetenbord (T, dikke lijn = wat we meten) en rechte lijn heup tot enkel (dun, gestippeld)', 'dist', { range: [0, 2.6], ticks: [0, 0.5, 1, 1.5, 2, 2.5], lines: [{ k: 'dist', c: C.main, w: 2.8 }, { k: 'eu', c: C.alt, w: 1.8, dash: '3 3' }], hlines: [{ v: 1.59, c: C.green, t: 'langste mogelijke been (dij + onderbeen) 1,59 T' }] }],
  ['C  Beensnelheid = hoe snel B verandert (T/s)', 'speed', { range: [-3, 3], ticks: [-2, 0, 2], lines: [{ k: 'speed', c: C.main, w: 2.8 }] }],
  ['D  Hoeken (graden): romp ten opzichte van verticaal (blauw, + = voorover) en kniehoek (oranje, 180 = gestrekt)', 'trunk', { range: [-60, 200], ticks: [-45, 0, 90, 180], lines: [{ k: 'trunk', c: C.main, w: 2.8 }, { k: 'knee', c: C.alt, w: 2.4 }] }],
]
panels.forEach(([title, key, o], i) => {
  const y = yTop[i]
  svg += shade(y, PH)
  const p = panel(y, PH, title, key, o)
  svg += p.s
  if (i === 3) {
    // kniehoekband apart tekenen
    const bd = B.knee, top = bd.map(([x, m, sd]) => `${px(x)},${p.py(m + sd)}`), bot = bd.map(([x, m, sd]) => `${px(x)},${p.py(m - sd)}`).reverse()
    svg += `<polygon points="${top.concat(bot).join(' ')}" fill="${C.alt}" opacity="0.12"/>`
  }
  svg += vline(0, y, PH, C.ink) + vline(driveLen, y, PH, C.ink) + vline(tmax, y, PH, C.ink, '2 4')
  svg += vline(rep.turn.finishSec - c0, y, PH, C.mute, '4 4')
  if (i === 2) svg += `<line x1="${X0}" x2="${X1}" y1="${p.py(0)}" y2="${p.py(0)}" stroke="${C.ink}" stroke-width="1"/>`
})
// labels op markeringen (bovenste paneel)
svg += `<text x="${px(0) + 4}" y="${yTop[0] + 14}" font-size="12" font-weight="700" fill="${C.ink}">catch</text>`
svg += `<text x="${px(driveLen) - 4}" y="${yTop[0] + 14}" font-size="12" font-weight="700" fill="${C.ink}" text-anchor="end">finish</text>`
svg += `<text x="${px(tmax) - 4}" y="${yTop[0] + 14}" font-size="12" font-weight="700" fill="${C.ink}" text-anchor="end">volgende catch</text>`
svg += `<text x="${px(rep.turn.finishSec - c0) + 5}" y="${yTop[0] + 30}" font-size="11" fill="${C.mute}">einde meetvenster</text>`
svg += `<text x="${px(rep.turn.finishSec - c0) + 5}" y="${yTop[0] + 43}" font-size="11" fill="${C.mute}">(keerpunt handvat)</text>`
// tekst benen laatste 20%
const v1 = stats.repLast20.toFixed(1).replace('.', ',')
svg += `<text x="${X0 + 10}" y="${yTop[2] + PH - 30}" font-size="14" font-weight="700" fill="${C.ink}">Laatste 20% van de drive: benen ${v1} T/s</text>`
svg += `<text x="${X0 + 10}" y="${yTop[2] + PH - 12}" font-size="12" fill="${C.mute}">(5 gekozen halen: ${stats.allLast20.map((x) => x.toFixed(1).replace('.', ',')).join(' / ')} T/s)</text>`
svg += `<text x="${px(driveLen) + 8}" y="${yTop[2] + 20}" font-size="12" fill="${C.mute}">na de finish daalt de snelheid naar 0 en wordt negatief (recover)</text>`
// tijd-as
const ya = yTop[3] + PH
for (let tk = 0; tk <= tmax; tk += 0.5) svg += `<line x1="${px(tk)}" x2="${px(tk)}" y1="${ya}" y2="${ya + 5}" stroke="${C.mute}"/><text x="${px(tk)}" y="${ya + 19}" font-size="12" text-anchor="middle" fill="${C.mute}">${tk.toFixed(1).replace('.', ',')}</text>`
svg += `<text x="${(X0 + X1) / 2}" y="${ya + 40}" font-size="13" text-anchor="middle" fill="${C.mute}">tijd vanaf de catch (s)</text></svg>`
writeFileSync(`${SCR}/grafiek.svg`, svg)

const browser = await chromium.launch()
{
  const page = await browser.newPage({ viewport: { width: W, height: 910 }, deviceScaleFactor: 1.5 })
  await page.setContent(`<body style="margin:0">${svg}</body>`)
  await page.screenshot({ path: `${OUT}/haal-grafiek.png` })
  await page.close()
}

// --- beeldjes
const ph = [['70% van de drive', c0 + 0.7 * driveLen], ['85% van de drive', c0 + 0.85 * driveLen], ['finish', f0], ['0,15 s na de finish', f0 + 0.15]]
const idxOf = (tt) => { let b = 0; t.forEach((x, i) => { if (Math.abs(x - tt) < Math.abs(t[b] - tt)) b = i }); return b }
const panels2 = []
const refI = idxOf(c0 + 0.85 * driveLen)
const CW = 330, CH = 215, SC = 3.5
const bx = fr[refI].hip.x - 125, by = fr[refI].hip.y - 150 // vaste uitsnede in het bootkader
let hipGhost = null
for (const [label, tt] of ph) {
  const i = idxOf(tt), f = fr[i]
  execFileSync('ffmpeg', ['-loglevel', 'error', '-y', '-ss', String(t[i]), '-i', VIDEO, '-frames:v', '1', `${SCR}/f${i}.png`])
  const cx = bx + (f.off.x - fr[refI].off.x), cy = by + (f.off.y - fr[refI].off.y)
  panels2.push({ label, i, tt: t[i], img: `f${i}.png`, cx, cy, f, anchorX: anc[i] + f.off.x, dist: distU[i], eu: eu[i], knee: knee[i], speed: speed[KREP][i] })
}
const html = `<body style="margin:0;background:#fff;font-family:DejaVu Sans,Ubuntu,sans-serif"><canvas id=c width="${2 * CW * SC + 30}" height="${2 * (CH * SC + 82) + 30}"></canvas></body>`
const page = await browser.newPage({ viewport: { width: 2 * CW * SC + 30, height: 2 * (CH * SC + 82) + 30 } })
await page.goto('file://' + SCR + '/blank.html')
await page.setContent(html)
await page.evaluate(async ({ panels2, CW, CH, SC, T, dir, SCR, c0 }) => {
  const cv = document.getElementById('c'), ctx = cv.getContext('2d')
  ctx.fillStyle = '#fff'; ctx.fillRect(0, 0, cv.width, cv.height)
  const load = (src) => new Promise((r) => { const im = new Image(); im.onload = () => r(im); im.src = 'file://' + SCR + '/' + src })
  const fmt = (x, k = 2) => x.toFixed(k).replace('.', ',')
  const ghost = panels2[0]
  for (let k = 0; k < 4; k++) {
    const p = panels2[k], im = await load(p.img)
    const ox = 10 + (k % 2) * (CW * SC + 10), oy = 10 + Math.floor(k / 2) * (CH * SC + 92)
    const X = (x) => ox + (x - p.cx) * SC, Y = (y) => oy + 30 + (y - p.cy) * SC
    ctx.fillStyle = '#1f2933'; ctx.font = 'bold 20px DejaVu Sans'; ctx.textBaseline = 'alphabetic'
    ctx.fillText(`${'abcd'[k]})  ${p.label}  (${fmt(p.tt - c0)} s na de catch)`, ox, oy + 20)
    ctx.save(); ctx.beginPath(); ctx.rect(ox, oy + 30, CW * SC, CH * SC); ctx.clip()
    ctx.imageSmoothingQuality = 'high'
    ctx.drawImage(im, p.cx, p.cy, CW, CH, ox, oy + 30, CW * SC, CH * SC)
    // kop en haar: sterke vervaging
    const f = p.f
    const hx = f.head.x - dir * 0.22 * T, hy = f.head.y - 0.04 * T, hr = 0.5 * T
    ctx.save(); ctx.beginPath(); ctx.ellipse(X(hx), Y(hy), hr * SC, hr * SC * 0.95, 0, 0, 7); ctx.clip()
    ctx.filter = 'blur(26px)'; ctx.drawImage(im, p.cx - 30, p.cy - 30, CW + 60, CH + 60, ox - 30 * SC, oy + 30 - 30 * SC, (CW + 60) * SC, (CH + 60) * SC)
    ctx.filter = 'blur(26px)'; ctx.fillStyle = 'rgba(120,120,120,0.55)'; ctx.fillRect(X(hx) - 300, Y(hy) - 300, 600, 600)
    ctx.restore()
    ctx.filter = 'none'
    // vaste verwijzingen: voetenbord (anker) en de heup bij 70%
    ctx.setLineDash([8, 6]); ctx.lineWidth = 2
    ctx.strokeStyle = 'rgba(245,185,66,0.95)'; ctx.beginPath(); ctx.moveTo(X(p.anchorX), oy + 30); ctx.lineTo(X(p.anchorX), oy + 30 + CH * SC); ctx.stroke()
    const gx = ghost.f.hip.x + (p.f.off.x - ghost.f.off.x)
    ctx.strokeStyle = 'rgba(255,255,255,0.9)'; ctx.beginPath(); ctx.moveTo(X(gx), oy + 30); ctx.lineTo(X(gx), oy + 30 + CH * SC); ctx.stroke()
    ctx.setLineDash([])
    ctx.font = 'bold 15px DejaVu Sans'
    ctx.fillStyle = 'rgba(245,185,66,1)'; ctx.fillText('voetenbord (meetpunt)', X(p.anchorX) + 6, oy + 30 + 18)
    if (k > 0) { ctx.fillStyle = '#fff'; ctx.textAlign = 'right'; ctx.fillText('heup bij 70%', X(gx) - 6, oy + 30 + 18); ctx.textAlign = 'left' }
    // skelet
    const seg = (a, b, col, w = 4) => { ctx.strokeStyle = col; ctx.lineWidth = w; ctx.lineCap = 'round'; ctx.beginPath(); ctx.moveTo(X(a.x), Y(a.y)); ctx.lineTo(X(b.x), Y(b.y)); ctx.stroke() }
    const dot = (a, col, r = 6) => { ctx.fillStyle = col; ctx.beginPath(); ctx.arc(X(a.x), Y(a.y), r, 0, 7); ctx.fill(); ctx.strokeStyle = '#000'; ctx.lineWidth = 1.5; ctx.stroke() }
    seg(f.sh, f.hip, '#ffffff'); seg(f.hip, f.knee, '#3ad0ff'); seg(f.knee, f.ank, '#3ad0ff'); seg(f.sh, f.elb, '#ffd84a'); if (f.wr) seg(f.elb, f.wr, '#ffd84a')
    // hip -> voetenbord (gemeten afstand): horizontale lijn op heuphoogte
    const ay = f.hip.y
    ctx.strokeStyle = '#ff7a1a'; ctx.lineWidth = 5; ctx.beginPath(); ctx.moveTo(X(f.hip.x), Y(ay)); ctx.lineTo(X(p.anchorX), Y(ay)); ctx.stroke()
    ctx.fillStyle = '#ff7a1a'; ctx.beginPath(); ctx.moveTo(X(p.anchorX), Y(ay) - 9); ctx.lineTo(X(p.anchorX) + 9, Y(ay)); ctx.lineTo(X(p.anchorX), Y(ay) + 9); ctx.lineTo(X(p.anchorX) - 9, Y(ay)); ctx.fill()
    for (const q of [f.sh, f.hip, f.knee, f.ank]) dot(q, '#ffffff', 5)
    dot(f.hip, '#ff7a1a', 8)
    ctx.restore()
    // meetwaarden onder de beeldjes
    ctx.fillStyle = '#1f2933'; ctx.font = '17px DejaVu Sans'
    const y1 = oy + 30 + CH * SC + 22
    ctx.fillText(`oranje: heup-voetenbord ${fmt(p.dist)} T`, ox, y1)
    ctx.fillText(`blauw: heup-enkel ${fmt(p.eu)} T`, ox + 330, y1)
    ctx.fillText(`kniehoek: ${p.knee.toFixed(0)} graden`, ox + 650, y1)
    ctx.fillStyle = '#6b7785'; ctx.font = '15px DejaVu Sans'
    ctx.fillText(`beensnelheid op dit moment: ${fmt(p.speed, 1)} T/s`, ox, y1 + 22)
  }
}, { panels2, CW, CH, SC, T, dir, SCR, c0 })
await page.screenshot({ path: `${OUT}/haal-beeldjes.png` })
await browser.close()
console.log(panels2.map((p) => `${p.label}: dist ${p.dist.toFixed(2)} eu ${p.eu.toFixed(2)} knee ${p.knee.toFixed(0)} speed ${p.speed.toFixed(2)}`).join('\n'))
