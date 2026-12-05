// Vat de varianten van input-variants.mjs samen: draait landmark-drift-extra.mjs per variant en schrijft out/variants/summary.md.
// Gebruik: node eval/input-variants-summary.mjs [--variants a,b,c,d,e]
import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
const args = process.argv.slice(2)
const V = (args.includes('--variants') ? args[args.indexOf('--variants') + 1] : 'a,b,c,d,e').split(',').filter((v) => existsSync(join(import.meta.dirname, 'out/variants', v, 'J03.json')))
const NAME = { a: 'a: volgend kader, full (referentie)', b: 'b: volgend kader, heavy', c: 'c: vast kader, full', d: 'd: vast kader, heavy', e: 'e: contrast bovenop beste' }
const mean = (a) => a.reduce((s, x) => s + x, 0) / a.length
const f2 = (v) => (v >= 0 ? '+' : '−') + Math.abs(v).toFixed(2)
const pct = (v) => `${v >= 0 ? '+' : '−'}${Math.abs(Math.round(v))}%`
const R = {}
const ref = JSON.parse(readFileSync(resolve(import.meta.dirname, 'out/landmark-drift-extra.json'), 'utf8'))
R.orig = ref
for (const v of V) {
  execFileSync('node', [join(import.meta.dirname, 'landmark-drift-extra.mjs'), '--variant', v], { stdio: 'ignore' })
  R[v] = JSON.parse(readFileSync(join(import.meta.dirname, 'out/variants', `${v}-extra.json`), 'utf8'))
}
const ms = (v) => mean(['J03', 'J06', 'J06-boeg', 'J07'].map((c) => { try { return JSON.parse(readFileSync(join(import.meta.dirname, 'out/variants', v, `${c}.json`), 'utf8')).analysis.msPerFrame } catch { return NaN } }))
const rows = Object.keys(R)
const L = ['# Invoervarianten voor MediaPipe (optie 1)', '', 'Zelfde 30 frames per clip als de meetlat, scoring op de goedgekeurde GT. Fouten in T (romplengte). "orig" = de bestaande export (volgend kader, full, video-decoder) uit de meetlat. Drift = max min min van de fasegemiddelden (catch, drive, finish, recover); rms = wortel van (gem.² + sd²) over langs en loodrecht, alle frames.', '']
L.push('## Samenvatting (gemiddelde over de 4 clips)', '', '| variant | schouder drift ⊥ | schouder drift langs | heup drift ⊥ | hand drift ⊥ | schouder rms | heup rms | hand rms | rug-fout gem. abs | rug-fout bereik | romplengte-CV | ms/frame |', '|---|---|---|---|---|---|---|---|---|---|---|---|')
const rms = (r, j) => Math.sqrt(['along', 'perp'].reduce((s, k) => s + r.sum[j][k].mean ** 2 + r.sum[j][k].sd ** 2, 0))
for (const v of rows) {
  const clips = R[v], all = clips.flatMap((r) => r.backs.map((b) => 100 * (b.mp - b.gt) / b.gt))
  L.push(`| ${v === 'orig' ? 'orig (export)' : NAME[v]} | ${mean(clips.map((r) => r.sum.shoulder.perp.spread)).toFixed(2)} | ${mean(clips.map((r) => r.sum.shoulder.along.spread)).toFixed(2)} | ${mean(clips.map((r) => r.sum.hip.perp.spread)).toFixed(2)} | ${mean(clips.map((r) => r.sum.wrist.perp.spread)).toFixed(2)} | ${mean(clips.map((r) => rms(r, 'shoulder'))).toFixed(2)} | ${mean(clips.map((r) => rms(r, 'hip'))).toFixed(2)} | ${mean(clips.map((r) => rms(r, 'wrist'))).toFixed(2)} | ${Math.round(mean(all.map(Math.abs)))}% | ${pct(Math.min(...all))} tot ${pct(Math.max(...all))} | ${Math.round(mean(clips.map((r) => r.trunk.cvM)))}% | ${v === 'orig' ? '–' : ms(v).toFixed(0)} |`)
}
L.push('', '## Rug-verplaatsing: fout per haal (% GT), gemiddeld per clip en bereik', '', '| variant | J03 | J06 | J06-boeg | J07 | alle 12 halen |', '|---|---|---|---|---|---|')
for (const v of rows) { const clips = R[v]; const m = (id) => { const r = clips.find((x) => x.id === id); return pct(100 * mean(r.backs.map((b) => b.mp - b.gt)) / mean(r.backs.map((b) => b.gt))) }; const all = clips.flatMap((r) => r.backs.map((b) => 100 * (b.mp - b.gt) / b.gt)); L.push(`| ${v === 'orig' ? 'orig (export)' : NAME[v]} | ${m('J03')} | ${m('J06')} | ${m('J06-boeg')} | ${m('J07')} | ${pct(Math.min(...all))} tot ${pct(Math.max(...all))} |`) }
L.push('', '## Schouder: drift loodrecht en langs per clip (T)', '', '| variant | J03 ⊥ | J06 ⊥ | J06-boeg ⊥ | J07 ⊥ | J03 langs | J06 langs | J06-boeg langs | J07 langs |', '|---|---|---|---|---|---|---|---|---|')
for (const v of rows) { const c = R[v]; L.push(`| ${v === 'orig' ? 'orig (export)' : NAME[v]} | ${c.map((r) => r.sum.shoulder.perp.spread.toFixed(2)).join(' | ')} | ${c.map((r) => r.sum.shoulder.along.spread.toFixed(2)).join(' | ')} |`) }
L.push('', '## Constante offset schouder (gem. over frames, T): langs / loodrecht', '', '| variant | J03 | J06 | J06-boeg | J07 |', '|---|---|---|---|---|')
for (const v of rows) { const c = R[v]; L.push(`| ${v === 'orig' ? 'orig (export)' : NAME[v]} | ${c.map((r) => `${f2(r.sum.shoulder.along.mean)} / ${f2(r.sum.shoulder.perp.mean)}`).join(' | ')} |`) }
writeFileSync(join(import.meta.dirname, 'out/variants/summary.md'), L.join('\n') + '\n')
console.log(L.join('\n'))
