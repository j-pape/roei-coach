// Vergelijkt de handmetingen (eval/drone-hand.json) met de tracker. Gebruik: node eval/drone-handcompare.mjs
import { readFileSync } from 'node:fs'
import { SCRATCH } from './drone-lib.mjs'
import * as D from './.build-drone/drone.mjs'
const hand = JSON.parse(readFileSync(new URL('./drone-hand.json', import.meta.url), 'utf8'))
const DEG = 180 / Math.PI
const q = (a, p) => { const s = [...a].sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.ceil(p * s.length) - 1)] }
const rows = []
for (const id of Object.keys(hand).filter((k) => !k.startsWith('_'))) {
  const d = JSON.parse(readFileSync(`${SCRATCH}/json/${id}.json`, 'utf8'))
  const fr = JSON.parse(readFileSync(`${SCRATCH}/hand/${id}-frames.json`, 'utf8'))
  const errV = [], errRel = [], errAxis = []
  const missing = { tracker: 0, hand: 0 }
  for (const side of ['L', 'R']) {
    const oar = d.oars.find((o) => o.side === (side === 'L' ? -1 : 1))
    fr.forEach((f, k) => {
      const v = hand[id][side][k]
      if (!v) { missing.hand++; return }
      const a = oar.angleDeg[f.i]
      if (a === null) { missing.tracker++; return }
      const s = side === 'L' ? -1 : 1
      const ax = d.poses[f.i][2]
      const dir = D.oarDirectionImage(a, s, ax)
      const trVert = D.oarAngleDeg(dir, s, -Math.PI / 2)
      const handVert = D.oarAngleDeg({ x: v[0], y: v[1] }, s, -Math.PI / 2)
      errV.push(Math.abs(D.wrap180(trVert - handVert)))
      const h = hand[id].hull?.[k]
      if (h) {
        const axH = Math.atan2(h[1], h[0])
        errRel.push(Math.abs(D.wrap180(a - D.oarAngleDeg({ x: v[0], y: v[1] }, s, axH))))
      }
    })
  }
  fr.forEach((f, k) => { const h = hand[id].hull?.[k]; if (h && side0(d, f)) errAxis.push(Math.abs(D.wrap180(side0(d, f) * DEG - Math.atan2(h[1], h[0]) * DEG))) })
  const row = { id, n: errV.length, medV: q(errV, 0.5), p90V: q(errV, 0.9), maxV: Math.max(...errV), nRel: errRel.length, medRel: errRel.length ? q(errRel, 0.5) : null, p90Rel: errRel.length ? q(errRel, 0.9) : null, axisN: errAxis.length, axisMed: errAxis.length ? q(errAxis, 0.5) : null, axisMax: errAxis.length ? Math.max(...errAxis) : null, missing }
  rows.push(row)
  console.log(JSON.stringify(row, (k, v) => (typeof v === 'number' ? +v.toFixed(1) : v)))
}
function side0(d, f) { return d.poses[f.i][2] }
