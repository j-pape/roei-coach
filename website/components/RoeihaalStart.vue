<script setup lang="ts">
import { boats } from '~/lib/roeihaal/model.js'
import { createDraw } from '~/lib/roeihaal/draw.js'
import { CURVES, CUSTOM_STROKES, FACTOR, FORCE_PRESETS, LENGTH, MASS, PLAN, POWER, PRESETS, RATE, SIDES, bestStart, energySplit, compareSteady, compareStroke, forcesFor, simulate, solveForce } from '~/lib/roeihaal/start.js'
import type { Curve, ForceId, PresetId, Side, Start } from '~/lib/roeihaal/start.js'
import { drawShapes, drawStrokes } from '~/lib/roeihaal/start-draw.js'
import type { ShapeLine } from '~/lib/roeihaal/start-draw.js'

const strings = useStrings()
const t = strings.roeihaal
const s = strings.roeistart
const draw = createDraw(t)
const SHOWN = 12
const COMPARE_STROKES = 40 // enough to pass 100 m in every setting

const boat = ref('1x')
const watts = ref(POWER.initial)
const mass = ref(MASS.initial)
const rate = ref(RATE.initial)
const preset = ref<PresetId | 'custom'>('build')
const side = ref<Side>('both')
const curve = ref<Curve>('goed')
const custom = ref([.6, .7, .8, .9, 1])
const forcePreset = ref<ForceId | 'custom'>('equal')
const customForce = ref([1, 1, 1, 1, 1])
const which = ref<number | 'steady'>(1)
const racePower = ref(PLAN.power.initial) // set in the start plan, also colours the power bars
const choices = [1, 3, 5, 'steady'] as const

