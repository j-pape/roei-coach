// Korte samenvatting van de scoring (scoring-1c.md) met de doelen van de advisor.
// Gebruik: node eval/scoring-summary.mjs <map met json> [uitvoer.md]
import { writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { JOINTS, pool, scoreInputs } from './score.mjs'

const dir = resolve(process.argv[2] ?? 'eval/out/json')
const outFile = process.argv[3] ?? join(dir, '..', 'scoring-1c.md')
const rows = await scoreInputs([dir], { gtDir: join(import.meta.dirname, 'groundtruth'), methods: ['hand', 'cycle'], calibrate: true })
const pct = (c) => (c.n ? (100 * c.hit) / c.n : null)
const f = (v, d = 0) => (v === null || v === undefined || Number.isNaN(v) ? '–' : v.toFixed(d))
const L = ['# Scoring fase 1c-A: samenvatting', '', `Catch-offset (cyclusmethode, in-sample gekalibreerd): ${f((rows.calibratedOffsetSec ?? 0) * 1000)} ms. Doelen van de advisor tussen haakjes.`, '']
for (const [name, g] of [['WhatsApp-bestanden', (r) => !r.clip.startsWith('J')], ['Native 1080p (J06, J07 hebben ground truth; J05, J09 niet)', (r) => r.clip.startsWith('J')]]) {
  L.push(`## ${name}`, '')
  L.push('| modus | PCK heup (>=90) | PCK schouder (>=90) | PCK knie (>=90) | PCK pols alle (>=75) | PCK pols catch (>=60) | PCK elleboog | PCK enkel | PCK voet |')
  L.push('|---|---|---|---|---|---|---|---|---|')
  const modes = [...new Set(rows.filter(g).map((r) => r.mode))].sort()
  for (const m of modes) {
    const p = pool(rows.filter((r) => g(r) && r.mode === m && r.method === 'hand')).pck
    const x = (j, k = 'all') => `${f(pct(p[k][j]))} (${p[k][j].n})`
    L.push(`| ${m} | ${x('hip')} | ${x('shoulder')} | ${x('knee')} | ${x('wrist')} | ${x('wrist', 'catch')} | ${x('elbow')} | ${x('ankle')} | ${x('foot')} |`)
  }
  L.push('', '| modus | methode | recall % (>=90) | extra % (<=5) | SPM-fout med. (<=1,0) | catch med. ms (<=67 na offset) | finish med. ms (<=100) |', '|---|---|---|---|---|---|---|')
  for (const m of modes) for (const meth of ['hand', 'cycle', 'cycle+offset']) {
    const items = rows.filter((r) => g(r) && r.mode === m && r.method === meth)
    if (!items.length) continue
    const s = pool(items).strokes
    L.push(`| ${m} | ${meth} | ${f(s.recall === null ? null : 100 * s.recall)} | ${f(s.extraFraction === null ? null : 100 * s.extraFraction)} | ${f(s.spmMedianAbsError, 2)} | ${f(s.catch.medianAbs)} | ${f(s.finish.medianAbs)} |`)
  }
  L.push('')
}
writeFileSync(outFile, L.join('\n') + '\n')
console.log(L.join('\n'))
