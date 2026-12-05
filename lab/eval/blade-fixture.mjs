// Maakt de testfixture voor de Kotlin-port van strokes.eventDefinition = 'blade': een stuk echte handhoogte (J06, full-30, eerste 14 s, met een kunstmatig gat)
// met de ankers (handextrema) en de verwachte events uit lab/src/analysis/strokeEvents.ts. Schrijft android/core/src/commonTest/.../BladeFixture.kt.
// Gebruik: node eval/blade-fixture.mjs   (vereist `npm run build:analysis` en eval/out/live/full-30/J06.json)
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { pathToFileURL } from 'node:url'

const EVAL = import.meta.dirname
const core = await import(pathToFileURL(join(EVAL, '.build', 'analysis.mjs')).href)
const r = JSON.parse(readFileSync(join(EVAL, 'out/live/full-30/J06.json'), 'utf8'))
const T_END = 14
const raw = r.frames.filter((f) => f.timeSec <= T_END).map((f) => ({ index: f.index, timeSec: f.timeSec, persons: f.persons }))
const params = core.withDefaults({})
const size = { width: r.video.width, height: r.video.height }
const a = core.analyse(raw, size, params)
const tr = a.tracks[0]
const hh = core.handHeightSeries?.(a.frames, 0, tr.side, tr.direction, size.width, size.height, params.signals.minVisibility)
const round = (x) => Math.round(x * 1e6) / 1e6
const times = a.frames.map((f) => round(f.timeSec))
const hhr = hh.map((v, i) => (v === null || (i >= 150 && i < 162) ? null : round(v))) // gat van 12 frames (0,4 s) rond 5,0 tot 5,4 s
const anchors = { catches: a.strokes.catches.map((e) => ({ timeSec: round(e.timeSec), value: round(e.value) })), finishes: a.strokes.finishes.map((e) => ({ timeSec: round(e.timeSec), value: round(e.value) })), strokes: [] }
const out = core.refineStrokeEvents(times, hhr, anchors, params.strokes)
const num = (x) => (Number.isInteger(x) ? `${x}.0` : String(x))
const arr = (xs) => `doubleArrayOf(${xs.map(num).join(', ')})`
const nul = (xs) => `listOf<Double?>(\n${xs.map((x) => (x === null ? 'null' : num(x))).reduce((acc, x, i) => acc + (i % 10 === 0 ? '\n        ' : ' ') + x + ',', '')}\n    )`
const kt = `// Gegenereerd door lab/eval/blade-fixture.mjs (niet met de hand bewerken). Echte handhoogte van J06 (full-30, 0 tot 14 s), ankers en verwachte events uit de lab-implementatie.
package nl.roeicoach.core

object BladeFixture {
    val times: List<Double> = ${arr(times)}.toList()
    val handHeight: List<Double?> = ${nul(hhr)}
    val anchorCatches: List<Double> = ${arr(anchors.catches.map((e) => e.timeSec))}.toList()
    val anchorFinishes: List<Double> = ${arr(anchors.finishes.map((e) => e.timeSec))}.toList()
    val expectedCatches: List<Double> = ${arr(out.catches.map((e) => e.timeSec))}.toList()
    val expectedFinishes: List<Double> = ${arr(out.finishes.map((e) => e.timeSec))}.toList()
}
`
writeFileSync(join(EVAL, '..', '..', 'android/core/src/commonTest/kotlin/nl/roeicoach/core/BladeFixture.kt'), kt)
console.log('anchors', anchors.catches.length, anchors.finishes.length, 'expected', out.catches.map((e) => e.timeSec.toFixed(3)).join(' '), '|', out.finishes.map((e) => e.timeSec.toFixed(3)).join(' '))
console.log('anchor  ', anchors.catches.map((e) => e.timeSec.toFixed(3)).join(' '))