const boatName = (id: string) => t.boats[id as keyof typeof t.boats].name
const curveName = (c: Curve) => (c === 'slip' ? s.slipCurve : t.modes[c].name)
const startName = (p: PresetId, at: Side) => (p === 'long' ? s.presets.long : `${s.presets[p]}, ${s.sides[at]}`)
const choiceName = (c: number | 'steady') => (c === 'steady' ? s.shape.steadyButton : s.shape.strokeButton(c))
const decimal = (v: number, digits = 1) => v.toFixed(digits).replace('.', ',')
const seconds = (v: number, digits = 1) => s.units.seconds(decimal(v, digits))
const percent = (share: number, digits = 0) => `${decimal(share * 100, digits)}%`
const split = (speed: number) => {
  const sec = Math.round(500 / speed)
  return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`
}

// Choosing "own lengths" starts from the lengths that were selected.
function pickPreset(e: Event) {
  const next = (e.target as HTMLSelectElement).value as PresetId | 'custom'
  if (next === 'custom' && preset.value !== 'custom') {
    const from = PRESETS.find((p) => p.id === preset.value)!.lengths
    custom.value = Array.from({ length: CUSTOM_STROKES }, (_, i) => from[i] ?? 1)
  }
  preset.value = next
}
const setLength = (i: number, e: Event) => {
  custom.value = custom.value.map((v, j) => (j === i ? Number((e.target as HTMLInputElement).value) / 100 : v))
}

// As with the lengths, "own force" starts from what was selected.
function pickForce(e: Event) {
  const next = (e.target as HTMLSelectElement).value as ForceId | 'custom'
  if (next === 'custom' && forcePreset.value !== 'custom') customForce.value = Array.from({ length: CUSTOM_STROKES }, (_, i) => factors.value[i] ?? 1)
  forcePreset.value = next
}
const setFactor = (i: number, e: Event) => {
  customForce.value = customForce.value.map((v, j) => (j === i ? Number((e.target as HTMLInputElement).value) / 100 : v))
}

// Peak handle force at speed, and the force per stroke that follows from it.
const force = computed(() => solveForce(boat.value, watts.value, mass.value, rate.value))
const factors = computed(() => (forcePreset.value === 'custom' ? customForce.value : FORCE_PRESETS.find((p) => p.id === forcePreset.value)!.factors))
const forces = computed(() => forcesFor(force.value, factors.value))
const base = computed(() => ({ boat: boat.value, forces: forces.value, mass: mass.value, rate: rate.value, curve: curve.value }))
const lengths = computed(() => (preset.value === 'custom' ? custom.value : PRESETS.find((p) => p.id === preset.value)!.lengths))
const config = computed(() => ({ ...base.value, lengths: lengths.value, side: side.value }))
const result = computed(() => simulate(config.value))

const signature = () => [boat.value, watts.value, mass.value, rate.value, preset.value, side.value, curve.value, forcePreset.value, ...factors.value].join()
const best = ref<{ signature: string; text: string }>()
const bestText = computed(() => (best.value?.signature === signature() ? best.value.text : ''))
function pickBest() {
  const found = bestStart({ boat: boat.value, forces: [force.value], mass: mass.value, rate: rate.value })
  preset.value = found.preset
  if (found.preset !== 'long') side.value = found.side
  curve.value = 'goed'
  forcePreset.value = 'equal'
  const name = startName(found.preset, found.side)
  const text = found.preset === 'long' ? s.best.long : found.gain < .1 ? s.best.none(name) : s.best.gain(name, decimal(found.gain))
  best.value = { signature: signature(), text: `${text} ${s.best.equalForce}` }
}

const figures = computed(() => [
  { id: 'force', label: s.result.force, value: `${Math.round(force.value)} N` },
  { id: 'split', label: s.result.split, value: split(result.value.speed) },
  { id: 't50', label: s.result.t50, value: seconds(result.value.t50) },
  { id: 't100', label: s.result.t100, value: seconds(result.value.t100) },
  { id: 'rate', label: s.result.rate, value: decimal(result.value.rate, 0) },
  { id: 'n95', label: s.result.strokes, value: s.result.strokeCount(result.value.n95) }
])
const atSpeed = computed(() => result.value.strokes[result.value.strokes.length - 1]!)
const weightConfig = computed(() => ({ boat: boat.value, rate: rate.value, lengths: lengths.value, side: side.value, curve: curve.value, factors: factors.value }))
const sprintConfig = computed(() => ({ boat: boat.value, mass: mass.value, rate: rate.value, lengths: lengths.value, side: side.value }))
const rateLimited = computed(() => result.value.rate < rate.value - .5)

const compareRows = computed(() => {
  const row = (id: string, name: string, run: Start, on: boolean) => ({ id, name, on, cells: [seconds(run.t50), seconds(run.t100), percent(run.strokes[0]!.slip)] })
  const rows = PRESETS.flatMap((p) => (p.lengths.length ? SIDES : SIDES.slice(0, 1)).map((at) =>
    row(`${p.id}-${at}`, startName(p.id, at), simulate({ ...base.value, lengths: p.lengths, side: at, count: COMPARE_STROKES }), preset.value === p.id && (p.id === 'long' || side.value === at))))
  if (preset.value === 'custom') rows.push(row('custom', `${s.compare.custom}, ${s.sides[side.value]}`, result.value, true))
  return rows
})

const energy = computed(() => energySplit(result.value.strokes.slice(0, SHOWN), racePower.value, mass.value))
const rows = computed(() => result.value.strokes.slice(0, SHOWN).map((x, i) => ({
  energy: energy.value[i]!,
  n: x.n, speed: x.speed, split: split(x.speed), slip: x.slip * 100, watts: x.watts,
  you: [String(x.n), s.units.percent(Math.round(x.length * 100)), seconds(x.driveTime, 2), decimal(x.handleSpeed, 2), String(Math.round(x.peakForce)), String(Math.round(x.meanForce))],
  boat: [String(x.n), percent(x.slip), s.units.watt(Math.round(x.watts)), s.units.watt(Math.round(x.driveWatts)), decimal(x.speed, 2), split(x.speed)]
})))
const rowText = (r: (typeof rows.value)[number]) => s.strokes.strokeAlt(r.split, `${Math.round(r.slip)}%`, Math.round(r.watts))
const shares = (i: number) => {
  const e = energy.value[i]!, w = rows.value[i]!.watts
  return strings.roeistart.energy.share(Math.round((e.aerobic / w) * 100), Math.round((e.fast / w) * 100), Math.round((e.lactate / w) * 100))
}
const strokesAlt = computed(() => `${s.strokes.chartAlt(rowText(rows.value[0]!), rowText(rows.value[SHOWN - 1]!))} ${s.energy.alt(shares(0), shares(SHOWN - 1))}`)

const comparison = computed(() => (which.value === 'steady' ? compareSteady(boat.value) : compareStroke(result.value, which.value, config.value)))
const shapeLines = computed(() => {
  const c = comparison.value
  const lines: (ShapeLine & { loss: number })[] = [{ ...c.good, name: s.shape.good, style: 'good' }, { ...c.best, name: s.shape.best, style: 'best' }]
  if (c.chosen) lines.push({ ...c.chosen, name: curveName(curve.value).toLowerCase(), style: 'chosen' })
  return lines
})
const slipLine = computed(() => s.shape.slipLine(shapeLines.value.map((l) => s.shape.part(l.name, percent(l.loss, 1)))))
function lineText(line: ShapeLine & { loss: number }) {
  const [angle, force] = line.points.reduce((a, b) => (b[1] > a[1] ? b : a))
  const deg = Math.round(angle)
  const where = deg === 0 ? t.canvas.straight : `${Math.abs(deg)}° ${deg < 0 ? t.canvas.beforeSquare : t.canvas.afterSquare}`
  return s.shape.altLine(line.name, Math.round(force), where, percent(line.loss, 1))
}
const shapesAlt = computed(() => s.shape.alt(choiceName(which.value), shapeLines.value.map(lineText)))

const root = ref<HTMLElement>()
const strokesCanvas = ref<HTMLCanvasElement>()
const shapesCanvas = ref<HTMLCanvasElement>()
let observer: ResizeObserver | undefined
let ready = false
let alive = false

function fit(el: HTMLCanvasElement) {
  const r = Math.min(2, window.devicePixelRatio || 1)
  const w = el.clientWidth, h = el.clientHeight
  el.width = w * r
  el.height = h * r
  const c = el.getContext('2d')!
  c.setTransform(r, 0, 0, r, 0, 0)
  return { c, w, h }
}
function paintStrokes() {
  if (!ready) return
  const { c, w, h } = fit(strokesCanvas.value!)
  drawStrokes(draw.txt, s.strokes.chart, c, w, h, rows.value)
}
function paintShapes() {
  if (!ready) return
  const { c, w, h } = fit(shapesCanvas.value!)
  const labels = { force: s.shape.force, catchAngle: t.canvas.catchAngle, square: t.canvas.square, finishAngle: t.canvas.finishAngle }
  drawShapes(draw.txt, labels, c, w, h, boats.find((b) => b.id === boat.value)!, shapeLines.value)
}
watch(rows, paintStrokes, { flush: 'post' })
watch(shapeLines, paintShapes, { flush: 'post' })

onMounted(async () => {
  alive = true
  // Canvas text does not trigger or await web fonts by itself: load Ubuntu Sans before the first draw.
  await Promise.all([500, 600, 700].map((w) => document.fonts.load(`${w} 16px "Ubuntu Sans"`, 'Roeihaal vóór ° ×'))).catch(() => {})
  if (!alive) return
  ready = true
  let width = 0
  observer = new ResizeObserver(([entry]) => {
    const w = Math.round(entry!.contentRect.width)
    if (w === width) return
    width = w
    paintStrokes()
    paintShapes()
  })
  observer.observe(root.value!)
})
onBeforeUnmount(() => {
  alive = false
  observer?.disconnect()
})
</script>
<template>
  <div class="rh-bar">
    <div class="wrap">
      <div class="opts">
        <div class="fld boats">
          <span id="rs-boat">{{ s.controls.boat }}</span>
          <div class="seg" role="group" aria-labelledby="rs-boat">
            <button v-for="b in boats" :key="b.id" type="button" :title="boatName(b.id)" :aria-label="boatName(b.id)" :aria-pressed="b.id === boat" @click="boat = b.id">{{ b.id }}</button>
          </div>
        </div>
        <label class="fld preset">{{ s.controls.preset }}
          <select id="rs-preset" :value="preset" @change="pickPreset">
            <option v-for="p in PRESETS" :key="p.id" :value="p.id">{{ s.presets[p.id] }}</option>
            <option value="custom">{{ s.presets.custom }}</option>
          </select>
        </label>
        <label class="fld preset">{{ s.controls.side }}
          <select id="rs-side" v-model="side" :disabled="preset === 'long'">
            <option v-for="x in SIDES" :key="x" :value="x">{{ s.sides[x] }}</option>
          </select>
        </label>
        <label class="fld preset">{{ s.controls.force }}
          <select id="rs-force" :value="forcePreset" @change="pickForce">
            <option v-for="p in FORCE_PRESETS" :key="p.id" :value="p.id">{{ s.forces[p.id] }}</option>
            <option value="custom">{{ s.forces.custom }}</option>
          </select>
        </label>
        <label class="fld">{{ s.controls.curve }}
          <select id="rs-curve" v-model="curve">
            <option v-for="c in CURVES" :key="c" :value="c">{{ curveName(c) }}</option>
          </select>
        </label>
      </div>
      <div class="sliders">
        <label><span>{{ s.controls.power }} <b data-testid="start-power">{{ s.units.power(watts, Math.round(force)) }}</b></span>
          <input v-model.number="watts" type="range" :min="POWER.min" :max="POWER.max" :step="POWER.step" :aria-label="s.controls.power" :aria-valuetext="s.units.power(watts, Math.round(force))" /></label>
        <label><span>{{ s.controls.mass }} <b>{{ s.units.kg(mass) }}</b></span>
          <input v-model.number="mass" type="range" :min="MASS.min" :max="MASS.max" :step="MASS.step" :aria-label="s.controls.mass" :aria-valuetext="s.units.kg(mass)" aria-describedby="rs-mass-note" /></label>
        <label><span>{{ s.controls.rate }} <b>{{ rate }}</b></span>
          <input v-model.number="rate" type="range" :min="RATE.min" :max="RATE.max" :step="RATE.step" :aria-label="s.controls.rate" :aria-valuetext="s.units.rate(rate)" /></label>
        <button type="button" class="best" @click="pickBest">{{ s.controls.best }}</button>
      </div>
      <p class="found" role="status">{{ bestText }}</p>
    </div>
  </div>

  <div ref="root" class="wrap rs">
    <p id="rs-mass-note" class="massnote">{{ s.controls.massNote }}</p>
    <fieldset v-if="preset === 'custom'" class="custom">
      <legend>{{ s.controls.lengthsTitle }}</legend>
      <label v-for="(v, i) in custom" :key="i"><span>{{ s.controls.length(i + 1) }} <b>{{ s.units.percent(Math.round(v * 100)) }}</b></span>
        <input type="range" :min="LENGTH.min * 100" :max="LENGTH.max * 100" :step="LENGTH.step * 100" :value="Math.round(v * 100)" :aria-label="s.controls.length(i + 1)" :aria-valuetext="s.units.percent(Math.round(v * 100))" @input="setLength(i, $event)" /></label>
    </fieldset>
    <fieldset v-if="forcePreset === 'custom'" class="custom">
      <legend>{{ s.controls.forceTitle }}</legend>
      <label v-for="(v, i) in customForce" :key="i"><span>{{ s.controls.forceLength(i + 1) }} <b>{{ s.units.percent(Math.round(v * 100)) }}</b></span>
        <input type="range" :min="FACTOR.min * 100" :max="FACTOR.max * 100" :step="FACTOR.step * 100" :value="Math.round(v * 100)" :aria-label="s.controls.forceLength(i + 1)" :aria-valuetext="s.units.percent(Math.round(v * 100))" @input="setFactor(i, $event)" /></label>
    </fieldset>

    <section aria-labelledby="h-result">
      <h2 id="h-result">{{ s.result.title }}</h2>
      <dl class="figures">
        <div v-for="f in figures" :key="f.id" :data-testid="`start-${f.id}`"><dt>{{ f.label }}</dt><dd>{{ f.value }}</dd></div>
      </dl>
      <p v-if="rateLimited" class="warning" data-testid="rate-limit">{{ s.result.rateLimit(rate, decimal(result.rate, 0)) }}</p>
      <p>{{ s.result.powerNote }}</p>
    </section>

    <section aria-labelledby="h-compare">
      <h2 id="h-compare">{{ s.compare.title }}</h2>
      <div class="table-wrap">
        <table data-testid="compare-table">
          <thead><tr><th v-for="h in s.compare.head" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="r in compareRows" :key="r.id" :class="{ on: r.on }" :data-testid="`compare-${r.id}`"><td>{{ r.name }}</td><td v-for="(c, i) in r.cells" :key="i">{{ c }}</td></tr></tbody>
        </table>
      </div>
      <p>{{ s.compare.note }}</p>
    </section>

    <RoeihaalWeight :config="weightConfig" :power="watts" />

    <section aria-labelledby="h-strokes">
      <h2 id="h-strokes">{{ s.strokes.title }}</h2>
      <p>{{ s.strokes.text }}</p>
      <canvas ref="strokesCanvas" class="strokes" role="img" :aria-label="strokesAlt" />
      <p class="settings">{{ s.energy.chartSettings(watts) }}</p>
      <RoeihaalEnergy :energy="energy" :race-power="racePower" test-id="energy-chart" />
      <h3>{{ s.strokes.youTitle }}</h3>
      <div class="table-wrap">
        <table data-testid="you-table">
          <thead><tr><th v-for="h in s.strokes.youHead" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="r in rows" :key="r.n"><td v-for="(c, i) in r.you" :key="i">{{ c }}</td></tr></tbody>
        </table>
      </div>
      <h3>{{ s.strokes.boatTitle }}</h3>
      <div class="table-wrap">
        <table data-testid="boat-table">
          <thead><tr><th v-for="h in s.strokes.boatHead" :key="h" scope="col">{{ h }}</th></tr></thead>
          <tbody><tr v-for="r in rows" :key="r.n"><td v-for="(c, i) in r.boat" :key="i">{{ c }}</td></tr></tbody>
        </table>
      </div>
    </section>

    <section aria-labelledby="h-shape">
      <h2 id="h-shape">{{ s.shape.title }}</h2>
      <p>{{ s.shape.text }}</p>
      <div class="seg choice" role="group" :aria-label="s.shape.group">
        <button v-for="c in choices" :key="c" type="button" :aria-pressed="c === which" @click="which = c">{{ choiceName(c) }}</button>
      </div>
      <canvas ref="shapesCanvas" class="shapes" role="img" :aria-label="shapesAlt" />
      <p class="slip" data-testid="start-slip" aria-live="polite">{{ slipLine }}</p>
      <p v-if="comparison.speed">{{ s.shape.steadyNote(draw.ms(comparison.speed)) }}</p>
      <p class="warning">{{ s.shape.warning }}</p>
      <p v-for="p in s.shape.notes" :key="p">{{ p }}</p>
    </section>

    <section aria-labelledby="h-lessons">
      <h2 id="h-lessons">{{ s.lessons.title }}</h2>
      <ul class="points"><li v-for="p in s.lessons.points" :key="p">{{ p }}</li></ul>
    </section>

    <RoeihaalSprint v-model:power="racePower" :config="sprintConfig" />

    <RoeihaalTraining :strokes="result.strokes.slice(0, CUSTOM_STROKES)" :at-speed="atSpeed" :mass="mass" />
  </div>
</template>
<style scoped src="../assets/controlbar.css"></style>
<style scoped>
.fld.preset { flex-basis: 10rem; }
@media (min-width: 900px) { .fld:not(.boats) { flex-basis: 8rem; } }
select:disabled { border-color: var(--line); color: var(--muted); }
.sliders { display: flex; flex-wrap: wrap; gap: 0 1rem; align-items: flex-end; padding-top: 0.4rem; }
.sliders label { flex: 1 1 13rem; min-width: 0; display: grid; font-size: 0.95rem; color: var(--muted); }
.sliders b, .custom b { color: var(--text); }
.massnote { margin: 0.5rem 0 0; font-size: 0.9rem; color: var(--muted); }
input[type='range'] { width: 100%; margin: 0; }
.best { min-height: 44px; }
.found { margin: 0.3rem 0 0; font-weight: 600; font-size: 0.95rem; }
.found:empty { margin: 0; }
.custom { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 11rem), 1fr)); gap: 0 1rem; margin: 1rem 0 0; border: 1px solid var(--line); border-radius: var(--radius); background: var(--surface); padding: 0.5rem 1rem 0.75rem; min-width: 0; }
.custom legend { font-weight: 700; color: var(--navy); }
.custom label { display: grid; min-width: 0; }
section { padding: 1.5rem 0 0.5rem; }
.rs section > p, .points { max-width: 68ch; }
.points { padding-left: 1.3rem; }
.points li { margin-bottom: 0.5rem; }
h3 { margin-top: 1rem; }
.figures { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 8.5rem), 1fr)); gap: 0.5rem; margin: 0 0 1rem; }
.figures div { display: flex; flex-direction: column; justify-content: space-between; min-width: 0; background: var(--surface); border: 1px solid var(--line); border-radius: var(--radius); padding: 0.6rem 0.8rem; }
dt { font-size: 0.9rem; line-height: 1.35; color: var(--muted); }
dd { margin: 0; font-size: 1.5rem; font-weight: 700; color: var(--navy); font-variant-numeric: tabular-nums; }
canvas { display: block; width: 100%; background: var(--surface); border: 8px solid var(--surface); border-radius: var(--radius); }
.strokes { height: 476px; margin-bottom: 1rem; }
.shapes { height: 316px; margin: 0.75rem 0; }
table { margin: 0 0 1rem; max-width: 44rem; font-variant-numeric: tabular-nums; }
th, td { padding: 0.35rem 0.7rem; }
th { font-size: 0.95rem; }
tr.on td { font-weight: 700; background: #e3f1ff; }
td:not(:first-child) { white-space: nowrap; }
.choice { max-width: 34rem; }
.choice button { flex: 1 1 auto; min-width: 0; }
.slip { font-weight: 700; }
.settings { font-size: 0.95rem; color: var(--muted); }
.warning { background: var(--warn-bg); color: var(--warn-ink); border-radius: var(--radius); padding: 0.7rem 1rem; }
@media (max-width: 600px) {
  .fld.preset { flex-basis: 100%; }
  .sliders label { flex-basis: 100%; }
  .best { width: 100%; margin-top: 0.4rem; }
  th, td { font-size: 0.8rem; padding: 0.3rem 0.25rem; }
  .choice button { font-size: 0.9rem; padding: 0 0.25rem; }
  canvas { border-width: 6px; }
}
/* This bar is taller than the one of the stroke page: it only sticks when enough of the page stays visible. */
@media (max-height: 819px) { .rh-bar { position: static; } }
</style>
<style>
@media (min-width: 900px) and (min-height: 820px) {
  html:has(.roeistart) { scroll-padding-top: 17rem; }
}
</style>
