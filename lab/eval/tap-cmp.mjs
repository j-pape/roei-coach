import { readFileSync } from 'node:fs'
const [hp, tp] = process.argv.slice(2)
const h = JSON.parse(readFileSync(hp, 'utf8')).boat, t = JSON.parse(readFileSync(tp, 'utf8')).tapSamples
const d = [], ok = t.filter((x) => x && x[2]).length
// verschil van de verschillen: verandering van (tap - hull) t.o.v. 2 s eerder (steady offset valt weg)
const dv = []
for (let i = 0; i < h.length; i++) if (h[i] && t[i] && h[i][2] && t[i][2]) { d.push([t[i][0] - h[i][0], t[i][1] - h[i][1]]) }
const q = (v, f) => { const s = [...v].sort((a, b) => a - b); return s[Math.floor(f * (s.length - 1))] }
const dist = d.map((x) => Math.hypot(...x))
// afwijking van de mediaan van het verschil
const mx = q(d.map((x) => x[0]), .5), my = q(d.map((x) => x[1]), .5)
const dev = d.map((x) => Math.hypot(x[0] - mx, x[1] - my))
console.log(`tap ok ${(100 * ok / t.length).toFixed(1)}%  |tap-hull| med ${q(dist, .5).toFixed(1)} p95 ${q(dist, .95).toFixed(1)}   afw. t.o.v. vast verschil: med ${q(dev, .5).toFixed(1)} p95 ${q(dev, .95).toFixed(1)}`)
