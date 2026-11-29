// Scoring van één clip tegen de ground truth, een compacte tabel per model/modus.
// Gebruik: node eval/scoring-clip.mjs <gt-id> <uitvoer.md> <map-of-bestand> [...]
import { writeFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { JOINTS, LOOSE_THRESHOLD, PCK_THRESHOLD, pool, scoreInputs } from './score.mjs'

const [clipId, outFile, ...inputs] = process.argv.slice(2)
const allRows = await scoreInputs(inputs.map((i) => resolve(i)), { gtDir: join(import.meta.dirname, 'groundtruth'), methods: ['hand', 'cycle'], calibrate: true })
const rows = allRows.filter((r) => r.clip === clipId)
rows.calibratedOffsetSec = allRows.calibratedOffsetSec
const pct = (c) => (c.n ? `${((100 * c.hit) / c.n).toFixed(0)}` : '–')
const f = (v, d = 0) => (v === null || v === undefined || Number.isNaN(v) ? '–' : v.toFixed(d))
const L = [`# Scoring ${clipId}: coach-events + developer-joints`, '', `Catch-offset voor \`cycle+offset\` (in-sample gekalibreerd op deze clip): ${f((rows.calibratedOffsetSec ?? 0) * 1000)} ms. PCK strikt = ${PCK_THRESHOLD}·torso, ruim = ${LOOSE_THRESHOLD}·torso; "n" = aantal zekere referentiepunten; onzekere punten tellen niet mee (de laatste kolom telt ze wel mee, als indicatie: mijn onzekere beenpunten zijn schattingen); geen persoon in het frame = mis. Offset = mediaan (gedetecteerd min coach) in ms.`, '']
const modes = [...new Set(rows.map((r) => r.mode))].sort()
for (const mode of modes) {
  const mr = rows.filter((r) => r.mode === mode)
  const base = mr.find((r) => r.method === 'hand')
  L.push(`## ${mode}`, '')
  L.push(`Geannoteerde roeier = persoon-slot ${base.slot} van ${base.slots}; identiteit behouden (heup binnen 1 torso van de referentie) in ${f(base.identityRate === null ? null : 100 * base.identityRate)}% van de geannoteerde frames.`, '')
  L.push(`| gewricht | n (alle / catch) | PCK strikt alle | strikt catch | ruim alle | ruim catch | ruim incl. onzekere punten (n) |`, '|---|---|---|---|---|---|---|')
  for (const j of JOINTS) {
    const a = base.pck.all[j], c = base.pck.catch[j], la = base.pckLoose.all[j], lc = base.pckLoose.catch[j]
    const an = base.pckAny.all[j]
    L.push(`| ${j} | ${a.n} / ${c.n} | ${pct(a)} | ${pct(c)} | ${pct(la)} | ${pct(lc)} | ${pct(an)} (${an.n}) |`)
  }
  L.push('', '| methode | coach-catches | recall % | extra % | SPM-fout med. | catch med. / p90 ms | catch-offset ms | finish med. / p90 ms | finish-offset ms |', '|---|---|---|---|---|---|---|---|---|')
  for (const meth of ['hand', 'cycle', 'cycle+offset']) {
    const r = mr.find((x) => x.method === meth)
    if (!r) continue
    const s = pool([r]).strokes
    L.push(`| ${meth} | ${s.gtCatches} | ${f(s.recall === null ? null : 100 * s.recall)} | ${f(s.extraFraction === null ? null : 100 * s.extraFraction)} | ${f(s.spmMedianAbsError, 2)} | ${f(s.catch.medianAbs)} / ${f(s.catch.p90Abs)} | ${f(s.catch.medianSigned)} | ${f(s.finish.medianAbs)} / ${f(s.finish.p90Abs)} | ${f(s.finish.medianSigned)} |`)
  }
  L.push('')
}
writeFileSync(outFile, L.join('\n') + '\n')
console.log(L.join('\n'))

// ---- gezamenlijke samenvatting voor meerdere clips ----
if (process.env.SUMMARY_OUT) {
  const ids = (process.env.SUMMARY_CLIPS ?? clipId).split(',')
  const all = await scoreInputs(inputs.map((i) => resolve(i)), { gtDir: join(import.meta.dirname, 'groundtruth'), methods: ['hand', 'cycle'], calibrate: true })
  const S = ['# Scoring coach-clips: J03 (quad, slag), J06 (2x, boeg), J07 (1x)', '', 'Per clip en model/modus: identiteit = % geannoteerde frames waarin het gekozen persoon-slot binnen 1 torso van de geannoteerde roeier ligt; PCK in % (strikt 0.2·torso, ruim 0.5·torso, alle frames; pols ook bij de catch); halen: hand-methode en cyclusmethode met kalibratie-offset (recall % / extra % / SPM-fout / catch- en finish-mediaan ms, offset in ms = gedetecteerd min coach). Referentie: events van de coach, joints van de ontwikkelaar.', '']
  for (const id of ids) {
    const rr = all.filter((r) => r.clip === id)
    if (!rr.length) continue
    S.push(`## ${id}`, '')
    S.push('| model / modus | identiteit | PCK heup | schouder | knie | pols | pols catch | ruim: heup / pols | hand: recall / extra / SPM / catch / finish | cycle+offset: recall / extra / SPM / catch / finish |', '|---|---|---|---|---|---|---|---|---|---|')
    for (const mode of [...new Set(rr.map((r) => r.mode))].sort()) {
      const h = rr.find((r) => r.mode === mode && r.method === 'hand')
      const c = rr.find((r) => r.mode === mode && r.method === 'cycle+offset')
      const pc = (x) => (x.n ? ((100 * x.hit) / x.n).toFixed(0) : '–')
      const st = (r) => { if (!r) return '–'; const t = pool([r]).strokes; return `${f(t.recall === null ? null : 100 * t.recall)} / ${f(t.extraFraction === null ? null : 100 * t.extraFraction)} / ${f(t.spmMedianAbsError, 1)} / ${f(t.catch.medianAbs)} (${f(t.catch.medianSigned)}) / ${f(t.finish.medianAbs)} (${f(t.finish.medianSigned)})` }
      S.push(`| ${mode} | ${f(h.identityRate === null ? null : 100 * h.identityRate)} | ${pc(h.pck.all.hip)} | ${pc(h.pck.all.shoulder)} | ${pc(h.pck.all.knee)} | ${pc(h.pck.all.wrist)} | ${pc(h.pck.catch.wrist)} | ${pc(h.pckLoose.all.hip)} / ${pc(h.pckLoose.all.wrist)} | ${st(h)} | ${st(c)} |`)
    }
    S.push('')
  }
  writeFileSync(process.env.SUMMARY_OUT, S.join('\n') + '\n')
}
