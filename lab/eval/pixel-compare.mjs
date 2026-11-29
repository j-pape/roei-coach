// Vergelijkt twee reeksen bootverplaatsing (tx,ty,ok,inliers per frame): mediaan/p95 van het verschil en de ok-aandelen.
// Gebruik: node eval/pixel-compare.mjs <a.json|export.roei.json> <b.json|export.roei.json> [--key boat|tapSamples]
import { readFileSync } from 'node:fs'
const [a, b] = process.argv.slice(2, 4)
const keyArg = process.argv.includes('--key') ? process.argv[process.argv.indexOf('--key') + 1] : 'boat'
function load(p) {
  const d = JSON.parse(readFileSync(p, 'utf8'))
  if (d.frames) return d.frames.map((f) => (f.boat ? [f.boat.tx, f.boat.ty, f.boat.ok ? 1 : 0, f.boat.inliers] : null))
  return d[keyArg]
}
const A = load(a), B = load(b)
const q = (v, f) => { const s = [...v].sort((x, y) => x - y); return s.length ? s[Math.min(s.length - 1, Math.floor(f * s.length))] : NaN }
const dx = [], dy = [], dd = []
let both = 0, okA = 0, okB = 0, okBoth = 0
for (let i = 0; i < Math.min(A.length, B.length); i++) {
  if (A[i] && A[i][2]) okA++
  if (B[i] && B[i][2]) okB++
  if (!A[i] || !B[i]) continue
  both++
  if (A[i][2] && B[i][2]) okBoth++
  const x = Math.abs(A[i][0] - B[i][0]), y = Math.abs(A[i][1] - B[i][1])
  dx.push(x); dy.push(y); dd.push(Math.hypot(x, y))
}
const n = Math.min(A.length, B.length)
const f = (v) => v.toFixed(2)
console.log(`frames ${n}, beide aanwezig ${both}; ok A ${(100 * okA / n).toFixed(1)}%  ok B ${(100 * okB / n).toFixed(1)}%  beide ok ${(100 * okBoth / n).toFixed(1)}%`)
console.log(`|dx| med ${f(q(dx, 0.5))} p95 ${f(q(dx, 0.95))} max ${f(Math.max(...dx))} | |dy| med ${f(q(dy, 0.5))} p95 ${f(q(dy, 0.95))} | dist med ${f(q(dd, 0.5))} p95 ${f(q(dd, 0.95))}`)
