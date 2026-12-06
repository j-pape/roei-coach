// Kandidaat (a) van "Live eenvoudig": SPM en haal/recover uit ALLEEN de bootbeweging (romp-volgen, `frames[].boat.tx/ty` uit de bestaande exports), zonder pose.
// De bootsnelheid slingert met de haal (versnelling in de drive, afremmen in de recovery). We nemen de verplaatsing, filteren de trage drift/pan weg,
// leiden af naar snelheid en zoeken er maxima en minima in met dezelfde zigzag-detector als voor de handpositie (`detectStrokes`).
// De extremen vallen niet per se op catch en finish; daarom rapporteren we ook de faseverschuiving t.o.v. de coach-events.
// Gebruik: node eval/live-hull-score.mjs   (vereist `npm run build:analysis`); schrijft eval/out/live/hull-report.md
import { readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { pathToFileURL } from 'node:url'

const EVAL = import.meta.dirname
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const load = (p) => JSON.parse(readFileSync(resolve(EVAL, p), 'utf8'))
const PARAMS = core.withDefaults({})
const CLIPS = [
  { id: 'J03', exp: 'out/hull1e4c/json/J03-roi.roei.json', gt: 'groundtruth/J03.json' },
  { id: 'J06', exp: 'out/hull1e4c/json/J06-roi.roei.json', gt: 'groundtruth/J06.json' },
  { id: 'J06-boeg', exp: 'out/hull1e4c/json/J06-roi.roei.json', gt: 'groundtruth/J06-boeg.json' }, // zelfde boot, zelfde romp-signaal
  { id: 'J07', exp: 'out/hull1e4c/json/J07-roi.roei.json', gt: 'groundtruth/J07.json' },
]
const med = (a) => { if (!a.length) return null; const s = [...a].sort((x, y) => x - y); const n = s.length; return n % 2 ? s[n >> 1] : (s[n / 2 - 1] + s[n / 2]) / 2 }
const f0 = (x) => (x === null ? '-' : x.toFixed(0))
const f2 = (x) => (x === null ? '-' : x.toFixed(2))

function series(doc) {
  const t = [], x = [], y = []
  for (const f of doc.frames) if (f.boat && f.boat.ok) { t.push(f.timeSec); x.push(f.boat.tx); y.push(f.boat.ty) }
  return { t, x, y }
}
const gauss = (t, v, sigma) => core.gaussSmooth(t.map((tt, i) => ({ t: tt, v: v[i] })), sigma).map((s) => s.v)

/** Verplaatsing -> hoogdoorlaat (verschil met een zwaar gladgestreken versie) -> afgeleide. Geeft {t, v} op de ok-beelden. */
function boatSignal(doc, hp = 1.0, sigma = 0.1) {
  const s = series(doc)
  const slow = gauss(s.t, s.x, hp)
  const fast = gauss(s.t, s.x, sigma)
  const d = fast.map((v, i) => v - slow[i])
  // afgeleide (centraal verschil over 2 beelden)
  const v = d.map((_, i) => (i === 0 || i === d.length - 1 ? 0 : (d[i + 1] - d[i - 1]) / Math.max(1e-3, s.t[i + 1] - s.t[i - 1])))
  const sorted = [...v].sort((a, b) => a - b)
  const range = core.percentile(sorted, 0.95) - core.percentile(sorted, 0.05)
  return { t: s.t, d: d.map((x) => x / (range || 1)), v: v.map((x) => x / (range || 1)) }
}

function gtEvents(gt) {
  const c = gt.events.filter((e) => e.type === 'catch').map((e) => e.timeSec).sort((a, b) => a - b)
  const f = gt.events.filter((e) => e.type === 'finish').map((e) => e.timeSec).sort((a, b) => a - b)
  return { c, f }
}
function nearestErr(refs, dets) {
  return refs.map((r) => dets.reduce((b, d) => (Math.abs(d - r) < Math.abs(b) ? d - r : b), 9)).filter((e) => Math.abs(e) < 0.9)
}

const lines = ['# Kandidaat (a): alleen bootbeweging (romp-volgen), geen pose\n', 'Per clip en signaal (verplaatsing `d` of snelheid `v`, polariteit +/-): de zigzag-detector zoekt maxima (als "catch") en minima (als "finish"). Fout = gedetecteerd min coach-event, mediaan met teken en mediaan |fout| in ms. SPM-fout = mediaan |SPM uit gedetecteerde catch-interval - coach-SPM| per coach-haal (koppeling binnen 0,4 s).\n']
lines.push('| clip | signaal | extremen per coach-haal | SPM-fout (med.) | maxima vs coach-catch ms (mediaan met teken / spreiding p10-p90) | minima vs coach-finish ms | maxima vs coach-finish ms | minima vs coach-catch ms |', '|---|---|---|---|---|---|---|---|')
for (const c of CLIPS) {
  const doc = load(c.exp), gt = load(c.gt)
  const { c: gc, f: gf } = gtEvents(gt)
  const sig = boatSignal(doc)
  for (const [name, arr] of [['d', sig.d], ['v', sig.v]]) for (const sign of [1, -1]) {
    const res = core.detectStrokes(sig.t, arr.map((x) => sign * x), PARAMS.strokes)
    const mx = res.catches.map((e) => e.timeSec), mn = res.finishes.map((e) => e.timeSec)
    const e1 = nearestErr(gc, mx), e2 = nearestErr(gf, mn), e3 = nearestErr(gf, mx), e4 = nearestErr(gc, mn)
    const q = (a, p) => { const s = [...a].sort((x, y) => x - y); return s.length ? s[Math.min(s.length - 1, Math.floor(p * (s.length - 1)))] : null }
    const ph = (a) => (a.length ? `${f0(med(a) * 1000)} / ${f0(q(a, 0.1) * 1000)}..${f0(q(a, 0.9) * 1000)} (n=${a.length})` : '-')
    // SPM uit maxima-intervallen
    const spmErr = []
    for (let i = 0; i + 1 < gc.length; i++) {
      const dt = gc[i + 1] - gc[i]; if (dt < 0.8 || dt > 6) continue
      const a = mx.find((t) => Math.abs(t - gc[i]) < 0.4 + 9 * 0), nxt = mx.find((t) => t > (a ?? 1e9) + 0.5)
      // koppeling zonder faseverschuiving: gebruik opeenvolgende maxima rond de coach-haal
      const k = mx.findIndex((t) => t >= gc[i] - 0.5 * dt)
      if (k >= 0 && k + 1 < mx.length) spmErr.push(Math.abs(60 / (mx[k + 1] - mx[k]) - 60 / dt))
      void nxt
    }
    lines.push(`| ${c.id} | ${name}${sign > 0 ? '+' : '-'} | ${f2((mx.length + mn.length) / 2 / (gc.length - 1))} | ${f2(med(spmErr))} | ${ph(e1)} | ${ph(e2)} | ${ph(e3)} | ${ph(e4)} |`)
  }
}
writeFileSync(join(EVAL, 'out', 'live', 'hull-report.md'), lines.join('\n') + '\n')
console.log(lines.join('\n'))
