// Samenvatting van pinned-points.mjs: leest out/pinned/<v>-extra.json (landmark-drift-extra --root out/pinned) en vergelijkt met
// optie-1-rijen a (full) en d (heavy) uit out/variants. Schrijft out/pinned/summary.md.
// Gebruik: node eval/pinned-summary.mjs --variants 2a,2b,...
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
const E = import.meta.dirname
const args = process.argv.slice(2)
const V = (args.includes('--variants') ? args[args.indexOf('--variants') + 1] : '2a,2b').split(',')
const CL = ['J03', 'J06', 'J06-boeg', 'J07']
const mean = (a) => a.reduce((s, x) => s + x, 0) / a.length
const pct = (v) => `${v >= 0 ? '+' : '−'}${Math.abs(Math.round(v))}%`
const rd = (p) => JSON.parse(readFileSync(join(E, p), 'utf8'))
const rows = [['a (opt. 1, full)', rd('out/variants/a-extra.json'), rd('out/variants/a/J03.json').analysis.msPerFrame]]
rows.push(['d (opt. 1, heavy)', rd('out/variants/d-extra.json'), rd('out/variants/d/J03.json').analysis.msPerFrame])
const rt = existsSync(join(E, 'out/pinned/runtime.json')) ? rd('out/pinned/runtime.json') : {}
const msOf = (v) => { const x = CL.map((c) => { try { const a = rd(`out/pinned/${v}/${c}.json`).analysis.pinned.msPerFrame; return a.pyramid + a.track } catch { return NaN } }); return mean(x) }
for (const v of V) if (existsSync(join(E, `out/pinned/${v}-extra.json`))) rows.push([v, rd(`out/pinned/${v}-extra.json`), msOf(v)])
const rms = (r, j) => Math.sqrt(['along', 'perp'].reduce((s, k) => s + r.sum[j][k].mean ** 2 + r.sum[j][k].sd ** 2, 0))
const L = ['# Vastgezette lichaamspunten (optie 2) tegen MediaPipe (optie 1)', '', 'Zelfde 30 GT-frames per clip en zelfde metrieken als landmark-drift-extra (fouten in T, MediaPipe/gevolgd min GT). Regels a en d zijn de optie-1-varianten (MediaPipe per frame). Varianten zie kop van pinned-points.mjs. ms/frame = piramide + volgen (Node, 1 CPU-kern, uitsnede ~300 px) voor schouder en heup samen; bij a/d de MediaPipe-inferentie (Chromium WASM).', '', '## Samenvatting (gemiddelde over de 4 clips)', '', '| variant | schouder drift ⊥ | schouder drift langs | heup drift ⊥ | heup drift langs | schouder rms | heup rms | rug-fout gem. abs | rug-fout bereik | romplengte-CV | ms/frame |', '|---|---|---|---|---|---|---|---|---|---|---|']
for (const [n, r, ms] of rows) {
  const all = r.flatMap((c) => c.backs.map((b) => 100 * (b.mp - b.gt) / b.gt))
  L.push(`| ${n} | ${mean(r.map((c) => c.sum.shoulder.perp.spread)).toFixed(2)} | ${mean(r.map((c) => c.sum.shoulder.along.spread)).toFixed(2)} | ${mean(r.map((c) => c.sum.hip.perp.spread)).toFixed(2)} | ${mean(r.map((c) => c.sum.hip.along.spread)).toFixed(2)} | ${mean(r.map((c) => rms(c, 'shoulder'))).toFixed(2)} | ${mean(r.map((c) => rms(c, 'hip'))).toFixed(2)} | ${Math.round(mean(all.map(Math.abs)))}% | ${pct(Math.min(...all))} tot ${pct(Math.max(...all))} | ${Math.round(mean(r.map((c) => c.trunk.cvM)))}% | ${ms.toFixed(1)} |`)
}
L.push('', '## Rug-verplaatsing per clip: gemiddelde fout (% GT) en afwijking per haal', '', '| variant | J03 | J06 | J06-boeg | J07 | per haal (12) |', '|---|---|---|---|---|---|')
for (const [n, r] of rows) L.push(`| ${n} | ${CL.map((id) => { const c = r.find((x) => x.id === id); return pct(100 * mean(c.backs.map((b) => b.mp - b.gt)) / mean(c.backs.map((b) => b.gt))) }).join(' | ')} | ${r.flatMap((c) => c.backs.map((b) => Math.round(100 * (b.mp - b.gt) / b.gt))).join(', ')} |`)
L.push('', '## Schouder: drift ⊥ en rms per clip (T)', '', '| variant | J03 drift ⊥ | J06 | J06-boeg | J07 | J03 rms | J06 | J06-boeg | J07 |', '|---|---|---|---|---|---|---|---|---|')
for (const [n, r] of rows) L.push(`| ${n} | ${r.map((c) => c.sum.shoulder.perp.spread.toFixed(2)).join(' | ')} | ${r.map((c) => rms(c, 'shoulder').toFixed(2)).join(' | ')} |`)
L.push('', '## Heup: drift ⊥ en rms per clip (T)', '', '| variant | J03 drift ⊥ | J06 | J06-boeg | J07 | J03 rms | J06 | J06-boeg | J07 |', '|---|---|---|---|---|---|---|---|---|')
for (const [n, r] of rows) L.push(`| ${n} | ${r.map((c) => c.sum.hip.perp.spread.toFixed(2)).join(' | ')} | ${r.map((c) => rms(c, 'hip').toFixed(2)).join(' | ')} |`)
L.push('', '## Re-ankers (bewaker) per variant en clip', '', '| variant | J03 | J06 | J06-boeg | J07 |', '|---|---|---|---|---|')
for (const v of V) { try { L.push(`| ${v} | ${CL.map((c) => rd(`out/pinned/${v}/${c}.json`).analysis.pinned.reanchors).join(' | ')} |`) } catch { /* variant niet gedraaid */ } }
writeFileSync(join(E, 'out/pinned/summary.md'), L.join('\n') + '\n')
console.log(L.slice(0, 6 + rows.length + 2).join('\n'))
